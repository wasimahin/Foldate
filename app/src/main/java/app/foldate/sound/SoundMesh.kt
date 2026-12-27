// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.sound

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Long curved shapes from left to right, as triangles. A [android.graphics.Path] this size is cut into triangles anew for
 * every frame, which takes several times as long as everything else about it; here they're known already.
 *
 * What's added first is drawn first. Edges fade out over about a pixel, so they're smooth.
 */
internal class SoundMesh {
    private var points = FloatArray(8_192)
    private var colors = IntArray(4_096)
    private var order = ShortArray(24_576)
    private var made = 0
    private var ordered = 0
    private val paint = Paint().apply { color = Color.WHITE }

    fun clear() {
        made = 0
        ordered = 0
    }

    /** Everything between two lines through [n] points, in the colors its top and bottom have. */
    fun fill(n: Int, x: FloatArray, top: FloatArray, bottom: FloatArray, above: Int, below: Int = above) {
        room(n, 2)
        for (k in 0 until n) {
            if (k < n - 1) join(made, 2, 2)
            add(x[k], top[k], above)
            add(x[k], max(top[k], bottom[k]), below)
        }
    }

    /** A line through [n] points, [thick] wide. */
    fun line(n: Int, x: FloatArray, y: FloatArray, thick: Float, color: Int) {
        room(n, 4)
        // Thinner than a pixel is a pixel that's fainter.
        val half = max(thick, 1f) / 2
        val alpha = (Color.alpha(color) * min(1f, thick)).toInt()
        val full = (color and 0xFFFFFF) or (alpha shl 24)
        val none = color and 0xFFFFFF
        for (k in 0 until n) {
            val a = max(0, k - 1)
            val b = min(n - 1, k + 1)
            val slope = (y[b] - y[a]) / max(0.01f, x[b] - x[a])
            // As wide across a steep part as along a flat one.
            val steep = min(STEEPEST, sqrt(1 + slope * slope))
            if (k < n - 1) join(made, 4, 4)
            add(x[k], y[k] - (half + 0.5f) * steep, none)
            add(x[k], y[k] - (half - 0.5f) * steep, full)
            add(x[k], y[k] + (half - 0.5f) * steep, full)
            add(x[k], y[k] + (half + 0.5f) * steep, none)
        }
    }

    fun draw(canvas: Canvas) {
        if (ordered == 0) return
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, made * 2, points, 0, null, 0, colors, 0, order, 0, ordered, paint)
    }

    private fun add(x: Float, y: Float, color: Int) {
        points[made * 2] = x
        points[made * 2 + 1] = y
        colors[made++] = color
    }

    /** Two triangles for each piece between this column of [high] points, from [first] on, and the next, [step] further. */
    private fun join(first: Int, high: Int, step: Int) {
        for (i in first until first + high - 1) {
            order[ordered++] = i.toShort()
            order[ordered++] = (i + 1).toShort()
            order[ordered++] = (i + step).toShort()
            order[ordered++] = (i + 1).toShort()
            order[ordered++] = (i + step + 1).toShort()
            order[ordered++] = (i + step).toShort()
        }
    }

    private fun room(n: Int, high: Int) {
        val most = made + n * high
        check(most <= 0xFFFF) { "too many points" }
        if (most > colors.size) {
            colors = colors.copyOf(most * 2)
            points = points.copyOf(most * 4)
        }
        val orders = ordered + n * (high - 1) * 6
        if (orders > order.size) order = order.copyOf(orders * 2)
    }

    companion object {
        private const val STEEPEST = 5f

        /** How high a soft curve through [values] is at [at], counted in values. */
        fun soft(values: FloatArray, count: Int, at: Float): Float {
            val i = (at + 0.5f).toInt().coerceIn(0, count - 1)
            val f = at - i + 0.5f
            val before = values[max(0, i - 1)]
            val after = values[min(count - 1, i + 1)]
            return 0.5f * (1 - f) * (1 - f) * before + (0.5f + f * (1 - f)) * values[i] + 0.5f * f * f * after
        }
    }
}
