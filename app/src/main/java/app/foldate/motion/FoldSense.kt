// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Is the hand still folding, or has it stopped part-way? The public hinge sensor doesn't show the angle between 125° and about 12°,
 * and an estimate runs on when the hand stops. The phone's own motion says which it is:
 * - the gyroscope, when the half with the phone's main board turns;
 * - the magnetometer, when that half is held still and the other half's magnets move past it. Turning the whole phone
 *   in the earth's field changes its reading too, but too slowly to count ([PULLING]) until the gyroscope sees it anyway.
 *
 * Neither gives an angle on the Fold 8. But a half that has turned 20° since the fold was noticed has closed the hinge
 * by about that much at least ([closed]), and one that turns quickly will carry on ([quick]). That's enough to tell a
 * real fold from a small one. Pure logic, fed by [FoldSense].
 */
class FoldMotion {
    private var gyroSeen = false

    /** The magnetometer's reading at the start of the current window. */
    private val from = FloatArray(3)
    private var fromAt = -1L
    private var movedAt = -1L

    /** How far this half has turned since [reset], in radians about each axis, there and back cancelling out. */
    private val turn = FloatArray(3)
    private var gyroAt = -1L

    /** The magnetometer's first reading since [reset], and how far it is from that now, in microtesla. */
    private val first = FloatArray(3)
    private var firstSeen = false
    private var pulled = 0f

    /** The latest strengths, for the debug log. */
    var turning = 0f
        private set
    var pulling = 0f
        private set

    fun reset(now: Long) {
        gyroSeen = false
        fromAt = -1
        // Nothing seen yet. A fold has just been reported, so the hand was moving a moment ago.
        movedAt = now
        turning = 0f
        pulling = 0f
        turn.fill(0f)
        gyroAt = -1
        firstSeen = false
        pulled = 0f
    }

    /** Turning rate in radians per second. */
    fun onGyro(x: Float, y: Float, z: Float, now: Long) {
        gyroSeen = true
        turning = length(x, y, z)
        if (turning >= TURNING) movedAt = now
        if (gyroAt >= 0) {
            val dt = min(now - gyroAt, MAX_GAP_MS) / 1000f
            turn[0] += x * dt
            turn[1] += y * dt
            turn[2] += z * dt
        }
        gyroAt = now
    }

    /** How far this half has turned, in degrees. The hinge lies in the screen, so turning flat on a table (z) isn't it. */
    val turned: Float get() = length(turn[0], turn[1], 0f) * DEGREES

    /**
     * How sure it is that the phone has really been closed some way: 1 is enough to act on. Either this half has turned
     * [ENOUGH_TURN], or it was held still while the field changed by more than turning it that little could do.
     */
    fun closed(): Float {
        val byTurning = turned / ENOUGH_TURN
        // The earth's field is at most 65 µT, and turning by an angle changes it by no more than 65 times that angle.
        val byMagnets = (pulled - EARTH * min(turned / DEGREES, 2f)) / ENOUGH_PULL
        return max(byTurning, byMagnets).coerceIn(0f, 1f)
    }

    /** A brisk fold: it has come some way, and a quarter of a second more at this speed would take it well past. */
    fun quick(now: Long): Boolean =
        stillFor(now) in 0..QUICK_FRESH_MS && turned >= QUICK_TURN && turned + turning * DEGREES * QUICK_AHEAD_S >= QUICK_REACH

    /** Magnetic field in microtesla. */
    fun onField(x: Float, y: Float, z: Float, now: Long) {
        if (!firstSeen) {
            firstSeen = true
            first[0] = x
            first[1] = y
            first[2] = z
        }
        // Smoothed: one noisy reading isn't a fold.
        pulled += (length(x - first[0], y - first[1], z - first[2]) - pulled) * PULL_SMOOTHING
        if (fromAt >= 0) {
            val ms = now - fromAt
            if (ms < WINDOW_MS) return
            pulling = length(x - from[0], y - from[1], z - from[2]) * 1000f / ms
            if (pulling >= PULLING) movedAt = now
        }
        from[0] = x
        from[1] = y
        from[2] = z
        fromAt = now
    }

    /** How long the phone has been still, in ms; -1 before the sensors have said anything. */
    fun stillFor(now: Long): Long = if (!gyroSeen) -1 else (now - movedAt).coerceAtLeast(0)

    private fun length(x: Float, y: Float, z: Float) = sqrt(x * x + y * y + z * z)

    companion object {
        /** About 14° a second: a first guess at what a hand holding the phone still stays under. */
        const val TURNING = 0.25f

        /** Microtesla per second, a first guess too. Turning slower than [TURNING] in the earth's 25-65 µT can't change it by more than 16. */
        const val PULLING = 45f

        /** The magnetometer is noisy, so its change is taken over this long. */
        const val WINDOW_MS = 60L

        /** Half-way at least, counting from the hinge sensor's 90: that comes at 107-146°, and the other half moves too. */
        const val ENOUGH_TURN = 20f

        /** Microtesla, a first guess. */
        const val ENOUGH_PULL = 40f
        const val EARTH = 65f
        const val PULL_SMOOTHING = 0.3f

        const val QUICK_TURN = 12f
        const val QUICK_AHEAD_S = 0.25f
        const val QUICK_REACH = 34f
        const val QUICK_FRESH_MS = 40L

        /** A gap in the readings counts as no longer than this. */
        const val MAX_GAP_MS = 50L
        const val DEGREES = 57.29578f
    }
}

/**
 * Listens to the gyroscope and magnetometer while a fold is under way, and only then. Events arrive on [handler]'s
 * thread, which is the one that reads [motion].
 */
class FoldSense(context: Context, private val handler: Handler) : SensorEventListener {
    val motion = FoldMotion()
    private val manager = context.getSystemService(SensorManager::class.java)
    private val gyro = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val field = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED)
    private var on = false

    /** For tuning over USB, off unless `adb shell setprop log.tag.FoldateSense DEBUG` was run. */
    private var logging = false

    fun listen(want: Boolean) {
        if (want == on) return
        on = want
        if (!want) {
            manager.unregisterListener(this)
            return
        }
        logging = Log.isLoggable(TAG, Log.DEBUG)
        motion.reset(SystemClock.uptimeMillis())
        for (s in listOfNotNull(gyro, field)) manager.registerListener(this, s, EVERY_US, handler)
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (!on) return
        val now = SystemClock.uptimeMillis()
        val v = e.values
        if (e.sensor.type == Sensor.TYPE_GYROSCOPE) motion.onGyro(v[0], v[1], v[2], now) else motion.onField(v[0], v[1], v[2], now)
        if (logging) {
            val kind = if (e.sensor.type == Sensor.TYPE_GYROSCOPE) "g" else "m"
            Log.d(TAG, "$kind ${v[0]} ${v[1]} ${v[2]} turning=${motion.turning} pulling=${motion.pulling} still=${motion.stillFor(now)} turned=${motion.turned} closed=${motion.closed()}")
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        const val TAG = "FoldateSense"
        const val EVERY_US = 10_000
    }
}
