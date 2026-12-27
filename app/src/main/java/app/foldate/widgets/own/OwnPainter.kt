// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import app.foldate.motion.AlwaysLook
import app.foldate.motion.ClockFace
import app.foldate.motion.ClockFont
import app.foldate.motion.ClockPainter
import app.foldate.motion.ClockWeight
import app.foldate.motion.chargeText
import app.foldate.motion.dayOf
import app.foldate.split.AppPair
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Draws any of Foldate's own widgets, from what it's set to ([OwnSpec]), how it looks ([OwnLook]) and what there is to show
 * ([OwnData]). The cover screen, Side Home, the picker and the editor all use it, so a widget is the same everywhere.
 *
 * The rules it keeps to: one thing, set large, and two short lines at most; one accent; a bigger size shows more. Everything is
 * centered, and figures and lines are at the same height in every widget of a size, so any of them look right side by side.
 */
internal class OwnPainter(context: Context) {
    private val pen = Pen()
    private val clock = ClockPainter(context)
    private val shape = Path()
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint()
    private val spot = RectF()

    /** Something is still turning over, such as a flip clock's cards: it wants another frame. */
    var moving = false
        private set

    /** Where each pair is, in the canvas's pixels, for a tap. */
    val pairSpots = ArrayList<Pair<RectF, AppPair>>()

    /** [cellsW] by [cellsH] is its size in the grid, which decides how much it shows. */
    fun draw(canvas: Canvas, width: Float, height: Float, cellsW: Int, cellsH: Int, spec: OwnSpec, look: OwnLook, data: OwnData, wallpaper: Int) {
        moving = false
        pairSpots.clear()
        if (width <= 0f || height <= 0f) return
        val face = spec.kind.faceAt(spec.face, cellsW, cellsH)
        val scale = min(width / (CELL * cellsW - GAP), height / (CELL * cellsH - GAP))
        val saved = canvas.save()
        canvas.scale(scale, scale)
        pen.canvas = canvas
        pen.look = look
        pen.colors = look.palette(wallpaper).let { if (spec.kind == Kind.BATTERY && data.battery.low) it.warning(look.material) else it }
        pen.w = width / scale
        pen.h = height / scale
        pen.run { face(face, spec, data) }
        canvas.restoreToCount(saved)
        for ((at, _) in pairSpots) at.set(at.left * scale, at.top * scale, at.right * scale, at.bottom * scale)
    }

    private val BatteryNow.low get() = level <= LOW && full == null

    private fun Palette.warning(material: Material): Palette {
        val light = material == Material.LIGHT || material == Material.COLOR
        return Palette(surface, edge, ink, onInk, if (light) 0xFFC63A2B.toInt() else 0xFFFF8F7D.toInt(), onAccent, cut)
    }

    private fun Pen.face(face: Face, spec: OwnSpec, data: OwnData) {
        if (face != Face.FULL && face != Face.ARCH && face != Face.CIRCLE && face != Face.PHOTO_TIME) surface()
        when (face) {
            Face.SHAPES -> shapes(data.folds.today)
            Face.SCREENS_WEEK -> screensWeek(data)
            Face.SHARE -> share(data.folds.today)
            Face.COUNT -> {
                val n = data.folds.today.opens
                val one = if (n == 1) "open" else "opens"
                val more = usual(data)
                if (more == null) headline("$n", listOf(one), listOf("today"))
                else headline("$n", listOf("$one today", one), listOf(more, more.removeSuffix(" than usual")))
            }
            Face.FOLDS_WEEK -> foldsWeek(data)
            Face.DAY -> day(data)
            Face.PROFILE -> profile(data.hinge)
            Face.HINGE_DIAL -> if (data.hinge.exact) hingeDial(data.hinge) else profile(data.hinge)
            // Still being loaded: nothing for a moment, rather than "none".
            Face.ROW -> data.pairs?.let { pairRow(it) }
            Face.ONE -> data.pairs?.let { all -> pairOne(all.firstOrNull { it.pair.encode() == spec.pair } ?: all.firstOrNull()) }
            Face.STACKED -> stacked(data)
            Face.LINE -> line(data)
            Face.CLOCK_DIAL -> dial(data)
            Face.CREASE -> crease(data)
            Face.FLIP -> coverClock(ClockFace.FLIP, data)
            Face.CLOCK_RING -> coverClock(ClockFace.RING, data)
            Face.OUTLINE -> coverClock(ClockFace.OUTLINE, data)
            Face.WORDS -> coverClock(ClockFace.WORDS, data)
            Face.DATE -> date(data.now)
            Face.MONTH -> month(data.now)
            Face.CALENDAR_WEEK -> week(data.now)
            Face.NUMBER -> headline(count(spec, data))
            Face.COUNT_RING -> countRing(count(spec, data))
            Face.COUNT_DOTS -> countDots(count(spec, data))
            Face.YEAR_DOTS -> yearDots(data.now)
            Face.MONTHS -> months(data.now)
            Face.BAR -> yearBar(data.now)
            Face.FILL -> batteryFill(data.battery)
            Face.BATTERY_RING -> batteryRing(data.battery)
            Face.CELLS -> cells(data.battery)
            Face.FULL, Face.ARCH, Face.CIRCLE, Face.PHOTO_TIME -> photo(face, data)
        }
    }

    // ── What several of them share ───────────────────────────────────────────

    private val Pen.low get() = h < 100f
    private val Pen.narrow get() = w < 100f
    private val Pen.margin get() = if (low || narrow) 13f else 18f

    /** How much larger the small text gets in a large widget. */
    private val Pen.zoom get() = (min(w, h) / 160f).coerceIn(1f, 1.5f)

    /** The figures' height in a widget [wide] across. The same for every design, so they line up. */
    private fun Pen.figures(wide: Float) = min(h * 0.29f, wide * 0.36f)

