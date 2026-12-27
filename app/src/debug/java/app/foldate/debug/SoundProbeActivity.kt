// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.debug

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.audiofx.Visualizer
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Debug builds only: what Android lets an app hear of the phone's own sound. `am start -n
 * app.foldate.dev/app.foldate.debug.SoundProbeActivity [--ez play true] [--ez listen true] [--ei seconds 20]`.
 * It goes on in the background, which is what's being tried.
 */
class SoundProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        Log.i(TAG, "permission: $granted")
        val seconds = intent.getIntExtra("seconds", 20)
        if (intent.getBooleanExtra("play", false)) play(seconds)
        if (intent.getBooleanExtra("listen", false)) listen(seconds)
        if (!intent.getBooleanExtra("stay", false)) moveTaskToBack(true)
    }

    private fun listen(seconds: Int) {
        val thread = HandlerThread("sound-probe").apply { start() }
        val handler = Handler(thread.looper)
        handler.post {
            val v = try {
                Visualizer(0)
            } catch (e: Throwable) {
                Log.i(TAG, "refused: ${e.javaClass.simpleName} ${e.message}")
                return@post
            }
            Log.i(TAG, "sizes ${Visualizer.getCaptureSizeRange().toList()} max rate ${Visualizer.getMaxCaptureRate()} sampling ${v.samplingRate}")
            v.captureSize = Visualizer.getCaptureSizeRange()[1]
            v.scalingMode = if (intent.getBooleanExtra("normal", false)) Visualizer.SCALING_MODE_NORMALIZED else Visualizer.SCALING_MODE_AS_PLAYED
            v.measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
            val level = Visualizer.MeasurementPeakRms()
            var low = 255
            Log.i(TAG, "enabled ${v.setEnabled(true)}")
            val wave = ByteArray(v.captureSize)
            val start = System.currentTimeMillis()
            var last = 0L
            var peak = 0
            var reads = 0
            var fresh = 0
            var before = 0
            val step = object : Runnable {
                override fun run() {
                    v.getWaveForm(wave)
                    reads++
                    val sum = wave.contentHashCode()
                    if (sum != before) fresh++
                    before = sum
                    v.getMeasurementPeakRms(level)
                    val top = wave.maxOf { abs((it.toInt() and 0xFF) - 128) }
                    low = minOf(low, top)
                    peak = maxOf(peak, wave.maxOf { abs((it.toInt() and 0xFF) - 128) })
                    val t = System.currentTimeMillis() - start
                    if (t - last > 1000) {
                        Log.i(TAG, "t=${t / 1000}s peak=$peak low=$low reads=$reads new=$fresh mPeak=${level.mPeak} mRms=${level.mRms}")
                        low = 255
                        last = t
                        peak = 0
                        reads = 0
                        fresh = 0
                    }
                    if (t < seconds * 1000L) handler.postDelayed(this, 16) else {
                        v.release()
                        thread.quitSafely()
                        Log.i(TAG, "done")
                    }
                }
            }
            handler.post(step)
        }
    }

    companion object {
        private const val TAG = "SoundProbe"
        private const val RATE = 48_000

        /** A made-up tune with a kick, bass, chords and hats, so every part of the spectrum has something to do. */
        fun play(seconds: Int) {
            val bar = RATE * 60 / 112 * 4
            val pcm = ShortArray(bar * 2)
            val r = Random(4)
            val beat = bar / 4
            val chords = listOf(listOf(220.0, 261.6, 329.6), listOf(174.6, 220.0, 261.6))
            for (i in pcm.indices) {
                val t = i / RATE.toDouble()
                val inBeat = (i % beat) / RATE.toDouble()
                val inHalf = ((i + beat / 2) % beat) / RATE.toDouble()
                val inEighth = (i % (beat / 2)) / RATE.toDouble()
                val c = chords[i / bar]
                val kick = sin(2 * PI * (48 * inBeat + 9 * (1 - exp(-inBeat * 28)))) * exp(-inBeat * 9) * 0.75
                val bass = sin(2 * PI * c[0] / 4 * t) * 0.22 * (1 - exp(-inEighth * 60)) * exp(-inEighth * 3)
                val pad = c.sumOf { sin(2 * PI * it * t) + 0.4 * sin(4 * PI * it * t) } * 0.045
                val snare = if ((i / beat) % 2 == 1) (r.nextDouble() * 2 - 1) * exp(-inBeat * 16) * 0.3 else 0.0
                val hat = (r.nextDouble() * 2 - 1) * exp(-inHalf * 55) * 0.16
                pcm[i] = ((kick + bass + pad + snare + hat).coerceIn(-1.0, 1.0) * 30_000).toInt().toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
            track.write(pcm, 0, pcm.size)
            track.setLoopPoints(0, pcm.size, -1)
            track.play()
            Handler(android.os.Looper.getMainLooper()).postDelayed({ track.release() }, seconds * 1000L)
        }
    }
}
