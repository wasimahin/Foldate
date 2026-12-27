// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlwaysExtrasTest {
    private fun at(hour: Int, minute: Int = 0, second: Int = 0, zone: String = "UTC", month: Int = Calendar.MARCH, day: Int = 10): Calendar =
        Calendar.getInstance(TimeZone.getTimeZone(zone)).apply {
            clear()
            set(2026, month, day, hour, minute, second)
        }

    @Test
    fun `night is from ten to seven`() {
        assertFalse(isNight(at(21, 59)))
        assertTrue(isNight(at(22)))
        assertTrue(isNight(at(0)))
        assertTrue(isNight(at(6, 59)))
        assertFalse(isNight(at(7)))
    }

    @Test
    fun `knows when night begins and ends`() {
        assertEquals(60_000L, untilNightChanges(at(21, 59)))
        assertEquals(9 * 3_600_000L, untilNightChanges(at(22)))
        assertEquals(1_000L, untilNightChanges(at(6, 59, 59)))
        assertEquals(15 * 3_600_000L, untilNightChanges(at(7)))
        // Whenever it's asked, the answer is ahead and the state really is another one then.
        for (m in 0 until 24 * 60 step 7) {
            val now = at(m / 60, m % 60, 30)
            val then = (now.clone() as Calendar).apply { timeInMillis += untilNightChanges(now) }
            assertTrue(isNight(now) != isNight(then))
        }
    }

    @Test
    fun `goes off after its time and stays off until it's fresh`() {
        val timer = StayTimer()
        assertFalse(timer.over(StayOn.FIVE, 1_000))
        timer.on(1_000)
        timer.on(200_000)
        assertFalse(timer.over(StayOn.FIVE, 300_999))
        assertEquals(1L, timer.left(StayOn.FIVE, 300_999))
        assertTrue(timer.over(StayOn.FIVE, 301_000))
        assertNull(timer.left(StayOn.FIVE, 301_000))
        // A longer time chosen meanwhile counts from the same start.
        assertFalse(timer.over(StayOn.FIFTEEN, 301_000))
        timer.fresh()
        assertFalse(timer.over(StayOn.FIVE, 999_999))
    }

    @Test
    fun `stays on for good when that's what is asked`() {
        val timer = StayTimer().apply { on(0) }
        assertFalse(timer.over(StayOn.ALWAYS, Long.MAX_VALUE))
        assertNull(timer.left(StayOn.ALWAYS, 5))
    }

    @Test
    fun `counts the days`() {
        assertEquals("12 days to Holiday", countdownText(" Holiday ", 112, 100))
        assertEquals("Holiday tomorrow", countdownText("Holiday", 101, 100))
        assertEquals("Holiday today", countdownText("Holiday", 100, 100))
        assertNull(countdownText("Holiday", 99, 100))
        assertEquals("3 days to go", countdownText("", 103, 100))
        assertEquals("Tomorrow", countdownText("", 101, 100))
        assertEquals("Today", countdownText("", 100, 100))
    }

    @Test
    fun `the day is the phone's own, on either side of Greenwich`() {
        val day = dayOf(at(12))
        assertEquals(day, dayOf(at(0, zone = "Asia/Tokyo")))
        assertEquals(day, dayOf(at(23, 59, 59, zone = "Asia/Tokyo")))
        assertEquals(day, dayOf(at(0, zone = "America/Los_Angeles")))
        assertEquals(day, dayOf(at(23, 59, 59, zone = "America/Los_Angeles")))
        assertEquals(day + 1, dayOf(at(0, zone = "America/Los_Angeles", day = 11)))
    }

    @Test
    fun `the second clock names the day only when it's another one`() {
        val time = { c: Calendar -> "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)) }
        val day = { c: Calendar -> "day ${c.get(Calendar.DAY_OF_MONTH)}" }
        val tokyo = TimeZone.getTimeZone("Asia/Tokyo")
        assertEquals("Tokyo 19:30", zoneText("Tokyo", tokyo, at(10, 30), time, day))
        assertEquals("Tokyo 01:15 day 11", zoneText("Tokyo", tokyo, at(16, 15), time, day))
        assertEquals("Tokyo 08:00 day 1", zoneText("Tokyo", tokyo, at(23, month = Calendar.DECEMBER, day = 31), time, day))
    }

    @Test
    fun `a saved design comes back the same`() {
        val look = AlwaysLook(
            back = AlwaysBack.ANIMATED, color = -123, tint = 0x336699, speed = 0.25f, clock = ClockFace.FLIP, clockSize = 0.75f, seconds = true,
            place = TextPlace.BOTTOM, side = TextSide.RIGHT, ink = -1,
        )
        val saved = listOf(SavedDesign("Night & day = 100% ü", look), SavedDesign("Plain", AlwaysLook()))
        val back = SavedDesign.decodeAll(SavedDesign.encodeAll(saved))
        assertEquals(saved.map { it.name }, back.map { it.name })
        assertEquals(look, back[0].look)
        assertEquals(AlwaysLook(), back[1].look)
    }

    @Test
    fun `a design leaves out what is the user's own`() {
        val mine = AlwaysLook(on = true, message = "Call 555", zone = "Asia/Tokyo", countTo = 9, countName = "Trip", brightness = 0.3f, music = true)
        val line = SavedDesign("Mine", mine).encode()
        for (own in listOf("555", "Tokyo", "Trip", "music", "sound")) assertFalse(own in line)
    }

    @Test
    fun `odd values in a design take their defaults`() {
        val look = decodeDesign("back=NOPE&speed=NaN&amount=7&clock=FLIP&seconds=maybe&color=red")!!
        assertEquals(AlwaysLook().back, look.back)
        assertEquals(AlwaysLook().speed, look.speed)
        assertEquals(1f, look.amount)
        assertEquals(ClockFace.FLIP, look.clock)
        assertNull(look.color)
        assertNull(decodeDesign(""))
        assertNull(SavedDesign.decode("back=GLOW"))
        assertEquals(emptyList<SavedDesign>(), SavedDesign.decodeAll(null))
    }

    @Test
    fun `says how long charging takes`() {
        assertEquals("charging", chargeText(-1))
        assertEquals("nearly full", chargeText(20_000))
        assertEquals("full in 1 min", chargeText(30_000))
        assertEquals("full in 59 min", chargeText(59 * 60_000L))
        assertEquals("full in 1 h", chargeText(60 * 60_000L))
        assertEquals("full in 1 h 25 min", chargeText(85 * 60_000L))
    }

    @Test
    fun `text that doesn't fit beside the rest gets its own line`() {
        val fits = { s: String -> s.length <= 20 }
        assertEquals(listOf("Wed  ·  100%", "Tokyo 10:00"), wrapped(listOf(listOf("Wed", "100%"), listOf("Tokyo 10:00")), fits))
        assertEquals(listOf("Buenos Aires 10:53", "118 days to something long", "a"), wrapped(listOf(listOf("Buenos Aires 10:53", "118 days to something long", "a")), fits))
        assertEquals(listOf("a  ·  b  ·  c"), wrapped(listOf(emptyList(), listOf("a", "b", "c")), fits))
    }
}
