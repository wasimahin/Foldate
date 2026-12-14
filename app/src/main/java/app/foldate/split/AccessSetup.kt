// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.StatusPill

/**
 * Android's restricted settings. From Android 13, an app installed from a downloaded file (rather than by an app
 * store) can't turn on an accessibility service straight away: the switch is greyed out, and tapping it shows "App
 * was denied access" (Android 15 and up; "Restricted setting" before). The user then allows it once in the app's App
 * info, under ⋮ > Allow restricted settings, which appears only after that message has been shown. No app can skip
 * this, and none should: it guards against malware that tricks people into granting accessibility. Foldate walks
 * through it instead. Background: https://support.google.com/android/answer/12623953
 */
object RestrictedSettings {
    private val STORES = setOf("com.android.vending", "com.sec.android.app.samsungapps")

    /**
     * Whether Android probably greys out Foldate's switch. Apps can't read the restriction itself, so this follows
     * the rule Android uses: installed from a file, or by an installer that didn't come with the phone (such as
     * Foldate updating itself), and not by an app store. A wrong guess only changes how the steps are shown.
     */
    fun likely(context: Context): Boolean {
        val pm = context.packageManager
        val info = runCatching { pm.getInstallSourceInfo(context.packageName) }.getOrNull() ?: return true
        if (info.packageSource == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE ||
            info.packageSource == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE
        ) {
            return true
        }
        // Installed over USB (adb), for development: Android trusts that.
        val installer = info.installingPackageName ?: return false
        if (installer in STORES) return false
        val preinstalled = runCatching { pm.getApplicationInfo(installer, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .getOrDefault(false)
        return !preinstalled
    }
}

/**
 * Brings Foldate back to the front once Foldate split screen is turned on from its setup, so nobody has to find
 * their way back from Settings. Android lets an accessibility service bring its app forward, so this works even
 * though Settings is on top. (Android hides the restricted-settings change itself from apps, so the earlier steps
 * end with Back.) Remembered on disk, in case Android closes Foldate while Settings is open.
 */
internal object SetupReturn {
    private const val TAG = "FoldateSetup"
    private const val KEY = "return_until"
    private const val WINDOW_MS = 10 * 60_000L
    private const val AFTER_MS = 600L

    private fun prefs(context: Context) = context.getSharedPreferences("access_setup", Context.MODE_PRIVATE)

    /** Off to Settings to turn the service on. */
    fun expect(context: Context) {
        prefs(context).edit { putLong(KEY, System.currentTimeMillis() + WINDOW_MS) }
    }

    /** Foldate split screen has just been turned on (or reconnected). */
    fun serviceConnected(context: Context) {
        val app = context.applicationContext
        val until = prefs(app).getLong(KEY, 0L)
        if (until == 0L) return
        prefs(app).edit { remove(KEY) }
        if (System.currentTimeMillis() > until) return
        Handler(Looper.getMainLooper()).postDelayed({
            // The open Foldate comes forward, on the page it was left on, however it was opened.
            val main = app.packageManager.getLaunchIntentForPackage(app.packageName)?.component ?: return@postDelayed
            val launch = Intent().setComponent(main)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            runCatching { app.startActivity(launch) }
                .onSuccess { Log.i(TAG, "back to Foldate") }
                .onFailure { Log.w(TAG, "couldn't come back: ${it.message}") }
        }, AFTER_MS)
    }
}

/**
 * Turning on Foldate split screen, one screen at a time. Where Android restricts it, that's three steps: tap the
 * greyed-out switch once (so Android shows its message), allow restricted settings in App info, then turn it on.
 * Each button opens the right screen, and a step counts as done once you come back from it. Shown until the service
 * is on; the caller watches for that.
 */
@Composable
internal fun AccessSetup(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var restricted by rememberSaveable { mutableStateOf(prefs.getBoolean(RESTRICTED, false) || RestrictedSettings.likely(context)) }
    var step by remember { mutableIntStateOf(prefs.getInt(STEP, 0)) }
    // The step whose screen Foldate opened; coming back from it completes it.
    var away by rememberSaveable { mutableStateOf<Int?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val from = away ?: return@LifecycleEventEffect
        away = null
        if (from >= step && from < LAST) {
            step = from + 1
            prefs.edit { putInt(STEP, step) }
        }
    }
    fun go(to: Int, open: () -> Unit) {
        away = to
        if (to == LAST) SetupReturn.expect(context)
        open()
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!restricted) {
            Text(
                "On the page that opens, tap Foldate split screen (under Installed apps or Downloaded apps), turn it " +
                    "on, then tap Allow. Foldate comes back by itself.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { go(LAST) { SplitAccess.openSettings(context) } }) { Text("Turn on") }
            TextButton(onClick = {
                restricted = true
                prefs.edit { putBoolean(RESTRICTED, true) }
            }) { Text("Switch greyed out, or \"App was denied access\"?") }
            return@Column
        }

        Hint(
            "Android adds a safety step for apps installed from a download, like Foldate: the switch stays greyed " +
                "out until you allow it. It takes three quick steps, and Foldate opens each screen for you.",
        )
        SetupStep(
            n = 1,
            title = "Tap Foldate split screen once",
            body = "In Accessibility settings, tap Foldate split screen (under Installed apps or Downloaded apps). " +
                "Android says \"App was denied access\": tap Close, then go back to Foldate.",
            state = stateOf(0, step),
        ) {
            StepButton(now = step == 0, label = "Open Accessibility settings") { go(0) { SplitAccess.openSettings(context) } }
        }
        SetupStep(
            n = 2,
            title = "Allow restricted settings",
            body = "In Foldate's App info, tap ⋮ at the top right, then Allow restricted settings, and confirm it's " +
                "you. Then go back to Foldate.",
            state = stateOf(1, step),
        ) {
            StepButton(now = step == 1, label = "Open App info") { go(1) { openAppInfo(context) } }
        }
        SetupStep(
            n = 3,
            title = "Turn it on",
            body = "The switch works now: tap Foldate split screen again, turn it on, then tap Allow. Foldate comes " +
                "back by itself.",
            state = stateOf(2, step),
        ) {
            StepButton(now = step == 2, label = "Turn on") { go(2) { SplitAccess.openSettings(context) } }
        }
        if (step >= 1) {
            Hint(
                "No Allow restricted settings under ⋮? It appears only after Android has shown its message, so do " +
                    "step 1 again. You only do this once.",
            )
        }
    }
}

private enum class StepState { DONE, NOW, LATER }

private fun stateOf(index: Int, step: Int) = when {
    index < step -> StepState.DONE
    index == step -> StepState.NOW
    else -> StepState.LATER
}

/** The current step's button is filled; a done step keeps a quiet one, in case it needs doing again. */
@Composable
private fun StepButton(now: Boolean, label: String, onClick: () -> Unit) {
    if (now) Button(onClick = onClick) { Text(label) } else TextButton(onClick = onClick) { Text("Again") }
}

@Composable
private fun SetupStep(n: Int, title: String, body: String, state: StepState, action: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    val done = state == StepState.DONE
    Row(
        Modifier.fillMaxWidth().alpha(if (state == StepState.LATER) 0.55f else 1f),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(if (done) c.tertiary else c.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(FoldIcons.Check, "Done", tint = c.onTertiary, modifier = Modifier.size(14.dp))
            else Text("$n", style = MaterialTheme.typography.labelMedium, color = c.primary)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                if (done) StatusPill("Done", c.tertiary)
            }
            Text(body, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            if (state != StepState.LATER) action()
        }
    }
}

private const val PREFS = "access_setup"
private const val STEP = "step"
private const val RESTRICTED = "restricted"
private const val LAST = 2
