// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

/** Tunables, from Duos's measurements and the owner's Fold 8 logs (docs/data). */
data class EarlyWakeTuning(
    /** Wait after `TENT` so a squeeze doesn't light the inner screen. The live value comes from [WakeSpeed]. */
    val delayMs: Long = 50,
    /** Fully open: One UI has long since switched by itself, so letting go changes nothing. */
    val arrivedDeg: Int = 150,
    /** The hand turned back by this much: the user is closing again. */
    val reversalDeg: Int = 15,
    /** Below this angle the inner screen can't be seen, so a rest means a peek or a tent. */
    val holdMinDeg: Int = 25,
    /** How long a rest below [holdMinDeg] lasts before the cover screen gets the phone back. Slow opens on the
     *  owner's phone took up to 1.08 s to move from 5° to 15°, so this must be longer than that. */
    val lowStallMs: Long = 1_300,
    /** Last resort when nothing else has let go and the hinge has gone quiet. */
    val watchdogMs: Long = 4_000,
    /** Both screens lit: this open counts as completely unfolded, and the cover screen fades out. */
    val litArrivedDeg: Int = 165,
    /** How long the cover screen takes to fade before it goes off. */
    val litFadeMs: Long = 180,
    /** Both screens asked for, and still nothing: the phone won't do it right now (heat, battery saver). */
    val litLandMs: Long = 400,
    /** Without the exact angle, a fold hands over when the estimate gets to this angle, if the hand is still moving. */
    val guessDeg: Int = 90,
    /** The estimate can be well off, so the handover is never sooner or later than this after the fold was noticed. */
    val guessMinMs: Long = 120,
    val guessMaxMs: Long = 350,
    /** A brisk fold hands over from here on, however little time has passed. */
    val quickMinMs: Long = 60,
    /** Moving means the sensors saw it within this long. */
    val movingMs: Long = 90,
    /** Still for this long: the hand has stopped part-way, as for Flex mode, so this fold doesn't guess any more. */
    val stoppedMs: Long = 450,
    /** Handed over on the estimate, and then still for this long without being shut: give the inner screen back. */
    val guessBackMs: Long = 800,
    /** The phone took the always-on cover screen away: try again after this, then twice as long each time. */
    val stayRetryMs: Long = 20_000,
    val stayRetryMaxMs: Long = 600_000,
)

/**
 * The state that lights both screens and keeps the main one inside. The cover screen becomes a second display that
 * Foldate draws on. Going between this and `OPENED` only turns the cover screen on or off: the inner screen doesn't
 * blink.
 */
const val BOTH_STATE = "CONCURRENT_INNER_DEFAULT"

/**
 * Both screens lit with the main one on the cover. Moving the main screen between panels turns both off for about
 * 0.2-0.6 s on the Fold 8, whoever asks for it. Left to One UI that happens once the phone is shut, in plain view. So
 * a fold asks for this state part-way, straight from the inner screen, while the cover screen is still dark. That
 * way the cover screen comes on once, with the app on it, and going from here to `CLOSED` doesn't blink. (Lighting it
 * first with [BOTH_STATE] meant it went off again for the move.)
 */
const val COVER_STATE = "CONCURRENT_OUTER_DEFAULT"

sealed interface WakeAction {
    /** Ask for the `OPENED` state now. */
    data object Request : WakeAction

    /** Ask for [BOTH_STATE] now: both screens lit, the main one inside. */
    data object RequestBoth : WakeAction

    /** Ask for [COVER_STATE] now: both screens stay lit, and the main one moves to the cover. */
    data object RequestCover : WakeAction

    /** Cancel the request (`cmd device_state state reset`). */
    data class Release(val reason: String) : WakeAction
}

