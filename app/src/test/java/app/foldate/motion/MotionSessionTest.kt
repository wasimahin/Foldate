// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToLong

private val SAMSUNG = mapOf("CLOSED" to 0, "TENT" to 1, "HALF_OPENED" to 2, "OPENED" to 3)
private fun nameOf(id: Int) = SAMSUNG.entries.first { it.value == id }.key

private fun dataFile(name: String): File {
    var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
    while (dir != null) {
        val f = File(dir, "docs/data/$name")
        if (f.exists()) return f
        dir = dir.parentFile
    }
    error("Missing docs/data/$name")
}

/** Logcat lines (`-v epoch`) from the read-only hinge log check: 6 natural opens and closes, no Early wake. */
private fun logcatEvents(name: String): List<Pair<Long, HingeSignal>> {
    val stamp = Regex("""^\s*(\d+\.\d+)""")
    val raw = dataFile(name).readLines().mapNotNull { line ->
        val t = stamp.find(line)?.groupValues?.get(1)?.toDouble() ?: return@mapNotNull null
        val s = HingeLog.parse(line) ?: return@mapNotNull null
        t to s
    }
    val t0 = raw.first().first
    return raw.map { ((it.first - t0) * 1000).roundToLong() to it.second }
}

/** The Early wake watcher's log (3 awake opens), minus the OPENED commits its own requests caused. */
private fun watcherEvents(name: String): List<Pair<Long, HingeSignal>> {
    val line = Regex("""^(\d+\.\d+) (.*)$""")
    var lastRequest = -1.0
    val raw = mutableListOf<Pair<Double, HingeSignal>>()
    for (l in dataFile(name).readLines()) {
        val m = line.find(l) ?: continue
        val t = m.groupValues[1].toDouble()
        val body = m.groupValues[2]
        val parts = body.split(" ")
        when {
            body.startsWith("REQUEST") -> lastRequest = t
            body.startsWith("angle ") -> raw += t to HingeSignal.Angle(parts[1].toInt())
            body.startsWith("COMMIT ") -> if (!(parts[1] == "OPENED" && t - lastRequest < 0.05)) {
                raw += t to HingeSignal.Commit(SAMSUNG.getValue(parts[1]), parts[1])
            }
            body.startsWith("policy ") -> raw += t to HingeSignal.Policy(parts[1].toInt(), parts[3])
        }
    }
    val t0 = raw.first().first
    return raw.map { ((it.first - t0) * 1000).roundToLong() to it.second }
}

/**
 * The 0.2.0 live test on the owner's Fold 8 (December 11): 27 gestures, 13 unfolds and the folds between them,
 * with direction changes. The bridge logged only angles, so One UI's lines are added back the way the December 10
 * hinge log shows them: TENT at the first opening sample, policy OPENED at 90°, policy TENT below 80° while
 * folding, and CLOSED at the lid switch (0.45 s after the last sample, or between the two lowest samples
 * where the hand closed and opened again, as the 0.2.0 reports show it did).
 */
private fun liveEvents(): List<Pair<Long, HingeSignal>> {
    val re = Regex("""^(\d+\.\d+) angle (\d+)$""")
    val pts = dataFile("fold8-live-0.2.0-2026-12-11.log").readLines().mapNotNull { l ->
        re.find(l)?.let { it.groupValues[1].toDouble() to it.groupValues[2].toInt() }
    }
    val t0 = pts.first().first
    val p = pts.map { ((it.first - t0) * 1000).roundToLong() + 1_000 to it.second }
    val ev = mutableListOf<Pair<Long, HingeSignal>>()
    var closed = false
    var policy = 3
    for (i in p.indices) {
        val (t, d) = p[i]
        val prev = p.getOrNull(i - 1)
        val next = p.getOrNull(i + 1)
        val gapBefore = prev == null || t - prev.first > 1_500
        val gapAfter = next == null || next.first - t > 1_500
        if (!closed && !gapBefore && !gapAfter && d <= 7 && prev!!.second > d && next!!.second > d) {
            val at = (prev.first + t) / 2
            ev += at to HingeSignal.Policy(0, "notifyLidSwitchChanged")
            ev += at to HingeSignal.Commit(0, "CLOSED")
            closed = true
            policy = 0
        }
        if (closed && d >= 3) {
            ev += t - 2 to HingeSignal.Policy(1, "notifyLidSwitchChanged")
            ev += t - 2 to HingeSignal.Commit(1, "TENT")
            closed = false
            policy = 1
        }
        if (!closed && policy == 3 && d < 80) {
            ev += t to HingeSignal.Policy(1, "onSensorChanged")
            policy = 1
        }
        ev += t to HingeSignal.Angle(d)
        if (!closed && policy != 3 && d >= 90) {
            ev += t to HingeSignal.Policy(3, "onSensorChanged")
            ev += t to HingeSignal.Commit(3, "OPENED")
            policy = 3
        }
        if (!closed && gapAfter && d <= 15) {
            ev += t + 450 to HingeSignal.Policy(0, "notifyLidSwitchChanged")
            ev += t + 450 to HingeSignal.Commit(0, "CLOSED")
            closed = true
            policy = 0
        }
    }
    return ev.sortedBy { it.first }
}

