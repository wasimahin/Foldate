// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.service.quicksettings.TileService
import androidx.core.content.edit
import app.foldate.sound.SoundLook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.pow

/**
 * The built-in animations: how the screen is uncovered. Each works in any color or as liquid glass ([VeilLook.glass]);
 * the glass changes the material, never the motion. [sweeps] styles move from one side to the other, so they take
 * a side to start from. [turns] styles open away from a line across the screen, so they take a direction ([OpenWay]).
 * [blurs] styles are made of blur, so they blur even when they aren't glass.
 */
enum class VeilStyle(
    val label: String,
    val blurb: String,
    val sweeps: Boolean = false,
    val blurs: Boolean = false,
    val turns: Boolean = false,
) {
    DOORS("Doors", "Two panels part from the hinge, like the phone opening", turns = true),
    STRETCH(
        "Stretch", "The screen parts from the middle of the hinge like a drop pulled apart, stretching more the faster you open",
        turns = true,
    ),
    CURTAIN("Curtain", "A panel slides away to one side", sweeps = true),
    IRIS("Iris", "A circle opens from the middle of the screen"),
    BLINDS("Blinds", "Slats turn open from the hinge outwards, like window blinds", turns = true),
    SEAM("Seam light", "A soft light spreads out from the hinge", turns = true),
    FOCUS("Focus", "The screen comes into focus as the hinge moves", blurs = true),
    FADE("Fade", "A plain fade, the calmest option"),
    ;

    companion object {
        /** Version 0.4.0 and earlier had the glass built into some styles: the style each became, and its frost. */
        fun legacy(name: String?): Pair<VeilStyle, Float?>? = when (name) {
            "LIQUID_GLASS" -> DOORS to Frost.legacy("REGULAR")
            "FROSTED_DOORS" -> DOORS to Frost.legacy("FROSTED")
            "BLUR_SWEEP" -> CURTAIN to Frost.legacy("FROSTED")
            "BLUR" -> FOCUS to null
            else -> null
        }
    }
}

/**
 * How frosted liquid glass is ([VeilLook.frost]), from 0, clear as water, to 1, frosted. Clear glass barely blurs:
 * the app shows through it sharply and the glass reads by its light and edges, like water in a glass. Frost adds blur
 * and tint. Up to version 0.4.0-beta.3 there were three steps, Clear, Regular and Frosted.
 */
object Frost {
    const val DEFAULT = 0.15f

    /** The glass's share of the full blur. */
    fun blur(frost: Float): Float = 0.02f + 0.98f * frost.coerceIn(0f, 1f).pow(1.6f)

    /** How much of the color's glass tint it takes. */
    fun tint(frost: Float): Float = 0.55f + 1.15f * frost.coerceIn(0f, 1f)

    /** The tint's opacity on phones that can't blur other apps, so the glass still covers. */
    fun unblurred(frost: Float): Float = 0.5f + 0.38f * frost.coerceIn(0f, 1f)

    fun label(frost: Float): String = when {
        frost < 0.12f -> "Clear"
        frost < 0.4f -> "Lightly frosted"
        frost < 0.75f -> "Frosted"
        else -> "Heavily frosted"
    }

    /** The old steps' places on the scale. */
    fun legacy(name: String?): Float? = when (name) {
        "CLEAR" -> 0.08f
        "REGULAR" -> 0.3f
        "FROSTED" -> 1f
        else -> null
    }
}

enum class VeilColor(val label: String) {
    BLACK("Black"),
    GRAPHITE("Graphite"),
    WALLPAPER("Wallpaper"),
    LIGHT("Light"),
}

enum class SweepFrom(val label: String, val reveal: RevealFrom) {
    LEFT("From the left", RevealFrom.LEFT),
    RIGHT("From the right", RevealFrom.RIGHT),
    TOP("From the top", RevealFrom.TOP),
    BOTTOM("From the bottom", RevealFrom.BOTTOM),
    ;

    /** Moves left or right, rather than up or down. */
    val sideways get() = this == LEFT || this == RIGHT
}

/** Which way an animation opens: with the phone, or always the same way on the screen, however it's held. */
enum class OpenWay(val label: String) {
    FOLD("With the fold"),
    SIDEWAYS("Side to side"),
    UPRIGHT("Up and down"),
}

/** The light along the animation's moving edges. */
sealed interface EdgeColor {
    /** The color that goes with the chosen veil color. */
    data object Theme : EdgeColor

