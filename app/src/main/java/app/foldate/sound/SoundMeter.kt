// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What's playing at one moment, as shapes to draw. All from 0 to 1, but the wave, which is from -1 to 1. Never changed once made. */
class SoundFrame(
    /** How strong each part of the sound is, from the lowest to the highest ([SoundMeter.BANDS] of them). */
    val levels: FloatArray,
    /** The sound's own wave, starting where it rises through the middle, so it holds still. */
    val wave: FloatArray,
    val loud: Float,
    val bass: Float,
    val voice: Float,
    val treble: Float,
    /** One more with every beat. */
    val beats: Int,
    /** Nothing to hear for a moment now. */
    val quiet: Boolean,
)

/**
 * Turns short pieces of sound into [SoundFrame]s. It hears like people do: narrow steps for low notes and wide ones for
 * high notes, with the highs lifted, as music has less of them. It also follows how loud the music is, so a quiet song or a
 * low volume moves as much as a loud one.
 *
 * Each piece is looked at once, and none is kept.
 */
class SoundMeter(private val rate: Int) {
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private val power = FloatArray(SIZE / 2 + 1)
    private val cosines = FloatArray(SIZE / 2) { cos(2 * PI * it / SIZE).toFloat() }
    private val sines = FloatArray(SIZE / 2) { sin(2 * PI * it / SIZE).toFloat() }
    private var window = FloatArray(0)

    /** Where each band begins and ends, in steps of the spectrum. */
    private val edges = FloatArray(BANDS + 1) { pitch(it / BANDS.toFloat()) * SIZE / rate }

    /** What to add to each band so that ordinary music comes out about even, in dB. */
    private val lift = FloatArray(BANDS) { i ->
        val from = pitch(i / BANDS.toFloat())
        val to = pitch((i + 1f) / BANDS)
        usual(sqrt(from * to)) - 10 * log10(log2(to / from) * 3)
    }

    private val all = Reference()
    private val bassRef = Reference()
    private val voiceRef = Reference()
    private val trebleRef = Reference()
    private var height = 0f
    private var quietFor = QUIET_AFTER
    private var bassSlow = 0f
    private var usualMiddle = Float.NaN
    private var usualRise = 0f
    private var sinceBeat = 1f
    private var beats = 0

