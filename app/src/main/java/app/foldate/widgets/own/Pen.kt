// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal enum class At { LEFT, MIDDLE, RIGHT }

/**
 * What every widget is drawn with, in units of about a dp: a widget two cells across is about 160 wide. [w] and [h] are the
 * widget's size in them.
 */
internal class Pen {
    lateinit var canvas: Canvas
    lateinit var look: OwnLook
    lateinit var colors: Palette
    var w = 0f
    var h = 0f

    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = Rect()
    private val box = RectF()
    private val faces = HashMap<Pair<Lettering, Int>, Typeface>()
    private val caps = HashMap<Lettering, Float>()

    // ── The big thing ────────────────────────────────────────────────────────

    private fun face(weight: Int): Typeface {
        val real = (weight + look.thickness.add).coerceIn(100, 900)
        return faces.getOrPut(look.lettering to real) { Typeface.create(Typeface.create(look.lettering.family, Typeface.NORMAL), real, false) }
    }

    /** How tall figures are for a text size of 1. Fonts differ in this, and the figures' height is what the layout is about. */
    private val capOf: Float
        get() = caps.getOrPut(look.lettering) {
            text.typeface = Typeface.create(look.lettering.family, Typeface.NORMAL)
            text.textSize = 1_000f
            text.getTextBounds("0", 0, 1, bounds)
            (-bounds.top / 1_000f).takeIf { it > 0.3f } ?: 0.71f
        }

    private fun dotted(s: String) = look.lettering == Lettering.DOTS && DotFont.has(s)

    private fun ready(cap: Float, weight: Int) {
        val round = look.lettering == Lettering.ROUND
        text.typeface = face(if (round) weight - 150 else weight)
        text.textSize = cap / capOf
        text.letterSpacing = if (look.lettering == Lettering.MONO) -0.035f else -0.02f
        // The phone has no rounded font every app can count on, so a round pen goes over the edges of its usual one.
        text.style = if (round) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
        text.strokeWidth = if (round) cap * 0.075f else 0f
        text.strokeJoin = Paint.Join.ROUND
    }

    fun bigWidth(s: String, cap: Float, weight: Int = 600): Float {
        if (dotted(s)) return cap / DotFont.ROWS * (DotFont.columns(s) - 0.1f)
        ready(cap, weight)
        return text.measureText(s)
    }

    /**
     * The one big thing, in the chosen lettering: figures [cap] tall, standing on [base], and smaller if they'd be wider than
     * [room]. Returns how wide it came out.
     */
    fun big(
        s: String, x: Float, base: Float, cap: Float, weight: Int = 600, at: At = At.LEFT, color: Int = colors.ink, room: Float = Float.MAX_VALUE,
    ): Float {
        val natural = bigWidth(s, cap, weight)
        val scale = min(1f, room / max(1f, natural))
        val size = cap * scale
        val width = natural * scale
        val left = when (at) {
            At.LEFT -> x
            At.MIDDLE -> x - width / 2f
            At.RIGHT -> x - width
        }
        if (dotted(s)) {
            val step = size / DotFont.ROWS
            fill.color = color
            // Small lettering is thicker, or it would fade away.
            val r = step * (0.41f + look.thickness.add / 3_000f + ((SMALL_STEP - step) * 0.05f).coerceIn(0f, 0.09f)).coerceAtMost(0.52f)
            DotFont.each(s) { col, row -> canvas.drawCircle(left + (col + 0.5f) * step, base - size + (row + 0.5f) * step, r, fill) }
            return width
        }
        ready(size, weight)
        text.color = color
        // Large figures have a little room at their left, which would leave them out of line with the small text.
        val inset = if (at == At.LEFT) { text.getTextBounds(s, 0, s.length, bounds); min(0f, -bounds.left.toFloat()) * 0.8f } else 0f
        canvas.drawText(s, left + inset, base, text)
        return width
    }

    // ── Small text ───────────────────────────────────────────────────────────

