// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.FoldateApp
import app.foldate.ui.theme.FoldateTheme
import app.foldate.widgets.own.LookPage
import app.foldate.widgets.own.OwnEditor
import app.foldate.widgets.own.OwnSpec

/** Where a new widget goes. */
enum class WidgetPlace { SIDE_HOME, COVER }

/**
 * Choosing a widget and adding it. One of Foldate's own is set up in [OwnEditor] first. For another app's, Android asks once
 * whether Foldate may show widgets, then the widget's own settings open, if it needs any. With [EXTRA_SETTINGS], only the
 * settings of a widget that's already there; with [EXTRA_LOOK], only the look Foldate's own share.
 */
class WidgetPickerActivity : ComponentActivity() {
    private val container by lazy { (application as FoldateApp).container }
    private val feed get() = container.widgetFeed
    private val store get() = container.widgets

    /** The one being added, or 0. */
    private var adding = 0

    private val allow = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) settings() else drop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        adding = savedInstanceState?.getInt(STATE_ADDING) ?: 0
        val existing = intent.getIntExtra(EXTRA_SETTINGS, 0)
        if (existing < 0 || intent.getBooleanExtra(EXTRA_LOOK, false)) {
            setContent { FoldateTheme { if (existing < 0) Existing(existing) else LookPage(container, cover, ::finish) } }
            return
        }
        if (existing != 0) {
            if (savedInstanceState == null && !feed.configure(this, existing, REQUEST_EXISTING)) finish()
            return
        }
        setContent { FoldateTheme { Choosing() } }
    }

    private val cover get() = intent.getStringExtra(EXTRA_PLACE) == WidgetPlace.COVER.name
    private val half get() = intent.getStringExtra(EXTRA_HALF)?.let { name -> WidgetHalf.entries.firstOrNull { it.name == name } } ?: WidgetHalf.BOTH

    /** The list, and from there one of Foldate's own being set up. Folding the phone meanwhile loses nothing. */
    @Composable
    private fun Choosing() {
        var draft by rememberSaveable { mutableStateOf<String?>(null) }
        var looking by rememberSaveable { mutableStateOf(false) }
        val held = rememberSaveableStateHolder()
        val making = draft?.let { PlacedWidget.decode(it) }
        when {
            looking -> LookPage(container, cover) { looking = false }
            making != null -> OwnEditor(
                container, making, cover, adding = true,
                onChange = { draft = it.encode() },
                onDone = {
                    // Its number is from when it was started: another may have been added since, in the other half.
                    val own = making.own
                    if (own != null) place(store.own(own, making.w, making.h, half))
                    finish()
                },
                onBack = { draft = null },
            )
            // Where the list was, for coming back to it.
            else -> held.SaveableStateProvider("list") {
                WidgetPicker(
                    feed, store, container.iconCache, cover,
                    onOwn = { kind, face -> draft = store.own(OwnSpec(kind, face), half = half).encode() },
                    onLook = { looking = true }, onPick = ::add, onClose = ::finish,
                )
            }
        }
    }

    /** One that's in place already: changes show there at once. */
    @Composable
    private fun Existing(id: Int) {
        val side by store.side.collectAsStateWithLifecycle()
        val back by store.cover.collectAsStateWithLifecycle()
        val placed = (side + back).firstOrNull { it.id == id }
        if (placed == null) {
            LaunchedEffect(Unit) { finish() }
            return
        }
        OwnEditor(container, placed, cover = back.any { it.id == id }, adding = false, onChange = { next -> store.change(id) { next } }, onDone = ::finish, onBack = ::finish)
    }

    private fun place(widget: PlacedWidget) = if (cover) store.setCover(store.cover.value + widget) else store.setSide(store.side.value + widget)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_ADDING, adding)
    }

    private fun add(info: AppWidgetProviderInfo) {
        if (adding != 0) return
        val id = feed.allocate()
        adding = id
        store.pending = id
        if (feed.bind(id, info.provider)) {
            settings()
            return
        }
        val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
        runCatching { allow.launch(ask) }.onFailure { failed() }
    }

    /** The widget's own settings, if it can't do without. The rest can be opened later, from where the widget is. */
    private fun settings() {
        val info = feed.info(adding) ?: return failed()
        val optional = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL or AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
        val needed = info.configure != null && info.widgetFeatures and optional != optional
        if (!needed || !feed.configure(this, adding, REQUEST_NEW)) done(info)
    }

    @Deprecated("Android's own way of opening a widget's settings answers here")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_NEW -> if (resultCode == RESULT_OK) feed.info(adding)?.let { done(it) } ?: failed() else drop()
            REQUEST_EXISTING -> finish()
        }
    }

    private fun done(info: AppWidgetProviderInfo) {
        val density = resources.displayMetrics.density
        val widget = PlacedWidget(
            id = adding,
            provider = info.provider.flattenToString(),
            w = WidgetGrid.span(info.targetCellWidth, info.minWidth / density, WidgetGrid.COLUMNS),
            h = WidgetGrid.span(info.targetCellHeight, info.minHeight / density, WidgetGrid.MAX_ROWS),
            half = half,
        )
        place(widget)
        adding = 0
        store.pending = 0
        finish()
    }

    /** Changed their mind: back to the list. */
    private fun drop() {
        if (adding != 0) feed.delete(adding)
        adding = 0
        store.pending = 0
    }

    private fun failed() {
        drop()
        Toast.makeText(this, "Your phone didn't let Foldate add that widget", Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val EXTRA_PLACE = "place"
        private const val EXTRA_HALF = "half"
        private const val EXTRA_SETTINGS = "settings"
        private const val EXTRA_LOOK = "look"
        private const val STATE_ADDING = "adding"
        private const val REQUEST_NEW = 71
        private const val REQUEST_EXISTING = 72

        fun add(context: Context, place: WidgetPlace, half: WidgetHalf = WidgetHalf.BOTH): Intent = Intent(context, WidgetPickerActivity::class.java)
            .putExtra(EXTRA_PLACE, place.name)
            .putExtra(EXTRA_HALF, half.name)

        fun settings(context: Context, id: Int): Intent = Intent(context, WidgetPickerActivity::class.java).putExtra(EXTRA_SETTINGS, id)

        /** The look Foldate's own widgets share. */
        fun look(context: Context, place: WidgetPlace): Intent = Intent(context, WidgetPickerActivity::class.java)
            .putExtra(EXTRA_LOOK, true)
            .putExtra(EXTRA_PLACE, place.name)
    }
}

/** It has settings of its own that can be opened again. */
internal val AppWidgetProviderInfo.hasSettings: Boolean
    get() = configure != null && widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
