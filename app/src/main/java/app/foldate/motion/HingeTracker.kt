// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import kotlin.math.max
import kotlin.math.min

/**
 * The hinge angle for no-setup mode. Plain apps only get checkpoints: screen-state commits (TENT as the phone
 * starts to open, OPENED at about 92°, CLOSED at about 5°) and the public hinge sensor, which reports 0, 90 or 180
 * and does it late (90 at about 60° opening and 125° folding; 180 at about 170°). Between checkpoints the angle
 * moves at the user's own pace: the time from TENT to OPENED gives the opening speed, and a fold goes at the speed
 * of the last unfold (in the Lab recording the two matched closely).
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
    private var pace = DEFAULT_PACE
    private var lastTick = -1L

    /** Whether the angle is still moving, so the caller keeps ticking. */
    val moving: Boolean get() = (velocity > 0f && angle < high) || (velocity < 0f && angle > low)

    /** The state when the feed starts: no movement, just a resting angle. */
    fun startAt(name: String?, now: Long) {
        state = name
        tentAt = -1
        when (name) {
            "CLOSED" -> set(0f, 0f, 0f, 180f, now)
            "TENT" -> set(OPENING_DEG, 0f, 0f, 180f, now)
            else -> set(180f, 0f, 0f, 180f, now)
        }
    }

    fun onCommit(name: String, now: Long) {
        val before = state
        state = name
        when (name) {
            "CLOSED" -> set(CLOSED_DEG, 0f, 0f, 180f, now)
            "TENT" -> {
                tentAt = now
                set(OPENING_DEG, 0f, OPENING_DEG, LID_DEG, now)
            }
            "OPENED", "HALF_OPENED" -> if (before == null || before == "CLOSED" || before == "TENT") {
                if (tentAt >= 0 && now - tentAt < PACE_WINDOW_MS) {
                    pace = ((LID_DEG - OPENING_DEG) / max(MIN_GAP_MS, (now - tentAt).toFloat())).coerceIn(MIN_PACE, MAX_PACE)
                }
                tentAt = -1
                set(max(angle, LID_DEG), pace, LID_DEG, OPEN_CAP_DEG, now)
            }
        }
    }

    /** The public hinge sensor: 0, 90 or 180 on the Fold 8. */
    fun onHinge(value: Float, now: Long) {
        val open = state == "OPENED" || state == "HALF_OPENED"
        when {
            value >= 179f -> set(180f, 0f, 0f, 180f, now)
            value <= 1f -> if (state != "CLOSED") set(min(angle, NEAR_SHUT_DEG), -pace, SHUT_FLOOR_DEG, NEAR_SHUT_DEG, now)
            state == "TENT" -> set(max(angle, HINGE90_OPENING_DEG), 0f, OPENING_DEG, LID_DEG, now)
            // Fully open (or resting) and the sensor drops to 90: a fold is under way, at about 125°.
            open && (velocity <= 0f || angle >= 150f) ->
                set(min(angle, HINGE90_FOLDING_DEG), -pace, FOLD_FLOOR_DEG, HINGE90_FOLDING_DEG, now)
        }
    }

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
