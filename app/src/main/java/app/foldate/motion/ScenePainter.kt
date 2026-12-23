// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.util.Log
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The always-on cover screen's built-in animations. Each is a function of time alone, so one can start anywhere, run at
 * any frame rate and be drawn small in Foldate's settings. All are dark, so white text reads on them and an OLED screen
 * stays cool.
 *
 * Particles are drawn as shapes; the light fields (aurora, silk, lava) are small shaders.
 */
class ScenePainter {
    private class Shades(val top: Int, val bottom: Int, val a: Int, val b: Int, val c: Int) {
        val all = intArrayOf(a, b, c)
    }

    /** One star, drop, flake or firefly: where it starts and how it differs from the others, each from 0 to 1. */
    private class Speck(val x: Float, val y: Float, val depth: Float, val phase: Float, val rate: Float)

    private var madeScene: AlwaysScene? = null
    private var madeTint: Int? = null
    private var madeW = 0f
    private var madeH = 0f
    private var shades = shadesOf(AlwaysScene.AURORA, null)
    private var specks = emptyList<Speck>()
    private val sky = Paint()
    private val glow = Array(3) { Paint().apply { blendMode = BlendMode.PLUS } }
    private val layer = Array(WAVES) { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private val field = Paint()
    private var shader: RuntimeShader? = null
    private val blobs = FloatArray(LAVA_BLOBS * 3)

    private fun prepare(scene: AlwaysScene, tint: Int?, w: Float, h: Float) {
        if (scene == madeScene && tint == madeTint && w == madeW && h == madeH) return
        if (scene != madeScene) {
            specks = Random(scene.ordinal + 7).let { r ->
                List(if (scene == AlwaysScene.STARS) STARS else SPECKS) { Speck(r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextFloat()) }
            }
            shader = source(scene)?.let { src ->
                runCatching { RuntimeShader(src) }.onFailure { Log.w("FoldateMotion", "$scene: ${it.message}") }.getOrNull()
            }
        }
        madeScene = scene
        madeTint = tint
        madeW = w
        madeH = h
        val s = shadesOf(scene, tint)
        shades = s
        sky.shader = LinearGradient(0f, 0f, 0f, h, s.top, s.bottom, Shader.TileMode.CLAMP)
        // A soft light of radius 1, scaled into place when drawn.
        s.all.forEachIndexed { i, color ->
            glow[i].shader = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(fade(color, 1f), fade(color, 0.32f), fade(color, 0.08f), fade(color, 0f)),
                floatArrayOf(0f, 0.3f, 0.62f, 1f), Shader.TileMode.CLAMP,
            )
        }
        if (scene == AlwaysScene.WAVES) {
            for (i in 0 until WAVES) {
                // The far waves catch the light; the near ones are deep.
                val t = i / (WAVES - 1f)
                val crest = if (t < 0.5f) blend(s.c, s.b, t * 2f) else blend(s.b, s.a, t * 2f - 1f)
                layer[i].shader = LinearGradient(
                    0f, h * (0.42f + 0.12f * i), 0f, h * (0.78f + 0.1f * i),
                    fade(crest, 0.62f), fade(blend(crest, Color.BLACK, 0.72f), 0.92f), Shader.TileMode.CLAMP,
                )
            }
        }
        shader?.let { sh ->
            sh.setFloatUniform("size", w, h)
            sh.setColorUniform("top", s.top)
            sh.setColorUniform("bottom", s.bottom)
            sh.setColorUniform("a", s.a)
            sh.setColorUniform("b", s.b)
            sh.setColorUniform("c", s.c)
            field.shader = sh
        }
    }