    /**
     * A big number with a line or two under it, or beside it when there's only one row: all in the middle of the widget, or of the
     * part of it that's [wide] across from [x0]. Each line may have shorter ways to say it.
     */
    private fun Pen.headline(
        value: String, firsts: List<String>, seconds: List<String>?, x0: Float = 0f, wide: Float = w, firstColor: Int = colors.ink,
    ) {
        fun first(room: Float) = fitting(room, 600, *firsts.toTypedArray())
        fun second(room: Float) = seconds?.let { fitting(room, 500, *it.toTypedArray()) }
        val words = look.words
        val middle = x0 + wide / 2
        val tight = wide < 100f
        val room = wide - if (tight) 18f else 2 * margin
        when {
            tight && low -> {
                val cap = if (words) 26f else 32f
                big(value, middle, if (words) h / 2 + 7f else (h + cap) / 2, cap, at = At.MIDDLE, room = room)
                // The last way to say it is the shortest.
                if (words) small(first(room), middle, h / 2 + 24f, 11f, at = At.MIDDLE, color = firstColor, alpha = if (firstColor == colors.ink) DIM else 1f, room = room)
            }
            low -> {
                val cap = 31f
                if (!words) {
                    big(value, middle, (h + cap) / 2, cap, at = At.MIDDLE, room = room)
                    return
                }
                val number = min(bigWidth(value, cap), wide * 0.5f)
                val left = room - number - BESIDE
                val one = first(left)
                val two = second(left)
                val text = min(left, max(smallWidth(one, 14f, 600), two?.let { smallWidth(it, 12f) } ?: 0f))
                val x = middle - (number + BESIDE + text) / 2
                big(value, x, (h + cap) / 2, cap, room = number)
                small(one, x + number + BESIDE, h / 2 + if (two == null) 5f else -3f, 14f, 600, color = firstColor, room = left)
                if (two != null) small(two, x + number + BESIDE, h / 2 + 15f, 12f, alpha = DIM, room = left)
            }
            else -> {
                val z = zoom
                if (!words) {
                    val cap = min(h * 0.4f, wide * 0.44f)
                    big(value, middle, (h + cap) / 2, cap, at = At.MIDDLE, room = room)
                    return
                }
                val cap = figures(wide)
                val two = second(room)
                val base = (h - cap - UNDER * z - if (two == null) 0f else LINE * z) / 2 + cap
                big(value, middle, base, cap, at = At.MIDDLE, room = room)
                small(first(room), middle, base + UNDER * z, 14f * z, 600, At.MIDDLE, firstColor, room = room)
                if (two != null) small(two, middle, base + (UNDER + LINE) * z, 12f * z, at = At.MIDDLE, alpha = DIM, room = room)
            }
        }
    }

    /** Whether something round leaves room for words at its right. */
    private val Pen.long get() = look.words && w >= h * 1.4f

    /**
     * Something round as high as the widget, drawn by [round] at the place it's given, with two lines beside it: the two together are
     * in the middle.
     */
    private inline fun Pen.roundWith(first: String, second: String?, round: (Float) -> Unit) {
        val z = zoom
        val room = w - h - margin
        val text = min(room, max(smallWidth(first, 15f * z, 600), second?.let { smallWidth(it, 12f * z) } ?: 0f))
        // What's round has some room of its own around it.
        val x = max(0f, (w - (h + text - h * AROUND)) / 2 - h * AROUND / 2)
        round(x)
        small(first, x + h, h / 2 + if (second == null) 5f * z else -2f * z, 15f * z, 600, room = room)
        if (second != null) small(second, x + h, h / 2 + 17f * z, 12f * z, alpha = DIM, room = room)
    }

    /** The columns and spacing with which [n] dots fill [aw] by [ah] best. */
    private fun grid(n: Int, aw: Float, ah: Float): Pair<Int, Float> {
        var step = sqrt(aw * ah / n)
        while (step > 1f) {
            val columns = (aw / step).toInt()
            if (columns > 0 && ceil(n / columns.toFloat()) * step <= ah + 0.01f) return columns to step
            step -= 0.05f
        }
        return max(1, aw.toInt()) to 1f
    }

    // ── Fold ─────────────────────────────────────────────────────────────────

    private fun usual(data: OwnData): String? {
        val now = data.folds
        val usual = now.usual
        return when {
            !data.counting -> "Fold animation is off"
            usual == null -> if (now.days.dropLast(1).all { it.isEmpty }) null else "${now.days.sumOf { it.opens }} this week"
            now.today.opens == usual -> "As many as usual"
            now.today.opens < usual -> "${usual - now.today.opens} fewer than usual"
            else -> "${now.today.opens - usual} more than usual"
        }
    }

    /** A phone, folded or open, filled from the bottom to [part]. */
    private fun Pen.phone(open: Boolean, x: Float, y: Float, high: Float, part: Float) {
        val wide = high * if (open) 1.18f else 0.52f
        val r = high * 0.11f
        rect(x, y, wide, high, r, alpha = 0.14f)
        val saved = canvas.save()
        shape.rewind()
        shape.addRoundRect(x, y, x + wide, y + high, r, r, Path.Direction.CW)
        canvas.clipPath(shape)
        canvas.clipRect(x, y + high * (1f - part.coerceIn(0f, 1f)), x + wide, y + high)
        rect(x, y, wide, high, 0f, colors.accent)
        canvas.restoreToCount(saved)
        if (open) line(x + wide / 2, y + 3f, x + wide / 2, y + high - 3f, 1f, colors.cut)
    }

    /** Each screen filled by its share of the time. */
    private fun Pen.shapes(today: FoldDay) = boxed(160f, 160f, most = 3f) {
        val inner = if (today.total < MINUTE_MS) 0f else today.inner / today.total.toFloat()
        val y = if (look.words) 28f else 36f
        phone(false, 17f, y, 62f, if (today.total < MINUTE_MS) 0f else 1f - inner)
        phone(true, 69.5f, y, 62f, inner)
        for ((text, name, x) in listOf(Triple(spanText(today.cover), "Cover", 33f), Triple(spanText(today.inner), "Inner", 106f))) {
            big(text, x, y + 86f, 12f, 700, At.MIDDLE, room = if (x < 80f) 52f else 76f)
            if (look.words) small(name, x, y + 104f, 12f, at = At.MIDDLE, alpha = DIM)
        }
    }

