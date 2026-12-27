// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** What a widget is made of. [through] is how see-through it is unless the user says otherwise, from 0 to 1. */
enum class Material(val label: String, val through: Float) {
    GLASS("Glass", 0.5f),
    DARK("Dark", 0f),
    LIGHT("Light", 0f),
    COLOR("Color", 0f),
    CLEAR("Clear", 1f),
}

/** The one big thing's lettering. All but [DOTS], which Foldate draws itself, are fonts the phone has. */
enum class Lettering(val label: String, val family: String) {
    PHONE("Phone", "sans-serif"),
    ROUND("Round", "sans-serif"),
    SERIF("Serif", "serif"),
    NARROW("Tall", "sans-serif-condensed"),
    MONO("Mono", "monospace"),
    DOTS("Dots", "sans-serif"),
}

/** How thick the big lettering is: added to each weight. */
enum class Thickness(val label: String, val add: Int) { THIN("Thin", -300), NORMAL("Regular", 0), BOLD("Bold", 200) }

/**
 * How Foldate's own widgets look. One look goes for all of them, and any widget can have its own instead. A null [color]
 * is the wallpaper's, and a null [through] the material's usual.
 */
data class OwnLook(
    val material: Material = Material.GLASS,
    val lettering: Lettering = Lettering.PHONE,
    val color: Int? = WHITE,
    val through: Float? = null,
    val corners: Float = 0.6f,
    val thickness: Thickness = Thickness.NORMAL,
    /** The small text beside the big thing. */
    val words: Boolean = true,
) {
    fun encode(): String = encodeFields(
        "material" to material.name, "lettering" to lettering.name, "color" to (color?.toString() ?: "wallpaper"), "through" to (through?.toString() ?: ""),
        "corners" to "$corners", "thickness" to thickness.name, "words" to "$words",
    )

    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()

        /** How round the corners are at most. */
        const val CORNER_DP = 44f

        /** Anything missing or unknown (from an older or newer Foldate) takes its default. */
        fun decode(text: String?): OwnLook? {
            val f = decodeFields(text)
            if (f.isEmpty()) return null
            val d = OwnLook()
            fun part(key: String) = f[key]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
            return OwnLook(
                material = named(f["material"], d.material), lettering = named(f["lettering"], d.lettering),
                color = if (f["color"] == "wallpaper") null else f["color"]?.toIntOrNull() ?: d.color,
                through = part("through"), corners = part("corners") ?: d.corners, thickness = named(f["thickness"], d.thickness),
                words = f["words"]?.toBooleanStrictOrNull() ?: d.words,
            )
        }

        /** Colors to choose from: the shade for dark surfaces, and the one that can be read on light ones. */
        val COLORS: List<Triple<String, Int, Int>> = listOf(
            Triple("White", WHITE, 0xFF14151C.toInt()),
            Triple("Indigo", 0xFFA9B3FF.toInt(), 0xFF3B4CE0.toInt()),
            Triple("Cyan", 0xFF72D8EB.toInt(), 0xFF00788C.toInt()),
            Triple("Coral", 0xFFFF8F7D.toInt(), 0xFFC63A2B.toInt()),
            Triple("Amber", 0xFFFFC266.toInt(), 0xFF9A5B00.toInt()),
            Triple("Leaf", 0xFF93DBA0.toInt(), 0xFF24713A.toInt()),
            Triple("Rose", 0xFFFFA6C9.toInt(), 0xFFB5306C.toInt()),
        )

        private fun color(name: String) = COLORS.first { it.first == name }.second

        /** Finished looks to start from. */
        val PRESETS: List<Pair<String, OwnLook>> = listOf(
            "Quiet" to OwnLook(),
            "Foldate" to OwnLook(Material.DARK, Lettering.PHONE, color("Indigo")),
            "Dots" to OwnLook(Material.DARK, Lettering.DOTS, color("Coral")),
            "Paper" to OwnLook(Material.LIGHT, Lettering.SERIF, WHITE),
            "Bedside" to OwnLook(Material.CLEAR, Lettering.NARROW, color("Amber")),
            "Soft" to OwnLook(Material.COLOR, Lettering.ROUND, color("Rose"), corners = 0.8f),
            "Console" to OwnLook(Material.DARK, Lettering.MONO, color("Leaf"), corners = 0.3f),
        )
    }
}

/** A look the user saved. */
data class SavedLook(val name: String, val look: OwnLook) {
    fun encode() = encodeFields("name" to name) + "&" + look.encode()