    /** [time] in seconds, already sped up or slowed down. [amount], 0 to 1, is how much of it there is. */
    fun draw(canvas: Canvas, w: Float, h: Float, scene: AlwaysScene, tint: Int?, amount: Float, time: Double) {
        prepare(scene, tint, w, h)
        val u = min(w, h)
        if (source(scene) == null || shader == null) canvas.drawRect(0f, 0f, w, h, sky)
        when (scene) {
            AlwaysScene.AURORA, AlwaysScene.SILK -> field(canvas, w, h, amount, time)
            AlwaysScene.LAVA -> {
                for (i in 0 until LAVA_BLOBS) {
                    val s = specks[i]
                    // In widths. Big ones are slow, and they rise and sink at their own pace.
                    val r = (0.07f + 0.07f * s.depth) * (0.75f + 0.5f * amount)
                    blobs[i * 3] = 0.5f + (0.3f * wave(time * (0.05 + 0.05 * s.rate) + s.phase)).toFloat()
                    blobs[i * 3 + 1] = h / w * (0.5f + (0.47f * wave(time * (0.022 + 0.03 * (1 - s.depth)) + i / LAVA_BLOBS.toDouble())).toFloat())
                    blobs[i * 3 + 2] = r
                }
                shader?.setFloatUniform("blobs", blobs)
                field(canvas, w, h, amount, time)
            }
            AlwaysScene.WAVES -> waves(canvas, w, h, amount, time)
            AlwaysScene.STARS -> stars(canvas, w, h, u, amount, time)
            AlwaysScene.RAIN -> rain(canvas, w, h, u, amount, time)
            AlwaysScene.SNOW -> snow(canvas, w, h, u, amount, time)
            AlwaysScene.FIREFLIES -> fireflies(canvas, w, h, u, amount, time)
            AlwaysScene.RIPPLES -> ripples(canvas, w, h, u, amount, time)
        }
    }

    private fun field(canvas: Canvas, w: Float, h: Float, amount: Float, time: Double) {
        val sh = shader ?: return
        // The shaders' numbers lose precision as they grow; ten hours in, the field starts over.
        sh.setFloatUniform("t", (time % 36_000.0).toFloat())
        sh.setFloatUniform("amount", amount)
        canvas.drawRect(0f, 0f, w, h, field)
    }

    private fun waves(canvas: Canvas, w: Float, h: Float, amount: Float, time: Double) {
        val swell = h * (0.012f + 0.03f * amount)
        for (i in 0 until WAVES) {
            val level = h * (0.5f + 0.115f * i)
            val way = if (i % 2 == 0) 1 else -1
            path.rewind()
            path.moveTo(0f, h)
            for (n in 0..WAVE_POINTS) {
                val x = n / WAVE_POINTS.toFloat()
                val a = x * 2 * PI
                val y = sin(a * (0.75 + 0.14 * i) + way * time * (0.34 + 0.07 * i) + i * 1.9) +
                    0.45 * sin(a * (1.7 + 0.2 * i) - way * time * 0.52 + i * 4.1)
                path.lineTo(w * x, level + swell * y.toFloat())
            }
            path.lineTo(w, h)
            path.close()
            canvas.drawPath(path, layer[i])
        }
    }

    private fun stars(canvas: Canvas, w: Float, h: Float, u: Float, amount: Float, time: Double) {
        // The sky turns, slowly, around a point below the screen, so no star stays on the same pixels.
        val cx = w * 0.72f
        val cy = h * 1.12f
        val reach = hypot(w, h) * 1.2f
        val turn = time * 0.006
        // A faint band of light across the sky.
        for (i in 0 until 4) {
            val angle = 3.75 + 0.27 * i + turn
            light(canvas, cx + reach * 0.56f * cos(angle).toFloat(), cy + reach * 0.56f * sin(angle).toFloat(), u * 0.75f, 1, 0.05f + 0.05f * amount)
        }
        val count = (STARS * (0.35f + 0.65f * amount)).roundToInt()
        for (i in 0 until count) {
            val s = specks[i]
            val angle = s.x * 2 * PI + turn
            val far = reach * sqrt(s.y)
            val x = cx + far * cos(angle).toFloat()
            val y = cy + far * sin(angle).toFloat()
            if (x < -u * 0.05f || x > w + u * 0.05f || y < -u * 0.05f || y > h) continue
            val big = s.depth * s.depth * s.depth
            val twinkle = 0.62f + 0.38f * wave(time * (0.12 + 0.3 * s.rate) + s.phase).toFloat()
            val r = u * (0.0014f + 0.003f * big)
            if (big > 0.6f) light(canvas, x, y, r * 8f, i % 3, 0.5f * twinkle)
            fill.color = fade(shades.all[i % 3], (0.45f + 0.55f * big) * twinkle)
            canvas.drawCircle(x, y, r, fill)
        }
        shootingStar(canvas, w, h, u, time)
    }

