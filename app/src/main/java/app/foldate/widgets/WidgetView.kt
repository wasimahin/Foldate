// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.RemoteViews
import app.foldate.widgets.own.OwnLook
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min

/**
 * One widget on screen, kept up to date by [feed] while it's attached. It belongs to the thread it was made on.
 * [onHold] is a long press anywhere on it.
 */
@SuppressLint("ViewConstructor")
class WidgetView(context: Context, private val feed: WidgetFeed, override var placed: PlacedWidget) : AppWidgetHostView(context), OnGrid {
    val widget = placed.id
    private val home = Handler(Looper.myLooper()!!)
    private var known: AppWidgetProviderInfo? = null
    private var asked = 0L

    override var onHold: (() -> Unit)? = null

    init {
        // Built in the background, so opening Side Home doesn't wait for them. Android hands the result to the main thread, so
        // it's no use to a view that belongs to another.
        if (Looper.myLooper() == Looper.getMainLooper()) setExecutor(BUILDER)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                // As round as Foldate's own beside it.
                val corner = OwnLook.CORNER_DP * feed.own.look.value.corners * resources.displayMetrics.density
                outline.setRoundRect(0, 0, view.width, view.height, min(corner, min(view.width, view.height) / 2f))
            }
        }
    }

    /** From [feed], on its thread. */
    internal fun deliver(info: AppWidgetProviderInfo?, now: RemoteViews?) {
        if (Looper.myLooper() == home.looper) take(info, now) else home.post { take(info, now) }
    }

    private fun take(info: AppWidgetProviderInfo?, now: RemoteViews?) {
        if (info == null) {
            // Its app is being updated, or is gone: what was there stays until that's clear.
            return
        }
        if (known?.provider != info.provider || known?.initialLayout != info.initialLayout) {
            setAppWidget(widget, info)
            // Android would keep a margin around it; the grid has its own.
            setPadding(0, 0, 0, 0)
            known = info
        }
        updateAppWidget(now)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        invalidateOutline()
        feed.join(this)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(hold)
        feed.leave(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        invalidateOutline()
        if (w <= 0 || h <= 0) return
        // Once it has settled: resizing one by hand goes through every size on the way.
        val density = resources.displayMetrics.density
        val mine = ++asked
        home.postDelayed({ if (mine == asked && isAttachedToWindow) feed.size(widget, w / density, h / density) }, SETTLED_MS)
    }

    // ── Another app's mistakes stay in its widget ────────────────────────────
    // Android catches what goes wrong while building one. The cover screen's are drawn on the thread the fold animation runs
    // on, so nothing that goes wrong later may get past here either.

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = try {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    } catch (e: RuntimeException) {
        Log.w("FoldateWidgets", "widget $widget can't be measured: ${e.javaClass.simpleName}")
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    override fun dispatchDraw(canvas: Canvas) {
        val saved = canvas.saveCount
        try {
            super.dispatchDraw(canvas)
        } catch (e: RuntimeException) {
            Log.w("FoldateWidgets", "widget $widget can't be drawn: ${e.javaClass.simpleName}")
            canvas.restoreToCount(saved)
        }
    }

    // ── A long press, and lists that scroll ──────────────────────────────────

    private var downX = 0f
    private var downY = 0f
    private var held = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private val hold = Runnable {
        val then = onHold ?: return@Runnable
        held = true
        // Whatever was pressed in the widget lets go.
        val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        for (i in 0 until childCount) getChildAt(i).dispatchTouchEvent(cancel)
        cancel.recycle()
        then()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = false
                downX = event.x
                downY = event.y
                removeCallbacks(hold)
                if (onHold != null) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                // A list in a widget scrolls by itself, rather than the page around it.
                if (scrollsAt(this, event.x, event.y)) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) removeCallbacks(hold)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        if (held) return true
        // Always taken, so the end of the touch arrives here too.
        super.dispatchTouchEvent(event)
        return true
    }

    private fun scrollsAt(view: View, x: Float, y: Float): Boolean {
        if (view.canScrollVertically(1) || view.canScrollVertically(-1)) return true
        if (view !is ViewGroup) return false
        for (i in view.childCount - 1 downTo 0) {
            val child = view.getChildAt(i)
            val cx = x + view.scrollX - child.left
            val cy = y + view.scrollY - child.top
            if (child.visibility == VISIBLE && cx >= 0 && cy >= 0 && cx < child.width && cy < child.height && scrollsAt(child, cx, cy)) return true
        }
        return false
    }

    private companion object {
        const val SETTLED_MS = 350L
        val BUILDER: Executor = Executors.newFixedThreadPool(2) { r -> Thread(r, "foldate-widgets").apply { isDaemon = true } }
    }
}
