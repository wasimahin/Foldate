// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.SystemClock
import kotlin.math.roundToInt

/** Runs a [HingeTracker] on [handler]: the public hinge sensor and screen-state commits in, whole degrees out. */
class HingeEstimator(context: Context, private val handler: Handler, private val onAngle: (Int) -> Unit) {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val hinge: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
    private val tracker = HingeTracker()
    private var sent = Int.MIN_VALUE

    private val ticker = object : Runnable {
        override fun run() {
            val moving = tracker.tick(SystemClock.uptimeMillis())
            send()
            if (moving) handler.postDelayed(this, TICK_MS)
        }
    }

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            tracker.onHinge(e.values[0], SystemClock.uptimeMillis())
            changed()
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    fun start(state: String?) {
        tracker.startAt(state, SystemClock.uptimeMillis())
        sent = tracker.angle.roundToInt()
        hinge?.let { sensors?.registerListener(listener, it, SensorManager.SENSOR_DELAY_FASTEST, handler) }
    }

    fun onCommit(state: String) {
        tracker.onCommit(state, SystemClock.uptimeMillis())
        changed()
    }

    fun stop() {
        handler.removeCallbacks(ticker)
        sensors?.unregisterListener(listener)
    }

    private fun changed() {
        send()
        handler.removeCallbacks(ticker)
        if (tracker.moving) handler.postDelayed(ticker, TICK_MS)
    }

    private fun send() {
        val a = tracker.angle.roundToInt()
        if (a != sent) {
            sent = a
            onAngle(a)
        }
    }

    private companion object {
        const val TICK_MS = 20L
    }
}
