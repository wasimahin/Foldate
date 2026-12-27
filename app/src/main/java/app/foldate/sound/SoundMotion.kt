// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * How a design moves: [SoundFrame]s come in as they are, and what comes out rises quickly, falls the way things fall, and is
 * never still in the middle of a song. One for each place it's drawn; [step] it once for each picture.
 */
class SoundMotion {
    /** How far each piece of the design is out, from low notes to high. */
    var bars = FloatArray(0)
        private set
    var caps = FloatArray(0)
        private set
    private var speed = FloatArray(0)
    private var held = FloatArray(0)
    private var aim = FloatArray(0)
    val wave = FloatArray(SoundMeter.WAVE)

    /** From 0, nothing playing, to 1. */
    var active = 0f
        private set

    /** What the part of the music it follows is doing, smoothed. */
    var drive = 0f
        private set

    /** 1 on the beat, then gone in a fraction of a second. */
    var beat = 0f
        private set

    /** One more with every beat it has shown. */
    var beats = 0
        private set

    /** Moves on faster while the music is strong. */
    var flow = 0.0
        private set
    var time = 0.0
        private set
    private var seen = Int.MIN_VALUE

    /** The last few moments of [bars], newest first, for designs that show where it has been. */
    val past = ArrayDeque<FloatArray>()
    var pastOffset = 0f
        private set

    /** It has faded out, and nothing would change until there's sound again. */
    val asleep get() = active < 0.004f && drive < 0.004f && beat < 0.01f && bars.all { it < 0.004f }

    /** [count] is how many pieces the design is drawn with. [dt] in seconds. */
    fun step(frame: SoundFrame?, dt: Float, look: SoundLook, count: Int, keep: Int = 0) {
        time += dt
        val on = frame != null && !frame.quiet
        active += ((if (on) 1f else 0f) - active) * ease(dt, if (on) 0.16f else 0.6f)
        if (bars.size != count) {
            bars = FloatArray(count)
            caps = FloatArray(count)
            speed = FloatArray(count)
            held = FloatArray(count)
            aim = FloatArray(count)
            past.clear()
        }

        for (i in 0 until count) {
            val heard = if (on) shaped(heard(frame, look.part, i, count), look.strength) else 0f
            val rest = if (look.quiet == WhenQuiet.REST) resting((i + 0.5f) / count, time) * (1f - active) else 0f
            aim[i] = max(heard, rest)
        }
        together(aim)
        val rising = ease(dt, mix(0.085f, 0.008f, look.feel))
        val pull = mix(1.6f, 9f, look.feel)
        for (i in 0 until count) {
            if (aim[i] >= bars[i]) {
                bars[i] += (aim[i] - bars[i]) * rising
                speed[i] = 0.12f
            } else {
                speed[i] += pull * dt
                bars[i] = max(aim[i], bars[i] - speed[i] * dt)
            }
            if (bars[i] >= caps[i]) {
                caps[i] = bars[i]
                held[i] = CAP_HOLD
            } else if (held[i] > 0f) {
                held[i] -= dt
            } else {
                // Past the hold, this counts how long it has been falling.
                held[i] -= dt
                caps[i] = max(bars[i], caps[i] + held[i] * 2.4f * dt)
            }
        }

        val want = if (!on) 0f else shaped(
            when (look.part) {
                SoundPart.ALL -> 0.65f * frame.bass + 0.35f * frame.loud
                SoundPart.BASS -> frame.bass
                SoundPart.VOICE -> frame.voice
                SoundPart.TREBLE -> frame.treble
            },
            look.strength,
        )
        drive += (want - drive) * if (want > drive) rising else ease(dt, mix(0.5f, 0.13f, look.feel))
        flow += dt * (0.22f + 1.5f * drive * active)

        beat *= exp(-dt / 0.17f)
        if (on) {
            if (seen != Int.MIN_VALUE && frame.beats != seen) {
                beat = 1f
                beats++
            }
            seen = frame.beats
        }
        val follow = ease(dt, mix(0.05f, 0.004f, look.feel))
        for (i in wave.indices) wave[i] += ((if (on) wavePart(frame.wave, look.part, i) else 0f) - wave[i]) * follow

        if (keep > 0) {
            pastOffset += dt * PAST_A_SECOND * (0.35f + 0.65f * active)
            while (pastOffset >= 1f || past.isEmpty()) {
                past.addFirst(bars.copyOf())
                if (pastOffset >= 1f) pastOffset -= 1f
            }
            while (past.size > keep) past.removeLast()
        }
    }