/**
 * A simulated Fold 8. Device-state requests take [linkMs] to land (adb measured 50-60 ms), then One UI commits
 * the state and the overlay sees its new size [switchMs] later. Frames run at 125 Hz.
 */
private class Sim(
    settings: MotionSettings = MotionSettings(),
    val linkMs: Long = 60,
    val switchMs: Long = 40,
    val frameMs: Long = 8,
) {
    val session = MotionSession(settings, keepReports = 100).apply { states = SAMSUNG }
    val frames = mutableListOf<Pair<Long, VeilFrame>>()
    val actions = mutableListOf<Pair<Long, WakeAction>>()
    val innerChanges = mutableListOf<Pair<Long, Boolean>>()
    var override = false
    var natural = "CLOSED"
    var base = 0
    var inner = false
    private val pending = sortedMapOf<Long, Boolean>()

    /** Commits One UI logs because of our own requests and releases; only the session sees them. */
    private val own = sortedMapOf<Long, MutableList<HingeSignal>>()

    fun run(
        events: List<Pair<Long, HingeSignal>>,
        start: String = "CLOSED",
        awake: (Long) -> Boolean = { true },
        allowed: (Long) -> Boolean = { true },
        extraMs: Long = 4_000,
        screenOffAt: Long? = null,
        touchAt: Long? = null,
    ) {
        session.start(start)
        natural = start
        base = SAMSUNG.getValue(start)
        inner = start == "OPENED" || start == "HALF_OPENED"
        var ei = 0
        val end = events.last().first + extraMs
        for (t in events.first().first - 100..end) {
            session.coverAwake = awake(t)
            session.veilAllowed = allowed(t)
            while (ei < events.size && events[ei].first == t) {
                val sig = events[ei++].second
                when (sig) {
                    is HingeSignal.Commit -> if (!override || sig.name == "CLOSED") {
                        natural = sig.name
                        pending[t + switchMs] = isInner(if (override) "OPENED" else natural)
                    }
                    is HingeSignal.Policy -> if (sig.newState >= 0) base = sig.newState
                    else -> Unit
                }
                val out = mutableListOf<WakeAction>()
                session.onSignal(sig, t, out)
                apply(t, out)
            }
            own.remove(t)?.forEach { sig ->
                val out = mutableListOf<WakeAction>()
                session.onSignal(sig, t, out)
                apply(t, out)
            }
            if (screenOffAt == t) {
                val out = mutableListOf<WakeAction>()
                session.onScreen(false, t, out)
                apply(t, out)
            }
            if (touchAt == t) session.onTouch(t)
            // The service sends a pending request at its exact time.
            val woke = mutableListOf<WakeAction>()
            session.tickWake(t, woke)
            apply(t, woke)
            pending.remove(t)?.let { want ->
                if (want != inner) {
                    inner = want
                    innerChanges += t to want
                    session.onInner(want, t)
                }
            }
            if (t % frameMs == 0L) {
                val out = mutableListOf<WakeAction>()
                frames += t to session.frame(t, out)
                apply(t, out)
            }
        }
    }

    private fun apply(t: Long, out: List<WakeAction>) {
        for (a in out) {
            actions += t to a
            when (a) {
                WakeAction.Request -> {
                    override = true
                    own.getOrPut(t + linkMs) { mutableListOf() } += HingeSignal.Commit(3, "OPENED")
                    pending[t + linkMs + switchMs] = true
                }
                is WakeAction.Release -> {
                    override = false
                    natural = nameOf(base)
                    own.getOrPut(t + linkMs) { mutableListOf() } += HingeSignal.Commit(base, natural)
                    pending[t + linkMs + switchMs] = isInner(natural)
                }
            }
        }
    }

    private fun isInner(state: String) = state == "OPENED" || state == "HALF_OPENED"
}

private fun synthetic(vararg points: Pair<Long, Int>, tentAt: Long = points.first().first): List<Pair<Long, HingeSignal>> {
    val ev = mutableListOf<Pair<Long, HingeSignal>>(0L to HingeSignal.Commit(0, "CLOSED"))
    ev += tentAt to HingeSignal.Policy(1, "notifyLidSwitchChanged")
    ev += tentAt to HingeSignal.Commit(1, "TENT")
    points.forEach { ev += it.first to HingeSignal.Angle(it.second) }
    return ev.sortedBy { it.first }
}

/** A fold from fully open: a sample at 173° (where opening stopped), then [points], then CLOSED if [closeAt]. */
private fun syntheticFold(vararg points: Pair<Long, Int>, closeAt: Long? = null): List<Pair<Long, HingeSignal>> {
    val ev = mutableListOf<Pair<Long, HingeSignal>>(0L to HingeSignal.Angle(173))
    points.forEach { ev += it.first to HingeSignal.Angle(it.second) }
    if (closeAt != null) {
        ev += closeAt to HingeSignal.Policy(0, "notifyLidSwitchChanged")
        ev += closeAt to HingeSignal.Commit(0, "CLOSED")
    }
    return ev.sortedBy { it.first }
}

/** Steady motion: from [from] by [step] every [gapMs], starting at [at], until past [to]. */
private fun ramp(from: Int, to: Int, at: Long, step: Int = 11, gapMs: Long = 147): List<Pair<Long, Int>> {
    val out = mutableListOf<Pair<Long, Int>>()
    var d = from
    var t = at
    while (if (step > 0) d <= to else d >= to) {
        out += t to d
        d += step
        t += gapMs
    }
    return out
}

