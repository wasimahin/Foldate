// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** An app you can open: what Side Home shows. */
data class Launchable(val pkg: String, val label: String, val component: ComponentName)

/**
 * The apps on the home screen's app list, kept in memory once loaded (Side Home opens many times a day and must be
 * instant) and loaded again when an app is installed, updated or removed. Foldate itself is left out.
 */
class Launchables(private val context: Context, private val onChanged: (pkg: String) -> Unit = {}) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val loading = Mutex()
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val _apps = MutableStateFlow<List<Launchable>?>(null)

    /** Null until something has asked for the list with [all]. */
    val apps: StateFlow<List<Launchable>?> = _apps.asStateFlow()

    suspend fun all(): List<Launchable> = _apps.value ?: withContext(Dispatchers.Default) {
        loading.withLock {
            _apps.value ?: run {
                // Listening first, so a change during the first load isn't missed.
                watch()
                load().also { _apps.value = it }
            }
        }
    }

    private var watching = false

    private fun watch() {
        if (watching) return
        watching = true
        val la = context.getSystemService(LauncherApps::class.java) ?: return
        la.registerCallback(callback, Handler(Looper.getMainLooper()))
        scope.launch {
            for (change in changes) {
                // An update, or a batch of them, sends several of these at once.
                delay(CHANGE_SETTLE_MS)
                loading.withLock { _apps.value = load() }
            }
        }
    }

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName)
        override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
        override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName)
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            packageNames.forEach(::changed)
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            packageNames.forEach(::changed)
    }

    private fun changed(pkg: String) {
        onChanged(pkg)
        changes.trySend(Unit)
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
        private const val CHANGE_SETTLE_MS = 300L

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

/** The app list for a screen: loaded if it isn't yet, and kept current while the screen is up. */
@Composable
internal fun Launchables.current(): List<Launchable>? {
    LaunchedEffect(this) { all() }
    return apps.collectAsStateWithLifecycle().value
}
