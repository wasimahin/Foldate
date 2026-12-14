// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.lab

import android.content.ContentValues
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.MediaStore
import app.foldate.motion.DeviceStates
import java.io.BufferedWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The standalone-mode experiment: what can a plain app (no Shizuku, no computer) learn about the hinge?
 * Records every motion and magnetic sensor, the public hinge sensor, the phone's screen-state changes and the
 * screens turning on and off, to one CSV with phone-clock times, so it can be lined up against the real angle.
 *
 * CSV lines: `kind,epoch_ms,...`
 *   I  info (device, sensors)       S  sensor sample: code, values      D  screen-state callback: method, id, name
 *   R  request result               P  display change: id, state, size  C  clock: elapsedRealtime offset
 */
class LabRecorder(context: Context) {
    data class LabState(
        val access: String = "not tried",
        val current: String? = null,
        val changes: List<String> = emptyList(),
        val supported: String = "",
        val recording: Boolean = false,
        val startedAt: Long = 0,
        val samples: Long = 0,
        val sensors: List<String> = emptyList(),
        val file: String? = null,
        val request: String? = null,
        val copied: String? = null,
    )

    private val app = context.applicationContext
    private val sensorManager = app.getSystemService(SensorManager::class.java)
    private val displayManager = app.getSystemService(DisplayManager::class.java)
    private val thread = HandlerThread("foldate-lab").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val states = DeviceStates(app)

    private val _state = MutableStateFlow(LabState())
    val state: StateFlow<LabState> = _state.asStateFlow()

