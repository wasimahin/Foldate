// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.flow

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Records what the hinge sensors report and when the displays change, so we can see on a real
 * Fold 8 whether the public sensor gives stops (0/90/180) or a smooth angle, and how late it is.
 *
 * Runs while the Flow tab is on screen, and for a short grace period after the app leaves the
 * screen, so a fold that sends Foldate to the background is still recorded.
 * All callbacks arrive on the main thread.
 */
class HingeProbe(context: Context) {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(ProbeState())
    val state: StateFlow<ProbeState> = _state.asStateFlow()

    private val listeners = mutableListOf<SensorEventListener>()
    private val displaySnaps = mutableMapOf<Int, DisplaySnap>()
    private var lastWindow: String? = null
    private val stopRunnable = Runnable { stop() }

    private data class DisplaySnap(val state: Int, val width: Int, val height: Int) {
        val area: Long get() = width.toLong() * height
    }

    fun start() {
        main.removeCallbacks(stopRunnable)
        if (_state.value.running) return
        val sensors = candidates()
        _state.update { s ->
            s.copy(
                running = true,
                sensors = sensors.mapIndexed { i, sensor ->
                    val previous = s.sensors.getOrNull(i)
                    sensor.toProbe(registered = null, events = previous?.events ?: 0, last = previous?.last)
                },
            )
        }
        sensors.forEachIndexed { index, sensor -> listen(index, sensor) }

        displayManager?.let { dm ->
            runCatching {
                dm.displays.forEach { displaySnaps[it.displayId] = it.snap() }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                    // Android 16+ only reports screen on/off changes to listeners that ask for them.
                    val events = DisplayManager.EVENT_TYPE_DISPLAY_ADDED or
                        DisplayManager.EVENT_TYPE_DISPLAY_CHANGED or
                        DisplayManager.EVENT_TYPE_DISPLAY_REMOVED or
                        DisplayManager.EVENT_TYPE_DISPLAY_STATE
                    dm.registerDisplayListener({ main.post(it) }, events, displayListener)
                } else {
                    dm.registerDisplayListener(displayListener, main)
                }
                _state.update { it.copy(displays = dm.displays.map { d -> d.describe() }) }
            }
        }
    }

    /** Keeps listening for [delayMs] (the app just left the screen), then stops. */
    fun stopAfter(delayMs: Long) {
        main.removeCallbacks(stopRunnable)
        if (_state.value.running) main.postDelayed(stopRunnable, delayMs)
    }

    fun stop() {
        main.removeCallbacks(stopRunnable)
        listeners.forEach { sensorManager?.unregisterListener(it) }
        listeners.clear()
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
        _state.update { it.copy(running = false) }
    }

    fun clear() {
        _state.update { s ->
            s.copy(
                publicSeen = emptySet(),
                events = emptyList(),
                sensors = s.sensors.map { it.copy(events = 0, last = null) },
            )
        }
    }

    /** Foldate's own window changed size: the moment an app learns about a fold. */
    fun noteWindow(widthDp: Int, onInnerScreen: Boolean) {
        val text = "Foldate's window became $widthDp dp wide (${if (onInnerScreen) "inner" else "cover"} screen)"
        if (text == lastWindow) return
        val first = lastWindow == null
        lastWindow = text
        if (!first) add(FoldEvent(SystemClock.elapsedRealtimeNanos(), EventSource.WINDOW, text))
    }

    private fun candidates(): List<Sensor> {
        val sm = sensorManager ?: return emptyList()
        val all = runCatching { sm.getSensorList(Sensor.TYPE_ALL) }.getOrDefault(emptyList())
        val public = all.filter { it.type == Sensor.TYPE_HINGE_ANGLE }
        val vendor = all.filter {
            it.type >= Sensor.TYPE_DEVICE_PRIVATE_BASE &&
                it.reportingMode != Sensor.REPORTING_MODE_ONE_SHOT &&
                it.mentionsHinge()
        }
        return (public + vendor).distinctBy { "${it.type}/${it.name}/${it.isWakeUpSensor}" }
    }

    private fun listen(index: Int, sensor: Sensor) {
        val isPublic = sensor.type == Sensor.TYPE_HINGE_ANGLE
        val listener = object : SensorEventListener {
            private var lastLogged: String? = null

            override fun onSensorChanged(event: SensorEvent) {
                val value = event.values.firstOrNull() ?: return
                val shown = if (isPublic) "${value.roundToInt()}°" else String.format(Locale.US, "%.1f", value)
                _state.update { s ->
                    s.copy(
                        publicSeen = if (isPublic) s.publicSeen + value.roundToInt() else s.publicSeen,
                        sensors = s.sensors.mapIndexed { i, p ->
                            if (i == index) p.copy(events = p.events + 1, last = value) else p
                        },
                    )
                }
                // Count every reading, but only put changes on the timeline so a chatty sensor can't flood it.
                if (shown == lastLogged) return
                lastLogged = shown
                val text = if (isPublic) "Hinge sensor: $shown" else "Vendor sensor \"${sensor.name.trim()}\": $shown"
                add(
                    FoldEvent(
                        atNanos = eventTime(event.timestamp),
                        source = if (isPublic) EventSource.HINGE else EventSource.VENDOR_SENSOR,
                        text = text,
                        angle = if (isPublic) value.roundToInt() else null,
                    ),
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val ok = runCatching {
            sensorManager?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME, main) == true
        }.getOrDefault(false)
        if (ok) listeners += listener
        _state.update { s ->
            s.copy(sensors = s.sensors.mapIndexed { i, p -> if (i == index) p.copy(registered = ok) else p })
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = onDisplay(displayId)
        override fun onDisplayChanged(displayId: Int) = onDisplay(displayId)
        override fun onDisplayRemoved(displayId: Int) {
            displaySnaps.remove(displayId)
            add(
                FoldEvent(
                    SystemClock.elapsedRealtimeNanos(), EventSource.DISPLAY, "Display $displayId removed",
                    displayId = displayId, screenOn = false,
                ),
            )
        }
    }

    private fun onDisplay(displayId: Int) {
        val now = SystemClock.elapsedRealtimeNanos()
        val dm = displayManager ?: return
        val display = dm.getDisplay(displayId) ?: return
        val snap = runCatching { display.snap() }.getOrNull() ?: return
        val previous = displaySnaps[displayId]
        if (previous == snap) return // refresh-rate and other changes we don't care about
        displaySnaps[displayId] = snap
        // The main display changing panel size is the fold or unfold itself. (Display 1 on a Fold 8 is
        // the panel that just turned off; it changes too, but it isn't the switch.)
        if (displayId == Display.DEFAULT_DISPLAY && previous != null && previous.area != snap.area) {
            val toInner = snap.area > previous.area
            val text = if (toInner) "Unfolded: main screen is now ${snap.width}×${snap.height}"
            else "Folded: main screen is now ${snap.width}×${snap.height}"
            add(FoldEvent(now, EventSource.SWITCH, text, toInner = toInner))
        }
        add(
            FoldEvent(
                now, EventSource.DISPLAY, display.describe(),
                displayId = displayId, screenOn = snap.state == Display.STATE_ON,
            ),
        )
        _state.update { it.copy(displays = dm.displays.map { d -> d.describe() }) }
    }

    private fun add(event: FoldEvent) {
        _state.update { it.copy(events = (it.events + event).takeLast(MAX_EVENTS)) }
    }

    private fun Display.snap() = DisplaySnap(state, mode.physicalWidth, mode.physicalHeight)

    private fun Display.describe(): String {
        val stateName = when (state) {
            Display.STATE_ON -> "on"
            Display.STATE_OFF -> "off"
            Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> "dozing"
            Display.STATE_ON_SUSPEND -> "on (suspended)"
            else -> "state $state"
        }
        return "Display $displayId $stateName, ${mode.physicalWidth}×${mode.physicalHeight}"
    }

    private fun Sensor.mentionsHinge(): Boolean {
        val text = "$name ${stringType.orEmpty()}".lowercase(Locale.US)
        return HINGE_WORDS.any { it in text }
    }

    private fun Sensor.toProbe(registered: Boolean?, events: Int, last: Float?) = ProbeSensor(
        name = name.trim(),
        vendor = vendor?.trim().orEmpty(),
        type = type,
        stringType = stringType.orEmpty(),
        resolution = resolution,
        maxRange = maximumRange,
        wakeUp = isWakeUpSensor,
        isPublic = type == Sensor.TYPE_HINGE_ANGLE,
        registered = registered,
        events = events,
        last = last,
    )

    private companion object {
        const val MAX_EVENTS = 300
        val HINGE_WORDS = listOf("hinge", "fold", "angle", "lid")

        /**
         * Sensor timestamps share SystemClock.elapsedRealtimeNanos()'s clock on current Android, but a few
         * vendors have used another clock. If the timestamp is far from now, use the arrival time instead.
         */
        fun eventTime(sensorNanos: Long): Long {
            val now = SystemClock.elapsedRealtimeNanos()
            return if (abs(now - sensorNanos) < 2_000_000_000L) sensorNanos else now
        }
    }
}