    /**
     * [capture] is 8 bits a sample with 128 for the middle, as Android's Visualizer gives it; [dt] the seconds since the last
     * one. [stretched]: each piece was made to fill those bits, so a drum doesn't come out louder than the rest: the rest
     * comes out quieter instead. That's undone here.
     */
    fun read(capture: ByteArray, dt: Float, stretched: Boolean = false): SoundFrame {
        val n = min(capture.size, SIZE)
        if (window.size != n) window = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * (it + 0.5) / n)).toFloat() }
        var middle = 0f
        for (i in 0 until n) middle += (capture[i].toInt() and 0xFF)
        middle /= n
        var peak = 0f
        for (i in 0 until n) {
            val x = (capture[i].toInt() and 0xFF) - middle
            peak = max(peak, abs(x))
            re[i] = x * window[i]
        }
        re.fill(0f, n)
        im.fill(0f)
        sinceBeat += dt
        // Less than one step up or down is no sound at all.
        val silent = peak < 1.2f
        quietFor = if (silent) quietFor + dt else 0f
        if (silent) {
            height *= exp(-dt / 0.3f)
            bassSlow *= exp(-dt / 0.2f)
            return SoundFrame(FloatArray(BANDS), FloatArray(WAVE), 0f, 0f, 0f, 0f, beats, quietFor >= QUIET_AFTER)
        }
        transform()
        for (i in power.indices) power[i] = re[i] * re[i] + im[i] * im[i]

        // Eight bits leave a faint hiss of their own over everything, which isn't music.
        val hiss = 5f * 0.375f * n / 12f
        val db = FloatArray(BANDS)
        for (i in 0 until BANDS) db[i] = decibel(max(0f, sum(edges[i], edges[i + 1]) - hiss * (edges[i + 1] - edges[i]))) + lift[i]
        val even = if (stretched) steady(db, dt) else 0f
        var top = SILENCE
        for (i in 0 until BANDS) {
            db[i] += even
            top = max(top, db[i])
        }
        val ref = all.follow(top, dt)
        val levels = FloatArray(BANDS) { ((db[it] - ref) / RANGE + 1f).coerceIn(0f, 1f) }

        fun part(from: Float, to: Float, mine: Reference): Float {
            val a = from * SIZE / rate
            val b = to * SIZE / rate
            val now = decibel(max(0f, sum(a, b) - hiss * (b - a))) + even
            // Against its own loudest, but a part the music hasn't got stays small.
            return ((now - max(mine.follow(now, dt), ref - 26f)) / PART_RANGE + 1f).coerceIn(0f, 1f)
        }
        val bass = part(35f, 160f, bassRef)
        val voice = part(250f, 3_000f, voiceRef)
        val treble = part(4_000f, 12_000f, trebleRef)
        beat(bass, dt)

        height = max(peak, height * exp(-dt / 1.2f))
        return SoundFrame(
            levels, wave(capture, n, middle), loud = levels.average().toFloat().let { min(1f, it * 1.7f) },
            bass, voice, treble, beats, quiet = false,
        )
    }

    /** How far everything has to move, in dB, for the middle of the sound to stay where it has been. */
    private fun steady(db: FloatArray, dt: Float): Float {
        val now = db.sorted()[db.size / 2]
        if (usualMiddle.isNaN()) usualMiddle = now
        val by = (usualMiddle - now).coerceIn(-15f, 15f)
        usualMiddle += (now - usualMiddle) * (1 - exp(-dt / 1.2f))
        return by
    }

    /** A beat is the bass getting stronger faster than it has been doing. Never more than three a second: things may flash on it. */
    private fun beat(bass: Float, dt: Float) {
        val rise = max(0f, bass - bassSlow)
        if (rise > usualRise * 1.6f + 0.16f && bass > 0.45f && sinceBeat >= BEAT_GAP) {
            beats++
            sinceBeat = 0f
        }
        usualRise += (rise - usualRise) * (1 - exp(-dt / 1.5f))
        bassSlow += (bass - bassSlow) * (1 - exp(-dt / if (bass > bassSlow) 0.09f else 0.14f))
    }

    private fun wave(capture: ByteArray, n: Int, middle: Float): FloatArray {
        val step = max(1, n * 5 / 8 / WAVE)
        val span = step * WAVE
        var start = 0
        var best = 0f
        // The steepest way up through the middle.
        for (i in 4 until n - span) {
            val before = (capture[i - 1].toInt() and 0xFF) - middle
            val after = (capture[i].toInt() and 0xFF) - middle
            if (before <= 0 && after > 0) {
                val steep = (capture[min(n - 1, i + 6)].toInt() and 0xFF) - (capture[i - 4].toInt() and 0xFF)
                if (steep > best) {
                    best = steep.toFloat()
                    start = i
                }
            }
        }
        val scale = 1f / max(height, 3f)
        return FloatArray(WAVE) { k ->
            var s = 0f
            for (j in 0 until step) s += (capture[start + k * step + j].toInt() and 0xFF) - middle
            (s / step * scale).coerceIn(-1f, 1f)
        }
    }

    /** All the power between two places in the spectrum, which may be between its steps. */
    private fun sum(from: Float, to: Float): Float {
        val last = power.size - 1f
        val a = min(from, last)
        val b = min(to, last)
        if (b <= a) return 0f
        var s = 0f
        for (i in floor(a).toInt()..floor(b).toInt()) {
            val share = min(b, i + 1f) - max(a, i.toFloat())
            if (share <= 0f) continue
            // Its value in the middle of the piece that's inside.
            val mid = (max(a, i.toFloat()) + min(b, i + 1f)) / 2 - i
            val next = power[min(i + 1, power.size - 1)]
            s += share * (power[i] + (next - power[i]) * mid)
        }
        return s
    }

    /** Fast Fourier transform, in place. */
    private fun transform() {
        var j = 0
        for (i in 1 until SIZE) {
            var bit = SIZE shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val r = re[i]; re[i] = re[j]; re[j] = r
            }
        }
        var len = 2
        while (len <= SIZE) {
            val half = len / 2
            val step = SIZE / len
            var i = 0
            while (i < SIZE) {
                for (k in 0 until half) {
                    val c = cosines[k * step]
                    val s = -sines[k * step]
                    val a = i + k
                    val b = a + half
                    val r = re[b] * c - im[b] * s
                    val m = re[b] * s + im[b] * c
                    re[b] = re[a] - r
                    im[b] = im[a] - m
                    re[a] += r
                    im[a] += m
                }
                i += len
            }
            len *= 2
        }
    }

    /** The loudest the music has been lately, in dB: up at once, and down slowly, unless it has become much quieter. */
    private class Reference {
        private var held = FLOOR
        private var value = FLOOR

        fun follow(now: Float, dt: Float): Float {
            held = max(now, held - 13f * dt)
            value = if (now > value) value + (now - value) * (1 - exp(-dt / 0.05f)) else max(held, value - dt * (0.7f + 1.5f * max(0f, value - held - 3f)))
            value = max(value, FLOOR)
            return value
        }
    }

    companion object {
        const val BANDS = 48
        const val WAVE = 128

        /** How far below the loudest still shows, in dB. */
        private const val RANGE = 40f
        private const val PART_RANGE = 26f

        /** The captured piece is followed by zeros up to this, which draws the low end in finer steps. */
        private const val SIZE = 4096

        /** Longer than most gaps between two songs, and than someone talking takes to breathe. */
        private const val QUIET_AFTER = 2f
        private const val BEAT_GAP = 0.34f
        private const val SILENCE = -60f

        /** Quieter than this is taken as it is, not made louder. In dB, of the power of 8-bit samples. */
        private const val FLOOR = 34f

        private const val LOWEST = 40f
        private const val HIGHEST = 13_000f
        private const val BEND = 420f

        /** The pitch at [x] from 0 to 1, in Hz: even steps down low, even intervals up high. */
        fun pitch(x: Float): Float {
            val low = ln(1 + LOWEST / BEND)
            val high = ln(1 + HIGHEST / BEND)
            return BEND * (exp(low + (high - low) * x) - 1)
        }

        /** Where [hz] is from 0 to 1: the other way around. */
        fun place(hz: Float): Float {
            val low = ln(1 + LOWEST / BEND)
            val high = ln(1 + HIGHEST / BEND)
            return ((ln(1 + hz / BEND) - low) / (high - low)).coerceIn(0f, 1f)
        }

        private fun decibel(power: Float): Float = if (power <= 1e-6f) SILENCE else 10 * log10(power)

        /** About how much quieter than its bass music usually is at [hz], for each third of an octave. */
        private fun usual(hz: Float): Float {
            val at = floatArrayOf(40f, 80f, 200f, 500f, 1_000f, 2_000f, 4_000f, 8_000f, 13_000f)
            val by = floatArrayOf(2f, 0f, 4f, 7f, 9.5f, 12.5f, 16f, 21f, 26f)
            val i = (1 until at.size).firstOrNull { hz <= at[it] } ?: return by.last()
            val t = ((ln(hz) - ln(at[i - 1])) / (ln(at[i]) - ln(at[i - 1]))).coerceIn(0f, 1f)
            return by[i - 1] + (by[i] - by[i - 1]) * t
        }
    }
}

