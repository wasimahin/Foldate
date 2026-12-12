// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import app.foldate.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Update settings, kept on the phone. */
data class UpdatePrefs(val autoCheck: Boolean = true, val beta: Boolean = true, val skipped: String = "")

/** What the update prompt shows. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val message: String) : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data class NeedsInstallPermission(val release: Release, val file: File) : UpdateState
    data class Installing(val release: Release) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Self-updates from this project's GitHub releases. The only network access Foldate has: it asks
 * api.github.com for the release list, then downloads the APK from GitHub. Installs go through Android's own
 * installer, which checks that the update is signed with the same key as the installed app.
 */
class Updater(private val context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _settings = MutableStateFlow(loadPrefs())
    val settings: StateFlow<UpdatePrefs> = _settings.asStateFlow()

    val installed: String = BuildConfig.VERSION_NAME
    val enabled: Boolean = !BuildConfig.BRIDGE && BuildConfig.UPDATE_REPO.isNotEmpty()

    fun setPrefs(change: (UpdatePrefs) -> UpdatePrefs) {
        val next = change(_settings.value)
        _settings.value = next
        prefs.edit().putBoolean("auto", next.autoCheck).putBoolean("beta", next.beta).putString("skip", next.skipped).apply()
    }

    private fun loadPrefs() = UpdatePrefs(
        autoCheck = prefs.getBoolean("auto", true),
        beta = prefs.getBoolean("beta", true),
        skipped = prefs.getString("skip", "").orEmpty(),
    )

    /** On opening the app: checks at most every 30 minutes, and only offers versions not skipped. */
    suspend fun checkOnLaunch() {
        if (!enabled || !_settings.value.autoCheck) return
        val last = prefs.getLong("last", 0)
        if (System.currentTimeMillis() - last < MIN_GAP_MS && _state.value !is UpdateState.Available) return
        check(manual = false)
    }

    suspend fun check(manual: Boolean) {
        if (!enabled) return
        _state.value = UpdateState.Checking
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val json = get("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases?per_page=20")
                Releases.pickUpdate(json, installed, _settings.value.beta)
            }
        }
        prefs.edit().putLong("last", System.currentTimeMillis()).apply()
        _state.value = result.fold(
            onSuccess = { r ->
                when {
                    r == null -> if (manual) UpdateState.UpToDate("Foldate $installed is the newest version.") else UpdateState.Idle
                    !manual && r.version == _settings.value.skipped -> UpdateState.Idle
                    else -> UpdateState.Available(r)
                }
            },
            onFailure = { if (manual) UpdateState.Failed("Couldn't reach GitHub: ${it.message}") else UpdateState.Idle },
        )
    }

    fun later() {
        _state.value = UpdateState.Idle
    }

    fun skip(release: Release) {
        setPrefs { it.copy(skipped = release.version) }
        _state.value = UpdateState.Idle
    }

    suspend fun download(release: Release) {
        _state.value = UpdateState.Downloading(release, 0f)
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
            onFailure = { _state.value = UpdateState.Failed(it.message ?: "Download failed") },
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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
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
        }.onFailure { _state.value = UpdateState.Failed("Couldn't start the install: ${it.message}") }
    }

    fun openInstallPermission() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** After the user comes back from the "install unknown apps" setting. */
    fun resumeInstall() {
        val s = _state.value
        if (s is UpdateState.NeedsInstallPermission && context.packageManager.canRequestPackageInstalls()) install(s.release, s.file)
    }

    internal fun onInstallFailed(message: String) {
        _state.update { UpdateState.Failed(message) }
    }

    private fun open(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Foldate-updater")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        if (conn.responseCode !in 200..299) error("GitHub answered ${conn.responseCode}")
        return conn
    }

    private fun get(url: String): String = open(url).inputStream.bufferedReader().use { it.readText() }

    companion object {
        private const val MIN_GAP_MS = 30 * 60_000L
    }
}

/** Receives the system installer's result and shows its confirmation screen when it asks for one. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // The app restarts as the new version.
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown error"
                val text = "Update not installed: $msg"
                (context.applicationContext as? app.foldate.FoldateApp)?.container?.updater?.onInstallFailed(text)
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            }
        }
    }
}
