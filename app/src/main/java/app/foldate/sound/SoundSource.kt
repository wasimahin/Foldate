// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.sound

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import app.foldate.BuildConfig
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether Foldate can tell what's playing. */
enum class Hearing {
    /** Android's permission for it is missing. */
    NOT_ALLOWED,

    /** Allowed, and nothing plays right now. */
    WAITING,
    HEARING,

    /** Allowed, but this phone, or another app that does the same, keeps it from working. */
    REFUSED,
}

/**
 * Hears what the phone itself is playing, for as long as something on screen shows it ([watch]) and there's sound.
 *
 * It uses Android's [Visualizer], which looks at the sound on its way to the speaker or headphones. The microphone is never
 * used, though Android asks for its permission. A piece of sound lasts a fiftieth of a second, is turned into a [SoundFrame]
 * and is overwritten by the next; nothing is kept, saved or sent.
 */
class SoundSource(context: Context) {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val _hearing = MutableStateFlow(if (allowed()) Hearing.WAITING else Hearing.NOT_ALLOWED)
    val hearing: StateFlow<Hearing> = _hearing.asStateFlow()

    /** What's playing now, or null if there's nothing to hear. */
    @Volatile var frame: SoundFrame? = null
        private set

    /** Who shows it, and what to tell them when there's sound after a silence. */
    private val watchers = ConcurrentHashMap<Any, () -> Unit>()
    private val thread by lazy { HandlerThread("foldate-sound", Process.THREAD_PRIORITY_DISPLAY).apply { start() } }
    private val worker by lazy { Handler(thread.looper) }