    private fun shootingStar(canvas: Canvas, w: Float, h: Float, u: Float, time: Double) {
        val turn = floor(time / SHOOTING_EVERY).toLong()
        val at = (time - turn * SHOOTING_EVERY - 2.0 - 5.0 * chance(turn, 1)) / SHOOTING_FOR
        if (at < 0.0 || at > 1.0) return
        val t = at.toFloat()
        val x0 = w * (0.1f + 0.5f * chance(turn, 2))
        val y0 = h * (0.06f + 0.3f * chance(turn, 3))
        val angle = 0.35f + 0.5f * chance(turn, 4)
        val way = if (chance(turn, 5) < 0.5f) 1f else -1f
        val startX = if (way > 0) x0 else w - x0
        val go = u * 0.75f * (1f - (1f - t).pow(2f))
        val tail = u * 0.26f * sin(t * PI).toFloat()
        stroke.strokeWidth = u * 0.0042f
        for (n in 0 until SHOOTING_STEPS) {
            val from = go - tail * n / SHOOTING_STEPS
            val to = go - tail * (n + 1) / SHOOTING_STEPS
            stroke.color = fade(shades.b, (1f - n / SHOOTING_STEPS.toFloat()).pow(1.6f) * sin(t * PI).toFloat() * 0.9f)
            canvas.drawLine(
                startX + way * from * cos(angle), y0 + from * sin(angle),
                startX + way * to * cos(angle), y0 + to * sin(angle), stroke,
            )
        }
    }

    private fun rain(canvas: Canvas, w: Float, h: Float, u: Float, amount: Float, time: Double) {
        val count = (SPECKS * (0.18f + 0.72f * amount)).roundToInt()
        for (i in 0 until count) {
            val s = specks[i]
            val near = s.depth
            val long = u * (0.05f + 0.11f * near)
            val speed = 0.55 + 0.75 * near
            // Each fall starts somewhere else along the top.
            val fall = time * speed + s.y
            val turn = floor(fall)
            val y = ((fall - turn) * (h + long * 2) - long).toFloat()
            val x = w * (part(s.x + turn * 0.618).toFloat() * 1.1f - 0.05f)
            stroke.strokeWidth = u * (0.0012f + 0.0026f * near)
            stroke.color = fade(shades.a, 0.10f + 0.16f * near)
            canvas.drawLine(x, y, x - long * SLANT, y + long, stroke)
            // The leading end is brighter.
            stroke.color = fade(shades.b, 0.16f + 0.34f * near)
            canvas.drawLine(x - long * SLANT * 0.62f, y + long * 0.62f, x - long * SLANT, y + long, stroke)
        }
    }

    private fun snow(canvas: Canvas, w: Float, h: Float, u: Float, amount: Float, time: Double) {
        val count = (SPECKS * (0.16f + 0.6f * amount)).roundToInt()
        for (i in 0 until count) {
            val s = specks[i]
            val near = s.depth * s.depth
            val r = u * (0.0022f + 0.0095f * near)
            val fall = time * (0.028 + 0.055 * near + 0.012 * s.rate) + s.y
            val turn = floor(fall)
            val y = ((fall - turn) * (h + r * 8) - r * 4).toFloat()
            val sway = u * (0.012f + 0.03f * s.rate) * wave(time * (0.05 + 0.08 * s.rate) + s.phase).toFloat()
            val x = w * (part(s.x + turn * 0.618).toFloat() * 1.06f - 0.03f) + sway
            // The nearest ones are out of focus.
            if (near > 0.45f) {
                light(canvas, x, y, r * 2.6f, 0, 0.55f)
            } else {
                fill.color = fade(shades.a, 0.4f + 0.5f * near)
                canvas.drawCircle(x, y, r, fill)
            }
        }
    }