    data object None : EdgeColor

    /** No color at all: just light and shade, as on the edge of real glass. */
    data object Clear : EdgeColor

    data class Custom(val argb: Int) : EdgeColor

    fun encode(): String = when (this) {
        Theme -> "theme"
        None -> "none"
        Clear -> "clear"
        is Custom -> "#%08X".format(argb)
    }

    companion object {
        fun decode(s: String?): EdgeColor? = when {
            s == null -> null
            s == "theme" -> Theme
            s == "none" -> None
            s == "clear" -> Clear
            s.startsWith("#") -> s.drop(1).toLongOrNull(16)?.let { Custom(it.toInt()) }
            else -> null
        }

        val PRESETS: List<Pair<String, Int>> = listOf(
            "White" to 0xFFFFFFFF.toInt(),
            "Ice" to 0xFF9FD8FF.toInt(),
            "Lilac" to 0xFFC9B6FF.toInt(),
            "Rose" to 0xFFFF9EC4.toInt(),
            "Amber" to 0xFFFFC46B.toInt(),
            "Mint" to 0xFF8FF0C8.toInt(),
        )
    }
}

/** Everything about how one direction (unfolding or folding) looks. */
data class VeilLook(
    val style: VeilStyle = VeilStyle.DOORS,
    /** The color, or the glass's tint. */
    val color: VeilColor = VeilColor.BLACK,
    val edge: EdgeColor = EdgeColor.Theme,
    val from: SweepFrom = SweepFrom.LEFT,
    /** For styles that [VeilStyle.turns]. */
    val way: OpenWay = OpenWay.FOLD,
    /** Liquid glass instead of a solid color, for whichever animation is chosen. */
    val glass: Boolean = false,
    /** How frosted the glass is, 0 to 1 ([Frost]). */
    val frost: Float = Frost.DEFAULT,
    /** A custom animation, which then takes the place of [style]. */
    val custom: CustomAnimation? = null,
) {
    val name: String get() = custom?.name ?: style.label
}

/** How closely the animation follows the hand. [omega] is the spring's natural frequency, rad/s. */
enum class MotionFeel(val label: String, val omega: Float) {
    SOFT("Soft", 14f),
    BALANCED("Balanced", 22f),
    SNAPPY("Snappy", 34f),
}

/** Hinge range over which the screen is revealed while unfolding. Folding mirrors it. */
enum class RevealRange(val label: String, val fromDeg: Float, val toDeg: Float) {
    EARLY("By 70°", 15f, 70f),
    MIDDLE("By 90°", 18f, 90f),
    LATE("By 120°", 25f, 120f),
}

/**
 * How long the hinge has to rest before the animation finishes by itself. Shorter stops just pause it. There's
 * deliberately no "never": a cover that waits for more movement would leave a dark screen in front of someone
 * who has stopped.
 */
enum class PauseFinish(val label: String, val ms: Long) {
    SHORT("0.5 s", 500),
    NORMAL("1 s", 1_000),
    LONG("1.5 s", 1_500),
    LONGER("2 s", 2_000),
}

/** How long the screen stays at its current rotation after the animation ends. */
enum class RotationHold(val label: String, val ms: Long) {
    OFF("Off", 0),
    ONE("1 s", 1_000),
    TWO("2 s", 2_000),
    THREE("3 s", 3_000),
}

/** How long Early wake waits after the lid switch before asking for the inner screen. */
enum class WakeSpeed(val label: String, val delayMs: Long, val blurb: String) {
    INSTANT("Instant", 0, "Asks the moment the lid switch opens. A squeeze that parts the halves may blink the cover screen."),
    FAST("Fast", 50, "Waits 0.05 s, enough to ignore most squeezes."),
    CAREFUL("Careful", 150, "Waits 0.15 s, like version 0.2.0."),
}

/**
 * With both screens lit: when a fold moves the app to the cover screen. The move turns both screens off for a moment, so
 * it's made while the cover screen is still dark, and the cover screen then comes on once, with the app.
 */
enum class Handover(val label: String, val deg: Int, val blurb: String) {
    EARLY("Half-way", 70, "The inner screen fades out and the app comes up on the cover screen while you're still closing the phone."),
    LATE("Nearly shut", 45, "The inner screen stays on longer, and the app comes up on the cover screen about when the phone shuts."),
    SHUT(
        "Once shut", -1,
        "The cover screen shows the look above while you fold. It then goes black for a moment after the phone shuts, before the app appears.",
    ),
}

