// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.flow

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Pure Kotlin (no Android imports): unit-tested in HingeAnalysisTest. */

enum class HingeKind { NO_SENSOR, WAITING, STOPS_ONLY, COARSE, CONTINUOUS }

enum class EventSource { HINGE, VENDOR_SENSOR, DISPLAY, WINDOW, SWITCH }

/** One thing that happened during a fold, on the SystemClock.elapsedRealtimeNanos() clock. */
data class FoldEvent(
    val atNanos: Long,
    val source: EventSource,
    val text: String,
    /** HINGE: the reported angle. */
    val angle: Int? = null,
    /** DISPLAY: which display, and whether it's now on. */
    val displayId: Int? = null,
    val screenOn: Boolean? = null,
    /** SWITCH: true when the main screen became the bigger (inner) panel. */
    val toInner: Boolean? = null,
)

/** One fold or unfold: the moment the main screen switched panels, and what happened around it. */
data class FoldMoment(val toInner: Boolean, val switchAt: Long, val events: List<FoldEvent>) {
    fun offsetMs(e: FoldEvent): Long = (e.atNanos - switchAt) / 1_000_000

    /** Main screen back on, in ms after the switch. */
    val screenOnMs: Long?
        get() = events.firstOrNull {
            it.source == EventSource.DISPLAY && it.displayId == 0 && it.screenOn == true && it.atNanos >= switchAt
        }?.let(::offsetMs)

    /** Each time Foldate's window got a new size after the switch, in ms. */
    val resizeMs: List<Long>
        get() = events.filter { it.source == EventSource.WINDOW && it.atNanos >= switchAt }.map(::offsetMs)

    val hingeBefore: FoldEvent? get() = events.lastOrNull { it.source == EventSource.HINGE && it.atNanos < switchAt }
    val hingeAfter: FoldEvent? get() = events.firstOrNull { it.source == EventSource.HINGE && it.atNanos >= switchAt }
}

data class ProbeSensor(
    val name: String,
    val vendor: String,
    val type: Int,
    val stringType: String,
    val resolution: Float,
    val maxRange: Float,
    val wakeUp: Boolean,
    val isPublic: Boolean,
    /** null = not tried yet, false = Android refused the listener. */
    val registered: Boolean?,
    val events: Int,
    val last: Float?,
)

data class ProbeState(
    val running: Boolean = false,
    val sensors: List<ProbeSensor> = emptyList(),
    /** Whole-degree values the public hinge sensor has reported. */
    val publicSeen: Set<Int> = emptySet(),
    val events: List<FoldEvent> = emptyList(),
    val displays: List<String> = emptyList(),
) {
    val publicSensor: ProbeSensor? get() = sensors.firstOrNull { it.isPublic }
    val kind: HingeKind
        get() = HingeAnalysis.classify(publicSensor != null, publicSeen)
}

object HingeAnalysis {
    private val STOPS = listOf(0, 90, 180)
    private const val STOP_TOLERANCE = 3
    private const val CONTINUOUS_MIN_VALUES = 8
    private const val NS_PER_MS = 1_000_000L

    /** How far before and after a screen switch events still count as part of that fold. Slow hands take seconds. */
    const val BEFORE_MS = 5_000L
    const val AFTER_MS = 3_000L

    fun classify(hasSensor: Boolean, seen: Set<Int>): HingeKind = when {
        !hasSensor -> HingeKind.NO_SENSOR
        seen.size < 2 -> HingeKind.WAITING
        seen.all { v -> STOPS.any { abs(v - it) <= STOP_TOLERANCE } } -> HingeKind.STOPS_ONLY
        seen.size >= CONTINUOUS_MIN_VALUES -> HingeKind.CONTINUOUS
        else -> HingeKind.COARSE
    }

    fun title(kind: HingeKind): String = when (kind) {
        HingeKind.NO_SENSOR -> "No hinge sensor"
        HingeKind.WAITING -> "Fold and unfold to test"
        HingeKind.STOPS_ONLY -> "Hinge stops only"
        HingeKind.COARSE -> "Coarse hinge angle"
        HingeKind.CONTINUOUS -> "Smooth hinge angle"
    }

    fun explain(kind: HingeKind, resolution: Float?): String = when (kind) {
        HingeKind.NO_SENSOR ->
            "This device doesn't report a hinge angle to apps. Foldate can still react when the screens switch."
        HingeKind.WAITING -> buildString {
            append("Keep this screen open, then fold the phone partway and open it again.")
            if (resolution != null && resolution >= 45f) {
                append(" The sensor says it reports in ${resolution.roundToInt()}° steps, so expect stops only.")
            }
        }
        HingeKind.STOPS_ONLY ->
            "Apps only learn 0°, 90° and 180°, so Foldate can tell that a fold happened but can't follow your hand. Smooth tracking needs Power mode."
        HingeKind.COARSE ->
            "Apps get a few angles in between, so animations can follow the hinge roughly."
        HingeKind.CONTINUOUS ->
            "Apps get a smooth angle, so animations can follow your hand without Power mode."
    }