class MotionSessionTest {

    @Test
    fun parsesTheFold8LogLines() {
        val angle = "1796963850.745  3049  5861 I sensors-hal: handle_sns_client_event:197, [0]lid_angle_fusion " +
            "ts=547568199837681 ns value [1/ 14/3] [ 14/3] [ -1/-1] [    0/    0/    0] ([0/0/2/2] [7.542/-0.345/6.044] [-8.863/-0.177/-4.087] [12])"
        assertEquals(HingeSignal.Angle(14), HingeLog.parse(angle))
        val commit = "1796963850.308  4366  4540 D DeviceStateManagerService: Committing state: DeviceState{identifier=1, " +
            "name='TENT', app_accessible=true, cancel_when_requester_not_on_top=false}"
        assertEquals(HingeSignal.Commit(1, "TENT"), HingeLog.parse(commit))
        val policy = "1796963852.907  4366  4366 D DeviceStatePolicy: notifyDeviceStateChangedIfNeeded: newState=3, lastState=1, " +
            "caller=com.android.server.policy.FlexibleDeviceStatePolicy.adjustState:28 com.android.server.policy." +
            "FlexibleDeviceStateProvider.notifyDeviceStateChangedIfNeeded:89 com.android.server.policy." +
            "FlexibleDeviceStateProvider.onSensorChanged:20 "
        assertEquals(HingeSignal.Policy(3, "onSensorChanged"), HingeLog.parse(policy))
        assertNull(HingeLog.parse("1796963850.307  4366  5870 I DeviceStatePolicy: notifyDeviceStateChangedIfNeeded: apply tent mode!!"))
    }

    @Test
    fun parsesDeviceStatesOnBothPhoneAndEmulator() {
        val fold = "DeviceState{identifier=0, name='CLOSED', app_accessible=true, cancel_when_requester_not_on_top=false}\n" +
            "DeviceState{identifier=1, name='TENT', app_accessible=true, cancel_when_requester_not_on_top=false}\n" +
            "DeviceState{identifier=3, name='OPENED', app_accessible=true, cancel_when_requester_not_on_top=false}"
        val states = HingeLog.parseStates(fold)
        assertEquals(3, states["OPENED"])
        assertEquals(0, states["CLOSED"])
        val emu = HingeLog.parseStates("DeviceState{identifier=2, name='OPENED', app_accessible=true}")
        assertEquals(2, emu["OPENED"])
        assertEquals("TENT", HingeLog.parseCurrentState("1", states))
        assertEquals("OPENED", HingeLog.parseCurrentState("DeviceState{identifier=3, name='OPENED'}", states))
    }

    // ── Unfolding ────────────────────────────────────────────────────────────

    @Test
    fun recordedOpensWakeEarlyAndRevealSmoothly() {
        for ((name, events) in listOf(
            "hinge log" to logcatEvents("fold8-hinge-log-2026-12-10.txt"),
            "early wake log" to watcherEvents("fold8-early-wake-2026-12-10.log"),
        )) {
            val sim = Sim()
            sim.run(events, start = if (name == "hinge log") "CLOSED" else "OPENED", awake = { true })
            val reports = sim.session.reports.reversed().filter { !it.fold }
            val awake = reports.filter { it.coverWasAwake }
            println("$name:")
            sim.session.reports.reversed().forEach { println("  #${it.number} ${it.summary()}") }
            assertEquals("$name: three opens from the cover screen", 3, awake.size)
            for (r in awake) {
                assertNotNull("$name #${r.number} asked early", r.requestMs)
                assertTrue("$name #${r.number} asked within 80 ms (${r.requestMs})", r.requestMs!! <= 80)
                assertTrue("$name #${r.number} asked below 30° (${r.requestDeg})", r.requestDeg!! < 30)
                assertNotNull("$name #${r.number} revealed", r.clearMs)
            }
            assertSmooth(sim, name)
            // Every request was let go, and the override never outlived the phone closing.
            val requests = sim.actions.count { it.second == WakeAction.Request }
            val releases = sim.actions.count { it.second is WakeAction.Release }
            assertEquals("$name: every request released", requests, releases)
        }
    }

    @Test
    fun opensFromSleepAnimateWithoutEarlyWake() {
        val sim = Sim()
        sim.run(logcatEvents("fold8-hinge-log-2026-12-10.txt"), awake = { true })
        val fromSleep = sim.session.reports.filter { !it.fold && !it.coverWasAwake }
        assertEquals(3, fromSleep.size)
        fromSleep.forEach {
            assertNull("no early wake from sleep", it.requestMs)
            assertNotNull("the inner screen took over", it.switchMs)
        }
    }

