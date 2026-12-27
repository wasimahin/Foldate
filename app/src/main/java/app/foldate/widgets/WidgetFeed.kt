// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets

import android.app.Activity
import android.app.ActivityOptions
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import app.foldate.widgets.own.OwnSource
import app.foldate.widgets.own.OwnView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A widget's view in the grid, whoever's it is. */
interface OnGrid {
    var placed: PlacedWidget

    /** A long press anywhere on it. */
    var onHold: (() -> Unit)?
}

val OnGrid.view: View get() = this as View

/**
 * Other apps' widgets, live. Android gives an app one feed of updates per widget, but Foldate may show the same one in
 * several places at once: both halves of Duo Home, the cover screen and its preview, on different threads. So the feed
 * comes in here, and goes out to every [WidgetView] showing that widget.
 *
 * It listens only while one is on screen. Belongs to the main thread; [WidgetView]s may live on another.
 */
class WidgetFeed(private val app: Context, private val store: WidgetStore, val own: OwnSource) {
    private val manager = AppWidgetManager.getInstance(app)
    private val main = Handler(Looper.getMainLooper())
    private val host = Host()

    /** What each widget looks like now. Only while someone is looking: these can hold large pictures. */
    private val latest = HashMap<Int, RemoteViews?>()
    private val infos = HashMap<Int, AppWidgetProviderInfo>()
    private val views = HashMap<Int, LinkedHashSet<WidgetView>>()
    private var listening = false

    // ── Showing them ─────────────────────────────────────────────────────────

    /** The view for [placed], another app's or Foldate's own. It belongs to the thread this is called on. */
    fun view(context: Context, placed: PlacedWidget): OnGrid = if (placed.own != null) OwnView(context, own, placed) else WidgetView(context, this, placed)

    internal fun join(view: WidgetView) = onMain {
        main.removeCallbacks(rest)
        if (!listening) {
            listening = true
            runCatching { host.startListening() }.onFailure { Log.w(TAG, "listen: ${it.message}") }
        }
        val info = info(view.widget)
        if (info != null && view.widget !in latest) {
            latest[view.widget] = null
            // Brings the widget as it is now, through [arrived].
            runCatching { host.createView(app, view.widget, info) }.onFailure { Log.w(TAG, "widget ${view.widget}: ${it.message}") }
        }
        views.getOrPut(view.widget) { LinkedHashSet() } += view
        send(view, info)
    }

    internal fun leave(view: WidgetView) = onMain {
        views[view.widget]?.let {
            it -= view
            if (it.isEmpty()) views -= view.widget
        }
        // Folding or turning the phone takes views away and brings them right back.
        if (views.isEmpty()) main.postDelayed(rest, REST_AFTER_MS)
    }

    private val rest = Runnable {
        if (views.isNotEmpty() || !listening) return@Runnable
        listening = false
        runCatching { host.stopListening() }
        latest.clear()
        infos.clear()
    }

    private fun arrived(id: Int, now: RemoteViews?) {
        latest[id] = now
        val info = infos[id] ?: info(id)?.also { infos[id] = it }
        views[id]?.forEach { send(it, info) }
    }

    private fun send(view: WidgetView, info: AppWidgetProviderInfo?) {
        // Its own copy: two threads may be building views from it at once.
        val now = latest[view.widget]?.let { runCatching { RemoteViews(it) }.getOrDefault(it) }
        view.deliver(info, now)
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    // ── Adding and removing them ─────────────────────────────────────────────

    /** Every widget that can go on a home screen. Slow the first time: call it off the main thread. */
    fun available(): List<AppWidgetProviderInfo> = runCatching { manager.installedProviders }.getOrDefault(emptyList()).filter {
        it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 &&
            it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0
    }

    fun info(id: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

    fun allocate(): Int = host.allocateAppWidgetId()

    /** False if the user has to allow it first ([AppWidgetManager.ACTION_APPWIDGET_BIND]). */
    fun bind(id: Int, provider: ComponentName): Boolean = runCatching { manager.bindAppWidgetIdIfAllowed(id, provider) }.getOrDefault(false)

    fun delete(id: Int) {
        // One of Foldate's own: Android knows nothing of it.
        if (id <= 0) return
        runCatching { host.deleteAppWidgetId(id) }
        latest -= id
    }

    /** The user removed [widget], which is no longer in any list. A photo widget's pictures go with it. */
    fun remove(widget: PlacedWidget) {
        delete(widget.id)
        val pictures = widget.own?.pictures.orEmpty()
        if (pictures.isNotEmpty()) (pictures - store.pictures()).forEach { own.pictures.remove(it) }
    }

    /** Opens the widget's own settings. False if it has none that can be opened. */
    fun configure(activity: Activity, id: Int, request: Int): Boolean = runCatching {
        val options = ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        host.startAppWidgetConfigureActivityForResult(activity, id, 0, request, options.toBundle())
        true
    }.getOrElse {
        Log.w(TAG, "configure $id: ${it.message}")
        false
    }

    /** Lets go of widgets nothing shows any more, such as one whose adding was interrupted. */
    suspend fun tidy() {
        val mine = withContext(Dispatchers.IO) { runCatching { host.appWidgetIds }.getOrNull() } ?: return
        // Back on the main thread, where one may just have been added.
        val keep = store.inUse()
        for (id in mine) if (id !in keep) runCatching { delete(id) }
        // Pictures chosen for a photo widget that was never added. Not today's: one may be being set up in another window.
        val pictures = store.pictures()
        withContext(Dispatchers.IO) { own.pictures.keepOnly(pictures, olderThanMs = 86_400_000L) }
    }

    /** Tells the widget how much room it has, if that's news to it. */
    internal fun size(id: Int, wDp: Float, hDp: Float) {
        val old = runCatching { manager.getAppWidgetOptions(id) }.getOrNull() ?: return
        val w = wDp.toInt()
        val h = hDp.toInt()
        if (old.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) == w && old.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) == h) return
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(wDp, hDp)))
        }
        runCatching { manager.updateAppWidgetOptions(id, options) }
    }

    private inner class Host : AppWidgetHost(app, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView = Relay(context)

        override fun onProviderChanged(appWidgetId: Int, appWidget: AppWidgetProviderInfo?) {
            super.onProviderChanged(appWidgetId, appWidget)
            infos -= appWidgetId
            views[appWidgetId]?.forEach { send(it, appWidget) }
        }

        // Its app was uninstalled, or took it away.
        override fun onAppWidgetRemoved(appWidgetId: Int) {
            latest -= appWidgetId
            infos -= appWidgetId
            store.forget(appWidgetId)
        }
    }

    /** Stands where Android expects the widget's view, and passes on what comes for it. It's never shown. */
    private inner class Relay(context: Context) : AppWidgetHostView(context) {
        override fun updateAppWidget(remoteViews: RemoteViews?) {
            if (appWidgetId != 0) arrived(appWidgetId, remoteViews)
        }
    }

    private companion object {
        const val TAG = "FoldateWidgets"
        const val HOST_ID = 1
        const val REST_AFTER_MS = 2_000L
    }
}