    private fun small(size: Float, weight: Int) {
        text.typeface = plain.getOrPut(weight) { Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), weight, false) }
        text.textSize = size
        text.letterSpacing = 0f
        text.style = Paint.Style.FILL
    }

    private val plain = HashMap<Int, Typeface>()

    fun smallWidth(s: String, size: Float, weight: Int = 500): Float {
        small(size, weight)
        return text.measureText(s)
    }

    /** The first of [options] that can be read whole in [room], or the last. */
    fun fitting(room: Float, weight: Int, vararg options: String): String =
        options.firstOrNull { smallWidth(it, LEAST_TEXT, weight) <= room } ?: options.last()

    /** Small text on [base], always in the phone's own font. It shrinks a little to fit [room], and is cut short after that. */
    fun small(
        s: String, x: Float, base: Float, size: Float = 13f, weight: Int = 500, at: At = At.LEFT, color: Int = colors.ink, alpha: Float = 1f,
        room: Float = Float.MAX_VALUE,
    ) {
        small(size, weight)
        var shown = s
        val natural = text.measureText(s)
        if (natural > room) {
            text.textSize = max(min(size, LEAST_TEXT), size * room / natural)
            shown = TextUtils.ellipsize(s, text, room, TextUtils.TruncateAt.END).toString()
        }
        text.color = fade(color, alpha)
        val width = text.measureText(shown)
        canvas.drawText(shown, if (at == At.LEFT) x else if (at == At.MIDDLE) x - width / 2f else x - width, base, text)
    }

    // ── Shapes ───────────────────────────────────────────────────────────────

    fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int = colors.ink, alpha: Float = 1f) {
        if (w <= 0f || h <= 0f) return
        fill.color = fade(color, alpha)
        val round = min(r, min(w, h) / 2f)
        canvas.drawRoundRect(x, y, x + w, y + h, round, round, fill)
    }

    fun circle(x: Float, y: Float, r: Float, color: Int = colors.ink, alpha: Float = 1f) {
        fill.color = fade(color, alpha)
        canvas.drawCircle(x, y, r, fill)
    }

    fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = 2f, color: Int = colors.ink, alpha: Float = 1f) {
        stroke.strokeWidth = width
        stroke.color = fade(color, alpha)
        canvas.drawLine(x1, y1, x2, y2, stroke)
    }

    fun path(p: Path, width: Float, color: Int = colors.ink, alpha: Float = 1f) {
        stroke.strokeWidth = width
        stroke.color = fade(color, alpha)
        canvas.drawPath(p, stroke)
    }

    fun arc(cx: Float, cy: Float, r: Float, from: Float, sweep: Float, width: Float, color: Int, alpha: Float = 1f) {
        stroke.strokeWidth = width
        stroke.color = fade(color, alpha)
        box.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(box, from - 90f, sweep, false, stroke)
    }

    /** A ring filled to [part], from the top. */
    fun ring(cx: Float, cy: Float, r: Float, width: Float, part: Float, color: Int = colors.accent) {
        arc(cx, cy, r, 0f, 360f, width, colors.ink, 0.16f)
        if (part > 0f) arc(cx, cy, r, 0f, 360f * part.coerceIn(0.004f, 1f), width, color)
    }

    /** A line from [from] to [to] away from a center, at [degrees] clockwise from the top. */
    fun ray(cx: Float, cy: Float, degrees: Float, from: Float, to: Float, width: Float, color: Int = colors.ink, alpha: Float = 1f) {
        val a = degrees * PI / 180
        val s = sin(a).toFloat()
        val c = cos(a).toFloat()
        line(cx + from * s, cy - from * c, cx + to * s, cy - to * c, width, color, alpha)
    }

    /** What [draw] draws, laid out for [bw] by [bh], as large as fits in the given space and in its middle. */
    inline fun boxed(bw: Float, bh: Float, x: Float = 0f, y: Float = 0f, inW: Float = w, inH: Float = h, most: Float = 2f, draw: () -> Unit) {
        val s = min(min(inW / bw, inH / bh), most)
        val saved = canvas.save()
        canvas.translate(x + (inW - bw * s) / 2f, y + (inH - bh * s) / 2f)
        canvas.scale(s, s)
        draw()
        canvas.restoreToCount(saved)
    }

    // ── What the widget is made of ───────────────────────────────────────────

    val corner: Float get() = min(OwnLook.CORNER_DP * look.corners, min(w, h) / 2f)

    private val card = Path()

    /** The widget's outline, for what fills it to its edges. */
    fun outline(): Path = card.apply {
        rewind()
        addRoundRect(0f, 0f, w, h, corner, corner, Path.Direction.CW)
    }

    fun surface() {
        val c = colors
        if (c.surface ushr 24 != 0) {
            val glass = look.material == Material.GLASS
            // Glass is a little brighter at the top, where the light is.
            sheen.style = Paint.Style.FILL
            sheen.shader = if (glass) LinearGradient(0f, 0f, 0f, h, fade(c.surface, 1f).lighter(1.35f), c.surface.lighter(0.72f), Shader.TileMode.CLAMP) else null
            sheen.color = if (glass) OwnLook.WHITE else c.surface
            canvas.drawRoundRect(0f, 0f, w, h, corner, corner, sheen)
        }
        if (c.edge ushr 24 != 0) {
            sheen.style = Paint.Style.STROKE
            sheen.strokeWidth = 1f
            sheen.shader = if (look.material == Material.GLASS) {
                LinearGradient(0f, 0f, w, h, intArrayOf(c.edge.lighter(1.7f), c.edge.lighter(0.4f), c.edge.lighter(0.9f)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            } else {
                null
            }
            sheen.color = if (sheen.shader != null) OwnLook.WHITE else c.edge
            canvas.drawRoundRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, corner - 0.5f, corner - 0.5f, sheen)
        }
    }

    private fun Int.lighter(by: Float): Int = (this and 0xFFFFFF) or (((this ushr 24) * by).toInt().coerceIn(0, 255) shl 24)

    private companion object {
        /** No text gets smaller than this. */
        const val LEAST_TEXT = 11f

        /** Dots closer together than this count as small. */
        const val SMALL_STEP = 3.6f
    }
}
