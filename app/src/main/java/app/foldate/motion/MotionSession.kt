// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class VeilPhase {
    /** Nothing happening. */
    IDLE,

    /** Opening started; the overlay is ready but invisible until the inner screen takes over. */
    WAITING,

    /** Following the hand: revealing while it opens, covering while it folds. */
    FOLLOWING,

    /** Clearing by itself: after a rest, a touch or a time limit, or on the cover screen after folding. */
    CLEARING,

    /** Finished. Waits for the next opening or fold. */
    DONE,
}

/** Which way the hinge is going in the current gesture. */
enum class Motion { OPENING, FOLDING }

/**
 * What the overlay should draw this frame. Progress 0 = fully covered, 1 = fully revealed. [look] is the
 * gesture's look, chosen when it began: an unfold that turns back keeps the unfold look.
 */
data class VeilFrame(
    val attached: Boolean,
    val visible: Boolean,
    val progress: Float,
    val phase: VeilPhase,
    val look: VeilLook,
    /** Keep the screen's rotation still: from the start of an opening, and while a fold is covering. */
    val holdRotation: Boolean = false,
    val motion: Motion = Motion.OPENING,
    /** How fast the animation is moving, in progress per second. */
    val speed: Float = 0f,
    /** Both screens are lit, so the cover screen needs something on it. */
    val coverLit: Boolean = false,
    /** How bright that is, 0 to 1. */
    val coverLight: Float = 0f,
    /** How far it has gone towards the inner screen, 0 (shut) to 1 (open). */
    val coverOpen: Float = 0f,
    /** How far the cover screen has gone over to what the user keeps there while the phone is open, 0 to 1. */
    val coverRest: Float = 0f,
    /** Black over the animation, 0 to 1: the inner screen fades out before a handover, the cover screen in after it. */
    val dim: Float = 0f,
)

/** One unfold or fold, summarized for the screen and for tuning. Times are ms after it began. */
data class MotionReport(
    val number: Int,
    val fold: Boolean,
    val coverWasAwake: Boolean,
    val startDeg: Int? = null,
    /** Unfold: it began on the lock screen, and this is when the phone was unlocked. */
    val unlockMs: Long? = null,
    val requestMs: Long? = null,
    val requestDeg: Int? = null,
    /** Unfold: the inner screen took over. Fold: the cover screen took over. */
    val switchMs: Long? = null,
    val switchDeg: Int? = null,
    /** Fully revealed (unfold), or clear again on the cover screen (fold). */
    val clearMs: Long? = null,
    val clearDeg: Int? = null,
    val ending: String? = null,
    val releaseReason: String? = null,
    val frames: Int = 0,
    val slowFrames: Int = 0,
    val worstFrameMs: Long = 0,
    /** Both screens were asked for. */
    val both: Boolean = false,
    /** Fold: the angle at which the app was sent to the cover screen, before the phone shut. */
    val handDeg: Int? = null,
    val handMs: Long? = null,
    /** What made it happen then. */
    val handWhy: String? = null,
    /** Fold: when the phone was shut. */
    val shutMs: Long? = null,
    /** When it began, on the phone's own clock. */
    val beganAt: Long = 0,
) {
    fun summary(): String = buildString {
        if (fold) {
            append("Fold")
            if (startDeg != null) append(" from $startDeg°")
            if (handDeg != null) append(", handed over at $handDeg° (+$handMs ms${if (handWhy.isNullOrEmpty()) "" else ", $handWhy"})")
            if (switchMs != null) append(", cover screen took over${at(switchDeg)} (+$switchMs ms)")
            if (shutMs != null) append(", shut (+$shutMs ms${if (switchMs == null || switchMs <= shutMs) "" else ", ${switchMs - shutMs} ms too soon"})")
            if (clearMs != null) append(", clear (+$clearMs ms)")
        } else {
            append(if (coverWasAwake) "From the cover screen" else "From sleep")
            if (unlockMs != null) append(", unlocked (+$unlockMs ms)")
            if (requestMs != null) append(", asked for the inner screen${at(requestDeg)} (+$requestMs ms)")
            if (switchMs != null) append(", inner screen took over${at(switchDeg)} (+$switchMs ms)")
            if (clearMs != null) append(", fully revealed${at(clearDeg)} (+$clearMs ms)")
        }
        if (both) append(", both screens lit")
        if (ending != null) append(", $ending")
        if (releaseReason != null) append(", early wake let go: $releaseReason")
        if (frames > 0) append(". $frames frames, $slowFrames slow, worst $worstFrameMs ms")
        append('.')
    }

    private fun at(deg: Int?) = if (deg == null) "" else " at $deg°"
}

