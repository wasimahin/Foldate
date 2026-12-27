// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.sound

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.util.Log
import app.foldate.motion.blend
import app.foldate.motion.fade
import app.foldate.sound.SoundMotion.Companion.count
import app.foldate.sound.SoundMotion.Companion.index
import app.foldate.sound.SoundMotion.Companion.mix
import app.foldate.sound.SoundMotion.Companion.pieces
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws a [SoundLook]. All designs are light on a nearly black screen, so white text reads on them and an OLED screen stays
 * cool. Nothing flashes: a beat makes things bigger or sends something out, and never lights up the whole screen.
 */
class SoundPainter {
    val motion = SoundMotion()

    /** The colors, from one end to the other, in steps. */
    private val ramp = IntArray(RAMP)
    private var madeColors: IntArray? = null
    private var madeW = 0f
    private var madeH = 0f
    private val sky = Paint()
    private var night = Color.BLACK
    private var dawn = Color.BLACK
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val lights = Array(LIGHTS) { Paint().apply { blendMode = BlendMode.PLUS } }
    private val path = Path()
    private val mesh = SoundMesh()
    private val xs = FloatArray(STEPS + 1)
    private val tops = FloatArray(STEPS + 1)
    private val bottoms = FloatArray(STEPS + 1)
    private val field = Paint().apply { blendMode = BlendMode.PLUS }
    private var made: SoundDesign? = null
    private var shader: RuntimeShader? = null
    private val sixteen = FloatArray(16)
    private val sparks = ArrayList<Spark>()
    private var sparked = 0
    private val rings = ArrayDeque<Float>()

    /** Where the dots that aren't lit go. */
    private var dim = FloatArray(0)

    /** The design, and once more, small and blurred, for the light around it. */
    private val real = RenderNode("design").apply { setUseCompositingLayer(true, null) }
    private val haze = RenderNode("glow")
    private var hazeBlur = 0f

    /** How round the screen's corners are, in pixels; null for about what most have. */
    var corner: Float? = null

    private class Spark(var x: Float, var y: Float, var vx: Float, var vy: Float, val size: Float, val hue: Float, var age: Float = 0f)

    /** The wallpaper's three colors, for [SoundPalette.WALLPAPER]. */
    var wallpaper = intArrayOf(0xFF7C9BFF.toInt(), 0xFF9BC7FF.toInt(), 0xFFC4A8FF.toInt())
        set(value) {
            // They're picked to be dark behind text; as light, they need to shine.
            field = IntArray(3) { bright(value[it]) }
            madeColors = null
        }

    fun colors(look: SoundLook): IntArray = when (look.palette) {
        SoundPalette.WALLPAPER -> wallpaper
        SoundPalette.CUSTOM -> (look.first ?: SoundLook.FIRST).let { a -> (look.second ?: SoundLook.SECOND).let { b -> intArrayOf(a, between(a, b, 0.5f), b) } }
        else -> look.palette.colors!!
    }

    private fun prepare(look: SoundLook, w: Float, h: Float) {
        val colors = colors(look)
        val same = madeColors?.contentEquals(colors) == true
        if (!same) {
            for (i in 0 until RAMP) {
                val t = i / (RAMP - 1f) * (colors.size - 1)
                val k = min(floor(t).toInt(), colors.size - 2)
                ramp[i] = between(colors[k], colors[k + 1], t - k)
            }
            madeColors = colors
        }
        if (!same || w != madeW || h != madeH) {
            madeW = w
            madeH = h
            night = blend(colors[1], Color.BLACK, 0.975f)
            dawn = blend(colors[0], Color.BLACK, 0.93f)
            sky.shader = LinearGradient(0f, 0f, 0f, h, night, dawn, Shader.TileMode.CLAMP)
            for (i in 0 until LIGHTS) {
                val c = ramp[i * (RAMP - 1) / (LIGHTS - 1)]
                lights[i].shader = RadialGradient(
                    0f, 0f, 1f, intArrayOf(fade(c, 0.85f), fade(c, 0.5f), fade(c, 0.13f), fade(c, 0f)), floatArrayOf(0f, 0.34f, 0.7f, 1f), Shader.TileMode.CLAMP,
                )
            }
        }
        if (made != look.design) {
            made = look.design
            shader = source(look.design)?.let { src ->
                runCatching { RuntimeShader(src) }.onFailure { Log.w("FoldateSound", "${look.design}: ${it.message}") }.getOrNull()
            }
            sparks.clear()
            rings.clear()
        }
    }