    /**
     * One entry per screen switch, oldest first. Each takes the events from [BEFORE_MS] before to [AFTER_MS]
     * after its switch, but never past the halfway point to a neighbouring switch.
     */
    fun moments(events: List<FoldEvent>): List<FoldMoment> {
        val sorted = events.sortedBy { it.atNanos }
        val switches = sorted.filter { it.source == EventSource.SWITCH && it.toInner != null }
        return switches.mapIndexed { i, sw ->
            val prev = switches.getOrNull(i - 1)
            val next = switches.getOrNull(i + 1)
            val start = maxOf(sw.atNanos - BEFORE_MS * NS_PER_MS, prev?.let { (it.atNanos + sw.atNanos) / 2 } ?: Long.MIN_VALUE)
            val endExclusive = minOf(sw.atNanos + AFTER_MS * NS_PER_MS + 1, next?.let { (sw.atNanos + it.atNanos) / 2 } ?: Long.MAX_VALUE)
            FoldMoment(
                toInner = sw.toInner!!,
                switchAt = sw.atNanos,
                events = sorted.filter {
                    it.atNanos >= start && it.atNanos < endExclusive && (it.source != EventSource.SWITCH || it === sw)
                },
            )
        }
    }

    fun title(m: FoldMoment): String = if (m.toInner) "Unfold" else "Fold"

    /** Plain-English findings for one fold. */
    fun summary(m: FoldMoment): List<String> = buildList {
        val screen = if (m.toInner) "Inner screen" else "Cover screen"
        m.screenOnMs?.let { add("$screen on $it ms after the switch.") }
        val resizes = m.resizeMs
        if (resizes.isNotEmpty()) {
            val again = resizes.drop(1)
            add(
                "Foldate got its new size after ${resizes.first()} ms" +
                    if (again.isEmpty()) "." else ", then again at ${again.joinToString(", ") { "$it ms" }}.",
            )
        }
        val parts = buildList {
            m.hingeBefore?.let { add("${it.angle}° ${duration(-m.offsetMs(it))} before") }
            m.hingeAfter?.let { add("${it.angle}° ${duration(m.offsetMs(it))} after") }
        }
        if (parts.isNotEmpty()) add("Hinge sensor: ${parts.joinToString(", ")} the switch.")
    }

    /** One line per direction across all folds, e.g. "Unfolds: 2, screen on after 33, 21 ms". */
    fun overview(moments: List<FoldMoment>): List<String> = listOf(true, false).mapNotNull { inner ->
        val group = moments.filter { it.toInner == inner }
        if (group.isEmpty()) return@mapNotNull null
        val on = group.mapNotNull { it.screenOnMs }
        "${if (inner) "Unfolds" else "Folds"}: ${group.size}" +
            if (on.isEmpty()) "" else ", screen on after ${on.joinToString(", ")} ms"
    }

    /** Events relative to the switch: "-1900 ms  Hinge sensor: 90°", "0 ms  Unfolded…", "+33 ms  …". */
    fun timeline(m: FoldMoment): List<String> = m.events.map {
        val off = m.offsetMs(it)
        val stamp = when {
            off > 0 -> "+$off ms"
            off < 0 -> "$off ms"
            else -> "0 ms"
        }
        "$stamp  ${it.text}"
    }

    fun duration(ms: Long): String =
        if (ms < 1_000) "$ms ms" else String.format(Locale.US, "%.1f s", ms / 1_000.0)

    /** Plain-text report to paste into a bug report or chat. Contains no personal data. */
    fun report(state: ProbeState, model: String, build: String, sdk: Int, maxFolds: Int = 6): String = buildString {
        val kind = state.kind
        appendLine("Foldate hinge probe")
        appendLine("Device: $model, Android API $sdk, build $build")
        appendLine("Verdict: ${title(kind)}")
        appendLine("Public hinge angles seen: ${state.publicSeen.sorted().joinToString { "$it°" }.ifEmpty { "none" }}")
        appendLine()
        appendLine("Sensors:")
        if (state.sensors.isEmpty()) appendLine("  none")
        state.sensors.forEach { s ->
            appendLine(
                "  ${s.name} | ${s.vendor} | type ${s.type}${if (s.stringType.isNotBlank()) " (${s.stringType})" else ""}" +
                    " | res ${s.resolution} | range ${s.maxRange} | ${if (s.wakeUp) "wake-up" else "non-wake-up"}" +
                    " | listener ${when (s.registered) { true -> "ok"; false -> "refused"; null -> "not tried" }}" +
                    " | events ${s.events}",
            )
        }
        appendLine()
        appendLine("Displays: ${state.displays.joinToString("; ").ifEmpty { "unknown" }}")

        val all = moments(state.events)
        if (all.isNotEmpty()) {
            appendLine()
            overview(all).forEach { appendLine(it) }
        }
        val shown = all.takeLast(maxFolds)
        val firstNumber = all.size - shown.size + 1
        shown.forEachIndexed { i, m ->
            appendLine()
            appendLine("${title(m)} ${firstNumber + i}:")
            timeline(m).forEach { appendLine("  $it") }
            summary(m).forEach { appendLine("  $it") }
        }
        val inMoments = all.flatMap { it.events }.toSet()
        val loose = state.events.count { it.source != EventSource.SWITCH && it !in inMoments }
        if (loose > 0) {
            appendLine()
            appendLine("Readings with no screen switch nearby: $loose")
        }
    }
}
