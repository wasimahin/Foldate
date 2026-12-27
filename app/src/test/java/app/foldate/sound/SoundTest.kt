// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundTest {
    private val rate = 48_000
    private val noise = Random(4).let { r -> FloatArray(rate) { r.nextFloat() * 2 - 1 } }

    /** A drum on every beat, a bass, a few notes and a hiss. */
    private fun song(t: Double, bpm: Double = 112.0): Float {
        val b = t * bpm / 60
        val x = (b % 1.0) * 60 / bpm
        val kick = 0.6 * exp(-x * 14) * sin(2 * PI * (52 * x + 3.2 * (1 - exp(-x * 30))))
        val bass = 0.16 * sin(2 * PI * 82 * t)
        val note = listOf(220.0, 277.0, 330.0, 415.0)[(b * 2).toInt() % 4]
        val tune = 0.09 * sin(2 * PI * note * t) + 0.05 * sin(2 * PI * note * 2 * t) + 0.03 * sin(2 * PI * note * 5 * t)
        val hat = 0.05 * exp(-((b * 2) % 1.0) * 12) * noise[(t * rate).toInt() % rate]
        return (kick + bass + tune + hat).toFloat()
    }

    /** What Android's Visualizer would give at [at]: 8 bits, at [volume], or stretched to fill them when [stretched]. */
    private fun capture(at: Double, volume: Float = 1f, stretched: Boolean = false, sound: (Double) -> Float = { song(it) }): ByteArray {
        val x = FloatArray(1024) { sound(at + it / rate.toDouble()) }
        val gain = if (stretched) 1f / maxOf(1e-6f, x.maxOf { abs(it) }) else volume
        return ByteArray(1024) { ((x[it] * gain * 127).roundToInt().coerceIn(-128, 127) + 128).toByte() }
    }

    private fun listen(seconds: Double, meter: SoundMeter = SoundMeter(rate), from: Double = 0.0, stretched: Boolean = false, make: (Double) -> ByteArray): List<SoundFrame> =
        generateSequence(from) { it + 0.0167 }.takeWhile { it < from + seconds }.map { meter.read(make(it), 0.0167f, stretched) }.toList()

    @Test
    fun `a note shows where it belongs`() {
        for (hz in listOf(100.0, 440.0, 1_000.0, 3_000.0, 9_000.0)) {
            val f = listen(1.0) { t -> capture(t) { (0.5 * sin(2 * PI * hz * it)).toFloat() } }.last()
            val top = f.levels.indices.maxBy { f.levels[it] }
            assertEquals("$hz Hz", SoundMeter.place(hz.toFloat()) * SoundMeter.BANDS, top + 0.5f, 1.6f)
            // Far away from it there's nothing.
            assertTrue("$hz Hz", f.levels.filterIndexed { i, _ -> abs(i - top) > 14 }.all { it < 0.3f })
        }
    }

    @Test
    fun `places and pitches are each other's opposites`() {
        for (x in listOf(0f, 0.2f, 0.5f, 0.9f, 1f)) assertEquals(x, SoundMeter.place(SoundMeter.pitch(x)), 0.001f)
    }

    @Test
    fun `finds the beats, at any volume and stretched`() {
        for ((name, make) in listOf<Pair<String, (Double) -> ByteArray>>(
            "loud" to { t -> capture(t) }, "half" to { t -> capture(t, 0.3f) }, "low" to { t -> capture(t, 0.08f) }, "stretched" to { t -> capture(t, stretched = true) },
        )) {
            val frames = listen(16.0, stretched = name == "stretched", make = make)
            val found = frames.last().beats - frames[(4 / 0.0167).toInt()].beats
            println("$name: $found beats in 12 s, of ${(12 * 112 / 60.0).roundToInt()}")
            assertEquals(name, 12 * 112 / 60.0, found.toDouble(), if (name == "stretched") 4.0 else 2.0)
        }
    }

    @Test
    fun `never more than three beats a second`() {
        val frames = listen(10.0) { t -> capture(t) { song(it, bpm = 420.0) } }
        for (i in 60 until frames.size) assertTrue(frames[i].beats - frames[i - 59].beats <= 3)
    }

    @Test
    fun `looks the same at a lower volume`() {
        fun average(volume: Float): List<Double> {
            val f = listen(8.0) { t -> capture(t, volume) }.drop(240)
            return (0 until SoundMeter.BANDS).map { b -> f.map { it.levels[b] }.average() }
        }
        val loud = average(1f)
        val low = average(0.1f)
        val half = average(0.35f)
        println("loud " + loud.joinToString(" ") { "%.2f".format(it) })
        println("low  " + low.joinToString(" ") { "%.2f".format(it) })
        assertTrue(loud.zip(half).all { (a, b) -> abs(a - b) < 0.12 })
        // At a tenth, eight bits are only just enough.
        assertTrue(loud.zip(low).all { (a, b) -> abs(a - b) < 0.26 })
        // And there's something to see where this song has notes.
        assertTrue(loud.count { it > 0.15 } > 18)
    }

    @Test
    fun `follows when the volume is turned down`() {
        val meter = SoundMeter(rate)
        listen(6.0, meter) { capture(it) }
        val after = listen(6.0, meter, from = 6.0) { capture(it, 0.1f) }
        assertTrue(after.drop(240).map { it.levels.max() }.average() > 0.7)
    }

    @Test
    fun `silence is quiet, after a moment`() {
        val meter = SoundMeter(rate)
        assertFalse(listen(2.0, meter) { capture(it) }.last().quiet)
        val none = ByteArray(1024) { 128.toByte() }
        assertFalse(meter.read(none, 0.0167f).quiet)
        assertFalse("the gap between two songs isn't the end of the music", listen(1.5, meter) { none }.last().quiet)
        val after = listen(1.0, meter) { none }.last()
        assertTrue(after.quiet)
        assertTrue(after.levels.all { it == 0f })
    }

    @Test
    fun `numbers stay in their range`() {
        val frames = listen(3.0) { capture(it) } + listen(1.0) { ByteArray(1024) { i -> if (i / 7 % 2 == 0) 0 else -1 } } +
            (0..400).map { MadeUpSound.at(it * 0.031) }
        for (f in frames) {
            assertEquals(SoundMeter.BANDS, f.levels.size)
            assertEquals(SoundMeter.WAVE, f.wave.size)
            assertTrue((f.levels.toList() + listOf(f.loud, f.bass, f.voice, f.treble)).all { it in 0f..1f })
            assertTrue(f.wave.all { it in -1f..1f })
        }
    }

    private fun run(look: SoundLook, seconds: Float, motion: SoundMotion = SoundMotion(), sound: (Double) -> SoundFrame?): SoundMotion {
        repeat((seconds * 60).toInt()) { motion.step(sound(it / 60.0), 1 / 60f, look, 24, keep = 20) }
        return motion
    }

    @Test
    fun `punchy moves more than calm`() {
        fun travel(feel: Float): Float {
            val m = SoundMotion()
            var sum = 0f
            var last = 0f
            repeat(600) {
                m.step(MadeUpSound.at(it / 60.0), 1 / 60f, SoundLook(feel = feel), 24)
                sum += abs(m.bars[2] - last)
                last = m.bars[2]
            }
            return sum
        }
        assertTrue(travel(1f) > travel(0f) * 1.8f)
    }

    @Test
    fun `falls asleep in silence, unless it's to rest`() {
        for (quiet in listOf(WhenQuiet.HIDE, WhenQuiet.BACKGROUND)) {
            val m = run(SoundLook(quiet = quiet), 3f) { MadeUpSound.at(it) }
            assertFalse(m.asleep)
            // Or it would go on being drawn, unseen, for as long as the phone is open.
            assertTrue("$quiet", run(SoundLook(quiet = quiet), 8f, m) { null }.asleep)
        }
        assertFalse(run(SoundLook(quiet = WhenQuiet.REST), 8f) { null }.asleep)
    }

    @Test
    fun `caps stay above the bars`() {
        val m = SoundMotion()
        repeat(900) {
            m.step(MadeUpSound.at(it / 60.0), 1 / 60f, SoundLook(caps = true), 30, keep = 18)
            for (i in m.bars.indices) {
                assertTrue(m.caps[i] >= m.bars[i])
                assertTrue(m.bars[i] in 0f..1.01f)
            }
        }
        assertEquals(18, m.past.size)
        assertTrue(m.beats in 25..29)
    }

    @Test
    fun `a mirrored design has the bass in the middle`() {
        assertEquals(listOf(3, 2, 1, 0, 0, 1, 2, 3), (0 until 8).map { SoundMotion.index(it, 8, true) })
        assertEquals(listOf(2, 1, 0, 1, 2), (0 until 5).map { SoundMotion.index(it, 5, true) })
        assertEquals(4, SoundMotion.pieces(8, true))
        assertEquals(3, SoundMotion.pieces(5, true))
    }

    @Test
    fun `options survive being saved`() {
        val look = SoundLook(
            SoundDesign.RING, SoundPalette.CUSTOM, first = -123, second = null, spread = ColorSpread.LOUD, size = 0.2f, detail = 1f, thickness = 0f,
            strength = 0.7f, feel = 0.9f, part = SoundPart.VOICE, at = SoundAt.TOP, mirror = false, caps = true, glow = false,
            accent = SoundAccent.SPARKS, quiet = WhenQuiet.HIDE, beside = WhilePlaying.NOTHING,
        )
        assertEquals(look, SoundLook.of(look.fields().toMap()))
        assertEquals(SoundLook(), SoundLook.of(emptyMap()))
        assertEquals(SoundLook(), SoundLook.of(mapOf("design" to "HOLOGRAM", "size" to "NaN", "mirror" to "perhaps")))
    }

    @Test
    fun `curves go smoothly between the values and never beyond them`() {
        val values = floatArrayOf(0f, 1f, 0.2f, 0.9f)
        var before = SoundMesh.soft(values, 4, 0f)
        for (k in 0..300) {
            val now = SoundMesh.soft(values, 4, k / 100f)
            assertTrue("$now at $k", now in 0f..1f)
            assertTrue("a jump at $k", kotlin.math.abs(now - before) < 0.03f)
            before = now
        }
        assertEquals(0.5f, SoundMesh.soft(floatArrayOf(0.5f, 0.5f), 2, 0.7f), 0.0001f)
    }
}
