// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// ── Custom animations ──────────────────────────────────────────────────────

/** The shapes a custom animation can take. */
enum class RevealShape(val label: String, val blurb: String) {
    SPLIT("Split", "Two halves part"),
    SLIDE("Slide", "One panel slides off the screen"),
    CIRCLE("Circle", "A circle opens from the middle"),
    STRETCH("Stretch", "Parts from the middle like a drop pulled apart"),
    SLATS("Slats", "Slats narrow until they're gone"),
    BAND("Soft band", "A soft clearing widens from the middle"),
    FADE("Fade", "Everything fades at once"),
    ;

    val hasAxis get() = this == SPLIT || this == STRETCH || this == SLATS || this == BAND
    val hasFrom get() = this == SLIDE
    val hasCount get() = this == SLATS
    val canSoften get() = this == SPLIT || this == SLIDE || this == CIRCLE

    /** A circle looks the same at any angle, and a fade has no edges to tilt. */
    val hasAngle get() = hasAxis || hasFrom
}

/** Which way a split, stretch, slats or band runs. */
enum class RevealAxis(val label: String) {
    HINGE("Along the hinge"),
    ACROSS("Across the hinge"),
}

/** Where a slide starts uncovering the screen. */
enum class RevealFrom(val label: String) {
    LEFT("From the left"),
    RIGHT("From the right"),
    TOP("From the top"),
    BOTTOM("From the bottom"),
}

/** How the animation spreads its movement over the hinge's travel. */
enum class RevealPace(val label: String) {
    EVEN("Even"),
    GENTLE("Gentle start"),
    QUICK("Quick start"),
    WOBBLE("Wobble"),
    ;

    fun apply(p: Float): Float = when (this) {
        EVEN -> p
        GENTLE -> p.pow(1.7f)
        QUICK -> 1f - (1f - p).pow(1.7f)
        // Follows the hand with a settling ripple, like a liquid finding its level.
        WOBBLE -> (p + 0.07f * sin(p * 3f * Math.PI.toFloat()) * (1f - p)).coerceIn(0f, 1f)
    }
}

/** An animation the user built. Encoded as one line, so a list of them fits in one setting. */
data class CustomAnimation(
    val id: String,
    val name: String,
    val shape: RevealShape = RevealShape.SPLIT,
    val axis: RevealAxis = RevealAxis.HINGE,
    val from: RevealFrom = RevealFrom.LEFT,
    /** Slats, for [RevealShape.SLATS]. */
    val count: Int = 8,
    val pace: RevealPace = RevealPace.EVEN,
    /** Feathered edges instead of crisp ones. */
    val soft: Boolean = false,
    /** How far it's tilted from [axis] or [from], in degrees clockwise. Together they reach every direction. */
    val angle: Int = 0,
) {
    fun encode(): String = listOf(
        id, name.replace(Regex("[;\\n\\r]"), " ").trim(), shape.name, axis.name, from.name,
        count.coerceIn(MIN_SLATS, MAX_SLATS).toString(), pace.name, if (soft) "1" else "0",
        angle.coerceIn(-MAX_ANGLE, MAX_ANGLE).toString(),
    ).joinToString(";")

    companion object {
        const val MAX_ANGLE = 45
        const val MIN_SLATS = 3
        const val MAX_SLATS = 20

        fun decode(s: String?): CustomAnimation? {
            val f = s?.split(";") ?: return null
            if (f.size < 8 || f[0].isBlank()) return null
            return CustomAnimation(
                id = f[0],
                name = f[1].ifBlank { "My animation" },
                shape = enumOr(f[2], RevealShape.SPLIT),
                axis = enumOr(f[3], RevealAxis.HINGE),
                from = enumOr(f[4], RevealFrom.LEFT),
                count = (f[5].toIntOrNull() ?: 8).coerceIn(MIN_SLATS, MAX_SLATS),
                pace = enumOr(f[6], RevealPace.EVEN),
                soft = f[7] == "1",
                // Not there before 0.5.0-beta.5.1.
                angle = (f.getOrNull(8)?.toIntOrNull() ?: 0).coerceIn(-MAX_ANGLE, MAX_ANGLE),
            )
        }

        fun encodeAll(list: List<CustomAnimation>): String = list.joinToString("\n") { it.encode() }

        fun decodeAll(s: String?): List<CustomAnimation> =
            s.orEmpty().lines().mapNotNull { decode(it) }.distinctBy { it.id }

        private inline fun <reified E : Enum<E>> enumOr(name: String, fallback: E): E =
            enumValues<E>().firstOrNull { it.name == name } ?: fallback
    }
}

// ── Geometry ──────────────────────────────────────────────────────────────