    @Test
    fun revealIsFasterThanOneUiOnSlowOpens() {
        // One UI alone shows content only after it switches at about 90° and the panel lights 0.14-0.36 s later.
        val events = logcatEvents("fold8-hinge-log-2026-12-10.txt")
        val sim = Sim()
        sim.run(events)
        val tents = events.filter { (it.second as? HingeSignal.Commit)?.name == "TENT" }.map { it.first }
        val opened = events.filter { (it.second as? HingeSignal.Commit)?.name == "OPENED" }.map { it.first }
        val awake = sim.session.reports.reversed().filter { !it.fold && it.coverWasAwake }
        awake.forEachIndexed { i, r ->
            val began = sim.frames.first { it.first >= tents[i] }.first
            val mostly = sim.frames.first { it.first > began && it.second.visible && it.second.progress >= 0.9f }.first - tents[i]
            val stock = opened.first { it > tents[i] } - tents[i] + 140
            println("open ${i + 1}: One UI lights the inner screen ~$stock ms after opening starts; Foldate: inner screen " +
                "${r.switchMs} ms, 90% revealed $mostly ms, fully ${r.clearMs} ms")
            assertTrue("inner screen sooner than One UI", r.switchMs!! < stock)
            assertTrue("inner screen within 0.15 s of the lid switch (${r.switchMs})", r.switchMs!! <= 150)
            assertTrue("90% revealed no later than One UI + 0.15 s ($mostly vs $stock)", mostly <= stock + 150)
        }
    }

    @Test
    fun wakeSpeedSetsWhenItAsks() {
        val pts = ramp(4, 120, 1_000).toTypedArray()
        for ((speed, at) in listOf(WakeSpeed.INSTANT to 0L, WakeSpeed.FAST to 50L, WakeSpeed.CAREFUL to 150L)) {
            val sim = Sim(MotionSettings(wakeSpeed = speed))
            sim.run(synthetic(*pts))
            val request = sim.actions.first { it.second == WakeAction.Request }.first
            assertEquals("$speed asks ${at} ms after the lid switch", 1_000L + at, request)
            val switched = sim.innerChanges.first { it.second }.first - 1_000
            println("$speed: asked at +${request - 1_000} ms, inner screen at +$switched ms (link 60 ms, switch 40 ms)")
        }
    }

    @Test
    fun aShortPauseHoldsStillThenCarriesOn() {
        // 75°/s to 60°, a 0.6 s pause (shorter than the 1 s rest), then on to fully open.
        val first = ramp(4, 60, 1_000)
        val pauseAt = first.last().first
        val second = ramp(71, 170, pauseAt + 600)
        val sim = Sim()
        sim.run(synthetic(*(first + second).toTypedArray()))
        val during = sim.frames.filter { it.first in pauseAt + 300..pauseAt + 600 }
        val moved = during.last().second.progress - during.first().second.progress
        println("pause: moved ${"%.4f".format(moved)} between 0.3 and 0.6 s into a 0.6 s pause, at ${"%.3f".format(during.first().second.progress)}")
        assertTrue("held still during the pause ($moved)", abs(moved) < 0.01f)
        assertTrue("still following, not finishing", during.all { it.second.phase == VeilPhase.FOLLOWING })
        val r = sim.session.reports.single()
        assertEquals("opened past the reveal range", r.ending)
        assertSmooth(sim, "pause")
    }

    @Test
    fun restingPartOpenFinishesAndKeepsTheInnerScreen() {
        // 75°/s to 60°, then the hand rests for 10 s, then folds a little and rests again.
        val pts = ramp(4, 60, 1_000).toMutableList()
        val restAt = pts.last().first
        pts += restAt + 10_000 to 49
        pts += restAt + 10_120 to 38
        val sim = Sim()
        sim.run(synthetic(*pts.toTypedArray()))
        val finishAt = sim.frames.first { it.second.phase == VeilPhase.CLEARING }.first
        assertTrue("finished about 1 s after resting (${finishAt - restAt})", finishAt - restAt in 1_000..1_050)
        val revealed = sim.frames.first { it.first > finishAt && it.second.progress >= 0.99f }.first
        assertTrue("fully revealed within 0.3 s of finishing (${revealed - finishAt})", revealed - finishAt <= 300)
        assertTrue("rotation held from the start", sim.frames.filter { it.second.attached }.all { it.second.holdRotation })
        assertTrue("held, never released", sim.actions.none { it.second is WakeAction.Release })
        assertTrue("inner screen kept", sim.inner)
        val reports = sim.session.reports.reversed()
        assertEquals(listOf(false, true), reports.map { it.fold })
        assertEquals("rested at 38° while folding, so it cleared", reports[1].ending)
        assertSmooth(sim, "rest")
    }

    @Test
    fun restingAfterASmallCloseBackStillFinishes() {
        // Up to 60°, back 10° (less than a reversal), then rest: still a rest, so it finishes and holds.
        val pts = ramp(4, 60, 1_000) + (1_900L to 49)
        val sim = Sim()
        sim.run(synthetic(*pts.toTypedArray()), extraMs = 6_000)
        assertTrue(sim.session.reports.single().ending!!.startsWith("rested at 49°"))
        assertTrue("held, never released", sim.actions.none { it.second is WakeAction.Release })
    }

    @Test
    fun touchingClearsAtOnce() {
        val pts = ramp(4, 60, 1_000)
        val sim = Sim()
        sim.run(synthetic(*pts.toTypedArray()), touchAt = pts.last().first + 100, extraMs = 3_000)
        val r = sim.session.reports.single()
        assertEquals("cleared because the screen was touched", r.ending)
        val clear = sim.frames.first { it.first > pts.last().first + 100 && it.second.progress >= 0.99f }.first
        assertTrue("clear within 0.2 s of the touch", clear - pts.last().first - 100 <= 200)
    }

