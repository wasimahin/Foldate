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

    /** The sensor's first reading arrives as soon as it's registered: where the hinge is, not a movement. */
    private fun tracker(state: String, firstReading: Float): HingeTracker =
        HingeTracker().apply {
            startAt(state, 0)
            onHinge(firstReading, 0)
        }

    @Test
    fun unfoldIsPacedByTheTimeFromTentToOpened() {
        val h = tracker("CLOSED", 0f)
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
        val h = tracker("CLOSED", 0f)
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
        val h = tracker("CLOSED", 0f)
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
        val h = tracker("OPENED", 180f)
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
    fun openingFromSleepStartsLowAndIsPacedByTheSensorsNinety() {
        // From sleep One UI commits OPENED as the hinge starts moving (about 5°), not at 92°.
        val h = tracker("CLOSED", 0f)
        h.onCommit("OPENED", 1_000)
        assertEquals(12f, h.angle, 0.01f)
        assertEquals(12f + HingeTracker.DEFAULT_PACE * 200, h.at(1_200), 0.5f)
        assertEquals("waits at 60° for the sensor", 60f, h.at(1_600), 0.01f)
        h.onHinge(90f, 1_600) // 55° in 0.6 s
        assertEquals(60f, h.angle, 0.01f)
        assertTrue("still opening, not folding", h.moving)
        assertEquals(60f + 55f / 600f * 400f, h.at(2_000), 0.5f)
        h.onHinge(180f, 2_800)
        assertEquals(180f, h.angle, 0.01f)
    }

    @Test
    fun anOpeningFromTheCoverScreenMovesAtTheUsualPaceUntilTheSensorConfirms() {
        val h = tracker("CLOSED", 0f)
        h.onCommit("TENT", 1_000)
        assertEquals(HingeTracker.OPENING_DEG, h.angle, 0.01f)
        assertTrue("moving from TENT", h.moving)
        h.tick(1_200)
        assertTrue("moved on at the last pace (${h.angle})", h.angle > HingeTracker.OPENING_DEG + 5f)
        h.tick(5_000)
        assertEquals("no further than the sensor can confirm", HingeTracker.TENT_RAMP_DEG, h.angle, 0.01f)
        // The sensor's 90 at 1.4 s after TENT: 48° in 400 ms gives this opening's pace, on toward the lid switch.
        h.onHinge(90f, 5_100)
        assertEquals(HingeTracker.HINGE90_OPENING_DEG, h.angle, 0.01f)
        h.tick(5_200)
        assertTrue("on past the sensor's 90 (${h.angle})", h.angle > HingeTracker.HINGE90_OPENING_DEG)
        h.tick(9_000)
        assertEquals("up to the lid switch", HingeTracker.LID_DEG, h.angle, 0.01f)
    }

    @Test
    fun aSensorThatReportsEveryAngleIsFollowedAsIs() {
        val h = tracker("CLOSED", 0f)
        h.onCommit("HALF_OPENED", 100)
        h.onHinge(23.5f, 120)
        assertTrue(h.continuous)
        assertEquals(23.5f, h.angle, 0.01f)
        h.onHinge(90f, 300)
        assertEquals(90f, h.angle, 0.01f)
        assertFalse(h.moving)
        h.onHinge(141f, 400)
        assertEquals(141f, h.angle, 0.01f)
        // Closing: the commit doesn't move the angle; the sensor does.
        h.onHinge(20f, 600)
        h.onCommit("CLOSED", 610)
        assertEquals(20f, h.angle, 0.01f)
        h.onHinge(8f, 650)
        assertEquals(8f, h.angle, 0.01f)
    }

    @Test
    fun aHingeFirstSeenPartOpenIsNotAFold() {
        // Foldate starts while the phone rests part open: the sensor's first reading is 90.
        val h = tracker("OPENED", 90f)
        assertEquals(HingeTracker.PART_OPEN_DEG, h.angle, 0.01f)
        assertFalse(h.moving)
        h.onHinge(180f, 1_000)
        assertEquals(180f, h.angle, 0.01f)
        h.onHinge(90f, 2_000)
        assertTrue("from 180 to 90 is a fold", h.moving && h.angle <= 125f)
    }
}