/** A rounded rectangle in screen pixels; corner radii clockwise from the top left. */
data class RRect(
    val l: Float,
    val t: Float,
    val r: Float,
    val b: Float,
    val tl: Float = 0f,
    val tr: Float = 0f,
    val br: Float = 0f,
    val bl: Float = 0f,
) {
    val width get() = r - l
    val height get() = b - t

    /** The same rectangle with x and y swapped. */
    fun transposed() = RRect(t, l, b, r, tl, bl, br, tr)
}

/**
 * Where the glass blurs what's behind it, and how strongly (a share of the material's full blur). [edge] regions
 * lie along a glass edge, where real glass bends the image most: they blur more than the clear body ([Reveal.blurPx]).
 */
data class BlurRegion(val rect: RRect, val strength: Float, val edge: Boolean = false)

/**
 * What covers the screen at one moment of an animation, in screen pixels. The cover is the union of [pieces], or,
 * when there's a [hole], the whole screen except the hole. [soft] feathers its edges over that many pixels (0 for
 * crisp). [presence] fades the whole cover, the way glass dematerializes; [blurScale] eases its blur. [blur] is the
 * same cover cut into rounded rectangles, the shape window blur takes.
 *
 * Every edge of a piece is one of the glass's edges and catches the light, so pieces run on past the screen
 * wherever they shouldn't show one; only the whole-screen glass of Focus and Fade has its rim at the screen's edge.
 *
 * With a [tilt], [pieces] and [hole] are laid out on that tilted frame instead. [blur] is always in screen pixels.
 */
class RevealGeometry(
    val pieces: List<RRect>,
    val hole: RRect?,
    val soft: Float,
    val presence: Float,
    val blurScale: Float,
    val blur: List<BlurRegion>,
    val tilt: Tilt? = null,
)

/**
 * A frame turned clockwise about the middle of a [screenW] by [screenH] screen, just big enough to hold it. A tilted
 * animation is laid out on it upright, as on a screen of its own, so every shape works at every angle.
 */
class Tilt(degrees: Int, private val screenW: Float, private val screenH: Float) {
    val degrees = degrees.toFloat()
    val cos = kotlin.math.cos(Math.toRadians(degrees.toDouble())).toFloat()
    val sin = kotlin.math.sin(Math.toRadians(degrees.toDouble())).toFloat()
    val w = screenW * abs(cos) + screenH * abs(sin)
    val h = screenW * abs(sin) + screenH * abs(cos)

    /** Where a point of the frame is on the screen. */
    fun screenX(x: Float, y: Float) = (x - w / 2f) * cos - (y - h / 2f) * sin + screenW / 2f
    fun screenY(x: Float, y: Float) = (x - w / 2f) * sin + (y - h / 2f) * cos + screenH / 2f
}

/**
 * Every animation, built-in or custom, as a [RevealGeometry], so liquid glass works with all of them: the glass
 * blurs exactly the covered part and lights its edges. The built-ins' moving edges are where their painted
 * versions ([VeilPainter]) put them, so turning glass on changes the material and nothing else.
 *
 * Shapes are worked out with the hinge running down the middle ("across" is across the hinge, "along" along it),
 * then turned to fit the screen.
 */
object Reveal {
    /** Strongest blur as a share of the screen's longer side: about 110 px on the inner screen. */
    private const val BLUR_SHARE = 0.045f

    /** Progress per second that counts as moving fast. */
    private const val FAST_SPEED = 3f

    fun maxBlurPx(w: Float, h: Float): Float = max(w, h) * BLUR_SHARE

    /** 0 at rest, 1 for a quick flick (the whole reveal in about a third of a second). */
    fun energy(speed: Float): Float = (speed / FAST_SPEED).coerceIn(0f, 1f)

    /** Does this look blur what's behind it? */
    fun blurs(look: VeilLook): Boolean = look.glass || (look.custom == null && look.style.blurs)

    /** Drawn by the shader rather than [VeilPainter]'s painted styles. */
    fun shaded(look: VeilLook): Boolean = look.glass || look.custom != null || look.style == VeilStyle.STRETCH

    /** The blur, in pixels, for one region of this look's cover. */
    fun blurPx(look: VeilLook, g: RevealGeometry, region: BlurRegion, w: Float, h: Float): Float {
        val body = if (look.glass) Frost.blur(look.frost) else 1f
        val material = if (region.edge) min(1f, 2.4f * body + 0.1f) else body
        return maxBlurPx(w, h) * material * g.blurScale * region.strength
    }

