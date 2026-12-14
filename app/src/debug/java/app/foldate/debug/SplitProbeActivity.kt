// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.debug

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.widget.TextView
import app.foldate.split.AppPair
import app.foldate.split.PairLauncher
import app.foldate.split.Side
import app.foldate.split.SideHomeActivity
import app.foldate.split.SideHop
import app.foldate.split.SplitAccess
import app.foldate.FoldateApp
import app.foldate.split.first

/**
 * Debug builds only. Over adb: `am start -n app.foldate/.debug.SplitProbeActivity --es launch <pkg>
 * [--ez adjacent true] [--ez newtask true] [--el delay 600] [--ez finish true] [--es then <pkg>]`.
 * It shows where it sits, launches what it's told after the delay, and logs its window bounds under FoldateProbe.
 */
class SplitProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            text = "Split probe"
            textSize = 28f
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(59, 76, 224))
            setTextColor(Color.WHITE)
        })
        run(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        run(intent)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        super.onMultiWindowModeChanged(isInMultiWindowMode)
        report("multiWindowChanged")
    }

    private fun report(why: String) {
        val b = windowManager.currentWindowMetrics.bounds
        Log.i(TAG, "$why task=$taskId multi=$isInMultiWindowMode bounds=$b")
    }

    private fun run(i: Intent) {
        // `--es sidehome LEFT|RIGHT --es other <pkg> [--es previous <pkg>]`: Side Home beside <pkg>, the no-Shizuku way.
        i.getStringExtra("sidehome")?.let { sideName ->
            val side = Side.valueOf(sideName)
            val other = i.getStringExtra("other")
            val home = SideHomeActivity.intent(this, side, other = other, previous = i.getStringExtra("previous"))
            if (side.first) PairLauncher.openSides(this, firstIntent = home, secondPkg = other)
            else PairLauncher.openSides(this, firstPkg = other, secondIntent = home)
            finish()
            return
        }
        // `--es reform <pkg> --es side LEFT [--es previous <pkg>]`: Side Home re-forms the split around itself.
        i.getStringExtra("reform")?.let { other ->
            val side = Side.valueOf(i.getStringExtra("side") ?: "LEFT")
            startActivity(SideHomeActivity.intent(this, side, other = other, previous = i.getStringExtra("previous"), reformWith = other))
            finish()
            return
        }
        // `--es pair <first>,<second>`: a pair as the Split tab or a shortcut opens it.
        i.getStringExtra("pair")?.let { spec ->
            val (first, second) = spec.split(',')
            PairLauncher.open(this, AppPair(first.trim(), second.trim()))
            finish()
            return
        }
        // `--ez duo true`: two Side Homes side by side.
        if (i.getBooleanExtra("duo", false)) {
            PairLauncher.openSides(
                this,
                firstIntent = SideHomeActivity.intent(this, Side.LEFT),
                secondIntent = SideHomeActivity.intent(this, Side.RIGHT),
            )
            finish()
            return
        }
        // `--ez divider true`: the split divider's labelled controls, as Foldate's accessibility service sees them.
        if (i.getBooleanExtra("divider", false)) {
            Log.i("FoldateProbe", "divider: ${SplitAccess.running()?.dividerActions() ?: "no accessibility service"}")
            finish()
            return
        }
        // `--ez tileon true|false [--es placement HOP|DROP] [--ez hopmiss true|false]`: as if the Side Home tile were
        // (or weren't) in Quick Settings, so the accessibility service follows the screen; and how it places Side Home.
        if (i.hasExtra("tileon")) {
            val c = (application as FoldateApp).container
            c.sideHome.setTile(i.getBooleanExtra("tileon", true))
            i.getStringExtra("placement")?.let { c.sideHome.placement = SplitAccess.Placement.valueOf(it) }
            if (i.hasExtra("hopmiss")) SideHop.missForTesting = i.getBooleanExtra("hopmiss", false)
            Log.i("FoldateProbe", "tile=${c.sideHome.state.value.tile} placement=${c.sideHome.placement} access=${SplitAccess.running() != null}")
            finish()
            return
        }
        // `--ez beside true`: what tapping the Side Home tile does, without Quick Settings.
        if (i.getBooleanExtra("beside", false)) {
            SplitAccess.running()?.besideCurrent() ?: Log.w("FoldateProbe", "no accessibility service")
            finish()
            return
        }
        // `--ez sidehomefull true`: Side Home full screen, for moving by hand with `wm shell splitscreen moveToSideStage`.
        if (i.getBooleanExtra("sidehomefull", false)) {
            startActivity(SideHomeActivity.intent(this, Side.valueOf(i.getStringExtra("side") ?: "LEFT"), other = i.getStringExtra("other")))
            finish()
            return
        }
        val pkg = i.getStringExtra("launch") ?: return report("idle")
        val delay = i.getLongExtra("delay", 600)
        window.decorView.postDelayed({
            report("before")
            val target = packageManager.getLaunchIntentForPackage(pkg) ?: return@postDelayed
            var flags = 0
            if (i.getBooleanExtra("newtask", true)) flags = flags or Intent.FLAG_ACTIVITY_NEW_TASK
            if (i.getBooleanExtra("adjacent", false)) flags = flags or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
            target.addFlags(flags)
            runCatching { startActivity(target) }.onFailure { Log.w(TAG, "launch failed: $it") }
            Log.i(TAG, "launched $pkg flags=0x${Integer.toHexString(flags)}")
            val then = i.getStringExtra("then")
            if (then != null) {
                window.decorView.postDelayed({
                    packageManager.getLaunchIntentForPackage(then)?.let {
                        runCatching { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        Log.i(TAG, "then launched $then")
                    }
                    if (i.getBooleanExtra("finish", false)) finish()
                }, i.getLongExtra("thenDelay", 450))
            } else if (i.getBooleanExtra("finish", false)) {
                finish()
            }
        }, delay)
    }

    private companion object {
        const val TAG = "FoldateProbe"
    }
}