    /** The wave, with only the low or the high part of it left. */
    private fun wavePart(w: FloatArray, part: SoundPart, i: Int): Float {
        if (part == SoundPart.ALL) return w[i]
        fun around(reach: Int): Float {
            var s = 0f
            for (k in -reach..reach) s += w[(i + k).coerceIn(0, w.size - 1)]
            return s / (2 * reach + 1)
        }
        return when (part) {
            SoundPart.BASS -> around(9)
            SoundPart.VOICE -> 1.5f * (around(1) - around(12))
            else -> 2.2f * (w[i] - around(3))
        }.coerceIn(-1f, 1f)
    }

    private fun heard(frame: SoundFrame, part: SoundPart, i: Int, count: Int): Float {
        val l = frame.levels
        val from = (part.from + (part.to - part.from) * i / count) * (l.size - 1)
        val to = (part.from + (part.to - part.from) * (i + 1) / count) * (l.size - 1)
        fun at(x: Float): Float {
            val k = floor(x).toInt().coerceIn(0, l.size - 1)
            return l[k] + (l[min(k + 1, l.size - 1)] - l[k]) * (x - k)
        }
        // The strongest of all that falls into this piece: a single note mustn't disappear among its neighbours.
        var most = at((from + to) / 2)
        var k = ceil(from).toInt()
        while (k < to) {
            most = max(most, l[k.coerceIn(0, l.size - 1)])
            k++
        }
        return most
    }

    companion object {
        private const val CAP_HOLD = 0.45f
        const val PAST_A_SECOND = 13f

        internal fun ease(dt: Float, over: Float) = 1f - exp(-dt / over)

        internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

        /** A little more contrast, and [strength], without ever hitting the ceiling hard. */
        internal fun shaped(x: Float, strength: Float): Float {
            val v = x.coerceIn(0f, 1f).pow(1.35f) * (0.45f + 1.1f * strength)
            return if (v <= 0.75f) v else 0.75f + 0.25f * (1f - exp(-(v - 0.75f) / 0.25f))
        }

        /** Its neighbours come along with a peak, so it's a hill and not a needle. */
        internal fun together(v: FloatArray) {
            val keep = if (v.size >= 24) 0.8f else if (v.size >= 12) 0.66f else 0.4f
            for (i in 1 until v.size) v[i] = max(v[i], v[i - 1] * keep)
            for (i in v.size - 2 downTo 0) v[i] = max(v[i], v[i + 1] * keep)
        }

        /** What it does while nothing plays: breathe. */
        internal fun resting(x: Float, time: Double): Float =
            (0.045 + 0.035 * sin(time * 0.9 - x * 2 * PI) + 0.02 * sin(time * 0.53 + x * 9)).toFloat()

        /** Where piece [i] of [n] is in [bars]: with [mirror], the low notes are in the middle and both sides are the same. */
        fun index(i: Int, n: Int, mirror: Boolean): Int = if (!mirror) i else abs(2 * i - (n - 1)) / 2

        /** How many different pieces that takes. */
        fun pieces(n: Int, mirror: Boolean): Int = if (mirror) (n + 1) / 2 else n

        /** Between [few] and [many], always even. */
        fun count(few: Int, many: Int, detail: Float): Int = (few + (many - few) * detail).roundToInt() / 2 * 2
    }
}