/**
 * The live fold and unfold animation plus Early wake, as one pure state machine. The service feeds it log
 * lines, screen changes and frame ticks; it returns what to draw and which device-state commands to send.
 * Unit-tested by replaying the owner's recorded folds and unfolds.
 *
 * Unfolding: the cover waits invisibly until the inner screen takes over, then opens with the hinge. A short
 * stop pauses it (the glide eases off and nothing moves); a rest of [PauseFinish] finishes it and keeps the inner
 * screen. Folding: the first hinge sample below 180° starts covering the inner screen in step with the hinge.
 * When the phone closes, the cover screen takes over already covered and clears. A rest part-way, as for Flex
 * mode, clears it and leaves the inner screen on. Turning back either way flips the direction.
 */
class MotionSession(
    settings: MotionSettings,
    private val wakeTuning: EarlyWakeTuning = EarlyWakeTuning(),
    private val keepReports: Int = MAX_REPORTS,
) {
    var settings: MotionSettings = settings
        set(value) {
            field = value
            early.enabled = value.earlyWake
            early.delayMs = value.wakeSpeed.delayMs
        }

    val early = EarlyWake(wakeTuning).apply {
        enabled = settings.earlyWake
        delayMs = settings.wakeSpeed.delayMs
    }
    private val track = AngleTrack()
    private val spring = Spring()

    /** What's on the cover screen while both are lit. */
    private val coverSpring = Spring()
    private val openSpring = Spring()
    private val restSpring = Spring()
    private val dimSpring = Spring()

    /** This fold's cover screen came from a handover: it lights up once, with the app already drawn. */
    private var handedOver = false

    /**
     * The hand stopped part-way in a fold seen only through the estimate, which runs on regardless. Until the sensor
     * says something new, that isn't another fold.
     */
    private var stoppedShort = false

    /** A fold is under way without the exact angle, so the motion sensors have something to say. */
    val wantsMotion: Boolean
        get() = estimated && early.guess && (early.waiting || (early.handed && !onCoverShut))

    /** The phone has shut since the handover. */
    private val onCoverShut get() = committed == "CLOSED"
    private var wasLit = false

    /** How fast what's on screen moves, smoothed (progress per second). The spring's own velocity drops to 0
     *  whenever it's held to the hand, so it would flicker. */
    private var shownSpeed = 0f

    /** Goes up whenever [reports] changes, so the service only publishes them then. */
    var reportsVersion = 0
        private set

    var states: Map<String, Int> = emptyMap()
    var phase = VeilPhase.IDLE
        private set
    var motion = Motion.OPENING
        private set
    var look: VeilLook = settings.unfold
        private set

    /** The last committed device state's name. */
    private var committed: String? = null
    private var closedSeen = false

    /** CLOSED was committed mid-gesture: the cover screen is about to take over. */
    private var closing = false
    private var closedAt = 0L

    /** Clearing on the cover screen after the phone closed. */
    private var onCover = false
    private var target = 0f
    private var beganAt = 0L

    /** When the screen being drawn on took over. Content gets [HOLD_MS] to redraw before it's revealed. */
    private var screenAt = -1L
    private var phaseAt = 0L
    private var lastFrameAt = -1L
    private var inner = false

    /** Furthest angle in the current direction: the most open while opening, the most closed while folding. */
    private var extreme = 0

    /** Highest angle since the last fold began, to spot the start of the next fold. */
    private var peak = 0

    /** Where the current fold began: fully revealed there. */
    private var foldTop = FOLD_CLEAR_DEG

    /** The same for a fold that hands over: the angle it began (or turned back) at, and how much was revealed there. */
    private var handTop = FOLD_CLEAR_DEG
    private var handFrom = 1f
    private var rested = false
    private var showVeil = true

    /** The screen was touched: clear quickly. */
    private var touched = false

    private var report: MotionReport? = null
    private var reportCount = 0
    private val _reports = ArrayDeque<MotionReport>()
    val reports: List<MotionReport> get() = _reports.toList()

    /** Is the screen on? Set by the service from PowerManager. */
    var coverAwake = true

    /**
     * False while the animation can't be drawn: app overlays can't show over the lock screen. An opening that began then
     * waits for the unlock ([awaitingUnlock]).
     */
    var veilAllowed = true

    /**
     * An opening began on the lock screen and nothing could be drawn yet. A fingerprint or a face often unlocks the phone
     * a moment after it starts to open, and a PIN takes a little longer, so the animation plays as soon as it's unlocked.
     * The service keeps looking for that.
     */
    val awaitingUnlock get() = phase == VeilPhase.WAITING && !showVeil

    /** False when the phone can't light both screens right now. Set by the service. */
    var bothAllowed = false

    /** False while the always-on cover screen has to step aside: the camera is in use, or the phone isn't charging and
     *  it's set to run only then. Set by the service. */
    var alwaysAllowed = true

    /**
     * The angle is estimated between checkpoints rather than measured. A rest can't be seen before
     * the inner screen is on, and the reveal also has a timed floor so a stalled estimate never leaves it half done.
     */
    var estimated = false
        set(value) {
            field = value
            early.estimated = value
        }

    /** The hinge range this unfold reveals over, fixed when the inner screen is ready ([revealAt]). */
    private var revealFrom = 0f
    private var revealTo = 0f
    private var revealAt = -1L
    private var revealTimed = false

    /** The last screen-state commit while waiting for the inner screen. */
    private var waitFrom = 0L

    /** Called once the feed is connected. [currentState] is the committed state's name. */
    fun start(currentState: String?) {
        committed = currentState
        closedSeen = currentState == "CLOSED"
        inner = currentState == "OPENED" || currentState == "HALF_OPENED"
        peak = 0
        early.start(currentState)
        resetVeil()
    }

    fun onLine(line: String, now: Long, out: MutableList<WakeAction>) {
        HingeLog.parse(line)?.let { onSignal(it, now, out) }
    }

    fun onSignal(signal: HingeSignal, now: Long, out: MutableList<WakeAction>) {
        val before = out.size
        readyBoth()
        when (signal) {
            is HingeSignal.Angle -> onAngle(signal.degrees, now, out)
            is HingeSignal.Commit -> onCommit(signal.name, now, out)
            is HingeSignal.Policy -> early.onPolicy(signal.newState, states["OPENED"], states["CLOSED"], out, states["HALF_OPENED"])
        }
        noteActions(out, before, now)
    }

    /** The overlay's window is on the inner screen ([isInner]) or the cover screen. */
    fun onInner(isInner: Boolean, now: Long) {
        inner = isInner
        if (isInner) {
            val opening = phase == VeilPhase.WAITING ||
                (motion == Motion.OPENING && !onCover && (phase == VeilPhase.FOLLOWING || phase == VeilPhase.CLEARING))
            if (opening && screenAt < 0) {
                screenAt = now
                report = report?.copy(switchMs = now - beganAt, switchDeg = lastDeg())
                if (phase == VeilPhase.WAITING) setPhase(VeilPhase.FOLLOWING, now)
                spring.snap(0f)
                target = 0f
            }
        } else if (!onCover && (phase == VeilPhase.FOLLOWING || phase == VeilPhase.CLEARING)) {
            // The phone closed and the cover screen took over: start it covered, then clear.
            if (!veilAllowed) {
                end("closed onto the lock screen", now)
                return
            }
            onCover = true
            closing = false
            // After a handover the phone waits for the app to draw before it lights the screen, so there's less to hide.
            screenAt = if (handedOver) now - (HOLD_MS - HANDED_HOLD_MS) else now
            val r = report
            report = when {
                r == null -> null
                r.fold -> r.copy(switchMs = now - beganAt, switchDeg = lastDeg(), ending = "cleared on the cover screen")
                else -> r.copy(ending = "back to the cover screen, cleared there")
            }
            spring.snap(0f)
            target = 0f
            setPhase(VeilPhase.CLEARING, now)
        }
    }

    fun onScreen(awake: Boolean, now: Long, out: MutableList<WakeAction>) {
        coverAwake = awake
        if (awake) return
        val before = out.size
        early.onScreenOff(out)
        noteActions(out, before, now)
        if (active()) end("screen turned off", now)
    }

    /** Advance one display frame. Also runs Early wake's timers. */
    fun frame(now: Long, out: MutableList<WakeAction>): VeilFrame {
        val before = out.size
        readyBoth()
        early.tick(now, out)
        checkRest(now, out)
        noteActions(out, before, now)

        val dt = if (lastFrameAt < 0) 0f else ((now - lastFrameAt) / 1000f).coerceIn(0f, 0.05f)
        lastFrameAt = now
        val glided = track.glide(now)
        if (awaitingUnlock && veilAllowed && !waitedTooLong(now)) {
            // Unlocked in time. The window goes up now, and says which screen it's on.
            showVeil = true
            waitFrom = now
            report = report?.copy(unlockMs = now - beganAt)
        }
        val ready = screenAt >= 0 && now - screenAt >= HOLD_MS
        val previous = spring.value
        when (phase) {
            VeilPhase.WAITING -> if (waitedTooLong(now)) {
                // Without the overlay (locked) there's nothing to see the switch with.
                end(if (showVeil) "the inner screen never took over" else "the phone was locked, so only early wake ran", now)
            }
            VeilPhase.FOLLOWING -> when (motion) {
                Motion.OPENING -> {
                    if (ready) {
                        if (revealAt < 0) startReveal(glided, now)
                        var t = revealBetween(glided, revealFrom, revealTo)
                        if (revealTimed) t = max(t, timedReveal(now - revealAt))
                        target = max(target, t)
                    }
                    if (screenAt >= 0 && now - screenAt >= MAX_SHOW_MS) clear("finished on a time limit", now)
                }
                Motion.FOLDING -> {
                    val left = early.untilHand(glided, handTop, now)
                    target = when {
                        closing || early.handed -> 0f
                        left != null -> min(target, handFrom * left * left * (3f - 2f * left))
                        else -> min(target, foldRevealFor(glided, settings.reveal, foldTop))
                    }
                    if (closing && !veilAllowed) end("closed onto the lock screen", now)
                    else if (closing && now - closedAt >= MAX_SWITCH_WAIT_MS) end("closed", now)
                    else if (!closing && now - phaseAt >= MAX_FOLD_MS) clear("cleared on a time limit", now)
                }
            }
            VeilPhase.CLEARING -> {
                target = if (ready) 1f else 0f
                if (screenAt < 0 && waitedTooLong(now)) end("the inner screen never took over", now)
            }
            else -> Unit
        }
        if (phase == VeilPhase.FOLLOWING || phase == VeilPhase.CLEARING) {
            val revealing = phase == VeilPhase.CLEARING || motion == Motion.OPENING
            val omega = when {
                phase != VeilPhase.CLEARING -> settings.feel.omega
                touched -> TOUCH_OMEGA
                handedOver -> HANDED_OMEGA * (0.4f + 0.6f * ((now - screenAt - HOLD_MS) / HANDED_SOFT_MS.toFloat()).coerceIn(0f, 1f))
                else -> {
                    // Ease in, so clearing from fully covered doesn't start with a kick.
                    val since = now - max(phaseAt, if (screenAt < 0) phaseAt else screenAt + HOLD_MS)
                    val ramp = 0.35f + 0.65f * (since / SOFT_START_MS.toFloat()).coerceIn(0f, 1f)
                    max(settings.feel.omega, CLEAR_OMEGA) * ramp
                }
            }
            spring.step(target, omega, dt)
            // Never shimmer against the hand, and never overshoot.
            if (revealing) {
                if (spring.value > target) spring.snap(target)
                if (spring.value < previous) spring.snap(previous)
            } else {
                if (spring.value < target) spring.snap(target)
                if (spring.value > previous) spring.snap(previous)
            }
            spring.value = spring.value.coerceIn(0f, 1f)
            if (revealing && spring.value >= 0.995f && target >= 1f) {
                report = report?.copy(clearMs = now - beganAt, clearDeg = glided.roundToInt())
                end(if (report?.fold == true) "opened again" else "opened past the reveal range", now)
            }
        }
        if (dt > 0f) {
            val moved = abs(spring.value - previous) / dt
            shownSpeed += (moved - shownSpeed) * SPEED_SMOOTHING
        } else if (phase != VeilPhase.FOLLOWING && phase != VeilPhase.CLEARING) {
            shownSpeed = 0f
        }
        lightCover(glided, dt)
        dimForHandover(glided, now, dt)
        val attached = showVeil && phase != VeilPhase.IDLE && phase != VeilPhase.DONE
        val onRightScreen = if (onCover) !inner else inner
        // Nothing to draw yet (a fold that hasn't started covering) stays invisible, so it never catches touches.
        val drawing = (phase == VeilPhase.FOLLOWING || phase == VeilPhase.CLEARING) && (spring.value < 0.999f || dimSpring.value > 0.004f)
        val visible = attached && drawing && onRightScreen
        return VeilFrame(
            attached, visible, spring.value, phase, look,
            holdRotation = attached, motion = motion, speed = shownSpeed,
            coverLit = early.lit && !early.handed, coverLight = coverSpring.value, coverOpen = openSpring.value,
            coverRest = restSpring.value, dim = dimSpring.value,
        )
    }

    /** Both screens need the phone's own state for it, and an unlocked phone, since that's when overlays can draw. */
    private fun readyBoth() {
        early.both = settings.bothScreens && bothAllowed && veilAllowed && states.containsKey(BOTH_STATE)
        early.stay = settings.always.on && alwaysAllowed && bothAllowed && veilAllowed && coverAwake && states.containsKey(BOTH_STATE)
        early.settled = !active()
        early.guess = settings.handover == Handover.EARLY
        early.handAt = if (states.containsKey(COVER_STATE)) settings.handover.deg else -1
    }

    /** The cover screen dims as the phone opens and brightens as it folds, in step with the hinge. */
    private fun lightCover(angle: Float, dt: Float) {
        if (early.lit) {
            // An opening starts from a lit cover screen, a fold from a dark one.
            if (!wasLit) {
                coverSpring.snap(if (early.folding || early.resting) 0f else 1f)
                openSpring.snap(if (early.folding) coverOpenFor(angle) else if (early.resting) 1f else 0f)
                restSpring.snap(if (early.resting) 1f else 0f)
            }
            // Fading out for a fold, it stays what it was.
            val resting = early.resting || (early.finishing && restSpring.value > 0.5f)
            restSpring.step(if (resting) 1f else 0f, REST_OMEGA, dt)
            restSpring.value = restSpring.value.coerceIn(0f, 1f)
            openSpring.step(coverOpenFor(angle), settings.feel.omega, dt)
            openSpring.value = openSpring.value.coerceIn(0f, 1f)
            // Once handed over, the second screen is the inner one, dark and folding out of sight.
            val out = early.finishing || early.handed
            val light = if (out) 0f else if (resting) 1f else coverLightFor(openSpring.value, settings.cover)
            coverSpring.step(light, if (out) COVER_OUT_OMEGA else if (resting) REST_OMEGA else settings.feel.omega, dt)
            coverSpring.value = coverSpring.value.coerceIn(0f, 1f)
        }
        wasLit = early.lit
    }

    /**
     * A handover turns the inner screen off. Fading it to black first makes that part of the animation instead of a cut.
     * The cover screen then comes up out of black.
     */
    private fun dimForHandover(angle: Float, now: Long, dt: Float) {
        val folding = motion == Motion.FOLDING && phase == VeilPhase.FOLLOWING && !onCover
        val out = when {
            !folding -> 0f
            early.handed -> 1f
            early.untilHand(angle, handTop, now) == null -> 0f
            else -> ((DIM_FROM - spring.value) / DIM_FROM).coerceIn(0f, 1f)
        }
        if (phase != VeilPhase.FOLLOWING && phase != VeilPhase.CLEARING) dimSpring.snap(0f) else dimSpring.step(out, DIM_OMEGA, dt)
        dimSpring.value = dimSpring.value.coerceIn(0f, 1f)
    }

    /** The phone is shut, as far as the phone says. */
    val shut get() = committed == "CLOSED"

    /** The phone is open, as far as its screens go: not shut, nor only starting to open. Null until it's known. */
    val opened: Boolean? get() = committed?.let { it != "CLOSED" && it != "TENT" }

    /** The always-on cover screen is up and nothing about it is changing, so no frames are needed for it. */
    val coverSteady get() = early.resting && early.landed && !early.finishing && coverSpring.value > 0.995f && restSpring.value > 0.995f

    /** The cover screen has nothing to show (its window couldn't be added): don't leave it lit and black. */
    fun coverFailed(now: Long, out: MutableList<WakeAction>) {
        val before = out.size
        bothAllowed = false
        early.toInner("nothing to show on the cover screen", now, out)
        noteActions(out, before, now)
    }

    /** Run Early wake's timers between frames, so a request goes out on time rather than on the next frame. */
    fun tickWake(now: Long, out: MutableList<WakeAction>) {
        val before = out.size
        readyBoth()
        early.tick(now, out)
        noteActions(out, before, now)
    }

    /** One line of internal state, for the debug log. */
    fun debugLine(now: Long): String =
        "phase=$phase motion=$motion inner=$inner onCover=$onCover screenAge=${if (screenAt < 0) -1 else now - screenAt}" +
            " last=${lastDeg() ?: -1} lastAge=${if (track.isEmpty) -1 else now - track.lastAt}" +
            " glide=${"%.1f".format(track.glide(now))} target=${"%.3f".format(target)} shown=${"%.3f".format(spring.value)}"

    /** The user touched the screen while the animation was up: get out of the way. */
    fun onTouch(now: Long, out: MutableList<WakeAction>) {
        if (phase != VeilPhase.FOLLOWING && phase != VeilPhase.CLEARING) return
        touched = true
        if (screenAt >= 0) screenAt = min(screenAt, now - HOLD_MS)
        if (phase == VeilPhase.FOLLOWING && !closing) {
            // Lit screens stay with the hinge; a touch only clears what's drawn over the app.
            if (motion == Motion.OPENING && !early.lit) early.hold(now, out)
            clear("cleared because the screen was touched", now)
        }
    }

    /** Frame timing from the overlay, for the report. */
    fun noteFrame(gapMs: Long) {
        val r = report ?: return
        report = r.copy(
            frames = r.frames + 1,
            slowFrames = r.slowFrames + if (gapMs > SLOW_FRAME_MS) 1 else 0,
            worstFrameMs = max(r.worstFrameMs, gapMs),
        )
    }

    fun shutdown(now: Long, out: MutableList<WakeAction>) {
        val before = out.size
        early.shutdown(out)
        noteActions(out, before, now)
        if (active()) end("stopped", now)
    }

    private fun active() = phase != VeilPhase.IDLE && phase != VeilPhase.DONE

    /**
     * While the phone is part open (TENT) a slow hand can take seconds to reach the point where One UI switches
     * screens, so keep waiting; after any other commit the switch should follow within [MAX_WAIT_MS]. A locked phone gets
     * longer, for someone to unlock it.
     */
    private fun waitedTooLong(now: Long) = now - waitFrom >= when {
        awaitingUnlock -> MAX_UNLOCK_WAIT_MS
        committed == "TENT" -> MAX_TENT_WAIT_MS
        else -> MAX_WAIT_MS
    }

    private fun startReveal(angle: Float, now: Long) {
        revealAt = now
        val span = revealSpan(angle, settings.reveal)
        revealFrom = span.start
        revealTo = span.endInclusive
        // After a late unlock the hand may have finished already, so the hinge alone wouldn't carry it to the end.
        revealTimed = (estimated || report?.unlockMs != null) && revealFrom > settings.reveal.fromDeg
    }

    /** Idle enough for a new opening: nothing running, or only the cover screen clearing after a fold. */
    private fun free() = !active() || (onCover && phase == VeilPhase.CLEARING)

    private fun lastDeg(): Int? = if (track.isEmpty) null else track.last

    private fun onAngle(deg: Int, now: Long, out: MutableList<WakeAction>) {
        // Without a commit to go by, a rising angle off the closed phone starts an opening. (A sensor that reports
        // every angle keeps reporting as the hinge settles after CLOSED; those readings fall, so they don't count.)
        if (free() && closedSeen && deg >= FALLBACK_BEGIN_DEG && (track.isEmpty || deg > track.last)) beginOpen(now, coverAwake)
        // The estimate only falls while it runs on, so anything else is the sensor.
        if (stoppedShort && (deg <= NEARLY_SHUT_DEG || (lastDeg() ?: deg) < deg)) stoppedShort = false
        track.add(now, deg)
        peak = max(peak, deg)
        // While the animation is up on the inner screen, turning back folds it over the switch instead of
        // flipping to the cover screen mid-air.
        early.keepOnReversal = settings.foldOn && veilAllowed && showVeil && !onCover &&
            (phase == VeilPhase.FOLLOWING || phase == VeilPhase.CLEARING)
        val handed = early.handed
        early.onAngle(deg, now, out)
        if (handed && !early.handed && early.lit) {
            // Turned back after the app had gone to the cover screen: from here it's an opening like any other.
            beginOpen(now, coverAwake)
            track.add(now, deg)
            peak = deg
            return
        }
        when {
            (!active() || awaitingUnlock) && !closedSeen && canFold() && !stoppedShort && startsFold(deg) -> {
                if (awaitingUnlock) end("the phone was locked, so only early wake ran", now)
                beginFold(deg, now, out)
            }
            phase == VeilPhase.FOLLOWING && motion == Motion.OPENING -> {
                extreme = max(extreme, deg)
                if (extreme - deg >= wakeTuning.reversalDeg) turn(Motion.FOLDING, deg, now, out)
            }
            phase == VeilPhase.CLEARING && motion == Motion.OPENING && !onCover -> {
                // Finishing after a rest, and the hand closes the phone again.
                extreme = max(extreme, deg)
                if (extreme - deg >= wakeTuning.reversalDeg) turn(Motion.FOLDING, deg, now, out)
            }
            phase == VeilPhase.FOLLOWING && motion == Motion.FOLDING && !closing -> {
                extreme = min(extreme, deg)
                if (deg - extreme >= wakeTuning.reversalDeg) turn(Motion.OPENING, deg, now, out)
            }
        }
    }

    /**
     * An estimate jumps about while the phone opens, so it only counts once that has been well open. And part-open, as
     * in Flex mode, a wobble of one reading (11°) isn't a fold that should take the app off the inner screen.
     */
    private fun startsFold(deg: Int): Boolean {
        if (deg > FOLD_START_MAX_DEG) return false
        if (estimated && peak < WELL_OPEN_DEG) return false
        val clear = early.handAt >= 0 && !estimated && peak < PART_OPEN_DEG
        return peak - deg >= if (clear) RESUME_DEG else FOLD_START_DROP_DEG
    }

    private fun canFold() = settings.foldOn && coverAwake && veilAllowed && !early.handed &&
        (committed == "OPENED" || committed == "HALF_OPENED" || (committed == BOTH_STATE && early.lit))

    private fun onCommit(name: String, now: Long, out: MutableList<WakeAction>) {
        committed = name
        if (phase == VeilPhase.WAITING) waitFrom = now
        when (name) {
            "CLOSED" -> {
                closedSeen = true
                peak = 0
                noteShut(now)
                when {
                    phase == VeilPhase.WAITING -> end("closed", now)
                    (phase == VeilPhase.FOLLOWING || phase == VeilPhase.CLEARING) && !onCover -> {
                        // The cover screen takes over in a moment: finish covering, then clear there.
                        motion = Motion.FOLDING
                        closing = true
                        closedAt = now
                        if (phase == VeilPhase.CLEARING) setPhase(VeilPhase.FOLLOWING, now)
                    }
                }
            }
            // From the cover screen One UI commits TENT at the lid switch; from sleep it goes straight to OPENED.
            "TENT" -> if (free() && closedSeen) beginOpen(now, coverAwake)
            // Both screens lit (by Foldate, or by another app such as the camera) isn't an opening.
            "OPENED", "HALF_OPENED" -> if (free() && closedSeen) beginOpen(now, false)
        }
        early.onCommit(name, now, coverAwake, out)
    }

    private fun beginOpen(now: Long, fromCover: Boolean) {
        if (active()) end("opened again", now)
        closedSeen = false
        track.clear()
        peak = 0
        startGesture(Motion.OPENING, settings.unfold, now)
        screenAt = -1
        revealAt = -1
        waitFrom = now
        target = 0f
        spring.snap(0f)
        extreme = 0
        report = MotionReport(number = ++reportCount, fold = false, coverWasAwake = fromCover, beganAt = now)
        setPhase(VeilPhase.WAITING, now)
    }

    private fun beginFold(deg: Int, now: Long, out: MutableList<WakeAction>) {
        startGesture(Motion.FOLDING, settings.foldLook, now)
        early.fold(deg, now, out)
        // Already on the inner screen, with nothing to redraw. Turning back reveals over the usual range.
        screenAt = now - HOLD_MS
        revealAt = now
        revealFrom = settings.reveal.fromDeg
        revealTo = settings.reveal.toDeg
        revealTimed = false
        target = 1f
        spring.snap(1f)
        extreme = deg
        // An estimate only learns of a fold at a checkpoint, so it starts from clear there rather than jumping.
        foldTop = if (estimated) deg.toFloat() else min(peak.toFloat(), FOLD_CLEAR_DEG)
        handTop = foldTop
        handFrom = 1f
        peak = deg
        report = MotionReport(number = ++reportCount, fold = true, coverWasAwake = true, startDeg = deg, beganAt = now)
        setPhase(VeilPhase.FOLLOWING, now)
    }

    private fun startGesture(m: Motion, l: VeilLook, now: Long) {
        motion = m
        look = l
        rested = false
        touched = false
        closing = false
        onCover = false
        handedOver = false
        stoppedShort = false
        beganAt = now
        lastFrameAt = -1
        shownSpeed = 0f
        showVeil = veilAllowed
    }

    private fun turn(to: Motion, deg: Int, now: Long, out: MutableList<WakeAction>) {
        motion = to
        extreme = deg
        if (to == Motion.OPENING) early.unfold()
        if (to == Motion.FOLDING && settings.foldOn) early.fold(deg, now, out)
        if (to == Motion.FOLDING) {
            foldTop = foldTopFor(track.glide(now), spring.value, settings.reveal)
            handTop = track.glide(now)
            handFrom = spring.value
        }
        target = spring.value
        setPhase(VeilPhase.FOLLOWING, now)
    }

    private fun checkRest(now: Long, out: MutableList<WakeAction>) {
        if (rested || track.isEmpty) return
        if (early.waiting && early.stopped && motion == Motion.FOLDING && phase == VeilPhase.FOLLOWING && !closing) {
            // The motion sensors say the hand has stopped, long before the estimate could.
            rested = true
            stoppedShort = true
            early.hold(now, out)
            clear("stopped part-way while folding, so it cleared", now)
            return
        }
        // An estimate only moves at checkpoints before the switch, so quiet there doesn't mean the hand stopped.
        if (estimated && phase == VeilPhase.WAITING) return
        var restMs = max(settings.pause.ms, (track.expectedGapMs() * 1.3f).toLong())
        // An estimate waits at a checkpoint for the next one, which looks like a rest when the hand is just slow.
        if (estimated) restMs = max(restMs, ESTIMATE_REST_MS)
        // Nearly shut while folding: One UI commits CLOSED at the lid switch, up to 1.1 s after the last sample.
        if (motion == Motion.FOLDING && track.last < FOLD_LOW_DEG) restMs = max(restMs, FOLD_LOW_REST_MS)
        if (now - track.lastAt < restMs) return
        when {
            motion == Motion.OPENING && track.last >= wakeTuning.holdMinDeg &&
                (phase == VeilPhase.WAITING || phase == VeilPhase.FOLLOWING || (early.active && !early.held)) -> {
                rested = true
                early.hold(now, out)
                if ((phase == VeilPhase.WAITING && !awaitingUnlock) || phase == VeilPhase.FOLLOWING) {
                    clear("rested at ${track.last}°, so it finished by itself", now)
                }
            }
            motion == Motion.FOLDING && phase == VeilPhase.FOLLOWING && !closing && !early.handed -> {
                rested = true
                // As in Flex mode: the inner screen stays.
                early.hold(now, out)
                clear("rested at ${track.last}° while folding, so it cleared", now)
            }
        }
    }

    private fun clear(why: String, now: Long) {
        if (phase != VeilPhase.WAITING && phase != VeilPhase.FOLLOWING) return
        if (closing) return
        if (motion == Motion.FOLDING) early.unfold()
        report = report?.copy(ending = why)
        setPhase(VeilPhase.CLEARING, now)
    }

    private fun end(why: String, now: Long) {
        val r = report
        if (r != null) {
            _reports.addFirst(if (r.ending == null) r.copy(ending = why) else r)
            while (_reports.size > keepReports) _reports.removeLast()
            report = null
            reportsVersion++
        }
        onCover = false
        closing = false
        setPhase(VeilPhase.DONE, now)
    }

    /** The fold's animation can be over before the phone shuts, so its report may already be filed. */
    private fun noteShut(now: Long) {
        fun MotionReport.shut() = if (fold && shutMs == null && now - beganAt < MAX_FOLD_MS * 2) copy(shutMs = now - beganAt) else this
        report?.let {
            report = it.shut()
            return
        }
        val last = _reports.firstOrNull() ?: return
        val next = last.shut()
        if (next == last) return
        _reports[0] = next
        reportsVersion++
    }

    private fun noteActions(out: List<WakeAction>, from: Int, now: Long) {
        for (i in from until out.size) {
            when (val a = out[i]) {
                WakeAction.Request, WakeAction.RequestBoth -> report = report?.let { r ->
                    val first = r.requestMs == null
                    r.copy(
                        requestMs = if (first) now - beganAt else r.requestMs,
                        requestDeg = if (first) lastDeg() else r.requestDeg,
                        both = r.both || a == WakeAction.RequestBoth,
                    )
                }
                WakeAction.RequestCover -> {
                    handedOver = true
                    report = report?.copy(handDeg = lastDeg(), handMs = now - beganAt, handWhy = early.handedBecause)
                }
                is WakeAction.Release -> {
                    // Shutting lets go too, and the cover screen is the handover's all the same.
                    if (a.reason != "closed") handedOver = false
                    setReleaseReason(a.reason)
                }
            }
        }
    }

    // A release often comes after the animation finished; attach it to the latest unfold's report.
    private fun setReleaseReason(reason: String) {
        val r = report
        if (r != null && !r.fold) {
            report = r.copy(releaseReason = reason)
            return
        }
        val i = _reports.indexOfFirst { !it.fold }
        if (i < 0) return
        val u = _reports[i]
        if (u.releaseReason == null && u.requestMs != null) {
            _reports[i] = u.copy(releaseReason = reason)
            reportsVersion++
        }
    }

    private fun resetVeil() {
        phase = VeilPhase.IDLE
        screenAt = -1
        target = 0f
        spring.snap(0f)
        rested = false
        closing = false
        onCover = false
        showVeil = true
    }

    private fun setPhase(p: VeilPhase, now: Long) {
        phase = p
        phaseAt = now
    }

    companion object {
        /** Hold the cover this long after a screen takes over, so apps can redraw at the new size
         *  (Blurp measured about 0.24 s on the Fold 8). */
        const val HOLD_MS = 240L
        const val MAX_WAIT_MS = 2_500L

        /** Waiting part open (TENT): a slow unfold can take this long to reach One UI's switch at about 92°. */
        const val MAX_TENT_WAIT_MS = 10_000L

        /** Opened onto the lock screen: unlocked within this, the animation still belongs to that opening. */
        const val MAX_UNLOCK_WAIT_MS = 10_000L
        const val MAX_SHOW_MS = 5_000L
        const val MAX_FOLD_MS = 5_000L

        /** After CLOSED, how long to wait for the cover screen before giving up. */
        const val MAX_SWITCH_WAIT_MS = 1_000L
        /** Clearing by itself: quick (about 0.3 s with the soft start), without a kick at the start. */
        const val CLEAR_OMEGA = 28f
        const val TOUCH_OMEGA = 40f
        const val SOFT_START_MS = 160L
        const val FALLBACK_BEGIN_DEG = 8

        /** A fold starts on the first sample at least this far below the highest angle, at or below [FOLD_START_MAX_DEG]. */
        const val FOLD_START_DROP_DEG = 8
        const val FOLD_START_MAX_DEG = 172

        /** From part-open (below [PART_OPEN_DEG]), closing by this much counts as folding. */
        const val RESUME_DEG = 20
        const val PART_OPEN_DEG = 140

        /** One UI has the inner screen on from here, and an estimate this high has passed that commit. */
        const val WELL_OPEN_DEG = 92

        /** At or below this without the exact angle, the sensor has said the phone is nearly shut. */
        const val NEARLY_SHUT_DEG = 12

        /** Below this while folding, a pause is the phone about to shut, not a rest. */
        const val FOLD_LOW_DEG = 35
        const val FOLD_LOW_REST_MS = 3_000L

        /** With an estimated angle: the shortest quiet spell taken as a rest. */
        const val ESTIMATE_REST_MS = 2_500L
        const val SLOW_FRAME_MS = 25L

        /** Share of the new speed taken each frame: smooth, but quick enough to follow a flick. */
        const val SPEED_SMOOTHING = 0.3f

        /** After a handover: how long the app gets on the cover screen, and how quickly it then clears (about 0.25 s). */
        const val HANDED_HOLD_MS = 50L
        const val HANDED_OMEGA = 32f
        const val HANDED_SOFT_MS = 90L

        /** The inner screen starts fading to black when this much is still revealed. */
        const val DIM_FROM = 0.7f
        const val DIM_OMEGA = 34f

        /** The cover screen's fade as the phone comes fully open: done within [EarlyWakeTuning.litFadeMs]. */
        const val COVER_OUT_OMEGA = 34f

        /** The always-on cover screen comes in gently. */
        const val REST_OMEGA = 9f
        const val MAX_REPORTS = 6
    }
}
