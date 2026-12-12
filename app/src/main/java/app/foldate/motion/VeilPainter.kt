// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.withTranslation
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/** [veil] covers the screen; [glow] is the light along moving edges (transparent for no light). */
data class VeilPalette(val veil: Int, val glow: Int)

fun VeilColor.palette(context: Context): VeilPalette = when (this) {
    VeilColor.BLACK -> VeilPalette(Color.BLACK, context.getColor(android.R.color.system_accent1_200))
    VeilColor.GRAPHITE -> VeilPalette(0xFF1F1E23.toInt(), context.getColor(android.R.color.system_accent1_100))
    VeilColor.WALLPAPER -> VeilPalette(
        context.getColor(android.R.color.system_accent1_800),
        context.getColor(android.R.color.system_accent1_100),
    )
    VeilColor.LIGHT -> VeilPalette(
        context.getColor(android.R.color.system_neutral1_50),
        context.getColor(android.R.color.system_accent1_400),
    )
}

/** The look's veil color with its edge color applied. */
fun VeilLook.palette(context: Context): VeilPalette {
    val base = color.palette(context)
    val glow = when (val e = edge) {
        EdgeColor.Theme -> base.glow
        EdgeColor.None -> Color.TRANSPARENT
        is EdgeColor.Custom -> e.argb
    }
    return VeilPalette(base.veil, glow)
}

/**
 * Draws the animation at a reveal progress (0 = covered, 1 = revealed) on a plain Canvas, so the same code
 * draws the in-app preview and the live overlay. [vertical] says the crease runs top to bottom: true on the
 * inner screen when it's wider than tall, and on the cover screen when it's upright (the phone opens like a book).
 */