    companion object {
        fun decodeAll(text: String?): List<SavedLook> = text.orEmpty().lines().mapNotNull { line ->
            val name = decodeFields(line)["name"]?.trim().orEmpty()
            val look = OwnLook.decode(line)
            if (name.isEmpty() || look == null) null else SavedLook(name, look)
        }

        fun encodeAll(looks: List<SavedLook>) = looks.joinToString("\n") { it.encode() }
    }
}

/** The colors a look comes down to. [cut] is for lines cut into something filled, such as a crease. */
internal class Palette(val surface: Int, val edge: Int, val ink: Int, val onInk: Int, val accent: Int, val onAccent: Int, val cut: Int)

/** [wallpaper] is the wallpaper's color, for a look that follows it. */
internal fun OwnLook.palette(wallpaper: Int): Palette {
    val chosen = color ?: wallpaper
    val pair = OwnLook.COLORS.firstOrNull { it.second == chosen }
    // A color of the user's own is made lighter or darker until it can be read.
    val onDark = pair?.second ?: readable(chosen, INK_SURFACE)
    val onLight = pair?.third ?: readable(chosen, PAPER)
    val t = (through ?: material.through).coerceIn(0f, 1f)
    val solid = 1f - 0.7f * t
    return when (material) {
        Material.GLASS -> Palette(fade(WHITE, 0.24f - 0.2f * t), fade(WHITE, 0.24f), WHITE, NEAR_BLACK, onDark, NEAR_BLACK, 0x730A0C18)
        Material.DARK -> Palette(fade(INK_SURFACE, solid), fade(WHITE, 0.09f), 0xFFF4F5FB.toInt(), INK_SURFACE, onDark, INK_SURFACE, INK_SURFACE)
        Material.LIGHT -> Palette(fade(PAPER, solid), 0, NEAR_BLACK, WHITE, onLight, WHITE, PAPER)
        Material.COLOR -> {
            // White has no color to darken: Foldate's own indigo stands out on it.
            val accent = if (chosen == WHITE) 0xFF3B4CE0.toInt() else toward(BLACK, mix(onLight, BLACK, 0.18f), onDark, 3.0)
            Palette(fade(onDark, solid), 0, NEAR_BLACK, onDark, accent, WHITE, onDark)
        }
        Material.CLEAR -> Palette(0, 0, WHITE, NEAR_BLACK, onDark, INK_SURFACE, fade(BLACK, 0.55f))
    }
}

private const val BLACK = 0xFF000000.toInt()
private const val WHITE = OwnLook.WHITE
private const val NEAR_BLACK = 0xFF14151C.toInt()
private const val INK_SURFACE = 0xFF101117.toInt()
private const val PAPER = 0xFFF7F8FC.toInt()

internal fun fade(color: Int, alpha: Float): Int = (color and 0xFFFFFF) or (((color ushr 24) * alpha.coerceIn(0f, 1f)).roundToInt() shl 24)

internal fun mix(a: Int, b: Int, part: Float): Int {
    fun one(shift: Int) = ((a ushr shift and 255) + ((b ushr shift and 255) - (a ushr shift and 255)) * part).roundToInt() shl shift
    return one(24) or one(16) or one(8) or one(0)
}

/** How bright a color looks, from 0 to 1, as the web's contrast rules count it. */
internal fun luminance(color: Int): Double {
    fun part(shift: Int): Double = ((color ushr shift and 255) / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
}

internal fun contrast(a: Int, b: Int): Double {
    val x = luminance(a)
    val y = luminance(b)
    return (max(x, y) + 0.05) / (min(x, y) + 0.05)
}

/** [color], made lighter or darker only as far as it takes to be read on [surface]. */
internal fun readable(color: Int, surface: Int): Int = toward(if (luminance(surface) < 0.4) WHITE else BLACK, color, surface, 4.5)

/** [color], mixed with [end] only as far as it takes to have a contrast of [least] with [surface]. */
private fun toward(end: Int, color: Int, surface: Int, least: Double): Int {
    for (i in 0..20) mix(color, end, i / 20f).let { if (contrast(it, surface) >= least) return it }
    return end
}

/** "key=value&key=value", with nothing in it that could be taken for a separator elsewhere. */
internal fun encodeFields(vararg fields: Pair<String, String>): String =
    fields.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

internal fun decodeFields(text: String?): Map<String, String> = text.orEmpty().split('&').mapNotNull { part ->
    val i = part.indexOf('=')
    if (i <= 0) null else part.take(i) to runCatching { URLDecoder.decode(part.substring(i + 1), "UTF-8") }.getOrDefault("")
}.toMap()

internal inline fun <reified E : Enum<E>> named(name: String?, fallback: E): E = enumValues<E>().firstOrNull { it.name == name } ?: fallback