/** What the cover screen shows while both screens are lit. */
enum class CoverStyle(val label: String, val blurb: String) {
    APP("Your app", "A picture of the app you're in, blurring and growing into the inner screen as the phone opens"),
    GLOW("Glow", "Soft lights that drift towards the hinge as the phone opens"),
    COLOR("Color", "One plain color, dimming as the phone opens"),
    DARK("Dark", "Fades to black as the phone opens, and back up as it shuts"),
}

/** How the cover screen looks while both screens are lit. The amounts are 0 to 1. */
data class CoverLook(
    val style: CoverStyle = CoverStyle.GLOW,
    /** The glow's or the plain color; null takes the wallpaper's own. */
    val color: Int? = null,
    /** How blurred the app picture gets. */
    val blur: Float = 0.6f,
    /** How far it dims by the time the phone is open. */
    val dim: Float = 0.65f,
    /** The light along the hinge. */
    val hinge: Float = 0.4f,
    /** How much it moves with the hinge. */
    val drift: Float = 0.5f,
)

/** What's behind everything else on the always-on cover screen. */
enum class AlwaysBack(val label: String) { ANIMATED("Animated"), PICTURES("Pictures"), GLOW("Glow"), BLACK("Black") }

/** The built-in animations, drawn by [ScenePainter]. [fps] is enough for how fast each one moves, and no more. */
enum class AlwaysScene(val label: String, val fps: Int = 30) {
    AURORA("Aurora"),
    SILK("Silk"),
    LAVA("Lava lamp"),
    WAVES("Waves"),
    STARS("Night sky"),
    RAIN("Rain", 60),
    SNOW("Snow"),
    FIREFLIES("Fireflies"),
    RIPPLES("Ripples"),
}

/** [digits]: it shows the time in figures, so 12 or 24 hours matters. [seconds]: it can show them. */
enum class ClockFace(val label: String, val digits: Boolean = true, val seconds: Boolean = false) {
    NONE("None", digits = false),
    LINE("One line", seconds = true),
    STACKED("Stacked"),
    OUTLINE("Outline"),
    FLIP("Flip"),
    RING("Ring", seconds = true),
    DIAL("Dial", digits = false, seconds = true),
    WORDS("In words", digits = false),
}

/** Android's own typefaces, which every phone has. */
enum class ClockFont(val label: String, val family: String) {
    STANDARD("Standard", "sans-serif"),
    NARROW("Narrow", "sans-serif-condensed"),
    SERIF("Serif", "serif"),
    TYPEWRITER("Typewriter", "monospace"),
    HANDWRITING("Handwriting", "cursive"),
}

/** How thick the clock is: [first] for the hours, [second] for the minutes. */
enum class ClockWeight(val label: String, val first: Int, val second: Int) {
    THIN("Thin", 100, 100),
    LIGHT("Light", 300, 300),
    MIXED("Mixed", 500, 300),
    BOLD("Bold", 700, 700),
}

enum class HourStyle(val label: String) { PHONE("As the phone"), TWELVE("12-hour"), TWENTY_FOUR("24-hour") }

/** The date, in the phone's language. [skeleton] picks the parts; Android puts them in order. */
enum class DateStyle(val skeleton: String?) { OFF(null), SHORT("EEEMMMd"), LONG("EEEEMMMMd"), DAY("EEEE"), NUMBERS("yMMdd") }

/** Where the clock and text are on the screen, up and down, and to which side they line up. */
enum class TextPlace(val label: String) { TOP("Top"), MIDDLE("Middle"), BOTTOM("Bottom") }

enum class TextSide(val label: String) { LEFT("Left"), CENTER("Center"), RIGHT("Right") }

/** Where the widgets go: the clock and text take the rest of the screen. Turned sideways, they're beside each other. */
enum class WidgetsAt(val label: String, val sideways: String) {
    TOP("Above the clock", "Left of the clock"),
    BOTTOM("Below the clock", "Right of the clock"),
}

/** How long each picture stays. */
enum class SlideEvery(val label: String, val ms: Long) {
    TEN("10 s", 10_000),
    THIRTY("30 s", 30_000),
    MINUTE("1 min", 60_000),
    FIVE("5 min", 300_000),
    HOUR("1 hour", 3_600_000),
    DAY("1 day", 86_400_000),
}