    /**
     * The cover at reveal progress [progress] (0 covered, 1 revealed), or null once it's gone. [vertical] says the
     * hinge runs top to bottom. [speed] is the reveal's speed in progress per second.
     */
    fun geometry(
        look: VeilLook,
        w: Float,
        h: Float,
        progress: Float,
        vertical: Boolean,
        speed: Float,
        dp: Float,
        screenRadius: Float,
    ): RevealGeometry? {
        val p = progress.coerceIn(0f, 1f)
        if (p >= 0.999f || w <= 0f || h <= 0f) return null
        val energy = energy(speed)
        val fade = 1f - smoothstep(0.86f, 1f, p)
        val custom = look.custom
        if (custom != null && custom.shape.hasAngle && custom.angle != 0) {
            // Blur comes in upright rectangles, so a slanted edge's is cut into steps. The extra blur real glass has
            // along its rim ([lensed]) is thinner than those, so a tilted one goes without.
            val tilt = Tilt(custom.angle, w, h)
            val upright = when {
                custom.shape.hasFrom -> custom.from == RevealFrom.LEFT || custom.from == RevealFrom.RIGHT
                custom.axis == RevealAxis.HINGE -> vertical
                else -> !vertical
            }
            val g = customGeometry(custom, tilt.w, tilt.h, p, vertical, energy, dp, screenRadius, bands = TILTED_BANDS)
            return RevealGeometry(g.pieces, g.hole, g.soft, g.presence, g.blurScale, tilted(g, tilt, upright, w, h, dp), tilt)
        }
        val sideways = opensSideways(look, vertical)
        val g = if (custom != null) customGeometry(custom, w, h, p, vertical, energy, dp, screenRadius) else builtIn(look, w, h, p, sideways, energy, dp, screenRadius, fade)
        return if (look.glass) lensed(g, w, h, dp) else g
    }

    /**
     * Whether [look] opens to the left and right, its edges running top to bottom, on a screen whose crease does or
     * doesn't ([vertical]). Custom animations have a direction of their own, reckoned from the crease.
     */
    fun opensSideways(look: VeilLook, vertical: Boolean): Boolean = when {
        look.custom != null -> vertical
        look.way == OpenWay.SIDEWAYS -> true
        look.way == OpenWay.UPRIGHT -> false
        else -> vertical
    }

    private fun builtIn(
        look: VeilLook,
        w: Float,
        h: Float,
        p: Float,
        vertical: Boolean,
        energy: Float,
        dp: Float,
        screenRadius: Float,
        fade: Float,
    ): RevealGeometry {
        // Glass is only a material: the built-ins move the same either way.
        return when (look.style) {
            VeilStyle.DOORS -> {
                val across = if (vertical) w else h
                split(w, h, vertical, across / 2f * 1.03f * p, 0f, fade)
            }
            VeilStyle.STRETCH -> stretch(w, h, vertical, p, energy, dp, fade)
            VeilStyle.CURTAIN -> {
                val span = if (look.from.sideways) w else h
                slide(w, h, look.from.reveal, span * 1.04f * p, 0f, 1f)
            }
            VeilStyle.IRIS -> {
                val reach = hypot(w, h) / 2f * 1.04f
                val feather = 56f * dp
                val r = (reach + feather) * p
                // The painted iris has a soft edge with a ring of light in it; the glass's edge is at the ring.
                circle(w, h, (r - feather * 0.55f).coerceAtLeast(0f), 0f, fade, dp)
            }
            VeilStyle.BLINDS -> slats(w, h, vertical, 12, p, fade)
            VeilStyle.SEAM -> {
                val across = if (vertical) w else h
                val mid = across / 2f
                band(w, h, vertical, mid * 1.1f * p, across * (0.08f + 0.22f * p), fade)
            }
            VeilStyle.FOCUS -> whole(w, h, screenRadius, presence = 1f - p, blurScale = (1f - p).pow(1.3f))
            VeilStyle.FADE -> {
                val k = 1f - p.pow(1.2f)
                whole(w, h, screenRadius, presence = k, blurScale = k)
            }
        }
    }

