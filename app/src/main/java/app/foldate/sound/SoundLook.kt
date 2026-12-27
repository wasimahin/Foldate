// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.sound

/** Where on the screen a design sits. */
enum class SoundAt(val label: String) { TOP("Top"), MIDDLE("Middle"), BOTTOM("Bottom") }

/**
 * How sound is drawn. [detail] names the ends of its slider for how much there is to it, or null if there's nothing to choose;
 * [thick]: its lines can be thin or thick; [mirrors]: it can be the same on both sides; [caps]: it can have [SoundLook.caps].
 * [home] is where it looks best, or null if it's all over the screen.
 */
enum class SoundDesign(
    val label: String,
    val blurb: String,
    val home: SoundAt?,
    val detail: Pair<String, String>? = null,
    val thick: Boolean = false,
    val mirrors: Boolean = false,
    val caps: Boolean = false,
) {
    BARS("Bars", "A bar for every part of the sound, from the bass to the highest notes", SoundAt.BOTTOM, "Few" to "Many", thick = true, mirrors = true, caps = true),
    DOTS("Dots", "A board of small lights that fills up with the music", SoundAt.BOTTOM, "Few" to "Many", thick = true, mirrors = true, caps = true),
    LINE("Line", "One line, bent by the sound itself", SoundAt.MIDDLE, "Smooth" to "Sharp", thick = true),
    WAVES("Waves", "Ribbons of light that swell with the bass, the voice and the treble", SoundAt.MIDDLE, "Few" to "Many"),
    RIDGES("Ridges", "A new line for every moment, moving away like hills", SoundAt.BOTTOM, "Few" to "Many", thick = true, mirrors = true),
    RING("Ring", "Rays around a circle, with room for the clock inside", SoundAt.MIDDLE, "Few" to "Many", thick = true, mirrors = true),
    ORB("Orb", "A drop of light that the music pushes out of shape", SoundAt.MIDDLE, "Round" to "Wild", mirrors = true),
    EDGE("Edge light", "Light around the edge of the screen, leaving the rest dark", null, thick = true, mirrors = true),
    BLOOM("Bloom", "Soft lights that open with the music", null, "Few" to "Many"),
}

/** Which part of the music moves it, in Hz. */
enum class SoundPart(val label: String, from: Float, to: Float) {
    ALL("All", 40f, 13_000f), BASS("Bass", 40f, 420f), VOICE("Voices", 220f, 3_600f), TREBLE("Treble", 2_400f, 13_000f);

    /** The same from 0 to 1 along [SoundFrame.levels]. */
    val from = SoundMeter.place(from)
    val to = SoundMeter.place(to)
}

/** Ready-made colors: three that run into each other. */
enum class SoundPalette(val label: String, val colors: IntArray?) {
    WALLPAPER("Wallpaper", null),
    WHITE("White", of(0xFFFFFFFF, 0xFFE6ECFA, 0xFFB9C6E4)),
    AURORA("Aurora", of(0xFF35E8A4, 0xFF27B7E6, 0xFF8C5CFF)),
    SUNSET("Sunset", of(0xFFFFB648, 0xFFFF5F6D, 0xFFA63DF0)),
    NEON("Neon", of(0xFF16E0FF, 0xFF7B61FF, 0xFFFF38B8)),
    OCEAN("Ocean", of(0xFF2F6BFF, 0xFF20C4EA, 0xFF8AF7DC)),
    EMBER("Ember", of(0xFFFFD873, 0xFFFF7A3C, 0xFFE8344F)),
    CANDY("Candy", of(0xFFFF9CCB, 0xFFB99EFF, 0xFF8FDCFF)),
    MEADOW("Meadow", of(0xFFD0F774, 0xFF3FD99A, 0xFF12A594)),
    CUSTOM("Custom", null),
}

private fun of(vararg colors: Long) = IntArray(colors.size) { colors[it].toInt() }

/** What the colors follow. */
enum class ColorSpread(val label: String) { ACROSS("Low to high"), LOUD("Quiet to loud"), TIME("Slowly changing") }

/** What happens on each beat, on top of the design itself. */
enum class SoundAccent(val label: String) { NONE("Nothing"), BUMP("Bump"), RINGS("Rings"), SPARKS("Sparks") }

/** What's there while nothing plays. */
enum class WhenQuiet(val label: String, val blurb: String) {
    BACKGROUND("Background", "Your background comes back until there's sound again."),
    REST("Rest", "It breathes slowly until there's sound again."),
    HIDE("Black", "It fades away, and only the clock and widgets stay. This uses the least battery."),
}

/** What stays on the screen with the animation, while something plays. */
enum class WhilePlaying(val label: String, val blurb: String) {
    ALL("Everything", "The clock, text and widgets stay on top of it."),
    CLOCK("Clock", "Widgets step aside for the clock and text, and come back when it stops."),
    NOTHING("Nothing", "It has the whole screen. The rest comes back when it stops."),
}

