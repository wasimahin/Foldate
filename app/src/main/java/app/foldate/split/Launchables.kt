// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An app you can open: what Side Home shows. */
data class Launchable(val pkg: String, val label: String, val component: ComponentName)

/**
 * The apps on the home screen's app list, kept in memory once loaded (Side Home opens many times a day and must be
 * instant). Foldate itself is left out.
 */
class Launchables(private val context: Context) {
    @Volatile private var cached: List<Launchable>? = null

    val ready: List<Launchable>? get() = cached

    suspend fun all(): List<Launchable> = cached ?: withContext(Dispatchers.Default) { load().also { cached = it } }

    /** After an app is installed or removed. */
    fun invalidate() {
        cached = null
    }

    private fun load(): List<Launchable> {
        val la = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        return la.getActivityList(null, Process.myUserHandle())
            .filter { it.applicationInfo.packageName != context.packageName }
            .map { Launchable(it.applicationInfo.packageName, it.label.toString().trim(), it.componentName) }
            .distinctBy { it.pkg }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    companion object {
        /** Opens [app] as a new task; started from inside one half of a split, it opens in that half. */
        fun intent(app: Launchable): Intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

        /**
         * Apps matching [query], best first: names that start with it, then names with a word that starts with it,
         * then names that contain it anywhere.
         */
        fun search(apps: List<Launchable>, query: String): List<Launchable> {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return apps
            fun rank(a: Launchable): Int {
                val l = a.label.lowercase()
                return when {
                    l.startsWith(q) -> 0
                    l.split(' ', '-', '.', '_').any { it.startsWith(q) } -> 1
                    l.contains(q) -> 2
                    a.pkg.lowercase().contains(q) -> 3
                    else -> -1
                }
            }
            return apps.map { it to rank(it) }.filter { it.second >= 0 }.sortedBy { it.second }.map { it.first }
        }
    }
}
