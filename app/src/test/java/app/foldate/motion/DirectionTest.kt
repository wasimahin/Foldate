// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Which way animations open: with the crease on every phone and rotation, as chosen, and at an angle. */
class DirectionTest {
    private val dp = 2.625f

    @Test
    fun theCreaseIsKnownHoweverTheScreenIsShapedOrTurned() {
        val wide = InnerScreen(2448, 1848) // Fold 8
        val tall = InnerScreen(1968, 2184) // Fold 7
        for (screen in listOf(wide, tall)) {
            assertTrue(screen.creaseUpright(0))
            assertFalse(screen.creaseUpright(1))
            assertTrue(screen.creaseUpright(2))
            assertFalse(screen.creaseUpright(3))
        }
        // A phone whose crease runs across it.
        val flat = InnerScreen(1080, 2640, upright = false)
        assertFalse(flat.creaseUpright(0))
        assertTrue(flat.creaseUpright(1))
    }

    @Test
    fun doorsOpenFromTheCreaseOnATallScreen() {
        // Up to beta 4 the Fold 7 held upright got doors that opened up and down.
        val upright = InnerScreen(1968, 2184).creaseUpright(0)
        val g = Reveal.geometry(VeilLook(style = VeilStyle.DOORS), 1968f, 2184f, 0.5f, upright, 0f, dp, 40f)!!
        assertTrue("the left door ends left of the middle", g.pieces[0].r < 984f)
        assertTrue("the doors are as tall as the screen", g.pieces.all { it.t <= 0f && it.b >= 2184f })
    }

    @Test
    fun aChosenDirectionStaysWhicheverWayTheCreaseRuns() {
        for (style in VeilStyle.entries.filter { it.turns }) for (glass in listOf(false, true)) {
            val look = VeilLook(style = style, glass = glass)
            fun at(way: OpenWay, crease: Boolean) =
                Reveal.geometry(look.copy(way = way), 2448f, 1848f, 0.4f, crease, 0f, dp, 40f)!!.let { it.pieces to it.hole }
            assertEquals(at(OpenWay.SIDEWAYS, true), at(OpenWay.SIDEWAYS, false))
            assertEquals(at(OpenWay.UPRIGHT, true), at(OpenWay.UPRIGHT, false))
            assertEquals(at(OpenWay.FOLD, true), at(OpenWay.SIDEWAYS, true))
            assertEquals(at(OpenWay.FOLD, false), at(OpenWay.UPRIGHT, true))
        }
    }

    @Test
    fun curtainComesFromEverySide() {
        fun piece(from: SweepFrom) = Reveal.geometry(VeilLook(style = VeilStyle.CURTAIN, from = from), 2448f, 1848f, 0.5f, true, 0f, dp, 40f)!!.pieces.single()
        assertEquals(2448f * 0.52f, piece(SweepFrom.LEFT).l, 0.5f)
        assertEquals(2448f * 0.48f, piece(SweepFrom.RIGHT).r, 0.5f)
        assertEquals(1848f * 0.52f, piece(SweepFrom.TOP).t, 0.5f)
        assertEquals(1848f * 0.48f, piece(SweepFrom.BOTTOM).b, 0.5f)
    }

    @Test
    fun theAngleIsKeptAndOldAnimationsHaveNone() {
        val c = CustomAnimation("a", "Slant", RevealShape.SLIDE, from = RevealFrom.TOP, angle = -35)
        assertEquals(c, CustomAnimation.decode(c.encode()))
        assertEquals(0, CustomAnimation.decode("a;Old;SPLIT;HINGE;LEFT;8;EVEN;0")!!.angle)
        assertEquals(45, CustomAnimation.decode("a;Far;SPLIT;HINGE;LEFT;8;EVEN;0;900")!!.angle)
        assertEquals(0, CustomAnimation.decode("a;Odd;SPLIT;HINGE;LEFT;8;EVEN;0;x")!!.angle)
    }

    /** Whether a screen point is under the cover, the way the shader works it out. */
    private fun covered(g: RevealGeometry, x: Float, y: Float, w: Float, h: Float): Boolean {
        val t = g.tilt
        val ox = x - w / 2f
        val oy = y - h / 2f
        val fx = if (t == null) x else t.cos * ox + t.sin * oy + t.w / 2f
        val fy = if (t == null) y else t.cos * oy - t.sin * ox + t.h / 2f
        fun inside(r: RRect): Boolean {
            if (fx < r.l || fx > r.r || fy < r.t || fy > r.b) return false
            val rad = r.tl
            val dx = maxOf(r.l + rad - fx, fx - (r.r - rad), 0f)
            val dy = maxOf(r.t + rad - fy, fy - (r.b - rad), 0f)
            return dx * dx + dy * dy <= rad * rad || rad < 0.5f || dx == 0f || dy == 0f
        }
        return g.hole?.let { !inside(it) } ?: g.pieces.any { inside(it) }
    }

    @Test
    fun aTiltedAnimationCoversTheWholeScreenThenClearsAndItsBlurFollows() {
        val screens = listOf(2448f to 1848f, 1968f to 2184f, 1248f to 1972f)
        for (shape in RevealShape.entries.filter { it.hasAngle }) for (angle in listOf(-45, -20, 5, 30, 45)) {
            for (axis in RevealAxis.entries) for (from in RevealFrom.entries) for ((w, h) in screens) {
                val c = CustomAnimation("t", "t", shape, axis, from, angle = angle)
                val name = "$shape $angle° $axis $from on ${w.toInt()}x${h.toInt()}"
                fun at(p: Float) = Reveal.geometry(VeilLook(custom = c, glass = true), w, h, p, true, 0f, dp, 40f)
                val start = at(0f)!!
                for (x in listOf(1f, w / 2f + 3f, w - 1f)) for (y in listOf(1f, h / 2f + 3f, h - 1f)) {
                    assertTrue("$name covers $x,$y at first", covered(start, x, y, w, h))
                }
                assertNull(at(1f))
                if (shape != RevealShape.SLATS && shape != RevealShape.STRETCH) {
                    assertTrue("$name is clear by the end", at(0.998f)!!.let { g -> !covered(g, 1f, 1f, w, h) && !covered(g, w - 1f, h - 1f, w, h) })
                }
                val mid = at(0.4f)!!
                assertTrue("$name: ${mid.blur.size} blur regions", mid.blur.size <= 300)
                assertTrue(mid.blur.all { it.rect.l >= -0.01f && it.rect.t >= -0.01f && it.rect.r <= w + 0.01f && it.rect.b <= h + 0.01f })
                // Blurred where it's covered, away from the steps at the edges.
                if (shape == RevealShape.SLATS || shape == RevealShape.BAND) continue
                var wrong = 0
                var all = 0
                for (i in 0 until 40) for (j in 0 until 40) {
                    val x = (i + 0.5f) * w / 40
                    val y = (j + 0.5f) * h / 40
                    all++
                    if (covered(mid, x, y, w, h) != mid.blur.any { x in it.rect.l..it.rect.r && y in it.rect.t..it.rect.b }) wrong++
                }
                assertTrue("$name: blur off at $wrong of $all points", wrong <= all * 0.03)
            }
        }
    }

    @Test
    fun straightCustomAnimationsAreUnchanged() {
        val c = CustomAnimation("t", "t", RevealShape.SPLIT)
        val g = Reveal.geometry(VeilLook(custom = c), 2448f, 1848f, 0.4f, true, 0f, dp, 40f)!!
        assertNull(g.tilt)
        assertTrue(abs(g.pieces[0].r - (1224f - 1224f * 1.03f * 0.4f)) < 0.5f)
    }
}