    private fun customGeometry(
        c: CustomAnimation,
        w: Float,
        h: Float,
        progress: Float,
        vertical: Boolean,
        energy: Float,
        dp: Float,
        screenRadius: Float,
        bands: Int = SOFT_BANDS,
    ): RevealGeometry {
        val p = c.pace.apply(progress)
        val fade = 1f - smoothstep(0.86f, 1f, progress)
        // "Across the hinge" turns the shape a quarter.
        val v = if (c.axis == RevealAxis.HINGE) vertical else !vertical
        return when (c.shape) {
            RevealShape.SPLIT -> {
                val across = if (v) w else h
                split(w, h, v, across / 2f * 1.03f * p, if (c.soft) across * 0.07f else 0f, fade, bands)
            }
            RevealShape.SLIDE -> {
                val span = if (c.from == RevealFrom.LEFT || c.from == RevealFrom.RIGHT) w else h
                val soft = if (c.soft) span * 0.07f else 0f
                slide(w, h, c.from, (span + soft) * 1.04f * p, soft, 1f, bands)
            }
            RevealShape.CIRCLE -> {
                val soft = if (c.soft) 48f * dp else 0f
                circle(w, h, (hypot(w, h) / 2f * 1.03f + soft) * p, soft, fade, dp)
            }
            RevealShape.STRETCH -> stretch(w, h, v, p, energy, dp, fade)
            RevealShape.SLATS -> slats(w, h, v, c.count, p, fade)
            RevealShape.BAND -> {
                val across = if (v) w else h
                band(w, h, v, across / 2f * 1.1f * p, across * (0.08f + 0.22f * p), fade, bands)
            }
            RevealShape.FADE -> {
                val k = 1f - p.pow(1.2f)
                whole(w, h, screenRadius, presence = k, blurScale = k)
            }
        }
    }

    // ── Shapes ─────────────────────────────────────────────────────────────

    /** Two slabs part from the hinge, [open] from it each. */
    private fun split(w: Float, h: Float, vertical: Boolean, open: Float, soft: Float, fade: Float, bands: Int = SOFT_BANDS): RevealGeometry {
        val across = if (vertical) w else h
        val along = if (vertical) h else w
        val mid = across / 2f
        val m = across * 0.25f
        val a = mid - open
        val b = mid + open
        val pieces = ArrayList<RRect>(2)
        val blur = ArrayList<BlurRegion>(10)
        if (a > 0.5f) {
            pieces += RRect(-m, -m, a, along + m)
            blur += softSlab(-m, a, along, soft, leadAtMax = true, bands)
        }
        if (b < across - 0.5f) {
            pieces += RRect(b, -m, across + m, along + m)
            blur += softSlab(b, across + m, along, soft, leadAtMax = false, bands)
        }
        return turned(pieces, null, soft, fade, fade, blur, vertical)
    }

    /** One slab, uncovering the screen from [from]; its moving edge has travelled [shift]. */
    private fun slide(w: Float, h: Float, from: RevealFrom, shift: Float, soft: Float, presence: Float, bands: Int = SOFT_BANDS): RevealGeometry {
        val horizontal = from == RevealFrom.LEFT || from == RevealFrom.RIGHT
        val across = if (horizontal) w else h
        val along = if (horizontal) h else w
        val m = across * 0.25f
        val fromStart = from == RevealFrom.LEFT || from == RevealFrom.TOP
        val pieces = ArrayList<RRect>(1)
        val blur = ArrayList<BlurRegion>(5)
        if (fromStart) {
            val edge = shift - soft
            if (edge < across) {
                pieces += RRect(edge, -m, across + m, along + m)
                blur += softSlab(edge, across + m, along, soft, leadAtMax = false, bands)
            }
        } else {
            val edge = across - shift + soft
            if (edge > 0f) {
                pieces += RRect(-m, -m, edge, along + m)
                blur += softSlab(-m, edge, along, soft, leadAtMax = true, bands)
            }
        }
        return turned(pieces, null, soft, presence, presence, blur, vertical = horizontal)
    }

    /**
     * The whole screen but a circle of radius [r] in the middle. A soft edge gets a progressive blur: rings that
     * blur more the farther they are from the opening, each drawn over the last.
     */
    private fun circle(w: Float, h: Float, r: Float, soft: Float, fade: Float, dp: Float): RevealGeometry {
        val cx = w / 2f
        val cy = h / 2f
        if (r < 1f) return covered(w, h, fade)
        fun ring(at: Float) = RRect(cx - at, cy - at, cx + at, cy + at, at, at, at, at)
        val hole = ring(r)
        val blur = if (soft < 1f) {
            around(hole, w, h, dp).map { BlurRegion(it, 1f) }
        } else {
            SOFT_RINGS.flatMap { (at, strength) ->
                around(ring(r + soft * at), w, h, dp, coarse = soft / 6f).map { BlurRegion(it, strength) }
            }
        }
        return RevealGeometry(emptyList(), hole, soft, fade, fade, blur)
    }

