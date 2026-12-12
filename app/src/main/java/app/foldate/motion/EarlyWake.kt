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
)

sealed interface WakeAction {
    /** Ask for the `OPENED` state now. */
    data object Request : WakeAction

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

    fun start(currentState: String?) {
        armed = currentState == "CLOSED"
        active = false
        held = false
        pendingAt = -1
    }

    fun onCommit(name: String, now: Long, coverAwake: Boolean, out: MutableList<WakeAction>) {
        when (name) {
            "CLOSED" -> {
                armed = true
                pendingAt = -1
                // The next opening measures its own reversal from here, not from the last angle while closing.
                angle = 0
                release("closed", out)
            }
            "TENT" -> if (enabled && armed && coverAwake && !active) {
                armed = false
                pendingAt = now + delayMs
                if (delayMs <= 0) tick(now, out)
            }
        }
    }

    fun onPolicy(newState: Int, openedId: Int?, closedId: Int?, out: MutableList<WakeAction>, halfId: Int? = null) {
        // One UI puts the inner screen on in both, so letting go changes nothing on screen.
        if ((openedId != null && newState == openedId) || (halfId != null && newState == halfId)) {
            release("One UI caught up", out)
        }
        if (closedId != null && newState == closedId) {
            pendingAt = -1
            release("closed", out)
        }
    }

    fun onAngle(deg: Int, now: Long, out: MutableList<WakeAction>) {
        angle = deg
        angleAt = now
        if (!active) return
        maxSinceRequest = maxOf(maxSinceRequest, deg)
        when {
            deg >= (if (estimated) ESTIMATED_ARRIVED_DEG else t.arrivedDeg) -> release("fully open", out)
            maxSinceRequest - deg >= t.reversalDeg -> if (!keepOnReversal) release("closing again", out)
        }
    }

    fun onScreenOff(out: MutableList<WakeAction>) {
        pendingAt = -1
        release("screen off", out)
    }

    /** The user rested the hinge part-open: keep the inner screen. */
    fun hold() {
        if (active) held = true
    }

    fun tick(now: Long, out: MutableList<WakeAction>) {
        if (pendingAt in 0..now) {
            pendingAt = -1
            active = true
            held = false
            activeAt = now
            maxSinceRequest = angle
            out += WakeAction.Request
        }
        if (!active || held) return
        val quiet = now - maxOf(activeAt, angleAt)
        when {
            angle < t.holdMinDeg && quiet >= t.lowStallMs -> release("rested at $angle°", out)
            quiet >= t.watchdogMs -> release("watchdog", out)
        }
    }

    fun shutdown(out: MutableList<WakeAction>) {
        pendingAt = -1
        release("stopped", out)
    }

    private companion object {
        /** Only the public sensor's 180 (read at about 170°) puts the estimate this high. */
        const val ESTIMATED_ARRIVED_DEG = 179
    }

    private fun release(reason: String, out: MutableList<WakeAction>) {
        if (!active) return
        active = false
        held = false
        out += WakeAction.Release(reason)
    }
}
