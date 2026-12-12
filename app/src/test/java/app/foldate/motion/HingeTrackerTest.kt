// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HingeTrackerTest {
    private fun HingeTracker.at(t: Long): Float {
        tick(t)
        return angle
    }

    @Test
    fun unfoldIsPacedByTheTimeFromTentToOpened() {
        val h = HingeTracker()
        h.startAt("CLOSED", 0)
        h.onCommit("TENT", 1_000)
        assertEquals(12f, h.angle, 0.01f)
        h.onCommit("OPENED", 1_800) // 80° in 0.8 s: 0.1°/ms
        assertEquals(92f, h.angle, 0.01f)
        assertEquals(132f, h.at(2_200), 0.5f)
        assertEquals(172f, h.at(3_500), 0.01f) // holds short of fully open until the sensor says so
        assertFalse(h.moving)
        h.onHinge(180f, 3_600)
        assertEquals(180f, h.angle, 0.01f)
    }

    @Test
    fun foldGoesAtTheLastUnfoldSpeedFromTheSensorsNinety() {
        val h = HingeTracker()
        h.startAt("CLOSED", 0)
        h.onCommit("TENT", 0)
        h.onCommit("OPENED", 2_000) // slow: 0.04°/ms
        h.onHinge(180f, 4_000)
        h.onHinge(90f, 10_000)
        assertEquals(125f, h.angle, 0.01f)
        assertEquals(85f, h.at(11_000), 0.5f)
        assertEquals(15f, h.at(20_000), 0.01f) // waits near shut for the sensor's 0
        h.onHinge(0f, 20_500)
        assertEquals(12f, h.angle, 0.01f)
        h.onCommit("CLOSED", 20_700)
        assertEquals(3f, h.angle, 0.01f)
    }

    @Test
    fun theSensorsNinetyWhileOpeningIsNotAFold() {
        val h = HingeTracker()
        h.startAt("CLOSED", 0)
        h.onCommit("TENT", 0)
        h.onHinge(90f, 300)
        assertEquals(60f, h.angle, 0.01f)
        h.onCommit("OPENED", 500)
        h.onHinge(90f, 520) // late report of the same opening
        assertTrue(h.moving)
        assertTrue(h.at(600) > 92f)
    }

    @Test
    fun startingOpenRestsAtFullyOpenAndAStateChangeWhileOpenDoesNotRestartTheRamp() {
        val h = HingeTracker()
        h.startAt("OPENED", 0)
        assertEquals(180f, h.angle, 0.01f)
        assertFalse(h.moving)
        h.onCommit("HALF_OPENED", 100)
        h.onCommit("OPENED", 200)
        assertEquals(180f, h.angle, 0.01f)
        h.onHinge(90f, 1_000)
        assertEquals(125f, h.angle, 0.01f)
        assertTrue(h.moving)
    }

    @Test
    fun openingStraightFromSleepUsesTheLastPace() {
        val h = HingeTracker()
        h.startAt("CLOSED", 0)
        h.onCommit("OPENED", 1_000) // no TENT from a sleeping cover screen
        assertEquals(92f, h.angle, 0.01f)
        assertEquals(92f + HingeTracker.DEFAULT_PACE * 200, h.at(1_200), 0.5f)
    }
}