    /** Moves on by [dt] seconds and draws it over the whole of [w] by [h]. */
    fun draw(canvas: Canvas, w: Float, h: Float, look: SoundLook, frame: SoundFrame?, dt: Float) {
        prepare(look, w, h)
        val u = min(w, h * 0.7f)
        val n = when (look.design) {
            SoundDesign.BARS -> count(8, 44, look.detail)
            SoundDesign.DOTS -> count(10, 30, look.detail)
            SoundDesign.LINE, SoundDesign.ORB, SoundDesign.EDGE -> 16
            SoundDesign.WAVES -> (2 + 4 * look.detail).roundToInt()
            SoundDesign.RIDGES -> 44
            SoundDesign.RING -> count(36, 140, look.detail)
            SoundDesign.BLOOM -> (3 + 5 * look.detail).roundToInt()
        }
        val rows = (8 + 16 * look.detail).roundToInt()
        val mirror = look.mirror && look.design.mirrors
        // The shaders mirror it themselves.
        val own = if (n == 16) n else pieces(n, mirror)
        motion.step(frame, dt, look, own, keep = if (look.design == SoundDesign.RIDGES) rows + 1 else 0)
        canvas.drawRect(0f, 0f, w, h, sky)

        val still = when (look.quiet) {
            WhenQuiet.REST -> mix(0.5f, 1f, motion.active)
            WhenQuiet.HIDE -> motion.active
            // Fades as a whole, over the background.
            WhenQuiet.BACKGROUND -> 1f
        }
        if (still < 0.004f) return
        val y = when (if (look.design.home == null) SoundAt.MIDDLE else look.at) {
            SoundAt.TOP -> h * if (round(look)) 0.27f else 0.06f
            SoundAt.MIDDLE -> h * 0.5f
            SoundAt.BOTTOM -> h * if (round(look)) 0.73f else 0.94f
        }
        val save = canvas.save()
        if (look.accent == SoundAccent.BUMP) {
            val by = 1f + 0.075f * motion.beat
            canvas.scale(by, by, w / 2, y)
        }
        val d = Drawing(canvas, w, h, u, y, look, still, mirror, n)
        when (look.design) {
            SoundDesign.BARS -> glowing(d) { bars(it) }
            SoundDesign.DOTS -> glowing(d) { dots(it) }
            SoundDesign.LINE -> glowing(d) { line(it) }
            SoundDesign.WAVES -> glowing(d) { waves(it) }
            SoundDesign.RIDGES -> glowing(d) { ridges(it, rows) }
            SoundDesign.RING -> glowing(d) { ring(it) }
            // These are made of light already.
            SoundDesign.ORB -> orb(d)
            SoundDesign.EDGE -> edge(d)
            SoundDesign.BLOOM -> bloom(d)
        }
        canvas.restoreToCount(save)
        when (look.accent) {
            SoundAccent.RINGS -> rings(d, dt)
            SoundAccent.SPARKS -> sparks(d, dt)
            else -> Unit
        }
    }