    @Test
    fun watchdogLetsGoWhenNothingElseDoes() {
        val wake = EarlyWake()
        val out = mutableListOf<WakeAction>()
        wake.start("CLOSED")
        wake.onCommit("TENT", 0, coverAwake = true, out = out)
        wake.tick(200, out)
        wake.onAngle(60, 300, out)
        wake.tick(4_299, out)
        assertEquals(listOf<WakeAction>(WakeAction.Request), out)
        wake.tick(4_300, out)
        assertEquals(WakeAction.Release("watchdog"), out.last())
    }

    @Test
    fun instantWakeDoesNotMeasureFromTheLastClose() {
        // The last angle while closing was 30°; opening again must not count 30° -> 5° as closing again.
        val wake = EarlyWake().apply { delayMs = 0 }
        val out = mutableListOf<WakeAction>()
        wake.start("OPENED")
        wake.onAngle(30, 0, out)
        wake.onCommit("CLOSED", 100, coverAwake = true, out = out)
        wake.onCommit("TENT", 2_000, coverAwake = true, out = out)
        wake.onAngle(5, 2_002, out)
        wake.onAngle(16, 2_150, out)
        assertEquals(listOf<WakeAction>(WakeAction.Request), out)
    }

    @Test
    fun aPeekBelow25DegreesGivesTheCoverBack() {
        val sim = Sim()
        sim.run(synthetic(1_000L to 4, 1_400L to 12), extraMs = 3_000)
        val release = sim.actions.single { it.second is WakeAction.Release }
        assertEquals(WakeAction.Release("rested at 12°"), release.second)
        assertTrue(release.first - 1_400 >= 1_300)
        assertFalse("ended back on the cover screen", sim.inner)
    }

    @Test
    fun turningBackBeforeTheInnerScreenGivesTheCoverBackOnlyWhenNothingIsDrawn() {
        // To 83°, back to 51°, then rest: with the animation it covers and keeps the inner screen; without, the
        // cover screen comes back as in 0.2.0.
        val pts = ramp(4, 83, 1_000) + listOf(2_200L to 72, 2_300L to 62, 2_400L to 51)
        val drawn = Sim()
        drawn.run(synthetic(*pts.toTypedArray()))
        assertTrue(drawn.actions.none { it.second is WakeAction.Release })
        assertTrue(drawn.inner)
        val locked = Sim()
        locked.run(synthetic(*pts.toTypedArray()), allowed = { false })
        assertEquals(WakeAction.Release("closing again"), locked.actions.single { it.second is WakeAction.Release }.second)
        assertFalse(locked.inner)
    }

    @Test
    fun noEarlyWakeWhenTheCoverIsOffOrTheSettingIsOff() {
        val pts = ramp(4, 120, 1_000).toTypedArray()
        val asleep = Sim().apply { run(synthetic(*pts), awake = { false }) }
        assertTrue(asleep.actions.none { it.second == WakeAction.Request })
        val off = Sim(MotionSettings(earlyWake = false)).apply { run(synthetic(*pts)) }
        assertTrue(off.actions.none { it.second == WakeAction.Request })
    }

    @Test
    fun screenOffLetsGo() {
        val pts = ramp(4, 48, 1_000)
        val sim = Sim()
        sim.run(synthetic(*pts.toTypedArray()), screenOffAt = 1_900, extraMs = 2_000)
        val release = sim.actions.single { it.second is WakeAction.Release }
        assertEquals(WakeAction.Release("screen off"), release.second)
    }

    @Test
    fun oneUiRecommittingTentAfterAReleaseDoesNotRearm() {
        val pts = listOf(1_000L to 4, 1_200L to 15)
        val ev = synthetic(*pts.toTypedArray()).toMutableList()
        ev += 3_000L to HingeSignal.Commit(1, "TENT")
        ev += 3_100L to HingeSignal.Angle(16)
        val sim = Sim()
        sim.run(ev.sortedBy { it.first }, extraMs = 3_000)
        assertEquals(1, sim.actions.count { it.second == WakeAction.Request })
    }

    @Test
    fun lockedPhoneStillWakesEarlyButDrawsNothing() {
        val pts = ramp(4, 140, 1_000)
        val sim = Sim()
        sim.run(synthetic(*pts.toTypedArray()), allowed = { false })
        assertTrue(sim.actions.any { it.second == WakeAction.Request })
        assertTrue(sim.frames.none { it.second.attached })
    }

    // ── Folding ──────────────────────────────────────────────────────────────

