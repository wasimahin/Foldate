// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The bars under each half of a split: a small bar just above the system's own swipe area, one per app. Swipe one up
 * and a panel rises over that half with your finger; let go high enough (or flick) and that half becomes Side Home,
 * while the other half stays as it is. Let go low and the panel sinks away.
 *
 * A tap on a bar isn't a swipe: the bar steps aside for a moment and the tap goes on to the app beneath.
 *
 * Drawn by Foldate's accessibility service as accessibility overlays, so they need no other permission. Main thread.
 */
class SideBars(
    private val ctx: Context,
    private val onOpen: (Pane, SplitSnapshot) -> Unit,
    /** Passes a tap at these screen coordinates on to the app under a bar; false if it can't. */
    private val passTap: (Float, Float) -> Boolean,
) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val density = ctx.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private val ownPkg = ctx.packageName

    private val bars = HashMap<Side, Bar>()
    private var snapshot: SplitSnapshot? = null
    private var panel: Panel? = null

    /** Shows a bar under each app of a two-app [split] (none for a half that's already Side Home), or hides them. */
    fun show(split: SplitSnapshot?) {
        snapshot = split
        // While a swipe is under way, the bars stay as they were; the panel puts them right once it's done.
        if (panel?.dragging == true) return
        val wanted = split?.takeIf { !it.single && it.panes.size == 2 }?.panes?.filter { !isSideHome(it) }.orEmpty()
        val keep = wanted.map { it.side }.toSet()
        bars.keys.filter { it !in keep }.forEach { bars.remove(it)?.remove() }
        if (wanted.isEmpty()) return
        val inset = bottomInset()
        for (pane in wanted) bars.getOrPut(pane.side) { Bar(pane.side) }.place(pane, split!!.display, inset)
    }

    fun detach() {
        bars.values.forEach { it.remove() }
        bars.clear()
        panel?.remove()
        panel = null
        snapshot = null
    }

    private fun isSideHome(p: Pane) = p.pkg == ownPkg && p.task.activity == SideHomeActivity::class.java.name

    /** The height of the system's own swipe area (or its button bar) at the bottom, which the bars sit above. */
    private fun bottomInset(): Int = runCatching {
        val insets = wm.currentWindowMetrics.windowInsets
        max(
            insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom,
            insets.getInsets(WindowInsets.Type.navigationBars()).bottom,
        )
    }.getOrNull()?.takeIf { it > 0 } ?: dp(24f).toInt()

    private fun dp(v: Float) = v * density

    private fun overlay(w: Int, h: Int, touchable: Boolean, name: String) = LayoutParams(
        w, h,
        LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            (if (touchable) 0 else LayoutParams.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        windowAnimations = 0
        setCanPlayMoveAnimation(false)
        title = name
    }

    // ── The bar ──────────────────────────────────────────────────────────────

    private inner class Bar(val side: Side) {
        private val w = dp(BAR_W).toInt()
        private val h = dp(BAR_H).toInt()
        private val view = BarView()
        private val lp = overlay(w, h, touchable = true, name = "Foldate Side Home bar")
        private var attached = false
        private var passedAt = 0L
        private var retries = 0
        var pane: Pane? = null
            private set

        fun place(p: Pane, display: Box, inset: Int) {
            pane = p
            val b = p.bounds
            // Under the app: above the system's swipe area where the half reaches the bottom, else just above its edge.
            val bottom = if (b.bottom >= display.bottom - 2) b.bottom - inset else b.bottom - dp(6f).toInt()
            val x = b.centerX - w / 2
            val y = bottom - h
            if (attached && lp.x == x && lp.y == y) return
            lp.x = x
            lp.y = y
            try {
                if (attached) wm.updateViewLayout(view, lp) else {
                    wm.addView(view, lp)
                    attached = true
                    view.appear()
                }
            } catch (e: Exception) {
                Log.w(TAG, "bar: ${e.message}")
            }
        }

        fun remove() {
            if (!attached) return
            attached = false
            runCatching { wm.removeViewImmediate(view) }
        }

        /** Lets a tap through to the app under the bar: out of the way for a moment, then the tap is passed on. */
        fun stepAside(x: Float, y: Float) {
            if (!attached) return
            // A tap passed on a moment ago that landed back here: input hadn't caught up yet. Once more, at most.
            val now = SystemClock.uptimeMillis()
            val again = now - passedAt < PASS_BACK_MS
            if (again && ++retries > MAX_PASS_RETRIES) return
            if (!again) retries = 0
            lp.flags = lp.flags or LayoutParams.FLAG_NOT_TOUCHABLE
            runCatching { wm.updateViewLayout(view, lp) }
            view.dimmed = true
            var sent = false
            val pass = Runnable {
                if (sent || !attached) return@Runnable
                sent = true
                passedAt = SystemClock.uptimeMillis()
                passTap(x, y)
            }
            // Passed on once the change is on screen and input knows (a frame later); else after a moment.
            view.viewTreeObserver.registerFrameCommitCallback { main.postDelayed(pass, PASS_DELAY_MS) }
            main.postDelayed(pass, PASS_FALLBACK_MS)
            main.postDelayed({
                if (!attached) return@postDelayed
                lp.flags = lp.flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                runCatching { wm.updateViewLayout(view, lp) }
                view.dimmed = false
            }, PASS_BACK_MS)
        }

        private inner class BarView : View(ctx) {
            private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
            private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(1.25f)
                color = 0xFF000000.toInt()
            }
            private val pill = RectF()
            private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
            private var tracker: VelocityTracker? = null
            private var downX = 0f
            private var downY = 0f
            private var engaged = false
            private var pressed = false
            private var shown = 0f
            private var lastTouch = SystemClock.uptimeMillis()
            var dimmed = false
                set(v) { field = v; invalidate() }

            init {
                // For TalkBack and Switch Access: a click opens Side Home here (a finger's tap goes to the app beneath).
                isClickable = true
                contentDescription = "Open Side Home in the ${side.name.lowercase()} half"
            }

            override fun performClick(): Boolean {
                super.performClick()
                val p = pane ?: return false
                val split = snapshot ?: return false
                onOpen(p, split)
                return true
            }

            fun appear() {
                lastTouch = SystemClock.uptimeMillis()
                ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = APPEAR_MS
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { shown = it.animatedValue as Float; invalidate() }
                }.start()
            }

            override fun onDraw(canvas: Canvas) {
                val now = SystemClock.uptimeMillis()
                // Rests a little fainter once it's been left alone, like the system's own handle.
                val idle = now - lastTouch > IDLE_MS && !pressed
                val alpha = shown * (if (idle) 0.62f else 1f) * (if (engaged || dimmed) 0.25f else 1f)
                val pw = dp(PILL_W) + (if (pressed) dp(14f) else 0f)
                val ph = dp(PILL_H) + (if (pressed) dp(1f) else 0f)
                val cx = width / 2f
                val cy = height - dp(PILL_BOTTOM) - ph / 2f + (1f - shown) * dp(10f)
                pill.set(cx - pw / 2f, cy - ph / 2f, cx + pw / 2f, cy + ph / 2f)
                fill.alpha = (alpha * 240).toInt().coerceIn(0, 255)
                rim.alpha = (alpha * 80).toInt().coerceIn(0, 255)
                // A faint dark rim keeps the white bar visible on light apps too.
                canvas.drawRoundRect(pill, ph / 2f, ph / 2f, fill)
                canvas.drawRoundRect(pill, ph / 2f, ph / 2f, rim)
                if (!idle) postInvalidateDelayed(max(16L, IDLE_MS - (now - lastTouch) + 16))
            }

            // A tap isn't a click of the bar: it's passed to the app beneath. Clicks come from accessibility tools.
            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(e: MotionEvent): Boolean {
                val p = pane ?: return false
                val split = snapshot ?: return false
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        tracker?.recycle()
                        tracker = VelocityTracker.obtain().also { it.addMovement(e) }
                        downX = e.x
                        downY = e.y
                        engaged = false
                        pressed = true
                        lastTouch = SystemClock.uptimeMillis()
                        invalidate()
                    }
                    MotionEvent.ACTION_MOVE -> {
                        tracker?.addMovement(e)
                        val up = downY - e.y
                        if (!engaged && up > slop && up > abs(e.x - downX)) {
                            engaged = true
                            panel?.remove()
                            panel = Panel(p).also { it.begin() }
                            invalidate()
                        }
                        if (engaged) panel?.drag(max(0f, up), this)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        tracker?.addMovement(e)
                        tracker?.computeCurrentVelocity(1000)
                        val velocityUp = -(tracker?.yVelocity ?: 0f)
                        tracker?.recycle()
                        tracker = null
                        pressed = false
                        lastTouch = SystemClock.uptimeMillis()
                        val sheet = panel
                        when {
                            engaged && sheet != null -> {
                                val open = e.actionMasked == MotionEvent.ACTION_UP && sheet.release(velocityUp)
                                Log.i(TAG, "swipe on ${p.side}: ${if (open) "Side Home" else "let go"}")
                                if (open) onOpen(p, split)
                            }
                            e.actionMasked == MotionEvent.ACTION_UP -> stepAside(e.rawX, e.rawY)
                        }
                        engaged = false
                        invalidate()
                    }
                }
                return true
            }
        }
    }

    // ── The panel that rises ─────────────────────────────────────────────────

    /**
     * A panel over one half, rising from its bottom edge with your finger. Its own window, sized to the half and
     * untouchable: the finger stays with the bar's window, which feeds it.
     */
    private inner class Panel(pane: Pane) {
        private val b = pane.bounds
        private val view = PanelView()
        private val lp = overlay(b.width, b.height, touchable = false, name = "Foldate Side Home panel").apply {
            x = b.left
            y = b.top
        }
        private var attached = false
        private var armed = false
        private var rise = 0f
        private var fade = 1f
        var dragging = true
            private set

        private fun threshold() = max(dp(110f), b.height * OPEN_SHARE)

        fun begin() {
            try {
                wm.addView(view, lp)
                attached = true
            } catch (e: Exception) {
                Log.w(TAG, "panel: ${e.message}")
            }
        }

        fun drag(up: Float, bar: View) {
            rise = min(up, b.height.toFloat())
            val over = rise >= threshold()
            // A tick as it crosses the line where letting go opens Side Home, either way.
            if (over != armed) {
                armed = over
                bar.performHapticFeedback(
                    if (over) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE,
                )
            }
            view.invalidate()
        }

        /** Let go: true if Side Home opens (high enough, or flicked up); the panel then fades, else it sinks. */
        fun release(velocityUp: Float): Boolean {
            dragging = false
            val flick = velocityUp > dp(FLICK_DP_S) && rise > dp(36f)
            val sank = velocityUp < -dp(FLICK_DP_S)
            val open = !sank && (rise >= threshold() || flick)
            val from = rise
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = if (open) FADE_MS else SINK_MS
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    val t = it.animatedValue as Float
                    if (open) fade = 1f - t else rise = from * (1f - t)
                    view.invalidate()
                    if (t >= 1f) done()
                }
            }.start()
            return open
        }

        private fun done() {
            remove()
            if (panel === this) panel = null
            show(snapshot)
        }

        fun remove() {
            if (!attached) return
            attached = false
            runCatching { wm.removeViewImmediate(view) }
        }

        private inner class PanelView : View(ctx) {
            private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
            private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(1f)
            }
            private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFFFFF.toInt()
                textSize = dp(16f)
                textAlign = Paint.Align.CENTER
            }
            private val shape = Path()
            private val box = RectF()

            override fun onDraw(canvas: Canvas) {
                if (rise <= 0f) return
                val r = dp(CORNER_DP)
                val top = height - rise
                box.set(0f, top, width.toFloat(), height + r)
                shape.reset()
                shape.addRoundRect(box, r, r, Path.Direction.CW)
                val progress = (rise / threshold()).coerceIn(0f, 1f)
                fill.color = 0xFF0B0D12.toInt()
                fill.alpha = ((0.55f + 0.3f * progress) * fade * 255).toInt()
                edge.color = 0xFFFFFFFF.toInt()
                edge.alpha = (0.18f * fade * 255).toInt()
                canvas.drawPath(shape, fill)
                canvas.drawPath(shape, edge)
                // Says what letting go does, once it would.
                if (rise > dp(56f)) {
                    label.alpha = ((if (armed || !dragging) 1f else 0.55f) * fade * 255).toInt()
                    val text = if (dragging && !armed) "Keep going for Side Home" else "Side Home"
                    canvas.drawText(text, width / 2f, top + min(rise / 2f, dp(64f)) + label.textSize / 3f, label)
                }
            }
        }
    }

    private companion object {
        const val TAG = "FoldateSideBars"
        const val BAR_W = 104f
        const val BAR_H = 26f
        const val PILL_W = 40f
        const val PILL_H = 5f
        const val PILL_BOTTOM = 8f
        const val IDLE_MS = 3_000L
        const val APPEAR_MS = 260L
        const val OPEN_SHARE = 0.2f
        const val FLICK_DP_S = 650f
        const val CORNER_DP = 30f
        const val FADE_MS = 260L
        const val SINK_MS = 200L
        const val PASS_DELAY_MS = 66L
        const val PASS_FALLBACK_MS = 200L
        const val PASS_BACK_MS = 450L
        const val MAX_PASS_RETRIES = 1
    }
}
