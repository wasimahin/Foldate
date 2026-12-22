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
     * Whether it's time again, [gap] after the [last] check that got an answer (0 if none has). A check that failed
     * doesn't count, and nor does one from the future, left behind when the phone's clock was put right.
     */
    fun due(now: Long, last: Long, gap: Long): Boolean = last <= 0 || last > now || now - last >= gap

    /** Whether to bring up [version] by itself, given the version put off with Later and when. */
    fun asks(version: String, putOff: String?, putOffAt: Long, now: Long): Boolean =
        version != putOff || due(now, putOffAt, LATER_MS)
}