/**
 * Early wake: asks for the inner screen as soon as an opening starts, instead of at about 90° where One UI
 * switches by itself. Pure logic: the caller feeds events and carries out the actions.
 *
 * Rules (from Duos's EarlyLightPlanner, MIT, and the owner's logs):
 * - Armed only after the phone has been seen CLOSED, and only while the cover screen is on (from sleep, One UI
 *   already switches at the lid switch).
 * - One request per opening. Never re-armed by One UI committing `TENT` again after a release.
 * - Always lets go: when One UI catches up, when fully open, when the hand reverses, when closed, when the
 *   screen goes off, after a low stall, on a watchdog, and on shutdown.
 * - [hold] keeps the request when the user deliberately rests the phone part-open, so the screen doesn't flip
 *   back to the cover. It still lets go on reversal, close, screen off, full open, or One UI catching up.
 * - [keepOnReversal] keeps it through a reversal while the fold animation covers the closing instead.
 *
 * With [both] it asks for both screens instead, and for folds too ([fold]). Then it keeps them lit past One UI
 * catching up, until the phone is completely open or shut. If the hand rests on the way, or the phone refuses or
 * takes the second screen away, only the cover screen goes dark and the inner one stays ([toInner]).
 *
 * With [stay] the cover screen doesn't go off when the phone is open: it rests there ([resting]), showing what the user
 * chose, and comes on by itself whenever the phone is open and nothing else is going on.
 *
 * A fold with a [handAt] angle waits ([waiting]) and hands the phone over to the cover screen there ([handed]). If the
 * hand then turns back, it asks for the inner screen again. Without the exact angle it goes by the estimate and by
 * whether the phone is still moving ([stillFor]), or at the latest by the public sensor's 0.
 */
class EarlyWake(private val t: EarlyWakeTuning = EarlyWakeTuning()) {
    var enabled = true

    /**
     * The angle is estimated (no-setup mode), so only a measured "fully open" counts: the public sensor's 180.
     * The estimate can run ahead of the hand, and letting go early would hand the phone back to the cover screen.
     */
    var estimated = false

    /** Wait after the lid switch before asking. 0 asks in the same step as the lid switch. */
    var delayMs = t.delayMs
    var armed = false
        private set
    var active = false
        private set
    var held = false
        private set
    val pending get() = pendingAt >= 0

    /**
     * Keep the cover screen on for as long as the phone is open, for what the user chose to show there. The session
     * says when that's wanted and possible.
     */
    var stay = false

    /** It's on for that. Nothing is under way and nothing times out: it lasts until a fold, or until [stay] ends. */
    var resting = false
        private set

    /** No opening or fold is being animated, so the cover screen may come on for [stay]. */
    var settled = true

    /** After the phone took the cover screen away, it isn't asked for again before this. */
    var stayAfter = 0L
        private set
    private var stayWait = t.stayRetryMs

    /** The always-on cover screen could come on right now. */
    fun wantsRest(now: Long) = stay && !active && !pending && !waiting && baseInner && now >= stayAfter

    /** Ask for both screens rather than just the inner one. Looked at when asking. */
    var both = false

    /** The request in force is for both screens. */
    var lit = false
        private set

    /** Both screens are lit for a fold. */
    var folding = false
        private set

    /** A fold hands over to the cover screen at this angle. Negative leaves it to One UI, once the phone is shut. */
    var handAt = -1

    /** Without the exact angle, hand over on the estimate, rather than only when the phone is nearly shut. */
    var guess = false

    /** How long the phone has been still, in ms, or negative when that isn't known. */
    var stillFor: (Long) -> Long = { -1 }

    /** A fold is under way that will hand over. Nothing is asked for until then. */
    var waiting = false
        private set

    /** The hand stopped part-way in this fold, so only a measured angle hands over from here. */
    var stopped = false
        private set
    private var waitSince = 0L

    /** The main screen has been sent to the cover for the rest of this fold. */
    var handed = false
        private set

    /** How sure the motion sensors are that the phone has really closed some way since the fold was noticed; 1 is enough. */
    var closedBy: () -> Float = { 1f }

    /** They say the hand is folding briskly, so it won't stop half-way. */
    var quick: (Long) -> Boolean = { false }

    /** What made the last handover happen when it did, for the report. */
    var handedBecause = ""
        private set

    /** Completely open: the cover screen is fading out. */
    val finishing get() = lit && finishAt >= 0

    /** When a pending request goes out. */
    val pendingAtMs get() = pendingAt

    /**
     * Keep the inner screen when the hand turns back, until the phone shuts (as One UI does once it has
     * switched). Set while the fold animation can cover the switch; otherwise turning back gives the cover back.
     */
    var keepOnReversal = false

    private var pendingAt = -1L
    private var activeAt = 0L
    private var angle = 0
    private var angleAt = 0L
    private var maxSinceRequest = 0
    private var lowSinceRequest = 0
    private var finishAt = -1L

    /** The phone has confirmed both screens. */
    var landed = false
        private set

