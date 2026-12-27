// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldCounterTest {
    private val zone: TimeZone = TimeZone.getTimeZone("America/New_York")
    private val minute = 60_000L
    private val hour = 60 * minute

    private fun at(text: String): Long = LocalDateTime.parse(text).atZone(ZoneId.of(zone.id)).toInstant().toEpochMilli()

    private fun day(text: String): Long = LocalDateTime.parse("${text}T12:00").toLocalDate().toEpochDay()

    /** A counter and its two clocks, which run together. */
    private inner class Phone(var wall: Long, days: Map<Long, FoldDay> = emptyMap()) {
        val counter = FoldCounter(days) { zone }
        var steady = 5_000L

        fun state(opened: Boolean?, awake: Boolean = true) = counter.now(opened, awake, wall, steady)

        fun pass(ms: Long) {
            wall += ms
            steady += ms
        }

        fun read() = counter.read(wall.also { counter.pass(wall, steady) })
    }

    @Test
    fun `counts openings, not closings or the state it starts in`() {
        val p = Phone(at("2026-12-25T09:10:00"))
        p.state(true)
        assertEquals(0, p.read().today.opens)
        p.state(false)
        p.state(true)
        p.state(true)
        p.state(false)
        assertEquals(1, p.read().today.opens)
        p.pass(hour)
        p.state(true)
        assertEquals(listOf(1, 1), p.read().today.hours.subList(9, 11))
    }

    @Test
    fun `an opening it couldn't see isn't guessed`() {
        val p = Phone(at("2026-12-25T09:10:00"))
        p.state(false)
        p.state(null, awake = false)
        p.state(true)
        assertEquals(0, p.read().today.opens)
    }

    @Test
    fun `time goes to the screen that was on`() {
        val p = Phone(at("2026-12-25T09:00:00"))
        p.state(false)
        p.pass(5 * minute)
        p.state(true)
        p.pass(20 * minute)
        p.state(true, awake = false)
        p.pass(3 * hour)
        p.state(true)
        p.pass(minute)
        val today = p.read().today
        assertEquals(5 * minute, today.cover)
        assertEquals(21 * minute, today.inner)
        assertEquals(26 * minute, today.total)
    }

    @Test
    fun `a stretch over midnight is split between the days`() {
        val p = Phone(at("2026-12-24T23:50:00"))
        p.state(true)
        p.pass(30 * minute)
        val days = p.read().days
        assertEquals(7, days.size)
        assertEquals(day("2026-12-25"), days[6].day)
        assertEquals(10 * minute, days[5].inner)
        assertEquals(20 * minute, days[6].inner)
    }

    @Test
    fun `nights when the clocks change`() {
        // Forward: the day is 23 hours long. Back: 25.
        for ((evening, morning) in listOf("2026-03-07T23:00:00" to "2026-03-08", "2026-10-31T23:00:00" to "2026-11-01", "2026-03-08T23:00:00" to "2026-03-09", "2026-11-01T23:00:00" to "2026-11-02")) {
            val p = Phone(at(evening))
            p.state(true)
            p.pass(6 * hour)
            val days = p.read().days
            assertEquals(evening, day(morning), days[6].day)
            assertEquals(evening, 1 * hour, days[5].inner)
            assertEquals(evening, 5 * hour, days[6].inner)
        }
    }

    @Test
    fun `setting the clock doesn't add time`() {
        val p = Phone(at("2026-12-25T09:00:00"))
        p.state(true)
        p.pass(minute)
        p.wall += 5 * hour
        assertEquals(minute, p.read().today.inner)
        p.wall -= 5 * hour
        p.pass(minute)
        assertEquals(2 * minute, p.read().today.inner)
    }

    @Test
    fun `the usual is known after three days, and goes by the time of day`() {
        fun steadyDay(d: Long) = FoldDay(d, List(24) { 2 })
        val today = day("2026-12-25")
        val two = listOf(1L, 2L).associate { today - it to steadyDay(today - it) }
        assertNull(Phone(at("2026-12-25T12:30:00"), two).read().usual)
        val three = two + (today - 5 to steadyDay(today - 5))
        // Two an hour, so 25 by half past twelve. Days without any use, or from long ago, don't pull it down.
        assertEquals(25, Phone(at("2026-12-25T12:30:00"), three + (today - 60 to FoldDay(today - 60, inner = 1))).read().usual)
        assertEquals(0, Phone(at("2026-12-25T00:00:00"), three).read().usual)
    }

    @Test
    fun `only changed days are saved, and very old ones go`() {
        val today = day("2026-12-25")
        val old = today - 500
        val p = Phone(at("2026-12-25T09:00:00"), mapOf(old to FoldDay(old, inner = 9), today - 1 to FoldDay(today - 1, inner = 9)))
        p.state(false)
        p.state(true)
        val (changed, gone) = p.counter.taken(p.wall)
        assertEquals(listOf(today), changed.map { it.day })
        assertEquals(listOf(old), gone)
        assertTrue(p.counter.taken(p.wall).first.isEmpty())
        p.counter.clear()
        assertEquals(0, p.read().today.opens)
    }

    @Test
    fun `a day comes back as it was saved, and a broken one is left out`() {
        val day = FoldDay(20_812, List(24) { it }, inner = 123, cover = 45)
        assertEquals(day, FoldDay.decode(day.day, day.encode()))
        for (bad in listOf(null, "", "1,2", "1,2,3.4", "x,2,${FoldDay.NO_HOURS.joinToString(".")}")) assertNull(FoldDay.decode(1, bad))
    }
}
