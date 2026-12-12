// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast

/**
 * Opens a pair side by side, then gets out of the way. It has no screen of its own.
 *
 * Android 12L and later put an app opened with "launch adjacent" next to the full-screen app that opened it. So
 * this opens the second app beside itself, then the first app in its own place, and closes. On the cover screen,
 * or where split screen isn't possible, the first app opens on its own.
 */
class PairActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            finish()
            return
        }
        val first = intent.getStringExtra(PairLauncher.EXTRA_FIRST)
        val second = intent.getStringExtra(PairLauncher.EXTRA_SECOND)
        val pm = packageManager
        val a = first?.let { pm.getLaunchIntentForPackage(it) }
        val b = second?.let { pm.getLaunchIntentForPackage(it) }
        if (a == null || b == null) {
            val missing = listOfNotNull(first.takeIf { a == null }, second.takeIf { b == null })
                .joinToString(" and ") { PairLauncher.label(this, it) }
            Toast.makeText(this, "Can't open $missing. Is it still installed?", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        b.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (resources.configuration.smallestScreenWidthDp < LARGE_SCREEN_DP) {
            // The cover screen: one app at a time.
            startActivity(a.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Toast.makeText(this, "Open your phone to see both apps side by side", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        firstApp = a
        secondApp = b
    }

    private var firstApp: Intent? = null
    private var secondApp: Intent? = null
    private var started = false

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        go()
    }

    override fun onResume() {
        super.onResume()
        // Some launches skip the enter animation; start anyway once this is on screen.
        window.decorView.postDelayed({ go() }, SHOWN_MS)
    }

    /** Split screen pairs with a window that's on screen, so this waits until it is. */
    private fun go() {
        if (started) return
        val a = firstApp ?: return
        val b = secondApp ?: return
        started = true
        try {
            startActivity(b.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT))
        } catch (e: Exception) {
            Log.w(TAG, "launch adjacent: ${e.message}")
        }
        // Once the split has formed, the first app takes this side, in its own task, so Recents keeps the pair.
        main.postDelayed({
            runCatching { startActivity(a.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { Log.w(TAG, "first app: ${it.message}") }
            finish()
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }, SETTLE_MS)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private companion object {
        const val TAG = "FoldateSplit"
        const val LARGE_SCREEN_DP = 600
        const val SETTLE_MS = 450L
        const val SHOWN_MS = 120L
    }
}
