// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.util.Log
import androidx.core.graphics.withSave
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws an animation's cover ([RevealGeometry]) as liquid glass, or, for custom animations, as a solid color.
 *
 * The blur behind the glass comes from the system (window blur regions, One UI's blur, or the preview's own blur);
 * this draws the glass on top. It follows how Apple's Liquid Glass and its open-source recreations work (the WWDC25
 * "Meet Liquid Glass" session, Kube's write-up on refraction in the browser, Kyant's AndroidLiquidGlass). What makes
 * glass read as glass rather than as a blur:
 * - **It's clear.** The body barely blurs and is barely tinted ([Frost] adds both), so the app shows through like
 *   water in a glass. The glass is told by its edges and its light, not by fog.
 * - **A thick, rounded edge.** A convex squircle bezel runs round every edge. Real glass bends the image there; an
 *   overlay can't read the pixels under it, so the bezel shows what that bending does to light instead: a luminous
 *   band that's brightest at the rim, a darker line just inside it where light is bent away, and a slight split of
 *   the light into color at the rim (cool outside, warm inside), as a prism does.
 * - **Light, not color.** A thin, crisp rim catches the light, brightest where the edge faces it. Light also goes
 *   through the glass and catches its far edge from inside, so the side away from the light has a fainter line of
 *   its own. A broad, soft sheen lies across the surface. The light swings round as the phone opens, so the
 *   highlights travel, and moving glass catches more of it: a quick flick shines brighter than a slow opening.
 * - **It sits on the screen.** A hairline of shade and a soft shadow lie just outside the edge, so it reads over
 *   light apps too, where light alone would vanish.
 * - **It materializes.** It never just fades: its blur, tint and light ease off together.
 *
 * The edge's light is plain white with a colorless edge ([VeilPalette.colorless]), takes on the edge color
 * otherwise, and with no edge color there's no rim light, just the shade. Needs a hardware canvas, as the overlay and
 * preview are; a software canvas, or a phone whose driver can't build the shader, gets the plain cover in its tint.
 */