    private var handedAt = 0L

    /** One UI's own state has the inner screen on, so letting go leaves it on. */
    private var baseInner = false

    fun start(currentState: String?) {
        armed = currentState == "CLOSED"
        active = false
        held = false
        pendingAt = -1
        baseInner = currentState == "OPENED" || currentState == "HALF_OPENED"
        waiting = false
        forgetRefusals()
        unlit()
    }

    fun onCommit(name: String, now: Long, coverAwake: Boolean, out: MutableList<WakeAction>) {
        when (name) {
            "CLOSED" -> {
                armed = true
                pendingAt = -1
                // The next opening measures its own reversal from here, not from the last angle while closing.
                angle = 0
                baseInner = false
                waiting = false
                forgetRefusals()
                release("closed", out)
            }
            BOTH_STATE -> if (lit && !handed) landed = true
            // Not ours: another app, such as the camera, has the screens now.
            COVER_STATE -> if (handed) landed = true else if (resting && landed) takenAway(now, out)
            "TENT" -> when {
                // One UI took the second screen away.
                resting && landed -> takenAway(now, out)
                lit && landed -> toInner("One UI ended it", now, out)
                enabled && armed && coverAwake && !active -> {
                    armed = false
                    pendingAt = now + delayMs
                    if (delayMs <= 0) tick(now, out)
                }
            }
            "OPENED", "HALF_OPENED" -> when {
                resting && landed -> takenAway(now, out)
                lit && landed -> toInner("One UI ended it", now, out)
                // Not from a request of ours, so it's the hinge's own state.
                !active -> baseInner = true
            }
        }
    }

    private fun forgetRefusals() {
        stayAfter = 0
        stayWait = t.stayRetryMs
    }

    /** The phone or another app ended the always-on cover screen: leave it be for a while. */
    private fun takenAway(now: Long, out: MutableList<WakeAction>, why: String = "One UI ended it") {
        stayAfter = now + stayWait
        stayWait = minOf(stayWait * 2, t.stayRetryMaxMs)
        toInner(why, now, out)
    }

    /** Lit already, and now for as long as the phone is open. */
    private fun rest() {
        resting = true
        folding = false
        finishAt = -1
    }

    /** The phone started folding: hand over part-way ([handAt]), or else light the cover screen too. */
    fun fold(deg: Int, now: Long, out: MutableList<WakeAction>) {
        if (handed) return
        // Without a handover there's nothing better to show than what's there, until the phone is shut.
        if (resting && !(both && handAt >= 0)) return
        val wasResting = resting
        resting = false
        if (both && handAt >= 0 && !pending) {
            if (!active) baseInner = true
            angle = deg
            angleAt = now
            if (!waiting) {
                waiting = true
                stopped = false
                waitSince = now
            }
            // Still lit from the opening: the cover screen goes dark first, so that it comes on once, with the app.
            // What the user put there fades out rather than being cut off.
            if (lit && !due(now)) {
                if (wasResting) finishAt = now + t.litFadeMs else toInner("folding", now, out)
            }
            return
        }
        if (lit) {
            folding = true
            finishAt = -1
            lowSinceRequest = deg
            return
        }
        if (!both || pending) return
        if (!active) baseInner = true
        angle = deg
        angleAt = now
        folding = true
        ask(now, out, forBoth = true)
    }

    private fun ask(now: Long, out: MutableList<WakeAction>, forBoth: Boolean) {
        active = true
        held = false
        activeAt = now
        maxSinceRequest = angle
        lowSinceRequest = angle
        lit = forBoth
        landed = false
        finishAt = -1
        out += if (forBoth) WakeAction.RequestBoth else WakeAction.Request
    }

    /** Just the cover screen goes dark: hand over to One UI if it has the inner screen on, else ask for that. */
    fun toInner(reason: String, now: Long, out: MutableList<WakeAction>) {
        if (!lit) return
        if (baseInner) {
            release(reason, out)
            return
        }
        val wasFolding = folding
        unlit()
        activeAt = now
        // One UI keeps the inner screen on for the rest of a fold, so this does too.
        held = wasFolding
        out += WakeAction.Request
    }

    private fun unlit() {
        resting = false
        lit = false
        landed = false
        folding = false
        finishAt = -1
        handed = false
    }

