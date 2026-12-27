// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import app.foldate.BuildConfig

/**
 * Puts Side Home into one half of the split on screen.
 *
 * Android opens a screen beside another ("launch adjacent") only when an activity asks for it, and an app started
 * from inside a half opens in that half. So this invisible stepping stone opens over the split (which stays on
 * screen and active behind it, as this is see-through) and opens a second stepping stone beside itself. That one
 * lands in a half of the split: the one Android adds to, usually the right. From there it opens Side Home either
 * in its own half or beside itself, in the other half, whichever was asked for. Both close straight away.
 *
 * The app that was in that half stays under Side Home, in the same half, so Back brings it straight back.
 *
 * Only with a split on screen: over a single app, Android would pair the stepping stone itself with Side Home. If
 * the second stone doesn't land in a half, Foldate's accessibility service drags Side Home in instead
 * ([SplitAccess.hopMissed]).
 */
class SideHop : Activity() {
    private var stepped = false
    private val created = SystemClock.uptimeMillis()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return leave()
        // Already in the half asked for: a plain start needs no focus, so go now.
        if (inHalf && half() != null && half() == wanted()) return step()
        // Samsung ignores "beside" from a screen that isn't focused yet, so wait for focus (or a moment).
        window.decorView.postDelayed({ step() }, FOCUS_WAIT_MS)
    }

    private val inHalf get() = intent.getBooleanExtra(EXTRA_IN_HALF, false)

    private fun wanted() = intent.getStringExtra(EXTRA_SIDE)?.let { runCatching { Side.valueOf(it) }.getOrNull() }

    private fun half() = halfOf(windowManager)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.postOnAnimation { step() }
    }

    private fun step() {
        if (stepped || isFinishing) return
        stepped = true
        val home = intent.getParcelableExtra(EXTRA_HOME, Intent::class.java) ?: return leave()
        val want = wanted() ?: return leave()
        if (intent.getBooleanExtra(EXTRA_APP, false)) {
            // Beside a Side Home that's in a half itself, so this is in the other one.
            launch(home)
            return leave()
        }
        if (!inHalf) {
            // Over the split: the next stone lands in one of its halves.
            launch(
                Intent(intent).setClass(this, SideHop::class.java)
                    .setFlags(STONE_FLAGS or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
                    .putExtra(EXTRA_IN_HALF, true),
            )
        } else {
            val mine = half().takeUnless { BuildConfig.DEBUG && missForTesting }
            if (mine == null) {
                // Not in a half: Android didn't place it beside the split. Foldate's service tries another way.
                Log.w(TAG, "not in a half")
                SplitAccess.running()?.hopMissed(want) ?: launch(home)
            } else {
                SplitAccess.running()?.hopLanded()
                // Its own half: a plain start stays here. The other: beside.
                if (mine != want) home.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
                launch(home)
                Log.i(TAG, "Side Home to $want from $mine in ${SystemClock.uptimeMillis() - started(intent)}ms")
            }
        }
        leave()
    }

    private fun launch(i: Intent) {
        runCatching { startActivity(i) }.onFailure { Log.w(TAG, "launch: ${it.message}") }
    }

    private fun leave() {
        finish()
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
    }

    companion object {
        private const val TAG = "FoldateSideHop"

        /** Debug builds: the second stone acts as if it landed outside the split, to test the fallback. */
        @Volatile var missForTesting = false
        private const val EXTRA_HOME = "home"
        private const val EXTRA_SIDE = "side"
        private const val EXTRA_IN_HALF = "in_half"
        private const val EXTRA_STARTED = "started"
        private const val EXTRA_APP = "app"
        private const val FOCUS_WAIT_MS = 250L
        private const val STONE_FLAGS =
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION

        /** Opens [home] (a Side Home intent) in [side] of the split on screen. */
        fun open(context: Context, side: Side, home: Intent) {
            val i = Intent(context, SideHop::class.java)
                .setFlags(STONE_FLAGS)
                .putExtra(EXTRA_SIDE, side.name)
                .putExtra(EXTRA_HOME, home)
                .putExtra(EXTRA_STARTED, SystemClock.uptimeMillis())
            runCatching { context.startActivity(i) }.onFailure { Log.w(TAG, "open: ${it.message}") }
        }

        /**
         * Opens [app] in the other half than [from], which is in one itself. Not just "beside": some apps start themselves
         * again when they open, "beside" and all, and would end up back in this half.
         */
        fun beside(from: Activity, side: Side, app: Intent) {
            val i = Intent(from, SideHop::class.java)
                .setFlags(STONE_FLAGS or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
                .putExtra(EXTRA_SIDE, side.name)
                .putExtra(EXTRA_HOME, app)
                .putExtra(EXTRA_IN_HALF, true)
                .putExtra(EXTRA_APP, true)
            runCatching { from.startActivity(i) }.onFailure { Log.w(TAG, "beside: ${it.message}") }
        }

        private fun started(i: Intent) = i.getLongExtra(EXTRA_STARTED, SystemClock.uptimeMillis())

        private fun Rect.box() = Box(left, top, right, bottom)

        /** Which half of the screen the window of [of] fills, or null if it isn't in one. */
        fun halfOf(of: WindowManager): Side? = halfOf(of.currentWindowMetrics.bounds.box(), of.maximumWindowMetrics.bounds.box())

        /** Which half of [screen] a window with [bounds] fills, or null if it isn't one. */
        fun halfOf(bounds: Box, screen: Box): Side? {
            val inside = bounds.left >= screen.left && bounds.top >= screen.top &&
                bounds.right <= screen.right && bounds.bottom <= screen.bottom
            if (bounds.width <= 0 || bounds.height <= 0 || bounds == screen || !inside) return null
            return when {
                bounds.height >= screen.height * 0.9f && bounds.width < screen.width * 0.95f ->
                    if (bounds.centerX < screen.centerX) Side.LEFT else Side.RIGHT
                bounds.width >= screen.width * 0.9f && bounds.height < screen.height * 0.95f ->
                    if (bounds.centerY < screen.centerY) Side.TOP else Side.BOTTOM
                else -> null
            }
        }
    }
}