/** Which way up it is, for a phone standing on its side. */
enum class AlwaysTurn(val label: String, val degrees: Int) { UP("Upright", 0), RIGHT("Right", 90), DOWN("Over", 180), LEFT("Left", 270) }

/** The always-on cover screen: what the back of the phone shows for as long as it's open. */
data class AlwaysLook(
    val on: Boolean = false,
    val back: AlwaysBack = AlwaysBack.GLOW,
    /** The glow's color; null takes the wallpaper's own. */
    val color: Int? = null,
    /** File names in its [app.foldate.ui.PictureBox], in the order they're shown. GIFs and animated WebPs move. */
    val pictures: List<String> = emptyList(),
    val every: SlideEvery = SlideEvery.THIRTY,
    /** Fill the screen, cutting off the edges, rather than showing the whole picture. */
    val fill: Boolean = true,
    val scene: AlwaysScene = AlwaysScene.AURORA,
    /** The animation's color; null keeps its own. */
    val tint: Int? = null,
    /** The animation's speed and how much of it there is: 0 to 1, with 0.5 as it was made. */
    val speed: Float = 0.5f,
    val amount: Float = 0.5f,
    /** While the phone plays something, an animation that moves to it takes the background's place. */
    val music: Boolean = false,
    val sound: SoundLook = SoundLook(),
    val clock: ClockFace = ClockFace.STACKED,
    val font: ClockFont = ClockFont.STANDARD,
    val weight: ClockWeight = ClockWeight.MIXED,
    /** 0 to 1. The largest fills the screen's width. */
    val clockSize: Float = 0.5f,
    val textSize: Float = 0.5f,
    /** The color of the clock and text; null is white. */
    val ink: Int? = null,
    val hours: HourStyle = HourStyle.PHONE,
    val seconds: Boolean = false,
    val place: TextPlace = TextPlace.MIDDLE,
    val side: TextSide = TextSide.CENTER,
    val date: DateStyle = DateStyle.SHORT,
    val battery: Boolean = false,
    /** The next alarm, when it's within a day. */
    val alarm: Boolean = false,
    val message: String = "",
    /** A second clock, for another place: its time zone, or null. */
    val zone: String? = null,
    /** Counts down to this day (days since 1970), or null. */
    val countTo: Long? = null,
    val countName: String = "",
    val widgetsAt: WidgetsAt = WidgetsAt.BOTTOM,
    /** 0 to 1. */
    val brightness: Float = 0.6f,
    val night: AtNight = AtNight.SAME,
    val stay: StayOn = StayOn.ALWAYS,
    val turn: AlwaysTurn = AlwaysTurn.UP,
    val chargingOnly: Boolean = false,
) {
    /**
     * This with [other]'s design. What's the user's own stays: pictures, message, widgets, what to show, and the screen's settings.
     * So does the music mode, which has designs of its own.
     */
    fun designedLike(other: AlwaysLook) = copy(
        back = other.back, color = other.color, scene = other.scene, tint = other.tint, speed = other.speed, amount = other.amount,
        clock = other.clock, font = other.font, weight = other.weight, clockSize = other.clockSize, textSize = other.textSize,
        ink = other.ink, seconds = other.seconds, place = other.place, side = other.side, date = other.date,
    )

    companion object {
        /** Designs to start from. */
        val PRESETS: List<Pair<String, AlwaysLook>> = listOf(
            "Classic" to AlwaysLook(),
            "Northern lights" to AlwaysLook(
                back = AlwaysBack.ANIMATED, scene = AlwaysScene.AURORA, clock = ClockFace.LINE, weight = ClockWeight.THIN,
                clockSize = 0.62f, place = TextPlace.BOTTOM, date = DateStyle.LONG,
            ),
            "Night sky" to AlwaysLook(
                back = AlwaysBack.ANIMATED, scene = AlwaysScene.STARS, clock = ClockFace.WORDS, weight = ClockWeight.MIXED,
                place = TextPlace.BOTTOM, side = TextSide.LEFT,
            ),
            "Lava lamp" to AlwaysLook(
                back = AlwaysBack.ANIMATED, scene = AlwaysScene.LAVA, clock = ClockFace.OUTLINE, weight = ClockWeight.BOLD, clockSize = 0.7f,
                date = DateStyle.OFF,
            ),
            "Rainy day" to AlwaysLook(
                back = AlwaysBack.ANIMATED, scene = AlwaysScene.RAIN, clock = ClockFace.STACKED, weight = ClockWeight.THIN,
                place = TextPlace.TOP, side = TextSide.LEFT, date = DateStyle.DAY,
            ),
            "Silk" to AlwaysLook(back = AlwaysBack.ANIMATED, scene = AlwaysScene.SILK, clock = ClockFace.RING),
            "Flip clock" to AlwaysLook(back = AlwaysBack.BLACK, clock = ClockFace.FLIP, weight = ClockWeight.BOLD, date = DateStyle.LONG),
            "Watch" to AlwaysLook(back = AlwaysBack.BLACK, clock = ClockFace.DIAL, clockSize = 0.7f, seconds = true),
            "Minimal" to AlwaysLook(
                back = AlwaysBack.BLACK, clock = ClockFace.LINE, weight = ClockWeight.THIN, clockSize = 0.35f, date = DateStyle.OFF,
            ),
        )
    }
}