    /**
     * Whether a waiting fold hands over now. An estimate runs on when the hand stops, as for Flex mode, and a small fold
     * is noticed like any other. Either would take the app away from someone still looking at it. So the phone also has
     * to be moving, and to have really closed some way.
     */
    private fun due(now: Long): Boolean {
        val why = when {
            !estimated -> if (angle <= handAt) "at the chosen angle" else null
            angle <= ESTIMATED_HAND_DEG -> if (guess) "only nearly shut: ${doubt(now)}" else "nearly shut"
            !guess || stopped -> null
            now - waitSince >= t.quickMinMs && quick(now) -> "a quick fold"
            !guessedFar(now) || stillFor(now) !in 0..t.movingMs || closedBy() < 1f -> null
            else -> "half-way"
        } ?: return false
        handedBecause = why
        return true
    }

    /** The estimate is far enough down, or it has been long enough that it should be. */
    private fun guessedFar(now: Long): Boolean {
        val since = now - waitSince
        return since >= t.guessMinMs && (angle <= t.guessDeg || since >= t.guessMaxMs)
    }

    /** Why a fold that went all the way wasn't trusted sooner. */
    private fun doubt(now: Long): String = when {
        stillFor(now) < 0 -> "no motion sensors"
        stopped -> "the hand seemed to stop"
        closedBy() < 1f -> "too little movement seen (${(closedBy() * 100).toInt()}%)"
        else -> "it came too soon"
    }

    /**
     * How much of the inner screen is left before the handover, 1 to 0, so that it's dark by then and its going off
     * can't be seen. It gets to 0 a little early, since what's drawn trails it. [top] is where the fold began. Null
     * when no handover is coming, or it can't be told when.
     */
    fun untilHand(at: Float, top: Float, now: Long): Float? {
        if (!waiting) return null
        if (!estimated) return leftOver(at, handAt, top)
        if (!guess || stopped || stillFor(now) < 0) return null
        val byTime = 1f - (now - waitSince) / (t.guessMaxMs - DARK_EARLY_MS).toFloat()
        val byEstimate = minOf(leftOver(at, t.guessDeg, top), byTime)
        // Never darker than the hand has really closed it: a small fold leaves the inner screen as it was.
        return maxOf(byEstimate, 1f - closedBy()).coerceIn(0f, 1f)
    }

    private fun leftOver(at: Float, hand: Int, top: Float): Float {
        val dark = minOf(hand + DARK_EARLY_DEG, (hand + top) / 2)
        return ((at - dark) / (top - dark).coerceAtLeast(1f)).coerceIn(0f, 1f)
    }

    private fun hand(now: Long, out: MutableList<WakeAction>) {
        waiting = false
        active = true
        held = false
        activeAt = now
        maxSinceRequest = angle
        lowSinceRequest = angle
        unlit()
        lit = true
        folding = true
        handed = true
        handedAt = now
        out += WakeAction.RequestCover
    }

    /** This fold won't hand over after all: the hand turned back, or the animation gave up on it. */
    fun unfold() {
        // The always-on cover screen had started to fade out for it.
        if (waiting && lit && stay) rest()
        waiting = false
    }

    /** The hand turned back after the handover: the inner screen again, as for an opening. */
    private fun takeBack(now: Long, out: MutableList<WakeAction>) {
        unlit()
        ask(now, out, forBoth = true)
    }

    fun onPolicy(newState: Int, openedId: Int?, closedId: Int?, out: MutableList<WakeAction>, halfId: Int? = null) {
        // One UI puts the inner screen on in both, so letting go changes nothing on screen.
        val inner = (openedId != null && newState == openedId) || (halfId != null && newState == halfId)
        // -1 is undecided.
        if (newState >= 0) baseInner = inner
        if (inner && !lit) release("One UI caught up", out)
        if (closedId != null && newState == closedId) {
            pendingAt = -1
            waiting = false
            release("closed", out)
        }
    }

