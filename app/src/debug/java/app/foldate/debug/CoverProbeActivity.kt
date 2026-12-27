// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.debug

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Display
import app.foldate.FoldateApp
import app.foldate.motion.CoverScreen
import app.foldate.motion.AlwaysBack
import app.foldate.motion.AlwaysTurn
import app.foldate.motion.CoverLook
import app.foldate.motion.CoverStyle
import app.foldate.motion.coverLightFor
import app.foldate.motion.coverOpenFor
import app.foldate.sound.SoundDesign
import app.foldate.sound.WhenQuiet
import app.foldate.sound.WhilePlaying
import app.foldate.split.SplitAccess

/**
 * Debug builds only: draws [CoverScreen] on any second display, for checking it on the emulator, which can't light
 * both panels. `am start -n app.foldate.dev/app.foldate.debug.CoverProbeActivity --ef angle 60 [--ei seconds 5]`, or with
 * `--ez always true [--es turn RIGHT] [--es back ANIMATED] [--es design RING] [--es quiet HIDE] [--es beside ALL]` the always-on cover screen as it's set up in Foldate.
 */
class CoverProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("always", false)) return always()
        val container = (application as FoldateApp).container
        val cover = CoverScreen(this, container.widgetFeed, container.sound, anyDisplay = true)
        val type = runCatching { Display::class.java.getMethod("getType").invoke(display) }.getOrElse { it.toString() }
        val t0 = System.nanoTime()
        val error = cover.attach()
        val ms = (System.nanoTime() - t0) / 1_000_000
        Log.i("FoldateProbe", "cover: ${error ?: "drawing on display ${cover.displayId}"}, $ms ms, main display type $type")
        val look = CoverLook(
            style = CoverStyle.valueOf(intent.getStringExtra("style") ?: "GLOW"),
            color = intent.getStringExtra("color")?.toLong(16)?.toInt(),
        )
        val open = coverOpenFor(intent.getFloatExtra("angle", 0f))
        cover.show(look, open, coverLightFor(open, look))
        if (look.style == CoverStyle.APP) {
            val main = Handler(Looper.getMainLooper())
            SplitAccess.running()?.picture { bitmap ->
                main.post {
                    val took = (System.nanoTime() - t0) / 1_000_000
                    Log.i("FoldateProbe", "picture: ${bitmap?.let { "${it.width}x${it.height}" }}, $took ms")
                    if (bitmap != null) cover.picture(bitmap, intent.getBooleanExtra("folding", false))
                    repeat(12) { i -> main.postDelayed({ cover.show(look, open, coverLightFor(open, look)) }, i * 16L) }
                }
            } ?: Log.i("FoldateProbe", "picture: Foldate split screen is off")
        }
        Handler(Looper.getMainLooper()).postDelayed({
            cover.detach()
            Log.i("FoldateProbe", "cover: removed")
            finish()
        }, intent.getIntExtra("seconds", 5) * 1_000L)
    }

    /** The always-on cover screen, on a thread of its own as in [app.foldate.motion.MotionService]. */
    private fun always() {
        val container = (application as FoldateApp).container
        val thread = HandlerThread("foldate-probe").apply { start() }
        val handler = Handler(thread.looper)
        var cover: CoverScreen? = null
        handler.post {
            val c = CoverScreen(this, container.widgetFeed, container.sound, anyDisplay = true).also { cover = it }
            Log.i("FoldateProbe", "cover: ${c.attach() ?: "drawing on display ${c.displayId}"}")
            var always = container.motion.settings.settings.value.always
            intent.getStringExtra("turn")?.let { always = always.copy(turn = AlwaysTurn.valueOf(it)) }
            intent.getStringExtra("back")?.let { always = always.copy(back = AlwaysBack.valueOf(it)) }
            intent.getStringExtra("design")?.let { always = always.copy(music = true, sound = always.sound.with(SoundDesign.valueOf(it))) }
            intent.getStringExtra("quiet")?.let { always = always.copy(sound = always.sound.copy(quiet = WhenQuiet.valueOf(it))) }
            intent.getStringExtra("beside")?.let { always = always.copy(sound = always.sound.copy(beside = WhilePlaying.valueOf(it))) }
            c.show(CoverLook(), 1f, 1f, always, 1f, container.widgets.cover.value)
        }
        handler.postDelayed({
            cover?.detach()
            Log.i("FoldateProbe", "cover: removed")
            thread.quitSafely()
            runOnUiThread { finish() }
        }, intent.getIntExtra("seconds", 5) * 1_000L)
    }
}
