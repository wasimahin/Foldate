// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.RoundedCorner
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import androidx.core.graphics.drawable.toDrawable
import java.lang.reflect.Method
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * The live animation's windows, all app overlays on the main display:
 * - A full-screen window that draws the painted styles. It also tells which screen it's on (from its size) and
 *   catches touches. It's added (invisible) when a gesture starts, so it's ready the moment One UI moves the main
 *   display to the other panel, and removed as soon as the animation ends.
 * - Liquid glass (and Focus) blur the screen behind them in that same window. The blur follows the animation's
 *   cover, cut into rounded rectangles ([RevealGeometry.blur]), so any animation can be glass. Where Android's
 *   blur between apps is on, each rectangle is a blur region drawn with the frame ([SyncedBlur]), the way
 *   Android's own panels blur. One UI turns that off and blurs its own panels its own way ([SemBlur]), so there
 *   each rectangle is a view given One UI's blur, moved with the frame ([BlurLayer]). A phone with neither (or
 *   with blur turned off) gets the glass without blur, tinted more strongly. See [BlurRoute].
 *
 * Android caps an untouchable overlay from another app at 80% opacity (so touches can pass through it), which
 * would let the app show through the cover. So while it's visible the animation takes touches, and any touch
 * clears it at once; while it's invisible it's untouchable, so the screen works normally.
 * Must be used from one thread (the service's motion thread).
 */
class VeilOverlay(
    context: Context,
    private val crease: Crease,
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
    private var root: FrameLayout? = null
    private var view: VeilView? = null
    private var layer: BlurLayer? = null
    private var holder: View? = null

    /** The Lab's blur test sets this to try one way of blurring; null picks the best this phone offers. */
    var forcedRoute: BlurRoute? = null

    /** The way of blurring asked for in this window (null until glass first needs it), and the one in use. */
    private var tried: BlurRoute? = null
    private var route = BlurRoute.NONE

    /** Blur regions drawn in the window, for [BlurRoute.ANDROID] and [BlurRoute.ONE_UI_DRAWN]. */
    private var synced: SyncedBlur? = null

    /** How glass blurs, for the status screen and the Lab. */
    var blurRoute: String = "not tried yet"
        private set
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

    val attached get() = root != null

    /** Can this phone blur other apps' windows right now? Off in battery saver and with "reduce blur". */
    val blurWorks: Boolean get() = runCatching { wm.isCrossWindowBlurEnabled }.getOrDefault(false)

    /** Will glass be blurred, one way or another? */
    val canBlur: Boolean get() = blurWorks || SemBlur.enabled(windowContext)

    fun attach() {
        if (root != null) return
        val v = VeilView(windowContext)
        val l = BlurLayer(windowContext)
        val h = View(windowContext)
        val full = FrameLayout.LayoutParams.MATCH_PARENT
        val r = FrameLayout(windowContext).apply {
            addView(l, FrameLayout.LayoutParams(full, full))
            addView(h, FrameLayout.LayoutParams(1, 1))
            addView(v, FrameLayout.LayoutParams(full, full))
        }
        try {
            lp.alpha = 0f
            lp.flags = lp.flags or LayoutParams.FLAG_NOT_TOUCHABLE
            wm.addView(r, lp)
            root = r
            view = v
            layer = l
            holder = h
        } catch (e: Exception) {
            throw IllegalStateException("Couldn't add the overlay: ${e.message}", e)
        }
    }

    fun detach() {
        val r = root ?: return
        root = null
        view = null
        layer = null
        holder = null
        // The blurs belong to this window; the next one makes its own.
        synced = null
        tried = null
        route = BlurRoute.NONE
        runCatching { wm.removeViewImmediate(r) }
    }

    fun show(frame: VeilFrame, palette: VeilPalette) {
        val r = root ?: return
        val v = view ?: return
        setVisible(r, lp, frame.visible)
        val look = frame.look
        v.progress = frame.progress
        v.speed = frame.speed
        v.dim = frame.dim
        v.look = look
        v.palette = palette
        v.screenRadius = v.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f
        v.vertical = vertical()
        val g = if (frame.visible && screenW > 0) {
            Reveal.geometry(
                look, screenW.toFloat(), screenH.toFloat(), frame.progress, v.vertical, frame.speed, density, v.screenRadius,
            )
        } else {
            null
        }
        v.geometry = g
        v.blurOn = g != null && Reveal.blurs(look) && setUpBlur()
        // Before the frame is drawn: the system reads the regions' radii and corners then.
        val w = screenW.toFloat()
        val h = screenH.toFloat()
        if (g != null && v.blurOn) {
            val radiusOf: (BlurRegion) -> Float = { Reveal.blurPx(look, g, it, w, h) }
            if (route == BlurRoute.ONE_UI) layer?.update(g.blur, w, h, radiusOf) else synced?.update(g.blur, radiusOf)
        } else {
            synced?.update(emptyList()) { 0f }
            layer?.clear()
        }
        v.invalidate()
    }

    /** Sets up the way glass blurs, the first time glass needs it in this window. False if there's none. */
    private fun setUpBlur(): Boolean {
        val r = root ?: return false
        if (!r.isAttachedToWindow) return false
        val forced = forcedRoute
        if (tried == null || (forced != null && forced != tried)) {
            val want = forced ?: when {
                blurWorks -> BlurRoute.ANDROID
                SemBlur.enabled(windowContext) -> BlurRoute.ONE_UI
                else -> BlurRoute.NONE
            }
            tried = want
            synced?.update(emptyList()) { 0f }
            synced = null
            layer?.clear()
            route = when (want) {
                BlurRoute.ANDROID -> if (SyncedBlur.create(r)?.also { synced = it } != null) want else BlurRoute.NONE
                BlurRoute.ONE_UI_DRAWN ->
                    if (holder?.let { SyncedBlur.oneUi(it) }?.also { synced = it } != null) want else BlurRoute.NONE
                BlurRoute.ONE_UI -> if (SemBlur.available) want else BlurRoute.NONE
                BlurRoute.NONE -> BlurRoute.NONE
            }
            blurRoute = route.label +
                (synced?.let { ", ${it.kind}" } ?: "") +
                (if (route != want) " (${want.label}: not available)" else "")
            Log.i("FoldateMotion", "glass blur: $blurRoute")
        }
        return route != BlurRoute.NONE
    }

    /**
     * Which way the crease runs on this screen just now. The cover screen has none: there it's the edge the hinge is
     * on, one of its long ones.
     */
    private fun vertical() =
        if (inner) crease.screen.value.creaseUpright(windowContext.display.rotation) else screenH > screenW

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
        var geometry: RevealGeometry? = null
        var blurOn = false
        var speed = 0f
        var vertical = true
        var dim = 0f
        var screenRadius = 0f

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
            val w = width.toFloat()
            val h = height.toFloat()
            val g = geometry
            if (g != null && blurOn) synced?.draw(canvas)
            painter.draw(canvas, w, h, progress, look, palette, vertical, speed, g, blurOn, screenRadius)
            if (dim > 0f) canvas.drawColor(Color.argb((dim * 255).roundToInt().coerceIn(0, 255), 0, 0, 0))
        }
    }

    companion object {
        const val INNER_MIN_DP = 600f
    }
}