data class MotionSettings(
    val unfold: VeilLook = VeilLook(style = VeilStyle.DOORS, glass = true, edge = EdgeColor.Clear),
    val fold: VeilLook = VeilLook(style = VeilStyle.FOCUS),
    /** Animate folding too. */
    val foldOn: Boolean = true,
    /** Folding uses the unfold look. */
    val foldSame: Boolean = true,
    val feel: MotionFeel = MotionFeel.BALANCED,
    val reveal: RevealRange = RevealRange.MIDDLE,
    val pause: PauseFinish = PauseFinish.NORMAL,
    val rotationHold: RotationHold = RotationHold.ONE,
    /** Ask One UI for the inner screen as soon as opening starts (Power mode). */
    val earlyWake: Boolean = true,
    val wakeSpeed: WakeSpeed = WakeSpeed.FAST,
    /** Light both screens from the start of an opening or fold until it's complete, on phones that can. */
    val bothScreens: Boolean = true,
    val handover: Handover = Handover.EARLY,
    val cover: CoverLook = CoverLook(),
    val always: AlwaysLook = AlwaysLook(),
    /** Always-on designs the user saved, oldest first. */
    val designs: List<SavedDesign> = emptyList(),
    /** Run the live animation service. */
    val live: Boolean = false,
    /** Animations the user made, newest last. */
    val customs: List<CustomAnimation> = emptyList(),
) {
    val foldLook: VeilLook get() = if (foldSame) unfold else fold
}

