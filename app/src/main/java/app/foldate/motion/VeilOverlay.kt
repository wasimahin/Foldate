// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.core.graphics.drawable.toDrawable
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The live animation's windows, all app overlays on the main display:
 * - A full-screen window that draws the painted styles. It also tells which screen it's on (from its size) and
 *   catches touches. It's added (invisible) when a gesture starts, so it's ready the moment One UI moves the main
 *   display to the other panel, and removed as soon as the animation ends.
 * - For glass styles, one or two pane windows on top. Each blurs whatever is behind it (Android's cross-window
 *   blur) and draws its own tint and edge light, so the light and the blur move together. Panes keep their size
 *   and only move, which the window manager handles cheaply.
 *
 * Android caps an untouchable overlay from another app at 80% opacity (so touches can pass through it), which
 * would let the app show through the cover. So while it's visible the animation takes touches, and any touch
 * clears it at once; while it's invisible it's untouchable, so the screen works normally.
 * Must be used from one thread (the service's motion thread).
 */
class VeilOverlay(
    context: Context,
    private val onInner: (Boolean) -> Unit,
    private val onTouch: () -> Unit,
) {
    private val windowContext: Context = context.createWindowContext(
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY),
        LayoutParams.TYPE_APPLICATION_OVERLAY,
        null,
    )
    private val wm = windowContext.getSystemService(WindowManager::class.java)
    private val density = windowContext.resources.displayMetrics.density
    private val painter = VeilPainter(density)
    private var view: VeilView? = null
    private val panes = ArrayList<PaneWindow>(2)
    private var screenW = 0
    private var screenH = 0
    private var inner = false

    private val lp = LayoutParams(
        LayoutParams.MATCH_PARENT,
        LayoutParams.MATCH_PARENT,
        LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply {
        title = "Foldate animation"
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        alpha = 0f
        windowAnimations = 0
        setCanPlayMoveAnimation(false)
    }

    /** What Samsung's "keep this overlay during the fold animation" flag did on this phone. */
    val samsungFlag: String = SamsungWindowFlags.apply(lp)

    val attached get() = view != null

    /** Can this phone blur other apps' windows right now? Off in battery saver and with "reduce blur". */
    val blurWorks: Boolean get() = runCatching { wm.isCrossWindowBlurEnabled }.getOrDefault(false)

    fun attach() {
        if (view != null) return
        val v = VeilView(windowContext)
        try {
            lp.alpha = 0f
            lp.flags = lp.flags or LayoutParams.FLAG_NOT_TOUCHABLE
            wm.addView(v, lp)
            view = v
        } catch (e: Exception) {
            throw IllegalStateException("Couldn't add the overlay: ${e.message}", e)
        }
    }

    fun detach() {
        panes.forEach { it.remove() }
        panes.clear()
        val v = view ?: return
        view = null
        runCatching { wm.removeViewImmediate(v) }
    }

    fun show(frame: VeilFrame, palette: VeilPalette) {
        val v = view ?: return
        setVisible(v, lp, frame.visible)
        val look = frame.look
        v.progress = frame.progress
        v.look = look
        v.palette = palette
        v.invalidate()

        val glass = if (look.style.glass && frame.visible && screenW > 0) {
            Glass.panes(look.style, look.from, screenW.toFloat(), screenH.toFloat(), frame.progress, vertical(), blurWorks)
        } else {
            emptyList()
        }
        while (panes.size < glass.size) panes += PaneWindow()
        panes.forEachIndexed { i, pane -> pane.update(glass.getOrNull(i), palette) }
    }

    private fun vertical() = if (inner) screenW >= screenH else screenH > screenW

    private fun setVisible(v: View, params: LayoutParams, visible: Boolean) {
        val alpha = if (visible) 1f else 0f
        if (params.alpha == alpha) return
        params.alpha = alpha
        params.flags = if (visible) params.flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else params.flags or LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(v, params) }
    }

    @SuppressLint("ViewConstructor")
    private inner class VeilView(context: Context) : View(context) {
        var progress = 0f
        var look = VeilLook()
        var palette = VeilPalette(0, 0)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            screenW = w
            screenH = h
            // The cover screen is about 475 dp across, the inner screen about 704 dp at its narrowest.
            inner = minOf(w, h) / density >= INNER_MIN_DP
            onInner(inner)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) onTouch()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            if (look.style.glass) return
            painter.draw(canvas, width.toFloat(), height.toFloat(), progress, look, palette, vertical())
        }
    }

    /**
     * One frosted pane: a dialog window (the public way to get a window with a background blur) that only moves.
     * Hidden panes stay added but invisible, unblurred and untouchable until the animation ends.
     */
    private inner class PaneWindow {
        private val paneView = PaneView(windowContext)
        private val dialog = Dialog(windowContext, android.R.style.Theme_Translucent_NoTitleBar)
        private var added = false
        private var shownX = Int.MIN_VALUE
        private var shownY = Int.MIN_VALUE
        private var shownW = -1
        private var shownH = -1
        private var shownBlur = -1
        private var visible = false

        init {
            dialog.setCancelable(false)
            dialog.setContentView(paneView)
            dialog.window?.apply {
                setType(LayoutParams.TYPE_APPLICATION_OVERLAY)
                setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
                setFormat(PixelFormat.TRANSLUCENT)
                setDimAmount(0f)
                clearFlags(LayoutParams.FLAG_DIM_BEHIND)
                addFlags(
                    LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or
                        LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        LayoutParams.FLAG_HARDWARE_ACCELERATED,
                )
                setWindowAnimations(0)
                setDecorFitsSystemWindows(false)
                attributes = attributes.apply {
                    gravity = Gravity.TOP or Gravity.START
                    title = "Foldate glass"
                    layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    fitInsetsTypes = 0
                    alpha = 0f
                    setCanPlayMoveAnimation(false)
                    SamsungWindowFlags.apply(this)
                }
            }
        }

        fun update(pane: GlassPane?, palette: VeilPalette) {
            val window = dialog.window ?: return
            if (pane == null) {
                if (visible) {
                    visible = false
                    window.setBackgroundBlurRadius(0)
                    shownBlur = 0
                    window.attributes = window.attributes.apply {
                        alpha = 0f
                        flags = flags or LayoutParams.FLAG_NOT_TOUCHABLE
                    }
                }
                return
            }
            val x = pane.left.roundToInt()
            val y = pane.top.roundToInt()
            val w = pane.width.roundToInt().coerceAtLeast(1)
            val h = pane.height.roundToInt().coerceAtLeast(1)
            if (!added || !visible || x != shownX || y != shownY || w != shownW || h != shownH) {
                window.attributes = window.attributes.apply {
                    this.x = x
                    this.y = y
                    width = w
                    height = h
                    alpha = 1f
                    flags = flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                }
                shownX = x; shownY = y; shownW = w; shownH = h
            }
            visible = true
            val blur = pane.blurPx.roundToInt()
            if (abs(blur - shownBlur) >= 1) {
                window.setBackgroundBlurRadius(blur)
                shownBlur = blur
            }
            paneView.pane = pane
            paneView.palette = palette
            paneView.invalidate()
            if (!added) {
                runCatching { dialog.show() }.onSuccess { added = true }
            }
        }

        fun remove() {
            if (added) runCatching { dialog.dismiss() }
            added = false
        }
    }

    @SuppressLint("ViewConstructor")
    private inner class PaneView(context: Context) : View(context) {
        var pane: GlassPane? = null
        var palette = VeilPalette(0, 0)

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) onTouch()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            val p = pane ?: return
            painter.drawPane(canvas, width.toFloat(), height.toFloat(), p, palette)
        }
    }

    companion object {
        const val INNER_MIN_DP = 600f
    }
}

