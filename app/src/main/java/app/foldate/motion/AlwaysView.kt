// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.BatteryManager
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.View
import app.foldate.split.WallpaperWash
import app.foldate.ui.PictureBox
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The always-on cover screen: [AlwaysLook] drawn for as long as the phone is open. The cover screen's window uses it,
 * and so does its preview in Foldate. It draws only when something changes (a new minute, the next picture, a GIF's
 * next frame), so a still picture or a clock costs next to nothing but the light of the screen.
 *
 * What's lit all the time can wear an OLED screen, so the text moves a little every minute.
 *
 * Used from the thread it was made on; pictures are read on another one.
 */
@SuppressLint("ViewConstructor")
class AlwaysView(context: Context, private val pictures: PictureBox) : View(context) {
    var look = AlwaysLook()
        set(value) {
            if (field == value) return
            val slides = field.pictures != value.pictures || field.back != value.back || field.fill != value.fill || field.turn != value.turn
            field = value
            if (slides) restartSlides() else if (running) scheduleSlide()
            invalidate()
        }

    private val painter = CoverPainter(WallpaperWash.of(context))
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = Color.WHITE }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }
    private val shade = Paint()
    private var shadeFor = 0f
    private val battery = context.getSystemService(BatteryManager::class.java)

    private var running = false
    private var slide = 0
    private var shown: Drawable? = null
    private var leaving: Drawable? = null
    private var changedAt = 0L

    /** Goes up with every restart, so a picture that arrives late is dropped. */
    private var generation = 0

    private val minute = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 20)
        }
    }
    private val nextSlide = Runnable {
        slide++
        loadSlide()
    }

    /** Nothing moves and no picture is kept until this is on. */
    fun run(on: Boolean) {
        if (on == running) return
        running = on
        if (on) {
            minute.run()
            restartSlides()
        } else {
            removeCallbacks(minute)
            removeCallbacks(nextSlide)
            generation++
            forget()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        run(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = restartSlides()

    private fun forget() {
        for (d in listOfNotNull(shown, leaving)) {
            (d as? Animatable)?.stop()
            d.callback = null
        }
        shown = null
        leaving = null
    }

    private fun restartSlides() {
        removeCallbacks(nextSlide)
        generation++
        slide = 0
        if (!running || look.back != AlwaysBack.PICTURES || look.pictures.isEmpty()) {
            forget()
            invalidate()
        } else if (width > 0) {
            loadSlide()
        }
    }

    private fun loadSlide() {
        val names = look.pictures
        if (names.isEmpty() || !running) return
        val name = names[slide % names.size]
        val mine = generation
        val fill = look.fill
        val (w, h) = turnedSize()
        READER.execute {
            val d = pictures.load(name, w.roundToInt(), h.roundToInt(), fill)
            post {
                if (mine != generation || !running) return@post
                if (d != null) {
                    (leaving as? Animatable)?.stop()
                    leaving?.callback = null
                    leaving = shown
                    shown = d
                    d.callback = this
                    changedAt = SystemClock.uptimeMillis()
                    (d as? Animatable)?.start()
                }
                scheduleSlide()
                invalidate()
            }
        }
    }

    private fun scheduleSlide() {
        removeCallbacks(nextSlide)
        if (look.back == AlwaysBack.PICTURES && look.pictures.size > 1) postDelayed(nextSlide, look.every.ms)
    }

    override fun verifyDrawable(who: Drawable) = who === shown || who === leaving || super.verifyDrawable(who)

    private fun turnedSize(): Pair<Float, Float> {
        val w = width.toFloat()
        val h = height.toFloat()
        return if (look.turn.degrees % 180 == 0) w to h else h to w
    }

    override fun onDraw(canvas: Canvas) {
        val (w, h) = turnedSize()
        if (w <= 0f || h <= 0f) return
        canvas.drawColor(Color.BLACK)
        val save = canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.rotate(look.turn.degrees.toFloat())
        canvas.translate(-w / 2f, -h / 2f)
        drawBack(canvas, w, h)
        drawText(canvas, w, h)
        canvas.restoreToCount(save)
        // The window can't set this panel's own brightness, but on an OLED screen darker drawing is less light.
        val dark = 1f - (MIN_LIGHT + (1f - MIN_LIGHT) * look.brightness)
        if (dark > 0f) canvas.drawColor(Color.argb((dark * 255).roundToInt(), 0, 0, 0))
    }

    private fun drawBack(canvas: Canvas, w: Float, h: Float) {
        when (look.back) {
            AlwaysBack.BLACK -> Unit
            AlwaysBack.GLOW -> painter.drawBack(canvas, w, h, CoverLook(style = CoverStyle.GLOW, color = look.color, drift = 0f), 0f)
            AlwaysBack.PICTURES -> {
                val d = shown
                if (d == null) {
                    if (look.pictures.isEmpty()) painter.drawBack(canvas, w, h, CoverLook(style = CoverStyle.GLOW, drift = 0f), 0f)
                    return
                }
                val t = ((SystemClock.uptimeMillis() - changedAt) / FADE_MS).coerceIn(0f, 1f)
                leaving?.let { drawPicture(canvas, it, w, h, if (t < 1f) 1f - t else 0f) }
                drawPicture(canvas, d, w, h, t)
                if (t < 1f) {
                    postInvalidateOnAnimation()
                } else {
                    (leaving as? Animatable)?.stop()
                    leaving?.callback = null
                    leaving = null
                }
                if (hasText()) {
                    if (shadeFor != h) {
                        shadeFor = h
                        shade.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0x66000000, 0x33000000, 0x66000000), null, Shader.TileMode.CLAMP)
                    }
                    canvas.drawRect(0f, 0f, w, h, shade)
                }
            }
        }
    }

    private fun drawPicture(canvas: Canvas, d: Drawable, w: Float, h: Float, alpha: Float) {
        val pw = d.intrinsicWidth.toFloat()
        val ph = d.intrinsicHeight.toFloat()
        if (pw <= 0f || ph <= 0f || alpha <= 0f) return
        val s = if (look.fill) max(w / pw, h / ph) else min(w / pw, h / ph)
        val left = (w - pw * s) / 2f
        val top = (h - ph * s) / 2f
        d.setBounds(left.roundToInt(), top.roundToInt(), (left + pw * s).roundToInt(), (top + ph * s).roundToInt())
        d.alpha = (alpha * 255).roundToInt()
        d.draw(canvas)
    }

    private fun hasText() = look.clock != ClockFace.NONE || look.date || look.battery || look.message.isNotBlank()

    /** The clock, then the date and battery, then the message, as one block in the middle, moving a little each minute. */
    private fun drawText(canvas: Canvas, w: Float, h: Float) {
        if (!hasText()) return
        val now = Calendar.getInstance()
        val unit = min(w, h * 0.63f)
        val (dx, dy) = textNudge(now.timeInMillis / 60_000, unit)
        val under = listOfNotNull(
            if (look.date) DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd"), now).toString() else null,
            if (look.battery) "${battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%" else null,
        ).joinToString("  ·  ")
        val message = look.message.trim().takeIf { it.isNotEmpty() }?.let {
            text.typeface = MEDIUM
            text.textSize = unit * if (look.clock == ClockFace.NONE) 0.11f else 0.07f
            StaticLayout.Builder.obtain(it, 0, it.length, text, (w * 0.84f).roundToInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(5)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        }
        val clockH = when (look.clock) {
            ClockFace.NONE -> 0f
            ClockFace.LINE -> unit * 0.25f
            ClockFace.STACKED -> unit * 0.68f
            ClockFace.DIAL -> unit * 0.66f
        }
        val gap = unit * 0.07f
        val underH = if (under.isEmpty()) 0f else unit * 0.065f
        val parts = listOf(clockH, underH, message?.height?.toFloat() ?: 0f).filter { it > 0f }
        var y = (h - parts.sum() - gap * (parts.size - 1)) / 2f + dy
        val cx = w / 2f + dx
        if (clockH > 0f) {
            drawClock(canvas, cx, y, unit, now)
            y += clockH + gap
        }
        if (underH > 0f) {
            text.typeface = MEDIUM
            text.textSize = underH
            text.textAlign = Paint.Align.CENTER
            text.alpha = 215
            canvas.drawText(under, cx, y + underH * 0.86f, text)
            y += underH + gap
        }
        if (message != null) {
            text.typeface = MEDIUM
            text.textSize = unit * if (look.clock == ClockFace.NONE) 0.11f else 0.07f
            text.textAlign = Paint.Align.LEFT
            text.alpha = 235
            val save = canvas.save()
            canvas.translate(cx - message.width / 2f, y)
            message.draw(canvas)
            canvas.restoreToCount(save)
        }
        text.alpha = 255
    }

    private fun drawClock(canvas: Canvas, cx: Float, top: Float, unit: Float, now: Calendar) {
        val hours = DateFormat.format(if (DateFormat.is24HourFormat(context)) "HH" else "h", now).toString()
        val minutes = DateFormat.format("mm", now).toString()
        text.textAlign = Paint.Align.CENTER
        text.alpha = 255
        when (look.clock) {
            ClockFace.NONE -> Unit
            ClockFace.LINE -> {
                text.typeface = LIGHT
                text.textSize = unit * 0.33f
                canvas.drawText("$hours:$minutes", cx, top + unit * 0.245f, text)
            }
            ClockFace.STACKED -> {
                text.typeface = MEDIUM
                text.textSize = unit * 0.44f
                canvas.drawText(if (hours.length == 1) "0$hours" else hours, cx, top + unit * 0.32f, text)
                text.typeface = LIGHT
                canvas.drawText(minutes, cx, top + unit * 0.68f, text)
            }
            ClockFace.DIAL -> {
                val r = unit * 0.33f
                val cy = top + r
                for (i in 0 until 12) {
                    line.strokeWidth = unit * if (i % 3 == 0) 0.014f else 0.007f
                    line.alpha = if (i % 3 == 0) 255 else 150
                    val a = i * PI / 6
                    val from = r * if (i % 3 == 0) 0.86f else 0.91f
                    canvas.drawLine(
                        cx + from * sin(a).toFloat(), cy - from * cos(a).toFloat(),
                        cx + r * 0.98f * sin(a).toFloat(), cy - r * 0.98f * cos(a).toFloat(), line,
                    )
                }
                val m = now.get(Calendar.MINUTE)
                val hourAngle = (now.get(Calendar.HOUR) + m / 60.0) * PI / 6
                val minuteAngle = m * PI / 30
                line.alpha = 255
                line.strokeWidth = unit * 0.026f
                canvas.drawLine(cx, cy, cx + r * 0.5f * sin(hourAngle).toFloat(), cy - r * 0.5f * cos(hourAngle).toFloat(), line)
                line.strokeWidth = unit * 0.015f
                canvas.drawLine(cx, cy, cx + r * 0.76f * sin(minuteAngle).toFloat(), cy - r * 0.76f * cos(minuteAngle).toFloat(), line)
            }
        }
    }

    companion object {
        private val READER = Executors.newSingleThreadExecutor { r -> Thread(r, "foldate-pictures").apply { isDaemon = true } }
        private val LIGHT: Typeface = Typeface.create(Typeface.SANS_SERIF, 300, false)
        private val MEDIUM: Typeface = Typeface.create(Typeface.SANS_SERIF, 500, false)
        private const val FADE_MS = 700f

        /** The darkest setting still shows something. */
        private const val MIN_LIGHT = 0.12f
    }
}