    /**
     * A drop pulled apart: a pill opens in the middle of the hinge, stretches to its ends (faster the faster you
     * open), then widens like the doors.
     */
    private fun stretch(w: Float, h: Float, vertical: Boolean, p: Float, energy: Float, dp: Float, fade: Float): RevealGeometry {
        val across = if (vertical) w else h
        val along = if (vertical) h else w
        val mid = across / 2f
        val half = mid * 1.03f * p
        if (half < 0.5f) return covered(w, h, fade)
        val reach = (smoothstep(0f, 0.42f, p).pow(0.75f) * (1f + 0.35f * energy)).coerceAtMost(1f)
        val length = half + (along / 2f + 2f * half + 8f * dp) * reach
        val r = min(half, length)
        val canon = RRect(mid - half, along / 2f - length, mid + half, along / 2f + length, r, r, r, r)
        val hole = if (vertical) canon else canon.transposed()
        return RevealGeometry(emptyList(), hole, 0f, fade, fade, around(hole, w, h, dp).map { BlurRegion(it, 1f) })
    }

    /** [count] slats narrow, the ones nearest the hinge first, like the painted Blinds. */
    private fun slats(w: Float, h: Float, vertical: Boolean, count: Int, p: Float, fade: Float): RevealGeometry {
        val across = if (vertical) w else h
        val along = if (vertical) h else w
        val slat = across / count
        val mid = across / 2f
        val spread = 0.7f
        val pieces = ArrayList<RRect>(count)
        for (i in 0 until count) {
            val center = slat * (i + 0.5f)
            val d = (abs(center - mid) / mid).coerceIn(0f, 1f)
            val local = (p * (1f + spread) - d * spread).coerceIn(0f, 1f)
            val eased = 1f - (1f - local).pow(2f)
            val half = slat / 2f * (1f - eased) + 0.5f
            if (half <= 0.6f) continue
            pieces += RRect(center - half, -slat, center + half, along + slat)
        }
        val blur = pieces.map { BlurRegion(it.copy(t = 0f, b = along), 1f) }
        return turned(pieces, null, 0f, fade, fade, blur, vertical)
    }

    /** A soft clearing [open] either side of the hinge, feathered over [feather]: the blur thins toward it. */
    private fun band(w: Float, h: Float, vertical: Boolean, open: Float, feather: Float, fade: Float, bands: Int = SOFT_BANDS): RevealGeometry {
        val across = if (vertical) w else h
        val along = if (vertical) h else w
        val mid = across / 2f
        val m = across * 0.25f
        val a = mid - open
        val b = mid + open
        val pieces = ArrayList<RRect>(2)
        val blur = ArrayList<BlurRegion>(10)
        if (a > 0f) {
            pieces += RRect(-m, -m, a, along + m)
            blur += softSlab(-m, a, along, feather, leadAtMax = true, bands)
        }
        if (b < across) {
            pieces += RRect(b, -m, across + m, along + m)
            blur += softSlab(b, across + m, along, feather, leadAtMax = false, bands)
        }
        return turned(pieces, null, feather, fade, fade, blur, vertical)
    }

    /**
     * A sheet of glass the shape of the screen, its rim at the screen's edge, fading as glass does: less blur, tint
     * and light, rather than less opacity.
     */
    private fun whole(w: Float, h: Float, screenRadius: Float, presence: Float, blurScale: Float): RevealGeometry {
        val r = screenRadius
        val all = RRect(0f, 0f, w, h, r, r, r, r)
        return RevealGeometry(listOf(all), null, 0f, presence, blurScale, listOf(BlurRegion(all, 1f)))
    }

    /** Covered all over, before an opening appears: no edges at all yet. */
    private fun covered(w: Float, h: Float, fade: Float): RevealGeometry {
        val m = max(w, h)
        return RevealGeometry(listOf(RRect(-m, -m, w + m, h + m)), null, 0f, fade, fade, listOf(BlurRegion(RRect(0f, 0f, w, h), 1f)))
    }

    // ── Blur regions ───────────────────────────────────────────────────────

    /**
     * Blur for a slab spanning [from, to] across: one region, or with a soft edge, a core and some [bands] whose
     * blur thins toward the edge (a progressive blur), matching the shader's feathered tint.
     */
    private fun softSlab(from: Float, to: Float, along: Float, soft: Float, leadAtMax: Boolean, bands: Int): List<BlurRegion> {
        if (to - from < 0.5f) return emptyList()
        if (soft < 1f) return listOf(BlurRegion(RRect(from, 0f, to, along), 1f))
        val out = ArrayList<BlurRegion>(5)
        val core = if (leadAtMax) RRect(from, 0f, to - soft, along) else RRect(from + soft, 0f, to, along)
        if (core.width > 0.5f) out += BlurRegion(core, 1f)
        val step = soft / bands
        for (k in 0 until bands) {
            // Band k counts from the inside out; its blur follows the tint's feather at its middle.
            val strength = smoothstep(0f, 1f, 1f - (k + 0.5f) / bands)
            val lo = if (leadAtMax) to - soft + k * step else from + soft - (k + 1) * step
            val band = RRect(max(lo, from), 0f, min(lo + step, to), along)
            if (band.width > 0.5f && strength > 0.02f) out += BlurRegion(band, strength)
        }
        return out
    }

