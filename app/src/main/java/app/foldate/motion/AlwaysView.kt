// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import app.foldate.split.WallpaperWash
import app.foldate.ui.PictureBox
import java.util.Calendar
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The always-on cover screen: [AlwaysLook] drawn for as long as the phone is open. The cover screen's window uses it,
 * and so does its preview in Foldate. It draws only when something changes (a new minute, the next picture, a GIF's or
 * animation's next frame), so a still picture or a clock costs next to nothing but the light of the screen. The
 * background and the text are drawn apart, so an animation doesn't lay out the clock again for each frame.
 *
 * What's lit all the time can wear an OLED screen, so the text moves a little every minute.
 *
 * Used from the thread it was made on; pictures are read on another one.
 */
@SuppressLint("ViewConstructor")
class AlwaysView(context: Context, private val pictures: PictureBox) : FrameLayout(context) {
    var look = AlwaysLook()
        set(value) {
            if (field == value) return
            val before = field
            field = value
            if (before.pictures != value.pictures || before.back != value.back || before.fill != value.fill || before.turn != value.turn) {
                restartSlides()
            } else if (running) {
                scheduleSlide()
            }
            if (running) tick()
            back.invalidate()
            front.invalidate()
            invalidate()
        }

    private val painter = CoverPainter(WallpaperWash.of(context))
    private val scenes = ScenePainter()
    private val clock = ClockPainter(context)
    private val shade = Paint()
    private var shadeFor = 0f

    private val back: Layer = Layer { c, w, h -> drawBack(c, w, h) }
    private val front: Layer = Layer { c, w, h ->
        clock.draw(c, w, h, look, Calendar.getInstance(), over = look.back == AlwaysBack.ANIMATED || shown != null)
        if (clock.moving) front.postInvalidateOnAnimation()
    }

    init {
        setWillNotDraw(false)
        for (l in listOf(back, front)) addView(l, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private var running = false
    private var slide = 0
    private var shown: Drawable? = null
    private var leaving: Drawable? = null
    private var changedAt = 0L

    /** Goes up with every restart, so a picture that arrives late is dropped. */
    private var generation = 0

    /** Seconds into the animation, and when it was last drawn. It begins well under way. */
    private var sceneTime = 60.0
    private var sceneDrawnAt = 0L
    private val nextFrame = Runnable { back.invalidate() }

    /** A new minute, or a new second while the clock shows them. */
    private val ticker = Runnable { tick() }

    private fun tick() {
        removeCallbacks(ticker)
        front.invalidate()
        val every = if (look.seconds && look.clock.seconds) 1_000 else 60_000
        postDelayed(ticker, every - System.currentTimeMillis() % every + 5)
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
            tick()
            restartSlides()
        } else {
            removeCallbacks(ticker)
            removeCallbacks(nextSlide)
            removeCallbacks(nextFrame)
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
            back.invalidate()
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
                    d.callback = back
                    changedAt = SystemClock.uptimeMillis()
                    (d as? Animatable)?.start()
                }
                scheduleSlide()
                back.invalidate()
                front.invalidate()
            }
        }
    }

    private fun scheduleSlide() {
        removeCallbacks(nextSlide)
        if (look.back == AlwaysBack.PICTURES && look.pictures.size > 1) postDelayed(nextSlide, look.every.ms)
    }

    private fun turnedSize(): Pair<Float, Float> {
        val w = width.toFloat()
        val h = height.toFloat()
        return if (look.turn.degrees % 180 == 0) w to h else h to w
    }

    override fun onDraw(canvas: Canvas) = canvas.drawColor(Color.BLACK)

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        // The window can't set this panel's own brightness, but on an OLED screen darker drawing is less light.
        val dark = 1f - (MIN_LIGHT + (1f - MIN_LIGHT) * look.brightness)
        if (dark > 0f) canvas.drawColor(Color.argb((dark * 255).roundToInt(), 0, 0, 0))
    }

    /** One of the two things drawn, turned the way the user wants it. */
    private inner class Layer(private val paint: (Canvas, Float, Float) -> Unit) : View(context) {
        override fun onDraw(canvas: Canvas) {
            val (w, h) = turnedSize()
            if (w <= 0f || h <= 0f) return
            canvas.translate(width / 2f, height / 2f)
            canvas.rotate(look.turn.degrees.toFloat())
            canvas.translate(-w / 2f, -h / 2f)
            paint(canvas, w, h)
        }

        // A GIF asks for its next frame here.
        override fun verifyDrawable(who: Drawable) = who === shown || who === leaving || super.verifyDrawable(who)
    }

    private fun drawScene(canvas: Canvas, w: Float, h: Float) {
        val now = SystemClock.uptimeMillis()
        // After a pause it carries on from where it was.
        sceneTime += (now - sceneDrawnAt).coerceIn(0, 100) / 1_000.0 * sceneRate(look.speed)
        sceneDrawnAt = now
        scenes.draw(canvas, w, h, look.scene, look.tint, look.amount, sceneTime)
        if (!running) return
        // Asked for from the drawing itself, so it stops by itself while nobody can see it. A little early: the screen's
        // next refresh is what it waits for.
        removeCallbacks(nextFrame)
        postDelayed(nextFrame, 1_000L / look.scene.fps - 8)
    }

    private fun drawBack(canvas: Canvas, w: Float, h: Float) {
        when (look.back) {
            AlwaysBack.BLACK -> Unit
            AlwaysBack.ANIMATED -> drawScene(canvas, w, h)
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
                    back.postInvalidateOnAnimation()
                } else {
                    (leaving as? Animatable)?.stop()
                    leaving?.callback = null
                    leaving = null
                }
                if (look.hasText) {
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

    companion object {
        private val READER = Executors.newSingleThreadExecutor { r -> Thread(r, "foldate-pictures").apply { isDaemon = true } }
        private const val FADE_MS = 700f

        /** The darkest setting still shows something. */
        private const val MIN_LIGHT = 0.12f
    }
}
