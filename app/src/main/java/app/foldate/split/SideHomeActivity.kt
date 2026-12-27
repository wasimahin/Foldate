// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.foldate.FoldateApp
import app.foldate.MainActivity
import app.foldate.update.Updater
import app.foldate.widgets.HeldWidgets
import app.foldate.widgets.WidgetHalf
import app.foldate.widgets.WidgetPickerActivity
import app.foldate.widgets.WidgetPlace
import app.foldate.widgets.withChanges
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Side Home: a home screen for one half of the screen. It sits in that half over your wallpaper, and the app you
 * pick opens in that half only (Android opens an app in the half it was started from), while the other half stays
 * as it was. Back returns the app that was there before.
 *
 * Foldate's accessibility service puts it into its half when you tap the Side Home tile ([SplitAccess]); on the home
 * screen, the tile opens two of them side by side through [PairActivity] (Duo Home).
 */
class SideHomeActivity : ComponentActivity() {
    private val container by lazy { (application as FoldateApp).container }
    private val revealed = mutableStateOf(false)
    private var launched = false
    private var leaving = false
    private var reformed = false
    private var entered = false
    private val created = SystemClock.uptimeMillis()

    /** Which half it's in; a swap moves it to the other one. */
    private var side: Side? = null
        set(value) {
            field = value
            whichHalf.value = when (value) {
                null, Side.MIDDLE -> WidgetHalf.BOTH
                else -> if (value.first) WidgetHalf.FIRST else WidgetHalf.SECOND
            }
        }
    private val whichHalf = mutableStateOf(WidgetHalf.BOTH)

    /** When something in a widget was last tapped, which may open an app here. */
    private var widgetTapped = -WIDGET_OPENS_MS
    private val other get() = intent.getStringExtra(EXTRA_OTHER)
    private val previous get() = intent.getStringExtra(EXTRA_PREVIOUS)
    private val reopenOnBack get() = intent.getBooleanExtra(EXTRA_REOPEN_ON_BACK, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // How Foldate's accessibility service tells this window from Foldate's others.
        title = WindowSplit.SIDE_HOME_TITLE
        side = (savedInstanceState?.getString(EXTRA_SIDE) ?: intent.getStringExtra(EXTRA_SIDE))
            ?.let { runCatching { Side.valueOf(it) }.getOrNull() }
        reformed = savedInstanceState?.getBoolean(STATE_REFORMED) ?: false
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
        val pairedWithOther = other?.let { o -> container.pairs.pairs.value.mapNotNull { p -> p.partnerOf(o) } }.orEmpty()
        val history = container.sideHistory
        // The divider's own controls, through Foldate's accessibility service.
        val divider = other != null && SplitAccess.running() != null
        setContent {
            val layout by container.sideHome.layout.collectAsStateWithLifecycle()
            val update by container.updater.state.collectAsStateWithLifecycle()
            val widgets by container.widgets.side.collectAsStateWithLifecycle()
            val held = remember { HeldWidgets() }
            val half = whichHalf.value
            val mine = remember(widgets, half) { widgets.filter { it.half == WidgetHalf.BOTH || half == WidgetHalf.BOTH || it.half == half } }
            SideHomeScreen(
                apps = container.launchables,
                icons = container.iconCache,
                layout = layout,
                revealed = revealed.value,
                suggestions = { installed ->
                    SideHistory.suggest(
                        other?.let { history.beside(it) }.orEmpty(),
                        pairedWithOther,
                        history.recent(),
                        other,
                        installed,
                    )
                },
                suggestionsReady = true,
                previous = previous,
                other = other,
                canSwap = divider,
                canFullScreen = divider,
                onOpen = ::open,
                onBack = ::goBack,
                onFullOther = ::fullScreenOther,
                onSwap = ::swap,
                // Side Home may be the only part of Foldate someone ever opens. Later in the prompt puts this away too.
                onUpdate = container.updater.toMention(update)?.let { { startActivity(Updater.show(this)) } },
                board = SideBoard(
                    feed = container.widgetFeed,
                    widgets = mine,
                    held = held,
                    onChange = { next -> container.widgets.setSide(withChanges(container.widgets.side.value, mine, next)) },
                    onAdd = {
                        // Beside an app, it's for whichever half Side Home opens in; in Duo Home each half has its own.
                        startActivity(WidgetPickerActivity.add(this, WidgetPlace.SIDE_HOME, if (other != null) WidgetHalf.BOTH else half))
                    },
                    onCustomize = {
                        launched = true
                        startActivity(MainActivity.sideHomeEditor(this))
                    },
                    onOpen = ::openFromWidget,
                    onPair = ::openPair,
                ),
            )
        }
        when {
            savedInstanceState != null -> reveal()
            intent.getStringExtra(EXTRA_REFORM_WITH) != null -> reform(intent.getStringExtra(EXTRA_REFORM_WITH)!!)
            else -> reveal()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_SIDE, side?.name)
        outState.putBoolean(STATE_REFORMED, reformed)
    }

