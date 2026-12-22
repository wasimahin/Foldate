// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlwaysViewTest {
    @Test
    fun theTextMovesEveryMinuteAndNeverFar() {
        val spots = (0L until 24L).map { textNudge(it, 1_000f) }
        assertEquals("a new place each minute", 24, spots.map { (x, y) -> x.toInt() to y.toInt() }.toSet().size)
        assertTrue(spots.all { (x, y) -> hypot(x, y) <= 50.1f })
        assertTrue("far enough to rest what was lit", spots.zipWithNext { a, b -> hypot(a.first - b.first, a.second - b.second) }.min() > 20f)
        assertTrue("and centred over time", hypot(spots.map { it.first }.average(), spots.map { it.second }.average()) < 1.0)
    }
}
