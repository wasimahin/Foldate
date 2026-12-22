// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.lab

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import app.foldate.motion.Crease
import app.foldate.motion.BlurRoute
import app.foldate.motion.VeilFrame
import app.foldate.motion.VeilLook
import app.foldate.motion.VeilOverlay
import app.foldate.motion.VeilPhase
import app.foldate.motion.VeilStyle
import app.foldate.motion.palette

/**
 * Plays glass over the screen for a few seconds through one way of blurring, to see which this phone can do:
 * doors parting slowly, then a circle opening. Any touch stops it. Main thread only.
 */
class GlassBlurTest(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val doors = VeilLook(style = VeilStyle.DOORS, glass = true)
    private val iris = VeilLook(style = VeilStyle.IRIS, glass = true)
    private val palettes = listOf(doors, iris).associateWith { it.palette(app) }
    private var overlay: VeilOverlay? = null
    private var started = 0L
    private var done: ((String) -> Unit)? = null

    fun play(route: BlurRoute?, onDone: (String) -> Unit) {
        stop()
        if (!Settings.canDrawOverlays(app)) {
            onDone("Foldate needs Display over other apps for this test.")
            return
        }
        val ov = VeilOverlay(app, Crease(app), {}, { main.post { finish() } })
        ov.forcedRoute = route
        try {
            ov.attach()
        } catch (e: Exception) {
            onDone("Couldn't show the test: ${e.message}")
            return
        }
        overlay = ov
        done = onDone
        started = SystemClock.uptimeMillis()
        Choreographer.getInstance().postFrameCallback(frame)
    }

    fun stop() {
        done = null
        finish()
    }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val ov = overlay ?: return
            val t = (SystemClock.uptimeMillis() - started) / 1000f
            if (t >= TOTAL) {
                finish()
                return
            }
            val look = if (t < SWITCH) doors else iris
            val p = if (t < SWITCH) 0.04f + 0.56f * ease(t / SWITCH) else 0.8f * ease((t - SWITCH) / (TOTAL - SWITCH))
            ov.show(VeilFrame(true, true, p, VeilPhase.FOLLOWING, look, speed = 0.25f), palettes.getValue(look))
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun finish() {
        val ov = overlay ?: return
        overlay = null
        Choreographer.getInstance().removeFrameCallback(frame)
        val route = ov.blurRoute
        ov.detach()
        done?.invoke("Blur: $route")
        done = null
    }

    private fun ease(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private companion object {
        const val SWITCH = 2.6f
        const val TOTAL = 5.4f
    }
}