    private fun Pen.screensWeek(data: OwnData) {
        val m = margin
        val days = data.folds.days
        val split = w * 0.52f
        val z = zoom
        // The second line says which color is which screen.
        headline(spanText(data.folds.today.inner), listOf(if (data.counting) "inner screen" else "Fold animation is off", "inner"), listOf(" "), wide = split)
        if (look.words) {
            val size = 12f * z
            val base = (h - figures(split) - (UNDER + LINE) * z) / 2 + figures(split) + (UNDER + LINE) * z
            val dot = 11f * z
            var x = (split - 2 * dot - 12f * z - smallWidth("Inner", size) - smallWidth("Cover", size)) / 2
            for ((name, inner) in listOf("Inner" to true, "Cover" to false)) {
                circle(x + 4f, base - size * 0.35f, 4f, if (inner) colors.accent else colors.ink, if (inner) 1f else 0.45f)
                small(name, x + dot, base, size, alpha = DIM)
                x += dot + smallWidth(name, size) + 12f * z
            }
        }
        // Both screens on one scale, inner up and cover down from the same line.
        val letters = if (look.words) 18f * z else 0f
        val most = max(MINUTE_MS, days.maxOf { it.inner })
        val under = max(MINUTE_MS, days.maxOf { it.cover })
        val room = h - 2 * m - letters - 6f
        val per = room / (most + under)
        val axis = m + per * most
        val step = (w - m - split) / 7
        val bar = min(12f * z, step * 0.56f)
        days.forEachIndexed { i, day ->
            val x = split + step * i + (step - bar) / 2
            val today = i == 6
            val up = max(day.inner * per, 2f)
            rect(x, axis - up, bar, up, 4f, colors.accent, if (day.inner == 0L) 0.25f else if (today) 1f else 0.55f)
            val down = max(day.cover * per, 2f)
            rect(x, axis + 2.5f, bar, down, 4f, alpha = if (day.cover == 0L) 0.15f else if (today) 0.75f else 0.4f)
            if (look.words) letter(calendarOf(day.day), x + bar / 2, h - m, 11f * z, today)
        }
    }

    private fun Pen.letter(at: Calendar, x: Float, y: Float, size: Float, strong: Boolean) =
        small(dateText("ccccc", at), x, y, size, if (strong) 700 else 500, At.MIDDLE, alpha = if (strong) 1f else 0.6f)

    private fun Pen.share(today: FoldDay) {
        val m = margin
        val inner = if (today.total < MINUTE_MS) 0f else today.inner / today.total.toFloat()
        val value = if (today.total < MINUTE_MS) "–" else "${(inner * 100).roundToInt()}%"
        fun bar(x: Float, y: Float, wide: Float, high: Float) {
            if (today.total < MINUTE_MS) return rect(x, y, wide, high, high / 2, alpha = 0.16f)
            val gap = if (inner == 0f || inner == 1f) 0f else 4f
            val first = (wide - gap) * inner
            rect(x, y, first, high, high / 2, colors.accent)
            rect(x + first + gap, y, wide - gap - first, high, high / 2, alpha = 0.35f)
        }
        if (low) {
            val wide = big(value, m + 5f, (h + 26f) / 2, 26f, room = w * 0.45f)
            val x = m + 5f + wide + 14f
            if (look.words) small(fitting(w - x - m, 500, "inner screen", "inner"), x, h / 2 - 4f, 13f, alpha = DIM, room = w - x - m)
            bar(x, if (look.words) h / 2 + 7f else h / 2 - 6f, w - x - m - 5f, 12f)
            return
        }
        val z = zoom
        val high = 12f * z
        val cap = figures(w)
        val under = if (look.words) UNDER * z else 0f
        val base = (h - cap - under - 16f * z - high) / 2 + cap
        big(value, w / 2, base, cap, at = At.MIDDLE, room = w - 2 * m)
        if (look.words) small("on the inner screen", w / 2, base + under, 13f * z, 600, At.MIDDLE, room = w - 2 * m)
        bar(m + 4f, base + under + 16f * z, w - 2 * m - 8f, high)
    }

    private fun Pen.foldsWeek(data: OwnData) {
        val m = margin
        val z = zoom
        val days = data.folds.days
        val split = w * 0.46f
        val one = if (data.folds.today.opens == 1) "open" else "opens"
        headline(
            "${data.folds.today.opens}", listOf("$one today", one),
            if (data.counting) listOf("${days.sumOf { it.opens }} this week") else listOf("Fold animation is off", "Animation is off"), wide = split,
        )
        // A day is a phone standing half open: the more folds, the taller it stands.
        val base = h - m - if (look.words) 19f * z else 2f
        val most = max(1, days.maxOf { it.opens })
        val step = (w - m - split) / 7
        val half = step * 0.37f
        days.forEachIndexed { i, day ->
            val x = split + step * (i + 0.5f)
            val top = base - (base - m - 4f) * day.opens / most
            shape.rewind()
            shape.moveTo(x - half, base)
            shape.lineTo(x, top)
            shape.lineTo(x + half, base)
            path(shape, if (i == 6) 3.5f else 2.2f, if (i == 6) colors.accent else colors.ink, if (i == 6) 1f else 0.42f)
            if (look.words) letter(calendarOf(day.day), x, h - m, 11f * z, i == 6)
        }
    }

    /** The day as a clock face of 24 hours, each hour as long as it had folds. */
    private fun Pen.day(data: OwnData) {
        val today = data.folds.today
        val most = max(4, today.hours.max())
        val hour = data.now.get(Calendar.HOUR_OF_DAY)
        fun face(x: Float, wide: Float) = boxed(160f, 160f, x = x, inW = wide, most = 3f) {
            for (i in 0 until 24) {
                val n = today.hours[i]
                ray(80f, 80f, i * 15f, 40f, 43f + 22f * n / most, 4f, if (n > 0) colors.accent else colors.ink, if (n > 0) 1f else if (i <= hour) 0.35f else 0.16f)
            }
            val s = "${today.opens}"
            big(s, 80f, 80f + 11f, 22f, at = At.MIDDLE, room = 56f)
        }
        if (!long) return face(0f, w)
        val busiest = today.hours.max().takeIf { it > 0 }?.let { top -> today.hours.indexOf(top) }
        val more = if (!data.counting) "Fold animation is off" else busiest?.let { "Most around ${hourText(it, data)}" }
        roundWith(if (today.opens == 1) "open today" else "opens today", more) { face(it, h) }
    }

