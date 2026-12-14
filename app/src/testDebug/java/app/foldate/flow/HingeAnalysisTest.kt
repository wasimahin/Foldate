// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.flow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HingeAnalysisTest {

    private fun ms(v: Long) = v * 1_000_000

    private fun hinge(t: Long, angle: Int) = FoldEvent(ms(t), EventSource.HINGE, "Hinge sensor: $angle°", angle = angle)
    private fun display(t: Long, id: Int, on: Boolean, size: String) =
        FoldEvent(ms(t), EventSource.DISPLAY, "Display $id ${if (on) "on" else "off"}, $size", displayId = id, screenOn = on)
    private fun switch(t: Long, toInner: Boolean, size: String) = FoldEvent(
        ms(t), EventSource.SWITCH,
        if (toInner) "Unfolded: main screen is now $size" else "Folded: main screen is now $size",
        toInner = toInner,
    )
    private fun window(t: Long, dp: Int, inner: Boolean) = FoldEvent(
        ms(t), EventSource.WINDOW,
        "Foldate's window became $dp dp wide (${if (inner) "inner" else "cover"} screen)",
    )

    /**
     * The owner's Fold 8 report from December 10, 2026 (docs/phase0-log.md), with the switch markers 0.1.1 adds.
     * A slow unfold, a slow fold, then a quick unfold and fold. The gaps between the original groups weren't
     * recorded, so the absolute times here are plausible stand-ins; the times inside each group are real.
     */
    private val fold8 = listOf(
        // Slow unfold: 90° arrives well before the switch.
        hinge(8_100, 90),
        display(9_999, 1, false, "1248×1972"),
        switch(10_000, true, "2448×1848"),
        display(10_000, 0, false, "2448×1848"),
        display(10_033, 0, true, "2448×1848"),
        window(10_033, 932, true),
        window(10_481, 704, true),
        hinge(11_253, 180),
        // Slow fold.
        hinge(20_000, 90),
        hinge(22_000, 0),
        display(23_392, 1, false, "2448×1848"),
        switch(23_398, false, "1248×1972"),
        display(23_398, 0, false, "1248×1972"),
        window(23_432, 751, false),
        display(23_473, 0, true, "1248×1972"),
        window(23_473, 475, false),
        // Quick unfold then fold.
        hinge(40_000, 90),
        display(40_060, 1, false, "1248×1972"),
        switch(40_060, true, "2448×1848"),
        display(40_060, 0, false, "2448×1848"),
        display(40_081, 0, true, "2448×1848"),
        window(40_081, 932, true),
        hinge(40_399, 180),
        hinge(41_400, 90),
        hinge(41_800, 0),
        display(42_246, 1, false, "2448×1848"),
        switch(42_254, false, "1248×1972"),
        display(42_254, 0, false, "1248×1972"),
        display(42_333, 0, true, "1248×1972"),
        window(42_333, 475, false),
    )

    @Test fun `no sensor`() {
        assertEquals(HingeKind.NO_SENSOR, HingeAnalysis.classify(false, setOf(0, 45, 90)))
    }

    @Test fun `one value is not enough to judge`() {
        assertEquals(HingeKind.WAITING, HingeAnalysis.classify(true, setOf(180)))
    }

    @Test fun `Fold 8 style stops are stops only`() {
        assertEquals(HingeKind.STOPS_ONLY, HingeAnalysis.classify(true, setOf(0, 90, 180)))
    }

    @Test fun `stops a couple of degrees off still count as stops`() {
        assertEquals(HingeKind.STOPS_ONLY, HingeAnalysis.classify(true, setOf(2, 89, 178)))
    }

    @Test fun `a few in-between angles are coarse`() {
        assertEquals(HingeKind.COARSE, HingeAnalysis.classify(true, setOf(0, 45, 90, 135, 180)))
    }

    @Test fun `many angles are continuous`() {
        assertEquals(HingeKind.CONTINUOUS, HingeAnalysis.classify(true, (0..180 step 10).toSet()))
    }

    @Test fun `waiting explanation mentions coarse resolution`() {
        assertTrue(HingeAnalysis.explain(HingeKind.WAITING, 90f).contains("90° steps"))
        assertFalse(HingeAnalysis.explain(HingeKind.WAITING, 1f).contains("steps"))
    }

    @Test fun `one moment per screen switch, in either order of input`() {
        val moments = HingeAnalysis.moments(fold8.shuffled(java.util.Random(7)))
        assertEquals(listOf(true, false, true, false), moments.map { it.toInner })
    }

    @Test fun `slow unfold keeps the early 90 degree report with its switch`() {
        val m = HingeAnalysis.moments(fold8)[0]
        assertEquals(33L, m.screenOnMs)
        assertEquals(listOf(33L, 481L), m.resizeMs)
        assertEquals(90, m.hingeBefore?.angle)
        assertEquals(-1_900L, m.offsetMs(m.hingeBefore!!))
        assertEquals(180, m.hingeAfter?.angle)
        assertEquals(1_253L, m.offsetMs(m.hingeAfter!!))
        val summary = HingeAnalysis.summary(m)
        assertTrue(summary.contains("Inner screen on 33 ms after the switch."))
        assertTrue(summary.contains("Foldate got its new size after 33 ms, then again at 481 ms."))
        assertTrue(summary.contains("Hinge sensor: 90° 1.9 s before, 180° 1.3 s after the switch."))
    }

    @Test fun `slow fold uses the last report before the switch`() {
        val m = HingeAnalysis.moments(fold8)[1]
        assertEquals(75L, m.screenOnMs)
        assertEquals(listOf(34L, 75L), m.resizeMs)
        assertEquals(0, m.hingeBefore?.angle)
        assertEquals(-1_398L, m.offsetMs(m.hingeBefore!!))
        assertNull(m.hingeAfter)
        assertTrue(HingeAnalysis.summary(m).contains("Cover screen on 75 ms after the switch."))
    }

    @Test fun `quick unfold and fold split at the halfway point`() {
        val (unfold, fold) = HingeAnalysis.moments(fold8).drop(2)
        assertEquals(21L, unfold.screenOnMs)
        assertEquals(-60L, unfold.offsetMs(unfold.hingeBefore!!))
        assertEquals(180, unfold.hingeAfter?.angle)
        assertFalse(unfold.events.any { it.angle == 0 }) // the fold's 0° belongs to the fold
        assertEquals(79L, fold.screenOnMs)
        assertEquals(0, fold.hingeBefore?.angle)
        assertEquals(-454L, fold.offsetMs(fold.hingeBefore!!))
    }

    @Test fun `overview per direction`() {
        assertEquals(
            listOf("Unfolds: 2, screen on after 33, 21 ms", "Folds: 2, screen on after 75, 79 ms"),
            HingeAnalysis.overview(HingeAnalysis.moments(fold8)),
        )
    }

    @Test fun `timeline is relative to the switch`() {
        val lines = HingeAnalysis.timeline(HingeAnalysis.moments(fold8)[0])
        assertEquals("-1900 ms  Hinge sensor: 90°", lines.first())
        assertTrue(lines.contains("0 ms  Unfolded: main screen is now 2448×1848"))
        assertTrue(lines.contains("+33 ms  Display 0 on, 2448×1848"))
    }

    @Test fun `hinge readings with no switch make no moments`() {
        assertTrue(HingeAnalysis.moments(listOf(hinge(0, 90), hinge(500, 180))).isEmpty())
    }

    @Test fun `durations read naturally`() {
        assertEquals("454 ms", HingeAnalysis.duration(454))
        assertEquals("1.9 s", HingeAnalysis.duration(1_900))
    }

    @Test fun `report has the essentials`() {
        val state = ProbeState(
            running = true,
            sensors = listOf(
                ProbeSensor("hinge_angle  Wakeup", "Samsung", 36, "android.sensor.hinge_angle", 90f, 180f, true, true, true, 17, 180f),
                ProbeSensor("Folding Angle  Non-wakeup", "Samsung", 65686, "com.samsung.sensor.folding_angle", 0.01f, 1f, false, false, false, 0, null),
            ),
            publicSeen = setOf(0, 90, 180),
            events = fold8 + hinge(60_000, 90),
            displays = listOf("Display 0 on, 1248×1972"),
        )
        val report = HingeAnalysis.report(state, "SM-F971U1", "TEST.BUILD", 37)
        assertTrue(report.contains("Device: SM-F971U1, Android API 37, build TEST.BUILD"))
        assertTrue(report.contains("Verdict: Hinge stops only"))
        assertTrue(report.contains("listener refused"))
        assertTrue(report.contains("Unfolds: 2, screen on after 33, 21 ms"))
        assertTrue(report.contains("Unfold 1:"))
        assertTrue(report.contains("Fold 4:"))
        assertTrue(report.contains("  -1900 ms  Hinge sensor: 90°"))
        assertTrue(report.contains("Readings with no screen switch nearby: 1"))
    }

    @Test fun `report numbers stay right when older folds are cut`() {
        val state = ProbeState(events = fold8)
        val report = HingeAnalysis.report(state, "M", "B", 37, maxFolds = 2)
        assertFalse(report.contains("Unfold 1:"))
        assertTrue(report.contains("Unfold 3:"))
        assertTrue(report.contains("Fold 4:"))
    }
}