    private fun fireflies(canvas: Canvas, w: Float, h: Float, u: Float, amount: Float, time: Double) {
        val count = (10 + 34 * amount).roundToInt()
        for (i in 0 until count) {
            val s = specks[i]
            val pace = 0.012 + 0.02 * s.rate
            val x = w * (s.x + 0.13 * wave(time * pace + s.phase) + 0.05 * wave(time * pace * 2.7 + s.y)).toFloat()
            val y = h * (s.y * 0.94 + 0.03 + 0.08 * wave(time * pace * 1.3 + s.x) + 0.03 * wave(time * pace * 3.1 + s.phase)).toFloat()
            // Mostly dark, then a slow glow.
            val lit = max(0f, wave(time * (0.09 + 0.09 * s.rate) + s.phase).toFloat()).pow(1.8f)
            if (lit < 0.02f) continue
            val r = u * (0.004f + 0.005f * s.depth)
            light(canvas, x, y, r * 11f, i % 3, 0.62f * lit)
            fill.color = fade(blend(if (i % 2 == 0) shades.a else shades.b, Color.WHITE, 0.45f), lit)
            canvas.drawCircle(x, y, r * 0.75f, fill)
        }
    }

    private fun ripples(canvas: Canvas, w: Float, h: Float, u: Float, amount: Float, time: Double) {
        val every = 2.0 - 1.4 * amount
        val latest = floor(time / every).toLong()
        val alive = (RIPPLE_FOR / every).toInt() + 1
        for (n in latest - alive..latest) {
            val age = ((time - n * every) / RIPPLE_FOR).toFloat()
            if (age < 0f || age > 1f) continue
            val x = w * (0.08f + 0.84f * chance(n, 1))
            val y = h * (0.05f + 0.9f * chance(n, 2))
            val size = u * (0.32f + 0.36f * chance(n, 3))
            val color = shades.all[(chance(n, 4) * 3).toInt().coerceIn(0, 2)]
            for (ring in 0 until 3) {
                val a = (age * 1.25f - ring * 0.11f)
                if (a <= 0f || a >= 1f) continue
                val grown = 1f - (1f - a).pow(2.2f)
                stroke.strokeWidth = u * 0.006f * (1f - 0.6f * a)
                stroke.color = fade(color, (1f - a).pow(1.4f) * (0.95f - 0.25f * ring))
                canvas.drawCircle(x, y, size * grown, stroke)
            }
            if (age < 0.12f) light(canvas, x, y, u * 0.05f, 1, 0.8f * (1f - age / 0.12f))
        }
    }

    private fun light(canvas: Canvas, x: Float, y: Float, r: Float, which: Int, alpha: Float) {
        val paint = glow[which]
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.scale(r, r)
        canvas.drawCircle(0f, 0f, 1f, paint)
        canvas.restoreToCount(save)
    }

