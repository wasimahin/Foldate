// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.debug

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.GridLayout
import app.foldate.FoldateApp
import app.foldate.motion.AlwaysBack
import app.foldate.motion.AlwaysLook
import app.foldate.motion.AlwaysScene
import app.foldate.motion.AlwaysTurn
import app.foldate.motion.AlwaysView
import app.foldate.motion.ClockFace
import app.foldate.motion.ClockFont
import app.foldate.motion.ClockWeight
import app.foldate.motion.CoverScreen
import app.foldate.motion.DateStyle
import app.foldate.motion.TextPlace
import app.foldate.motion.TextSide
import app.foldate.motion.WidgetsAt
import app.foldate.motion.dayOf
import app.foldate.sound.ColorSpread
import app.foldate.sound.SoundAccent
import app.foldate.sound.SoundAt
import app.foldate.sound.SoundDesign
import app.foldate.sound.SoundLook
import app.foldate.sound.SoundPalette
import app.foldate.ui.PictureBox
import app.foldate.widgets.PlacedWidget
import app.foldate.widgets.own.Face
import app.foldate.widgets.own.Kind
import app.foldate.widgets.own.OwnSpec
import app.foldate.widgets.own.OwnView
import java.util.Calendar

/**
 * Debug builds only: many always-on cover screens at once, to look them over. `am start -n
 * app.foldate.dev/app.foldate.debug.AlwaysSheetActivity --es sheet scenes|sound|sounds|faces|presets|text|tinted|extras|mix`.
 */
class AlwaysSheetActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as FoldateApp).container
        window.setDecorFitsSystemWindows(false)
        val bright = AlwaysLook(brightness = 1f)
        val looks = when (intent.getStringExtra("sheet")) {
            "faces" -> ClockFace.entries.map { bright.copy(back = AlwaysBack.BLACK, clock = it, seconds = true) }
            "sound" -> SoundDesign.entries.map { d -> bright.copy(back = AlwaysBack.BLACK, music = true, sound = SoundLook().with(d), clock = ClockFace.NONE, date = DateStyle.OFF) }
            // The same ones with other options.
            "sounds" -> SoundDesign.entries.mapIndexed { i, d ->
                bright.copy(
                    back = AlwaysBack.BLACK, music = true, clock = ClockFace.NONE, date = DateStyle.OFF,
                    sound = SoundLook(
                        d, SoundPalette.entries[(i + 2) % 9], spread = ColorSpread.entries[(i + 1) % 3], size = 0.8f, detail = 0.15f, thickness = 0.85f,
                        at = SoundAt.entries[i % 3], mirror = false, caps = true, accent = SoundAccent.entries[1 + i % 3],
                    ),
                )
            }
            "modes" -> SoundLook.PRESETS.map { (_, s) -> bright.copy(back = AlwaysBack.BLACK, music = true, sound = s) }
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
            // With the widgets the user added to the cover screen.
            "extras" -> listOf(
                bright.copy(date = DateStyle.LONG),
                bright.copy(widgetsAt = WidgetsAt.TOP, clock = ClockFace.LINE, place = TextPlace.BOTTOM),
                bright.copy(back = AlwaysBack.ANIMATED, clock = ClockFace.NONE, date = DateStyle.OFF),
                bright.copy(turn = AlwaysTurn.RIGHT, clock = ClockFace.LINE),
                bright.copy(turn = AlwaysTurn.DOWN, place = TextPlace.TOP),
                bright.copy(zone = "Asia/Tokyo", countTo = dayOf(Calendar.getInstance()) + 12, countName = "Holiday", battery = true, date = DateStyle.LONG),
                bright.copy(zone = "Europe/Paris", side = TextSide.LEFT, message = "Hello there", textSize = 0.9f, clock = ClockFace.FLIP),
                bright.copy(back = AlwaysBack.BLACK, clock = ClockFace.DIAL, widgetsAt = WidgetsAt.TOP, brightness = 0.5f),
                bright.copy(clock = ClockFace.STACKED, clockSize = 1f, textSize = 1f, date = DateStyle.LONG, battery = true, zone = "Asia/Kolkata"),
                bright.copy(zone = "America/Argentina/Buenos_Aires", countTo = dayOf(Calendar.getInstance()) + 118, countName = "Grandmother's birthday", battery = true),
                bright.copy(clock = ClockFace.WORDS, side = TextSide.RIGHT, countTo = dayOf(Calendar.getInstance()) + 1, countName = ""),
            )
            // Every way to place the clock and widgets, then two sides and two turns.
            "places" -> TextPlace.entries.flatMap { p -> WidgetsAt.entries.map { bright.copy(place = p, widgetsAt = it) } } + listOf(
                bright.copy(side = TextSide.LEFT), bright.copy(side = TextSide.RIGHT, place = TextPlace.TOP),
                bright.copy(turn = AlwaysTurn.LEFT), bright.copy(turn = AlwaysTurn.RIGHT, widgetsAt = WidgetsAt.TOP),
            )
            "mix" -> MIXES.indices.map { i -> if (i in WITHOUT_TEXT) bright.copy(clock = ClockFace.NONE, date = DateStyle.OFF) else bright.copy(date = DateStyle.LONG, battery = i % 2 == 0, widgetsAt = WidgetsAt.entries[i / 3 % WidgetsAt.entries.size]) }
            else -> AlwaysScene.entries.map { bright.copy(back = AlwaysBack.ANIMATED, scene = it, clock = ClockFace.NONE, date = DateStyle.OFF) }
        }
        val across = 5
        val grid = GridLayout(this).apply {
            columnCount = across
            setBackgroundColor(Color.DKGRAY)
        }
        val box = PictureBox(this, CoverScreen.ALWAYS_PICTURES)
        val w = resources.displayMetrics.widthPixels / across - 12
        for ((i, look) in looks.withIndex()) {
            val v = AlwaysView(this, box, container.widgetFeed, preview = true).apply { demo = true }
            v.look = look
            if (intent.getStringExtra("sheet") == "extras") v.widgets = container.widgets.cover.value
            if (intent.getStringExtra("sheet") == "mix") v.widgets = mix(i)
            if (intent.getStringExtra("sheet") == "sounds" && intent.getBooleanExtra("widgets", false)) v.widgets = mix(0)
            if (intent.getStringExtra("sheet") == "places") v.widgets = mix(if (i % 4 < 2) 1 else 3)
            grid.addView(v, GridLayout.LayoutParams().apply {
                width = w
                height = w * 1972 / 1248
                setMargins(6, 6, 6, 6)
            })
            v.run(true)
            sampled(v)
        }
        setContentView(grid)
        window.insetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** Foldate's own widgets, in combinations people make. */
    private fun mix(i: Int): List<PlacedWidget> = MIXES[i].split(' ').mapIndexed { n, one ->
        val (face, size) = one.split(':')
        val f = Face.valueOf(face)
        val today = dayOf(Calendar.getInstance())
        PlacedWidget(
            -(i * 10 + n + 1), OwnSpec.PROVIDER, size[0].digitToInt(), size[2].digitToInt(),
            own = OwnSpec(Kind.entries.first { f in it.faces }, f, day = today + 23, name = "Lisbon", from = today - 40),
        )
    }

    private fun sampled(view: View) {
        if (view is OwnView) view.sample = true
        if (view is ViewGroup) for (i in 0 until view.childCount) sampled(view.getChildAt(i))
    }

    private companion object {
        val MIXES = listOf(
            "FILL:2x2 DATE:2x2",
            "COUNT:2x2 BATTERY_RING:1x1 DATE:1x1",
            "CALENDAR_WEEK:4x2 NUMBER:2x2 SHAPES:2x2",
            "BAR:4x1 COUNT_RING:2x2",
            "CLOCK_DIAL:2x2 FILL:2x2 MONTH:2x2 COUNT:2x2",
            "NUMBER:2x2",
            "BATTERY_RING:1x1 DATE:1x1 COUNT:1x1 CLOCK_DIAL:1x1",
            "COUNT:2x2 FILL:2x1 DATE:2x1",
            "FOLDS_WEEK:4x2 COUNT:2x1",
            "SHARE:3x1 DATE:1x1 HINGE_DIAL:2x2",
        )
        val WITHOUT_TEXT = setOf(4, 7, 9)
    }
}