    fun onAngle(deg: Int, now: Long, out: MutableList<WakeAction>) {
        angle = deg
        angleAt = now
        if (waiting && due(now)) {
            hand(now, out)
            return
        }
        if (!active || resting || (waiting && lit)) return
        maxSinceRequest = maxOf(maxSinceRequest, deg)
        lowSinceRequest = minOf(lowSinceRequest, deg)
        if (handed) {
            if (deg - lowSinceRequest >= t.reversalDeg) takeBack(now, out)
            return
        }
        if (lit) {
            // A fold starts near fully open, so there it has to have come back up.
            val open = deg >= (if (estimated) ESTIMATED_ARRIVED_DEG else t.litArrivedDeg) &&
                (!folding || deg - lowSinceRequest >= LIT_REOPEN_DEG)
            when {
                open -> if (stay) rest() else if (finishAt < 0) finishAt = now + t.litFadeMs
                finishAt >= 0 -> finishAt = -1
                !folding && !baseInner && !keepOnReversal && maxSinceRequest - deg >= t.reversalDeg -> release("closing again", out)
            }
            return
        }
        when {
            deg >= (if (estimated) ESTIMATED_ARRIVED_DEG else t.arrivedDeg) -> release("fully open", out)
            maxSinceRequest - deg >= t.reversalDeg -> if (!keepOnReversal) release("closing again", out)
        }
    }

    fun onScreenOff(out: MutableList<WakeAction>) {
        pendingAt = -1
        waiting = false
        release("screen off", out)
    }

    /** The user rested the hinge part-open: keep the inner screen, and only that one. */
    fun hold(now: Long, out: MutableList<WakeAction>) {
        waiting = false
        // Part-open, as in Flex mode, the back of the phone can still be seen.
        if (lit && !handed && stay && baseInner) {
            rest()
            return
        }
        toInner("rested", now, out)
        if (active) held = true
    }

    fun tick(now: Long, out: MutableList<WakeAction>) {
        if (pendingAt in 0..now) {
            pendingAt = -1
            ask(now, out, forBoth = both)
        }
        if (waiting) {
            if (estimated && stillFor(now) >= t.stoppedMs) stopped = true
            if (due(now)) hand(now, out)
        }
        if (settled && wantsRest(now)) {
            ask(now, out, forBoth = true)
            resting = true
            return
        }
        if (!active || held) return
        if (resting) {
            when {
                !stay && finishAt < 0 -> finishAt = now + t.litFadeMs
                stay -> finishAt = -1
                now >= finishAt -> release("not wanted any more", out)
            }
            if (resting && !landed && now - activeAt >= t.litLandMs) takenAway(now, out, "both screens refused")
            return
        }
        val quiet = now - maxOf(activeAt, angleAt)
        if (handed) {
            val still = stillFor(now)
            when {
                // Still on the inner screen: One UI switches once the phone is shut, as without this.
                !landed && now - handedAt >= t.litLandMs -> release("the cover screen was refused", out)
                // On the estimate, and the sensor never said the phone was nearly shut: the hand stopped part-way.
                estimated && angle > ESTIMATED_HAND_DEG && still >= t.guessBackMs -> release("stopped part-way", out)
                // A slow hand can take this long without another reading; only stillness means it stopped.
                estimated && still in 0..t.stoppedMs && now - handedAt < t.watchdogMs * 3 -> Unit
                quiet >= t.watchdogMs -> release("stopped nearly shut", out)
            }
            return
        }
        when {
            lit && finishAt in 0..now -> release(if (waiting) "folding" else "fully open", out)
            lit && !landed && now - activeAt >= t.litLandMs -> toInner("both screens refused", now, out)
            angle < t.holdMinDeg && quiet >= t.lowStallMs && !folding -> release("rested at $angle°", out)
            quiet >= t.watchdogMs -> if (lit) toInner("watchdog", now, out) else release("watchdog", out)
        }
    }

    fun shutdown(out: MutableList<WakeAction>) {
        pendingAt = -1
        waiting = false
        release("stopped", out)
    }

    private companion object {
        /** Only the public sensor's 180 (read at about 170°) puts the estimate this high. */
        const val ESTIMATED_ARRIVED_DEG = 179

        /** Only the public sensor's 0 (read at 3-20°) puts a folding estimate this low. */
        const val ESTIMATED_HAND_DEG = 12

        /** The inner screen is dark this far before the handover. */
        const val DARK_EARLY_DEG = 15f
        const val DARK_EARLY_MS = 120L

        /** A fold that turned back this far, and is nearly flat, is open again. */
        const val LIT_REOPEN_DEG = 5
    }

    private fun release(reason: String, out: MutableList<WakeAction>) {
        if (!active) return
        active = false
        held = false
        unlit()
        out += WakeAction.Release(reason)
    }
}