    /** Shows the screen, now that it's in its half. Until then it's invisible, so the split stays in view. */
    private fun reveal() {
        if (revealed.value) return
        revealed.value = true
        // Solid once it has faded in (it paints its own backdrop), so whatever is underneath stops: a video
        // behind it pauses, and nothing renders unseen.
        window.decorView.postDelayed({ if (!isFinishing) setTranslucent(false) }, SOLID_AFTER_MS)
    }

    /**
     * For the half a launch beside can't reach: this screen turns opaque (hiding the split), then
     * opens [other] beside itself, so Android builds a new split with this screen in the other half. [other] keeps
     * its state; the app this screen replaces goes to the background, and Back brings it into this half again.
     */
    private fun reform(other: String) {
        reformed = true
        // Opaque at once, so the old split doesn't show through while the new one forms.
        setTranslucent(false)
        reveal()
        val launch = packageManager.getLaunchIntentForPackage(other) ?: return
        window.decorView.postDelayed({
            runCatching { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)) }
                .onFailure { Log.w(TAG, "reform: ${it.message}") }
        }, REFORM_DELAY_MS)
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        if (!entered) Log.i(TAG, "opened in ${SystemClock.uptimeMillis() - created}ms")
        entered = true
        takeFocus()
    }

    /**
     * Put in its half from the other half (see [SideHop]), it may open without focus, which stays with the app
     * beside it: Back would go there, and so would typing. Bringing its own task forward moves focus here.
     */
    private fun takeFocus() {
        if (!isInMultiWindowMode) return
        window.decorView.postDelayed({
            if (isFinishing || hasWindowFocus() || launched || leaving) return@postDelayed
            Log.i(TAG, "taking focus")
            runCatching {
                getSystemService(ActivityManager::class.java).appTasks.firstOrNull { it.taskInfo?.taskId == taskId }?.moveToFront()
            }
        }, FOCUS_CHECK_MS)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        if (isInMultiWindowMode) reveal()
    }

    private fun open(app: Launchable) {
        if (launched || leaving) return
        window.decorView.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        container.sideHistory.opened(app.pkg, other)
        try {
            startActivity(Launchables.intent(app))
            launched = true
            stillHere()
        } catch (e: Exception) {
            Log.w(TAG, "open ${app.pkg}: ${e.message}")
        }
    }

    /** A tap on one of Foldate's own widgets: an app opens in this half, and a pair takes both. */
    private fun openFromWidget(intent: Intent) {
        if (launched || leaving) return
        try {
            startActivity(intent)
            launched = true
            stillHere()
        } catch (e: Exception) {
            // No calendar app, say.
            Log.w(TAG, "widget: ${e.message}")
        }
    }

    /** Both apps of a pair, each in its own half: the one on this side opens here, over Side Home, and the other beside it. */
    private fun openPair(pair: AppPair) {
        val mine = if (isInMultiWindowMode) SideHop.halfOf(windowManager) else null
        if (mine == null) return openFromWidget(PairLauncher.intent(this, pair))
        if (launched || leaving) return
        val (here, beside) = pair.around(mine.first, SplitAccess.running()?.beside(mine) ?: other)
        val then = packageManager.getLaunchIntentForPackage(here)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
        launched = true
        // The one beside it goes first: the other half only takes it from a screen that's still in front.
        packageManager.getLaunchIntentForPackage(beside)?.let { SideHop.beside(this, mine.opposite, it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        window.decorView.postDelayed({
            if (!leaving) runCatching { startActivity(then) }.onFailure { Log.w(TAG, "pair, here: ${it.message}") }
        }, PAIR_STEP_MS)
        stillHere()
    }

    /** What was opened may go elsewhere, such as an app that was already in the other half. Then this has to take taps again. */
    private fun stillHere() {
        window.decorView.postDelayed({ if (!isFinishing && hasWindowFocus()) launched = false }, WIDGET_OPENS_MS)
    }

    /**
     * Back: the app that was in this half before comes back. Often it's still there under this screen, and closing
     * is enough; if it was moved out, opening it from here brings it back into this half as it was. With none, this
     * half closes and the other app fills the screen.
     */
    private fun goBack() {
        if (leaving) return
        leaving = true
        lifecycleScope.launch {
            val prev = previous
            when {
                prev == null -> Unit
                reformed || reopenOnBack -> reopen(prev)
            }
            finishAndRemoveTask()
        }
    }

    /** Opens [pkg] from here, which puts it in this half. */
    private suspend fun reopen(pkg: String) {
        val launch = packageManager.getLaunchIntentForPackage(pkg) ?: return
        if (runCatching { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) delay(SETTLE_MS)
    }

    /** The other app takes the whole screen, through the divider's own "full screen" control. */
    private fun fullScreenOther() {
        if (leaving) return
        val access = SplitAccess.running() ?: return
        val mine = side ?: return
        if (access.fullScreen(keep = mine.opposite)) {
            leaving = true
            // The divider moves this half off screen; close once it has.
            window.decorView.postDelayed({ finishAndRemoveTask() }, LEAVE_AFTER_DIVIDER_MS)
        }
    }

    private fun swap() {
        if (SplitAccess.running()?.swap() == true) side = side?.opposite
    }

    /** A tap in a widget comes through here, whether it opens an app or only skips a song. */
    override fun startIntentSender(intent: IntentSender, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int, extraFlags: Int, options: Bundle?) {
        widgetTapped = SystemClock.uptimeMillis()
        super.startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    override fun onStop() {
        super.onStop()
        // The app picked here, or opened by a widget, now covers this screen: it's done its job.
        val opened = launched || SystemClock.uptimeMillis() - widgetTapped < WIDGET_OPENS_MS
        if (opened && !isChangingConfigurations) finishAndRemoveTask()
    }

    companion object {
        private const val TAG = "FoldateSideHome"
        const val EXTRA_SIDE = "side"
        const val EXTRA_OTHER = "other"
        const val EXTRA_PREVIOUS = "previous"
        const val EXTRA_REFORM_WITH = "reform_with"

        /** Placed by a drop, which may move the old app out of the half: Back reopens it here. */
        const val EXTRA_REOPEN_ON_BACK = "reopen_on_back"
        private const val STATE_REFORMED = "reformed"
        private const val REFORM_DELAY_MS = 120L
        private const val SETTLE_MS = 300L
        private const val SOLID_AFTER_MS = 650L
        private const val FOCUS_CHECK_MS = 120L
        private const val PAIR_STEP_MS = 180L
        private const val LEAVE_AFTER_DIVIDER_MS = 700L
        private const val WIDGET_OPENS_MS = 3_000L

        /**
         * Side Home for [side] of a split, beside [other]. [previous] is the app it replaces, which Back brings back.
         * A new task each time, so two can sit side by side.
         */
        fun intent(
            context: Context,
            side: Side?,
            other: String? = null,
            previous: String? = null,
            reformWith: String? = null,
        ): Intent = Intent(context, SideHomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(EXTRA_SIDE, side?.name)
            .putExtra(EXTRA_OTHER, other)
            .putExtra(EXTRA_PREVIOUS, previous)
            .putExtra(EXTRA_REFORM_WITH, reformWith)
    }
}

/** Left and top are the first half; right and bottom the second. */
val Side.first: Boolean get() = this == Side.LEFT || this == Side.TOP

val Side.opposite: Side
    get() = when (this) {
        Side.LEFT -> Side.RIGHT
        Side.RIGHT -> Side.LEFT
        Side.TOP -> Side.BOTTOM
        Side.BOTTOM -> Side.TOP
        Side.MIDDLE -> Side.MIDDLE
    }
