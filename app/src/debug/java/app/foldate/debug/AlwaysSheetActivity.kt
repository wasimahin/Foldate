// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.debug

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.GridLayout
import app.foldate.motion.AlwaysBack
import app.foldate.motion.AlwaysLook
import app.foldate.motion.AlwaysScene
import app.foldate.motion.AlwaysView
import app.foldate.motion.ClockFace
import app.foldate.motion.ClockFont
import app.foldate.motion.ClockWeight
import app.foldate.motion.CoverScreen
import app.foldate.motion.DateStyle
import app.foldate.motion.TextPlace
import app.foldate.motion.TextSide
import app.foldate.ui.PictureBox

/**
 * Debug builds only: many always-on cover screens at once, to look them over. `am start -n
 * app.foldate.dev/app.foldate.debug.AlwaysSheetActivity --es sheet scenes|faces|presets|text|tinted`.
 */
class AlwaysSheetActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        val bright = AlwaysLook(brightness = 1f)
        val looks = when (intent.getStringExtra("sheet")) {
            "faces" -> ClockFace.entries.map { bright.copy(back = AlwaysBack.BLACK, clock = it, seconds = true) }
            "presets" -> AlwaysLook.PRESETS.map { (_, p) -> p.copy(brightness = 1f, battery = true) }
            "tinted" -> AlwaysScene.entries.map { bright.copy(back = AlwaysBack.ANIMATED, scene = it, tint = 0xFFFF5A8A.toInt(), clock = ClockFace.LINE) }
            "text" -> ClockFont.entries.flatMap { font ->
                listOf(
                    bright.copy(
                        font = font, clock = ClockFace.LINE, weight = ClockWeight.THIN, clockSize = 1f, textSize = 1f, seconds = true, side = TextSide.RIGHT,
                        place = TextPlace.TOP, date = DateStyle.LONG, battery = true, alarm = true, message = "Back in five minutes, please wait here",
                    ),
                    bright.copy(
                        font = font, clock = ClockFace.STACKED, weight = ClockWeight.BOLD, clockSize = 1f, side = TextSide.LEFT, place = TextPlace.BOTTOM,
                        ink = 0xFF7EE0FF.toInt(), message = "Hello",
                    ),
                )
            }
            else -> AlwaysScene.entries.map { bright.copy(back = AlwaysBack.ANIMATED, scene = it, clock = ClockFace.NONE, date = DateStyle.OFF) }
        }
        val across = 5
        val grid = GridLayout(this).apply {
            columnCount = across
            setBackgroundColor(Color.DKGRAY)
        }
        val box = PictureBox(this, CoverScreen.ALWAYS_PICTURES)
        val w = resources.displayMetrics.widthPixels / across - 12
        for (look in looks) {
            val v = AlwaysView(this, box)
            v.look = look
            grid.addView(v, GridLayout.LayoutParams().apply {
                width = w
                height = w * 1972 / 1248
                setMargins(6, 6, 6, 6)
            })
            v.run(true)
        }
        setContentView(grid)
        window.insetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
