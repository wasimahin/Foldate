// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.net.toUri
import app.foldate.BuildConfig
import app.foldate.MainActivity
import app.foldate.R
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Update settings, kept on the phone. */
data class UpdatePrefs(val autoCheck: Boolean = true, val beta: Boolean = true, val skipped: String = "")

/** What the update prompt shows. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val message: String) : UpdateState

    /** A newer version is out. [ask] brings up the prompt; without it, the dot on About and its Update button remain. */
    data class Available(val release: Release, val ask: Boolean = true) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data class NeedsInstallPermission(val release: Release, val file: File) : UpdateState
    data class Installing(val release: Release) : UpdateState

    /** [release] is the update it was about, if there was one, to try again. */
    data class Failed(val message: String, val release: Release? = null) : UpdateState
}

/** The update this state is about, if any. */
internal val UpdateState.release: Release?
    get() = when (this) {
        is UpdateState.Available -> release
        is UpdateState.Downloading -> release
        is UpdateState.NeedsInstallPermission -> release
        is UpdateState.Installing -> release
        is UpdateState.Failed -> release
        UpdateState.Idle, UpdateState.Checking, is UpdateState.UpToDate -> null
    }

/**
 * Self-updates from this project's GitHub releases. The only network access Foldate has: it asks
 * api.github.com for the release list, then downloads the APK from GitHub. Installs go through Android's own
 * installer, which checks that the update is signed with the same key as the installed app.
 */