    private fun hourText(hour: Int, data: OwnData): String =
        dateText(if (data.twentyFour) "Hm" else "h", Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0) })

    /** The phone from its side, as open as it is. */
    private fun Pen.profile(hinge: HingeNow) {
        val lean = (180f - hinge.angle.coerceIn(0f, 180f)) / 2
        fun sides(x: Float, y: Float, long: Float, thick: Float) {
            arc(x, y, long * 0.36f, -90f + lean, 180f - 2 * lean, thick * 0.36f, colors.accent)
            ray(x, y, -90f + lean, 0f, long, thick)
            ray(x, y, 90f - lean, 0f, long, thick)
            circle(x, y, thick * 0.43f, colors.cut)
        }
        val degrees = "${hinge.angle.roundToInt()}°"
        if (low || !look.words) {
            if (long) {
                val first = if (hinge.exact) degrees else hinge.word
                roundWith(first, if (hinge.exact) hinge.word else null) { x -> boxed(130f, 84f, x = x, inW = h) { sides(65f, 62f, 50f, 7f) } }
            } else {
                boxed(130f, 84f, inW = w) { sides(65f, 62f, 50f, 7f) }
            }
            return
        }
        // As high as the figures and lines of the widgets beside it.
        val z = zoom
        val cap = figures(w)
        val base = (h - cap - (UNDER + LINE) * z) / 2 + cap
        val long = min(w, h) * 0.34f
        sides(w / 2, base - long * 0.02f, long, long * 0.125f)
        small(if (hinge.exact) degrees else hinge.word, w / 2, base + UNDER * z, 14f * z, 600, At.MIDDLE, room = w - 2 * margin)
        small(if (hinge.exact) hinge.word else "hinge", w / 2, base + (UNDER + LINE) * z, 12f * z, at = At.MIDDLE, alpha = DIM, room = w - 2 * margin)
    }

    private fun Pen.hingeDial(hinge: HingeNow) = boxed(160f, 160f, most = 3f) {
        val a = hinge.angle.coerceIn(0f, 180f)
        for (i in 0..18) ray(80f, 100f, i * 10f - 90f, if (i % 9 == 0) 54f else 60f, 66f, 2f, if (i * 10 <= a) colors.accent else colors.ink, if (i * 10 <= a) 1f else 0.28f)
        big("${a.roundToInt()}°", 80f, 102f, 24f, at = At.MIDDLE)
        if (look.words) small("open", 80f, 125f, 13f, at = At.MIDDLE, alpha = DIM)
    }

    private fun Pen.pairCard(pair: PairPicture, x: Float, y: Float, wide: Float, high: Float) {
        rect(x, y, wide, high, min(20f, corner), alpha = 0.13f)
        line(x + wide / 2, y + high * 0.12f, x + wide / 2, y + high * 0.88f, 1.5f, alpha = 0.3f)
        val size = min(wide * 0.3f, high * 0.46f)
        for ((i, one) in listOf(pair.first, pair.second).withIndex()) {
            val cx = x + wide * if (i == 0) 0.25f else 0.75f
            val cy = y + high / 2
            if (one == null) {
                circle(cx, cy, size * 0.3f, alpha = 0.3f)
                continue
            }
            icon.colorFilter = if (one.mask) PorterDuffColorFilter(if (i == 0) colors.ink else colors.accent, PorterDuff.Mode.SRC_IN) else null
            // The shape alone has room around it, which a whole icon doesn't.
            val r = size / 2 * if (one.mask) 1.5f else 1f
            spot.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawBitmap(one.bitmap, null, spot, icon)
        }
    }

    private fun Pen.noPairs() {
        small("No pairs yet", w / 2, h / 2 - 2f, 15f, 600, At.MIDDLE, room = w - 16f)
        if (!narrow) small("Make one in Foldate", w / 2, h / 2 + 17f, 12f, at = At.MIDDLE, alpha = DIM, room = w - 16f)
    }

    private fun Pen.pairRow(pairs: List<PairPicture>) {
        if (pairs.isEmpty()) return noPairs()
        val m = margin
        val n = min(pairs.size, if (w >= 300f) 3 else 2)
        val names = look.words && !low
        val gap = 12f
        val wide = min((w - 2 * m - gap * (n - 1)) / n, 150f)
        val left = (w - wide * n - gap * (n - 1)) / 2
        val high = min(h - 2 * m - if (names) 26f else 0f, wide * 1.1f)
        val top = (h - high - if (names) 26f else 0f) / 2
        for (i in 0 until n) {
            val x = left + (wide + gap) * i
            pairCard(pairs[i], x, top, wide, high)
            if (names) small("${pairs[i].names.first} + ${pairs[i].names.second}", x + wide / 2, top + high + 20f, 12f, 600, At.MIDDLE, room = wide + 4f)
            // The whole height is the target: a finger is wide.
            pairSpots += RectF(x - gap / 2, 0f, x + wide + gap / 2, h) to pairs[i].pair
        }
    }

    private fun Pen.pairOne(pair: PairPicture?) {
        if (pair == null) return noPairs()
        val m = margin
        val names = look.words && !low
        val high = min(h - 2 * m - if (names) 26f else 0f, w * 0.8f)
        val top = (h - high - if (names) 26f else 0f) / 2
        pairCard(pair, m, top, w - 2 * m, high)
        if (names) small("${pair.names.first} + ${pair.names.second}", w / 2, top + high + 21f, 13f, 600, At.MIDDLE, room = w - 20f)
        pairSpots += RectF(0f, 0f, w, h) to pair.pair
    }

    // ── Clocks ───────────────────────────────────────────────────────────────

    private fun hours(data: OwnData, padded: Boolean): String {
        val hour = data.now.get(Calendar.HOUR_OF_DAY)
        if (data.twentyFour) return two(hour)
        val twelve = if (hour % 12 == 0) 12 else hour % 12
        return if (padded) two(twelve) else "$twelve"
    }

    private fun minutes(data: OwnData) = two(data.now.get(Calendar.MINUTE))

    private fun two(n: Int) = if (n < 10) "0$n" else "$n"

    private fun Pen.stacked(data: OwnData) {
        val m = margin
        val top = hours(data, padded = true)
        val bottom = minutes(data)
        val gap = max(5f, h * 0.06f)
        val room = w - 2 * m
        // One size for both, by the widest figures, so it's the same all day.
        val natural = (h - 2 * m - gap) / 2
        val cap = natural * min(1f, room / max(bigWidth("00", natural, 700), bigWidth("00", natural, 300)))
        val start = (h - 2 * cap - gap) / 2
        big(top, w / 2, start + cap, cap, 700, At.MIDDLE)
        big(bottom, w / 2, start + 2 * cap + gap, cap, 300, At.MIDDLE, colors.accent)
    }

    private fun Pen.line(data: OwnData) {
        val m = margin
        val time = "${hours(data, padded = false)}:${minutes(data)}"
        if (low) {
            if (look.words && w >= 240f) headline(time, listOf(dateText("EEEE", data.now)), listOf(dateText("MMMMd", data.now)))
            else big(time, w / 2, (h + 36f) / 2, 36f, 400, At.MIDDLE, room = w - 2 * m)
            return
        }
        val z = zoom
        val under = if (look.words) 15f * z + 16f else 0f
        // Sized for the widest time, so it doesn't change size at ten.
        val natural = (h - 2 * m - under) * 0.82f
        val cap = min(natural, natural * (w - 2 * m) / bigWidth("00:00", natural, 300))
        val base = (h - cap - under) / 2 + cap
        big(time, w / 2, base, cap, 300, At.MIDDLE)
        if (look.words) small(dateText("EEEEMMMMd", data.now), w / 2, base + under, 15f * z, at = At.MIDDLE, alpha = DIM, room = w - 2 * m)
    }

    private fun Pen.dial(data: OwnData) {
        fun face(x: Float, wide: Float) = boxed(160f, 160f, x = x, inW = wide, most = 3f) {
            val minute = data.now.get(Calendar.MINUTE)
            for (i in 0 until 12) ray(80f, 80f, i * 30f, if (i % 3 == 0) 55f else 61f, 66f, if (i % 3 == 0) 3.5f else 2f, alpha = if (i % 3 == 0) 1f else 0.45f)
            ray(80f, 80f, (data.now.get(Calendar.HOUR) * 30 + minute / 2f), 0f, 33f, 6f)
            ray(80f, 80f, minute * 6f, 0f, 52f, 3.5f)
            circle(80f, 80f, 5f, colors.accent)
        }
        if (long) roundWith(dateText("EEEE", data.now), dateText("MMMMd", data.now)) { face(it, h) } else face(0f, w)
    }

    /** The hours and minutes on two panels, each with a crease: side by side, or one above the other in a tall widget. */
    private fun Pen.crease(data: OwnData) {
        val m = if (low) 9f else margin - 2f
        val gap = 10f
        val tall = h > w * 1.2f
        val wide = if (tall) w - 2 * m else (w - 2 * m - gap) / 2
        val high = if (tall) (h - 2 * m - gap) / 2 else h - 2 * m
        val natural = high * 0.56f
        val cap = min(natural, natural * (wide * 0.8f) / bigWidth("00", natural, 600))
        for ((i, s) in listOf(hours(data, padded = true), minutes(data)).withIndex()) {
            val x = if (tall) m else m + (wide + gap) * i
            val y = if (tall) m + (high + gap) * i else m
            val middle = y + high / 2
            rect(x, y, wide, high, min(20f, corner), alpha = 0.11f)
            val saved = canvas.save()
            canvas.clipRect(x, y, x + wide, middle)
            rect(x, y, wide, high, min(20f, corner), alpha = 0.06f)
            canvas.restoreToCount(saved)
            big(s, x + wide / 2, middle + cap / 2, cap, 600, At.MIDDLE)
            line(x + 3f, middle, x + wide - 3f, middle, 2f, colors.cut)
        }
    }

    /** The clocks of the always-on cover screen. */
    private fun Pen.coverClock(face: ClockFace, data: OwnData) {
        val font = when (look.lettering) {
            Lettering.SERIF -> ClockFont.SERIF
            Lettering.NARROW -> ClockFont.NARROW
            Lettering.MONO -> ClockFont.TYPEWRITER
            else -> ClockFont.STANDARD
        }
        val weight = when (look.thickness) {
            Thickness.THIN -> ClockWeight.THIN
            Thickness.NORMAL -> ClockWeight.MIXED
            Thickness.BOLD -> ClockWeight.BOLD
        }
        // A flip clock's cards are dark on every material.
        val ink = if (face == ClockFace.FLIP) OwnLook.WHITE else colors.ink
        clock.drawFace(canvas, w, h, AlwaysLook(clock = face, font = font, weight = weight, ink = ink), data.now)
        moving = clock.moving
    }

    // ── Calendar ─────────────────────────────────────────────────────────────

    private fun Pen.date(now: Calendar, wide: Float = w) {
        fun ways(vararg skeletons: String) = skeletons.map { dateText(it, now) }
        headline(
            "${now.get(Calendar.DAY_OF_MONTH)}", if (wide < 100f) ways("EEE") else ways("EEEE", "EEE"), ways("MMMM", "MMM"), wide = wide, firstColor = colors.accent,
        )
    }

    private fun Pen.month(now: Calendar) {
        val beside = w >= 300f && h < 240f
        if (beside) date(now, w - h)
        boxed(160f, 160f, x = if (beside) w - h else 0f, inW = if (beside) h else w, most = 3f) {
            val today = now.get(Calendar.DAY_OF_MONTH)
            val first = (now.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
            val offset = (first.get(Calendar.DAY_OF_WEEK) - now.firstDayOfWeek + 7) % 7
            val days = now.getActualMaximum(Calendar.DAY_OF_MONTH)
            val rows = (offset + days + 6) / 7
            if (!beside) small(dateText("MMMM", now), 80f, 28f, 13f, 700, At.MIDDLE, room = 130f)
            val top = if (beside) 28f else 46f
            val step = min(20f, (146f - top) / rows)
            for (i in 0 until 7) {
                val at = (first.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, i - offset) }
                small(dateText("ccccc", at), 20f + i * 20f, top, 11f, at = At.MIDDLE, alpha = 0.55f)
            }
            for (n in 1..days) {
                val at = n - 1 + offset
                val x = 20f + at % 7 * 20f
                val y = top + step * (at / 7 + 1)
                if (n == today) circle(x, y - 4f, 9f, colors.accent)
                small("$n", x, y, 11f, if (n == today) 700 else 500, At.MIDDLE, if (n == today) colors.onAccent else colors.ink, if (n < today) 0.5f else 1f)
            }
        }
    }

    private fun Pen.week(now: Calendar) {
        val m = margin
        val title = !low && look.words
        val z = zoom
        // The month and the days as one block, in the middle.
        val head = if (title) 26f * z else 0f
        val high = min(h - 2 * (m - 3f) - head, 84f * z)
        val y0 = (h - high - head) / 2 + head
        if (title) small(dateText("MMMMyyyy", now), w / 2, y0 - head + 11f * z, 14f * z, 600, At.MIDDLE, room = w - 2 * m)
        val step = (w - 2 * m + 6f) / 7
        val back = (now.get(Calendar.DAY_OF_WEEK) - now.firstDayOfWeek + 7) % 7
        for (i in 0 until 7) {
            val at = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, i - back) }
            val today = i == back
            val x = m - 3f + step * (i + 0.5f)
            val pill = min(step - 4f, 42f * z)
            if (today) rect(x - pill / 2, y0, pill, high, pill / 2, colors.accent)
            val ink = if (today) colors.onAccent else colors.ink
            small(dateText("ccccc", at), x, y0 + high * 0.36f, 12f * z, if (today) 700 else 500, At.MIDDLE, ink, if (today) 1f else DIM)
            big("${at.get(Calendar.DAY_OF_MONTH)}", x, y0 + high * 0.76f, 15f * z, at = At.MIDDLE, color = ink, room = pill - 8f)
        }
    }

    // ── Countdown ────────────────────────────────────────────────────────────

    /** [what] is all of "days to Lisbon", which is [unit] and [rest]. */
    private class Count(val number: String, val unit: String, val rest: String, val date: String?, val done: Float, val total: Int, val left: Int) {
        val what = if (unit.isEmpty() || rest.isEmpty()) unit + rest else "$unit $rest"
    }

    /** Where there's no room for the whole line, the date gives way to the rest of it. */
    private fun Pen.headline(count: Count) {
        val whole = !low || smallWidth(count.what, 11f, 600) <= if (narrow) w - 18f else w * 0.4f
        if (whole) headline(count.number, listOf(count.what), count.date?.let { listOf(it) })
        else headline(count.number, listOf(count.unit.ifEmpty { count.rest }), if (count.unit.isEmpty()) null else listOf(count.rest))
    }

    private fun count(spec: OwnSpec, data: OwnData): Count {
        val today = dayOf(data.now)
        val day = spec.day ?: return Count("–", "", "Choose a day", null, 0f, 0, 0)
        val left = (day - today).toInt()
        val n = abs(left)
        val name = spec.name.trim()
        val unit = if (left == 0) "" else if (n == 1) "day" else "days"
        val rest = when {
            left == 0 -> if (name.isEmpty()) "Today" else "$name is today"
            left > 0 -> if (name.isEmpty()) "to go" else "to $name"
            else -> if (name.isEmpty()) "ago" else "since $name"
        }
        val at = calendarOf(day)
        val date = dateText(if (at.get(Calendar.YEAR) == data.now.get(Calendar.YEAR)) "EEEEMMMd" else "MMMdyyyy", at)
        val total = (day - (spec.from ?: today)).toInt()
        val done = if (left <= 0) 1f else if (total <= 0) 0f else 1f - left / total.toFloat()
        return Count("%,d".format(n), unit, rest, date, done.coerceIn(0f, 1f), total, left)
    }

    private fun Pen.countRing(count: Count) {
        val small = low
        val under = look.words && !long && !small
        fun face(x: Float, wide: Float) = boxed(160f, 160f, x = x, inW = wide, most = 3f) {
            ring(80f, 80f, if (small) 64f else 58f, if (small) 13f else 10f, count.done)
            big(count.number, 80f, if (under) 86f else 80f + (if (small) 23f else 17f), if (small) 46f else 33f, at = At.MIDDLE, room = 88f)
            if (under) small(count.what, 80f, 108f, 12f, at = At.MIDDLE, alpha = DIM, room = 88f)
        }
        if (!long) return face(0f, w)
        val whole = smallWidth(count.what, 11f, 600) <= w - h - margin || count.unit.isEmpty()
        roundWith(if (whole) count.what else count.unit, if (whole) count.date else count.rest) { face(it, h) }
    }

    /** A dot for every day from when it was chosen: the ones left are bright. */
    private fun Pen.countDots(count: Count) {
        if (count.left <= 0 || count.total !in 2..MOST_DOTS) return headline(count)
        val m = margin
        val z = zoom
        val under = if (look.words) 26f * z else 0f
        val aw = w - 2 * m
        val ah = h - 2 * m - under
        val (columns, best) = grid(count.total, aw, ah)
        val step = min(best, 26f)
        val gone = count.total - count.left
        val left = (w - step * min(columns, count.total)) / 2
        val top = (h - under - step * ceil(count.total / columns.toFloat())) / 2
        for (i in 0 until count.total) {
            circle(left + step * (i % columns + 0.5f), top + step * (i / columns + 0.5f), step * 0.33f, if (i == gone) colors.accent else colors.ink, if (i < gone) 0.2f else 1f)
        }
        if (look.words) small("${count.number} ${count.what}", w / 2, h - m, 14f * z, 600, At.MIDDLE, room = aw)
    }

    // ── Year ─────────────────────────────────────────────────────────────────

    private fun Pen.yearDots(now: Calendar) {
        val m = margin
        val z = zoom
        val days = now.getActualMaximum(Calendar.DAY_OF_YEAR)
        val today = now.get(Calendar.DAY_OF_YEAR)
        val under = if (look.words) 30f * z else 0f
        val (columns, step) = grid(days, w - 2 * m, h - 2 * m - under)
        val left = (w - columns * step) / 2
        for (i in 1..days) {
            val x = left + step * ((i - 1) % columns + 0.5f)
            val y = m + step * ((i - 1) / columns + 0.5f)
            circle(x, y, step * if (i == today) 0.46f else 0.29f, if (i == today) colors.accent else colors.ink, if (i <= today) 1f else 0.26f)
        }
        if (!look.words) return
        big("${now.get(Calendar.YEAR)}", m, h - m, 16f * z)
        small(leftText(days - today), w - m, h - m, 13f * z, at = At.RIGHT, alpha = DIM, room = w * 0.55f)
    }

    private fun leftText(left: Int) = if (left == 0) "The last day" else if (left == 1) "1 day left" else "$left days left"

    private fun Pen.months(now: Calendar) = boxed(160f, 160f, most = 3f) {
        val month = now.get(Calendar.MONTH)
        val y0 = if (look.words) 19f else 31f
        for (i in 0 until 12) {
            val x = 18f + i % 4 * 33f
            val y = y0 + i / 4 * 33f
            rect(x, y, 25f, 25f, 8f * look.corners / 0.6f, if (i == month) colors.accent else colors.ink, if (i == month) 1f else if (i < month) 0.85f else 0.2f)
        }
        if (look.words) {
            big("${(now.get(Calendar.DAY_OF_YEAR) * 100f / now.getActualMaximum(Calendar.DAY_OF_YEAR)).roundToInt()}%", 18f, 141f, 14f)
            small("of the year", 142f, 141f, 12f, at = At.RIGHT, alpha = DIM)
        }
    }

    private fun Pen.yearBar(now: Calendar) {
        val m = if (low) 16f else margin
        val days = now.getActualMaximum(Calendar.DAY_OF_YEAR)
        val today = now.get(Calendar.DAY_OF_YEAR)
        val z = zoom
        val part = "${(today * 100f / days).roundToInt()}%"
        val high = if (low) 12f else 14f * z
        val cap = figures(w)
        val under = if (look.words) UNDER * z else 0f
        val base = (h - cap - under - 18f * z - high) / 2 + cap
        val y = if (low) if (look.words) h / 2 + 7f else (h - high) / 2 else base + under + 18f * z
        val gap = 3f
        val month = (w - 2 * m - gap * 11) / 12
        for (i in 0 until 12) {
            val x = m + (month + gap) * i
            rect(x, y, month, high, high / 2, alpha = 0.18f)
            val at = now.get(Calendar.MONTH)
            val full = if (i < at) 1f else if (i > at) 0f else now.get(Calendar.DAY_OF_MONTH) / now.getActualMaximum(Calendar.DAY_OF_MONTH).toFloat()
            if (full > 0f) rect(x, y, max(month * full, min(high, month)), high, high / 2, if (i == at) colors.accent else colors.ink)
        }
        if (low) {
            if (!look.words) return
            big("${now.get(Calendar.YEAR)}", m, h / 2 - 7f, 13f)
            small(if (w > 200f) leftText(days - today) else part, w - m, h / 2 - 7f, 13f, 600, At.RIGHT, room = w * 0.6f)
            return
        }
        big(part, w / 2, base, cap, at = At.MIDDLE, room = w - 2 * m)
        if (look.words) small("of ${now.get(Calendar.YEAR)}, ${leftText(days - today).lowercase()}", w / 2, base + under, 13f * z, 600, At.MIDDLE, room = w - 2 * m)
    }

    // ── Battery ──────────────────────────────────────────────────────────────

    private fun batteryText(battery: BatteryNow): String =
        battery.full?.let { chargeText(it).replaceFirstChar { c -> c.uppercase() } } ?: if (battery.level >= 100) "Full" else if (battery.low) "Low" else "Battery"

    /** The widget is the battery: it fills up from the bottom, faintly enough for the text to be read on it. */
    private fun Pen.batteryFill(battery: BatteryNow) {
        val level = h * (1f - battery.level / 100f)
        val saved = canvas.save()
        canvas.clipPath(outline())
        rect(0f, level, w, h - level, 0f, colors.accent, FILLED)
        canvas.restoreToCount(saved)
        headline("${battery.level}", listOf("percent"), if (battery.full != null || battery.low) listOf(batteryText(battery), "charging".takeIf { battery.full != null } ?: "Low") else listOf("battery"))
    }

    private fun Pen.batteryRing(battery: BatteryNow) {
        val small = low
        val under = look.words && !long && !small && battery.full != null
        fun face(x: Float, wide: Float) = boxed(160f, 160f, x = x, inW = wide, most = 3f) {
            ring(80f, 80f, if (small) 64f else 58f, if (small) 13f else 10f, battery.level / 100f)
            big("${battery.level}", 80f, if (under) 86f else 80f + (if (small) 23f else 16f), if (small) 46f else 32f, at = At.MIDDLE, room = 88f)
            if (under) small(batteryText(battery), 80f, 108f, 12f, at = At.MIDDLE, alpha = DIM, room = 90f)
        }
        if (long) roundWith(batteryText(battery), null) { face(it, h) } else face(0f, w)
    }

    private fun Pen.cells(battery: BatteryNow) {
        val m = margin
        val z = zoom
        val gap = 5f
        val text = "${battery.level}%"
        val wide = w - 2 * m - if (low) bigWidth("100%", 20f) + 16f else 0f
        val one = (wide - gap * 19) / 20
        val lit = ceil(battery.level / 5f).toInt()
        val high = if (low) h - 2 * m - 12f else h - 2 * m - if (look.words) 50f * z else 0f
        val top = if (low) (h - high) / 2 else m + 2f
        for (i in 0 until 20) rect(m + (one + gap) * i, top, one, high, 4f, if (i < lit) colors.accent else colors.ink, if (i < lit) 1f else 0.2f)
        if (low) {
            big(text, w - m, (h + 20f) / 2, 20f, at = At.RIGHT)
        } else if (look.words) {
            big(text, m, h - m, 25f * z)
            small(batteryText(battery), w - m, h - m, 14f * z, at = At.RIGHT, alpha = DIM, room = w * 0.5f)
        }
    }

    // ── Photo ────────────────────────────────────────────────────────────────

    private fun Pen.photo(face: Face, data: OwnData) {
        val saved = canvas.save()
        when (face) {
            Face.CIRCLE -> {
                // Round when it's square, and a pill when it isn't.
                shape.rewind()
                val r = min(w, h) / 2
                shape.addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW)
                canvas.clipPath(shape)
            }
            Face.ARCH -> {
                shape.rewind()
                val wide = min(w, h * 0.86f)
                val x = (w - wide) / 2
                val r = wide / 2
                val foot = min(corner, wide / 4)
                shape.addRoundRect(x, 0f, x + wide, h, floatArrayOf(r, r, r, r, foot, foot, foot, foot), Path.Direction.CW)
                canvas.clipPath(shape)
            }
            else -> canvas.clipPath(outline())
        }
        val picture = data.picture
        val pw = picture?.intrinsicWidth ?: 0
        val ph = picture?.intrinsicHeight ?: 0
        if (picture != null && pw > 0 && ph > 0) {
            val s = max(w / pw, h / ph)
            val at = canvas.save()
            canvas.translate((w - pw * s) / 2, (h - ph * s) / 2)
            canvas.scale(s, s)
            picture.setBounds(0, 0, pw, ph)
            picture.draw(canvas)
            canvas.restoreToCount(at)
        } else {
            landscape()
        }
        if (face == Face.PHOTO_TIME) {
            shade.shader = LinearGradient(0f, h * 0.35f, 0f, h, 0, 0xA6000000.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, shade)
            val cap = min(h * 0.25f, w * 0.2f)
            big("${hours(data, padded = false)}:${minutes(data)}", w / 2, h - margin, cap, at = At.MIDDLE, color = OwnLook.WHITE, room = w - 2 * margin)
        }
        canvas.restoreToCount(saved)
    }

    /** Hills at dusk, until there's a picture. */
    private fun Pen.landscape() {
        shade.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFFE09470.toInt(), 0xFFA85F6C.toInt(), 0xFF6C4263.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, shade)
        circle(w * 0.68f, h * 0.36f, min(w, h) * 0.13f, 0xFFFFE3B8.toInt())
        fun hill(y0: Float, qx: Float, qy: Float, x1: Float, y1: Float, y2: Float, color: Int) {
            shape.rewind()
            shape.moveTo(0f, h * y0)
            shape.quadTo(w * qx, h * qy, w * x1, h * y1)
            // The second wave carries on in the direction of the first.
            shape.quadTo(w * (2 * x1 - qx), h * (2 * y1 - qy), w, h * y2)
            shape.lineTo(w, h)
            shape.lineTo(0f, h)
            shape.close()
            shade.shader = null
            shade.color = color
            shade.isAntiAlias = true
            canvas.drawPath(shape, shade)
        }
        hill(0.62f, 0.2f, 0.42f, 0.42f, 0.6f, 0.5f, 0xFF8A4A6B.toInt())
        hill(0.78f, 0.28f, 0.58f, 0.55f, 0.76f, 0.7f, 0xFF4C2F5E.toInt())
        hill(0.92f, 0.35f, 0.78f, 0.62f, 0.9f, 0.86f, 0xFF241D3D.toInt())
        shade.color = OwnLook.WHITE
    }

    // ── For screen readers ───────────────────────────────────────────────────

    fun describe(spec: OwnSpec, data: OwnData): String = when (spec.kind) {
        Kind.SCREENS -> "Two screens: ${spanText(data.folds.today.inner)} on the inner screen and ${spanText(data.folds.today.cover)} on the cover screen today"
        Kind.FOLDS -> listOfNotNull("Folds: opened ${data.folds.today.opens} times today", usual(data)).joinToString(", ")
        Kind.HINGE -> "Hinge: " + if (data.hinge.exact) "${data.hinge.angle.roundToInt()} degrees" else data.hinge.word
        Kind.PAIRS -> if (data.pairs == null) "Pairs" else if (data.pairs.isEmpty()) "Pairs: none yet" else "Pairs: " + data.pairs.take(3).joinToString { "${it.names.first} and ${it.names.second}" }
        Kind.CLOCK -> "Clock: " + dateText(if (data.twentyFour) "Hm" else "hm", data.now)
        Kind.CALENDAR -> "Calendar: " + dateText("EEEEMMMMd", data.now)
        Kind.COUNTDOWN -> count(spec, data).let { if (spec.day == null) "Countdown: no day chosen" else "Countdown: ${it.number} ${it.what}" }
        Kind.YEAR -> "Year: " + leftText(data.now.getActualMaximum(Calendar.DAY_OF_YEAR) - data.now.get(Calendar.DAY_OF_YEAR))
        Kind.BATTERY -> "Battery: ${data.battery.level} percent" + (data.battery.full?.let { ", " + chargeText(it) } ?: "")
        Kind.PHOTO -> "Photo"
    }

    companion object {
        /** A grid cell and the gap beside it, in the pen's units. */
        private const val CELL = 85f
        private const val GAP = 10f

        /** From the figures down to the first line, and from that to the second. */
        private const val UNDER = 24f
        private const val LINE = 18f

        /** Between figures and the lines beside them. */
        private const val BESIDE = 12f

        /** How much of a round design's box is empty, both sides together. */
        private const val AROUND = 0.18f

        /** How strongly a battery is filled. */
        private const val FILLED = 0.3f

        /** How strong the second line is. */
        private const val DIM = 0.68f
        private const val LOW = 15

        /** Less than this on a screen is still nothing. */
        private const val MINUTE_MS = 60_000L
        private const val MOST_DOTS = 400
    }
}