/** The ways glass can blur what's behind it, best first. */
enum class BlurRoute(val label: String) {
    ANDROID("Android's blur, in step with each frame"),
    ONE_UI("One UI's blur"),
    ONE_UI_DRAWN("One UI's blur, drawn with each frame"),
    NONE("none, so glass is tinted instead"),
}

/**
 * One UI's blur under the glass: one view per blur region, each given One UI's blur ([SemBlur]) and laid out at its
 * region every frame. The views move in the same pass that draws the glass above them, so the blur keeps up.
 * One UI's blur takes a single corner radius; regions with mixed corners only have them where they meet the
 * screen's own rounded corners, which hide them anyway, so those count as square.
 */
private class BlurLayer(context: Context) : ViewGroup(context) {
    private class Box(context: Context) : View(context) {
        val at = Rect()
        var radius = -1
        var corner = -1f
    }

    private val boxes = ArrayList<Box>()

    fun update(regions: List<BlurRegion>, w: Float, h: Float, radiusOf: (BlurRegion) -> Float) {
        var i = 0
        for (region in regions) {
            val px = radiusOf(region).roundToInt()
            if (px < 1) continue
            val r = region.rect
            val b = box(i)
            b.at.set(
                max(r.l, 0f).roundToInt(), max(r.t, 0f).roundToInt(),
                min(r.r, w).roundToInt(), min(r.b, h).roundToInt(),
            )
            if (b.at.isEmpty) continue
            val corner = if (r.tl == r.tr && r.tr == r.br && r.br == r.bl) r.tl else 0f
            when {
                b.radius < 0 || b.corner != corner -> if (SemBlur.apply(b, px, corner)) {
                    b.radius = px
                    b.corner = corner
                }
                b.radius != px -> when {
                    SemBlur.setRadius(b, px) -> b.radius = px
                    // A new blur each frame is costly, so a small change in strength waits.
                    abs(px - b.radius) * 8 >= b.radius && SemBlur.apply(b, px, corner) -> b.radius = px
                }
            }
            if (b.visibility != VISIBLE) b.visibility = VISIBLE
            i++
        }
        for (k in i until boxes.size) if (boxes[k].visibility != INVISIBLE) boxes[k].visibility = INVISIBLE
        requestLayout()
    }

    fun clear() {
        for (b in boxes) if (b.visibility != INVISIBLE) b.visibility = INVISIBLE
    }

