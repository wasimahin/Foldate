// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.debug

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import app.foldate.split.Side
import app.foldate.split.SideHomeActivity

/**
 * Debug builds only: a see-through stepping stone, for finding out where launches land in a split without Shizuku.
 * Over adb: `am start -n app.foldate/.debug.HopProbeActivity -f <flags> --es side LEFT|RIGHT [--ei next 0x1000]
 * [--el delay 0] [--es pkg <pkg>]`. It logs where it sits, then opens Side Home (or <pkg>) with the `next` flags
 * and closes.
 */
class HopProbeActivity : Activity() {
    private var went = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        report("create")
        if (intent.getLongExtra("delay", -1L) >= 0) {
            window.decorView.postDelayed({ go() }, intent.getLongExtra("delay", 0L))
        }
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        report("entered")
        if (intent.getLongExtra("delay", -1L) < 0) go()
    }

    override fun onResume() {
        super.onResume()
        report("resume")
    }

    private fun go() {
        if (went) return
        went = true
        val side = Side.valueOf(intent.getStringExtra("side") ?: "RIGHT")
        val pkg = intent.getStringExtra("pkg")
        val hops = intent.getIntExtra("hops", 1)
        val next = when {
            // Another stepping stone, which carries on with one hop fewer.
            hops > 1 -> Intent(intent).setClass(this, HopProbeActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra("hops", hops - 1)
            pkg != null -> packageManager.getLaunchIntentForPackage(pkg)!!
            else -> SideHomeActivity.intent(this, side)
        }
        val flags = intent.getIntExtra("next", Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        next.addFlags(flags)
        runCatching { startActivity(next) }.onFailure { Log.w(TAG, "launch: $it") }
        Log.i(TAG, "launched ${if (hops > 1) "hop" else pkg ?: "side home"} flags=0x${Integer.toHexString(next.flags)}")
        if (intent.getBooleanExtra("finish", true)) {
            finish()
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
    }

    private fun report(why: String) {
        Log.i(TAG, "$why task=$taskId multi=$isInMultiWindowMode bounds=${windowManager.currentWindowMetrics.bounds}")
    }

    private companion object {
        const val TAG = "FoldateHop"
    }
}