/** Settings in SharedPreferences, exposed as a StateFlow so the screen and the live service see the same values. */
class MotionSettingsStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("motion", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<MotionSettings> = _settings.asStateFlow()

    fun update(change: (MotionSettings) -> MotionSettings) {
        val before = _settings.value
        val next = change(before)
        if (next == before) return
        _settings.value = next
        // Keep the Quick Settings tile in step, wherever the change came from.
        if (next.live != before.live) {
            runCatching { TileService.requestListeningState(appContext, ComponentName(appContext, AnimationTile::class.java)) }
        }
        prefs.edit {
            putLook("u", next.unfold)
            putLook("f", next.fold)
            putBoolean("foldOn", next.foldOn)
            putBoolean("foldSame", next.foldSame)
            putString("feel", next.feel.name)
            putString("reveal", next.reveal.name)
            putString("pause", next.pause.name)
            putString("rotationHold", next.rotationHold.name)
            putBoolean("earlyWake", next.earlyWake)
            putString("wakeSpeed", next.wakeSpeed.name)
            putBoolean("bothScreens", next.bothScreens)
            putString("handover", next.handover.name)
            putString("cover.style", next.cover.style.name)
            next.cover.color.let { if (it == null) remove("cover.color") else putInt("cover.color", it) }
            putFloat("cover.blur", next.cover.blur)
            putFloat("cover.dim", next.cover.dim)
            putFloat("cover.hinge", next.cover.hinge)
            putFloat("cover.drift", next.cover.drift)
            next.always.let { a ->
                putBoolean("always.on", a.on)
                putString("always.back", a.back.name)
                if (a.color == null) remove("always.color") else putInt("always.color", a.color)
                putString("always.pictures", a.pictures.joinToString("\n"))
                putString("always.every", a.every.name)
                putBoolean("always.fill", a.fill)
                putString("always.scene", a.scene.name)
                if (a.tint == null) remove("always.tint") else putInt("always.tint", a.tint)
                putFloat("always.speed", a.speed)
                putFloat("always.amount", a.amount)
                putBoolean("always.music", a.music)
                putString("always.sound", a.sound.fields().joinToString("&") { (k, v) -> "$k=$v" })
                putString("always.clock", a.clock.name)
                putString("always.font", a.font.name)
                putString("always.weight", a.weight.name)
                putFloat("always.clockSize", a.clockSize)
                putFloat("always.textSize", a.textSize)
                if (a.ink == null) remove("always.ink") else putInt("always.ink", a.ink)
                putString("always.hours", a.hours.name)
                putBoolean("always.seconds", a.seconds)
                putString("always.place", a.place.name)
                putString("always.side", a.side.name)
                putString("always.dateStyle", a.date.name)
                putBoolean("always.alarm", a.alarm)
                putBoolean("always.battery", a.battery)
                putString("always.message", a.message)
                putString("always.zone", a.zone)
                if (a.countTo == null) remove("always.countTo") else putLong("always.countTo", a.countTo)
                putString("always.countName", a.countName)
                putString("always.widgetsAt", a.widgetsAt.name)
                putString("always.night", a.night.name)
                putString("always.stay", a.stay.name)
                putFloat("always.brightness", a.brightness)
                putString("always.turn", a.turn.name)
                putBoolean("always.chargingOnly", a.chargingOnly)
            }
            putString("designs", SavedDesign.encodeAll(next.designs))
            putBoolean("live", next.live)
            putString("customs", CustomAnimation.encodeAll(next.customs))
        }
    }

    private fun SharedPreferences.Editor.putLook(key: String, look: VeilLook) {
        putString("$key.style", look.style.name)
        putString("$key.color", look.color.name)
        putString("$key.edge", look.edge.encode())
        putString("$key.from", look.from.name)
        putString("$key.way", look.way.name)
        putBoolean("$key.glass", look.glass)
        putFloat("$key.frost", look.frost)
        putString("$key.custom", look.custom?.encode())
    }

    private fun loadLook(key: String, fallback: VeilLook, legacy: Boolean): VeilLook {
        // Version 0.2.0 kept one look under "style" and "color".
        val styleKey = if (legacy && !prefs.contains("$key.style")) "style" else "$key.style"
        val colorKey = if (legacy && !prefs.contains("$key.color")) "color" else "$key.color"
        val styleName = prefs.getString(styleKey, null)
        // Version 0.4.0 and earlier: some styles were glass.
        val old = VeilStyle.legacy(styleName)
        val glass = when {
            prefs.contains("$key.glass") -> prefs.getBoolean("$key.glass", fallback.glass)
            old != null -> old.second != null
            styleName != null -> false
            else -> fallback.glass
        }
        return VeilLook(
            style = old?.first ?: enumOr(styleName, fallback.style),
            color = enumOr(prefs.getString(colorKey, null), fallback.color),
            edge = EdgeColor.decode(prefs.getString("$key.edge", null)) ?: fallback.edge,
            from = enumOr(prefs.getString("$key.from", null), fallback.from),
            way = enumOr(prefs.getString("$key.way", null), fallback.way),
            glass = glass,
            frost = when {
                prefs.contains("$key.frost") -> prefs.getFloat("$key.frost", fallback.frost)
                else -> Frost.legacy(prefs.getString("$key.clarity", null)) ?: old?.second ?: fallback.frost
            }.coerceIn(0f, 1f),
            custom = CustomAnimation.decode(prefs.getString("$key.custom", null)),
        )
    }

    private fun load(): MotionSettings {
        val d = MotionSettings()
        return MotionSettings(
            unfold = loadLook("u", d.unfold, legacy = true),
            fold = loadLook("f", d.fold, legacy = false),
            foldOn = prefs.getBoolean("foldOn", d.foldOn),
            foldSame = prefs.getBoolean("foldSame", d.foldSame),
            feel = enumOr(prefs.getString("feel", null), d.feel),
            reveal = enumOr(prefs.getString("reveal", null), d.reveal),
            pause = enumOr(prefs.getString("pause", null), d.pause),
            rotationHold = enumOr(prefs.getString("rotationHold", null), d.rotationHold),
            earlyWake = prefs.getBoolean("earlyWake", d.earlyWake),
            wakeSpeed = enumOr(prefs.getString("wakeSpeed", null), d.wakeSpeed),
            bothScreens = prefs.getBoolean("bothScreens", d.bothScreens),
            handover = enumOr(prefs.getString("handover", null), d.handover),
            cover = CoverLook(
                style = enumOr(prefs.getString("cover.style", null), d.cover.style),
                color = if (prefs.contains("cover.color")) prefs.getInt("cover.color", 0) else null,
                blur = prefs.getFloat("cover.blur", d.cover.blur).coerceIn(0f, 1f),
                dim = prefs.getFloat("cover.dim", d.cover.dim).coerceIn(0f, 1f),
                hinge = prefs.getFloat("cover.hinge", d.cover.hinge).coerceIn(0f, 1f),
                drift = prefs.getFloat("cover.drift", d.cover.drift).coerceIn(0f, 1f),
            ),
            always = AlwaysLook(
                on = prefs.getBoolean("always.on", d.always.on),
                back = enumOr(prefs.getString("always.back", null), d.always.back),
                color = if (prefs.contains("always.color")) prefs.getInt("always.color", 0) else null,
                pictures = prefs.getString("always.pictures", null).orEmpty().split('\n').filter { it.isNotBlank() },
                every = enumOr(prefs.getString("always.every", null), d.always.every),
                fill = prefs.getBoolean("always.fill", d.always.fill),
                clock = enumOr(prefs.getString("always.clock", null), d.always.clock),
                scene = enumOr(prefs.getString("always.scene", null), d.always.scene),
                tint = if (prefs.contains("always.tint")) prefs.getInt("always.tint", 0) else null,
                speed = prefs.getFloat("always.speed", d.always.speed).coerceIn(0f, 1f),
                amount = prefs.getFloat("always.amount", d.always.amount).coerceIn(0f, 1f),
                music = prefs.getBoolean("always.music", d.always.music),
                sound = SoundLook.of(fields(prefs.getString("always.sound", null).orEmpty())),
                font = enumOr(prefs.getString("always.font", null), d.always.font),
                // Before there was a choice, the clock on one line was light throughout.
                weight = enumOr(
                    prefs.getString("always.weight", null),
                    if (prefs.getString("always.clock", null) == ClockFace.LINE.name) ClockWeight.LIGHT else d.always.weight,
                ),
                clockSize = prefs.getFloat("always.clockSize", d.always.clockSize).coerceIn(0f, 1f),
                textSize = prefs.getFloat("always.textSize", d.always.textSize).coerceIn(0f, 1f),
                ink = if (prefs.contains("always.ink")) prefs.getInt("always.ink", 0) else null,
                hours = enumOr(prefs.getString("always.hours", null), d.always.hours),
                seconds = prefs.getBoolean("always.seconds", d.always.seconds),
                place = enumOr(prefs.getString("always.place", null), d.always.place),
                side = enumOr(prefs.getString("always.side", null), d.always.side),
                // It used to be only on or off.
                date = enumOr(
                    prefs.getString("always.dateStyle", null),
                    if (prefs.getBoolean("always.date", true)) d.always.date else DateStyle.OFF,
                ),
                alarm = prefs.getBoolean("always.alarm", d.always.alarm),
                battery = prefs.getBoolean("always.battery", d.always.battery),
                message = prefs.getString("always.message", null).orEmpty(),
                zone = prefs.getString("always.zone", null),
                countTo = if (prefs.contains("always.countTo")) prefs.getLong("always.countTo", 0) else null,
                countName = prefs.getString("always.countName", null).orEmpty(),
                widgetsAt = enumOr(prefs.getString("always.widgetsAt", null), d.always.widgetsAt),
                night = enumOr(prefs.getString("always.night", null), d.always.night),
                stay = enumOr(prefs.getString("always.stay", null), d.always.stay),
                brightness = prefs.getFloat("always.brightness", d.always.brightness).coerceIn(0f, 1f),
                turn = enumOr(prefs.getString("always.turn", null), d.always.turn),
                chargingOnly = prefs.getBoolean("always.chargingOnly", d.always.chargingOnly),
            ),
            designs = SavedDesign.decodeAll(prefs.getString("designs", null)),
            live = prefs.getBoolean("live", d.live),
            customs = CustomAnimation.decodeAll(prefs.getString("customs", null)),
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback
}