class LiquidGlass(private val density: Float) {
    private val shader: RuntimeShader? by lazy {
        runCatching { RuntimeShader(AGSL) }
            .onFailure { Log.w("FoldateMotion", "glass shader unavailable: ${it.message}") }
            .getOrNull()
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val rects = FloatArray(MAX_PIECES * 4)
    private val radii = FloatArray(MAX_PIECES * 4)

    /**
     * Draws [g] over a [w] by [h] screen. The look's glass setting picks the material: liquid glass tinted by
     * [palette], or the palette's solid color. [blurOn] says the blur behind it is really there; without it the
     * glass is tinted more so it still covers.
     */
    fun draw(
        c: Canvas,
        w: Float,
        h: Float,
        g: RevealGeometry,
        palette: VeilPalette,
        look: VeilLook,
        progress: Float,
        speed: Float,
        blurOn: Boolean,
    ) {
        if (w <= 0f || h <= 0f || g.presence <= 0.001f || (g.pieces.isEmpty() && g.hole == null)) return
        val glass = look.glass
        val tint = if (glass) glassTint(palette, look.frost, blurOn) else palette.veil
        val s = shader
        if (!c.isHardwareAccelerated || s == null) {
            plain(c, w, h, g, tint, glass)
            return
        }
        val count = min(g.pieces.size, MAX_PIECES)
        rects.fill(0f)
        radii.fill(0f)
        for (i in 0 until count) {
            val p = g.pieces[i]
            rects[i * 4] = p.l; rects[i * 4 + 1] = p.t; rects[i * 4 + 2] = p.r; rects[i * 4 + 3] = p.b
            radii[i * 4] = p.tl; radii[i * 4 + 1] = p.tr; radii[i * 4 + 2] = p.br; radii[i * 4 + 3] = p.bl
        }
        s.setFloatUniform("uSize", w, h)
        val tilt = g.tilt
        s.setFloatUniform("uTurn", tilt?.cos ?: 1f, tilt?.sin ?: 0f)
        s.setFloatUniform("uFrame", tilt?.w ?: w, tilt?.h ?: h)
        s.setFloatUniform("uCount", count.toFloat())
        s.setFloatUniform("uRect", rects)
        s.setFloatUniform("uRad", radii)
        val hole = g.hole
        s.setFloatUniform("uHole", if (hole != null) 1f else 0f)
        s.setFloatUniform("uHoleRect", hole?.l ?: 0f, hole?.t ?: 0f, hole?.r ?: 1f, hole?.b ?: 1f)
        s.setFloatUniform("uHoleRad", hole?.tl ?: 0f, hole?.tr ?: 0f, hole?.br ?: 0f, hole?.bl ?: 0f)
        s.setFloatUniform("uSoft", g.soft)
        s.setFloatUniform("uDp", density)
        s.setFloatUniform("uBezel", Reveal.LENS_DP * density)
        s.setFloatUniform("uPresence", g.presence.coerceIn(0f, 1f))
        s.setFloatUniform("uEnergy", Reveal.energy(speed))
        // The light is up and to the left, past the screen, and swings round toward the top as the phone opens,
        // so highlights travel along the edges. Being near, not infinitely far, edges nearer it shine brighter.
        val a = LIGHT_FROM + LIGHT_SWING * progress.coerceIn(0f, 1f)
        s.setFloatUniform("uLightDir", cos(a), sin(a))
        s.setFloatUniform("uLightPos", w * (0.5f + 1.1f * cos(a)), h * (0.5f + 1.1f * sin(a)))
        s.setFloatUniform("uTint", Color.red(tint) / 255f, Color.green(tint) / 255f, Color.blue(tint) / 255f, Color.alpha(tint) / 255f)
        val glow = palette.glow
        if (glass) {
            // Colorless: white light. An edge color tints the light. No edge color: no rim light, just the shade.
            val k = if (palette.colorless) 0f else 0.5f
            val strength = when {
                Color.alpha(glow) == 0 -> 0f
                palette.glassDark -> 1f
                else -> 0.85f
            }
            s.setFloatUniform(
                "uLight",
                mix(1f, Color.red(glow) / 255f, k), mix(1f, Color.green(glow) / 255f, k), mix(1f, Color.blue(glow) / 255f, k),
                strength,
            )
        } else {
            s.setFloatUniform("uLight", Color.red(glow) / 255f, Color.green(glow) / 255f, Color.blue(glow) / 255f, Color.alpha(glow) / 255f)
        }
        s.setFloatUniform("uFringe", if (glass && palette.colorless) 1f else 0f)
        s.setFloatUniform("uSolid", if (glass) 0f else 1f)
        s.setFloatUniform("uDarkTint", if (palette.glassDark) 1f else 0f)
        paint.shader = s
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    /** No shader: the cover in its tint, crisp edged. */
    private fun plain(c: Canvas, w: Float, h: Float, g: RevealGeometry, tint: Int, glass: Boolean) {
        paint.shader = null
        val alpha = if (glass) Color.alpha(tint) * g.presence else 255f * g.presence
        paint.color = Color.argb(alpha.toInt().coerceIn(0, 255), Color.red(tint), Color.green(tint), Color.blue(tint))
        path.reset()
        val hole = g.hole
        val tilt = g.tilt
        if (hole != null) {
            path.fillType = Path.FillType.EVEN_ODD
            path.addRect(0f, 0f, tilt?.w ?: w, tilt?.h ?: h, Path.Direction.CW)
            addRound(hole)
        } else {
            path.fillType = Path.FillType.WINDING
            g.pieces.forEach { addRound(it) }
        }
        c.withSave {
            if (tilt != null) {
                translate(w / 2f, h / 2f)
                rotate(tilt.degrees)
                translate(-tilt.w / 2f, -tilt.h / 2f)
            }
            drawPath(path, paint)
        }
    }

    private fun addRound(r: RRect) {
        rect.set(r.l, r.t, r.r, r.b)
        path.addRoundRect(rect, floatArrayOf(r.tl, r.tl, r.tr, r.tr, r.br, r.br, r.bl, r.bl), Path.Direction.CW)
    }

    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    companion object {
        /** Pieces the shader takes: enough for the most slats a custom animation can have. */
        const val MAX_PIECES = 24

        /** The light's direction (radians, screen coordinates): from the upper left, swinging up as it opens. */
        private const val LIGHT_FROM = -2.3f
        private const val LIGHT_SWING = 0.75f

        /** The glass's tint at this [frost]; stronger when there's no blur behind it, so it still covers. */
        fun glassTint(palette: VeilPalette, frost: Float, blurOn: Boolean): Int {
            val t = palette.glassTint
            val alpha = if (blurOn) (Color.alpha(t) * Frost.tint(frost)).coerceAtMost(200f) else Frost.unblurred(frost) * 255f
            return Color.argb(alpha.toInt(), Color.red(t), Color.green(t), Color.blue(t))
        }

        private const val AGSL = """
uniform float2 uSize;
uniform float2 uTurn;
uniform float2 uFrame;
uniform float uCount;
uniform float4 uRect[24];
uniform float4 uRad[24];
uniform float uHole;
uniform float4 uHoleRect;
uniform float4 uHoleRad;
uniform float uSoft;
uniform float uDp;
uniform float uBezel;
uniform float uPresence;
uniform float uEnergy;
uniform float2 uLightDir;
uniform float2 uLightPos;
uniform float4 uTint;
uniform float4 uLight;
uniform float uFringe;
uniform float uSolid;
uniform float uDarkTint;

float cornerOf(float2 q, float4 r) {
    if (q.x < 0.0) { return q.y < 0.0 ? r.x : r.w; }
    return q.y < 0.0 ? r.y : r.z;
}

// A rounded rectangle: (signed distance, negative inside; outward normal x, y; half its thinner side).
float4 rrect(float2 p, float4 rect, float4 rad) {
    float2 c = (rect.xy + rect.zw) * 0.5;
    float2 h = max((rect.zw - rect.xy) * 0.5, float2(0.001));
    float2 q = p - c;
    float r = min(cornerOf(q, rad), min(h.x, h.y));
    float2 d = abs(q) - h + float2(r);
    float2 s = float2(q.x < 0.0 ? -1.0 : 1.0, q.y < 0.0 ? -1.0 : 1.0);
    float2 n;
    if (d.x > 0.0 && d.y > 0.0) { n = normalize(d) * s; }
    else if (d.x > d.y) { n = float2(s.x, 0.0); }
    else { n = float2(0.0, s.y); }
    float sd = min(max(d.x, d.y), 0.0) + length(max(d, float2(0.0))) - r;
    return float4(sd, n, min(h.x, h.y));
}

half4 main(float2 p) {
    // The shapes are laid out on a frame that may be turned about the middle of the screen: this point on it.
    // (Straight, it's the same point.)
    float2 o = p - uSize * 0.5;
    float2 f = float2(uTurn.x * o.x + uTurn.y * o.y, uTurn.x * o.y - uTurn.y * o.x) + uFrame * 0.5;
    // How deep into the glass this point is (negative outside it), the edge's outward normal, and how thick the
    // glass is here (a thin slat can't have a full bezel).
    float depth = -100000.0;
    float2 n = float2(0.0, -1.0);
    float thick = 100000.0;
    for (int i = 0; i < 24; i++) {
        if (float(i) < uCount) {
            float4 g = rrect(f, uRect[i], uRad[i]);
            if (-g.x > depth) { depth = -g.x; n = g.yz; thick = g.w; }
        }
    }
    // No pieces: the cover is the whole screen but the hole, or, with no hole either, nothing at all.
    if (uCount < 0.5) { depth = uHole > 0.5 ? 100000.0 : -100000.0; }
    if (uHole > 0.5) {
        float4 g = rrect(f, uHoleRect, uHoleRad);
        if (g.x < depth) { depth = g.x; n = -g.yz; thick = 100000.0; }
    }
    // The normal as it points on the screen, which is where the light is.
    n = float2(uTurn.x * n.x - uTurn.y * n.y, uTurn.y * n.x + uTurn.x * n.y);
    // (Pieces run on past the screen wherever they shouldn't show an edge, so every edge here is the glass's.)
    float cov = uSoft > 0.5 ? smoothstep(0.0, uSoft, depth) : clamp(depth + 0.5, 0.0, 1.0);
    float inside = max(depth, 0.0);
    // The rim's width: never thinner than a pixel and a bit, so it reads in the small preview.
    float rw = max(0.8 * uDp, 1.15);

    if (uSolid > 0.5) {
        // Solid: the color, lifted toward the edge light along the moving edges, with a thin line of it at the
        // edge itself (crisp edges only).
        float a = cov * uPresence;
        float lift = exp(-inside / (30.0 * uDp)) * 0.22 * step(0.0, depth);
        float line = uSoft > 0.5 ? 0.0 : exp(-pow((depth - 0.6 * rw) / rw, 2.0)) * uLight.a * 0.85 * uPresence;
        float3 base = mix(uTint.rgb, uLight.rgb, lift * uLight.a);
        float outA = line + a * (1.0 - line);
        float3 col = uLight.rgb * line + base * a * (1.0 - line);
        return half4(half3(col), half(outA));
    }

    // The bezel: a convex squircle profile, steep at the rim and flat on top.
    float bez = min(uBezel, thick * 0.9);
    float x = clamp(inside / bez, 0.0, 1.0);
    float u = 1.0 - x;
    float u4 = u * u * u * u;
    float slope = min(u * u * u * pow(max(1.0 - u4, 0.0005), -0.75), 6.0);
    float lens = slope / (slope + 1.0);
    float3 N = normalize(float3(n * slope * 0.9, 1.0));

    // Toward the light, which is near enough that edges closer to it shine brighter.
    float2 toL = uLightPos - p;
    float dl = length(toL);
    float2 dir = normalize(mix(uLightDir, toL / max(dl, 1.0), 0.7));
    float att = 0.5 + 0.5 * exp(-dl / (0.8 * length(uSize)));
    float facing = dot(n, dir);
    float lit = pow(max(facing, 0.0), 1.5) * att;
    float back = pow(max(-facing, 0.0), 1.5) * att;
    float3 L = normalize(float3(uLightDir * 0.85, 0.55));
    float3 H = normalize(L + float3(0.0, 0.0, 1.0));
    float spec = pow(max(dot(N, H), 0.0), 48.0);
    float energy = 1.0 + 0.7 * uEnergy;
    float in0 = step(0.0, depth);

    float light;
    float shade = 0.0;
    float3 fringe = float3(0.0);
    float fringeA = 0.0;
    if (uSoft > 0.5) {
        // A feathered edge has no rim: just a faint glow where the glass thins out.
        light = 4.0 * cov * (1.0 - cov) * 0.10;
        lens = 0.0;
    } else {
        // The rim: a crisp line of light, brightest facing the light, never quite dark.
        float rimLine = exp(-pow((depth - 0.55 * rw) / (0.9 * rw), 2.0));
        // Where the edge turns to face the light square on, a hot spot.
        float hot = pow(max(facing, 0.0), 12.0) * att * 0.6;
        float rim = rimLine * (0.30 + 1.0 * lit + 0.6 * back + hot);
        // Light through the glass catching its far edge from inside: a fainter line just within the rim.
        float rim2 = exp(-pow((inside - 2.6 * uDp) / (1.0 * uDp), 2.0)) * (0.08 + 0.55 * back + 0.15 * lit) * in0;
        // The bevel's crest on the lit side: a soft second highlight just inside the rim.
        float crest = exp(-pow((x - 0.12) / 0.08, 2.0)) * 0.25 * lit * in0;
        // The thick edge: a luminous band, brightest at the rim, where real glass bends the most light.
        float haze = pow(u, 2.2) * (0.10 + 0.22 * lit + 0.10 * back) * in0;
        // A glint where the rounded edge turns toward the light.
        float glint = spec * 0.45 * lens * in0;
        // A broad, soft sheen across the surface, lit from the light's side of the screen.
        float2 q = p / uSize - 0.5;
        float sheen = clamp(0.5 - dot(q, uLightDir), 0.0, 1.0) * 0.035 * in0 * cov;
        light = (rim + rim2 + crest + haze + glint + sheen) * energy;
        // Light bent away just inside the rim leaves a darker line, deepest on the side away from the light.
        shade = exp(-pow((x - 0.32) / 0.14, 2.0)) * (0.07 + 0.16 * back + 0.04 * lit) * in0 * cov;
        // Where glass meets the screen: a hairline of shade just outside the rim, so the edge reads over light
        // apps, where light alone would vanish, and a soft shadow, deeper on the side away from the light.
        float contact = exp(-pow(min(depth, 0.0) / (1.1 * rw), 2.0)) * (1.0 - in0) * 0.16;
        float drop = exp(min(depth, 0.0) / (12.0 * uDp)) * (0.07 + 0.08 * back) * (0.6 + 0.4 * uDarkTint) * (1.0 - in0);
        shade += contact + drop;
        // A prism's split of the light at the rim: cool just outside, warm just inside.
        if (uFringe > 0.5) {
            float k = (0.4 + lit + 0.6 * back) * energy;
            float cool = exp(-pow((depth + 0.8 * rw) / (0.8 * rw), 2.0)) * 0.20 * k;
            float warm = exp(-pow((depth - 2.2 * rw) / (0.9 * rw), 2.0)) * 0.15 * k;
            fringeA = clamp(cool + warm, 0.0, 1.0);
            fringe = (float3(0.60, 0.80, 1.0) * cool + float3(1.0, 0.80, 0.56) * warm) / max(cool + warm, 0.0001);
        }
    }
    light = clamp(light * uLight.a * uPresence, 0.0, 1.0);
    shade = clamp(shade * uPresence, 0.0, 1.0);
    fringeA *= uLight.a * uPresence;

    // The body: a light tint, a little denser toward the rim, where the glass is thicker.
    float aBody = clamp(uTint.a * (1.0 + 0.35 * lens) * cov * uPresence, 0.0, 1.0);
    float3 col = uTint.rgb * aBody;
    float outA = aBody;
    // Shade, then light, each laid over what's there.
    col *= 1.0 - shade;
    outA = shade + outA * (1.0 - shade);
    col = fringe * fringeA + col * (1.0 - fringeA);
    outA = fringeA + outA * (1.0 - fringeA);
    col = uLight.rgb * light + col * (1.0 - light);
    outA = light + outA * (1.0 - light);
    return half4(half3(min(col, float3(outA))), half(outA));
}
"""
    }
}