class Updater(private val context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** Checks and downloads belong to the app, not to a screen, so leaving Foldate mid-way doesn't cut one short. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val checking = Mutex()

    /** When a check last got an answer while Foldate has been running. Starting afresh always looks again. */
    @Volatile
    private var answered = 0L

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _settings = MutableStateFlow(loadPrefs())
    val settings: StateFlow<UpdatePrefs> = _settings.asStateFlow()

    val installed: String = BuildConfig.VERSION_NAME
    val enabled: Boolean = !BuildConfig.BRIDGE && BuildConfig.UPDATE_REPO.isNotEmpty()

    fun setPrefs(change: (UpdatePrefs) -> UpdatePrefs) {
        val next = change(_settings.value)
        _settings.value = next
        prefs.edit {
            putBoolean("auto", next.autoCheck)
            putBoolean("beta", next.beta)
            putString("skip", next.skipped)
        }
        keepWatch()
    }

    /** Has Android look for updates in the background, if that's wanted. */
    fun keepWatch() {
        scope.launch { UpdateJob.keep(context, enabled && _settings.value.autoCheck) }
    }

    private fun loadPrefs() = UpdatePrefs(
        autoCheck = prefs.getBoolean("auto", true),
        beta = prefs.getBoolean("beta", true),
        skipped = prefs.getString("skip", "").orEmpty(),
    )

    /**
     * On opening Foldate or coming back to it. The animation keeps Foldate running for days, so looking only when it
     * starts would mean hardly ever.
     */
    fun checkOnOpen() {
        // A failure on screen is there to be read.
        if (!enabled || !_settings.value.autoCheck || busy() || _state.value is UpdateState.Failed) return
        if (!UpdateTiming.due(System.currentTimeMillis(), answered, UpdateTiming.OPEN_GAP_MS)) return
        scope.launch { check(manual = false) }
    }

    /** "Check now" in About. */
    fun checkNow() {
        scope.launch { check(manual = true) }
    }

    /** In the middle of an update: a check would take away what's on screen. */
    private fun busy() = when (_state.value) {
        is UpdateState.Downloading, is UpdateState.NeedsInstallPermission, is UpdateState.Installing -> true
        else -> false
    }

    private suspend fun check(manual: Boolean) = checking.withLock {
        if (!enabled || busy()) return@withLock
        val before = _state.value
        // An update that's already showing stays put while a check runs behind it.
        val showing = before is UpdateState.Available
        if (!showing) _state.value = UpdateState.Checking
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val json = get("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases?per_page=20")
                Releases.pickUpdate(json, installed, _settings.value.beta)
            }
        }
        val now = System.currentTimeMillis()
        if (result.isSuccess) {
            answered = now
            prefs.edit { putLong("last", now) }
        }
        // Something was tapped meanwhile (Update, say): that goes first.
        if (_state.value != if (showing) before else UpdateState.Checking) return@withLock
        _state.value = result.fold(
            onSuccess = { r ->
                when {
                    r == null -> if (manual) UpdateState.UpToDate("Foldate $installed is the newest version.") else UpdateState.Idle
                    manual -> UpdateState.Available(r)
                    r.version == _settings.value.skipped -> UpdateState.Idle
                    else -> UpdateState.Available(r, ask = asks(r, now) || before.asksAbout(r))
                }
            },
            onFailure = {
                when {
                    manual -> UpdateState.Failed("Couldn't reach GitHub: ${it.message}")
                    showing -> before
                    else -> UpdateState.Idle
                }
            },
        )
    }

    /** The prompt for [r] is up already, from its notification, say: a check behind it leaves it there. */
    private fun UpdateState.asksAbout(r: Release) = this is UpdateState.Available && ask && release.version == r.version

    private fun asks(r: Release, now: Long) =
        UpdateTiming.asks(r.version, prefs.getString("later", null), prefs.getLong("laterAt", 0), now)

    /**
     * From the background ([UpdateJob], and the animation's service while it runs): about twice a day, ask GitHub, and
     * if there's an update, say so once with a notification. Foldate mostly works without being opened, so this is how
     * most people hear of one.
     */
    suspend fun checkInBackground() {
        if (!enabled || !_settings.value.autoCheck || busy()) return
        if (!UpdateTiming.due(System.currentTimeMillis(), lastChecked, UpdateTiming.BACKGROUND_GAP_MS)) return
        check(manual = false)
        val release = (_state.value as? UpdateState.Available)?.release ?: return
        if (prefs.getString("notified", null) == release.version) return
        if (notifyAvailable(release)) prefs.edit { putString("notified", release.version) }
    }

    /** Opened from the update notification: show the update, even one put off, or if the last check was moments ago. */
    fun showFromNotification() {
        val s = _state.value
        if (s is UpdateState.Available) _state.value = s.copy(ask = true) else if (!busy()) checkNow()
    }

    /** Whether Foldate may show the update notification: allowed for the app, and its Updates category left on. */
    val canNotify: Boolean
        get() {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            return nm.areNotificationsEnabled() &&
                nm.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }

    fun openNotificationSettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** Whether the notification went out (not if notifications are off for Foldate). */
    private fun notifyAvailable(release: Release): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!nm.areNotificationsEnabled()) return false
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When a new version of Foldate is out"
            },
        )
        val open = PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java).setAction(ACTION_SHOW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Foldate ${release.version} is out")
            .setContentText(if (release.prerelease) "A new beta. Tap to see what's new and update." else "Tap to see what's new and update.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFICATION_ID, n)
        return true
    }

    /** When GitHub last answered (0 if never). */
    val lastChecked: Long get() = prefs.getLong("last", 0)

    /** Closes the prompt. The update stays in About, and asks again tomorrow. */
    fun later() {
        val s = _state.value
        val release = s.release
        if (s is UpdateState.Available) prefs.edit { putString("later", s.release.version).putLong("laterAt", System.currentTimeMillis()) }
        _state.value = if (release != null) UpdateState.Available(release, ask = false) else UpdateState.Idle
    }

    fun skip(release: Release) {
        setPrefs { it.copy(skipped = release.version) }
        _state.value = UpdateState.Idle
    }

    fun download(release: Release) {
        if (busy()) return
        _state.value = UpdateState.Downloading(release, 0f)
        scope.launch { fetch(release) }
    }

    private suspend fun fetch(release: Release) {
        val file = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val target = File(dir, release.apkName.replace('/', '_'))
                val digest = MessageDigest.getInstance("SHA-256")
                val conn = open(release.apkUrl)
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
                conn.inputStream.use { input ->
                    target.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            done += n
                            if (total > 0) _state.value = UpdateState.Downloading(release, done.toFloat() / total)
                        }
                    }
                }
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                if (release.sha256 != null && hex != release.sha256) {
                    target.delete()
                    error("The download didn't match GitHub's checksum. Nothing was installed.")
                }
                target
            }
        }
        file.fold(
            onSuccess = { install(release, it) },
            onFailure = { _state.value = UpdateState.Failed(it.message ?: "Download failed", release) },
        )
    }

    /** Android asks once whether Foldate may install apps; after that, each update shows the system's own confirm. */
    fun install(release: Release, file: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsInstallPermission(release, file)
            return
        }
        _state.value = UpdateState.Installing(release)
        runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("foldate.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(context, InstallResultReceiver::class.java)
                val pending = PendingIntent.getBroadcast(
                    context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pending.intentSender)
            }
        }.onFailure { _state.value = UpdateState.Failed("Couldn't start the install: ${it.message}", release) }
    }

    fun openInstallPermission() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** After the user comes back from the "install unknown apps" setting. */
    fun resumeInstall() {
        val s = _state.value
        if (s is UpdateState.NeedsInstallPermission && context.packageManager.canRequestPackageInstalls()) install(s.release, s.file)
    }

    internal fun onInstallFailed(message: String) {
        _state.update { UpdateState.Failed(message, it.release) }
    }

    private fun open(url: String): HttpURLConnection {
        // Only GitHub, only over HTTPS (redirects from GitHub to its download hosts stay on HTTPS).
        require(Releases.trusted(url)) { "Refused a download link that isn't on GitHub over HTTPS" }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Foldate-updater")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        if (conn.responseCode !in 200..299) error("GitHub answered ${conn.responseCode}")
        // Where the redirects ended up must be GitHub too.
        if (!Releases.trusted(conn.url.toString())) {
            conn.disconnect()
            error("Refused a download that GitHub sent somewhere else")
        }
        return conn
    }

    private fun get(url: String): String = open(url).inputStream.bufferedReader().use { it.readText() }

    companion object {
        private const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 11

        /** The update notification opens the app with this action. */
        const val ACTION_SHOW = "app.foldate.SHOW_UPDATE"
    }
}

/** Receives the system installer's result and shows its confirmation screen when it asks for one. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // The app restarts as the new version.
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                (context.applicationContext as? app.foldate.FoldateApp)?.container?.updater?.onInstallFailed(
                    "Update not installed: the install was cancelled. Tap Update to try again.",
                )
            }
            else -> {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown error"
                val text = if (status == PackageInstaller.STATUS_FAILURE_CONFLICT || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) {
                    // Android only updates an app in place with an update signed by the same key: a test build
                    // installed from a computer has a different one.
                    "Android won't update this copy of Foldate in place, because it was signed differently (for " +
                        "example, a test build). Uninstall it, then install the new version from GitHub once; after " +
                        "that, updates install here."
                } else {
                    "Update not installed: $msg"
                }
                (context.applicationContext as? app.foldate.FoldateApp)?.container?.updater?.onInstallFailed(text)
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            }
        }
    }
}
