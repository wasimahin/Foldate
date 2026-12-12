// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import kotlin.math.pow

enum class Side { LEFT, TOP, RIGHT, BOTTOM }

/**
 * A pane of frosted glass, in screen pixels. Everything behind it is blurred by [blurPx] and tinted by [tint]
 * (0 to 1) of the veil color. [lead] is the pane's moving edge, where the light sits; null for a pane that
 * doesn't move.
 */
data class GlassPane(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val blurPx: Float,
    val tint: Float,
    val lead: Side?,
)

/**
 * Where the glass styles' panes are at a reveal progress (0 = covered, 1 = revealed). The live overlay puts a
 * real blurred window at each pane; the in-app preview blurs a copy of its mock screen inside each one.
 * Pane sizes stay fixed through an animation and only their positions change, so the live windows only move.
 */
object Glass {
    /** Strongest blur as a share of the screen's width: about 110 px on the inner screen. */
    private const val BLUR_SHARE = 0.045f

    /** Tint over real blur, and over nothing when this phone can't blur other windows. */
    private const val TINT = 0.30f
    private const val TINT_WITHOUT_BLUR = 0.88f

    /** Moving panes travel a little past the edge so their light leaves the screen too. */
    private const val TRAVEL = 1.04f

    fun maxBlurPx(screenWidth: Float, screenHeight: Float): Float = maxOf(screenWidth, screenHeight) * BLUR_SHARE

    fun panes(
        style: VeilStyle,
        from: SweepFrom,
        w: Float,
        h: Float,
        progress: Float,
        vertical: Boolean,
        blurWorks: Boolean,
    ): List<GlassPane> {
        val p = progress.coerceIn(0f, 1f)
        if (p >= 0.999f || w <= 0f || h <= 0f) return emptyList()
        val maxBlur = maxBlurPx(w, h)
        val tint = if (blurWorks) TINT else TINT_WITHOUT_BLUR
        return when (style) {
            VeilStyle.BLUR -> {
                val k = 1f - p
                listOf(GlassPane(0f, 0f, w, h, maxBlur * k.pow(1.3f), tint * k, null))
            }
            VeilStyle.BLUR_SWEEP -> {
                val shift = w * TRAVEL * p
                if (from == SweepFrom.LEFT) listOf(GlassPane(shift, 0f, w, h, maxBlur, tint, Side.LEFT))
                else listOf(GlassPane(-shift, 0f, w, h, maxBlur, tint, Side.RIGHT))
            }
            VeilStyle.FROSTED_DOORS -> if (vertical) {
                val half = w / 2f
                val off = half * TRAVEL * p
                listOf(
                    GlassPane(-off, 0f, half, h, maxBlur, tint, Side.RIGHT),
                    GlassPane(half + off, 0f, w - half, h, maxBlur, tint, Side.LEFT),
                )
            } else {
                val half = h / 2f
                val off = half * TRAVEL * p
                listOf(
                    GlassPane(0f, -off, w, half, maxBlur, tint, Side.BOTTOM),
                    GlassPane(0f, half + off, w, h - half, maxBlur, tint, Side.TOP),
                )
            }
            else -> emptyList()
        }
    }
}
