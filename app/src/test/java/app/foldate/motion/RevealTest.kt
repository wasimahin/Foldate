// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class RevealTest {
    private val w = 2448f
    private val h = 1848f
    private val dp = 2.625f

    private fun geo(look: VeilLook, p: Float, vertical: Boolean = true, speed: Float = 0f) =
        Reveal.geometry(look, w, h, p, vertical, speed, dp, 40f)

    @Test
    fun everyAnimationWorksAsGlassAndAsAColor() {
        val shapes = VeilStyle.entries.map { VeilLook(style = it) } +
            RevealShape.entries.flatMap { shape ->
                RevealAxis.entries.flatMap { axis ->
                    RevealFrom.entries.map { from -> VeilLook(custom = CustomAnimation("t", "t", shape, axis, from, soft = true)) }
                }
            }
        for (look in shapes) for (glass in listOf(false, true)) for (vertical in listOf(true, false)) {
            for (i in 0..19) {
                val g = geo(look.copy(glass = glass), i / 20f, vertical)
                assertNotNull("${look.name} at ${i / 20f}", g)
                g!!
                if (i <= 16) assertTrue("${look.name}: something covers", g.pieces.isNotEmpty() || g.hole != null)
                assertTrue("${look.name}: at most what the shader takes", g.pieces.size <= LiquidGlass.MAX_PIECES)
                assertTrue("${look.name}: blur regions", g.blur.isNotEmpty() || i > 15)
            }
            assertNull("gone at the end", geo(look.copy(glass = glass), 1f, vertical))
        }
    }

    @Test
    fun glassChangesTheMaterialNotTheMotion() {
        // The doors' moving edges are exactly where the painted doors put them, glass or not.
        for (p in listOf(0.1f, 0.35f, 0.7f)) {
            val open = w / 2f * 1.03f * p
            for (glass in listOf(false, true)) {
                val g = geo(VeilLook(style = VeilStyle.DOORS, glass = glass), p)!!
                assertEquals(w / 2f - open, g.pieces[0].r, 0.01f)
                assertEquals(w / 2f + open, g.pieces[1].l, 0.01f)
            }
        }
        // Curtain and blinds too.
        val plain = geo(VeilLook(style = VeilStyle.CURTAIN, from = SweepFrom.RIGHT), 0.4f)!!
        val glass = geo(VeilLook(style = VeilStyle.CURTAIN, from = SweepFrom.RIGHT, glass = true), 0.4f)!!
        assertEquals(plain.pieces.single().r, glass.pieces.single().r, 0.01f)
        assertEquals(w - w * 1.04f * 0.4f, glass.pieces.single().r, 0.01f)
        val blinds = geo(VeilLook(style = VeilStyle.BLINDS), 0.2f)!!.pieces.map { it.l to it.r }
        val glassBlinds = geo(VeilLook(style = VeilStyle.BLINDS, glass = true), 0.2f)!!.pieces.map { it.l to it.r }
        assertEquals(blinds, glassBlinds)
        // The very same shapes, square ones running on past the screen so only their moving edges show.
        for (style in VeilStyle.entries) {
            assertEquals(style.name, geo(VeilLook(style = style), 0.3f)!!.pieces, geo(VeilLook(style = style, glass = true), 0.3f)!!.pieces)
        }
        val door = geo(VeilLook(style = VeilStyle.DOORS, glass = true), 0.3f)!!.pieces[0]
        assertTrue(door.t < 0f && door.b > h && door.tr == 0f)
    }

    @Test
    fun onlyMovingEdgesShow() {
        // Every edge a piece shows on screen is one of the animation's moving edges: none sits on the screen's own
        // edge (where the glass would wrongly catch the light), except the whole-screen glass of Focus and Fade.
        val looks = VeilStyle.entries.filter { it != VeilStyle.FOCUS && it != VeilStyle.FADE }.map { VeilLook(style = it) } +
            RevealShape.entries.filter { it != RevealShape.FADE }.flatMap { shape ->
                listOf(false, true).map { soft -> VeilLook(custom = CustomAnimation("t", "t", shape, soft = soft)) }
            }
        // (A slide's moving edge starts at the screen's edge, so from just after the start. The outermost slats'
        // outer sides start there too and move in as the slats narrow, so only their ends are checked.)
        for (look in looks) for (vertical in listOf(true, false)) for (i in 1..19) {
            val g = geo(look, i / 20f, vertical) ?: continue
            val slats = look.style == VeilStyle.BLINDS && look.custom == null || look.custom?.shape == RevealShape.SLATS
            for (piece in g.pieces) {
                val (across, ends) = if (vertical) listOf(piece.l, piece.r) to listOf(piece.t, piece.b) else listOf(piece.t, piece.b) to listOf(piece.l, piece.r)
                val size = if (vertical) w else h
                val length = if (vertical) h else w
                if (!slats) for (side in across) assertTrue("${look.name} at ${i / 20f}: side $side", abs(side) > 1f && abs(side - size) > 1f)
                for (end in ends) assertTrue("${look.name} at ${i / 20f}: end $end", abs(end) > 1f && abs(end - length) > 1f)
            }
        }
    }

    @Test
    fun softCirclesBlurMoreFartherOut() {
        val g = geo(VeilLook(custom = CustomAnimation("c", "c", RevealShape.CIRCLE, soft = true)), 0.3f)!!
        val strengths = g.blur.map { it.strength }
        // Weakest first, so each stronger ring is drawn over it.
        assertEquals(strengths.sorted(), strengths)
        assertEquals(3, strengths.distinct().size)
        assertTrue("${g.blur.size} regions", g.blur.size < 300)
    }

    @Test
    fun aHingeAcrossTheScreenTurnsTheShape() {
        val g = geo(VeilLook(style = VeilStyle.DOORS), 0.5f, vertical = false)!!
        assertTrue("split top and bottom", g.pieces[0].b < h / 2f && g.pieces[1].t > h / 2f)
        assertTrue("spans the screen's width", g.pieces[0].l < 0f && g.pieces[0].r > w)
    }

    @Test
    fun theBlurNeverStraysIntoAHoleAndCoversTheRest() {
        for (look in listOf(VeilLook(style = VeilStyle.IRIS), VeilLook(style = VeilStyle.STRETCH, glass = true))) {
            for (i in 1..19) {
                val g = geo(look, i / 20f) ?: continue
                val hole = g.hole ?: continue
                assertTrue("${look.name} at ${i / 20f}: ${g.blur.size} regions", g.blur.size < 200)
                val r = maxOf(hole.tl, hole.tr, hole.br, hole.bl)
                val tol = max(2f * dp, r / 64f)
                // No region reaches into the hole.
                for (region in g.blur) {
                    val q = region.rect
                    for (a in 0..4) for (b in 0..4) {
                        val x = q.l + (q.r - q.l) * a / 4f
                        val y = q.t + (q.b - q.t) * b / 4f
                        assertTrue("${look.name} at ${i / 20f}: ($x, $y) is in the hole", sd(hole, x, y) > -0.75f)
                    }
                }
                // Everything clearly outside the hole is blurred.
                var y = 3f
                while (y < h) {
                    var x = 3f
                    while (x < w) {
                        if (sd(hole, x, y) > tol + 1f) {
                            assertTrue(
                                "${look.name} at ${i / 20f}: ($x, $y) isn't blurred",
                                g.blur.any { x >= it.rect.l - 0.5f && x <= it.rect.r + 0.5f && y >= it.rect.t - 0.5f && y <= it.rect.b + 0.5f },
                            )
                        }
                        x += 37f
                    }
                    y += 41f
                }
            }
        }
    }

    @Test
    fun stretchOpensAsAPillThatReachesTheEnds() {
        val look = VeilLook(style = VeilStyle.STRETCH)
        val early = geo(look, 0.05f)!!.hole!!
        assertTrue("taller than wide", early.height > early.width * 1.5f)
        assertEquals("round ends", early.width / 2f, early.tl, 0.01f)
        assertTrue("well inside the screen", early.t > 0f && early.b < h)
        assertTrue("reaches the ends by 40%", geo(look, 0.4f)!!.hole!!.let { it.t < 0f && it.b > h })
        // Opening fast stretches it further.
        assertTrue(geo(look, 0.12f, speed = 4f)!!.hole!!.height > geo(look, 0.12f)!!.hole!!.height)
    }

    @Test
    fun wholeScreenGlassDematerializes() {
        for (style in listOf(VeilStyle.FOCUS, VeilStyle.FADE)) {
            val start = geo(VeilLook(style = style, glass = true), 0f)!!
            val mid = geo(VeilLook(style = style, glass = true), 0.6f)!!
            assertEquals(RRect(0f, 0f, w, h, 40f, 40f, 40f, 40f), start.pieces.single())
            assertTrue(mid.presence < start.presence && mid.blurScale < start.blurScale)
        }
        // Focus blurs even in a color; the doors don't.
        assertTrue(Reveal.blurs(VeilLook(style = VeilStyle.FOCUS)))
        assertFalse(Reveal.blurs(VeilLook(style = VeilStyle.DOORS)))
        assertTrue(Reveal.blurs(VeilLook(style = VeilStyle.DOORS, glass = true)))
        val focus = VeilLook(style = VeilStyle.FOCUS)
        val g = geo(focus, 0f)!!
        assertEquals(Reveal.maxBlurPx(w, h), Reveal.blurPx(focus, g, g.blur.single(), w, h), 0.01f)
        val clear = VeilLook(style = VeilStyle.FOCUS, glass = true, frost = 0f)
        assertTrue(Reveal.blurPx(clear, g, g.blur.single(), w, h) < Reveal.maxBlurPx(w, h) * 0.5f)
    }

    @Test
    fun softEdgesBlurLessTowardTheEdge() {
        val g = geo(VeilLook(custom = CustomAnimation("s", "s", RevealShape.SPLIT, soft = true)), 0.4f)!!
        assertTrue(g.soft > 0f)
        // The left slab: a core and bands whose blur thins toward the opening.
        val left = g.blur.filter { it.rect.r <= w / 2f }.sortedBy { it.rect.l }
        assertEquals(5, left.size)
        assertEquals(1f, left.first().strength, 0f)
        assertTrue(left.zipWithNext().all { (a, b) -> b.strength < a.strength })
        assertEquals(g.pieces[0].r, left.last().rect.r, 0.5f)
    }

    @Test
    fun customSlatsAndSlides() {
        val slats = geo(VeilLook(custom = CustomAnimation("s", "s", RevealShape.SLATS, count = 7)), 0f)!!
        assertEquals(7, slats.pieces.size)
        for (from in RevealFrom.entries) {
            val g = geo(VeilLook(custom = CustomAnimation("s", "s", RevealShape.SLIDE, from = from)), 0.5f)!!
            val piece = g.pieces.single()
            when (from) {
                RevealFrom.LEFT -> assertTrue(piece.l > w * 0.4f && piece.r > w)
                RevealFrom.RIGHT -> assertTrue(piece.r < w * 0.6f && piece.l < 0f)
                RevealFrom.TOP -> assertTrue(piece.t > h * 0.4f && piece.b > h)
                RevealFrom.BOTTOM -> assertTrue(piece.b < h * 0.6f && piece.t < 0f)
            }
        }
    }

    @Test
    fun pacesStartAndEndInPlace() {
        for (pace in RevealPace.entries) {
            assertEquals(0f, pace.apply(0f), 0.001f)
            assertEquals(1f, pace.apply(1f), 0.001f)
            for (i in 0..100) assertTrue(pace.apply(i / 100f) in 0f..1f)
        }
        assertTrue(RevealPace.GENTLE.apply(0.3f) < 0.3f)
        assertTrue(RevealPace.QUICK.apply(0.3f) > 0.3f)
    }

    @Test
    fun customAnimationsSurviveSaving() {
        val a = CustomAnimation("c1", "Wave; one\nline", RevealShape.SLATS, RevealAxis.ACROSS, RevealFrom.BOTTOM, 14, RevealPace.WOBBLE, true)
        val back = CustomAnimation.decode(a.encode())!!
        assertEquals(a.copy(name = "Wave  one line"), back)
        val list = listOf(a, CustomAnimation("c2", "Plain"))
        assertEquals(list.map { it.id }, CustomAnimation.decodeAll(CustomAnimation.encodeAll(list)).map { it.id })
        assertNull(CustomAnimation.decode("junk"))
        assertEquals(CustomAnimation.MAX_SLATS, CustomAnimation.decode("x;y;SLATS;HINGE;LEFT;99;EVEN;0")!!.count)
        assertEquals(RevealShape.SPLIT, CustomAnimation.decode("x;y;NOPE;HINGE;LEFT;5;EVEN;0")!!.shape)
        assertNull(CustomAnimation.decode("x;y;SPLIT;HINGE;LEFT;5;EVEN"))
        assertTrue(CustomAnimation.decodeAll(null).isEmpty())
    }

    @Test
    fun oldGlassStylesBecomeGlassLooks() {
        assertEquals(VeilStyle.DOORS to 0.3f, VeilStyle.legacy("LIQUID_GLASS"))
        assertEquals(VeilStyle.DOORS to 1f, VeilStyle.legacy("FROSTED_DOORS"))
        assertEquals(VeilStyle.CURTAIN to 1f, VeilStyle.legacy("BLUR_SWEEP"))
        assertEquals(VeilStyle.FOCUS to null, VeilStyle.legacy("BLUR"))
        assertNull(VeilStyle.legacy("DOORS"))
    }

    /** Signed distance to a rounded rectangle, negative inside. */
    private fun sd(r: RRect, x: Float, y: Float): Float {
        val cx = (r.l + r.r) / 2f
        val cy = (r.t + r.b) / 2f
        val hx = (r.r - r.l) / 2f
        val hy = (r.b - r.t) / 2f
        val qx = x - cx
        val qy = y - cy
        val rad = min(if (qx < 0) (if (qy < 0) r.tl else r.bl) else (if (qy < 0) r.tr else r.br), min(hx, hy))
        val dx = abs(qx) - hx + rad
        val dy = abs(qy) - hy + rad
        return min(max(dx, dy), 0f) + hypot(max(dx, 0f), max(dy, 0f)) - rad
    }

    @Suppress("unused")
    private fun len(x: Float, y: Float) = sqrt(x * x + y * y)
}
