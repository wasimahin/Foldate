// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [glass] styles blur the real screen behind them (Android's cross-window blur). [sweeps] styles move from one
 * side to the other, so they take a direction.
 */
enum class VeilStyle(val label: String, val blurb: String, val glass: Boolean = false, val sweeps: Boolean = false) {
    DOORS("Doors", "Two panels part from the hinge, like the phone opening"),
    BLUR("Blur", "The screen comes into focus as the hinge moves", glass = true),
    BLUR_SWEEP("Blur sweep", "The blur clears from one side of the screen to the other", glass = true, sweeps = true),
    FROSTED_DOORS("Frosted doors", "Two panes of frosted glass slide apart from the hinge", glass = true),
    IRIS("Iris", "A circle opens from the middle of the screen"),
    SEAM("Seam light", "A soft light spreads out from the hinge"),
    CURTAIN("Curtain", "A panel slides away to one side", sweeps = true),
    BLINDS("Blinds", "Slats turn open from the hinge outwards, like window blinds"),
    FADE("Fade", "A plain fade, the calmest option"),
}

enum class VeilColor(val label: String) {
    BLACK("Black"),
    GRAPHITE("Graphite"),
    WALLPAPER("Wallpaper"),
    LIGHT("Light"),
}

enum class SweepFrom(val label: String) {
    LEFT("From the left"),
    RIGHT("From the right"),
}

/** The light along the animation's moving edges. */
sealed interface EdgeColor {
    /** The color that goes with the chosen veil color. */
    data object Theme : EdgeColor

    data object None : EdgeColor

    data class Custom(val argb: Int) : EdgeColor

    fun encode(): String = when (this) {
        Theme -> "theme"
        None -> "none"
        is Custom -> "#%08X".format(argb)
    }

    companion object {
        fun decode(s: String?): EdgeColor? = when {
            s == null -> null
            s == "theme" -> Theme
            s == "none" -> None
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
    val color: VeilColor = VeilColor.BLACK,
    val edge: EdgeColor = EdgeColor.Theme,
    val from: SweepFrom = SweepFrom.LEFT,
)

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

data class MotionSettings(
    val unfold: VeilLook = VeilLook(),
    val fold: VeilLook = VeilLook(style = VeilStyle.BLUR),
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
    /** Run the live animation service. */
    val live: Boolean = false,
) {
    val foldLook: VeilLook get() = if (foldSame) unfold else fold
}

/** Settings in SharedPreferences, exposed as a StateFlow so the screen and the live service see the same values. */
class MotionSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("motion", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<MotionSettings> = _settings.asStateFlow()

    fun update(change: (MotionSettings) -> MotionSettings) {
        val next = change(_settings.value)
        if (next == _settings.value) return
        _settings.value = next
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
            putBoolean("live", next.live)
        }
    }

    private fun SharedPreferences.Editor.putLook(key: String, look: VeilLook) {
        putString("$key.style", look.style.name)
        putString("$key.color", look.color.name)
        putString("$key.edge", look.edge.encode())
        putString("$key.from", look.from.name)
    }

    private fun loadLook(key: String, fallback: VeilLook, legacy: Boolean): VeilLook {
        // Version 0.2.0 kept one look under "style" and "color".
        val styleKey = if (legacy && !prefs.contains("$key.style")) "style" else "$key.style"
        val colorKey = if (legacy && !prefs.contains("$key.color")) "color" else "$key.color"
        return VeilLook(
            style = enumOr(prefs.getString(styleKey, null), fallback.style),
            color = enumOr(prefs.getString(colorKey, null), fallback.color),
            edge = EdgeColor.decode(prefs.getString("$key.edge", null)) ?: fallback.edge,
            from = enumOr(prefs.getString("$key.from", null), fallback.from),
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
            live = prefs.getBoolean("live", d.live),
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback
}
