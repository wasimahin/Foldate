// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.icu.text.TimeZoneNames
import android.icu.util.TimeZone as IcuTimeZone
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** What the always-on cover screen does from [NIGHT_FROM] to [NIGHT_TO]. */
enum class AtNight(val label: String) { SAME("As usual"), DIM("Dimmer"), OFF("Off") }

/** How long the always-on cover screen stays on after the phone was opened or unlocked. */
enum class StayOn(val label: String, val ms: Long) {
    ALWAYS("Until it's shut", 0),
    FIVE("5 min", 5 * 60_000L),
    FIFTEEN("15 min", 15 * 60_000L),
    HALF_HOUR("30 min", 30 * 60_000L),
    HOUR("1 hour", 60 * 60_000L),
}

internal const val NIGHT_FROM = 22 * 60
internal const val NIGHT_TO = 7 * 60

internal fun isNight(at: Calendar): Boolean = (at.get(Calendar.HOUR_OF_DAY) * 60 + at.get(Calendar.MINUTE)).let { it >= NIGHT_FROM || it < NIGHT_TO }

/** How long until night begins or ends, in ms. */
internal fun untilNightChanges(at: Calendar): Long {
    val now = at.get(Calendar.HOUR_OF_DAY) * 3_600 + at.get(Calendar.MINUTE) * 60 + at.get(Calendar.SECOND)
    val next = if (isNight(at)) NIGHT_TO * 60 else NIGHT_FROM * 60
    return Math.floorMod(next - now, 24 * 3_600).let { if (it == 0) 24 * 3_600 else it } * 1_000L
}

/**
 * How long the always-on cover screen has been up, for [StayOn]. Once its time is over it stays off until [fresh]: the
 * phone was shut, or its screen went off.
 */
internal class StayTimer {
    private var since = -1L

    fun fresh() {
        since = -1L
    }

    /** It's on: the time runs from the first call. */
    fun on(now: Long) {
        if (since < 0) since = now
    }

    fun over(stay: StayOn, now: Long): Boolean = stay.ms > 0 && since >= 0 && now - since >= stay.ms

    /** How long it still has, or null if there's nothing to wait for. */
    fun left(stay: StayOn, now: Long): Long? = if (stay.ms == 0L || since < 0) null else (since + stay.ms - now).takeIf { it > 0 }
}

/** "12 days to Holiday", from [today] to [day] (days since 1970), or null once it's past. */
internal fun countdownText(name: String, day: Long, today: Long): String? {
    val what = name.trim()
    val left = day - today
    return when {
        left < 0 -> null
        left == 0L -> if (what.isEmpty()) "Today" else "$what today"
        left == 1L -> if (what.isEmpty()) "Tomorrow" else "$what tomorrow"
        else -> if (what.isEmpty()) "$left days to go" else "$left days to $what"
    }
}

/** The day [at] falls on where the phone is, in days since 1970. */
internal fun dayOf(at: Calendar): Long = Math.floorDiv(at.timeInMillis + at.timeZone.getOffset(at.timeInMillis), 86_400_000L)

/** The time in [zone], with the day when it's another one there: "Tokyo 06:40 Thu". */
internal fun zoneText(city: String, zone: TimeZone, now: Calendar, time: (Calendar) -> String, day: (Calendar) -> String): String {
    val there = Calendar.getInstance(zone).apply { timeInMillis = now.timeInMillis }
    val other = there.get(Calendar.DAY_OF_YEAR) != now.get(Calendar.DAY_OF_YEAR)
    return "$city ${time(there)}" + if (other) " ${day(there)}" else ""
}

/** The places there's a time for, named in the phone's language. */
internal object Zones {
    class Place(val id: String, val city: String)

    fun city(id: String): String = runCatching { TimeZoneNames.getInstance(Locale.getDefault()).getExemplarLocationName(id) }.getOrNull()
        ?: id.substringAfterLast('/').replace('_', ' ')

    /** Slow the first time: call it off the main thread. */
    fun all(): List<Place> = IcuTimeZone.getAvailableIDs(IcuTimeZone.SystemTimeZoneType.CANONICAL_LOCATION, null, null)
        .map { Place(it, city(it)) }.sortedBy { it.city }
}

/** A design the user saved under a name. */
data class SavedDesign(val name: String, val look: AlwaysLook) {
    fun encode() = look.encodeDesign() + "&name=" + URLEncoder.encode(name, "UTF-8")

    companion object {
        fun decode(line: String): SavedDesign? {
            val look = decodeDesign(line) ?: return null
            val name = fields(line)["name"]?.trim().orEmpty()
            return if (name.isEmpty()) null else SavedDesign(name, look)
        }

        fun decodeAll(text: String?): List<SavedDesign> = text.orEmpty().lines().mapNotNull { decode(it) }

        fun encodeAll(designs: List<SavedDesign>) = designs.joinToString("\n") { it.encode() }
    }
}

/** What [AlwaysLook.designedLike] takes over, as one line of text. */
internal fun AlwaysLook.encodeDesign(): String = listOf(
    "back" to back.name, "color" to "${color ?: ""}", "scene" to scene.name, "tint" to "${tint ?: ""}", "speed" to "$speed", "amount" to "$amount",
    "clock" to clock.name, "font" to font.name, "weight" to weight.name, "clockSize" to "$clockSize", "textSize" to "$textSize",
    "ink" to "${ink ?: ""}", "seconds" to "$seconds", "place" to place.name, "side" to side.name, "date" to date.name,
).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

/** Anything missing or unknown (from an older or newer Foldate) takes its default. */
internal fun decodeDesign(line: String): AlwaysLook? {
    val map = fields(line)
    if (map.isEmpty()) return null
    val d = AlwaysLook()
    fun part(key: String, fallback: Float) = (map[key]?.toFloatOrNull()?.takeIf { it.isFinite() } ?: fallback).coerceIn(0f, 1f)
    return AlwaysLook(
        back = pick(map["back"], d.back), color = map["color"]?.toIntOrNull(), scene = pick(map["scene"], d.scene), tint = map["tint"]?.toIntOrNull(),
        speed = part("speed", d.speed), amount = part("amount", d.amount), clock = pick(map["clock"], d.clock), font = pick(map["font"], d.font),
        weight = pick(map["weight"], d.weight), clockSize = part("clockSize", d.clockSize), textSize = part("textSize", d.textSize),
        ink = map["ink"]?.toIntOrNull(), seconds = map["seconds"]?.toBooleanStrictOrNull() ?: d.seconds, place = pick(map["place"], d.place),
        side = pick(map["side"], d.side), date = pick(map["date"], d.date),
    )
}

internal fun fields(line: String): Map<String, String> = line.split('&').mapNotNull { part ->
    val i = part.indexOf('=')
    if (i <= 0) null else part.take(i) to runCatching { URLDecoder.decode(part.substring(i + 1), "UTF-8") }.getOrDefault("")
}.toMap()

private inline fun <reified E : Enum<E>> pick(name: String?, fallback: E): E = enumValues<E>().firstOrNull { it.name == name } ?: fallback