    /**
     * The screen minus a rounded-rectangle [hole], as rectangles: bands above, below and beside it, and each
     * concave corner in strips. Strips are fine where the arc runs steeply and coarse where it's flat, so the blur
     * never strays into the hole and stops at most a couple of dp short of its edge (where the glass's rim is).
     */
    fun around(hole: RRect, w: Float, h: Float, dp: Float, coarse: Float = 0f): List<RRect> {
        val out = ArrayList<RRect>(64)
        fun add(l: Float, t: Float, r: Float, b: Float) {
            val ll = max(l, 0f)
            val tt = max(t, 0f)
            val rr = min(r, w)
            val bb = min(b, h)
            if (rr - ll >= 0.5f && bb - tt >= 0.5f) out += RRect(ll, tt, rr, bb)
        }
        add(0f, 0f, w, hole.t)
        add(0f, hole.b, w, h)
        add(0f, hole.t, hole.l, hole.b)
        add(hole.r, hole.t, w, hole.b)
        val maxR = maxOf(hole.tl, hole.tr, hole.br, hole.bl)
        // Finer for small holes, coarser for big ones, so there are never more than about 150 strips. A soft edge
        // hides steps, so it can take them [coarse].
        val tol = maxOf(2f * dp, maxR / 64f, coarse)
        corner(hole.l + hole.tl, hole.t + hole.tl, hole.tl, -1f, -1f, tol, ::add)
        corner(hole.r - hole.tr, hole.t + hole.tr, hole.tr, 1f, -1f, tol, ::add)
        corner(hole.r - hole.br, hole.b - hole.br, hole.br, 1f, 1f, tol, ::add)
        corner(hole.l + hole.bl, hole.b - hole.bl, hole.bl, -1f, 1f, tol, ::add)
        return out
    }

