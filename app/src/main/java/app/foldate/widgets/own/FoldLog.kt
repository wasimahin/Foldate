// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One day of using the phone: how often it was opened, in which hours, and how long each screen was on, in ms. */
data class FoldDay(val day: Long, val hours: List<Int> = NO_HOURS, val inner: Long = 0, val cover: Long = 0) {
    val opens: Int get() = hours.sum()
    val total: Long get() = inner + cover
    val isEmpty: Boolean get() = opens == 0 && total == 0L

    /** Its opens up to [hour] and [minute], taking an hour's as spread evenly over it. */
    fun opensBy(hour: Int, minute: Int): Float = hours.take(hour).sum() + hours[hour] * minute / 60f

    fun encode() = "$inner,$cover,${hours.joinToString(".")}"

    companion object {
        val NO_HOURS: List<Int> = List(24) { 0 }

        fun decode(day: Long, text: String?): FoldDay? {
            val p = text.orEmpty().split(',')
            if (p.size < 3) return null
            val hours = p[2].split('.').map { it.toIntOrNull()?.coerceAtLeast(0) ?: 0 }
            if (hours.size != 24) return null
            return FoldDay(day, hours, p[0].toLongOrNull()?.coerceAtLeast(0) ?: return null, p[1].toLongOrNull()?.coerceAtLeast(0) ?: return null)
        }
    }
}

/** What the widgets show: the last seven days, today last, and how many opens are [usual] by this time of day (null until it's known). */
data class FoldNow(val days: List<FoldDay>, val usual: Int? = null) {
    val today: FoldDay get() = days.last()
}

/**
 * Counts folds and the time each screen is on, from what it's told of the phone's state. Pure, so it can be tested. Times are the
 * clock on the wall ([wall], ms) and a clock that never jumps ([steady], ms).
 */
class FoldCounter(days: Map<Long, FoldDay> = emptyMap(), private val zone: () -> TimeZone = { TimeZone.getDefault() }) {
    private enum class Lit { NONE, INNER, COVER }

    private val days = HashMap(days)
    private var lit = Lit.NONE
    private var since = 0L
    private var open: Boolean? = null

    /** The days that changed since the last [taken]. */
    private val changed = HashSet<Long>()

    /** [opened] is null while it isn't known. An opening counts as the phone leaves its closed state, awake or not. */
    fun now(opened: Boolean?, awake: Boolean, wall: Long, steady: Long) {
        pass(wall, steady)
        if (open == false && opened == true) {
            val at = Calendar.getInstance(zone()).apply { timeInMillis = wall }
            edit(dayAt(wall)) { d -> d.copy(hours = d.hours.toMutableList().also { it[at.get(Calendar.HOUR_OF_DAY)]++ }) }
        }
        open = opened
        lit = if (!awake || opened == null) Lit.NONE else if (opened) Lit.INNER else Lit.COVER
    }

    /** Adds the time since the last call to the screen that was on, and to the days it fell on. */
    fun pass(wall: Long, steady: Long) {
        var left = (steady - since).coerceIn(0, MOST_AT_ONCE)
        since = steady
        if (lit == Lit.NONE) return
        var end = wall
        while (left > 0) {
            val day = dayAt(end - 1)
            val part = minOf(left, end - startOf(day)).coerceAtLeast(1)
            edit(day) { if (lit == Lit.INNER) it.copy(inner = it.inner + part) else it.copy(cover = it.cover + part) }
            left -= part
            end -= part
        }
    }

    fun read(wall: Long): FoldNow {
        val today = dayAt(wall)
        val at = Calendar.getInstance(zone()).apply { timeInMillis = wall }
        val before = (today - USUAL_DAYS until today).mapNotNull { days[it] }.filter { !it.isEmpty }
        val usual = if (before.size < LEAST_DAYS) null else {
            Math.round(before.map { it.opensBy(at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE)) }.average()).toInt()
        }
        return FoldNow((today - 6..today).map { days[it] ?: FoldDay(it) }, usual)
    }

    /** What to save: the changed days, and the ones that are too old to keep. */
    fun taken(wall: Long): Pair<List<FoldDay>, List<Long>> {
        val old = days.keys.filter { it < dayAt(wall) - KEEP_DAYS }
        old.forEach { days -= it }
        val now = changed.mapNotNull { days[it] }
        changed.clear()
        return now to old
    }

    fun clear() {
        days.clear()
        changed.clear()
    }

    private fun edit(day: Long, change: (FoldDay) -> FoldDay) {
        days[day] = change(days[day] ?: FoldDay(day))
        changed += day
    }

    private fun dayAt(wall: Long): Long = Math.floorDiv(wall + zone().getOffset(wall), DAY_MS)

    /** When [day] began. Midnight's own offset, which can differ from now's on the day the clocks change. */
    private fun startOf(day: Long): Long {
        val local = day * DAY_MS
        val z = zone()
        val guess = local - z.getOffset(local - z.rawOffset)
        return local - z.getOffset(guess)
    }

    companion object {
        private const val DAY_MS = 86_400_000L

        /** Longer than any real stretch between two calls: only a mistake gets there. */
        private const val MOST_AT_ONCE = DAY_MS
        const val KEEP_DAYS = 400L
        private const val USUAL_DAYS = 28L
        private const val LEAST_DAYS = 3
    }
}

/**
 * [FoldCounter] on this phone, told by the fold animation's service, which follows the hinge anyway. It counts only while that
 * runs. The numbers stay on the phone: they aren't sent anywhere or backed up. Any thread may use it.
 */
class FoldLog(context: Context) {
    private val prefs = context.getSharedPreferences("folds", Context.MODE_PRIVATE)
    private val counter by lazy {
        FoldCounter(
            prefs.all.mapNotNull { (key, value) ->
                val day = key.toLongOrNull() ?: return@mapNotNull null
                FoldDay.decode(day, value as? String)?.let { day to it }
            }.toMap(),
        )
    }
    private var last: Pair<Boolean?, Boolean>? = null
    private var savedAt = 0L

    /** Goes up when a fold or a screen change was counted, so whoever shows the numbers can look again. */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** The phone as it is now. Cheap when nothing changed, so it can be called for every hinge angle. */
    fun now(opened: Boolean?, awake: Boolean) {
        synchronized(this) {
            val state = opened to awake
            if (state == last) return
            last = state
            counter.now(opened, awake, System.currentTimeMillis(), SystemClock.elapsedRealtime())
            save()
        }
        _changes.value++
    }

    fun read(): FoldNow = synchronized(this) {
        val wall = System.currentTimeMillis()
        counter.pass(wall, SystemClock.elapsedRealtime())
        // The time so far would be lost if Android stopped Foldate now.
        if (SystemClock.elapsedRealtime() - savedAt > SAVE_EVERY_MS) save()
        counter.read(wall)
    }

    fun clear() {
        synchronized(this) {
            counter.clear()
            prefs.edit { clear() }
        }
        _changes.value++
    }

    private fun save() {
        savedAt = SystemClock.elapsedRealtime()
        val (days, old) = counter.taken(System.currentTimeMillis())
        prefs.edit {
            days.forEach { putString("${it.day}", it.encode()) }
            old.forEach { remove("$it") }
        }
    }

    private companion object {
        const val SAVE_EVERY_MS = 5 * 60_000L
    }
}