    private fun box(i: Int): Box {
        while (boxes.size <= i) {
            val b = Box(context)
            b.visibility = INVISIBLE
            boxes += b
            addView(b)
        }
        return boxes[i]
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        for (b in boxes) {
            b.measure(
                MeasureSpec.makeMeasureSpec(b.at.width(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(b.at.height(), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (box in boxes) box.layout(box.at.left, box.at.top, box.at.right, box.at.bottom)
    }
}

/**
 * Blur regions inside one window, applied by the system in the same frame as the drawing around them. Android's
 * own public window blur ([android.view.Window.setBackgroundBlurRadius]) is built on the same hidden
 * `BackgroundBlurDrawable`, which a window's `ViewRootImpl` hands out; SystemUI uses it for panels that move.
 * Each region is a drawable: drawing it at a rounded rectangle blurs what's behind the window there, for that
 * frame. Regions with the same radius share one blur pass, so many regions cost little more than one.
 *
 * The system collects each region's radius and corners just before the frame is drawn (its positions come from
 * the drawing itself), so [update] must run before the frame, and [draw] from the view's `onDraw`. Regions not
 * needed this frame get radius 0, which takes them off the system's list.
 */
class SyncedBlur private constructor(
    private val make: () -> Drawable?,
    private val setRadius: Method,
    private val setCorners: Method?,
    private val setCorner: Method?,
    first: Drawable,
) {
    /** The kind of drawable the system made, for the Lab. */
    val kind: String = first.javaClass.simpleName
    private val drawables = arrayListOf(first)
    private val radius = arrayListOf(-1)
    private val corners = arrayListOf(floatArrayOf(-1f, -1f, -1f, -1f))
    private var used = 0

    /** Sets this frame's [regions], each blurred by [radiusOf] pixels. Call before the frame is drawn. */
    fun update(regions: List<BlurRegion>, radiusOf: (BlurRegion) -> Float) {
        var i = 0
        for (region in regions) {
            val px = radiusOf(region).roundToInt()
            if (px < 1) continue
            val d = drawable(i) ?: break
            if (radius[i] != px) {
                runCatching { setRadius.invoke(d, px) }
                radius[i] = px
            }
            val r = region.rect
            val c = corners[i]
            if (c[0] != r.tl || c[1] != r.tr || c[2] != r.br || c[3] != r.bl) {
                // The hidden API takes them top left, top right, bottom left, bottom right.
                runCatching {
                    if (setCorners != null) setCorners.invoke(d, r.tl, r.tr, r.bl, r.br)
                    else setCorner?.invoke(d, maxOf(r.tl, r.tr, r.br, r.bl))
                }
                c[0] = r.tl; c[1] = r.tr; c[2] = r.br; c[3] = r.bl
            }
            d.setBounds(r.l.roundToInt(), r.t.roundToInt(), r.r.roundToInt(), r.b.roundToInt())
            i++
        }
        for (k in i until drawables.size) {
            if (radius[k] != 0) {
                runCatching { setRadius.invoke(drawables[k], 0) }
                radius[k] = 0
            }
        }
        used = i
    }

    /** Draws the regions [update] set, from the view's `onDraw`. */
    fun draw(canvas: Canvas) {
        for (k in 0 until used) drawables[k].draw(canvas)
    }

    private fun drawable(i: Int): Drawable? {
        while (drawables.size <= i) {
            val d = runCatching { make() }.getOrNull() ?: return null
            drawables += d
            radius += -1
            corners += floatArrayOf(-1f, -1f, -1f, -1f)
        }
        return drawables[i]
    }

    companion object {
        @SuppressLint("BlockedPrivateApi", "DiscouragedPrivateApi", "PrivateApi")
        fun create(view: View): SyncedBlur? = try {
            HiddenApiBypass.addHiddenApiExemptions(
                "Landroid/view/View;->getViewRootImpl",
                "Landroid/view/ViewRootImpl;->createBackgroundBlurDrawable",
                "Lcom/android/internal/graphics/drawable/BackgroundBlurDrawable;",
            )
            val root = View::class.java.getMethod("getViewRootImpl").invoke(view)
                ?: error("not attached")
            val make = root.javaClass.getMethod("createBackgroundBlurDrawable")
            from { make.invoke(root) as Drawable }
        } catch (_: Throwable) {
            null
        }

        /** The same, with blur drawables One UI makes, taken off [holder] ([SemBlur.take]). */
        fun oneUi(holder: View): SyncedBlur? = from { SemBlur.take(holder) }

        private fun from(make: () -> Drawable?): SyncedBlur? = try {
            val first = make() ?: error("no drawable")
            val cls = first.javaClass
            SemBlur.exempt(cls)
            val f = Float::class.javaPrimitiveType
            val setRadius = cls.getMethod("setBlurRadius", Int::class.javaPrimitiveType)
            val setCorners = runCatching { cls.getMethod("setCornerRadius", f, f, f, f) }.getOrNull()
            val setCorner = runCatching { cls.getMethod("setCornerRadius", f) }.getOrNull()
            // A new region starts with the system's default radius; off until it's needed.
            setRadius.invoke(first, 0)
            SyncedBlur(make, setRadius, setCorners, setCorner, first)
        } catch (t: Throwable) {
            Log.i(SemBlur.TAG, "blur drawables: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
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
