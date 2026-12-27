// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.debug

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import app.foldate.FoldateApp
import app.foldate.motion.dayOf
import app.foldate.widgets.PlacedWidget
import app.foldate.widgets.own.Kind
import app.foldate.widgets.own.OwnLook
import app.foldate.widgets.own.OwnSpec
import app.foldate.widgets.own.OwnView
import java.util.Calendar

/**
 * Debug builds only: Foldate's own widgets side by side, to look them over. `am start -n
 * app.foldate.dev/app.foldate.debug.OwnSheetActivity --es kinds CLOCK,YEAR --es look Paper --es sizes 2x2,4x1 --ei cell 60
 * --ez words false`. Without `sizes`, each design is at its own.
 */
class OwnSheetActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val source = (application as FoldateApp).container.widgetFeed.own
        window.setDecorFitsSystemWindows(false)
        val kinds = intent.getStringExtra("kinds")?.split(',')?.map { Kind.valueOf(it) } ?: Kind.entries
        val looks = (intent.getStringExtra("look") ?: "Quiet").split(',').map { name -> OwnLook.PRESETS.first { it.first == name }.second }
            .map { it.copy(words = intent.getBooleanExtra("words", true)) }
        val sizes = intent.getStringExtra("sizes")?.split(',')?.map { s -> s.split('x').let { it[0].toInt() to it[1].toInt() } }
        val today = dayOf(Calendar.getInstance())
        var id = 0
        val all = looks.flatMap { look ->
            kinds.flatMap { kind ->
                kind.faces.flatMap { face ->
                    (sizes?.filter { (w, h) -> face.suits(w, h) && w >= kind.leastW && h <= kind.mostH } ?: listOf(face.w to face.h)).map { (w, h) ->
                        val spec = OwnSpec(kind, face, look, day = today + intent.getIntExtra("days", 23), name = "Lisbon", from = today - 40)
                        PlacedWidget(--id, OwnSpec.PROVIDER, w, h, own = spec)
                    }
                }
            }
        }
        val density = resources.displayMetrics.density
        val cell = intent.getIntExtra("cell", 60) * density
        val gap = 10f * density * cell / (75 * density)
        val across = ((resources.displayMetrics.widthPixels - 2 * gap) / (cell + gap)).toInt()
        val page = FrameLayout(this)
        page.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF3D2A6B.toInt(), 0xFF6B4A8C.toInt(), 0xFFC97B7B.toInt()))
        // Rows, filled in order.
        var x = 0
        var y = 0
        var high = 0
        for (one in all) {
            if (x + one.w > across) { x = 0; y += high; high = 0 }
            val view = OwnView(this, source, one).apply { sample = true }
            page.addView(view, FrameLayout.LayoutParams((cell * one.w + gap * (one.w - 1)).toInt(), (cell * one.h + gap * (one.h - 1)).toInt()).apply {
                leftMargin = (gap + x * (cell + gap)).toInt()
                topMargin = (gap + y * (cell + gap)).toInt()
            })
            x += one.w
            high = maxOf(high, one.h)
        }
        setContentView(page)
        window.insetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
