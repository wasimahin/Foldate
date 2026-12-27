// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.Shader
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import app.foldate.sound.SoundSource
import app.foldate.split.WallpaperWash
import app.foldate.ui.PictureBox
import app.foldate.widgets.PlacedWidget
import app.foldate.widgets.WidgetFeed
import kotlin.math.roundToInt
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * What the cover screen shows while both screens are lit ([BOTH_STATE]). The phone gives it no app and no wallpaper:
 * it's a second display, lit and black until something draws there. Foldate fills it with the chosen [CoverLook], in
 * step with the hinge. Only [CoverStyle.APP] shows anything of the app in use: one picture, handed in by the service
 * for this opening or fold and dropped with the window. Until it arrives, or without one, there's the glow.
 *
 * Must be used from one thread (the service's motion thread).
 */
class CoverScreen(
    context: Context,
    private val feed: WidgetFeed? = null,
    private val sound: SoundSource? = null,
    /** Debug probes only: draw on any second display, so the emulator can stand in for a second panel. */
    private val anyDisplay: Boolean = false,
) {
    private val app = context.applicationContext
    private val displays = app.getSystemService(DisplayManager::class.java)
    private var wm: WindowManager? = null
    private var view: CoverView? = null

    /** The app picture for the gesture under way, and whether it was taken on the inner screen, for a fold. */
    private var picture: Bitmap? = null
    private var pictureFolding = false

    val attached get() = view != null

    /** The display being drawn on, or -1. */
    var displayId = -1
        private set

    /** Adds the window. Returns what went wrong, or null. */
    fun attach(): String? {
        if (view != null) return null
        val display = find() ?: return "no second screen found"
        return try {
            val context = app.createDisplayContext(display)
                .createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            val manager = context.getSystemService(WindowManager::class.java)
            val v = CoverView(context, CoverPainter(WallpaperWash.of(app)), feed, sound)
            v.picture = picture
            v.pictureFolding = pictureFolding
            // Already here when the screen comes on: no fade.
            v.shown = if (picture == null) 0f else 1f
            manager.addView(v, layout())
            wm = manager
            view = v
            displayId = display.displayId
            null
        } catch (e: Exception) {
            "${e.javaClass.simpleName}: ${e.message}"
        }
    }

    /** [rest] is how far it has gone over to [always], what the user keeps there while the phone is open. */
    fun show(look: CoverLook, open: Float, light: Float, always: AlwaysLook = AlwaysLook(), rest: Float = 0f, widgets: List<PlacedWidget> = emptyList()) {
        val v = view ?: return
        v.rest(always, rest, light, widgets)
        val arriving = v.picture != null && v.shown < 1f
        if (!arriving && v.look == look && v.open == open && v.light == light) return
        v.look = look
        v.open = open
        v.light = light
        if (arriving) v.shown = (v.shown + PICTURE_IN).coerceAtMost(1f)
        v.refresh()
    }

    /** The app picture for this opening or fold. It's never kept past it: [dropPicture] or [detach] lets go of it. */
    fun picture(bitmap: Bitmap, folding: Boolean) {
        picture = bitmap
        pictureFolding = folding
        view?.let {
            it.picture = bitmap
            it.pictureFolding = folding
        }
    }

    fun dropPicture() {
        picture = null
        view?.picture = null
    }

    fun detach() {
        val v = view ?: return
        view = null
        picture = null
        v.picture = null
        v.stop()
        displayId = -1
        runCatching { wm?.removeViewImmediate(v) }
        wm = null
    }

    /** The phone's other panel. Never an external monitor, a cast or a virtual display. */
    private fun find(): Display? {
        val others = displays.displays.filter { it.displayId != Display.DEFAULT_DISPLAY }
        others.firstOrNull { typeOf(it) == TYPE_INTERNAL }?.let { return it }
        if (anyDisplay) return others.firstOrNull()
        // Android may leave a phone's own second panel out of the list; asking for it by number still works.
        return displays.getDisplay(SECOND_PANEL)?.takeIf { typeOf(it) == TYPE_INTERNAL }
    }

    @SuppressLint("DiscouragedPrivateApi", "PrivateApi", "BlockedPrivateApi")
    private fun typeOf(display: Display): Int = runCatching {
        HiddenApiBypass.addHiddenApiExemptions("Landroid/view/Display;->getType")
        Display::class.java.getMethod("getType").invoke(display) as Int
    }.getOrDefault(-1)

    private fun layout() = LayoutParams(
        LayoutParams.MATCH_PARENT,
        LayoutParams.MATCH_PARENT,
        LayoutParams.TYPE_APPLICATION_OVERLAY,
        // It takes touches: nothing is under it, and Android dims overlays that let touches through.
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS or LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.OPAQUE,
    ).apply {
        title = "Foldate cover screen"
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        windowAnimations = 0
        SamsungWindowFlags.apply(this)
    }

    /**
     * Three layers: the backdrop, the app picture (which the system blurs as it draws), and the light on top. Over them,
     * while the phone rests open, is the always-on cover screen.
     */
    @SuppressLint("ViewConstructor")
    private class CoverView(context: Context, private val painter: CoverPainter, feed: WidgetFeed?, sound: SoundSource?) : FrameLayout(context) {
        var look = CoverLook()
        var open = 0f
        var light = 0f
        var picture: Bitmap? = null
        var pictureFolding = false

        /** The picture fades in over the backdrop when it arrives after the window. */
        var shown = 0f
        private var blurred = -1

        private val back = Layer { c, w, h -> if (picture == null || shown < 1f) painter.drawBack(c, w, h, look, open) }
        private val app = Layer { c, w, h -> picture?.let { painter.drawPicture(c, w, h, look, open, it, shown) } }
        private val front = Layer { c, w, h -> painter.drawFront(c, w, h, look, open, light) }

        private val kept = AlwaysView(context, PictureBox(context, ALWAYS_PICTURES), feed, sound).apply { visibility = GONE }

        init {
            for (l in listOf(back, app, front, kept)) addView(l, FrameLayout.LayoutParams(MATCH, MATCH))
        }

        fun rest(look: AlwaysLook, rest: Float, light: Float, widgets: List<PlacedWidget>) {
            val on = rest > 0.004f
            if (on) {
                kept.look = look
                kept.widgets = widgets
                kept.alpha = (rest * light).coerceIn(0f, 1f)
            }
            if (on != (kept.visibility == VISIBLE)) kept.visibility = if (on) VISIBLE else GONE
            kept.run(on)
        }

        fun stop() = kept.run(false)

        fun refresh() {
            if (picture != null && width > 0) {
                val px = CoverPainter.blurPx(look, open, pictureFolding, width.toFloat(), height.toFloat()).roundToInt()
                if (px != blurred) {
                    blurred = px
                    app.setRenderEffect(if (px < 1) null else RenderEffect.createBlurEffect(px.toFloat(), px.toFloat(), Shader.TileMode.CLAMP))
                }
            }
            back.invalidate()
            app.invalidate()
            front.invalidate()
        }

        // Nothing here to press: a hand holding the phone rests on this screen.
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent) = true

        private inner class Layer(private val paint: (Canvas, Float, Float) -> Unit) : View(context) {
            override fun onDraw(canvas: Canvas) = paint(canvas, width.toFloat(), height.toFloat())
        }
    }

    companion object {
        /** Where the always-on cover screen's pictures are kept ([PictureBox]). */
        const val ALWAYS_PICTURES = "cover"

        /** `Display.TYPE_INTERNAL`. */
        private const val TYPE_INTERNAL = 1

        /** The panel that isn't the main screen, on the Fold 8. */
        private const val SECOND_PANEL = 1

        /** How much of the picture's fade-in happens each frame: about 0.1 s in all. */
        private const val PICTURE_IN = 0.14f
        private const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT
    }
}