    /** Draws [design] with soft light around it: worked out once, then drawn small and blurred, and as it is on top. */
    private inline fun glowing(d: Drawing, design: (Drawing) -> Unit) {
        if (!d.look.glow || !d.canvas.isHardwareAccelerated) return design(d)
        val w = d.w.roundToInt()
        val h = d.h.roundToInt()
        real.setPosition(0, 0, w, h)
        design(d.on(real.beginRecording(w, h)))
        real.endRecording()

        haze.setPosition(0, 0, (w * HAZE).roundToInt(), (h * HAZE).roundToInt())
        val blur = d.u * HAZE * 0.026f
        if (blur != hazeBlur && blur > 0f) {
            hazeBlur = blur
            haze.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL))
        }
        val small = haze.beginRecording()
        small.scale(HAZE, HAZE)
        small.drawRenderNode(real)
        haze.endRecording()
        // Stronger while the music is.
        haze.alpha = 0.55f + 0.45f * motion.drive
        val save = d.canvas.save()
        d.canvas.scale(1 / HAZE, 1 / HAZE)
        d.canvas.drawRenderNode(haze)
        d.canvas.restoreToCount(save)
        d.canvas.drawRenderNode(real)
    }

    private class Drawing(
        val canvas: Canvas, val w: Float, val h: Float, val u: Float, val y: Float, val look: SoundLook,
        /** How bright: less while nothing plays. */
        val light: Float,
        val mirror: Boolean, val n: Int,
    ) {
        fun on(other: Canvas) = Drawing(other, w, h, u, y, look, light, mirror, n)
    }

    private fun round(look: SoundLook) = look.design == SoundDesign.RING || look.design == SoundDesign.ORB

    /** The color for a piece at [x] from 0, the lowest, to 1, that's [level] strong. */
    private fun color(look: SoundLook, x: Float, level: Float): Int = when (look.spread) {
        ColorSpread.ACROSS -> at(x)
        ColorSpread.LOUD -> at(level * 1.15f)
        ColorSpread.TIME -> at(there(x * 0.45f + (motion.time * 0.045).toFloat()))
    }

    private fun at(x: Float) = ramp[(x.coerceIn(0f, 1f) * (RAMP - 1)).roundToInt()]

    /** There and back again, without a jump. */
    private fun there(x: Float): Float = 1f - abs(1f - 2f * (x - floor(x)))

    private fun bars(d: Drawing) = with(d) {
        val side = w * 0.07f
        val pitch = (w - 2 * side) / n
        val wide = pitch * mix(0.22f, 0.86f, look.thickness)
        val tall = min(h * 0.8f, u * mix(0.35f, 1.5f, look.size)) * if (look.at == SoundAt.MIDDLE) 0.62f else 1f
        // From quiet to loud, each bar runs through the colors itself.
        val along = if (look.spread == ColorSpread.LOUD) {
            when (look.at) {
                SoundAt.BOTTOM -> LinearGradient(0f, y, 0f, y - tall, madeColors!!, null, Shader.TileMode.CLAMP)
                SoundAt.TOP -> LinearGradient(0f, y, 0f, y + tall, madeColors!!, null, Shader.TileMode.CLAMP)
                SoundAt.MIDDLE -> LinearGradient(0f, y, 0f, y - tall, madeColors!!, null, Shader.TileMode.MIRROR)
            }
        } else null
        fill.shader = along
        for (i in 0 until n) {
            val k = index(i, n, mirror)
            val v = motion.bars[k]
            val x = side + pitch * (i + 0.5f)
            val high = max(wide, tall * v)
            fill.color = fade(if (along != null) Color.BLACK else color(look, k / (motion.bars.size - 1f), v), light * (0.55f + 0.45f * min(1f, v * 2)))
            val (top, bottom) = when (look.at) {
                SoundAt.BOTTOM -> y - high to y
                SoundAt.TOP -> y to y + high
                SoundAt.MIDDLE -> y - high to y + high
            }
            canvas.drawRoundRect(x - wide / 2, top, x + wide / 2, bottom, wide / 2, wide / 2, fill)
        }
        fill.shader = null
        if (!look.caps) return@with
        val thin = max(wide * 0.22f, u * 0.005f)
        for (i in 0 until n) {
            val k = index(i, n, mirror)
            val v = motion.caps[k]
            if (tall * v < wide * 1.2f) continue
            val x = side + pitch * (i + 0.5f)
            fill.color = fade(blend(color(look, k / (motion.bars.size - 1f), v), Color.WHITE, 0.45f), light * 0.95f)
            val far = tall * v + thin * 2.6f
            if (look.at != SoundAt.TOP) canvas.drawRoundRect(x - wide / 2, y - far - thin / 2, x + wide / 2, y - far + thin / 2, thin / 2, thin / 2, fill)
            if (look.at != SoundAt.BOTTOM) canvas.drawRoundRect(x - wide / 2, y + far - thin / 2, x + wide / 2, y + far + thin / 2, thin / 2, thin / 2, fill)
        }
    }

    private fun dots(d: Drawing) = with(d) {
        val side = w * 0.07f
        val pitch = (w - 2 * side) / n
        val r = pitch * mix(0.16f, 0.46f, look.thickness)
        val tall = min(h * 0.84f, u * mix(0.4f, 1.6f, look.size) * 0.85f)
        val middle = look.at == SoundAt.MIDDLE
        val rows = max(3, (tall / pitch / if (middle) 2 else 1).roundToInt())
        if (dim.size < rows * 4) dim = FloatArray(rows * 4)
        for (i in 0 until n) {
            val k = index(i, n, mirror)
            val x = side + pitch * (i + 0.5f)
            val far = motion.bars[k] * rows
            val cap = if (look.caps) floor(motion.caps[k] * rows).toInt() else -1
            var dims = 0
            for (row in 0 until rows) {
                val on = (far - row).coerceIn(0f, 1f)
                val c = color(look, k / (motion.bars.size - 1f), (row + 0.5f) / rows)
                val shine = max(on, if (row == cap && cap > 0) 0.9f else 0f)
                val size = r * (0.62f + 0.38f * shine)
                for (way in if (middle) -1..1 step 2 else 0..0) {
                    val cy = when {
                        middle -> y + way * pitch * (row + 0.5f)
                        look.at == SoundAt.BOTTOM -> y - pitch * (row + 0.5f)
                        else -> y + pitch * (row + 0.5f)
                    }
                    if (shine == 0f && look.spread != ColorSpread.LOUD) {
                        dim[dims++] = x
                        dim[dims++] = cy
                        continue
                    }
                    fill.color = fade(c, light * (0.11f + 0.89f * shine))
                    canvas.drawCircle(x, cy, size, fill)
                }
            }
            if (dims > 0) {
                stroke.color = fade(color(look, k / (motion.bars.size - 1f), 0f), light * 0.11f)
                stroke.strokeWidth = r * 2 * 0.62f
                canvas.drawPoints(dim, 0, dims, stroke)
            }
        }
    }

    private fun line(d: Drawing) = with(d) {
        val points = mix(18f, 96f, look.detail).roundToInt()
        val high = u * mix(0.12f, 0.62f, look.size) * (0.45f + 1.1f * look.strength)
        val y = when (look.at) {
            SoundAt.TOP -> h * 0.18f
            SoundAt.MIDDLE -> y
            SoundAt.BOTTOM -> h * 0.82f
        }
        val v = FloatArray(points + 1) { k ->
            val t = k / points.toFloat()
            // Fastened at both ends.
            val free = sin(PI * t).toFloat().pow(0.7f)
            val at = t * (SoundMeter.WAVE - 1)
            val i = min(at.toInt(), SoundMeter.WAVE - 2)
            val rest = if (look.quiet == WhenQuiet.HIDE) 0f else 0.045f * sin(t * 9 - motion.time * 1.1).toFloat() * (1f - motion.active)
            (motion.wave[i] + (motion.wave[i + 1] - motion.wave[i]) * (at - i) + rest) * free
        }
        path.rewind()
        smooth(points + 1) { k -> w * k / points to y - v[k] * high }
        across(d, 0f, w)
        val thin = u * mix(0.004f, 0.03f, look.thickness)
        stroke.strokeWidth = thin
        stroke.alpha = (255 * light).roundToInt()
        canvas.drawPath(path, stroke)
        stroke.shader = null
    }

    private fun waves(d: Drawing) = with(d) {
        val y = when (look.at) {
            SoundAt.TOP -> h * 0.2f
            SoundAt.MIDDLE -> y
            SoundAt.BOTTOM -> h * 0.8f
        }
        val high = u * mix(0.24f, 0.95f, look.size)
        for (j in 0 until n) {
            val v = motion.bars[j]
            val x = j / max(1f, n - 1f)
            val c = color(look, x, v)
            // The low ones are long and slow, the high ones short and quick.
            val turns = 1.0 + 0.55 * j
            val go = motion.flow * (0.9 + 0.35 * j) * (if (j % 2 == 0) 1 else -1) + j * 1.7
            val tall = high * (0.06f + 0.94f * v) * (1f - 0.35f * x)
            for (k in 0..STEPS) {
                val t = k / STEPS.toFloat()
                xs[k] = w * t
                val free = (4 * t * (1 - t)).pow(2.2f) * tall
                val s = sin(t * 2 * PI * turns + go) * 0.62 + sin(t * 2 * PI * turns * 0.53 - go * 0.7 + j) * 0.38
                tops[k] = y - free * (0.5f + 0.5f * s.toFloat())
                bottoms[k] = tops[k] + free
            }
            mesh.clear()
            mesh.fill(STEPS + 1, xs, tops, bottoms, fade(c, light * (0.24f + 0.2f * v)))
            val edge = fade(c, light * (0.45f + 0.45f * v))
            mesh.line(STEPS + 1, xs, tops, u * 0.005f, edge)
            mesh.line(STEPS + 1, xs, bottoms, u * 0.005f, edge)
            mesh.draw(canvas)
        }
    }

    private fun ridges(d: Drawing, rows: Int) = with(d) {
        val area = min(h * 0.62f, u * mix(0.55f, 1.25f, look.size))
        val front = when (look.at) {
            SoundAt.TOP -> h * 0.05f + area
            SoundAt.MIDDLE -> h * 0.5f + area * 0.56f
            SoundAt.BOTTOM -> h * 0.95f
        }
        val high = area * mix(0.16f, 0.42f, look.size)
        val side = w * 0.07f
        val thin = u * mix(0.0028f, 0.013f, look.thickness)
        val past = motion.past
        val free = FloatArray(STEPS + 1) { sin(PI * it / STEPS).toFloat().coerceAtLeast(0f).pow(if (mirror) 1.1f else 0.9f) }
        val spread = FloatArray(n)
        mesh.clear()
        for (row in min(rows, past.size) - 1 downTo 0) {
            val v = past[row]
            val back = (row + motion.pastOffset) / rows
            if (back >= 1f) continue
            // Further away: higher up and closer together.
            val base = front - area * 0.82f * (1f - (1f - back).pow(1.35f))
            val near = 1f - 0.4f * back
            val x0 = w / 2 - (w / 2 - side) * mix(1f, 0.86f, back)
            val x1 = w - x0
            for (i in 0 until n) spread[i] = v[min(index(i, n, mirror), v.size - 1)]
            for (k in 0..STEPS) {
                val t = k / STEPS.toFloat()
                xs[k] = x0 + (x1 - x0) * t
                tops[k] = base - high * near * free[k] * SoundMesh.soft(spread, n, t * (n - 1))
                bottoms[k] = base
            }
            val gone = min(1f, (1f - back) * 3f) * min(1f, (row + motion.pastOffset) * 1.5f + 0.25f)
            // What's behind it stays hidden.
            val behind = blend(night, dawn, (base / h).coerceIn(0f, 1f))
            mesh.fill(STEPS + 1, xs, tops, bottoms, behind)
            val c = color(look, back, v.max())
            mesh.line(STEPS + 1, xs, tops, thin * near, fade(c, light * gone * (0.35f + 0.65f * (1f - back))))
        }
        mesh.draw(canvas)
    }

    private fun radius(d: Drawing) = d.u * mix(0.2f, 0.4f, d.look.size)

    private fun ring(d: Drawing) = with(d) {
        val r = radius(d) * (1f + 0.05f * motion.drive)
        val far = min(w * 0.49f - r, u * 0.27f).coerceAtLeast(u * 0.06f)
        val thin = (2 * PI * r / n).toFloat() * mix(0.18f, 0.72f, look.thickness)
        // The low notes at the bottom.
        val turn = if (mirror) PI / 2 else motion.flow * 0.12 - PI / 2
        for (i in 0 until n) {
            val k = index(i, n, mirror)
            val v = motion.bars[k]
            val a = (i + 0.5) / n * 2 * PI + turn
            val c = cos(a).toFloat()
            val s = sin(a).toFloat()
            stroke.color = fade(color(look, k / (motion.bars.size - 1f), v), light * (0.5f + 0.5f * min(1f, v * 2)))
            stroke.strokeWidth = thin
            val to = r + far * v
            canvas.drawLine(w / 2 + c * r, y - s * r, w / 2 + c * to, y - s * to, stroke)
        }
    }

    /** What both shaders need. */
    private fun feed(d: Drawing, sh: RuntimeShader) = with(d) {
        for (i in 0 until 16) sixteen[i] = motion.bars[i]
        sh.setFloatUniform("size", w, h)
        sh.setFloatUniform("levels", sixteen)
        sh.setFloatUniform("mirror", if (mirror) 1f else 0f)
        sh.setFloatUniform("light", light)
        sh.setFloatUniform("glow", if (look.glow) 1f else 0f)
        sh.setFloatUniform("t", (motion.flow % 3_600.0).toFloat())
        // The colors go by the place, by how strong it is there, or by the time.
        sh.setFloatUniform("spread", if (look.spread == ColorSpread.LOUD) 1f else 0f)
        sh.setFloatUniform("shift", if (look.spread == ColorSpread.TIME) ((motion.time * 0.045) % 1.0).toFloat() else -1f)
        val c = madeColors!!
        sh.setColorUniform("a", c[0])
        sh.setColorUniform("b", c[1])
        sh.setColorUniform("c", c[2])
        field.shader = sh
    }

    private fun orb(d: Drawing) = with(d) {
        val sh = shader ?: return@with
        feed(d, sh)
        val r = radius(d) * (0.94f + 0.12f * motion.drive)
        sh.setFloatUniform("center", w / 2, y)
        sh.setFloatUniform("r", r)
        sh.setFloatUniform("wild", mix(0.12f, 0.62f, look.detail))
        sh.setFloatUniform("pulse", motion.drive)
        val reach = r * 2.3f
        canvas.drawRect(max(0f, w / 2 - reach), max(0f, y - reach), min(w, w / 2 + reach), min(h, y + reach), field)
    }

    private fun edge(d: Drawing) = with(d) {
        val sh = shader ?: return@with
        feed(d, sh)
        val wide = u * mix(0.03f, 0.2f, look.size)
        sh.setFloatUniform("wide", wide)
        sh.setFloatUniform("thin", u * mix(0.003f, 0.022f, look.thickness))
        sh.setFloatUniform("corner", corner ?: (w * 0.09f))
        // Only along the edge: the middle stays black, and costs nothing.
        val reach = min(wide * 5.5f, min(w, h) / 2)
        canvas.drawRect(0f, 0f, w, reach, field)
        canvas.drawRect(0f, h - reach, w, h, field)
        canvas.drawRect(0f, reach, reach, h - reach, field)
        canvas.drawRect(w - reach, reach, w, h - reach, field)
    }

    private fun bloom(d: Drawing) = with(d) {
        for (i in 0 until n) {
            val v = motion.bars[i]
            val x = i / (n - 1f)
            val s = i * 2.399
            // Each wanders around its own place; the low ones are large and near the bottom.
            val cx = w * (0.5 + 0.34 * sin(s * 1.7 + motion.flow * 0.21) + 0.14 * sin(motion.flow * 0.37 + s))
            val cy = h * (0.84 - 0.68 * x + 0.1 * sin(motion.flow * 0.29 + s * 2.3))
            val r = u * mix(0.3f, 0.85f, look.size) * (1.15f - 0.55f * x) * (0.55f + 0.75f * v)
            val which = when (look.spread) {
                ColorSpread.ACROSS -> x
                ColorSpread.LOUD -> v
                ColorSpread.TIME -> there(x * 0.45f + (motion.time * 0.045).toFloat())
            }
            light(canvas, cx.toFloat(), cy.toFloat(), r, which, light * (0.12f + 0.66f * v))
            if (look.glow) light(canvas, cx.toFloat(), cy.toFloat(), r * 0.55f, which, light * 0.35f * v)
        }
    }

    private fun light(canvas: Canvas, x: Float, y: Float, r: Float, which: Float, alpha: Float) {
        val paint = lights[(which.coerceIn(0f, 1f) * (LIGHTS - 1)).roundToInt()]
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.scale(r, r)
        canvas.drawCircle(0f, 0f, 1f, paint)
        canvas.restoreToCount(save)
    }

    /** Circles that leave on the beat and fade on their way out. */
    private fun rings(d: Drawing, dt: Float) = with(d) {
        if (sparked != motion.beats) {
            sparked = motion.beats
            rings.addFirst(0f)
            while (rings.size > 6) rings.removeLast()
        }
        val from = if (round(look)) radius(d) else u * 0.04f
        val y = middle(d)
        for (i in rings.indices) {
            val age = rings[i] + dt / 1.5f
            rings[i] = age
            if (age >= 1f) continue
            val out = 1f - (1f - age).pow(2.2f)
            stroke.color = fade(color(look, age, 1f - age), light * (1f - age).pow(1.6f) * 0.7f)
            stroke.strokeWidth = u * 0.008f * (1f - 0.7f * age)
            canvas.drawCircle(w / 2, y, from + (u * 0.95f - from) * out, stroke)
        }
        while (rings.isNotEmpty() && rings.last() >= 1f) rings.removeLast()
    }

    /** Small lights that jump out on the beat. */
    private fun sparks(d: Drawing, dt: Float) = with(d) {
        if (sparked != motion.beats) {
            sparked = motion.beats
            val y = middle(d)
            repeat(16) { i ->
                if (sparks.size >= MOST_SPARKS) return@repeat
                fun roll(salt: Int) = part(sin((sparked * 131 + i * 17 + salt * 59) * 12.9898) * 43758.5453)
                val x = roll(1)
                val push = 0.35f + 0.75f * roll(2)
                sparks += if (round(look)) {
                    val a = roll(3) * 2 * PI
                    val r = radius(d)
                    Spark(w / 2 + r * cos(a).toFloat(), y + r * sin(a).toFloat(), cos(a).toFloat() * push, sin(a).toFloat() * push, roll(4), x)
                } else {
                    val way = when (look.at.takeIf { look.design.home != null }) {
                        SoundAt.TOP -> 1f
                        SoundAt.MIDDLE -> if (i % 2 == 0) 1f else -1f
                        else -> -1f
                    }
                    Spark(w * (0.08f + 0.84f * x), if (look.design.home == null) h else y, (roll(3) - 0.5f) * 0.25f, way * push * 1.25f, roll(4), abs(2 * x - 1))
                }
            }
        }
        val slow = exp(-dt * 1.3f)
        val gone = sparks.iterator()
        while (gone.hasNext()) {
            val s = gone.next()
            s.age += dt / (0.9f + 0.9f * s.size)
            if (s.age >= 1f) {
                gone.remove()
                continue
            }
            s.vx *= slow
            s.vy *= slow
            s.x += s.vx * u * dt
            s.y += s.vy * u * dt
            val a = light * (1f - s.age).pow(1.3f)
            val r = u * (0.0035f + 0.0065f * s.size)
            light(canvas, s.x, s.y, r * 6f, s.hue, a * 0.6f)
            fill.color = fade(blend(at(s.hue), Color.WHITE, 0.4f), a)
            canvas.drawCircle(s.x, s.y, r, fill)
        }
    }

    private fun middle(d: Drawing): Float = when (d.look.design) {
        SoundDesign.LINE, SoundDesign.WAVES -> when (d.look.at) {
            SoundAt.TOP -> d.h * 0.19f
            SoundAt.MIDDLE -> d.y
            SoundAt.BOTTOM -> d.h * 0.81f
        }
        else -> d.y
    }

    private fun part(x: Double): Float = (x - floor(x)).toFloat()

    /** The colors from left to right, for one long line. */
    private fun across(d: Drawing, from: Float, to: Float) {
        val c = when (d.look.spread) {
            ColorSpread.ACROSS -> madeColors!!
            ColorSpread.LOUD -> at(motion.drive * 1.15f).let { intArrayOf(it, it) }
            ColorSpread.TIME -> IntArray(5) { color(d.look, it / 4f, 1f) }
        }
        stroke.shader = LinearGradient(from, 0f, to, 0f, c, null, Shader.TileMode.CLAMP)
        stroke.color = Color.BLACK
    }

    /** A soft line through [n] points, added to [path]. */
    private inline fun smooth(n: Int, point: (Int) -> Pair<Float, Float>) {
        var (px, py) = point(0)
        path.moveTo(px, py)
        for (k in 1 until n) {
            val (x, y) = point(k)
            path.quadTo(px, py, (px + x) / 2, (py + y) / 2)
            px = x
            py = y
        }
        path.lineTo(px, py)
    }

    companion object {
        private const val RAMP = 64
        private const val LIGHTS = 9
        private const val STEPS = 132
        private const val MOST_SPARKS = 90
        private const val HAZE = 0.4f

        /** At least bright enough to be a light. */
        private fun bright(color: Int): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            hsv[1] = min(hsv[1], 0.72f)
            hsv[2] = max(hsv[2], 0.92f)
            return Color.HSVToColor(hsv)
        }

        /** Between two colors as light mixes, which doesn't go grey in the middle. */
        private fun between(a: Int, b: Int, t: Float): Int {
            fun one(x: Int, y: Int) = ((x / 255f).pow(2.2f) * (1 - t) + (y / 255f).pow(2.2f) * t).pow(1 / 2.2f).times(255).roundToInt().coerceIn(0, 255)
            return Color.rgb(one(Color.red(a), Color.red(b)), one(Color.green(a), Color.green(b)), one(Color.blue(a), Color.blue(b)))
        }

        private fun source(design: SoundDesign): String? = when (design) {
            SoundDesign.ORB -> HEAD + ORB
            SoundDesign.EDGE -> HEAD + EDGE
            else -> null
        }

        private const val HEAD = """
            uniform float2 size;
            uniform float levels[16];
            uniform float mirror;
            uniform float light;
            uniform float glow;
            uniform float t;
            uniform float spread;
            uniform float shift;
            layout(color) uniform half4 a;
            layout(color) uniform half4 b;
            layout(color) uniform half4 c;
            // How strong it is at x, from 0 for the lowest notes to 1. Not mirrored, both ends meet.
            float level(float x) {
                float v = 0.0;
                float all = 0.0001;
                float at = mirror > 0.5 ? x * 15.0 : x * 16.0;
                for (int i = 0; i < 16; i++) {
                    float d = abs(at - float(i));
                    if (mirror < 0.5) d = min(d, 16.0 - d);
                    float n = max(0.0, 1.0 - d * 0.62);
                    n = n * n * (3.0 - 2.0 * n);
                    v += levels[i] * n;
                    all += n;
                }
                return v / all;
            }
            float3 ramp(float x) { return x < 0.5 ? mix(float3(a.rgb), float3(b.rgb), x * 2.0) : mix(float3(b.rgb), float3(c.rgb), x * 2.0 - 1.0); }
            float3 hue(float x, float v) {
                float q = mirror > 0.5 ? x : 1.0 - abs(1.0 - 2.0 * x);
                if (spread > 0.5) q = clamp(v * 1.15, 0.0, 1.0);
                if (shift >= 0.0) q = 1.0 - abs(1.0 - 2.0 * fract(q * 0.45 + shift));
                return ramp(q);
            }
            float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
            // Added to what's there. Dither hides the steps between dark shades.
            half4 finish(float3 col, float2 p) {
                col = col * light + (hash(p) - 0.5) / 255.0;
                return half4(half3(clamp(col, 0.0, 1.0)), 0.0);
            }
        """

        /** A drop of light: brightest at its rim, clear in the middle, where the clock may be. */
        private const val ORB = """
            uniform float2 center;
            uniform float r;
            uniform float wild;
            uniform float pulse;
            half4 main(float2 p) {
                float2 q = p - center;
                float d = length(q) / r;
                float turn = atan(q.x, q.y) / 3.14159265;
                float x = mirror > 0.5 ? abs(turn) : turn * 0.5 + 0.5;
                float v = level(x);
                float swim = 0.018 * sin(turn * 9.42 + t * 1.3) + 0.014 * sin(turn * 15.7 - t * 1.9);
                float rim = 0.84 + swim + wild * v;
                float s = d / rim;
                float inside = smoothstep(1.012, 0.988, s);
                float3 col = hue(x, v);
                // Light runs round inside it, slowly.
                float drift = 0.5 + 0.5 * sin(turn * 6.283 + d * 3.0 - t * 0.9);
                float3 other = hue(fract(x * 0.6 + 0.35), v);
                float3 body = mix(col, other, 0.45 * drift);
                float3 lit = body * inside * (0.05 + 0.1 * pulse + (0.6 + 0.3 * v) * pow(min(s, 1.0), 5.0));
                lit += mix(col, float3(1.0), 0.35) * inside * smoothstep(0.93, 1.0, s) * (0.35 + 0.5 * v);
                float out1 = max(s - 1.0, 0.0);
                lit += col * (1.0 - inside) * glow * (0.42 * exp(-out1 * 9.0) + 0.16 * exp(-out1 * 3.2)) * (0.45 + 0.9 * v);
                // Gone before the edge of what's drawn.
                lit *= smoothstep(2.28, 1.7, d);
                return finish(lit, p);
            }
        """

        private const val EDGE = """
            uniform float wide;
            uniform float thin;
            uniform float corner;
            half4 main(float2 p) {
                float2 from = p - size * 0.5;
                float2 q = abs(from) - (size * 0.5 - corner);
                float d = corner - (length(max(q, 0.0)) + min(max(q.x, q.y), 0.0));
                // The way round, from the middle of the bottom; the long sides get their share.
                float turn = atan(from.x / size.x, from.y / size.y) / 3.14159265;
                float x = mirror > 0.5 ? abs(turn) : turn * 0.5 + 0.5;
                float v = level(x);
                float in1 = max(d, 0.0);
                float core = smoothstep(thin * (0.7 + 1.5 * v) + 1.5, thin * (0.7 + 1.5 * v) - 0.5, in1);
                float near = exp(-in1 / (wide * (0.16 + 0.5 * v)));
                float far = exp(-in1 / (wide * (0.4 + 1.3 * v)));
                float3 col = hue(x, v);
                float3 lit = mix(col, float3(1.0), 0.3) * core * (0.45 + 0.55 * v);
                lit += col * (near * (0.12 + 0.5 * v) + far * 0.42 * v) * (0.35 + 0.65 * glow);
                // Outside a round corner there's no screen, or shouldn't seem to be.
                lit *= smoothstep(-1.5, 0.5, d);
                return finish(lit, p);
            }
        """
    }
}