    @Test
    fun recordedFoldsCoverThenClearOnTheCoverScreen() {
        val sim = Sim()
        sim.run(liveEvents(), start = "OPENED")
        val reports = sim.session.reports // only the latest few are kept
        val all = sim.frames
        println("live test replay, latest reports:")
        reports.reversed().forEach { println("  #${it.number} ${it.summary()}") }
        assertSmooth(sim, "live test replay")

        // Every time the cover screen took over during a fold, the inner screen was covered just before, and the
        // cover screen started covered and cleared.
        var folds = 0
        for ((t, isInner) in sim.innerChanges) {
            if (isInner) continue
            val before = all.lastOrNull { it.first < t && it.second.visible } ?: continue
            if (before.first < t - 100) continue
            folds++
            assertTrue("covered when the cover screen took over at $t (${before.second.progress})", before.second.progress <= 0.03f)
            val after = all.filter { it.first in t..t + 1_500 && it.second.visible }
            assertTrue("drawn on the cover screen at $t", after.isNotEmpty())
            assertTrue("starts covered on the cover screen", after.first().second.progress <= 0.03f)
            val clear = all.first { it.first > t && it.second.phase == VeilPhase.DONE }.first - t
            assertTrue("clear on the cover screen within 0.6 s ($clear)", clear <= 600)
        }
        println("folds that ended on the cover screen: $folds")
        assertTrue("at least 10 folds covered the switch ($folds)", folds >= 10)
        val total = reports.first().number
        assertTrue("about 25 gestures, not stray ones ($total)", total in 22..28)
    }

    @Test
    fun foldsFollowTheHandDown() {
        // The owner's normal 0.9 s fold.
        val pts = listOf(
            1_000L to 158, 1_040L to 147, 1_079L to 134, 1_119L to 120, 1_159L to 100, 1_199L to 86, 1_240L to 70,
            1_320L to 56, 1_399L to 42, 1_480L to 24, 1_560L to 12, 1_879L to 2,
        )
        val sim = Sim()
        sim.run(syntheticFold(*pts.toTypedArray(), closeAt = 1_950), start = "OPENED")
        val r = sim.session.reports.single()
        println("fold: ${r.summary()}")
        assertTrue(r.fold)
        assertEquals("cleared on the cover screen", r.ending)
        assertEquals(158, r.startDeg)
        val at = { ms: Long -> sim.frames.last { it.first <= ms }.second.progress }
        println("fold progress: 120° ${"%.2f".format(at(1_119))}, 86° ${"%.2f".format(at(1_199))}, 42° ${"%.2f".format(at(1_399))}")
        assertTrue("part covered at 120°", at(1_130) in 0.25f..0.85f)
        assertTrue("mostly covered by 42°", at(1_420) <= 0.15f)
        assertNotNull(r.switchMs)
        assertNotNull(r.clearMs)
        assertTrue("rotation held through the fold", sim.frames.filter { it.second.attached }.all { it.second.holdRotation })
        assertSmooth(sim, "fold")
    }

    @Test
    fun aFoldRestedPartWayClearsAndKeepsTheInnerScreen() {
        // Folded to about 90° and rested, as for Flex mode.
        val pts = listOf(1_000L to 165, 1_130L to 152, 1_260L to 140, 1_390L to 128, 1_520L to 116, 1_650L to 104, 1_780L to 93)
        val sim = Sim()
        sim.run(syntheticFold(*pts.toTypedArray()), start = "OPENED", extraMs = 3_000)
        val r = sim.session.reports.single()
        assertEquals("rested at 93° while folding, so it cleared", r.ending)
        val cleared = sim.frames.first { it.second.phase == VeilPhase.CLEARING }.first
        assertTrue("cleared 1 s after resting (${cleared - 1_780})", cleared - 1_780 in 1_000..1_050)
        assertTrue("inner screen stayed", sim.inner)
        assertEquals(VeilPhase.DONE, sim.frames.last().second.phase)
        assertSmooth(sim, "fold rest")
    }

    @Test
    fun aPauseNearlyShutWaitsForTheLidSwitch() {
        // The December 10 log: the last sample at 15°, then CLOSED 1.1 s later.
        val pts = listOf(1_000L to 73, 1_080L to 62, 1_200L to 52, 1_320L to 39, 1_520L to 27, 1_920L to 15)
        val ev = mutableListOf<Pair<Long, HingeSignal>>(0L to HingeSignal.Angle(85))
        pts.forEach { ev += it.first to HingeSignal.Angle(it.second) }
        ev += 3_062L to HingeSignal.Policy(0, "notifyLidSwitchChanged")
        ev += 3_062L to HingeSignal.Commit(0, "CLOSED")
        val sim = Sim()
        sim.run(ev.sortedBy { it.first }, start = "OPENED")
        val r = sim.session.reports.single()
        assertEquals("cleared on the cover screen", r.ending)
        assertTrue("never uncovered the inner screen", sim.frames.none { it.first < 3_062 && it.second.phase == VeilPhase.CLEARING })
    }

    @Test
    fun aFoldThatTurnsBackOpensAgain() {
        val down = listOf(1_000L to 160, 1_130L to 148, 1_260L to 137, 1_390L to 125, 1_520L to 114, 1_650L to 102)
        val up = listOf(1_900L to 113, 2_030L to 125, 2_160L to 138, 2_290L to 150, 2_420L to 163, 2_550L to 175)
        val sim = Sim()
        sim.run(syntheticFold(*(down + up).toTypedArray()), start = "OPENED")
        val r = sim.session.reports.single()
        assertEquals("opened again", r.ending)
        val lowest = sim.frames.filter { it.second.visible }.minOf { it.second.progress }
        assertTrue("covered part way ($lowest)", lowest in 0.1f..0.8f)
        assertTrue(sim.inner)
        assertSmooth(sim, "fold and back")
    }

