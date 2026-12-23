// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The hinge angle, as far as an app can tell. On Samsung phones apps only get checkpoints: screen-state commits (TENT as the phone
 * starts to open from the cover screen, OPENED at about 92°, CLOSED at about 5°; from sleep One UI commits OPENED
 * straight away, at about 5°) and the public hinge sensor, which reports 0, 90 or 180 and does it late (90 at about
 * 60° opening and 125° folding; 180 at about 170°). Which way a 90 means depends on the reading before it: from 0
 * the phone is opening, from 180 it's folding. Between checkpoints the angle moves at the user's own pace: the time
 * between two opening checkpoints gives the opening speed, and a fold goes at the speed of the last unfold (in the
 * Lab recording the two matched closely).
 *
 * Measured against the real angle on a Fold 8 (13 unfolds, 13 folds): median error 9° while the inner screen is on,
 * both ways. Pausing partway makes it run ahead until the next checkpoint. The motion sensors didn't help: the
 * magnetometer is off by 41° (median) past 90°, and the gyro sees anywhere from 2% to 100% of the hinge's movement,
 * depending on which half the hand moves.
 */
class HingeTracker {
    var angle = 0f
        private set
    private var velocity = 0f
    private var low = 0f
    private var high = 180f
    private var state: String? = null
    private var tentAt = -1L

    /** Opening from sleep: when One UI committed OPENED, at about 5°. */
    private var wokeAt = -1L

    /** The sensor's last reading; null until its first one, which is where the hinge is, not a movement. */
    private var hinge: Float? = null

    /** This phone's sensor reports every angle (the Pixel Fold and the emulator do), not just 0, 90 and 180. */
    var continuous = false
        private set
    private var pace = DEFAULT_PACE
    private var lastTick = -1L

    /** Whether the angle is still moving, so the caller keeps ticking. */
    val moving: Boolean get() = (velocity > 0f && angle < high) || (velocity < 0f && angle > low)

    /** The state when the feed starts: no movement, just a resting angle. */
    fun startAt(name: String?, now: Long) {
        state = name
        tentAt = -1
        wokeAt = -1
        hinge = null
        when (name) {
            "CLOSED" -> set(0f, 0f, 0f, 180f, now)
            "TENT" -> set(OPENING_DEG, 0f, 0f, 180f, now)
            else -> set(180f, 0f, 0f, 180f, now)
        }
    }

    fun onCommit(name: String, now: Long) {
        val before = state
        state = name
        // A sensor that reports every angle is the angle; commits only say which screen is on.
        if (continuous) return
        when (name) {
            "CLOSED" -> set(CLOSED_DEG, 0f, 0f, 180f, now)
            "TENT" -> {
                tentAt = now
                // The phone has started to open: move at the user's usual pace, but no further than the sensor's 90
                // can confirm. (With Early wake the inner screen is already on here.)
                set(OPENING_DEG, pace, OPENING_DEG, TENT_RAMP_DEG, now)
            }
            "OPENED", "HALF_OPENED" -> when (before) {
                "TENT" -> {
                    if (tentAt >= 0 && now - tentAt < PACE_WINDOW_MS) pace = paceOver(LID_DEG - OPENING_DEG, now - tentAt)
                    tentAt = -1
                    set(max(angle, LID_DEG), pace, LID_DEG, OPEN_CAP_DEG, now)
                }
                // From sleep: the hinge has only just started. Head for the sensor's 90 at the last pace, no further.
                null, "CLOSED" -> {
                    wokeAt = now
                    set(OPENING_DEG, pace, OPENING_DEG, HINGE90_OPENING_DEG, now)
                }
            }
        }
    }

    /** The public hinge sensor: 0, 90 or 180 on the Fold 8. */
    fun onHinge(value: Float, now: Long) {
        val before = hinge
        hinge = value
        if (!continuous && abs(value - (value / 90f).roundToInt() * 90f) > 0.5f) continuous = true
        if (continuous) {
            set(value.coerceIn(0f, 180f), 0f, 0f, 180f, now)
            return
        }
        if (before == null) {
            // Its first reading says where the hinge is. Only make the angle agree with it; nothing is moving.
            when {
                value >= 179f -> if (state == "OPENED" || state == "HALF_OPENED") set(180f, 0f, 0f, 180f, now)
                value > 1f -> if (angle > PART_OPEN_DEG) set(PART_OPEN_DEG, 0f, 0f, 180f, now)
            }
            return
        }
        if (value == before) return
        when {
            value >= 179f -> set(180f, 0f, 0f, 180f, now)
            value <= 1f -> if (state != "CLOSED") set(min(angle, NEAR_SHUT_DEG), -pace, SHUT_FLOOR_DEG, NEAR_SHUT_DEG, now)
            // From 180 to 90: a fold is under way, at about 125°.
            before >= 179f -> set(min(angle, HINGE90_FOLDING_DEG), -pace, FOLD_FLOOR_DEG, HINGE90_FOLDING_DEG, now)
            // From 0 to 90: opening, at about 60°. The time since TENT gives this opening's pace.
            state == "TENT" -> {
                val p = if (tentAt >= 0 && now - tentAt < PACE_WINDOW_MS) {
                    paceOver(HINGE90_OPENING_DEG - OPENING_DEG, now - tentAt)
                } else {
                    pace
                }
                set(max(angle, HINGE90_OPENING_DEG), p, OPENING_DEG, LID_DEG, now)
            }
            else -> {
                // Opening from sleep: the time since OPENED (about 5°) gives this opening's pace.
                if (wokeAt >= 0 && now - wokeAt < PACE_WINDOW_MS) pace = paceOver(HINGE90_OPENING_DEG - WOKE_DEG, now - wokeAt)
                wokeAt = -1
                set(max(angle, HINGE90_OPENING_DEG), pace, HINGE90_OPENING_DEG, OPEN_CAP_DEG, now)
            }
        }
    }

    private fun paceOver(degrees: Float, ms: Long) = (degrees / max(MIN_GAP_MS, ms.toFloat())).coerceIn(MIN_PACE, MAX_PACE)

    /** Moves the angle on to [now]. Returns whether it's still moving. */
    fun tick(now: Long): Boolean {
        if (lastTick >= 0 && velocity != 0f) angle = (angle + velocity * (now - lastTick)).coerceIn(low, high)
        lastTick = now
        return moving
    }

    private fun set(a: Float, v: Float, lo: Float, hi: Float, now: Long) {
        low = lo
        high = hi
        angle = a
        velocity = v
        lastTick = now
    }

    companion object {
        const val CLOSED_DEG = 3f
        const val OPENING_DEG = 12f
        const val LID_DEG = 92f
        const val OPEN_CAP_DEG = 172f
        const val HINGE90_OPENING_DEG = 60f

        /** After TENT, how far the angle moves before the sensor's 90 confirms the opening. */
        const val TENT_RAMP_DEG = 50f
        const val WOKE_DEG = 5f

        /** Where a hinge first seen at the sensor's 90 is taken to be: part open, short of fully open. */
        const val PART_OPEN_DEG = 150f
        const val HINGE90_FOLDING_DEG = 125f
        const val FOLD_FLOOR_DEG = 15f
        const val NEAR_SHUT_DEG = 12f
        const val SHUT_FLOOR_DEG = 5f

        /** Degrees per millisecond: 80° in 0.8 s, a typical unfold. */
        const val DEFAULT_PACE = 0.1f
        const val MIN_PACE = 0.02f
        const val MAX_PACE = 0.5f
        const val MIN_GAP_MS = 150f
        const val PACE_WINDOW_MS = 8_000L
    }
}
