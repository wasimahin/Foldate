// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.app.AlarmManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.BatteryManager
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The always-on cover screen's clock and text: the clock, then the date, battery and alarm, then a second clock and a
 * countdown, then the message, as one block that moves a little each minute ([textNudge]).
 */
class ClockPainter(private val context: Context) {
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        // Figures of one width, so nothing shifts as the time changes.
        fontFeatureSettings = "'tnum'"
    }

    /** Only for measuring: it's used in the middle of drawing, so it mustn't touch [text]. */
    private val gauge = TextPaint(text).apply { textSize = 100f }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val card = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = Rect()
    private val outline = Path()
    private val none = Path()
    private val box = RectF()
    private val faces = HashMap<Pair<ClockFont, Int>, Typeface>()
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    private var ink = Color.WHITE
    private var shadow = false

    /** The text is gliding to its new place, or a flip clock's cards are turning over: it wants another frame. */
    var moving = false
        private set

    /** Everything measured: the clock, the lines under it and the message, one below the other. */
    private class Block(
        val lines: List<String>, val lineSize: Float, val underH: Float, val message: StaticLayout?, val gap: Float,
        val scale: Float, val clockW: Float, val clockH: Float, val total: Float,
    )

    private fun block(w: Float, h: Float, look: AlwaysLook, now: Calendar): Block {
        val u = unit(w, h)
        val room = w * (1f - 2 * MARGIN)
        val small = u * 0.065f * sizeScale(look.textSize, 1.7f)

        text.typeface = face(look.font, 500)
        text.textSize = small
        val lines = wrapped(lines(look, now)) { text.measureText(it) <= room / LEAST_SHRINK }
        // A long date in a large size shrinks to fit.
        val lineSize = small * min(1f, room / max(1f, lines.maxOfOrNull { text.measureText(it) } ?: 0f))
        val underH = if (lines.isEmpty()) 0f else lineSize + lineSize * LINE_PITCH * (lines.size - 1)
        val message = look.message.trim().takeIf { it.isNotEmpty() }?.let { message(it, look, u, room) }
        val gap = u * 0.07f
        val rest = listOf(underH, message?.height?.toFloat() ?: 0f).filter { it > 0f }.sumOf { (it + gap).toDouble() }.toFloat()

        // As large as asked for, unless it wouldn't fit.
        val natural = clockSize(look, now, u)
        val scale = min(
            sizeScale(look.clockSize, 1.7f),
            min(room / max(1f, natural.first), (h * (1f - 2 * EDGE) - rest) / max(1f, natural.second)),
        ).coerceAtLeast(0.2f)
        val clockH = natural.second * scale
        return Block(lines, lineSize, underH, message, gap, scale, natural.first * scale, clockH, clockH + rest - if (clockH == 0f) gap else 0f)
    }

    private fun unit(w: Float, h: Float) = min(w, h * 0.63f)

    /** How much of [h] the clock and text take up. */
    fun height(w: Float, h: Float, look: AlwaysLook, now: Calendar): Float = if (look.hasText) block(w, h, look, now).total else 0f

    /**
     * [over]: something other than black or the glow is behind it, so it gets a soft shadow. [middle] gives where the middle of it
     * goes when it's in the middle of the screen, from how tall it is.
     */
    fun draw(canvas: Canvas, w: Float, h: Float, look: AlwaysLook, now: Calendar, over: Boolean, middle: (Float) -> Float = { h / 2f }) {
        moving = false
        if (!look.hasText) return
        ink = look.ink ?: Color.WHITE
        shadow = over
        val u = unit(w, h)
        // It glides to the new minute's place, so nothing hops.
        val minute = now.timeInMillis / 60_000
        val along = ((now.timeInMillis % 60_000) / GLIDE_MS).coerceAtMost(1f)
        if (along < 1f) moving = true
        val (fromX, fromY) = textNudge(minute - 1, u)
        val (toX, toY) = textNudge(minute, u)
        val eased = along * along * (3 - 2 * along)
        val dx = fromX + (toX - fromX) * eased
        val dy = fromY + (toY - fromY) * eased

        val b = block(w, h, look, now)
        var y = when (look.place) {
            TextPlace.TOP -> h * EDGE
            TextPlace.MIDDLE -> middle(b.total) - b.total / 2f
            TextPlace.BOTTOM -> h * (1f - EDGE) - b.total
        } + dy
        fun left(width: Float) = dx + when (look.side) {
            TextSide.LEFT -> w * MARGIN
            TextSide.CENTER -> (w - width) / 2f
            TextSide.RIGHT -> w * (1f - MARGIN) - width
        }
        if (b.clockH > 0f) {
            drawClock(canvas, look, now, left(b.clockW), y, b.clockW, u * b.scale)
            y += b.clockH + b.gap
        }
        if (b.underH > 0f) {
            ready(look.font, 500, b.lineSize, 0.85f)
            b.lines.forEachIndexed { i, line -> canvas.drawText(line, left(text.measureText(line)), y + b.lineSize * (0.86f + LINE_PITCH * i), text) }
            y += b.underH + b.gap
        }
        if (b.message != null) {
            ready(look.font, 500, messageSize(look, u), 0.92f)
            val save = canvas.save()
            canvas.translate(left(b.message.width.toFloat()), y)
            b.message.draw(canvas)
            canvas.restoreToCount(save)
        }
    }

    /** Only the clock, centered, as large as fits: for choosing one. */
    fun drawFace(canvas: Canvas, w: Float, h: Float, look: AlwaysLook, now: Calendar) {
        ink = look.ink ?: Color.WHITE
        shadow = false
        val u = min(w, h)
        val natural = clockSize(look, now, u)
        if (natural.first <= 0f) return
        val scale = min(w * 0.84f / natural.first, h * 0.74f / natural.second)
        val width = natural.first * scale
        drawClock(canvas, look, now, (w - width) / 2f, (h - natural.second * scale) / 2f, width, u * scale)
    }

    // ── The lines under the clock ─────────────────────────────────────────────

    /** Kept for as long as they hold: asking Android for the battery and alarm 60 times a second would be a waste. */
    private var linesKept: List<List<String>> = emptyList()
    private var linesFor: Any? = null

    private fun lines(look: AlwaysLook, now: Calendar): List<List<String>> {
        val key = listOf(look, now.timeInMillis / LINES_HOLD_MS, Locale.getDefault())
        if (key != linesFor) {
            linesFor = key
            linesKept = listOf(
                listOfNotNull(
                    look.date.skeleton?.let { dateText(it, now) },
                    if (look.battery) charge() else null,
                    if (look.alarm) alarm(look, now) else null,
                ),
                listOfNotNull(
                    look.zone?.let { id -> zoneText(Zones.city(id), TimeZone.getTimeZone(id), now, { time(look, it) }, { dateText("EEE", it) }) },
                    look.countTo?.let { countdownText(look.countName, it, dayOf(now)) },
                ),
            )
        }
        return linesKept
    }

    private fun charge(): String {
        val level = "${battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%"
        if (!battery.isCharging) return level
        val left = runCatching { battery.computeChargeTimeRemaining() }.getOrDefault(-1L)
        return "$level, " + chargeText(left)
    }

    private fun alarm(look: AlwaysLook, now: Calendar): String? {
        val at = alarms.nextAlarmClock?.triggerTime ?: return null
        if (at - now.timeInMillis !in 0..DAY_MS) return null
        return "Alarm " + time(look, Calendar.getInstance().apply { timeInMillis = at })
    }

    private fun time(look: AlwaysLook, at: Calendar): String =
        DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), if (twentyFour(look)) "Hm" else "hm"), at).toString()

    private fun messageSize(look: AlwaysLook, u: Float) =
        u * (if (look.clock == ClockFace.NONE) 0.11f else 0.07f) * sizeScale(look.textSize, 1.7f)

    private fun message(message: String, look: AlwaysLook, u: Float, room: Float): StaticLayout {
        ready(look.font, 500, messageSize(look, u), 0.92f)
        return StaticLayout.Builder.obtain(message, 0, message.length, text, room.roundToInt())
            .setAlignment(
                when (look.side) {
                    TextSide.LEFT -> Layout.Alignment.ALIGN_NORMAL
                    TextSide.CENTER -> Layout.Alignment.ALIGN_CENTER
                    TextSide.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                },
            )
            .setMaxLines(5)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
    }

    // ── The clock ────────────────────────────────────────────────────────────

    private fun twentyFour(look: AlwaysLook) = when (look.hours) {
        HourStyle.PHONE -> DateFormat.is24HourFormat(context)
        HourStyle.TWELVE -> false
        HourStyle.TWENTY_FOUR -> true
    }

    private fun hours(look: AlwaysLook, at: Calendar, padded: Boolean): String {
        val h = at.get(Calendar.HOUR_OF_DAY)
        if (twentyFour(look)) return two(h)
        val twelve = if (h % 12 == 0) 12 else h % 12
        return if (padded) two(twelve) else "$twelve"
    }

    private fun minutes(at: Calendar) = two(at.get(Calendar.MINUTE))

    /** Its width and height at its normal size, on a screen [u] wide. */
    private fun clockSize(look: AlwaysLook, now: Calendar, u: Float): Pair<Float, Float> = when (look.clock) {
        ClockFace.NONE -> 0f to 0f
        ClockFace.LINE -> {
            // Laid out for the widest time, so it keeps its size through the day.
            val size = u * LINE
            val hoursW = width(look, look.weight.first, size, if (twentyFour(look) || now.get(Calendar.HOUR) !in 1..9) "00" else "0")
            val restW = width(look, look.weight.second, size, ":00")
            val secondsW = if (look.seconds) width(look, look.weight.second, size * SECONDS, " 00") else 0f
            hoursW + restW + secondsW to figureHeight(look, size)
        }
        ClockFace.STACKED, ClockFace.OUTLINE -> {
            val size = u * STACKED
            max(width(look, look.weight.first, size, "00"), width(look, look.weight.second, size, "00")) to figureHeight(look, size) + pitch(look, size)
        }
        ClockFace.FLIP -> u * (CARD_W * 2 + CARD_GAP) to u * CARD_H
        ClockFace.RING, ClockFace.DIAL -> u * 0.66f to u * 0.66f
        ClockFace.WORDS -> {
            val size = u * WORDS
            val words = timeInWords(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
            val widest = words.withIndex().maxOf { (i, word) -> width(look, if (i == 0) look.weight.first else look.weight.second, size, word) }
            widest to size * (WORDS_PITCH * (words.size - 1) + 0.95f)
        }
    }

    private fun drawClock(canvas: Canvas, look: AlwaysLook, now: Calendar, left: Float, top: Float, width: Float, u: Float) {
        val first = look.weight.first
        val second = look.weight.second
        when (look.clock) {
            ClockFace.NONE -> Unit
            ClockFace.LINE -> {
                val size = u * LINE
                val base = top + above(look, size)
                val parts = listOf(hours(look, now, padded = false) to first, ":${minutes(now)}" to second)
                val seconds = " ${two(now.get(Calendar.SECOND))}"
                var x = left
                if (look.side == TextSide.RIGHT) {
                    // Against the edge, in fonts whose figures differ in width too.
                    x += width - parts.map { (part, weight) -> width(look, weight, size, part) }.sum()
                    if (look.seconds) x -= width(look, second, size * SECONDS, seconds)
                }
                for ((part, weight) in parts) {
                    ready(look.font, weight, size)
                    canvas.drawText(part, x, base, text)
                    x += text.measureText(part)
                }
                if (look.seconds) {
                    ready(look.font, second, size * SECONDS, 0.7f)
                    canvas.drawText(seconds, x, base, text)
                }
            }
            ClockFace.STACKED, ClockFace.OUTLINE -> {
                val size = u * STACKED
                val base = top + above(look, size)
                for ((i, part) in listOf(hours(look, now, padded = true), minutes(now)).withIndex()) {
                    ready(look.font, if (i == 0) first else second, size)
                    val x = left + (width - text.measureText(part)) / 2f
                    val y = base + i * pitch(look, size)
                    if (look.clock == ClockFace.STACKED) {
                        canvas.drawText(part, x, y, text)
                        continue
                    }
                    // Some figures are made of pieces that overlap, whose outlines would cross: joined into one first.
                    text.getTextPath(part, 0, part.length, x, y, outline)
                    outline.op(outline, none, Path.Op.UNION)
                    shade(line, size)
                    line.color = ink
                    line.strokeWidth = u * 0.0075f * stroke(look)
                    canvas.drawPath(outline, line)
                }
            }
            ClockFace.FLIP -> flip(canvas, look, now, left, top, u)
            ClockFace.RING -> ring(canvas, look, now, left, top, u)
            ClockFace.DIAL -> dial(canvas, look, now, left, top, u)
            ClockFace.WORDS -> {
                val size = u * WORDS
                timeInWords(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE)).forEachIndexed { i, word ->
                    ready(look.font, if (i == 0) first else second, size)
                    val x = when (look.side) {
                        TextSide.LEFT -> left
                        TextSide.CENTER -> left + (width - text.measureText(word)) / 2f
                        TextSide.RIGHT -> left + width - text.measureText(word)
                    }
                    canvas.drawText(word, x, top + size * (0.76f + WORDS_PITCH * i), text)
                }
            }
        }
    }

    /** Two cards that turn over from the top when the number on them changes. */
    private fun flip(canvas: Canvas, look: AlwaysLook, now: Calendar, left: Float, top: Float, u: Float) {
        val into = now.get(Calendar.SECOND) * 1_000 + now.get(Calendar.MILLISECOND)
        val t = into / FLIP_MS
        val before = (now.clone() as Calendar).apply { add(Calendar.MINUTE, -1) }
        val size = u * 0.31f
        val pairs = listOf(
            hours(look, before, padded = true) to hours(look, now, padded = true),
            minutes(before) to minutes(now),
        )
        pairs.forEachIndexed { i, (old, new) ->
            box.set(left + i * u * (CARD_W + CARD_GAP), top, left + i * u * (CARD_W + CARD_GAP) + u * CARD_W, top + u * CARD_H)
            val weight = if (i == 0) look.weight.first else look.weight.second
            val middle = box.centerY()
            if (t >= 1f || old == new) {
                half(canvas, look, new, weight, size, u, upper = true, squash = 1f)
                half(canvas, look, new, weight, size, u, upper = false, squash = 1f)
            } else {
                moving = true
                half(canvas, look, new, weight, size, u, upper = true, squash = 1f)
                half(canvas, look, old, weight, size, u, upper = false, squash = 1f)
                // The old top half falls to the middle, then the new bottom half falls away from it.
                val eased = t * t * (3 - 2 * t)
                if (eased < 0.5f) {
                    half(canvas, look, old, weight, size, u, upper = true, squash = cos(eased * PI).toFloat())
                } else {
                    half(canvas, look, new, weight, size, u, upper = false, squash = abs(cos(eased * PI)).toFloat())
                }
            }
            card.color = Color.BLACK
            canvas.drawRect(box.left, middle - u * 0.003f, box.right, middle + u * 0.003f, card)
        }
    }

    private fun half(canvas: Canvas, look: AlwaysLook, figures: String, weight: Int, size: Float, u: Float, upper: Boolean, squash: Float) {
        val middle = box.centerY()
        val save = canvas.save()
        canvas.scale(1f, squash.coerceAtLeast(0.001f), box.centerX(), middle)
        if (upper) canvas.clipRect(box.left, box.top, box.right, middle) else canvas.clipRect(box.left, middle, box.right, box.bottom)
        // The upper half catches a little more light, and a card turning away gets darker.
        val light = (if (upper) 0.17f else 0.13f) * (0.55f + 0.45f * squash)
        card.color = blend(Color.BLACK, Color.WHITE, light)
        canvas.drawRoundRect(box, u * 0.05f, u * 0.05f, card)
        val base = middle - figureHeight(look, size) / 2f + above(look, size)
        ready(look.font, weight, size, 0.4f + 0.6f * squash)
        text.clearShadowLayer()
        canvas.drawText(figures, box.centerX() - text.measureText(figures) / 2f, base, text)
        canvas.restoreToCount(save)
    }

    /** The time inside a ring that fills up over the hour, or over the minute when it shows seconds. */
    private fun ring(canvas: Canvas, look: AlwaysLook, now: Calendar, left: Float, top: Float, u: Float) {
        val r = u * 0.31f
        val cx = left + u * 0.33f
        val cy = top + u * 0.33f
        val done = if (look.seconds) now.get(Calendar.SECOND) / 60f else (now.get(Calendar.MINUTE) + now.get(Calendar.SECOND) / 60f) / 60f
        val thick = u * 0.017f * stroke(look)
        box.set(cx - r, cy - r, cx + r, cy + r)
        line.clearShadowLayer()
        line.strokeWidth = thick
        line.color = fade(ink, 0.2f)
        canvas.drawCircle(cx, cy, r, line)
        shade(line, u)
        line.color = ink
        canvas.drawArc(box, -90f, 360f * done.coerceAtLeast(0.002f), false, line)
        val size = u * 0.17f
        val base = cy - figureHeight(look, size) / 2f + above(look, size)
        val parts = listOf(hours(look, now, padded = false) to look.weight.first, ":${minutes(now)}" to look.weight.second)
        var x = cx - parts.map { (part, weight) -> width(look, weight, size, part) }.sum() / 2f
        for ((part, weight) in parts) {
            ready(look.font, weight, size)
            canvas.drawText(part, x, base, text)
            x += text.measureText(part)
        }
    }

    private fun dial(canvas: Canvas, look: AlwaysLook, now: Calendar, left: Float, top: Float, u: Float) {
        val r = u * 0.33f
        val cx = left + r
        val cy = top + r
        val bold = stroke(look)
        shade(line, u)
        fun hand(angle: Double, from: Float, to: Float) = canvas.drawLine(
            cx + from * sin(angle).toFloat(), cy - from * cos(angle).toFloat(),
            cx + to * sin(angle).toFloat(), cy - to * cos(angle).toFloat(), line,
        )
        for (i in 0 until 12) {
            val quarter = i % 3 == 0
            line.strokeWidth = u * bold * if (quarter) 0.014f else 0.007f
            line.color = fade(ink, if (quarter) 1f else 0.6f)
            hand(i * PI / 6, r * if (quarter) 0.86f else 0.91f, r * 0.98f)
        }
        val s = now.get(Calendar.SECOND)
        val m = now.get(Calendar.MINUTE) + if (look.seconds) s / 60.0 else 0.0
        line.color = ink
        line.strokeWidth = u * 0.026f * bold
        hand((now.get(Calendar.HOUR) + m / 60.0) * PI / 6, 0f, r * 0.5f)
        line.strokeWidth = u * 0.015f * bold
        hand(m * PI / 30, 0f, r * 0.76f)
        if (look.seconds) {
            line.strokeWidth = u * 0.006f * bold
            line.color = fade(ink, 0.8f)
            hand(s * PI / 30, -r * 0.14f, r * 0.84f)
            card.color = ink
            canvas.drawCircle(cx, cy, u * 0.014f * bold, card)
        }
    }

    // ── Drawing text ─────────────────────────────────────────────────────────

    private fun face(font: ClockFont, weight: Int): Typeface =
        faces.getOrPut(font to weight) { Typeface.create(Typeface.create(font.family, Typeface.NORMAL), weight, false) }

    private fun ready(font: ClockFont, weight: Int, size: Float, alpha: Float = 1f) {
        text.typeface = face(font, weight)
        text.textSize = size
        text.color = fade(ink, alpha)
        shade(text, size)
    }

    private fun shade(paint: Paint, size: Float) {
        if (shadow) paint.setShadowLayer(max(2f, size * 0.06f), 0f, 0f, 0x73000000) else paint.clearShadowLayer()
    }

    private fun width(look: AlwaysLook, weight: Int, size: Float, s: String): Float {
        text.typeface = face(look.font, weight)
        text.textSize = size
        return text.measureText(s)
    }

    /** How far figures reach above the line they stand on, and below it: in some fonts they hang under it. */
    private fun above(look: AlwaysLook, size: Float) = figures(look).let { -it.top * size / 100f }

    private fun figureHeight(look: AlwaysLook, size: Float) = figures(look).let { it.height() * size / 100f }

    /** From the hours to the minutes under them: never so close that tall figures touch. */
    private fun pitch(look: AlwaysLook, size: Float) = max(size * PITCH, figureHeight(look, size) * 1.12f)

    private fun figures(look: AlwaysLook): Rect {
        gauge.typeface = face(look.font, look.weight.first)
        gauge.getTextBounds("0123456789", 0, 10, bounds)
        return bounds
    }

    /** Lines get thicker and thinner with the weight. */
    private fun stroke(look: AlwaysLook) = when (look.weight) {
        ClockWeight.THIN -> 0.5f
        ClockWeight.LIGHT -> 0.75f
        ClockWeight.MIXED -> 1f
        ClockWeight.BOLD -> 1.6f
    }

    companion object {
        /** Kept clear at the sides, and at the top (where the camera is) and bottom, as a share of the screen. */
        /** The same as the widgets', so that text at one side lines up with them. */
        private const val MARGIN = AlwaysView.SIDE
        internal const val EDGE = 0.1f

        private const val LINE = 0.33f
        private const val SECONDS = 0.42f
        private const val STACKED = 0.44f
        private const val PITCH = 0.82f
        private const val WORDS = 0.17f
        private const val WORDS_PITCH = 1.02f
        private const val CARD_W = 0.41f
        private const val CARD_H = 0.44f
        private const val CARD_GAP = 0.035f
        private const val FLIP_MS = 650f

        /** How long the text takes to move to its place for a new minute. */
        private const val GLIDE_MS = 1_000f
        private const val DAY_MS = 24 * 3_600_000L

        /** From one line of small text to the next, and how long what they say is kept. */
        private const val LINE_PITCH = 1.5f
        /** Text may get this much smaller before it goes onto another line. */
        private const val LEAST_SHRINK = 0.72f
        private const val LINES_HOLD_MS = 10_000L

        internal fun dateText(skeleton: String, now: Calendar): String =
            DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton), now).toString()

        private fun two(n: Int) = if (n < 10) "0$n" else "$n"
    }
}