/** The animation that moves to what the phone is playing. Every number is from 0 to 1, with 0.5 as it was made. */
data class SoundLook(
    val design: SoundDesign = SoundDesign.BARS,
    val palette: SoundPalette = SoundPalette.AURORA,
    /** The two ends of [SoundPalette.CUSTOM]; null for the usual ones. */
    val first: Int? = null,
    val second: Int? = null,
    val spread: ColorSpread = ColorSpread.ACROSS,
    val size: Float = 0.5f,
    val detail: Float = 0.5f,
    val thickness: Float = 0.5f,
    /** How far it moves for the same sound. */
    val strength: Float = 0.5f,
    /** From calm, which glides, to punchy, which snaps. */
    val feel: Float = 0.5f,
    val part: SoundPart = SoundPart.ALL,
    val at: SoundAt = SoundAt.BOTTOM,
    val mirror: Boolean = true,
    /** Marks that stay up for a moment and then fall. */
    val caps: Boolean = false,
    val glow: Boolean = true,
    val accent: SoundAccent = SoundAccent.NONE,
    val quiet: WhenQuiet = WhenQuiet.BACKGROUND,
    val beside: WhilePlaying = WhilePlaying.CLOCK,
) {
    /** With another design, where that one looks best. */
    fun with(next: SoundDesign) = copy(design = next, at = next.home ?: at)

    fun fields(): List<Pair<String, String>> = listOf(
        "design" to design.name, "palette" to palette.name, "first" to "${first ?: ""}", "second" to "${second ?: ""}", "spread" to spread.name,
        "size" to "$size", "detail" to "$detail", "thickness" to "$thickness", "strength" to "$strength", "feel" to "$feel", "part" to part.name,
        "at" to at.name, "mirror" to "$mirror", "caps" to "$caps", "glow" to "$glow", "accent" to accent.name, "quiet" to quiet.name,
        "beside" to beside.name,
    )

    companion object {
        val FIRST = 0xFF3D7BFF.toInt()
        val SECOND = 0xFFFF4FA3.toInt()

        /** Anything missing or unknown (from an older or newer Foldate) takes its default. */
        fun of(map: Map<String, String>): SoundLook {
            val d = SoundLook()
            fun part(key: String, fallback: Float) = (map[key]?.toFloatOrNull()?.takeIf { it.isFinite() } ?: fallback).coerceIn(0f, 1f)
            fun flag(key: String, fallback: Boolean) = map[key]?.toBooleanStrictOrNull() ?: fallback
            return SoundLook(
                design = pick(map["design"], d.design), palette = pick(map["palette"], d.palette), first = map["first"]?.toIntOrNull(),
                second = map["second"]?.toIntOrNull(), spread = pick(map["spread"], d.spread), size = part("size", d.size),
                detail = part("detail", d.detail), thickness = part("thickness", d.thickness), strength = part("strength", d.strength),
                feel = part("feel", d.feel), part = pick(map["part"], d.part), at = pick(map["at"], d.at), mirror = flag("mirror", d.mirror),
                caps = flag("caps", d.caps), glow = flag("glow", d.glow), accent = pick(map["accent"], d.accent), quiet = pick(map["quiet"], d.quiet),
                beside = pick(map["beside"], d.beside),
            )
        }

        /** Finished ones to start from. */
        val PRESETS: List<Pair<String, SoundLook>> = listOf(
            "Equalizer" to SoundLook(SoundDesign.BARS, SoundPalette.SUNSET, size = 0.6f, caps = true),
            "Halo" to SoundLook(SoundDesign.RING, SoundPalette.NEON, at = SoundAt.MIDDLE, size = 0.62f, detail = 0.6f, thickness = 0.4f, accent = SoundAccent.BUMP),
            "Edge light" to SoundLook(SoundDesign.EDGE, SoundPalette.AURORA, spread = ColorSpread.TIME),
            "Dot board" to SoundLook(SoundDesign.DOTS, SoundPalette.WHITE, size = 0.4f, detail = 0.3f, glow = false),
            "Ribbons" to SoundLook(SoundDesign.WAVES, SoundPalette.CANDY, at = SoundAt.BOTTOM, feel = 0.3f),
            "Hills" to SoundLook(SoundDesign.RIDGES, SoundPalette.OCEAN, size = 0.6f),
            "Campfire" to SoundLook(SoundDesign.BLOOM, SoundPalette.EMBER, part = SoundPart.BASS, accent = SoundAccent.SPARKS),
            "Soundwave" to SoundLook(SoundDesign.LINE, SoundPalette.WHITE, at = SoundAt.BOTTOM, thickness = 0.3f),
        )

        private inline fun <reified E : Enum<E>> pick(name: String?, fallback: E): E = enumValues<E>().firstOrNull { it.name == name } ?: fallback
    }
}