    @Test
    fun aShortPauseWhileFoldingHoldsStill() {
        val first = listOf(1_000L to 160, 1_100L to 148, 1_200L to 137, 1_300L to 125)
        val second = listOf(1_900L to 114, 2_000L to 102, 2_100L to 90, 2_200L to 78, 2_300L to 66, 2_400L to 54,
            2_500L to 42, 2_600L to 30, 2_700L to 18, 2_800L to 6)
        val sim = Sim()
        sim.run(syntheticFold(*(first + second).toTypedArray(), closeAt = 3_100), start = "OPENED")
        val during = sim.frames.filter { it.first in 1_600..1_900 }
        val moved = during.last().second.progress - during.first().second.progress
        assertTrue("held still ($moved)", abs(moved) < 0.01f)
        assertEquals("cleared on the cover screen", sim.session.reports.single().ending)
    }

    @Test
    fun foldingOffOrLockedDrawsNothing() {
        val pts = listOf(1_000L to 158, 1_040L to 147, 1_079L to 134, 1_119L to 120, 1_159L to 100, 1_199L to 86,
            1_240L to 70, 1_320L to 56, 1_399L to 42, 1_480L to 24, 1_560L to 12)
        val off = Sim(MotionSettings(foldOn = false))
        off.run(syntheticFold(*pts.toTypedArray(), closeAt = 1_950), start = "OPENED")
        assertTrue(off.frames.none { it.second.attached })
        val locked = Sim()
        locked.run(syntheticFold(*pts.toTypedArray(), closeAt = 1_950), start = "OPENED", allowed = { false })
        assertTrue(locked.frames.none { it.second.attached })
    }

    @Test
    fun aFoldOntoTheLockScreenStopsAtTheSwitch() {
        val pts = listOf(1_000L to 158, 1_040L to 147, 1_079L to 134, 1_119L to 120, 1_159L to 100, 1_199L to 86,
            1_240L to 70, 1_320L to 56, 1_399L to 42, 1_480L to 24, 1_560L to 12)
        val sim = Sim()
        sim.run(syntheticFold(*pts.toTypedArray(), closeAt = 1_950), start = "OPENED", allowed = { it < 1_970 })
        assertEquals("closed onto the lock screen", sim.session.reports.single().ending)
        assertTrue("nothing drawn over the lock screen", sim.frames.none { it.first > 1_990 && it.second.visible })
    }

    @Test
    fun aFoldThatLocksBeforeTheSwitchEndsAtOnce() {
        // The phone locks as it closes and the overlay is hidden, so the cover screen never reports in.
        val pts = listOf(1_000L to 158, 1_079L to 134, 1_159L to 100, 1_240L to 70, 1_399L to 42, 1_560L to 12)
        val ev = syntheticFold(*pts.toTypedArray(), closeAt = 1_950).filterNot { it.first == 1_950L && it.second is HingeSignal.Commit }
            .toMutableList()
        ev += 1_950L to HingeSignal.Commit(0, "CLOSED")
        val sim = Sim(switchMs = 5_000)
        sim.run(ev.sortedBy { it.first }, start = "OPENED", allowed = { it < 1_990 })
        val r = sim.session.reports.single()
        assertEquals("closed onto the lock screen", r.ending)
        val done = sim.frames.first { it.second.phase == VeilPhase.DONE }.first
        assertTrue("ended within a frame of locking ($done)", done <= 2_000)
    }

    @Test
    fun theFoldLookIsUsedWhenSet() {
        val pts = listOf(1_000L to 158, 1_040L to 147, 1_079L to 134, 1_119L to 120)
        val fold = VeilLook(style = VeilStyle.CURTAIN, from = SweepFrom.RIGHT)
        val own = Sim(MotionSettings(fold = fold, foldSame = false))
        own.run(syntheticFold(*pts.toTypedArray()), start = "OPENED")
        assertEquals(fold, own.frames.first { it.second.visible }.second.look)
        val same = Sim(MotionSettings(fold = fold, foldSame = true))
        same.run(syntheticFold(*pts.toTypedArray()), start = "OPENED")
        assertEquals(MotionSettings().unfold, same.frames.first { it.second.visible }.second.look)
    }

    // ── Pieces ───────────────────────────────────────────────────────────────

    @Test
    fun springNeverOvershootsAStep() {
        val s = Spring()
        var last = 0f
        repeat(120) {
            s.step(1f, 22f, 1 / 120f)
            assertTrue(s.value >= last - 1e-6f && s.value <= 1.0001f)
            last = s.value
        }
        assertTrue(abs(1f - s.value) < 0.001f)
    }

    @Test
    fun glideEasesToAStopWithinHalfAStep() {
        val track = AngleTrack()
        track.add(0, 20); track.add(140, 31); track.add(280, 42)
        assertEquals(42f, track.glide(280), 0.01f)
        val a = track.glide(350) - track.glide(280)
        val b = track.glide(420) - track.glide(350)
        assertTrue("slows down without new samples ($a then $b)", a > 0f && b < a * 0.5f)
        assertEquals(42f + 11f * 0.5f, track.glide(2_000), 0.05f)
        assertEquals(track.glide(1_000), track.glide(2_000), 0.01f)
    }

