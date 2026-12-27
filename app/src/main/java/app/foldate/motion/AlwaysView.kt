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
import android.view.MotionEvent
import android.view.RoundedCorner
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.widget.FrameLayout
import androidx.compose.ui.graphics.toArgb
import app.foldate.sound.MadeUpSound
import app.foldate.sound.SoundPainter
import app.foldate.sound.SoundSource
import app.foldate.sound.WhenQuiet
import app.foldate.sound.WhilePlaying
import app.foldate.split.WallpaperWash
import app.foldate.ui.PictureBox
import app.foldate.widgets.OnGrid
import app.foldate.widgets.PlacedWidget
import app.foldate.widgets.WidgetFeed
import app.foldate.widgets.WidgetGrid
import app.foldate.widgets.WidgetSpot
import app.foldate.widgets.view
import java.util.Calendar
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The always-on cover screen: [AlwaysLook] drawn for as long as the phone is open. The cover screen's window uses it,
 * and so does its preview in Foldate. It draws only when something changes (a new minute, the next picture, a GIF's or
 * animation's next frame), so a still picture or a clock costs next to nothing but the light of the screen. The
 * background and the text are drawn apart, so an animation doesn't lay out the clock again for each frame.
 *
 * What's lit all the time can wear an OLED screen, so the text and widgets move a little every minute.
 *
 * Used from the thread it was made on; pictures are read on another one.
 */
@SuppressLint("ViewConstructor")
class AlwaysView(
    context: Context,
    private val pictures: PictureBox,
    private val feed: WidgetFeed? = null,
    private val sound: SoundSource? = null,
    /** It's small, in Foldate itself. */
    private val preview: Boolean = false,
) : FrameLayout(context) {
    /** With nothing playing, a music mode shows how it would move. */
    var demo = false
        set(value) {
            if (field == value) return
            field = value
            back.invalidate()
        }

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
            if (before.music != value.music) hear()
            // The widgets make room for the clock and text, whatever changed about them.
            board.requestLayout()
            if (running) tick()
            back.invalidate()
            front.invalidate()
            invalidate()
        }

    /** Widgets, above or below the clock. They're made when it first runs. */
    var widgets: List<PlacedWidget> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            if (running) placeWidgets()
        }

    private val painter = CoverPainter(WallpaperWash.of(context))
    private val scenes = ScenePainter()
    private val sounds by lazy {
        SoundPainter().apply { WallpaperWash.of(context).let { wallpaper = intArrayOf(it.first.toArgb(), it.second.toArgb(), it.third.toArgb()) } }
    }
    private val clock = ClockPainter(context)
    private val shade = Paint()
    private var shadeFor = 0f

    private val back: Layer = Layer { c, w, h -> drawBack(c, w, h) }
    private val front: Layer = Layer { c, w, h ->
        // The clock and text have what the widgets leave.
        val first = look.widgetsAt == WidgetsAt.TOP
        val beside = board.beside(w, h)
        val taken = (if (beside) w / 2 else board.taken(w, h)) * (1f - aside)
        val start = if (first) taken else 0f
        c.translate(if (beside) start else 0f, if (beside) 0f else start)
        val left = if (beside) h else h - taken
        clock.draw(c, if (beside) w - taken else w, left, look, Calendar.getInstance(), over = look.music || look.back == AlwaysBack.ANIMATED || shown != null) { tall ->
            if (beside || taken == 0f) left / 2f else board.balance(w, h, tall).second * (1f - aside) + h / 2f * aside - start
        }
        if (clock.moving) front.postInvalidateOnAnimation()
    }

    private val board = Board()

    /** How far the widgets have stepped aside for the music, from 0 to 1. The clock and text move into their place as they do. */
    private var aside = 0f

    /** What gives way to the music does as it starts, and comes back as it stops. [music]: how much of it there is. */
    private fun makeWay(music: Float) {
        // All the way at either end, where nothing else would ask for another frame.
        val m = ((music - 0.02f) / 0.96f).coerceIn(0f, 1f)
        val part = m * m * (3 - 2 * m)
        val show = look.sound.beside
        val widgets = if (show == WhilePlaying.ALL) 0f else part
        val text = if (show == WhilePlaying.NOTHING) part else 0f
        if (widgets == aside && front.alpha == 1f - text) return
        // Not from here: this is in the middle of drawing.
        post {
            board.alpha = 1f - widgets
            front.alpha = 1f - text
            if (aside != widgets) {
                aside = widgets
                front.invalidate()
            }
        }
    }

    init {
        setWillNotDraw(false)
        clipChildren = false
        for (l in listOf(back, front, board)) addView(l, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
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
    private var soundDrawnAt = 0L
    private val nextFrame = Runnable { back.invalidate() }

    /** With the screen's own refresh, which a timer keeps missing by a little. Every second one, if it's twice as fast. */
    private val nextSound = object : Runnable {
        override fun run() {
            if (AnimationUtils.currentAnimationTimeMillis() - soundDrawnAt < SHORTEST_FRAME_MS) postOnAnimation(this) else back.invalidate()
        }
    }

    /** A new minute, or a new second while the clock shows them. */
    private val ticker = Runnable { tick() }

    /** It's the time of night when it's dimmer. */
    private var night = false

    private fun tick() {
        removeCallbacks(ticker)
        front.invalidate()
        val now = Calendar.getInstance()
        val dark = look.night == AtNight.DIM && isNight(now)
        if (dark != night) {
            night = dark
            invalidate()
        }
        board.nudge(now.timeInMillis / 60_000)
        board.settle()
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
            placeWidgets()
            tick()
            restartSlides()
            hear()
        } else {
            hear()
            removeCallbacks(ticker)
            removeCallbacks(nextSlide)
            removeCallbacks(nextFrame)
            removeCallbacks(nextSound)
            generation++
            forget()
            board.removeAllViews()
        }
    }

    /** Listens for as long as there's something to move, and starts it again when sound comes after a silence. */
    private fun hear() {
        val source = sound ?: return
        if (running && look.music) source.watch(this) { back.postInvalidate() } else source.unwatch(this)
    }

    private fun placeWidgets() {
        val feed = feed ?: return
        board.show(widgets, feed)
        front.invalidate()
    }

    // Nothing here to press: on the back of the phone it's where a hand rests.
    override fun onInterceptTouchEvent(event: MotionEvent) = true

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
        val dark = 1f - (MIN_LIGHT + (1f - MIN_LIGHT) * look.brightness) * if (night) NIGHT_LIGHT else 1f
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

    /**
     * The widgets, four cells across like Side Home's, above or below the clock and text. Turned with the rest, as a whole: it's laid
     * out as if upright, then turned.
     */
    private inner class Board : ViewGroup(context) {
        private var placed: List<PlacedWidget> = emptyList()
        private var spots: List<WidgetSpot> = emptyList()
        private var rows = 0
        private var minute = -1L

        /** Where the first row was put, as a part of the height. */
        private var laidAt = 0f

        init {
            // In a preview or turned, the widgets reach past this view's own bounds until it's scaled and rotated.
            clipChildren = false
        }

        fun show(widgets: List<PlacedWidget>, feed: WidgetFeed) {
            val kept = (0 until childCount).map { getChildAt(it) as OnGrid }.associateBy { it.placed.id }
            for ((id, on) in kept) if (widgets.none { it.id == id }) removeView(on.view)
            for (w in widgets) kept[w.id]?.let { it.placed = w } ?: addView(feed.view(context, w).view)
            placed = widgets
            WidgetGrid.pack(widgets).let {
                rows = WidgetGrid.rows(it)
                spots = WidgetGrid.centered(it)
            }
            minute = -1
            nudge(System.currentTimeMillis() / 60_000)
            requestLayout()
        }

        /** In a small preview the widgets are laid out as on the real screen and drawn smaller: they'd look different otherwise. */
        private fun shrink(w: Float, h: Float): Float {
            val real = REAL_DP * resources.displayMetrics.density
            val narrow = min(w, h)
            return if (narrow < real * 0.8f) narrow / real else 1f
        }

        /** On a screen that's wider than tall, they go beside the clock and text. */
        fun beside(w: Float, h: Float) = look.hasText && childCount > 0 && w > h * 1.2f

        /** A cell's width and height, and the gap between two. Cells are square unless there are so many rows that they'd get tiny. */
        private fun cell(fullW: Float, h: Float): Triple<Float, Float, Float> {
            val beside = beside(fullW, h)
            val w = if (beside) fullW / 2 else fullW
            val gap = w * GAP
            val widest = (w * (1f - 2 * SIDE) - gap * (WidgetGrid.COLUMNS - 1)) / WidgetGrid.COLUMNS
            // The clock and text keep their share of the screen.
            val room = h * if (look.hasText && !beside) MOST_WITH_TEXT else MOST
            val high = min(widest, (room - gap * (rows - 1)) / max(1, rows))
            return Triple(min(widest, high * WIDEST_CELL), high, gap)
        }

        private fun height(w: Float, h: Float): Float {
            if (rows == 0 || childCount == 0) return 0f
            val (_, high, gap) = cell(w, h)
            return high * rows + gap * (rows - 1)
        }

        /** How much of the height the clock and text can't have. */
        fun taken(w: Float, h: Float): Float = height(w, h).let { if (it == 0f) 0f else it + h * MARGIN }

        /**
         * With the clock and text in the middle, [text] tall: where the widgets start and where the middle of the text goes, so that
         * the two together are in the middle of the screen.
         */
        fun balance(w: Float, h: Float, text: Float): Pair<Float, Float> {
            val mine = height(w, h)
            val free = max(0f, h - mine - text)
            val between = min(free / 3f, h * BETWEEN)
            val edge = (free - between) / 2f
            return if (look.widgetsAt == WidgetsAt.TOP) edge to edge + mine + between + text / 2f else edge + text + between to edge + text / 2f
        }

        private fun top(w: Float, h: Float): Float {
            val mine = height(w, h)
            if (!look.hasText || beside(w, h)) return (h - mine) / 2f
            val left = h - taken(w, h)
            val text = clock.height(w, left, look, Calendar.getInstance())
            // With the text at one end and the widgets toward the other, they're in the middle of what it leaves.
            val rest = h - left * ClockPainter.EDGE - text
            val above = look.widgetsAt == WidgetsAt.TOP
            return when (look.place) {
                TextPlace.MIDDLE -> balance(w, h, text).first
                TextPlace.TOP -> if (above) h * MARGIN else h - (rest + mine) / 2f
                TextPlace.BOTTOM -> if (above) (rest - mine) / 2f else h * (1f - MARGIN) - mine
            }
        }

        /** The text got taller or shorter, such as by a line for the alarm: the widgets make room. */
        fun settle() {
            if (childCount == 0 || width == 0) return
            val (w, h) = turnedSize()
            if (abs(top(w, h) / h - laidAt) > 0.004f) requestLayout()
        }

        /** To the new minute's place, together with the text. */
        fun nudge(now: Long) {
            if (now == minute || childCount == 0 || this@AlwaysView.width == 0) return
            val glide = minute >= 0
            minute = now
            val (w, h) = turnedSize()
            val s = shrink(w, h).takeIf { it > 0f } ?: 1f
            val (dx, dy) = textNudge(now, min(w, h * 0.63f) / s)
            for (i in 0 until childCount) {
                val view = getChildAt(i)
                if (glide) view.animate().translationX(dx).translationY(dy).setDuration(1_000) else {
                    view.translationX = dx
                    view.translationY = dy
                }
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
            val (w, h) = if (look.turn.degrees % 180 == 0) measuredWidth.toFloat() to measuredHeight.toFloat() else measuredHeight.toFloat() to measuredWidth.toFloat()
            if (w <= 0f || h <= 0f) return
            val s = shrink(w, h)
            val (wide, high, gap) = cell(w / s, h / s)
            forEachWidget { view, c ->
                view.measure(
                    MeasureSpec.makeMeasureSpec((wide * c.w + gap * (c.w - 1)).roundToInt(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec((high * c.h + gap * (c.h - 1)).roundToInt(), MeasureSpec.EXACTLY),
                )
            }
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val (seenW, seenH) = turnedSize()
            if (seenW <= 0f || seenH <= 0f) return
            val s = shrink(seenW, seenH)
            val w = seenW / s
            val h = seenH / s
            val (wide, high, gap) = cell(w, h)
            val beside = beside(w, h)
            val top = top(w, h)
            laidAt = top / h
            val across = if (beside) w / 2 else w
            val left = (if (beside && look.widgetsAt == WidgetsAt.BOTTOM) w / 2 else 0f) + (across - (wide + gap) * WidgetGrid.COLUMNS + gap) / 2f
            // Upright coordinates are centered on the screen, and everything turns around that center.
            val offX = (width - w) / 2f
            val offY = (height - h) / 2f
            forEachWidget { view, c ->
                val x = offX + left + c.x * (wide + gap)
                val y = offY + top + c.y * (high + gap)
                view.layout(x.roundToInt(), y.roundToInt(), x.roundToInt() + view.measuredWidth, y.roundToInt() + view.measuredHeight)
            }
            // Where the text is by now: until there's a size, there's nowhere to put them.
            nudge(System.currentTimeMillis() / 60_000)
            pivotX = width / 2f
            pivotY = height / 2f
            rotation = look.turn.degrees.toFloat()
            scaleX = s
            scaleY = s
        }

        private fun forEachWidget(block: (View, WidgetSpot) -> Unit) {
            for (i in 0 until childCount) {
                val view = getChildAt(i)
                val at = placed.indexOfFirst { it.id == (view as OnGrid).placed.id }
                if (at >= 0) block(view, spots[at])
            }
        }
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
        removeCallbacks(nextSound)
        postDelayed(nextFrame, 1_000L / look.scene.fps - 8)
    }

    private fun drawSound(canvas: Canvas, w: Float, h: Float) {
        val now = AnimationUtils.currentAnimationTimeMillis()
        val dt = (now - soundDrawnAt).coerceIn(0, 100) / 1_000f
        soundDrawnAt = now
        sounds.corner = if (preview) PREVIEW_CORNER_DP * resources.displayMetrics.density else rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat()
        var frame = sound?.frame
        if (demo && (frame == null || frame.quiet)) frame = MadeUpSound.at(now / 1_000.0)
        val active = sounds.motion.active
        makeWay(active)
        if (look.sound.quiet == WhenQuiet.BACKGROUND && active < 0.996f) {
            // The background asks for its own next frame, if it moves.
            drawBackground(canvas, w, h)
            val save = canvas.saveLayerAlpha(0f, 0f, w, h, (active * 255).roundToInt())
            canvas.drawColor(Color.BLACK)
            sounds.draw(canvas, w, h, look.sound, frame, dt)
            canvas.restoreToCount(save)
        } else {
            sounds.draw(canvas, w, h, look.sound, frame, dt)
        }
        // Faded out: nothing to draw until there's sound, which asks for it.
        if (!running || look.sound.quiet != WhenQuiet.REST && sounds.motion.asleep) return
        removeCallbacks(nextFrame)
        removeCallbacks(nextSound)
        if (active < 0.02f) postDelayed(nextFrame, 1_000L / RESTING_FPS - 8) else postOnAnimation(nextSound)
    }

    private fun drawBack(canvas: Canvas, w: Float, h: Float) {
        if (look.music) return drawSound(canvas, w, h)
        makeWay(0f)
        drawBackground(canvas, w, h)
    }

    private fun drawBackground(canvas: Canvas, w: Float, h: Float) {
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
        private const val SHORTEST_FRAME_MS = 10
        private const val RESTING_FPS = 30

        /** Of the frame around the preview in Foldate. */
        private const val PREVIEW_CORNER_DP = 19f

        /** The darkest setting still shows something. */
        private const val MIN_LIGHT = 0.12f

        /** How much of its light is left at night, with [AtNight.DIM]. */
        private const val NIGHT_LIGHT = 0.4f

        /** The widgets: clear of the sides and of the top or bottom edge, and the gap between them. */
        internal const val SIDE = 0.08f
        private const val MARGIN = 0.07f
        private const val GAP = 0.025f

        /** A cell's most width for its height. */
        private const val WIDEST_CELL = 1.25f

        /** The most there is between the widgets and the clock and text, of the screen's height. */
        private const val BETWEEN = 0.09f
        private const val MOST_WITH_TEXT = 0.5f
        private const val MOST = 0.8f

        /** About how wide a foldable's cover screen is. */
        private const val REAL_DP = 400f
    }
}
