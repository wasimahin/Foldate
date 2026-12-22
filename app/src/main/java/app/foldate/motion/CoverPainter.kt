// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import app.foldate.split.WallpaperWash
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Draws a [CoverLook]: the cover screen's own window uses it, and so does its preview in Foldate. Held like a book,
 * the hinge is along the cover screen's left edge, so everything leans that way as the phone opens.
 *
 * [open] runs from 0 (shut) to 1 (open) with the hinge; `light` is how bright the screen is.
 */
class CoverPainter(private val wash: WallpaperWash) {
    private class Glow(val color: Int, val alpha: Float, val x: Float, val y: Float, val reach: Float, val pull: Float) {
        val paint = Paint()
    }

    private var glows = emptyList<Glow>()
    private val hinge = Paint()
    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private var base = 0
    private var madeFor: CoverLook? = null
    private var madeW = 0f
    private var madeH = 0f

    private fun prepare(look: CoverLook, w: Float, h: Float) {
        if (look == madeFor && w == madeW && h == madeH) return
        madeFor = look
        madeW = w
        madeH = h
        val c = look.color
        base = if (c == null) wash.base.toArgb() else mix(c, Color.BLACK, 0.72f)
        // The same light as Side Home's backdrop, or three shades of the chosen color.
        glows = listOf(
            Glow(if (c == null) wash.first.toArgb() else mix(c, Color.WHITE, 0.08f), 0.78f, 0.18f, 0.22f, 0.52f, 0.10f),
            Glow(if (c == null) wash.second.toArgb() else turn(c, 28f), 0.70f, 0.86f, 0.78f, 0.50f, 0.62f),
            Glow(if (c == null) wash.third.toArgb() else turn(c, -28f), 0.50f, 0.62f, 0.08f, 0.36f, 0.40f),
        )
        val r = hypot(w, h)
        for (g in glows) {
            // Centered on 0, 0 and moved into place when drawn, so nothing is made per frame.
            g.paint.shader = RadialGradient(0f, 0f, r * g.reach, alpha(g.color, g.alpha), alpha(g.color, 0f), Shader.TileMode.CLAMP)
        }
        // It falls off in a curve: a straight fade would show a line where it ends.
        val stops = FloatArray(HINGE_STOPS) { it / (HINGE_STOPS - 1f) }
        val colors = IntArray(HINGE_STOPS) {
            val left = 1f - stops[it]
            alpha(Color.WHITE, HINGE_LIGHT * left * left * left)
        }
        hinge.shader = LinearGradient(0f, 0f, w * HINGE_REACH, 0f, colors, stops, Shader.TileMode.CLAMP)
    }

    /** Everything under the app picture. */
    fun drawBack(canvas: Canvas, w: Float, h: Float, look: CoverLook, open: Float) {
        prepare(look, w, h)
        if (look.style == CoverStyle.COLOR) {
            canvas.drawColor(look.color ?: wash.first.toArgb())
            return
        }
        canvas.drawColor(base)
        val r = hypot(w, h)
        for (g in glows) {
            // The lights drift into the hinge and swell, as if pouring through to the inner screen.
            val x = w * g.x * (1f - g.pull * open * look.drift * 1.4f)
            val swell = 1f + 0.35f * open * look.drift
            val save = canvas.save()
            canvas.translate(x, h * g.y)
            canvas.scale(swell, swell)
            canvas.drawCircle(0f, 0f, r * g.reach, g.paint)
            canvas.restoreToCount(save)
        }
    }

    /** The app picture, filling the screen and growing out of the hinge. Blurring it is up to the caller. */
    fun drawPicture(canvas: Canvas, w: Float, h: Float, look: CoverLook, open: Float, picture: Bitmap, shown: Float) {
        val fill = max(w / picture.width, h / picture.height)
        val grow = 1f + PICTURE_GROW * open * look.drift
        val s = fill * grow
        matrix.setScale(s, s)
        // From the hinge's side; anything cut off to fit is cut from the outer edge.
        matrix.postTranslate(0f, (h - picture.height * s) / 2f)
        picturePaint.alpha = (shown.coerceIn(0f, 1f) * 255).roundToInt()
        canvas.drawBitmap(picture, matrix, picturePaint)
    }

    /** The light along the hinge and the dimming, over everything else. */
    fun drawFront(canvas: Canvas, w: Float, h: Float, look: CoverLook, open: Float, light: Float) {
        prepare(look, w, h)
        val glow = look.hinge * (0.35f + 0.65f * open)
        if (glow > 0f) {
            hinge.alpha = (glow.coerceIn(0f, 1f) * 255).roundToInt()
            canvas.drawRect(0f, 0f, w * HINGE_REACH, h, hinge)
        }
        canvas.drawColor(Color.argb(((1f - light) * 255).roundToInt().coerceIn(0, 255), 0, 0, 0))
    }

    companion object {
        /** The light along the hinge: how far across the screen it reaches, and how strong it is at the edge. */
        private const val HINGE_REACH = 0.5f
        private const val HINGE_LIGHT = 0.9f
        private const val HINGE_STOPS = 9

        /** How much bigger the app picture gets by the time the phone is open, with the most movement. */
        private const val PICTURE_GROW = 0.5f

        /** The strongest blur, as a share of the screen's shorter side. */
        private const val MAX_BLUR = 0.09f

        /**
         * The app picture's blur in pixels. An opening starts from the app exactly as it was, so there it starts
         * sharp. A fold ends on the app laid out for the other screen, so its picture never gets quite sharp.
         */
        fun blurPx(look: CoverLook, open: Float, folding: Boolean, w: Float, h: Float): Float {
            val least = if (folding) 0.3f else 0f
            return minOf(w, h) * MAX_BLUR * look.blur * (least + (1f - least) * open)
        }

        private fun alpha(color: Int, a: Float) =
            Color.argb((a * 255).roundToInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

        private fun mix(a: Int, b: Int, t: Float) = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).roundToInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).roundToInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).roundToInt(),
        )

        /** The same color, [degrees] around the color wheel. */
        private fun turn(color: Int, degrees: Float): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            hsv[0] = (hsv[0] + degrees + 360f) % 360f
            return Color.HSVToColor(hsv)
        }
    }
}
