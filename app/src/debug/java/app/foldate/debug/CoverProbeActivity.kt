// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.debug

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import app.foldate.FoldateApp
import app.foldate.motion.CoverScreen
import app.foldate.motion.CoverLook
import app.foldate.motion.CoverStyle
import app.foldate.motion.coverLightFor
import app.foldate.motion.coverOpenFor
import app.foldate.split.SplitAccess

/**
 * Debug builds only: draws [CoverScreen] on any second display, for checking it on the emulator, which can't light
 * both panels. `am start -n app.foldate.dev/app.foldate.debug.CoverProbeActivity --ef angle 60 [--ei seconds 5]`, or with
 * `--ez always true` the always-on cover screen as it's set up in Foldate.
 */
class CoverProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cover = CoverScreen(this, anyDisplay = true)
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
        if (intent.getBooleanExtra("always", false)) {
            cover.show(look, 1f, 1f, (application as FoldateApp).container.motion.settings.settings.value.always, 1f)
        } else {
            cover.show(look, open, coverLightFor(open, look))
        }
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
}