    /**
     * One concave corner: the square between the arc (centre [ax], [ay], radius [r]) and the corner it faces
     * ([dx], [dy]), minus the quarter circle. Near the arc's ends the strips run one way, near its middle the
     * other, each strip reaching only as far as the arc's farthest point, so the blur stays outside the hole.
     */
    private fun corner(ax: Float, ay: Float, r: Float, dx: Float, dy: Float, tol: Float, add: (Float, Float, Float, Float) -> Unit) {
        if (r < 0.5f) return
        fun rect(s0: Float, s1: Float, t0: Float, t1: Float) {
            val x0 = ax + dx * s0
            val x1 = ax + dx * s1
            val y0 = ay + dy * t0
            val y1 = ay + dy * t1
            add(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))
        }
        val k = r / sqrt(2f)
        // Strips across t: the arc is at s = sqrt(r² - t²), nearly upright here.
        var t0 = 0f
        while (t0 < k) {
            val s0 = sqrt(max(r * r - t0 * t0, 0f))
            val t1 = min(k, sqrt(max(r * r - (s0 - tol) * (s0 - tol), 0f))).coerceAtLeast(t0 + 0.5f)
            rect(s0, r, t0, t1)
            t0 = t1
        }
        // Strips across s, the same the other way.
        var s0 = 0f
        while (s0 < k) {
            val tt = sqrt(max(r * r - s0 * s0, 0f))
            val s1 = min(k, sqrt(max(r * r - (tt - tol) * (tt - tol), 0f))).coerceAtLeast(s0 + 0.5f)
            rect(s0, s1, tt, r)
            s0 = s1
        }
        // The square's far corner is outside the circle altogether.
        rect(k, r, k, r)
    }

    /**
     * A tilted animation's blur, in screen pixels: its regions, or everything but its hole, sliced into thin strips
     * that follow the slant. Strips run across the edges, so each one's end is a small step, and stay within the
     * cover: never past a glass edge by more than a step. [upright] says the edges run top to bottom on the frame; a
     * tilt of up to 45° leaves them nearer to that than to flat, so the strips lie flat, and the other way round.
     */
    private fun tilted(g: RevealGeometry, tilt: Tilt, upright: Boolean, w: Float, h: Float, dp: Float): List<BlurRegion> {
        val along = if (upright) h else w
        val hole = g.hole
        val shapes = if (hole != null) 1 else g.blur.size.coerceAtLeast(1)
        // Steps of about 3 dp, but no more strips than the round openings already use.
        val wanted = kotlin.math.ceil(along * abs(tilt.sin) / tilt.cos / (3f * dp)).toInt()
        val n = wanted.coerceIn(1, (if (g.soft > 0.5f) MAX_SOFT_STRIPS else MAX_STRIPS) / shapes / (if (hole != null) 2 else 1))
        val step = along / n
        val out = ArrayList<BlurRegion>(n * shapes)
        val limit = if (upright) w else h
        fun add(from: Float, to: Float, k: Int, strength: Float) {
            val a = max(from, 0f)
            val b = min(to, limit)
            if (b - a < 0.5f) return
            val lo = k * step
            val hi = min((k + 1) * step, along)
            out += BlurRegion(if (upright) RRect(a, lo, b, hi) else RRect(lo, a, hi, b), strength)
        }
        if (hole != null) {
            val outline = outline(hole, tilt, upright)
            for (k in 0 until n) {
                // The hole's farthest reach within the strip, so the blur stays out of it.
                val span = span(outline, k * step, (k + 1) * step)
                if (span == null) add(0f, limit, k, 1f) else {
                    add(0f, span.first, k, 1f)
                    add(span.second, limit, k, 1f)
                }
            }
            return out
        }
        for (region in g.blur) {
            val r = region.rect
            // Regions end at the frame's edge; run them on past it, so no strip is lost at the screen's corners.
            val past = max(tilt.w, tilt.h)
            val whole = RRect(
                if (r.l <= 0.5f) r.l - past else r.l, if (r.t <= 0.5f) r.t - past else r.t,
                if (r.r >= tilt.w - 0.5f) r.r + past else r.r, if (r.b >= tilt.h - 0.5f) r.b + past else r.b,
            )
            val outline = outline(whole, tilt, upright)
            for (k in 0 until n) {
                // Half-way along the strip, so neighbors with different blur still meet.
                val at = (k + 0.5f) * step
                val span = span(outline, at, at) ?: continue
                add(span.first, span.second, k, region.strength)
            }
        }
        return out
    }

    /** A rounded rectangle's outline on the screen as points, (across, along) the strips in turn. */
    private fun outline(r: RRect, tilt: Tilt, upright: Boolean): FloatArray {
        val points = ArrayList<Float>(CORNER_POINTS * 8)
        fun corner(cx: Float, cy: Float, radius: Float, from: Double) {
            val steps = if (radius < 1f) 0 else CORNER_POINTS - 1
            for (i in 0..steps) {
                val a = from + if (steps == 0) 0.0 else Math.PI / 2 * i / steps
                val x = cx + radius * kotlin.math.cos(a).toFloat()
                val y = cy + radius * kotlin.math.sin(a).toFloat()
                val sx = tilt.screenX(x, y)
                val sy = tilt.screenY(x, y)
                points += if (upright) sx else sy
                points += if (upright) sy else sx
            }
        }
        corner(r.l + r.tl, r.t + r.tl, r.tl, Math.PI)
        corner(r.r - r.tr, r.t + r.tr, r.tr, Math.PI * 1.5)
        corner(r.r - r.br, r.b - r.br, r.br, 0.0)
        corner(r.l + r.bl, r.b - r.bl, r.bl, Math.PI / 2)
        return points.toFloatArray()
    }

    /** How far a convex [outline] reaches across, between [lo] and [hi] along; null where it isn't. */
    private fun span(outline: FloatArray, lo: Float, hi: Float): Pair<Float, Float>? {
        var least = Float.MAX_VALUE
        var most = -Float.MAX_VALUE
        val n = outline.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            val x0 = outline[i * 2]
            val y0 = outline[i * 2 + 1]
            val x1 = outline[j * 2]
            val y1 = outline[j * 2 + 1]
            if (max(y0, y1) < lo || min(y0, y1) > hi) continue
            fun at(y: Float) = if (abs(y1 - y0) < 0.001f) x0 else x0 + (x1 - x0) * ((y - y0) / (y1 - y0)).coerceIn(0f, 1f)
            val a = if (abs(y1 - y0) < 0.001f) x0 else at(lo)
            val b = if (abs(y1 - y0) < 0.001f) x1 else at(hi)
            least = min(least, min(a, b))
            most = max(most, max(a, b))
        }
        return if (least > most) null else least to most
    }

    /** The most blur strips a tilted animation is cut into: about what a soft round opening takes. */
    private const val MAX_STRIPS = 150
    private const val MAX_SOFT_STRIPS = 240
    private const val CORNER_POINTS = 10

    /** How far in from a glass edge real glass would bend the image: the shader's bezel. */
    const val LENS_DP = 26f

    /** The most pieces whose edges get their own blur. */
    private const val MAX_LENSED = 4

    /**
     * Glass's blur, made to look bent near its edges: along every edge of a piece that shows on the screen, the blur
     * gets two strips that blur more ([BlurRegion.edge]), strongest at the rim, as the image smears where a thick
     * edge bends it. They sit beside the body, never over it, since the system doesn't promise which of two
     * overlapping blurs wins. Openings and feathered edges keep their blur as it is, and so do animations of many
     * pieces (Blinds): every region is a blur pass each frame, and on One UI a view of its own.
     */
    private fun lensed(g: RevealGeometry, w: Float, h: Float, dp: Float): RevealGeometry {
        if (g.hole != null || g.soft > 0.5f || g.blur.size > MAX_LENSED) return g
        val lens = LENS_DP * dp
        val out = ArrayList<BlurRegion>(g.blur.size * 5)
        for (region in g.blur) {
            if (region.edge) {
                out += region
                continue
            }
            val r = region.rect
            val l = max(r.l, 0f)
            val t = max(r.t, 0f)
            val rr = min(r.r, w)
            val b = min(r.b, h)
            if (rr - l < 1f || b - t < 1f) continue
            // Only edges inside the screen show; pieces run on past it elsewhere.
            val bl = if (l > 0.5f) min(lens, (rr - l) * 0.4f) else 0f
            val br = if (rr < w - 0.5f) min(lens, (rr - l) * 0.4f) else 0f
            val bt = if (t > 0.5f) min(lens, (b - t) * 0.4f) else 0f
            val bb = if (b < h - 0.5f) min(lens, (b - t) * 0.4f) else 0f
            val s = region.strength
            fun strips(x0: Float, y0: Float, x1: Float, y1: Float, horizontal: Boolean, fromStart: Boolean) {
                // Two strips across the band: the outer one, at the rim, blurs most.
                if (x1 - x0 < 0.5f || y1 - y0 < 0.5f) return
                if (horizontal) {
                    val mid = (x0 + x1) / 2f
                    val outer = if (fromStart) RRect(x0, y0, mid, y1) else RRect(mid, y0, x1, y1)
                    val inner = if (fromStart) RRect(mid, y0, x1, y1) else RRect(x0, y0, mid, y1)
                    out += BlurRegion(outer, s, edge = true)
                    out += BlurRegion(inner, s * 0.55f, edge = true)
                } else {
                    val mid = (y0 + y1) / 2f
                    val outer = if (fromStart) RRect(x0, y0, x1, mid) else RRect(x0, mid, x1, y1)
                    val inner = if (fromStart) RRect(x0, mid, x1, y1) else RRect(x0, y0, x1, mid)
                    out += BlurRegion(outer, s, edge = true)
                    out += BlurRegion(inner, s * 0.55f, edge = true)
                }
            }
            if (bl > 0f) strips(l, t, l + bl, b, horizontal = true, fromStart = true)
            if (br > 0f) strips(rr - br, t, rr, b, horizontal = true, fromStart = false)
            if (bt > 0f) strips(l + bl, t, rr - br, t + bt, horizontal = false, fromStart = true)
            if (bb > 0f) strips(l + bl, b - bb, rr - br, b, horizontal = false, fromStart = false)
            val body = RRect(l + bl, t + bt, rr - br, b - bb, r.tl, r.tr, r.br, r.bl)
            if (body.r - body.l >= 0.5f && body.b - body.t >= 0.5f) out += BlurRegion(body, s)
        }
        return RevealGeometry(g.pieces, g.hole, g.soft, g.presence, g.blurScale, out)
    }

    /** Builds the geometry from shapes worked out with the hinge running top to bottom. */
    private fun turned(
        pieces: List<RRect>,
        hole: RRect?,
        soft: Float,
        presence: Float,
        blurScale: Float,
        blur: List<BlurRegion>,
        vertical: Boolean,
    ): RevealGeometry = if (vertical) {
        RevealGeometry(pieces, hole, soft, presence, blurScale, blur)
    } else {
        RevealGeometry(
            pieces.map { it.transposed() },
            hole?.transposed(),
            soft,
            presence,
            blurScale,
            blur.map { it.copy(rect = it.rect.transposed()) },
        )
    }

    private const val SOFT_BANDS = 4

    /** Tilted, two: each is cut into strips, and with fewer bands the strips can be finer, which shows more. */
    private const val TILTED_BANDS = 2

    /**
     * A soft circle's blur rings: how far out each starts (as a share of the feather) and how strongly it blurs.
     * Drawn in this order, each over the last, so the blur strengthens with distance from the opening.
     */
    private val SOFT_RINGS = listOf(0f to 0.3f, 0.4f to 0.65f, 0.8f to 1f)

    fun smoothstep(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }
}
