// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.fit

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ScannedApp(
    val facts: AppFacts,
    val versionName: String?,
    val isSystem: Boolean,
)

/** Reads launchable apps and the facts FitRules needs. Uses only public APIs. */
class AppScanner(private val context: Context) {

    suspend fun scan(): List<ScannedApp> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0L))
            .asSequence()
            .filter { it.activityInfo.packageName != context.packageName }
            .distinctBy { it.activityInfo.packageName }
            .mapNotNull { runCatching { read(pm, it) }.getOrNull() }
            .sortedBy { it.facts.label.lowercase() }
            .toList()
    }

    private fun read(pm: PackageManager, ri: ResolveInfo): ScannedApp {
        val activity = ri.activityInfo
        val appInfo = activity.applicationInfo
        val pkg = activity.packageName
        val component = ComponentName(pkg, activity.name)

        val facts = AppFacts(
            packageName = pkg,
            label = ri.loadLabel(pm).toString(),
            targetSdk = appInfo.targetSdkVersion,
            isGame = appInfo.category == ApplicationInfo.CATEGORY_GAME,
            optedOutOfResizing = pm.booleanProperty(PROP_ALLOW_RESTRICTED_RESIZABILITY, pkg, component) ?: false,
            userOverrideAllowed = pm.booleanProperty(PROP_ALLOW_USER_ASPECT_RATIO_OVERRIDE, pkg, component) ?: true,
            orientationLock = orientationLockOf(activity.screenOrientation),
        )
        val versionName = runCatching {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L)).versionName
        }.getOrNull()
        return ScannedApp(facts, versionName, (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
    }

    companion object {
        const val PROP_ALLOW_RESTRICTED_RESIZABILITY =
            "android.window.PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY"
        const val PROP_ALLOW_USER_ASPECT_RATIO_OVERRIDE =
            "android.window.PROPERTY_COMPAT_ALLOW_USER_ASPECT_RATIO_OVERRIDE"

        fun orientationLockOf(orientation: Int): OrientationLock = when (orientation) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT,
            ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT -> OrientationLock.PORTRAIT

            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE -> OrientationLock.LANDSCAPE

            else -> OrientationLock.NONE
        }
    }
}

/** Reads a boolean manifest property, activity level first, then app level. null if not declared. */
private fun PackageManager.booleanProperty(name: String, pkg: String, component: ComponentName): Boolean? {
    fun attempt(block: () -> PackageManager.Property): Boolean? = try {
        val p = block()
        if (p.isBoolean) p.boolean else null
    } catch (_: Exception) {
        null
    }
    return attempt { getProperty(name, component) } ?: attempt { getProperty(name, pkg) }
}

/** App icons as bitmaps, per package and size, capped by memory rather than count. */
class IconCache(private val context: Context) {
    private val cache = object : LruCache<String, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    suspend fun load(pkg: String, sizePx: Int): ImageBitmap? {
        val key = "$pkg@$sizePx"
        cache.get(key)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(pkg).toBitmap(sizePx, sizePx).asImageBitmap()
            }.getOrNull()
        }
        if (bitmap != null) cache.put(key, bitmap)
        return bitmap
    }

    private companion object {
        const val MAX_BYTES = 24 * 1024 * 1024
    }
}
