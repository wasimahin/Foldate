// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.device

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.Surface
import androidx.core.content.edit
import kotlin.math.min

data class DeviceProfile(
    val family: ModelFamily,
    val manufacturer: String,
    val model: String,
    val isFoldable: Boolean,
    val innerShape: InnerShape,
    val onInnerScreen: Boolean,
    val osSdk: Int,
    /** Width of Foldate's own window, which is half the screen or less in split view. */
    val windowWidthDp: Int,
) {
    val isSupported: Boolean get() = family != ModelFamily.OTHER

    val title: String
        get() = when {
            isSupported -> family.displayName
            isFoldable -> "Foldable ($model)"
            else -> "$manufacturer $model"
        }
}

/**
 * Works out which phone this is and what shape its inner screen has.
 * The shape is learned the first time the app runs on a large screen and persisted, so
 * predictions still work while the phone is folded.
 */
class DeviceDetector(context: Context) {
    private val prefs = context.getSharedPreferences("device", Context.MODE_PRIVATE)
    private val isFoldable =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)

    fun detect(activity: Activity): DeviceProfile {
        val bounds = activity.windowManager.maximumWindowMetrics.bounds
        val density = activity.resources.displayMetrics.density
        val smallestDp = min(bounds.width(), bounds.height()) / density
        // 600dp is Android's large-screen line. Also true on tablet emulators, which is handy for testing.
        val onLargeScreen = smallestDp >= LARGE_SCREEN_DP

        if (onLargeScreen) {
            val rotation = activity.display?.rotation ?: Surface.ROTATION_0
            val sideways = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
            val naturalWidth = if (sideways) bounds.height() else bounds.width()
            val naturalHeight = if (sideways) bounds.width() else bounds.height()
            val shape = if (naturalWidth > naturalHeight) InnerShape.WIDE else InnerShape.TALL
            prefs.edit { putString(KEY_SHAPE, shape.name) }
        }

        val family = KnownModels.familyFor(Build.MODEL) ?: ModelFamily.OTHER
        val stored = prefs.getString(KEY_SHAPE, null)
            ?.let { runCatching { InnerShape.valueOf(it) }.getOrNull() }

        return DeviceProfile(
            family = family,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            isFoldable = isFoldable,
            innerShape = stored ?: KnownModels.defaultShape(family),
            onInnerScreen = onLargeScreen,
            osSdk = Build.VERSION.SDK_INT,
            windowWidthDp = (activity.windowManager.currentWindowMetrics.bounds.width() / density).toInt(),
        )
    }

    private companion object {
        const val KEY_SHAPE = "inner_shape"
        const val LARGE_SCREEN_DP = 600f
    }
}