    private var out: BufferedWriter? = null
    private var file: File? = null
    private var samples = 0L
    private var offsetMs = 0.0
    private val codes = HashMap<Sensor, String>()
    private val clockTick = object : Runnable {
        override fun run() {
            if (out == null) return
            offsetMs = System.currentTimeMillis() - SystemClock.elapsedRealtimeNanos() / 1e6
            line("C", now(), "%.3f".format(Locale.US, offsetMs))
            _state.update { it.copy(samples = samples) }
            handler.postDelayed(this, 1_000)
        }
    }
    private val autoStop = Runnable { stop() }

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val w = out ?: return
            val sb = StringBuilder(80).append("S,").append("%.2f".format(Locale.US, e.timestamp / 1e6 + offsetMs))
                .append(',').append(codes[e.sensor])
            for (v in e.values) sb.append(',').append(v)
            w.append(sb).append('\n')
            samples++
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
            line("I", now(), "accuracy", codes[sensor] ?: "?", accuracy.toString())
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = display(id)
        override fun onDisplayRemoved(id: Int) = line("P", now(), id.toString(), "removed")
        override fun onDisplayChanged(id: Int) = display(id)
    }

    /** Starts listening to screen states (once). Safe to call from the UI. */
    fun watchStates(): Boolean = handler.post {
        if (_state.value.access != "not tried") return@post
        val access = states.listen(executor) { ev ->
            val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
            line("D", now(), ev.method, ev.id?.toString().orEmpty(), ev.name.orEmpty(), ev.text.replace(',', ';'))
            _state.update { s ->
                when {
                    ev.method == "onSupportedStatesChanged" -> s.copy(supported = ev.text)
                    ev.name != null || ev.id != null -> s.copy(
                        current = ev.name ?: ev.id.toString(),
                        changes = (listOf("$stamp  ${ev.name ?: "?"} (${ev.id ?: "?"})  ${ev.method}") + s.changes).take(8),
                    )
                    else -> s
                }
            }
        }
        _state.update { it.copy(access = access) }
    }

    fun start(): Boolean = handler.post {
        if (out != null) return@post
        watchStates()
        val dir = app.getExternalFilesDir("lab") ?: app.filesDir
        val name = "lab-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".csv"
        val f = File(dir, name)
        out = f.bufferedWriter(bufferSize = 1 shl 16)
        file = f
        samples = 0
        offsetMs = System.currentTimeMillis() - SystemClock.elapsedRealtimeNanos() / 1e6
        line("I", now(), "device", Build.MANUFACTURER, Build.MODEL, Build.DEVICE, "sdk ${Build.VERSION.SDK_INT}", Build.DISPLAY)
        line("I", now(), "states", states.access, _state.value.supported)
        val picked = pickSensors()
        val names = mutableListOf<String>()
        picked.forEachIndexed { i, s ->
            val code = "${s.type}.$i"
            codes[s] = code
            val fast = s.type in FAST
            val ok = sensorManager.registerListener(listener, s, if (fast) 10_000 else 20_000, handler)
            line(
                "I", now(), "sensor", code, s.type.toString(), s.stringType, s.name.replace(',', ' '), s.vendor.replace(',', ' '),
                s.maximumRange.toString(), s.resolution.toString(), s.minDelay.toString(), s.isWakeUpSensor.toString(),
                if (ok) "listening" else "refused",
            )
            names += "${if (ok) "✓" else "✗"} ${s.name}"
        }
        displayManager?.let { dm ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                val events = DisplayManager.EVENT_TYPE_DISPLAY_ADDED or DisplayManager.EVENT_TYPE_DISPLAY_CHANGED or
                    DisplayManager.EVENT_TYPE_DISPLAY_REMOVED or DisplayManager.EVENT_TYPE_DISPLAY_STATE
                dm.registerDisplayListener(executor, events, displayListener)
            } else {
                dm.registerDisplayListener(displayListener, handler)
            }
            dm.displays.forEach { display(it.displayId) }
        }
        handler.post(clockTick)
        handler.postDelayed(autoStop, MAX_MS)
        _state.update {
            it.copy(recording = true, startedAt = System.currentTimeMillis(), samples = 0, sensors = names, file = f.name, copied = null)
        }
    }

    fun stop(): Boolean = handler.post {
        val w = out ?: return@post
        sensorManager.unregisterListener(listener)
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
        handler.removeCallbacks(clockTick)
        handler.removeCallbacks(autoStop)
        line("I", now(), "stop", samples.toString())
        out = null
        runCatching { w.close() }
        _state.update { it.copy(recording = false, samples = samples) }
    }

    /** Asks for [name] while the app is on top, then lets go after [holdMs]. Flags 2: as fold-lid-shim (flag 1 is unsafe). */
    fun ask(name: String, holdMs: Long = 3_000): Boolean = handler.post {
        val id = states.supported[name] ?: if (name == "OPENED") 3 else return@post
        line("R", now(), "ask", name, id.toString())
        _state.update { it.copy(request = "Asking for $name ($id)…") }
        states.request(id, 2, executor) { result ->
            line("R", now(), "result", result.replace(',', ';'))
            _state.update { it.copy(request = "$name ($id): $result") }
        }
        handler.postDelayed({
            val c = states.cancel()
            line("R", now(), "cancel", c.replace(',', ';'))
            _state.update { it.copy(request = (it.request ?: "") + "\nThen: $c") }
        }, holdMs)
    }

    /** Fallback when the computer can't read the app's own folder: copies the last recording to Downloads/Foldate. */
    fun copyToDownloads(): Boolean = handler.post {
        val f = file ?: return@post
        val result = runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, f.name)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Foldate")
            }
            val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            app.contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
            "Copied to Downloads/Foldate/${f.name}"
        }.getOrElse { "Copy failed: ${it.message}" }
        _state.update { it.copy(copied = result) }
    }

    private fun pickSensors(): List<Sensor> {
        val words = Regex("hinge|fold|angle|lid|flip|posture|sub|second|2nd|magnet|hall", RegexOption.IGNORE_CASE)
        return sensorManager.getSensorList(Sensor.TYPE_ALL).filter { s ->
            s.type in WANTED || words.containsMatchIn(s.name) || words.containsMatchIn(s.stringType)
        }
    }

    private fun display(id: Int) {
        val d = displayManager?.getDisplay(id) ?: return
        val mode = d.mode
        line("P", now(), id.toString(), d.state.toString(), "${mode.physicalWidth}x${mode.physicalHeight}", d.name.replace(',', ' '))
    }

    private fun now() = "%.2f".format(Locale.US, SystemClock.elapsedRealtimeNanos() / 1e6 + offsetMs)

    private fun line(kind: String, time: String, vararg fields: String) {
        val w = out ?: return
        w.append(kind).append(',').append(time)
        for (f in fields) w.append(',').append(f)
        w.append('\n')
    }

    companion object {
        private const val MAX_MS = 15 * 60_000L
        private val WANTED = setOf(
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GRAVITY,
            Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED, Sensor.TYPE_GAME_ROTATION_VECTOR,
            Sensor.TYPE_GYROSCOPE_UNCALIBRATED, Sensor.TYPE_ACCELEROMETER_UNCALIBRATED, Sensor.TYPE_HINGE_ANGLE,
        )
        private val FAST = setOf(
            Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GAME_ROTATION_VECTOR,
            Sensor.TYPE_ACCELEROMETER,
        )
    }
}