/** A size slider's 0 to 1 as a scale: 1 in the middle, [most] at the top and as much smaller at the bottom. */
internal fun sizeScale(slider: Float, most: Float): Float = most.pow(2 * slider.coerceIn(0f, 1f) - 1)

/** The animation's speed slider as a rate: 1 in the middle, 3 times faster at the top and slower at the bottom. */
internal fun sceneRate(slider: Float): Float = sizeScale(slider, 3f)

/** "Ten", "forty", "five": the time as it's said, a word or two to a line. */
internal fun timeInWords(hour: Int, minute: Int): List<String> {
    val ones = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    val tens = listOf("", "", "twenty", "thirty", "forty", "fifty")
    val h = ones[if (hour % 12 == 0) 12 else hour % 12].replaceFirstChar { it.uppercase() }
    return listOf(h) + when {
        minute == 0 -> listOf("o’clock")
        minute < 10 -> listOf("oh ${ones[minute]}")
        minute < 20 -> listOf(ones[minute])
        minute % 10 == 0 -> listOf(tens[minute / 10])
        else -> listOf(tens[minute / 10], ones[minute % 10])
    }
}

/** Each group on a line of its own, or on several if it doesn't [fit]. */
internal fun wrapped(groups: List<List<String>>, fit: (String) -> Boolean): List<String> = groups.flatMap { parts ->
    val lines = ArrayList<String>()
    for (part in parts) {
        val joined = lines.lastOrNull()?.let { "$it  ·  $part" }
        if (joined != null && fit(joined)) lines[lines.lastIndex] = joined else lines += part
    }
    lines
}

/** What charging says about how long it takes: [left] in ms, or -1 when the phone doesn't know. */
internal fun chargeText(left: Long): String {
    val minutes = (left + 30_000) / 60_000
    return when {
        left < 0 -> "charging"
        minutes < 1 -> "nearly full"
        minutes < 60 -> "full in $minutes min"
        minutes % 60 == 0L -> "full in ${minutes / 60} h"
        else -> "full in ${minutes / 60} h ${minutes % 60} min"
    }
}

/** There's something to draw besides the background. */
internal val AlwaysLook.hasText: Boolean
    get() = clock != ClockFace.NONE || date != DateStyle.OFF || battery || alarm || message.isNotBlank() || zone != null || countTo != null