/**
 * Keeps the screen at its current rotation while held: a 1 px invisible, untouchable overlay that asks for
 * [ActivityInfo.SCREEN_ORIENTATION_LOCKED]. Android lets windows above apps decide the display's orientation,
 * and "locked" is one of the requests it honours even on large screens. Removing the window lets the screen
 * rotate again, if the phone or app wants to.
 */
class RotationLock(context: Context) {
    private val windowContext: Context = context.createWindowContext(
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY),
        LayoutParams.TYPE_APPLICATION_OVERLAY,
        null,
    )
    private val wm = windowContext.getSystemService(WindowManager::class.java)
    private var view: View? = null

    private val lp = LayoutParams(
        1,
        1,
        LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = "Foldate rotation hold"
        screenOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        windowAnimations = 0
        alpha = 0f
    }

    val held get() = view != null

    fun hold() {
        if (view != null) return
        val v = View(windowContext)
        runCatching { wm.addView(v, lp) }.onSuccess { view = v }
    }

    fun release() {
        val v = view ?: return
        view = null
        runCatching { wm.removeViewImmediate(v) }
    }
}

/**
 * One UI hides app overlays during its own fold animation unless the window carries Samsung's
 * `SEM_EXTENSION_FLAG2_SKIP_ASYNC_ROTATION` flag (Blurp's notes; facts only). The API isn't public, so this
 * looks for it by reflection and reports what it found. Phase 0 question 0.9 checks whether it matters.
 */
object SamsungWindowFlags {
    fun apply(lp: LayoutParams): String = try {
        val cls = LayoutParams::class.java
        val field = cls.fields.firstOrNull { it.name == "SEM_EXTENSION_FLAG2_SKIP_ASYNC_ROTATION" }
            ?: return "Samsung overlay flag not found on this phone"
        val flag = field.getInt(null)
        val adder = cls.methods.firstOrNull {
            it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType)) &&
                it.name.contains("ExtensionFlags2", ignoreCase = true) && it.name.contains("add", ignoreCase = true)
        }
        if (adder != null) {
            adder.invoke(lp, flag)
            "Samsung overlay flag set with ${adder.name}"
        } else {
            val holder = cls.fields.firstOrNull { it.name.equals("semExtensionFlags2", ignoreCase = true) && it.type == Int::class.javaPrimitiveType }
            if (holder != null) {
                holder.setInt(lp, holder.getInt(lp) or flag)
                "Samsung overlay flag set on ${holder.name}"
            } else {
                "Samsung overlay flag exists but no way to set it was found"
            }
        }
    } catch (e: Throwable) {
        "Samsung overlay flag couldn't be set (${e.javaClass.simpleName})"
    }
}
