// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.power

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

/** Where the optional Shizuku boost stands, in the order a user sets it up. */
enum class BoostState { NOT_INSTALLED, NOT_RUNNING, TOO_OLD, NEEDS_PERMISSION, READY }

/**
 * The optional boost: with Shizuku running and Foldate allowed, Foldate reads the exact hinge angle and turns the
 * inner screen on early. Without it, Foldate works in its no-setup mode.
 */
class Boost(private val context: Context) {
    private val _state = MutableStateFlow(compute())
    val state: StateFlow<BoostState> = _state.asStateFlow()

    private val binderReceived = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDead = Shizuku.OnBinderDeadListener { refresh() }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    init {
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permissionResult)
    }

    fun refresh() {
        _state.value = compute()
    }

    private fun compute(): BoostState {
        if (!installed()) return BoostState.NOT_INSTALLED
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return BoostState.NOT_RUNNING
        if (runCatching { Shizuku.isPreV11() || Shizuku.getVersion() < MIN_VERSION }.getOrDefault(true)) return BoostState.TOO_OLD
        val granted = runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        return if (granted) BoostState.READY else BoostState.NEEDS_PERMISSION
    }

    private fun installed(): Boolean = try {
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** Shows Shizuku's own "Allow Foldate?" prompt. */
    fun askPermission() {
        runCatching {
            if (Shizuku.shouldShowRequestPermissionRationale()) openShizuku() else Shizuku.requestPermission(REQUEST_CODE)
        }
    }

    fun installShizuku() {
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$SHIZUKU_PACKAGE"))
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$SHIZUKU_PACKAGE"))
        launch(market) || launch(web)
    }

    fun openShizuku() {
        context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)?.let { launch(it) }
    }

    fun openDeveloperOptions() {
        launch(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) || launch(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
    }

    fun openGuide() {
        launch(Intent(Intent.ACTION_VIEW, Uri.parse(GUIDE_URL)))
    }

    private fun launch(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val GUIDE_URL = "https://shizuku.rikka.app/guide/setup/"
        private const val MIN_VERSION = 11
        private const val REQUEST_CODE = 4711
    }
}
