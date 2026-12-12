// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.View
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * One UI's own blur. One UI turns Android's blur between apps off (`ro.surface_flinger.supports_background_blur`
 * is 0, so [android.view.WindowManager.isCrossWindowBlurEnabled] is false), and blurs its own panels through
 * Samsung's `SemBlurInfo` instead: a view given one with `View.semSetBlurInfo` in window mode blurs what's behind
 * its window, within the view's bounds and corner radius. It isn't part of Android's SDK, so it's reached by
 * reflection, and anything missing leaves [available] false. Apps that use it on One UI 8 and 9:
 * OneUILiquidGlass (an LSPosed module) and OneGlassBoard (Gboard patches). Facts only, no code taken.
 */
object SemBlur {
    private class Api(
        val builder: () -> Any,
        val setRadius: Method,
        val setColor: Method?,
        val setCorner: Method?,
        val build: Method,
        val apply: Method,
    )

    private var api: Api? = null

    /** What this phone offers, for the Lab and bug reports. */
    var report: String = ""
        private set

    init {
        load()
    }

    val available get() = api != null

    /** Whether to use it now: off in power saving and with "Reduce transparency and blur", as One UI's own is. */
    fun enabled(context: Context): Boolean {
        if (api == null) return false
        if (context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true) return false
        val r = context.contentResolver
        val reduce = listOf(
            { Settings.System.getInt(r, REDUCE_TRANSPARENCY, 0) },
            { Settings.Secure.getInt(r, REDUCE_TRANSPARENCY, 0) },
            { Settings.Global.getInt(r, REDUCE_TRANSPARENCY, 0) },
        ).any { runCatching(it).getOrDefault(0) != 0 }
        return !reduce
    }

    /** Blurs behind [view]'s bounds by [radius] pixels with rounded corners of [corner] pixels. */
    fun apply(view: View, radius: Int, corner: Float): Boolean {
        val a = api ?: return false
        return try {
            val b = a.builder()
            a.setRadius.invoke(b, radius)
            a.setColor?.invoke(b, Color.TRANSPARENT)
            if (corner > 0f) a.setCorner?.invoke(b, corner)
            a.apply.invoke(view, a.build.invoke(b))
            true
        } catch (t: Throwable) {
            Log.w(TAG, "semSetBlurInfo failed", t)
            false
        }
    }

    fun clear(view: View) {
        val a = api ?: return
        runCatching { a.apply.invoke(view, null) }
    }

    private val radiusSetters = HashMap<Class<*>, Method?>()

    /**
     * Changes the radius of the blur [apply] put on [view] without building a new one, if the drawable it
     * installed takes a radius (Android's `BackgroundBlurDrawable` does). False if it can't.
     */
    fun setRadius(view: View, radius: Int): Boolean {
        val d = view.background ?: return false
        val m = radiusSetters.getOrPut(d.javaClass) {
            runCatching {
                exempt(d.javaClass)
                d.javaClass.getMethod("setBlurRadius", Int::class.javaPrimitiveType)
            }.getOrNull()
        } ?: return false
        return runCatching { m.invoke(d, radius) }.isSuccess
    }

    /**
     * A blur drawable made by One UI, taken off [holder] so it can be drawn anywhere in the window, like
     * [SyncedBlur]'s own. Null if One UI doesn't make one this way.
     */
    fun take(holder: View): Drawable? {
        if (!apply(holder, 1, 0f)) return null
        val d = holder.background ?: return null
        holder.background = null
        // Taking it off the view hid it, which takes it off the window's list of blurs; it's shown again when drawn.
        d.setVisible(true, false)
        return d
    }

    fun exempt(cls: Class<*>) {
        runCatching { HiddenApiBypass.addHiddenApiExemptions("L" + cls.name.replace('.', '/') + ";") }
    }

    private fun load() {
        try {
            runCatching {
                HiddenApiBypass.addHiddenApiExemptions("Landroid/view/SemBlurInfo", "Landroid/view/View;->semSetBlurInfo")
            }
            val info = Class.forName("android.view.SemBlurInfo")
            val builder = Class.forName("android.view.SemBlurInfo\$Builder")
            val int = Int::class.javaPrimitiveType
            val float = Float::class.javaPrimitiveType
            val modes = info.fields
                .filter { Modifier.isStatic(it.modifiers) && it.type == int && it.name.startsWith("BLUR_MODE") }
                .joinToString { "${it.name}=${it.getInt(null)}" }
            val window = info.getField("BLUR_MODE_WINDOW").getInt(null)
            val withMode = runCatching { builder.getConstructor(int) }.getOrNull()
            val make: () -> Any = if (withMode != null) {
                { withMode.newInstance(window) }
            } else {
                val plain = builder.getConstructor()
                val setMode = builder.getMethod("setBlurMode", int)
                ({ plain.newInstance().also { setMode.invoke(it, window) } })
            }
            val setRadius = runCatching { builder.getMethod("setRadius", int) }.getOrNull()
                ?: builder.getMethod("setBlurRadius", int)
            val setColor = runCatching { builder.getMethod("setBackgroundColor", int) }.getOrNull()
            val setCorner = runCatching { builder.getMethod("setBackgroundCornerRadius", float) }.getOrNull()
            val build = builder.getMethod("build")
            val apply = View::class.java.getMethod("semSetBlurInfo", info)
            val setters = builder.methods
                .filter { it.declaringClass == builder }
                .map { m -> "${m.name}(${m.parameterTypes.joinToString { it.simpleName }})" }
                .distinct().sorted()
            api = Api(make, setRadius, setColor, setCorner, build, apply)
            report = "found. $modes. Builder(${if (withMode != null) "mode" else ""}). Setters: ${setters.joinToString()}"
        } catch (t: Throwable) {
            api = null
            report = "not found (${t.javaClass.simpleName}: ${t.message})"
        }
        Log.i(TAG, "One UI blur: $report")
    }

    private const val REDUCE_TRANSPARENCY = "accessibility_reduce_transparency"
    const val TAG = "FoldateBlur"
}
