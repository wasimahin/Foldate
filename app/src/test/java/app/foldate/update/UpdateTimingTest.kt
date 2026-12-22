// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTimingTest {
    private val hour = 60 * 60_000L
    private val now = 1_800_000_000_000L

    @Test
    fun looksAgainOnlyAfterTheGap() {
        assertTrue("never looked", UpdateTiming.due(now, 0, UpdateTiming.OPEN_GAP_MS))
        assertFalse(UpdateTiming.due(now, now - 60_000, UpdateTiming.OPEN_GAP_MS))
        assertTrue(UpdateTiming.due(now, now - 2 * hour, UpdateTiming.OPEN_GAP_MS))
        assertFalse(UpdateTiming.due(now, now - 11 * hour, UpdateTiming.BACKGROUND_GAP_MS))
        assertTrue(UpdateTiming.due(now, now - 12 * hour, UpdateTiming.BACKGROUND_GAP_MS))
    }

    @Test
    fun aClockPutBackDoesNotStopIt() {
        assertTrue(UpdateTiming.due(now, now + 400 * hour, UpdateTiming.BACKGROUND_GAP_MS))
    }

    @Test
    fun laterHoldsForADayAndOnlyForThatVersion() {
        assertTrue(UpdateTiming.asks("0.5.0-beta.6", null, 0, now))
        assertFalse(UpdateTiming.asks("0.5.0-beta.6", "0.5.0-beta.6", now - hour, now))
        assertTrue(UpdateTiming.asks("0.5.0-beta.6", "0.5.0-beta.6", now - 25 * hour, now))
        assertTrue(UpdateTiming.asks("0.5.0-beta.7", "0.5.0-beta.6", now - hour, now))
    }
}
