// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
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
    /** The phone has the state that lights both screens. */
    val both: Boolean = false,
    /** It has it, but ignores requests for it (heat, battery saver). */
    val refuses: Boolean = false,
    /** It can also move the main screen to the cover with both lit. */
    val hands: Boolean = false,
    /** What the motion sensors say: how long the phone has been still. Negative without them. */
    val still: (Long) -> Long = { -1 },
) {
    val session = MotionSession(settings, keepReports = 100).apply {
        states = SAMSUNG + (if (both) mapOf(BOTH_STATE to 4) else emptyMap()) + (if (hands) mapOf(COVER_STATE to 5) else emptyMap())
        bothAllowed = both
        early.stillFor = still
    }

    /** When both screens came on and went back to one. */
    val litChanges = mutableListOf<Pair<Long, Boolean>>()
    private val litPending = sortedMapOf<Long, Boolean>()
    private var bothHeld = false
    private fun setLit(t: Long, on: Boolean) {
        if ((litChanges.lastOrNull()?.second ?: false) != on) litChanges += t to on
    }
    val frames = mutableListOf<Pair<Long, VeilFrame>>()
    val actions = mutableListOf<Pair<Long, WakeAction>>()
    val innerChanges = mutableListOf<Pair<Long, Boolean>>()
    var override = false
    var natural = "CLOSED"
    var base = 0
    var inner = false
    private val pending = sortedMapOf<Long, Boolean>()
    private var attached = false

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
        takenAwayAt: Long? = null,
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
            litPending.remove(t)?.let { setLit(t, it) }
            if (takenAwayAt == t) {
                // One UI drops the request by itself and goes back to the hinge's own state.
                override = false
                natural = nameOf(base)
                setLit(t, false)
                pending[t + switchMs] = isInner(natural)
                val out = mutableListOf<WakeAction>()
                session.onSignal(HingeSignal.Commit(base, natural), t, out)
                apply(t, out)
            }
            while (ei < events.size && events[ei].first == t) {
                val sig = events[ei++].second
                if (sig is HingeSignal.Commit && sig.name == "CLOSED") {
                    litPending.clear()
                    setLit(t, false)
                    // Shut is the hinge's own state too, also where the policy lines aren't visible.
                    base = 0
                    // The phone drops requests itself when it shuts.
                    override = false
                    bothHeld = false
                }
                when (sig) {
                    is HingeSignal.Commit -> if (!override || sig.name == "CLOSED") {
                        natural = sig.name
                        pending[t + switchMs] = isInner(if (override) "OPENED" else natural)
                    }
                    is HingeSignal.Policy -> if (sig.newState >= 0) base = sig.newState
                    else -> Unit
                }
                // With both screens held, the committed state doesn't move until the phone shuts: One UI catching up
                // shows only as its policy line.
                if (sig is HingeSignal.Commit && sig.name != "CLOSED" && override && bothHeld) {
                    base = sig.id
                    continue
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
            if (touchAt == t) {
                val out = mutableListOf<WakeAction>()
                session.onTouch(t, out)
                apply(t, out)
            }
            // The service sends a pending request at its exact time.
            val woke = mutableListOf<WakeAction>()
            session.tickWake(t, woke)
            apply(t, woke)
            pending.remove(t)?.let { want ->
                if (want != inner) {
                    inner = want
                    innerChanges += t to want
                    if (attached) session.onInner(want, t)
                }
            }
            if (t % frameMs == 0L) {
                val out = mutableListOf<WakeAction>()
                val frame = session.frame(t, out)
                frames += t to frame
                apply(t, out)
                // Only a window that's up can tell which screen it's on, and a new one says so once it's laid out.
                if (frame.attached && !attached) session.onInner(inner, t)
                attached = frame.attached
            }
        }
    }

    private fun apply(t: Long, out: List<WakeAction>) {
        for (a in out) {
            actions += t to a
            when (a) {
                WakeAction.RequestBoth -> if (!refuses) {
                    override = true
                    bothHeld = true
                    own.getOrPut(t + linkMs) { mutableListOf() } += HingeSignal.Commit(4, BOTH_STATE)
                    pending[t + linkMs + switchMs] = true
                    litPending[t + linkMs] = true
                }
                WakeAction.RequestCover -> {
                    override = true
                    bothHeld = true
                    litPending[t + linkMs] = true
                    own.getOrPut(t + linkMs) { mutableListOf() } += HingeSignal.Commit(5, COVER_STATE)
                    pending[t + linkMs + switchMs] = false
                }
                WakeAction.Request -> {
                    override = true
                    bothHeld = false
                    litPending[t + linkMs] = false
                    own.getOrPut(t + linkMs) { mutableListOf() } += HingeSignal.Commit(3, "OPENED")
                    pending[t + linkMs + switchMs] = true
                }
                is WakeAction.Release -> {
                    override = false
                    bothHeld = false
                    litPending[t + linkMs] = false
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

/**
 * What no-setup mode makes of a recorded log: the same screen-state commits, and [HingeTracker]'s estimate in
 * place of the measured angle. The estimate is driven by the public hinge sensor as the Lab measured it on the
 * Fold 8: it reports only 0, 90 and 180, and late (90 at about 60° opening and 125° folding, 180 at about 170°, 0
 * at about 10°). Policy lines aren't visible to a plain app, so they're dropped.
 */
private fun noSetupEvents(
    events: List<Pair<Long, HingeSignal>>,
    start: String,
    early: Boolean = false,
): List<Pair<Long, HingeSignal>> {
    var lastNatural = start
    val tracker = HingeTracker()
    val out = mutableListOf<Pair<Long, HingeSignal>>()
    val first = events.first().first
    tracker.startAt(start, first)
    var real = if (start == "CLOSED") 0 else 180
    var sensor = if (start == "CLOSED") 0f else 180f
    var sent = tracker.angle.roundToInt()
    var i = 0
    for (t in first..events.last().first + 3_000) {
        while (i < events.size && events[i].first == t) {
            when (val sig = events[i++].second) {
                is HingeSignal.Commit -> {
                    // With Early wake, an opening from the cover screen is held at OPENED from TENT on, so One UI's
                    // own OPENED shows only as the hinge's base state (a policy line), as StandardLink reports it.
                    val held = early && lastNatural == "TENT" && (sig.name == "OPENED" || sig.name == "HALF_OPENED")
                    if (!held) out += t to sig
                    if (early) out += t to HingeSignal.Policy(sig.id, "baseState")
                    lastNatural = sig.name
                    tracker.onCommit(sig.name, t)
                }
                is HingeSignal.Angle -> {
                    val prev = real
                    real = sig.degrees
                    val next = when {
                        // The log writes a sample only every 11° or so, so a hand resting at 170°+ may show 166°.
                        real > prev && real >= 166 -> 180f
                        real > prev && real >= 60 && sensor == 0f -> 90f
                        real < prev && real <= 10 -> 0f
                        real < prev && real <= 125 && sensor == 180f -> 90f
                        else -> sensor
                    }
                    if (next != sensor) {
                        sensor = next
                        tracker.onHinge(next, t)
                    }
                }
                else -> Unit
            }
        }
        if (t % 20 == 0L) tracker.tick(t)
        val a = tracker.angle.roundToInt()
        if (a != sent) {
            sent = a
            out += t to HingeSignal.Angle(a)
        }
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

    /** An opening of about 0.8 s: from sleep One UI goes straight to OPENED, from the cover screen by way of TENT. */
    private fun opened(asleep: Boolean) = if (asleep) {
        listOf(0L to HingeSignal.Commit(0, "CLOSED"), 1_000L to HingeSignal.Commit(3, "OPENED"), 1_010L to HingeSignal.Angle(8)) +
            ramp(30, 173, 1_100, gapMs = 40).map { it.first to HingeSignal.Angle(it.second) }
    } else {
        synthetic(*ramp(4, 173, 1_000, gapMs = 40).toTypedArray()) + (1_500L to HingeSignal.Policy(3, "onSensorChanged"))
    }.sortedBy { it.first }

    @Test
    fun anOpeningThatStartsLockedPlaysOnceThePhoneUnlocks() {
        // A fingerprint or a face unlocks it at any moment, also after it's fully open. A PIN takes seconds.
        val times = (1_000L..3_300L step 50) + (4_000L..10_500L step 500)
        for (estimated in listOf(true, false)) for (asleep in listOf(true, false)) for (unlock in times) {
            val sim = Sim().apply { session.estimated = estimated }
            sim.run(opened(asleep), awake = { !asleep || it > 1_020 }, allowed = { it > unlock }, extraMs = 11_000)
            val case = "estimated $estimated, asleep $asleep, unlocked at $unlock"
            val seen = sim.frames.filter { it.second.visible }
            assertTrue("$case: ${sim.session.reports.map { it.summary() }}", seen.isNotEmpty())
            assertTrue("$case: not before the unlock", seen.first().first > unlock)
            assertTrue("$case: soon after it", seen.first().first <= maxOf(unlock, sim.innerChanges.first { it.second }.first) + 60)
            assertTrue("$case: from covered", seen.first().second.progress < 0.05f)
            assertFalse("$case: and it finishes", sim.frames.last().second.attached)
            assertTrue("$case: within 1.5 s", seen.last().first - seen.first().first <= 1_500)
        }
    }

    @Test
    fun unlockingLongAfterOpeningPlaysNothing() {
        for (asleep in listOf(true, false)) {
            val sim = Sim()
            sim.run(opened(asleep), awake = { !asleep || it > 1_020 }, allowed = { it > 13_000 }, extraMs = 14_000)
            assertTrue(sim.frames.none { it.second.attached })
            assertFalse("no frames needed any more", sim.session.awaitingUnlock)
        }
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
    fun edgeColorsRoundTrip() {
        for (e in listOf(EdgeColor.Theme, EdgeColor.None, EdgeColor.Custom(0xFF123456.toInt()), EdgeColor.Custom(0x80FFFFFF.toInt()))) {
            assertEquals(e, EdgeColor.decode(e.encode()))
        }
        assertNull(EdgeColor.decode("nonsense"))
    }


    // ── No-setup mode ────────────────────────────────────────────────────────

    @Test
    fun revealSpanStartsWhereTheHingeIsWhenTheScreenComesOnLate() {
        assertEquals(18f..90f, revealSpan(15f, RevealRange.MIDDLE))
        assertEquals(18f..90f, revealSpan(60f, RevealRange.MIDDLE))
        assertEquals(18f..90f, revealSpan(85f, RevealRange.MIDDLE))
        assertEquals(95f..145f, revealSpan(95f, RevealRange.MIDDLE))
        assertEquals(25f..120f, revealSpan(100f, RevealRange.LATE))
        assertEquals(130f..160f, revealSpan(130f, RevealRange.MIDDLE))
        assertEquals(155f..175f, revealSpan(155f, RevealRange.MIDDLE))
        assertEquals(0f, revealBetween(130f, 130f, 160f))
        assertEquals(1f, revealBetween(160f, 130f, 160f))
        assertEquals(0f, timedReveal(0))
        assertEquals(1f, timedReveal(LATE_REVEAL_MS))
    }

    @Test
    fun noSetupUnfoldsRevealOverTheRestOfTheMovement() {
        // One UI switches at OPENED (about 92°); on the Fold 8 the inner screen took over about 80 ms later.
        val events = noSetupEvents(logcatEvents("fold8-hinge-log-2026-12-10.txt"), "CLOSED")
        val sim = Sim(MotionSettings(earlyWake = false), switchMs = 80)
        sim.session.estimated = true
        sim.run(events, awake = { true })
        println("no-setup replay of the hinge log:")
        sim.session.reports.reversed().forEach { println("  #${it.number} ${it.summary()}") }
        val unfolds = sim.session.reports.reversed().filter { !it.fold }
        assertEquals("six unfolds", 6, unfolds.size)
        assertTrue("no early wake", sim.actions.none { it.second == WakeAction.Request })
        for (r in unfolds) {
            assertNotNull("#${r.number}: the inner screen took over", r.switchMs)
            assertNotNull("#${r.number}: fully revealed", r.clearMs)
        }
        // Each reveal is a visible animation on the inner screen, not a jump: it spends a while part-revealed.
        val switches = sim.innerChanges.filter { it.second }.map { it.first }
        assertEquals(6, switches.size)
        for (at in switches) {
            val after = sim.frames.filter { it.first in at..at + 3_000 && it.second.visible }
            val partial = after.filter { it.second.progress in 0.03f..0.97f }
            val ms = if (partial.isEmpty()) 0 else partial.last().first - partial.first().first
            val done = after.firstOrNull { it.second.progress >= 0.99f }?.first?.minus(at)
            println("unfold switched at $at: covered on the inner screen, then revealed over $ms ms, done +$done ms")
            assertTrue("starts covered on the inner screen", after.first().second.progress <= 0.03f)
            assertTrue("revealed over at least 0.2 s ($ms)", ms >= 200)
            // From the cover screen the switch is late and the reveal quick; from sleep the screen comes on at
            // about 5° and the reveal follows the whole opening.
            assertTrue("done within 2.5 s of the switch ($done)", done != null && done <= 2_500)
        }
        assertSmooth(sim, "no-setup unfolds")
    }

    @Test
    fun noSetupEarlyWakeLightsTheInnerScreenAsTheOpeningStarts() {
        val events = noSetupEvents(logcatEvents("fold8-hinge-log-2026-12-10.txt"), "CLOSED", early = true)
        val sim = Sim(MotionSettings(earlyWake = true), switchMs = 80)
        sim.session.estimated = true
        sim.run(events, awake = { true })
        println("no-setup with Early wake:")
        sim.session.reports.reversed().forEach { println("  #${it.number} ${it.summary()}") }
        val tents = events.filter { (it.second as? HingeSignal.Commit)?.name == "TENT" }.map { it.first }
        val requests = sim.actions.filter { it.second == WakeAction.Request }.map { it.first }
        val releases = sim.actions.mapNotNull { (t, a) -> (a as? WakeAction.Release)?.let { t to it.reason } }
        println("TENT at $tents, requests at $requests, releases $releases")
        assertEquals("one request per opening from the cover screen", tents.size, requests.size)
        for (tent in tents) {
            val on = sim.innerChanges.firstOrNull { it.second && it.first >= tent }?.first
            assertTrue("inner screen within 0.2 s of TENT (${on?.minus(tent)})", on != null && on - tent <= 200)
            // The animation follows the opening instead of jumping: it spends a while part-revealed.
            val after = sim.frames.filter { it.first in on!!..on + 3_000 && it.second.visible }
            val partial = after.filter { it.second.progress in 0.03f..0.97f }
            val ms = if (partial.isEmpty()) 0 else partial.last().first - partial.first().first
            println("opening at $tent: inner screen +${on!! - tent} ms, part-revealed for $ms ms")
            assertTrue("follows the hand for at least 0.3 s ($ms)", ms >= 300)
        }
        assertTrue("every request let go", releases.size >= requests.size)
        assertTrue("let go when One UI caught up", releases.count { it.second == "One UI caught up" } >= tents.size - 1)
        assertSmooth(sim, "no-setup Early wake")
    }

    @Test
    fun anEstimatedAngleNeverLetsGoAsFullyOpen() {
        val w = EarlyWake().apply { estimated = true }
        val out = mutableListOf<WakeAction>()
        w.start("CLOSED")
        w.onCommit("TENT", 0, coverAwake = true, out)
        w.tick(100, out)
        assertEquals(listOf<WakeAction>(WakeAction.Request), out)
        out.clear()
        w.onAngle(172, 600, out)
        assertTrue("the estimate's 172 isn't fully open", out.isEmpty())
        w.onAngle(180, 900, out)
        assertEquals(listOf<WakeAction>(WakeAction.Release("fully open")), out)
    }

    @Test
    fun halfOpenedCountsAsOneUiCatchingUp() {
        val w = EarlyWake()
        val out = mutableListOf<WakeAction>()
        w.start("CLOSED")
        w.onCommit("TENT", 0, coverAwake = true, out)
        w.tick(100, out)
        out.clear()
        w.onPolicy(2, openedId = 3, closedId = 0, out = out, halfId = 2)
        assertEquals(listOf<WakeAction>(WakeAction.Release("One UI caught up")), out)
    }

    @Test
    fun noSetupFoldsCoverBeforeThePhoneCloses() {
        val events = noSetupEvents(logcatEvents("fold8-hinge-log-2026-12-10.txt"), "CLOSED")
        val sim = Sim(MotionSettings(earlyWake = false), switchMs = 80)
        sim.session.estimated = true
        sim.run(events, awake = { true })
        var covered = 0
        for ((t, isInner) in sim.innerChanges) {
            if (isInner) continue
            val before = sim.frames.lastOrNull { it.first < t && it.second.visible } ?: continue
            if (before.first < t - 100) continue
            val shown = sim.frames.filter { it.first in t - 3_000 until t && it.second.visible && it.second.motion == Motion.FOLDING }
            println("fold closed at $t: covering for ${t - shown.first().first} ms, ${"%.0f".format(before.second.progress * 100)}% revealed at the switch")
            assertTrue("covered when the cover screen took over at $t (${before.second.progress})", before.second.progress <= 0.03f)
            assertTrue("the cover was seen on the inner screen first", t - shown.first().first >= 200)
            covered++
        }
        assertEquals("every fold covered the switch (the log has five)", 5, covered)
    }

    @Test
    fun readingsAsTheHingeSettlesAfterClosingDoNotStartAnOpening() {
        // A sensor that reports every angle: CLOSED comes at 20°, then 8° and 0° as the hinge settles.
        val ev = syntheticFold(200L to 140, 300L to 80, 400L to 20, closeAt = 410).toMutableList()
        ev += 450L to HingeSignal.Angle(8)
        ev += 500L to HingeSignal.Angle(0)
        // Then a real opening two seconds later.
        ev += 2_500L to HingeSignal.Commit(2, "HALF_OPENED")
        ramp(10, 180, 2_500, step = 15, gapMs = 60).forEach { ev += it.first to HingeSignal.Angle(it.second) }
        ev += 2_800L to HingeSignal.Commit(3, "OPENED")
        // The phone locks as it closes (which ends the fold at once) and is unlocked again before it opens.
        val sim = Sim(MotionSettings(earlyWake = false))
        sim.run(ev.sortedBy { it.first }, start = "OPENED", allowed = { it < 405 || it >= 2_400 })
        val reports = sim.session.reports.reversed()
        println("settling: " + reports.joinToString(" | ") { it.summary() })
        assertEquals("one fold, then one unfold", listOf(true, false), reports.map { it.fold })
        assertTrue("the unfold began with the real opening, not the settling (${reports[1].switchMs})", reports[1].switchMs!! < 500)
        assertTrue("and it was drawn", sim.frames.any { it.first > 2_500 && it.second.visible })
    }

    @Test
    fun noSetupSlowUnfoldStillAnimates() {
        // 4.7 s from the lid switch to fully open: One UI switches about 2.6 s in, after the old 2.5 s wait.
        val real = ramp(4, 170, 1_000, step = 6, gapMs = 170)
        val ev = synthetic(*real.toTypedArray()).toMutableList()
        val opened = real.first { it.second >= 92 }.first
        ev += opened to HingeSignal.Commit(3, "OPENED")
        val sim = Sim(MotionSettings(earlyWake = false), switchMs = 80)
        sim.session.estimated = true
        sim.run(noSetupEvents(ev.sortedBy { it.first }, "CLOSED"))
        val r = sim.session.reports.single()
        println("slow unfold: ${r.summary()}")
        assertTrue("took over after 2.5 s (${r.switchMs})", r.switchMs!! > 2_500)
        assertNotNull("fully revealed", r.clearMs)
        assertTrue(sim.frames.any { it.second.visible && it.second.progress in 0.2f..0.8f })
    }

    /**
     * Smooth means: always moving the way the hand is (revealing while opening or clearing, covering while
     * folding), no step bigger than 8% in one frame, and no sudden change of speed (a jerk shows as a stutter
     * even when steps are small). A screen switch or a change of direction starts a new run.
     */
    // ── Both screens lit ─────────────────────────────────────────────────────

    private val normalFold = listOf(
        1_000L to 158, 1_040L to 147, 1_079L to 134, 1_119L to 120, 1_159L to 100, 1_199L to 86, 1_240L to 70,
        1_320L to 56, 1_399L to 42, 1_480L to 24, 1_560L to 12, 1_879L to 2,
    )

    /** A full opening, with One UI's own OPENED at 92° as the policy and base state show it. */
    private fun fullOpen(): List<Pair<Long, HingeSignal>> {
        val pts = ramp(4, 173, 1_000)
        val at92 = pts.first { it.second >= 90 }.first
        return (
            synthetic(*pts.toTypedArray()) +
                (at92 to HingeSignal.Policy(3, "onSensorChanged")) + (at92 to HingeSignal.Commit(3, "OPENED"))
            ).sortedBy { it.first }
    }

    @Test
    fun bothScreensStayLitUntilCompletelyUnfolded() {
        val sim = Sim(both = true)
        sim.run(fullOpen())
        println("both, unfold: ${sim.session.reports.single().summary()} lit=${sim.litChanges}")
        assertEquals(listOf(WakeAction.RequestBoth, WakeAction.Release("fully open")), sim.actions.map { it.second })
        val open = ramp(4, 173, 1_000).first { it.second >= 165 }.first
        val (on, off) = sim.litChanges
        assertTrue("lit as the opening starts (${on.first})", on.first <= 1_150)
        assertTrue("dark only once fully open (${off.first}, open at $open)", off.first in open + 150..open + 350)
        // The inner screen takes over once and never flips back.
        assertEquals(listOf(true), sim.innerChanges.map { it.second })
        val lit = sim.frames.filter { it.second.coverLit }
        assertTrue("starts bright (${lit.first().second.coverLight})", lit.first().second.coverLight >= 0.95f)
        val beforeOpen = lit.filter { it.first < open }
        assertTrue("visibly lit all the way", beforeOpen.all { it.second.coverLight >= 0.35f })
        assertTrue("faded before it goes off (${lit.last().second.coverLight})", lit.last().second.coverLight <= 0.08f)
        assertTrue("dims without a flicker", lit.zipWithNext().all { (a, b) -> b.second.coverLight <= a.second.coverLight + 0.001f })
        assertSmooth(sim, "both, unfold")
    }

    @Test
    fun bothScreensLightAsAFoldStartsAndStayUntilItsShut() {
        val sim = Sim(both = true)
        sim.run(syntheticFold(*normalFold.toTypedArray(), closeAt = 1_950), start = "OPENED")
        println("both, fold: ${sim.session.reports.single().summary()} lit=${sim.litChanges}")
        assertEquals(listOf(WakeAction.RequestBoth, WakeAction.Release("closed")), sim.actions.map { it.second })
        assertEquals("asked on the first sample of the fold", 1_000L, sim.actions.first().first)
        assertEquals(listOf(1_060L to true, 1_950L to false), sim.litChanges)
        assertEquals("the inner screen stays until it's shut", listOf(false), sim.innerChanges.map { it.second })
        val lit = sim.frames.filter { it.second.coverLit }
        assertTrue("comes up from dark", lit.first().second.coverLight <= 0.05f)
        assertTrue("bright by the time it's shut", lit.last().second.coverLight >= 0.95f)
        assertEquals("cleared on the cover screen", sim.session.reports.single().ending)
        assertSmooth(sim, "both, fold")
    }

    @Test
    fun recordedFoldsLightBothScreensAndAlwaysLetGo() {
        for ((name, events, start) in listOf(
            Triple("hinge log", logcatEvents("fold8-hinge-log-2026-12-10.txt"), "CLOSED"),
            Triple("early wake log", watcherEvents("fold8-early-wake-2026-12-10.log"), "OPENED"),
            Triple("live test", liveEvents(), "OPENED"),
        )) {
            val sim = Sim(both = true)
            sim.run(events, start = start)
            val spans = sim.litChanges.count { it.second }
            println("$name: both screens lit $spans times, let go: " +
                sim.actions.mapNotNull { (it.second as? WakeAction.Release)?.reason }.groupingBy { it }.eachCount())
            assertTrue("$name: lit at least 3 times ($spans)", spans >= 3)
            assertTrue("$name: nothing took the second screen away", sim.actions.none { (it.second as? WakeAction.Release)?.reason == "One UI ended it" })
            assertFalse("$name: one screen at the end", sim.litChanges.last().second)
            assertFalse("$name: nothing left lit in Foldate either", sim.frames.last().second.coverLit)
            // Lit never lasts long: a gesture, plus at most a rest.
            sim.litChanges.zipWithNext().filter { it.first.second }.forEach { (a, b) ->
                assertTrue("$name: lit from ${a.first} for ${b.first - a.first} ms", b.first - a.first <= 9_000)
            }
            assertSmooth(sim, name)
        }
    }

    @Test
    fun restingPartOpenTurnsOnlyTheCoverScreenOff() {
        // Below One UI's own switch, so it has to be asked for the inner screen; above it, letting go is enough.
        val low = Sim(both = true)
        low.run(synthetic(*ramp(4, 60, 1_000).toTypedArray()), extraMs = 10_000)
        assertEquals(listOf<WakeAction>(WakeAction.RequestBoth, WakeAction.Request), low.actions.map { it.second })
        assertEquals("the inner screen never flips back", listOf(true), low.innerChanges.map { it.second })
        assertFalse(low.litChanges.last().second)

        val pts = ramp(4, 115, 1_000)
        val at92 = pts.first { it.second >= 90 }.first
        val high = Sim(both = true)
        high.run((synthetic(*pts.toTypedArray()) + (at92 to HingeSignal.Policy(3, "onSensorChanged"))).sortedBy { it.first }, extraMs = 10_000)
        assertEquals(listOf(WakeAction.RequestBoth, WakeAction.Release("rested")), high.actions.map { it.second })
        assertEquals(listOf(true), high.innerChanges.map { it.second })
    }

    @Test
    fun aFoldRestedLowKeepsTheInnerScreen() {
        // One UI's policy says TENT below 80° while folding, so letting go there could flip to the cover screen.
        val pts = listOf(1_000L to 160, 1_100L to 140, 1_200L to 120, 1_300L to 100, 1_400L to 78, 1_500L to 60)
        val ev = (syntheticFold(*pts.toTypedArray()) + (1_400L to HingeSignal.Policy(1, "onSensorChanged"))).sortedBy { it.first }
        val sim = Sim(both = true)
        sim.run(ev, start = "OPENED", extraMs = 10_000)
        assertEquals(listOf<WakeAction>(WakeAction.RequestBoth, WakeAction.Request), sim.actions.map { it.second })
        assertTrue("inner screen stayed", sim.inner && sim.innerChanges.isEmpty())
        assertFalse(sim.litChanges.last().second)
    }

    @Test
    fun aFoldThatTurnsBackLetsGoWhenOpenAgain() {
        val down = listOf(1_000L to 160, 1_130L to 148, 1_260L to 137, 1_390L to 125, 1_520L to 114, 1_650L to 102)
        val up = listOf(1_900L to 113, 2_030L to 125, 2_160L to 138, 2_290L to 150, 2_420L to 163, 2_550L to 175)
        val sim = Sim(both = true)
        sim.run(syntheticFold(*(down + up).toTypedArray()), start = "OPENED")
        assertEquals(listOf(WakeAction.RequestBoth, WakeAction.Release("fully open")), sim.actions.map { it.second })
        assertTrue(sim.inner && sim.innerChanges.isEmpty())
    }

    @Test
    fun aFoldStartingNearlyFlatIsNotMistakenForOpen() {
        // The first sample of a fold can be 166°, above where an opening counts as complete.
        val sim = Sim(both = true)
        sim.run(syntheticFold(1_000L to 166, 1_100L to 155, 1_200L to 140, 1_300L to 120), start = "OPENED", extraMs = 500)
        assertEquals(listOf<WakeAction>(WakeAction.RequestBoth), sim.actions.map { it.second })
    }

    @Test
    fun whenThePhoneRefusesBothScreensTheInnerOneStillWakesEarly() {
        val sim = Sim(both = true, refuses = true)
        sim.run(fullOpen())
        assertEquals(
            listOf(WakeAction.RequestBoth, WakeAction.Request, WakeAction.Release("One UI caught up")),
            sim.actions.map { it.second },
        )
        assertTrue("within half a second (${sim.innerChanges.first().first})", sim.innerChanges.first().first <= 1_600)
        assertTrue(sim.litChanges.none { it.second })
        val fold = Sim(both = true, refuses = true)
        fold.run(syntheticFold(*normalFold.toTypedArray(), closeAt = 1_950), start = "OPENED")
        assertEquals("cleared on the cover screen", fold.session.reports.single().ending)
        assertEquals(listOf(false), fold.innerChanges.map { it.second })
    }

    @Test
    fun whenOneUiTakesTheSecondScreenAwayTheInnerOneComesBack() {
        val sim = Sim(both = true)
        sim.run(fullOpen(), takenAwayAt = 1_500)
        assertEquals(WakeAction.Request, sim.actions[1].second)
        assertEquals("asked again at once", 1_500L, sim.actions[1].first)
        assertTrue("ends on the inner screen", sim.inner)
        assertFalse(sim.litChanges.last().second)
    }

    @Test
    fun bothScreensNeedTheSettingAnUnlockedPhoneAndSomethingToDraw() {
        val off = Sim(MotionSettings(bothScreens = false), both = true)
        off.run(fullOpen())
        assertEquals(WakeAction.Request, off.actions.first().second)
        val locked = Sim(both = true)
        locked.run(fullOpen(), allowed = { false })
        assertEquals(WakeAction.Request, locked.actions.first().second)
        val noFolds = Sim(MotionSettings(foldOn = false), both = true)
        noFolds.run(syntheticFold(*normalFold.toTypedArray(), closeAt = 1_950), start = "OPENED")
        assertTrue(noFolds.actions.isEmpty())

        val failed = Sim(both = true)
        failed.session.start("CLOSED")
        val out = mutableListOf<WakeAction>()
        failed.session.onSignal(HingeSignal.Commit(1, "TENT"), 0, out)
        failed.session.tickWake(60, out)
        failed.session.coverFailed(70, out)
        failed.session.tickWake(80, out)
        assertEquals(listOf<WakeAction>(WakeAction.RequestBoth, WakeAction.Request), out)
    }

    @Test
    fun anotherAppLightingBothScreensIsNotAnOpening() {
        // The camera's cover screen preview uses the same states, and the phone stays closed or open throughout.
        val sim = Sim(both = true)
        sim.run(listOf(0L to HingeSignal.Commit(0, "CLOSED"), 1_000L to HingeSignal.Commit(5, "CONCURRENT_OUTER_DEFAULT")))
        assertTrue(sim.actions.isEmpty())
        assertTrue(sim.frames.none { it.second.attached || it.second.coverLit })
    }

    @Test
    fun noSetupLightsBothScreensToo() {
        val sim = Sim(both = true)
        sim.session.estimated = true
        sim.run(noSetupEvents(fullOpen(), "CLOSED", early = true))
        println("both, no setup: ${sim.session.reports.map { it.summary() }} lit=${sim.litChanges}")
        assertEquals(WakeAction.RequestBoth, sim.actions.first().second)
        assertEquals(WakeAction.Release("fully open"), sim.actions.last().second)
        assertEquals(listOf(true), sim.innerChanges.map { it.second })
    }

    // ── Handing over before the phone shuts ──────────────────────────────────

    @Test
    fun aFoldHandsOverBeforeThePhoneShuts() {
        for (h in listOf(Handover.EARLY, Handover.LATE)) {
            val sim = Sim(MotionSettings(handover = h), both = true, hands = true)
            sim.run(syntheticFold(*normalFold.toTypedArray(), closeAt = 1_950), start = "OPENED")
            println("handover $h: ${sim.session.reports.single().summary()}")
            val at = normalFold.first { it.second <= h.deg }
            assertEquals(
                "$h: one move, at the first sample at or below ${h.deg}°, straight from the inner screen",
                listOf(at.first to WakeAction.RequestCover, 1_950L to WakeAction.Release("closed")), sim.actions,
            )
            assertEquals("the cover screen comes on once, before it's shut", listOf(at.first + 100 to false), sim.innerChanges)
            assertTrue("nothing drawn over the dark inner screen", sim.frames.none { it.second.coverLit })
            val report = sim.session.reports.single()
            assertEquals("cleared on the cover screen", report.ending)
            assertEquals(at.second, report.handDeg)
            assertTrue("$h: the app is clear within 0.4 s of its screen (${report.clearMs!! - report.switchMs!!} ms)",
                report.clearMs - report.switchMs <= 400)
            val gone = sim.frames.last { it.first < at.first + 100 }.second
            assertTrue("$h: the inner screen is black before it goes off (${gone.dim})", gone.dim >= 0.9f)
            assertEquals("no black left over the app", 0f, sim.frames.last { it.second.visible }.second.dim, 0.05f)
            assertSmooth(sim, "handover $h")
        }
        val own = Sim(MotionSettings(handover = Handover.SHUT), both = true, hands = true)
        own.run(syntheticFold(*normalFold.toTypedArray(), closeAt = 1_950), start = "OPENED")
        assertTrue(own.actions.none { it.second == WakeAction.RequestCover })
        assertTrue("dims for nothing", own.frames.all { it.second.dim == 0f })
    }

    @Test
    fun aHandoverIsStillQuickWhenThePhoneShutsInTheMiddleOfIt() {
        val sim = Sim(MotionSettings(handover = Handover.LATE), both = true, hands = true, switchMs = 300)
        val at = normalFold.first { it.second <= Handover.LATE.deg }.first
        sim.run(syntheticFold(*normalFold.toTypedArray(), closeAt = at + 200), start = "OPENED")
        val report = sim.session.reports.single()
        println("shut mid-move: ${report.summary()}")
        assertEquals("cleared on the cover screen", report.ending)
        assertTrue("${report.clearMs!! - report.switchMs!!} ms", report.clearMs - report.switchMs <= 400)
    }

    @Test
    fun oneUisOwnLinesDontCancelAHandover() {
        // Its policy repeats OPENED just after a fold starts, then says TENT below 80°.
        val ev = syntheticFold(*normalFold.toTypedArray(), closeAt = 1_950) +
            listOf(1_120L to HingeSignal.Policy(3, "onSensorChanged"), normalFold.first { it.second < 80 }.first to HingeSignal.Policy(1, "onSensorChanged"))
        val sim = Sim(both = true, hands = true)
        sim.run(ev.sortedBy { it.first }, start = "OPENED")
        assertEquals(listOf(WakeAction.RequestCover, WakeAction.Release("closed")), sim.actions.map { it.second })
    }

    @Test
    fun foldingWhileTheCoverScreenIsStillLitTurnsItOffFirst() {
        // Opened to 140° and folded straight back: both screens are still lit from the opening.
        val up = ramp(4, 140, 1_000, gapMs = 60)
        val t = up.last().first
        val down = ramp(125, 4, t + 60, step = -11, gapMs = 110)
        val sim = Sim(both = true, hands = true)
        val shut = down.last().first + 300
        sim.run(
            (synthetic(*(up + down).toTypedArray()) + listOf(
                up.first { it.second >= 92 }.first to HingeSignal.Policy(3, "onSensorChanged"),
                shut to HingeSignal.Policy(0, "notifyLidSwitchChanged"), shut to HingeSignal.Commit(0, "CLOSED"),
            )).sortedBy { it.first },
        )
        println("folded back: ${sim.session.reports.map { it.summary() }} ${sim.actions}")
        val asked = sim.actions.map { it.second }
        assertEquals(WakeAction.RequestBoth, asked.first())
        assertEquals(1, asked.count { it == WakeAction.RequestCover })
        val hand = sim.actions.first { it.second == WakeAction.RequestCover }.first
        assertFalse("the cover screen was dark by then", sim.litChanges.last { it.first <= hand }.second)
        assertEquals("inner, then cover", listOf(true, false), sim.innerChanges.map { it.second })
        assertSmooth(sim, "folded back")
    }

    @Test
    fun aRestedFoldDoesntHandOverUntilItMovesOn() {
        // Rests at 95° for 3 s, as in Flex mode, then shuts.
        val rest = listOf(1_000L to 160, 1_100L to 140, 1_200L to 120, 1_300L to 95)
        val on = listOf(4_300L to 84, 4_420L to 72, 4_540L to 60, 4_660L to 45, 4_780L to 30, 4_900L to 14)
        val sim = Sim(both = true, hands = true)
        sim.run(syntheticFold(*(rest + on).toTypedArray(), closeAt = 5_200), start = "OPENED")
        println("rested, then shut: ${sim.session.reports.map { it.summary() }}")
        assertEquals(listOf(4_540L to WakeAction.RequestCover, 5_200L to WakeAction.Release("closed")), sim.actions)
        assertEquals(listOf(4_640L to false), sim.innerChanges)
    }

    @Test
    fun openingNeverHandsOver() {
        val sim = Sim(both = true, hands = true)
        sim.run(fullOpen())
        assertTrue(sim.actions.none { it.second == WakeAction.RequestCover })
    }

    @Test
    fun turningBackAfterTheHandoverOpensAgain() {
        val back = listOf(1_600L to 20, 1_700L to 33, 1_800L to 47, 1_950L to 62, 2_100L to 78, 2_250L to 95, 2_400L to 112,
            2_550L to 130, 2_700L to 148, 2_850L to 162, 3_000L to 174)
        val sim = Sim(both = true, hands = true)
        sim.run(syntheticFold(*(normalFold.dropLast(2) + back).toTypedArray()), start = "OPENED")
        println("turned back: ${sim.session.reports.map { it.summary() }}")
        assertEquals(
            listOf(WakeAction.RequestCover, WakeAction.RequestBoth, WakeAction.Release("fully open")),
            sim.actions.map { it.second },
        )
        assertEquals("to the cover and back, once each", listOf(false, true), sim.innerChanges.map { it.second })
        assertFalse(sim.litChanges.last().second)
        assertEquals("opened past the reveal range", sim.session.reports.first().ending)
        assertSmooth(sim, "turned back")
    }

    @Test
    fun stoppingAfterTheHandoverGivesThePhoneBackToOneUi() {
        val sim = Sim(both = true, hands = true)
        sim.run(syntheticFold(*normalFold.dropLast(3).toTypedArray()), start = "OPENED", extraMs = 8_000)
        assertEquals(WakeAction.Release("stopped nearly shut"), sim.actions.last().second)
        assertFalse(sim.litChanges.last().second)
    }

    /** A fold after a full opening, which sets the pace the estimate folds at. Times are 6 s on. */
    private fun afterOpening(fold: List<Pair<Long, Int>>, closeAt: Long?) = noSetupEvents(
        fullOpen() + syntheticFold(*fold.map { it.first + 6_000 to it.second }.toTypedArray(), closeAt = closeAt?.plus(6_000)).drop(1),
        "CLOSED", early = true,
    )

    /** The motion sensors for that fold: moving until [stopsAt]. */
    private fun movingUntil(stopsAt: Long): (Long) -> Long = { t -> (t - stopsAt - 6_000).coerceAtLeast(0) }

    @Test
    fun noSetupHandsOverWellBeforeThePhoneShuts() {
        for ((name, stretch, lead) in listOf(Triple("quick", 0.7, 60), Triple("normal", 1.0, 250), Triple("slow", 2.5, 1_000))) {
            val fold = normalFold.map { (1_000 + (it.first - 1_000) * stretch).toLong() to it.second }
            val shutAt = (1_000 + 950 * stretch).toLong()
            val sim = Sim(both = true, hands = true, still = movingUntil(shutAt))
            sim.session.estimated = true
            sim.run(afterOpening(fold, shutAt))
            println("no setup, $name: ${sim.session.reports.first().summary()} ${sim.actions}")
            val at = sim.actions.single { it.second == WakeAction.RequestCover }.first
            assertTrue("$name: ${shutAt + 6_000 - at} ms before it's shut", shutAt + 6_000 - at >= lead)
            assertEquals("$name: to the inner screen, then once to the cover", listOf(true, false), sim.innerChanges.map { it.second })
            assertEquals(WakeAction.Release("closed"), sim.actions.last().second)
            assertFalse(sim.session.wantsMotion)
            assertSmooth(sim, "no setup, $name")
        }
    }

    @Test
    fun noSetupLeavesTheInnerScreenAloneWhenTheHandStops() {
        // Stopped soon after the sensor's 90, as for Flex mode: the estimate runs on down, and must not take the app away.
        val part = normalFold.take(5)
        val flex = Sim(both = true, hands = true, still = movingUntil(part.last().first))
        flex.session.estimated = true
        flex.run(afterOpening(part, null), extraMs = 8_000)
        println("flex, no setup: ${flex.session.reports.map { it.summary() }} ${flex.actions}")
        assertTrue(flex.actions.none { it.second == WakeAction.RequestCover })
        assertTrue("the inner screen stayed", flex.inner && flex.innerChanges.size == 1)
        assertEquals("the estimate doesn't start another fold", 2, flex.session.reports.size)
        assertFalse("the sensors are off again", flex.session.wantsMotion)
        val last = flex.frames.last { it.second.visible }
        assertTrue("clear again within a second of stopping (${last.first})", last.first <= part.last().first + 6_000 + 1_000)

        // Stopped just after the handover: the inner screen comes back.
        val late = Sim(both = true, hands = true, still = movingUntil(1_900))
        late.session.estimated = true
        late.run(afterOpening(normalFold.take(6), null), extraMs = 8_000)
        assertEquals(1, late.actions.count { it.second == WakeAction.RequestCover })
        assertEquals(WakeAction.Release("stopped part-way"), late.actions.last().second)
        assertTrue(late.inner)
        assertFalse(late.session.wantsMotion)
    }

    /**
     * A hand folding along [path] (time to angle), as the phone's own motion sensors see it: the half with the sensors
     * makes [share] of the movement. They need [START_MS] to start, and are fed as time goes on.
     */
    private class Hand(val path: List<Pair<Long, Int>>, val share: Float) {
        val motion = FoldMotion()
        private var at = -1L
        private var since = 0L
        private var angle = 0f

        private fun angleAt(t: Long): Float {
            val i = path.indexOfLast { it.first <= t }
            if (i < 0) return path.first().second.toFloat()
            if (i == path.lastIndex) return path.last().second.toFloat()
            val (t0, a0) = path[i]
            val (t1, a1) = path[i + 1]
            return a0 + (a1 - a0) * (t - t0) / (t1 - t0).toFloat()
        }

        fun to(now: Long): FoldMotion {
            if (at < 0 || now - at > 300) {
                motion.reset(now)
                since = now
                at = now
                angle = angleAt(now)
            }
            while (at + 10 <= now) {
                at += 10
                val next = angleAt(at)
                val rate = (angle - next) / 0.010f / FoldMotion.DEGREES
                angle = next
                if (at - since < START_MS) continue
                motion.onGyro(0.01f, rate * share, 0.02f, at)
                // The other half's magnets come closer as it closes.
                val near = 1f - next / 180f
                motion.onField(300f + 900f * near * near * (1f - share), -120f + (at / 10 % 3), 40f, at)
            }
            return motion
        }

        companion object { const val START_MS = 80L }
    }

    private fun Sim.with(hand: Hand) = apply {
        session.estimated = true
        session.early.stillFor = { hand.to(it).stillFor(it) }
        session.early.closedBy = { hand.motion.closed() }
        session.early.quick = { hand.motion.quick(it) }
    }

    @Test
    fun theFasterTheFoldTheSoonerItHandsOver() {
        for (share in listOf(1f, 0.5f, 0.05f)) for (ms in listOf(600L, 900L, 1_300L, 2_000L, 2_800L)) {
            // An even fold: the sensor says 90 at about 125°, and it's shut [ms] after that.
            val fold = (0..34).map { 1_000L + it * ms / 24 to 180 - it * 5 }
            val shutAt = fold.last().first + 40
            val sim = Sim(both = true, hands = true, switchMs = 500).with(Hand(fold.map { it.first + 6_000 to it.second }, share))
            sim.run(afterOpening(fold, shutAt))
            val noticed = sim.session.reports.first().beganAt
            val asked = sim.actions.single { it.second == WakeAction.RequestCover }.first
            val really = fold.last { it.first + 6_000 <= asked }.second
            println("fold in $ms ms, share $share: asked ${asked - noticed} ms after it was noticed, at $really°, ${shutAt + 6_000 - asked} ms before it's shut. ${sim.session.reports.first().summary()}")
            assertTrue("a real fold ($really°)", really <= 112)
            if (ms >= 1_300) assertTrue("$ms ms, share $share: on the cover screen when it's shut", shutAt + 6_000 - asked >= 600)
            assertEquals(WakeAction.Release("closed"), sim.actions.last().second)
        }
    }

    @Test
    fun aSmallFoldNeverTurnsTheInnerScreenOff() {
        for (share in listOf(1f, 0.5f)) for (stopAt in listOf(120, 115, 110)) for (ms in listOf(500L, 1_200L, 2_500L)) {
            // From flat to a little past the sensor's 90, and it stays there.
            val steps = (180 - stopAt) / 5
            val part = (0..steps).map { 1_000L + it * ms / steps to max(180 - it * 5, stopAt) }
            val sim = Sim(both = true, hands = true).with(Hand(part.map { it.first + 6_000 to it.second }, share))
            sim.run(afterOpening(part, null), extraMs = 8_000)
            assertTrue("$stopAt° in $ms ms, share $share: ${sim.actions}", sim.actions.none { it.second == WakeAction.RequestCover })
            assertTrue(sim.inner && sim.innerChanges.size == 1)
            val folding = sim.frames.filter { it.first > 7_000 && it.second.visible }
            val dimmest = folding.maxOfOrNull { it.second.dim } ?: 0f
            assertTrue("$stopAt° in $ms ms, share $share: never black ($dimmest)", dimmest < 0.8f)
            assertTrue("clear again", (folding.lastOrNull()?.first ?: 0) < part.last().first + 6_000 + 1_200)
        }
    }

    @Test
    fun noSetupWithoutMotionSensorsWaitsForTheHingeSensorsZero() {
        for (sim in listOf(
            Sim(both = true, hands = true),
            Sim(MotionSettings(handover = Handover.LATE), both = true, hands = true, still = { 0 }),
        )) {
            sim.session.estimated = true
            sim.run(afterOpening(normalFold, 1_950))
            val at = sim.actions.single { it.second == WakeAction.RequestCover }.first
            assertTrue("nearly shut ($at)", at in 7_500L..7_900L)
            assertEquals(listOf(true, false), sim.innerChanges.map { it.second })
        }
    }

    @Test
    fun theMotionSensorsTellMovingFromStill() {
        val m = FoldMotion()
        m.reset(0)
        assertEquals("nothing heard yet", -1, m.stillFor(50))
        // This half turning.
        for (t in 0L..200L step 10) m.onGyro(0f, 0.6f, 0f, t)
        assertEquals(0, m.stillFor(200))
        // Held still in a hand.
        for (t in 210L..700L step 10) {
            m.onGyro(0.05f, 0.04f, 0.03f, t)
            m.onField(300f + (t / 10 % 2), -120f, 40f, t)
        }
        assertEquals(500, m.stillFor(700))
        // Only the other half moves: its magnets go past.
        for (t in 710L..1_000L step 10) {
            m.onGyro(0.05f, 0.04f, 0.03f, t)
            m.onField(300f + (t - 700) * 0.2f, -120f, 40f, t)
        }
        assertTrue("${m.stillFor(1_000)}", m.stillFor(1_000) <= FoldMotion.WINDOW_MS)
    }

    @Test
    fun aFoldSoonAfterUnlockingIsNoticed() {
        // Opened while locked, from sleep and from the cover screen; unlocked; folded 1 s after opening.
        for (asleep in listOf(true, false)) {
            val open = if (asleep) {
                listOf(0L to HingeSignal.Commit(0, "CLOSED"), 1_000L to HingeSignal.Commit(3, "OPENED"), 1_010L to HingeSignal.Angle(8)) +
                    ramp(30, 173, 1_100, gapMs = 40).map { it.first to HingeSignal.Angle(it.second) }
            } else {
                synthetic(*ramp(4, 173, 1_000, gapMs = 40).toTypedArray()) + (1_500L to HingeSignal.Policy(3, "onSensorChanged"))
            }
            val fold = syntheticFold(*normalFold.map { it.first + 1_600 to it.second }.toTypedArray(), closeAt = 3_550).drop(1)
            val sim = Sim(both = true, hands = true)
            sim.run((open + fold).sortedBy { it.first }, awake = { !asleep || it > 1_000 }, allowed = { it > 2_000 })
            println("unlocked, then folded (asleep $asleep): ${sim.session.reports.map { it.summary() }} ${sim.actions}")
            assertEquals(1, sim.actions.count { it.second == WakeAction.RequestCover })
            // The unlock set off the opening's animation, and the fold turned it round.
            assertEquals("back to the cover screen, cleared there", sim.session.reports.first().ending)
            assertFalse(sim.frames.last().second.attached)
        }
    }

    @Test
    fun openingOrWobblingIsNeverTakenForAFold() {
        // Unlocked in the middle of an opening, while the estimate drops back: the emulator showed this.
        val est = Sim(both = true, hands = true)
        est.session.estimated = true
        est.run(
            listOf(0L to HingeSignal.Commit(0, "CLOSED"), 1_000L to HingeSignal.Commit(3, "OPENED")) +
                listOf(1_010L to 60, 1_040L to 70, 1_050L to 12, 1_100L to 20, 1_150L to 35, 1_300L to 60, 1_500L to 120, 1_700L to 172, 1_900L to 180)
                    .map { it.first to HingeSignal.Angle(it.second) },
            awake = { it > 1_000 }, allowed = { it > 1_045 },
        )
        assertTrue("${est.actions}", est.actions.none { it.second == WakeAction.RequestCover })
        assertTrue(est.inner)
        // Resting part-open with the exact angle, in someone's hands.
        val flex = Sim(both = true, hands = true)
        flex.run(
            (synthetic(*(ramp(4, 103, 1_000) + listOf(6_000L to 92, 6_400L to 103, 7_000L to 114, 7_500L to 103, 8_000L to 95)).toTypedArray()) +
                (2_300L to HingeSignal.Policy(3, "onSensorChanged"))).sortedBy { it.first },
        )
        assertTrue("${flex.actions}", flex.actions.none { it.second == WakeAction.RequestCover })
        assertTrue(flex.inner)
    }

    private val always = MotionSettings(always = AlwaysLook(on = true))

    /** What the phone's own state said about the cover screen, over and over: never asked for more than needed. */
    private fun Sim.asked(what: WakeAction) = actions.count { it.second == what }

    @Test
    fun theAlwaysOnCoverScreenStaysLitUntilTheFold() {
        val up = ramp(4, 180, 1_000, gapMs = 20)
        val fold = normalFold.map { it.first + 60_000 to it.second }
        val sim = Sim(always, both = true, hands = true)
        val shut = fold.last().first + 60
        sim.run(
            (synthetic(*(up + fold).toTypedArray()) + listOf(
                up.first { it.second >= 92 }.first to HingeSignal.Policy(3, "onSensorChanged"),
                shut to HingeSignal.Policy(0, "notifyLidSwitchChanged"), shut to HingeSignal.Commit(0, "CLOSED"),
            )).sortedBy { it.first },
        )
        println("always on: ${sim.actions} ${sim.litChanges}")
        assertEquals("asked for once, by the opening", 1, sim.asked(WakeAction.RequestBoth))
        val mid = sim.frames.first { it.first >= 30_000 }.second
        assertTrue("lit a long time after opening", mid.coverLit && mid.coverLight > 0.99f && mid.coverRest > 0.99f)
        assertFalse("with nothing over the inner screen", mid.visible)
        // The app still gets to the cover screen before it's shut.
        val handed = sim.actions.single { it.second == WakeAction.RequestCover }.first
        assertTrue(handed < shut)
        assertEquals(WakeAction.Release("closed"), sim.actions.last().second)
        // Coming on and going away, it never jumps.
        val light = sim.frames.filter { it.second.coverLit }.map { it.second.coverLight }
        assertTrue(light.zipWithNext { a, b -> abs(b - a) }.max() < 0.35f)
    }

    @Test
    fun theAlwaysOnCoverScreenComesOnByItselfAndStepsAside() {
        // Foldate starts with the phone already open.
        val sim = Sim(always, both = true, hands = true)
        sim.run(listOf(1_000L to HingeSignal.Angle(180)), start = "OPENED", extraMs = 2_000)
        assertEquals(listOf<WakeAction>(WakeAction.RequestBoth), sim.actions.map { it.second })
        assertTrue(sim.session.coverSteady)

        // The camera comes on: it fades out, and isn't asked for again until the camera is done.
        val out = mutableListOf<WakeAction>()
        sim.session.alwaysAllowed = false
        var t = 3_100L
        fun run(ms: Long) { val end = t + ms; while (t < end) { sim.session.frame(t, out); t += 8 } }
        run(1_000)
        assertEquals(listOf<WakeAction>(WakeAction.Release("not wanted any more")), out)
        sim.session.alwaysAllowed = true
        run(200)
        assertEquals(WakeAction.RequestBoth, out.last())

        // The phone takes it away: left alone for a while, and then for longer.
        for (wait in listOf(20_000L, 40_000L)) {
            sim.session.onSignal(HingeSignal.Commit(4, BOTH_STATE), t, out)
            sim.session.onSignal(HingeSignal.Commit(3, "OPENED"), t, out)
            assertEquals(WakeAction.Release("One UI ended it"), out.last())
            val before = out.size
            run(wait - 100)
            assertEquals("quiet for $wait ms", before, out.size)
            run(200)
            assertEquals(WakeAction.RequestBoth, out.last())
        }
        // The screen goes off, and with it the cover screen.
        sim.session.onSignal(HingeSignal.Commit(4, BOTH_STATE), t, out)
        sim.session.onScreen(false, t, out)
        assertEquals(WakeAction.Release("screen off"), out.last())
        val before = out.size
        run(1_000)
        assertEquals(before, out.size)
    }

    @Test
    fun theAlwaysOnCoverScreenComesBackAfterAFoldThatStopped() {
        for (handover in Handover.entries) {
            val part = normalFold.take(5).map { it.first + 3_000 to it.second }
            val sim = Sim(always.copy(handover = handover), both = true, hands = true)
            sim.run((listOf(1_000L to 180) + part).map { it.first to HingeSignal.Angle(it.second) }, start = "OPENED", extraMs = 8_000)
            println("always on, stopped ($handover): ${sim.actions}")
            assertTrue("the inner screen stayed", sim.inner && sim.innerChanges.isEmpty())
            val last = sim.frames.last().second
            assertTrue("$handover: back on", last.coverLit && last.coverRest > 0.99f && last.coverLight > 0.99f)
        }
        // Off by default.
        val off = Sim(both = true, hands = true)
        off.run(listOf(1_000L to HingeSignal.Angle(180)), start = "OPENED", extraMs = 2_000)
        assertTrue(off.actions.isEmpty())
    }

    @Test
    fun recordedFoldsHandOverAndAlwaysLetGo() {
        for ((name, events, start) in listOf(
            Triple("hinge log", logcatEvents("fold8-hinge-log-2026-12-10.txt"), "CLOSED"),
            Triple("early wake log", watcherEvents("fold8-early-wake-2026-12-10.log"), "OPENED"),
            Triple("live test", liveEvents(), "OPENED"),
        )) {
            val sim = Sim(both = true, hands = true)
            sim.run(events, start = start)
            val closed = events.filter { (it.second as? HingeSignal.Commit)?.name == "CLOSED" }.map { it.first }
            val leads = sim.actions.filter { it.second == WakeAction.RequestCover }
                .mapNotNull { (t, _) -> closed.firstOrNull { it >= t }?.minus(t) }
            println("$name: handed over ${leads.size} times, $leads ms before shut")
            assertTrue("$name: handed over at least once", leads.isNotEmpty())
            assertFalse("$name: one screen at the end", sim.litChanges.last().second)
            assertFalse(sim.frames.last().second.coverLit)
            // One recorded hand turns back when it's already past the handover angle, so the fade starts at once from clear.
            assertSmooth(sim, "handover, $name", maxJerk = 0.037f)
        }
    }

    private fun assertSmooth(sim: Sim, name: String, maxJerk: Float = 0.035f) {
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
        assertTrue("$name: no jerk bigger than ${maxJerk * 100}% per frame ($worstJerk)", worstJerk <= maxJerk)
    }
}