    companion object {
        private const val SPECKS = 190
        private const val STARS = 1400
        private const val WAVES = 5
        private const val WAVE_POINTS = 36
        private const val LAVA_BLOBS = 8
        private const val SLANT = 0.13f
        private const val SHOOTING_EVERY = 14.0
        private const val SHOOTING_FOR = 1.1
        private const val SHOOTING_STEPS = 14
        private const val RIPPLE_FOR = 6.5

        /** The color [scene] is known by, for its swatch. */
        fun mainColor(scene: AlwaysScene): Int = shadesOf(scene, null).a

        /** Up and down once for every 1 of [turns]. */
        private fun wave(turns: Double): Double = sin((turns - floor(turns)) * 2 * PI)

        private fun part(x: Double): Double = x - floor(x)

        /** A number from 0 to 1 that's always the same for the same [n] and [salt]. */
        internal fun chance(n: Long, salt: Int): Float {
            var x = n * -0x61c8864680b583ebL + salt * 0x632be59bd9b4e019L
            x = (x xor (x ushr 30)) * -0x40a7b892e31b1a47L
            x = (x xor (x ushr 27)) * -0x6b2fb644ecceee15L
            return ((x xor (x ushr 31)) ushr 40).toFloat() / (1 shl 24)
        }

        private fun shadesOf(scene: AlwaysScene, tint: Int?): Shades {
            if (tint != null) {
                return Shades(blend(tint, Color.BLACK, 0.95f), blend(tint, Color.BLACK, 0.86f), tint, turnHue(tint, 26f), turnHue(tint, -26f))
            }
            fun of(top: Long, bottom: Long, a: Long, b: Long, c: Long) = Shades(top.toInt(), bottom.toInt(), a.toInt(), b.toInt(), c.toInt())
            return when (scene) {
                AlwaysScene.AURORA -> of(0xFF020611, 0xFF041019, 0xFF35E8A4, 0xFF27B7E6, 0xFF8C5CFF)
                AlwaysScene.SILK -> of(0xFF050412, 0xFF0A0820, 0xFF5B6CFF, 0xFFC24FE8, 0xFF22B3C8)
                AlwaysScene.LAVA -> of(0xFF100414, 0xFF1D0714, 0xFFFF7A3C, 0xFFE8365F, 0xFFFFB45A)
                AlwaysScene.WAVES -> of(0xFF020712, 0xFF052036, 0xFF0C4A8C, 0xFF1486C4, 0xFF63D9E8)
                AlwaysScene.STARS -> of(0xFF010208, 0xFF0A0F26, 0xFFFFFFFF, 0xFFC4D6FF, 0xFFFFE2B8)
                AlwaysScene.RAIN -> of(0xFF04070C, 0xFF0B1622, 0xFF8FB6DC, 0xFFD2E8FF, 0xFF6C93BD)
                AlwaysScene.SNOW -> of(0xFF050812, 0xFF141D33, 0xFFFFFFFF, 0xFFD9E6FF, 0xFFBFD0F2)
                AlwaysScene.FIREFLIES -> of(0xFF010503, 0xFF06150E, 0xFFFFD766, 0xFFE3FF7C, 0xFFFFAF47)
                AlwaysScene.RIPPLES -> of(0xFF03050D, 0xFF070C1C, 0xFF7490FF, 0xFF55D3EA, 0xFFB78EFF)
            }
        }

        private fun source(scene: AlwaysScene): String? = when (scene) {
            AlwaysScene.AURORA -> HEAD + AURORA
            AlwaysScene.SILK -> HEAD + SILK
            AlwaysScene.LAVA -> HEAD + LAVA
            else -> null
        }

        // Dither hides the steps between dark shades, which show on an OLED screen.
        private const val HEAD = """
            uniform float2 size;
            uniform float t;
            uniform float amount;
            layout(color) uniform half4 top;
            layout(color) uniform half4 bottom;
            layout(color) uniform half4 a;
            layout(color) uniform half4 b;
            layout(color) uniform half4 c;
            float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
            float noise(float2 p) {
                float2 i = floor(p);
                float2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), f.x), mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
            }
            half4 finish(float3 col, float2 p) {
                col += (hash(p) - 0.5) / 255.0;
                return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
            }
        """

        /** Three curtains of light, each with a wavy lower edge, fading upwards, with rays running through them. */
        private const val AURORA = """
            half4 main(float2 p) {
                float y = p.y / size.y;
                float x = p.x / size.y;
                float3 col = mix(float3(top.rgb), float3(bottom.rgb), y);
                for (int i = 0; i < 3; i++) {
                    float n = float(i);
                    float s = x * (1.5 + 0.35 * n);
                    float edge = 0.68 - 0.15 * n + 0.075 * sin(s * 3.1 + t * (0.17 + 0.04 * n) + n * 2.1) + 0.035 * sin(s * 7.3 - t * 0.23 + n * 4.0);
                    float d = edge - y;
                    float up = smoothstep(-0.012, 0.05, d) * exp(-max(d, 0.0) * (5.4 - 2.2 * amount));
                    float drift = s + 0.05 * sin(d * 7.0 + t * 0.3 + n);
                    float ray = 0.5 + 0.5 * noise(float2(drift * 15.0, t * 0.24 + n * 9.0));
                    ray *= 0.72 + 0.28 * noise(float2(drift * 46.0, t * 0.5 + n * 5.0));
                    float shown = 0.35 + 0.65 * smoothstep(0.1, 0.9, noise(float2(s * 1.7 + n * 3.0, t * 0.11 + n * 13.0)));
                    float3 low = n < 0.5 ? float3(a.rgb) : (n < 1.5 ? float3(b.rgb) : float3(a.rgb));
                    float3 hue = mix(low, float3(c.rgb), smoothstep(0.05, 0.4, d));
                    col += hue * up * ray * shown * (0.5 + 0.5 * amount);
                }
                return finish(col, p);
            }
        """

        /** Folds of coloured cloth, turning over slowly, lit from one side. */
        private const val SILK = """
            half4 main(float2 p) {
                float2 q = p / size.x;
                q = float2(q.x * 0.86 - q.y * 0.5, q.x * 0.5 + q.y * 0.86);
                for (int i = 1; i < 5; i++) {
                    float n = float(i);
                    q.x += 0.34 / n * sin(n * 2.1 * q.y + t * 0.12 + n * 1.3);
                    q.y += 0.26 / n * cos(n * 1.7 * q.x + t * 0.10 + n * 2.7);
                }
                float phase = q.x * (6.5 + 3.5 * amount) + q.y * 1.4;
                float fold = 0.5 + 0.5 * sin(phase);
                float lit = 0.5 + 0.5 * sin(phase + 1.1);
                float hue = 0.5 + 0.5 * sin(q.y * 2.2 - q.x * 1.3 + t * 0.05);
                float3 cloth = mix(mix(float3(a.rgb), float3(b.rgb), hue), float3(c.rgb), smoothstep(0.5, 1.0, 1.0 - hue) * 0.75);
                float3 col = mix(float3(top.rgb), float3(bottom.rgb), p.y / size.y);
                col += cloth * (0.05 + 0.5 * pow(fold, 1.7) * (0.35 + 0.65 * lit));
                col += mix(cloth, float3(1.0), 0.45) * pow(lit, 22.0) * 0.2;
                return finish(col, p);
            }
        """

        /** Blobs that rise, sink and run together, with a pool above and below. */
        private const val LAVA = """
            uniform float3 blobs[8];
            half4 main(float2 p) {
                float2 q = p / size.x;
                float tall = size.y / size.x;
                float y = p.y / size.y;
                float f = 0.0;
                for (int i = 0; i < 8; i++) {
                    float2 d = q - blobs[i].xy;
                    f += blobs[i].z * blobs[i].z / (dot(d, d) + 0.0004);
                }
                float ripple = 0.03 * sin(q.x * 6.0 + t * 0.4);
                f += 0.9 * exp(-(tall - q.y + ripple) * 11.0) + 0.6 * exp(-(q.y + ripple) * 14.0);
                float3 back = mix(float3(top.rgb), float3(bottom.rgb), y);
                float3 wax = mix(float3(c.rgb), mix(float3(b.rgb), float3(a.rgb), smoothstep(0.2, 0.9, y)), 0.86);
                float inside = smoothstep(0.97, 1.05, f);
                // Lit from within: brightest in the middle, with no edge between.
                float deep = 1.0 - 1.0 / (1.0 + max(f - 1.0, 0.0) * 0.8);
                float3 col = back + wax * 0.24 * smoothstep(0.2, 1.0, f) * (1.0 - inside);
                col = mix(col, wax * (0.56 + 0.4 * deep), inside);
                return finish(col, p);
            }
        """
    }
}

/** [color] with its alpha set to [a]. */
internal fun fade(color: Int, a: Float): Int =
    Color.argb((a * 255).roundToInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

/** From [a] to [b] as [t] goes from 0 to 1. */
internal fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
    (Color.red(a) + (Color.red(b) - Color.red(a)) * t).roundToInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).roundToInt(),
    (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).roundToInt(),
)

/** The same color, [degrees] around the color wheel. */
internal fun turnHue(color: Int, degrees: Float): Int {
    val hsv = FloatArray(3)
    Color.colorToHSV(color, hsv)
    hsv[0] = (hsv[0] + degrees + 360f) % 360f
    return Color.HSVToColor(hsv)
}