/**
 * A made-up song, for showing the designs when nothing is playing: a drum, a tune that wanders and a hiss, about two beats a
 * second. A function of time alone.
 */
object MadeUpSound {
    private const val BEATS_A_SECOND = 112 / 60.0

    fun at(time: Double): SoundFrame {
        val b = time * BEATS_A_SECOND
        val beat = floor(b).toLong()
        val x = (b - beat).toFloat()
        val swell = (0.86 + 0.14 * sin(time * 0.4)).toFloat()
        val kick = exp(-x * 5.5f) * swell
        val snare = if (beat % 2 == 1L) exp(-x * 7f) * swell else 0f
        val half = (b * 2 - floor(b * 2)).toFloat()
        val hat = exp(-half * 6f) * (if (floor(b * 2).toLong() % 2 == 0L) 0.6f else 1f)
        // Three notes that move on every half beat.
        val note = floor(b * 2).toLong()
        val glide = min(1f, half * 6f)
        fun tone(k: Int): Float {
            val now = 9f + 21f * chance(note, k)
            val was = 9f + 21f * chance(note - 1, k)
            return was + (now - was) * glide
        }
        val tones = FloatArray(3) { tone(it) }
        val sung = 0.55f + 0.25f * exp(-half * 2.5f)
        val levels = FloatArray(SoundMeter.BANDS) { i ->
            fun hump(at: Float, wide: Float) = exp(-((i - at) / wide).pow(2))
            var v = 0.12f + 0.07f * sin(i * 0.9 + time * 3.1).toFloat()
            v += kick * 0.9f * hump(2f, 5f)
            for ((k, t) in tones.withIndex()) v = max(v, sung * (1f - 0.12f * k) * hump(t, 2.6f))
            v += snare * 0.5f * hump(27f, 9f) + hat * 0.42f * hump(41f, 6f)
            v.coerceIn(0f, 1f)
        }
        val wave = FloatArray(SoundMeter.WAVE) { i ->
            val p = i / SoundMeter.WAVE.toDouble() * 2 * PI
            val body = (0.3 + 0.5 * kick) * sin(p * 1.5) + 0.22 * sin(p * (3 + chance(note, 1) * 3) + time * 2) * sung + 0.12 * sin(p * 9 + time * 5) * (0.4 + snare)
            body.toFloat().coerceIn(-1f, 1f)
        }
        return SoundFrame(
            levels, wave, loud = min(1f, levels.average().toFloat() * 1.9f), bass = min(1f, 0.15f + kick),
            voice = min(1f, sung + snare * 0.2f), treble = min(1f, 0.1f + hat * 0.6f + snare * 0.4f), beats = beat.toInt(), quiet = false,
        )
    }

    /** A number from 0 to 1 that's always the same for the same [n] and [salt]. */
    private fun chance(n: Long, salt: Int): Float {
        var v = n * -0x61c8864680b583ebL + salt * 0x632be59bd9b4e019L
        v = (v xor (v ushr 30)) * -0x40a7b892e31b1a47L
        v = (v xor (v ushr 27)) * -0x6b2fb644ecceee15L
        return ((v xor (v ushr 31)) ushr 40).toFloat() / (1 shl 24)
    }
}
