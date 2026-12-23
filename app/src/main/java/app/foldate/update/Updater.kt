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
import android.os.PowerManager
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
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Update settings, kept on the phone. [autoInstall]: install them too, while the phone isn't being used. */
data class UpdatePrefs(
    val autoCheck: Boolean = true,
    val beta: Boolean = true,
    val skipped: String = "",
    val autoInstall: Boolean = false,
)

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

    val installed: String = BuildConfig.VERSION_NAME
    val enabled: Boolean = !BuildConfig.BRIDGE && BuildConfig.UPDATE_REPO.isNotEmpty()

    private val _settings = MutableStateFlow(loadPrefs())
    val settings: StateFlow<UpdatePrefs> = _settings.asStateFlow()

    private val _state = MutableStateFlow(remembered())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _news = MutableStateFlow(updatedSinceRead())

    /** Foldate was updated, and what's new hasn't been seen yet. */
    val news: StateFlow<Boolean> = _news.asStateFlow()

    /** Android lets Foldate install its updates. It asks once, for the first one. */
    val canInstall: Boolean get() = context.packageManager.canRequestPackageInstalls()

    /** Updates install by themselves: wanted, and allowed. */
    val installsItself: Boolean get() = _settings.value.let { it.autoCheck && it.autoInstall } && canInstall

    fun setPrefs(change: (UpdatePrefs) -> UpdatePrefs) {
        val next = change(_settings.value)
        _settings.value = next
        prefs.edit {
            putBoolean("auto", next.autoCheck)
            putBoolean("beta", next.beta)
            putString("skip", next.skipped)
            putBoolean("autoInstall", next.autoInstall)
        }
        keepWatch()
    }

    /** Has Android look for updates in the background, if that's wanted. */
    fun keepWatch() {
        scope.launch {
            val s = _settings.value
            UpdateJob.keep(context, enabled && s.autoCheck)
            if (!enabled || !s.autoCheck || !s.autoInstall) UpdateJob.cancelInstall(context)
        }
    }

    /** "Update by itself", from About, the guide or what's new. Android's own permission for it comes along if needed. */
    fun setAutoInstall(on: Boolean) {
        setPrefs { it.copy(autoInstall = on, autoCheck = it.autoCheck || on) }
        if (on && !canInstall) openInstallPermission()
    }

    /** The update the last check found, so it isn't forgotten when Android closes Foldate. */
    private fun remembered(): UpdateState {
        if (!enabled) return UpdateState.Idle
        val r = Releases.restore(prefs.getString("found", null)) ?: return UpdateState.Idle
        val s = _settings.value
        if (Releases.compare(r.version, installed) <= 0 || r.version == s.skipped || (r.prerelease && !s.beta)) return UpdateState.Idle
        return UpdateState.Available(r, ask = asks(r, System.currentTimeMillis()))
    }

    /** The update to bring up where people already are (Side Home, Quick Settings), unless it's about to install itself. */
    fun toMention(state: UpdateState): Release? {
        val s = state as? UpdateState.Available ?: return null
        val waiting = installsItself && !UpdateTiming.overdue(s.release.publishedAt, System.currentTimeMillis())
        return s.release.takeIf { s.ask && !waiting }
    }

    private fun loadPrefs() = UpdatePrefs(
        autoCheck = prefs.getBoolean("auto", true),
        beta = prefs.getBoolean("beta", true),
        skipped = prefs.getString("skip", "").orEmpty(),
        autoInstall = prefs.getBoolean("autoInstall", false),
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
            runCatching { latest() }
        }
        val now = System.currentTimeMillis()
        if (result.isSuccess) {
            answered = now
            val found = result.getOrNull()
            prefs.edit { putLong("last", now).putString("found", found?.let { Releases.save(it) }) }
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

    private fun latest(): Release? {
        val json = get("${BuildConfig.UPDATE_API}/repos/${BuildConfig.UPDATE_REPO}/releases?per_page=20")
        return Releases.pickUpdate(json, installed, _settings.value.beta)
    }

    /** The prompt for [r] is up already, from its notification, say: a check behind it leaves it there. */
    private fun UpdateState.asksAbout(r: Release) = this is UpdateState.Available && ask && release.version == r.version

    private fun asks(r: Release, now: Long) =
        UpdateTiming.asks(r.version, prefs.getString("later", null), prefs.getLong("laterAt", 0), now)

    /**
     * From the background ([UpdateJob], and the animation's service while it runs): about twice a day, ask GitHub. An
     * update then installs itself while the phone is idle, if that's on; otherwise a notification says it's out, and
     * once more some days later. Foldate mostly works without being opened, so this is how most people hear of one.
     */
    suspend fun checkInBackground() {
        if (!enabled || !_settings.value.autoCheck || busy()) return
        if (!UpdateTiming.due(System.currentTimeMillis(), lastChecked, UpdateTiming.BACKGROUND_GAP_MS)) return
        check(manual = false)
        val release = (_state.value as? UpdateState.Available)?.release ?: return
        val now = System.currentTimeMillis()
        if (installsItself && prefs.getString("needsYou", null) != release.version) {
            if (UpdateTiming.settled(release.publishedAt, now)) UpdateJob.installWhenIdle(context)
            if (!UpdateTiming.overdue(release.publishedAt, now)) return
        }
        notifyOnce(release)
    }

    private fun notifyOnce(release: Release) {
        val now = System.currentTimeMillis()
        val same = prefs.getString("notified", null) == release.version
        val times = if (same) prefs.getInt("notices", 1) else 0
        if (!UpdateTiming.notifies(release.version, if (same) release.version else null, prefs.getLong("notifiedAt", now), times, now)) return
        if (notifyAvailable(release)) {
            prefs.edit { putString("notified", release.version).putLong("notifiedAt", now).putInt("notices", times + 1) }
        }
    }

    /**
     * Installs the update by itself, from [UpdateJob] while the phone is idle. Asks GitHub again first, so a release
     * that was taken back isn't installed. True if it's worth trying again at the next quiet moment.
     */
    suspend fun installWhileIdle(): Boolean {
        if (!enabled || !installsItself || busy() || inUse()) return enabled && installsItself
        val release = withContext(Dispatchers.IO) { runCatching { latest() } }.getOrElse { return true } ?: return false
        if (release.version == _settings.value.skipped || prefs.getString("needsYou", null) == release.version) return false
        if (!UpdateTiming.settled(release.publishedAt, System.currentTimeMillis())) return true
        val before = _state.value
        tidying?.join()
        // In a folder of its own, so it can't get in the way of one started by hand.
        val file = withContext(Dispatchers.IO) { runCatching { fetch(release, File(downloads, "quiet")) {} } }.getOrElse { return true }
        // Picked up meanwhile: not now, then. Foldate would stop for a moment in the middle of something.
        if (inUse() || _state.value != before) {
            file.delete()
            return true
        }
        _state.value = UpdateState.Installing(release)
        return runCatching { commit(file, byItself = true) }.onFailure { installNeedsYou() }.isFailure
    }

    private fun inUse() = context.getSystemService(PowerManager::class.java).isInteractive

    /** Android didn't let an update install by itself: it's up to its owner now, who hears about it. */
    internal fun installNeedsYou() {
        val release = _state.value.release ?: Releases.restore(prefs.getString("found", null)) ?: return
        prefs.edit { putString("needsYou", release.version) }
        _state.value = UpdateState.Available(release)
        notifyOnce(release)
    }

    /** Opened from a notice about the update: show it, even one put off, or if the last check was moments ago. */
    fun showFromNotification() {
        // They're after the next version now, not what was new in this one.
        newsRead()
        val s = _state.value
        if (s is UpdateState.Available) _state.value = s.copy(ask = true) else if (!busy()) checkNow()
    }

    /**
     * "Update" in the notification: goes straight to it. [key] is what that notification was given, as any app can open
     * Foldate's window; without it, this only shows the update.
     */
    fun updateFromNotification(key: String?) {
        val r = _state.value.release
        val ours = key != null && key == prefs.getString("key", null)
        prefs.edit { remove("key") }
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        newsRead()
        if (ours && r != null) download(r) else showFromNotification()
    }

    // ── After an update ───────────────────────────────────────────────────────

    /** Foldate was updated since what's new was last read. A fresh install has nothing new. */
    private fun updatedSinceRead(): Boolean {
        if (prefs.getString("read", null) == installed) return false
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        if (info == null || info.firstInstallTime == info.lastUpdateTime) {
            prefs.edit { putString("read", installed) }
            return false
        }
        return true
    }

    /** What's new in this version, from the changelog it was built with. */
    fun notes(): String = runCatching { context.assets.open("whats_new.md").bufferedReader().use { it.readText() } }.getOrDefault("").trim()

    fun newsRead() {
        prefs.edit { putString("read", installed) }
        _news.value = false
        context.getSystemService(NotificationManager::class.java)?.cancel(NEWS_ID)
    }

    /** What's new again, from its notification or About. */
    fun showNews() {
        _news.value = true
    }

    /**
     * Foldate has just been replaced by this version. One the user asked for opens again, since Android closed it;
     * otherwise a notification says what's new, as nobody saw it happen.
     */
    fun onUpdated() {
        val asked = !UpdateTiming.due(System.currentTimeMillis(), prefs.getLong("asked", 0), REOPEN_MS)
        prefs.edit { remove("asked").remove("found").remove("needsYou").remove("key") }
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancel(NOTIFICATION_ID)
        if (!_news.value) return
        // Android lets an app that may draw over others open its window by itself.
        if (asked && Settings.canDrawOverlays(context)) {
            runCatching { context.startActivity(window(ACTION_NEWS)) }.onSuccess { return }
        }
        if (nm == null || !nm.areNotificationsEnabled()) return
        val what = Notes.headline(notes())
        nm.notify(
            NEWS_ID,
            notification(nm, "Foldate is now $installed", what.ifEmpty { "Tap to see what's new." }, ACTION_NEWS).build(),
        )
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
        val key = UUID.randomUUID().toString()
        prefs.edit { putString("key", key) }
        val update = PendingIntent.getActivity(
            context,
            4,
            window(ACTION_UPDATE).putExtra(EXTRA_KEY, key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val what = Notes.headline(release.notes)
        val n = notification(nm, "Foldate ${release.version} is out", what.ifEmpty { "Tap to see what's new and update." }, ACTION_SHOW)
            .addAction(Notification.Action.Builder(null, "Update", update).build())
            .build()
        nm.notify(NOTIFICATION_ID, n)
        return true
    }

    private fun window(action: String) = Intent(context, MainActivity::class.java).setAction(action)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** A notice in the Updates category that opens Foldate with [action]. */
    private fun notification(nm: NotificationManager, title: String, text: String, action: String): Notification.Builder {
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When a new version of Foldate is out, and what's new in it"
            },
        )
        val open = PendingIntent.getActivity(context, if (action == ACTION_NEWS) 3 else 2, window(action), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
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
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { fetch(release, downloads) { _state.value = UpdateState.Downloading(release, it) } } }.fold(
                onSuccess = { install(release, it) },
                onFailure = { _state.value = UpdateState.Failed(it.message ?: "Download failed", release) },
            )
        }
    }

    private val downloads = File(context.cacheDir, "updates")

    private var tidying: Job? = null

    /** On start: a download still here was installed already, or never will be. */
    fun tidy() {
        tidying = scope.launch(Dispatchers.IO) { if (!busy()) downloads.deleteRecursively() }
    }

    /** Downloads [release] and checks it against GitHub's checksum. Throws, with words for the user, if it can't. */
    private fun fetch(release: Release, dir: File, progress: (Float) -> Unit): File {
        val expected = release.sha256 ?: error("GitHub gave no checksum for this download, so Foldate can't check it. Nothing was downloaded.")
        dir.mkdirs()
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
                    if (total > 0) progress(done.toFloat() / total)
                }
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        if (hex != expected) {
            target.delete()
            error("The download didn't match GitHub's checksum. Nothing was installed.")
        }
        return target
    }

    /** Android asks once whether Foldate may install apps. After that, updates need no more taps. */
    fun install(release: Release, file: File) {
        if (!canInstall) {
            _state.value = UpdateState.NeedsInstallPermission(release, file)
            return
        }
        _state.value = UpdateState.Installing(release)
        prefs.edit { putLong("asked", System.currentTimeMillis()) }
        runCatching { commit(file, byItself = false) }
            .onFailure { _state.value = UpdateState.Failed("Couldn't start the install: ${it.message}", release) }
    }

    /** Hands [file] to Android's installer, which checks it's signed with the same key. [InstallResultReceiver] hears back. */
    private fun commit(file: File, byItself: Boolean) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // An app updating itself may skip Android's "Do you want to update?", once it's allowed to install at all.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("foldate.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java).putExtra(InstallResultReceiver.EXTRA_BY_ITSELF, byItself)
            val pending = PendingIntent.getBroadcast(
                context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pending.intentSender)
        }
        // Android has its own copy now.
        file.delete()
    }

    fun openInstallPermission() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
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
        require(trusted(url)) { "Refused a download link that isn't on GitHub over HTTPS" }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Foldate-updater")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        if (conn.responseCode !in 200..299) error("GitHub answered ${conn.responseCode}")
        // Where the redirects ended up must be GitHub too.
        if (!trusted(conn.url.toString())) {
            conn.disconnect()
            error("Refused a download that GitHub sent somewhere else")
        }
        return conn
    }

    /** GitHub, or on a debug build made for it, the computer standing in for GitHub to test updating (docs/development.md). */
    private fun trusted(url: String) = Releases.trusted(url) || (BuildConfig.DEBUG && url.startsWith("${BuildConfig.UPDATE_API}/"))

    private fun get(url: String): String = open(url).inputStream.bufferedReader().use { it.readText() }

    companion object {
        private const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 11
        private const val NEWS_ID = 12

        /** An install the user asked for opens Foldate again if it's done within this long. */
        private const val REOPEN_MS = 5 * 60_000L

        /** The notifications open the app with these: to show the update, to go ahead with it, and to say what's new. */
        const val ACTION_SHOW = "app.foldate.SHOW_UPDATE"
        const val ACTION_UPDATE = "app.foldate.UPDATE_NOW"
        const val ACTION_NEWS = "app.foldate.WHATS_NEW"
        const val EXTRA_KEY = "key"

        /** Opens Foldate on the update, from Side Home. */
        fun show(context: Context): Intent = Intent(context, MainActivity::class.java).setAction(ACTION_SHOW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

/** Receives the system installer's result and shows its confirmation screen when it asks for one. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (intent.getBooleanExtra(EXTRA_BY_ITSELF, false)) {
            if (status == PackageInstaller.STATUS_SUCCESS) return
            // Nobody's there to answer a question or read an error: let it go, and say there's an update instead.
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                runCatching { context.packageManager.packageInstaller.abandonSession(id) }
            }
            (context.applicationContext as? app.foldate.FoldateApp)?.container?.updater?.installNeedsYou()
            return
        }
        when (status) {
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

    companion object {
        /** The install was Foldate's own idea ([Updater.installWhileIdle]), not the user's tap. */
        const val EXTRA_BY_ITSELF = "byItself"
    }
}
