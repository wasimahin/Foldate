// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

/** When to look for updates and when to bring one up. Plain sums, so they can be tested. */
internal object UpdateTiming {
    /** Coming back to Foldate looks again after this long: soon enough to count as "when you open it". */
    const val OPEN_GAP_MS = 10 * 60_000L

    /** In the background, about twice a day. */
    const val BACKGROUND_GAP_MS = 12 * 60 * 60_000L

    /** "Later" keeps the prompt away this long. About shows the update all the while. */
    const val LATER_MS = 24 * 60 * 60_000L

    /**
     * Foldate installs an update by itself only once it's been out this long, so one that turns out bad can be taken
     * back before it reaches everyone.
     */
    const val SETTLE_MS = 24 * 60 * 60_000L

    /** An update that hasn't installed itself this long after it came out needs its owner: Foldate says so instead. */
    const val OVERDUE_MS = 4 * 24 * 60 * 60_000L

    /** An update nobody took gets one reminder, this long after the first notice. */
    const val REMIND_MS = 5 * 24 * 60 * 60_000L

    /**
     * Whether it's time again, [gap] after the [last] check that got an answer (0 if none has). A check that failed
     * doesn't count, and nor does one from the future, left behind when the phone's clock was put right.
     */
    fun due(now: Long, last: Long, gap: Long): Boolean = last <= 0 || last > now || now - last >= gap

    /** Whether to bring up [version] by itself, given the version put off with Later and when. */
    fun asks(version: String, putOff: String?, putOffAt: Long, now: Long): Boolean =
        version != putOff || due(now, putOffAt, LATER_MS)

    /** Whether an update that came out at [publishedAt] (0 if unknown) may install itself. */
    fun settled(publishedAt: Long, now: Long): Boolean = publishedAt > 0 && now - publishedAt >= SETTLE_MS

    /** Whether it should have installed itself by now. One of unknown age never does, so it's overdue at once. */
    fun overdue(publishedAt: Long, now: Long): Boolean = publishedAt <= 0 || now - publishedAt >= OVERDUE_MS

    /** Whether to send a notice about [version], given the last one: its version, when, and how many it's had. */
    fun notifies(version: String, last: String?, lastAt: Long, times: Int, now: Long): Boolean =
        version != last || (times < 2 && due(now, lastAt, REMIND_MS))
}