    @Test
    fun foldMappingCoversFromWhereItBegan() {
        val range = RevealRange.MIDDLE
        assertEquals(1f, foldRevealFor(170f, range), 0.001f)
        assertEquals(0f, foldRevealFor(38f, range), 0.001f)
        assertEquals(1f, foldRevealFor(85f, range, topDeg = 85f), 0.001f)
        assertTrue(foldRevealFor(73f, range, topDeg = 85f) > 0.5f)
        val top = foldTopFor(120f, 0.4f, range)
        assertEquals(0.4f, foldRevealFor(120f, range, top), 0.01f)
    }

    @Test
    fun glassPanesSlideAndClear() {
        val w = 2448f
        val h = 1848f
        val blur = Glass.panes(VeilStyle.BLUR, SweepFrom.LEFT, w, h, 0f, vertical = true, blurWorks = true).single()
        assertEquals(w, blur.width, 0.1f)
        assertEquals(Glass.maxBlurPx(w, h), blur.blurPx, 0.1f)
        val half = Glass.panes(VeilStyle.BLUR, SweepFrom.LEFT, w, h, 0.5f, vertical = true, blurWorks = true).single()
        assertTrue(half.blurPx < blur.blurPx * 0.5f && half.blurPx > 0f)
        assertTrue(Glass.panes(VeilStyle.BLUR, SweepFrom.LEFT, w, h, 1f, vertical = true, blurWorks = true).isEmpty())

        val sweep = Glass.panes(VeilStyle.BLUR_SWEEP, SweepFrom.RIGHT, w, h, 0.5f, vertical = true, blurWorks = true).single()
        assertTrue("slides off to the left", sweep.left < 0f)
        assertEquals(Side.RIGHT, sweep.lead)

        val doors = Glass.panes(VeilStyle.FROSTED_DOORS, SweepFrom.LEFT, w, h, 0.5f, vertical = true, blurWorks = true)
        assertEquals(2, doors.size)
        assertTrue(doors[0].left < 0f && doors[1].left > w / 2f)
        val flat = Glass.panes(VeilStyle.FROSTED_DOORS, SweepFrom.LEFT, 1248f, 1972f, 0.5f, vertical = false, blurWorks = true)
        assertTrue("split across the other way", flat[0].top < 0f && flat[1].top > 1972f / 2f)
        val noBlur = Glass.panes(VeilStyle.BLUR, SweepFrom.LEFT, w, h, 0f, vertical = true, blurWorks = false).single()
        assertTrue("a stronger tint stands in for blur", noBlur.tint > blur.tint * 2f)
        assertTrue(Glass.panes(VeilStyle.DOORS, SweepFrom.LEFT, w, h, 0f, vertical = true, blurWorks = true).isEmpty())
    }

    @Test
    fun edgeColorsRoundTrip() {
        for (e in listOf(EdgeColor.Theme, EdgeColor.None, EdgeColor.Custom(0xFF123456.toInt()), EdgeColor.Custom(0x80FFFFFF.toInt()))) {
            assertEquals(e, EdgeColor.decode(e.encode()))
        }
        assertNull(EdgeColor.decode("nonsense"))
    }

    /**
     * Smooth means: always moving the way the hand is (revealing while opening or clearing, covering while
     * folding), no step bigger than 8% in one frame, and no sudden change of speed (a jerk shows as a stutter
     * even when steps are small). A screen switch or a change of direction starts a new run.
     */
    private fun assertSmooth(sim: Sim, name: String) {
        var prev: VeilFrame? = null
        var prevStep = 0f
        var worst = 0f
        var worstAt = ""
        var worstJerk = 0f
        var jerkAt = ""
        for ((t, f) in sim.frames) {
            val p = prev
            val sameRun = p != null && f.visible && p.visible && f.phase == p.phase && f.motion == p.motion &&
                (f.phase == VeilPhase.FOLLOWING || f.phase == VeilPhase.CLEARING) &&
                sim.innerChanges.none { it.first in (t - sim.frameMs + 1)..t }
            if (sameRun) {
                val step = f.progress - p!!.progress
                val covering = f.phase == VeilPhase.FOLLOWING && f.motion == Motion.FOLDING
                if (covering) assertTrue("$name: never uncovers while folding at $t (${p.progress} -> ${f.progress})", step <= 1e-5f)
                else assertTrue("$name: never backwards while revealing at $t (${p.progress} -> ${f.progress})", step >= -1e-5f)
                if (abs(step) > worst) {
                    worst = abs(step); worstAt = "$t ${f.phase} ${f.motion} ${"%.3f".format(f.progress)}"
                }
                if (abs(step - prevStep) > worstJerk) {
                    worstJerk = abs(step - prevStep); jerkAt = "$t ${f.phase} ${f.motion} ${"%.3f".format(f.progress)}"
                }
                prevStep = step
            } else {
                prevStep = 0f
            }
            prev = f
        }
        println("$name: biggest step in one frame = ${"%.3f".format(worst)} ($worstAt), biggest change of speed = ${"%.3f".format(worstJerk)} ($jerkAt)")
        assertTrue("$name: no step bigger than 8% in one frame ($worst)", worst <= 0.08f)
        assertTrue("$name: no jerk bigger than 3.5% per frame ($worstJerk)", worstJerk <= 0.035f)
    }
}