class VeilPainter(private val density: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    fun draw(c: Canvas, w: Float, h: Float, progress: Float, look: VeilLook, palette: VeilPalette, vertical: Boolean) {
        val p = progress.coerceIn(0f, 1f)
        if (p >= 0.999f || w <= 0f || h <= 0f) return
        val fade = 1f - smoothstep(0.86f, 1f, p)
        when (look.style) {
            VeilStyle.DOORS -> doors(c, w, h, p, fade, palette, vertical)
            VeilStyle.IRIS -> iris(c, w, h, p, fade, palette)
            VeilStyle.SEAM -> seam(c, w, h, p, fade, palette, vertical)
            VeilStyle.CURTAIN -> curtain(c, w, h, p, palette, look.from)
            VeilStyle.BLINDS -> blinds(c, w, h, p, fade, palette, vertical)
            VeilStyle.FADE -> plainFade(c, w, h, p, palette)
            // Glass styles draw their panes with [drawPanes] (the blur itself comes from the window or the preview).
            VeilStyle.BLUR, VeilStyle.BLUR_SWEEP, VeilStyle.FROSTED_DOORS -> Unit
        }
    }

    /** The tint and light of each glass pane, at its place on the screen. */
    fun drawPanes(c: Canvas, panes: List<GlassPane>, palette: VeilPalette) {
        for (pane in panes) {
            c.withTranslation(pane.left, pane.top) { drawPane(this, pane.width, pane.height, pane, palette) }
        }
    }

    /** One glass pane in its own coordinates (0, 0 to [w], [h]): the tint, then light along its moving edge. */
    fun drawPane(c: Canvas, w: Float, h: Float, pane: GlassPane, palette: VeilPalette) {
        fill.shader = null
        fill.color = withAlpha(palette.veil, (pane.tint * 255).toInt())
        c.drawRect(0f, 0f, w, h, fill)
        val lead = pane.lead ?: return
        val glow = palette.glow
        if (Color.alpha(glow) == 0) return
        val lift = 28 * density
        val strong = withAlpha(glow, (0.38f * 255).toInt())
        val none = withAlpha(glow, 0)
        fill.color = Color.WHITE
        when (lead) {
            Side.LEFT -> {
                fill.shader = LinearGradient(0f, 0f, lift, 0f, strong, none, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, lift, h, fill)
            }
            Side.RIGHT -> {
                fill.shader = LinearGradient(w - lift, 0f, w, 0f, none, strong, Shader.TileMode.CLAMP)
                c.drawRect(w - lift, 0f, w, h, fill)
            }
            Side.TOP -> {
                fill.shader = LinearGradient(0f, 0f, 0f, lift, strong, none, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, lift, fill)
            }
            Side.BOTTOM -> {
                fill.shader = LinearGradient(0f, h - lift, 0f, h, none, strong, Shader.TileMode.CLAMP)
                c.drawRect(0f, h - lift, w, h, fill)
            }
        }
        fill.shader = null
        line.strokeWidth = 1.5f * density
        line.color = withAlpha(glow, (0.9f * 255).toInt())
        val inset = line.strokeWidth / 2f
        when (lead) {
            Side.LEFT -> c.drawLine(inset, 0f, inset, h, line)
            Side.RIGHT -> c.drawLine(w - inset, 0f, w - inset, h, line)
            Side.TOP -> c.drawLine(0f, inset, w, inset, line)
            Side.BOTTOM -> c.drawLine(0f, h - inset, w, h - inset, line)
        }
    }

    /** Two panels slide apart from the crease; their inner edges catch the light. */
    private fun doors(c: Canvas, w: Float, h: Float, p: Float, fade: Float, pal: VeilPalette, vertical: Boolean) {
        val across = if (vertical) w else h
        val mid = across / 2f
        val open = mid * 1.03f * p
        val edgeA = mid - open
        val edgeB = mid + open
        val alpha = (fade * 255).toInt()

        fill.shader = null
        fill.color = withAlpha(pal.veil, alpha)
        span(c, vertical, w, h, 0f, edgeA, fill)
        span(c, vertical, w, h, edgeB, across, fill)

        // A slight lift along each panel's edge, like light on a curved hinge.
        val lift = 34 * density
        val lit = blend(pal.veil, opaque(pal.glow, pal.veil), 0.22f)
        fill.color = Color.WHITE
        fill.shader = gradient(vertical, edgeA - lift, edgeA, withAlpha(pal.veil, alpha), withAlpha(lit, alpha))
        span(c, vertical, w, h, edgeA - lift, edgeA, fill)
        fill.color = Color.WHITE
        fill.shader = gradient(vertical, edgeB, edgeB + lift, withAlpha(lit, alpha), withAlpha(pal.veil, alpha))
        span(c, vertical, w, h, edgeB, edgeB + lift, fill)

        // Light spilling into the opening, strongest at the start.
        val spill = (18 + 30 * p) * density
        val glowA = (0.28f * (1f - p).pow(1.2f) * fade * 255).toInt()
        fill.color = Color.WHITE
        fill.shader = gradient(vertical, edgeA, edgeA + spill, withAlpha(pal.glow, glowA), withAlpha(pal.glow, 0))
        span(c, vertical, w, h, edgeA, edgeA + spill, fill)
        fill.color = Color.WHITE
        fill.shader = gradient(vertical, edgeB - spill, edgeB, withAlpha(pal.glow, 0), withAlpha(pal.glow, glowA))
        span(c, vertical, w, h, edgeB - spill, edgeB, fill)
        fill.shader = null

        line.strokeWidth = 1.5f * density
        line.color = withAlpha(pal.glow, (0.9f * (1f - p) * fade * 255).toInt())
        edgeLine(c, vertical, w, h, edgeA)
        edgeLine(c, vertical, w, h, edgeB)
    }

    /** A circle opens from the middle of the screen with a soft edge and a thin ring of light. */
    private fun iris(c: Canvas, w: Float, h: Float, p: Float, fade: Float, pal: VeilPalette) {
        val cx = w / 2f
        val cy = h / 2f
        val reach = hypot(w, h) / 2f * 1.04f
        val feather = 56 * density
        val r = (reach + feather) * p
        val outer = reach + feather
        val alpha = (fade * 255).toInt()
        fill.color = Color.WHITE
        if (r < 1f) {
            fill.shader = null
            fill.color = withAlpha(pal.veil, alpha)
            c.drawRect(0f, 0f, w, h, fill)
        } else {
            val inner = ((r - feather).coerceAtLeast(0f) / outer).coerceIn(0f, 0.998f)
            val edge = (r / outer).coerceIn(inner + 0.001f, 0.999f)
            fill.color = Color.WHITE
            fill.shader = RadialGradient(
                cx, cy, outer,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, withAlpha(pal.veil, alpha), withAlpha(pal.veil, alpha)),
                floatArrayOf(0f, inner, edge, 1f),
                Shader.TileMode.CLAMP,
            )
            c.drawRect(0f, 0f, w, h, fill)
            fill.shader = null
        }
        line.strokeWidth = 2f * density
        line.color = withAlpha(pal.glow, (0.7f * (1f - p) * fade * 255).toInt())
        c.drawCircle(cx, cy, (r - feather * 0.55f).coerceAtLeast(2f * density), line)
    }

    /** A soft band of light opens from the crease and widens until the screen is clear. */
    private fun seam(c: Canvas, w: Float, h: Float, p: Float, fade: Float, pal: VeilPalette, vertical: Boolean) {
        val across = if (vertical) w else h
        val mid = across / 2f
        val open = mid * 1.1f * p
        val feather = across * (0.08f + 0.22f * p)
        val alpha = (fade * 255).toInt()
        val veil = withAlpha(pal.veil, alpha)
        val clear = withAlpha(pal.veil, 0)
        val stops = floatArrayOf(0f, mid - open - feather, mid - open, mid + open, mid + open + feather, across)
            .map { (it / across).coerceIn(0f, 1f) }
            .runningReduce { a, b -> maxOf(a, b) }
            .toFloatArray()
        fill.color = Color.WHITE
        fill.shader = LinearGradient(
            0f, 0f, if (vertical) across else 0f, if (vertical) 0f else across,
            intArrayOf(veil, veil, clear, clear, veil, veil), stops, Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w, h, fill)

        // The light at the hinge: bright and narrow at first, spreading and fading as it opens.
        val core = (10 + 120 * p) * density + open
        val glowA = (0.75f * (1f - p).pow(1.4f) * fade * 255).toInt()
        val g = withAlpha(pal.glow, glowA)
        val none = withAlpha(pal.glow, 0)
        fill.color = Color.WHITE
        fill.shader = LinearGradient(
            if (vertical) mid - core else 0f, if (vertical) 0f else mid - core,
            if (vertical) mid + core else 0f, if (vertical) 0f else mid + core,
            intArrayOf(none, g, none), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        span(c, vertical, w, h, mid - core, mid + core, fill)
        fill.shader = null
    }

    /** One panel slides off to the far side, with a shadow on the uncovered side and light on its edge. */
    private fun curtain(c: Canvas, w: Float, h: Float, p: Float, pal: VeilPalette, from: SweepFrom) {
        val shift = w * 1.04f * p
        val edge = if (from == SweepFrom.LEFT) shift else w - shift
        fill.shader = null
        fill.color = pal.veil
        if (from == SweepFrom.LEFT) c.drawRect(edge, 0f, w, h, fill) else c.drawRect(0f, 0f, edge, h, fill)

        // The panel's shadow on the screen it's uncovering.
        val shadow = 26 * density
        val dark = withAlpha(Color.BLACK, (0.28f * (1f - p) * 255).toInt())
        val none = withAlpha(Color.BLACK, 0)
        fill.color = Color.WHITE
        if (from == SweepFrom.LEFT) {
            fill.shader = LinearGradient(edge - shadow, 0f, edge, 0f, none, dark, Shader.TileMode.CLAMP)
            c.drawRect(edge - shadow, 0f, edge, h, fill)
        } else {
            fill.shader = LinearGradient(edge, 0f, edge + shadow, 0f, dark, none, Shader.TileMode.CLAMP)
            c.drawRect(edge, 0f, edge + shadow, h, fill)
        }
        // Light along the panel's leading edge.
        val lift = 30 * density
        val glowA = (0.32f * 255).toInt()
        fill.color = Color.WHITE
        if (from == SweepFrom.LEFT) {
            fill.shader = LinearGradient(edge, 0f, edge + lift, 0f, withAlpha(pal.glow, glowA), withAlpha(pal.glow, 0), Shader.TileMode.CLAMP)
            c.drawRect(edge, 0f, edge + lift, h, fill)
        } else {
            fill.shader = LinearGradient(edge - lift, 0f, edge, 0f, withAlpha(pal.glow, 0), withAlpha(pal.glow, glowA), Shader.TileMode.CLAMP)
            c.drawRect(edge - lift, 0f, edge, h, fill)
        }
        fill.shader = null
        line.strokeWidth = 1.5f * density
        line.color = withAlpha(pal.glow, (0.9f * 255).toInt())
        c.drawLine(edge, 0f, edge, h, line)
    }

    /** Slats along the crease narrow and catch the light, the ones nearest the hinge first. */
    private fun blinds(c: Canvas, w: Float, h: Float, p: Float, fade: Float, pal: VeilPalette, vertical: Boolean) {
        val across = if (vertical) w else h
        val count = SLATS
        val slat = across / count
        val mid = across / 2f
        val spread = 0.7f
        val alpha = (fade * 255).toInt()
        val glowOpaque = opaque(pal.glow, pal.veil)
        line.strokeWidth = 1.2f * density
        for (i in 0 until count) {
            val center = slat * (i + 0.5f)
            val d = (abs(center - mid) / mid).coerceIn(0f, 1f)
            val local = ((p * (1f + spread) - d * spread)).coerceIn(0f, 1f)
            val eased = 1f - (1f - local).pow(2f)
            val half = slat / 2f * (1f - eased) + 0.5f
            if (half <= 0.6f) continue
            // The slat turns: its face goes from the veil color toward the light as it narrows.
            val face = blend(pal.veil, glowOpaque, 0.18f * eased)
            fill.shader = null
            fill.color = withAlpha(face, alpha)
            span(c, vertical, w, h, center - half, center + half, fill)
            line.color = withAlpha(pal.glow, (0.55f * eased * (1f - p) * 255 * fade).toInt())
            edgeLine(c, vertical, w, h, center - half)
        }
    }

    private fun plainFade(c: Canvas, w: Float, h: Float, p: Float, pal: VeilPalette) {
        fill.shader = null
        fill.color = withAlpha(pal.veil, ((1f - p.pow(1.2f)) * 255).toInt())
        c.drawRect(0f, 0f, w, h, fill)
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    /** Fills the band [from, to] across the crease axis, full length along it. */
    private fun span(c: Canvas, vertical: Boolean, w: Float, h: Float, from: Float, to: Float, paint: Paint) {
        if (to <= from) return
        if (vertical) c.drawRect(from, 0f, to, h, paint) else c.drawRect(0f, from, w, to, paint)
    }

    private fun edgeLine(c: Canvas, vertical: Boolean, w: Float, h: Float, at: Float) {
        if (vertical) c.drawLine(at, 0f, at, h, line) else c.drawLine(0f, at, w, at, line)
    }

    private fun gradient(vertical: Boolean, from: Float, to: Float, a: Int, b: Int): LinearGradient =
        if (vertical) LinearGradient(from, 0f, to, 0f, a, b, Shader.TileMode.CLAMP)
        else LinearGradient(0f, from, 0f, to, a, b, Shader.TileMode.CLAMP)

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255) * Color.alpha(color) / 255) shl 24)

    /** A transparent edge color ("no light") blends as the veil itself. */
    private fun opaque(color: Int, fallback: Int): Int = if (Color.alpha(color) == 0) fallback else color

    private fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
    )

    private fun smoothstep(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    private companion object {
        const val SLATS = 12
    }
}