    // From here on, only on the worker's thread.
    private var visualizer: Visualizer? = null
    private var meter: SoundMeter? = null
    private var buffer = ByteArray(0)
    private var stretched = false
    private var listening = false
    private var playing = false
    private var readAt = 0L
    private var checkedAt = 0L
    private var soundAt = 0L
    private var failures = 0
    private val level = Visualizer.MeasurementPeakRms()
    private val reading = Runnable { read() }
    private val closing = Runnable { close() }

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) = playingNow(configs.isNotEmpty())
    }

    fun allowed(): Boolean = app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Until [unwatch], [frame] follows what's playing. [onSound] is called, on another thread, when sound begins. */
    fun watch(who: Any, onSound: () -> Unit) {
        watchers[who] = onSound
        worker.post { update() }
    }

    fun unwatch(who: Any) {
        if (watchers.remove(who) != null) worker.post { update() }
    }

    /** The permission may have been given or taken away. */
    fun recheck() {
        val may = allowed()
        if (!may) _hearing.value = Hearing.NOT_ALLOWED else if (_hearing.value == Hearing.NOT_ALLOWED) _hearing.value = Hearing.WAITING
        worker.post {
            failures = 0
            update()
        }
    }

    private fun update() {
        val want = watchers.isNotEmpty() && allowed()
        if (want == listening) return
        listening = want
        if (want) {
            _hearing.value = Hearing.WAITING
            audio.registerAudioPlaybackCallback(playback, worker)
            playingNow(audio.isMusicActive || audio.activePlaybackConfigurations.isNotEmpty())
        } else {
            audio.unregisterAudioPlaybackCallback(playback)
            playing = false
            close()
        }
    }

    private fun playingNow(on: Boolean) {
        if (!listening) return
        playing = on
        worker.removeCallbacks(closing)
        if (on) open() else worker.postDelayed(closing, CLOSE_AFTER_MS)
    }

    private fun open() {
        if (visualizer != null) return
        val v = runCatching {
            Visualizer(0).also { v ->
                // The settings can only change while it's off, and it may still be on from someone else.
                v.enabled = false
                v.captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(CAPTURE)
                v.scalingMode = Visualizer.SCALING_MODE_AS_PLAYED
                v.measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
                if (v.setEnabled(true) != Visualizer.SUCCESS) {
                    v.release()
                    error("not enabled")
                }
            }
        }.onFailure { Log.w(TAG, "open: ${it.message}") }.getOrNull()
        if (v == null) {
            failures++
            _hearing.value = if (allowed()) Hearing.REFUSED else Hearing.NOT_ALLOWED
            // Another app may have been in the way.
            worker.removeCallbacks(reading)
            if (failures <= MOST_FAILURES) worker.postDelayed(reading, RETRY_MS * failures)
            return
        }
        visualizer = v
        buffer = ByteArray(v.captureSize)
        meter = SoundMeter(v.samplingRate / 1_000)
        stretched = false
        checkedAt = 0
        readAt = SystemClock.uptimeMillis()
        soundAt = readAt
        read()
    }

    private fun read() {
        worker.removeCallbacks(reading)
        if (!listening) return
        val v = visualizer ?: return if (playing) open() else Unit
        val now = SystemClock.uptimeMillis()
        if (runCatching { v.getWaveForm(buffer) }.getOrDefault(Visualizer.ERROR) != Visualizer.SUCCESS) {
            // Android's sound service started over, or another app took it.
            close()
            if (playing && ++failures <= MOST_FAILURES) worker.postDelayed(reading, RETRY_MS * failures)
            return
        }
        val dt = ((now - readAt) / 1_000f).coerceIn(0.001f, 0.1f)
        readAt = now
        val next = meter!!.read(buffer, dt, stretched)
        val before = frame
        frame = next
        if (!next.quiet) {
            failures = 0
            soundAt = now
            if (before == null || before.quiet) {
                _hearing.value = Hearing.HEARING
                watchers.values.forEach { it() }
            }
        } else if (before != null && !before.quiet) {
            _hearing.value = Hearing.WAITING
        }
        if (now - checkedAt > CHECK_MS) {
            checkedAt = now
            fit(v)
        }
        if (BuildConfig.DEBUG) note(now, next)
        // Something is open that makes no sound: look now and then.
        val every = if (now - soundAt > SLOW_AFTER_MS) SLOW_MS else EVERY_MS
        worker.postDelayed(reading, maxOf(1, every - (SystemClock.uptimeMillis() - now)))
    }

    /**
     * Android gives the sound after the volume. Turned low, it's too small for the 8 bits it comes in, so then it's asked to
     * stretch each piece to fill them, which costs some of the difference between loud and soft.
     */
    private fun fit(v: Visualizer) {
        if (runCatching { v.getMeasurementPeakRms(level) }.getOrDefault(Visualizer.ERROR) != Visualizer.SUCCESS) return
        // In hundredths of a dB below the loudest there is; at the very bottom, it's silence.
        val peak = level.mPeak
        if (peak < SILENT_MB) return
        val want = if (stretched) peak < LOUD_ENOUGH_MB else peak < TOO_LOW_MB
        if (want == stretched) return
        val mode = if (want) Visualizer.SCALING_MODE_NORMALIZED else Visualizer.SCALING_MODE_AS_PLAYED
        if (runCatching { v.setScalingMode(mode) }.getOrDefault(Visualizer.ERROR) == Visualizer.SUCCESS) stretched = want
    }

    private var notedAt = 0L
    private var noted = 0
    private var notedBeats = 0

    /** Debug builds: how it's going, every two seconds. */
    private fun note(now: Long, f: SoundFrame) {
        noted++
        if (now - notedAt < 2_000) return
        Log.d(
            TAG, "${noted * 1_000 / (now - notedAt)} a second, ${f.beats - notedBeats} beats, peak ${level.mPeak / 100} dB${if (stretched) ", stretched" else ""}" +
                "${if (f.quiet) ", quiet" else ""}, ${watchers.size} watching, bass %.2f voice %.2f treble %.2f top %.2f".format(f.bass, f.voice, f.treble, f.levels.max()),
        )
        notedAt = now
        noted = 0
        notedBeats = f.beats
    }

    private fun close() {
        worker.removeCallbacks(reading)
        worker.removeCallbacks(closing)
        visualizer?.let { v ->
            runCatching { v.enabled = false }
            runCatching { v.release() }
        }
        visualizer = null
        meter = null
        frame = null
        if (_hearing.value == Hearing.HEARING) _hearing.value = Hearing.WAITING
    }

    private companion object {
        const val TAG = "FoldateSound"
        const val CAPTURE = 1024
        const val EVERY_MS = 16L
        const val SLOW_MS = 120L
        const val SLOW_AFTER_MS = 5_000L
        const val CLOSE_AFTER_MS = 2_500L
        const val CHECK_MS = 500L
        const val RETRY_MS = 1_500L
        const val MOST_FAILURES = 6
        const val SILENT_MB = -9_000
        const val TOO_LOW_MB = -3_000
        const val LOUD_ENOUGH_MB = -2_600
    }
}
