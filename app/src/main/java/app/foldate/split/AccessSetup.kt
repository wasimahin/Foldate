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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.foldate.AppMark
import app.foldate.R
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint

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
 * Turning on Foldate split screen, one screen at a time, with a picture of what to tap on each. Where Android
 * restricts it, that's three steps: tap the greyed-out switch once (so Android shows its message), allow restricted
 * settings in App info, then turn it on. Each button opens the right screen, and a step counts as done once you come
 * back from it. Coming back with it still off says so, and offers the way on. Shown until the service is on; the
 * caller watches for that.
 */
@Composable
internal fun AccessSetup(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var restricted by rememberSaveable { mutableStateOf(prefs.getBoolean(RESTRICTED, false) || RestrictedSettings.likely(context)) }
    var step by remember { mutableIntStateOf(prefs.getInt(STEP, 0).coerceIn(0, LAST)) }
    // The step whose screen Foldate opened; coming back from it completes it.
    var away by rememberSaveable { mutableStateOf<Int?>(null) }
    // Back from turning it on, and it's still off.
    var stillOff by rememberSaveable { mutableStateOf(false) }
    fun moveTo(to: Int) {
        step = to
        stillOff = false
        prefs.edit { putInt(STEP, to) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val from = away ?: return@LifecycleEventEffect
        away = null
        if (from == LAST) stillOff = !SplitAccess.enabled(context) else if (from >= step) moveTo(from + 1)
    }
    fun go(to: Int, open: () -> Unit) {
        away = to
        stillOff = false
        if (to == LAST) SetupReturn.expect(context)
        open()
    }
    fun greyedOut() {
        restricted = true
        prefs.edit { putBoolean(RESTRICTED, true) }
        moveTo(0)
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!restricted) {
            Text(
                "On the page that opens, tap Foldate split screen (under Installed apps or Downloaded apps), turn it " +
                    "on, then tap Allow. Foldate comes back by itself.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TurnOnPicture()
            Button(onClick = { go(LAST) { SplitAccess.openSettings(context) } }) { Text("Turn on") }
            if (stillOff) StillOff { greyedOut() } else TextButton(onClick = ::greyedOut) { Text("Switch greyed out, or \"App was denied access\"?") }
            return@Column
        }

        Hint(
            "Android locks this switch for apps installed from a download, like Foldate, until you allow it once. It " +
                "takes about a minute: three steps, and each button opens the right screen.",
        )
        Text("Step ${step + 1} of ${LAST + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        SetupStep(1, "Tap the locked switch once", step, again = { moveTo(0) }) {
            StepText(
                "Tap Foldate split screen (it may be under Installed apps or Downloaded apps). Android says \"App was " +
                    "denied access\". That's meant to happen: tap Close, then come back here.",
            )
            DeniedPicture()
            Button(onClick = { go(0) { SplitAccess.openSettings(context) } }) { Text("Open Accessibility settings") }
        }
        SetupStep(2, "Unlock it in App info", step, again = { moveTo(1) }) {
            StepText("Tap ⋮ at the top right, then Allow restricted settings, and confirm it's you. Then come back here.")
            UnlockPicture()
            Button(onClick = { go(1) { openAppInfo(context) } }) { Text("Open App info") }
            Trouble("No Allow restricted settings in the menu?", "It's there only after Android has shown its message.", "Do step 1 again") { moveTo(0) }
        }
        SetupStep(3, "Turn it on", step, again = null) {
            StepText("Tap Foldate split screen again. This time turn it on, then tap Allow. Foldate comes back by itself.")
            TurnOnPicture()
            Button(onClick = { go(LAST) { SplitAccess.openSettings(context) } }) { Text("Turn it on") }
            if (stillOff) StillOff { moveTo(1) }
        }
    }
}

/** Came back and it's still off: says so, and [unlock]s if the switch was locked. */
@Composable
private fun StillOff(unlock: () -> Unit) {
    Trouble(
        "It's still off",
        "If you just didn't turn it on, try the button above again. If the switch was grey, or Android said \"App was denied access\", it's still locked.",
        "It's still locked",
        unlock,
    )
}

/** Something that commonly goes wrong here, and the way on. */
@Composable
private fun Trouble(title: String, body: String, action: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(c.tertiary.copy(alpha = 0.12f)).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        TextButton(onClick = onClick, contentPadding = PaddingValues(0.dp)) { Text(action) }
    }
}

@Composable
private fun StepText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The step you're on is open; done ones shrink to a tick and ones to come to their title. */
@Composable
private fun SetupStep(n: Int, title: String, step: Int, again: (() -> Unit)?, content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    val done = n - 1 < step
    val now = n - 1 == step
    Row(
        Modifier.fillMaxWidth().alpha(if (done || now) 1f else 0.55f),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(if (done) c.tertiary else c.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(FoldIcons.Check, "Done", tint = c.onTertiary, modifier = Modifier.size(14.dp))
            else Text("$n", style = MaterialTheme.typography.labelMedium, color = c.primary)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (done && again != null) {
                    Text(
                        "Do again",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.primary,
                        modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = again).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            if (now) content()
        }
    }
}

// ── Pictures of Android's screens ─────────────────────────────────────────────

/** The part of Android's screen that matters, drawn small, with [said] for anyone who can't see it. */
@Composable
private fun Picture(said: String, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier
            .widthIn(max = 340.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(c.surfaceContainerHighest)
            .padding(10.dp)
            .clearAndSetSemantics { contentDescription = said },
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** Marks what to tap. */
@Composable
private fun Modifier.tapHere(shape: Shape): Modifier = border(2.dp, MaterialTheme.colorScheme.primary, shape)

@Composable
private fun DeniedPicture() = Picture("Foldate split screen in the list, greyed out. Under it, Android's message, App was denied access, with a Close button.") {
    val c = MaterialTheme.colorScheme
    ServiceRow(locked = true, marked = true)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surface).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("App was denied access", style = MaterialTheme.typography.titleSmall)
        Text(
            "Close",
            style = MaterialTheme.typography.labelLarge,
            color = c.primary,
            modifier = Modifier.align(Alignment.End).tapHere(CircleShape).padding(horizontal = 14.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun UnlockPicture() = Picture("App info. The three dots at the top right are marked, and so is Allow restricted settings in the menu under them.") {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(FoldIcons.Back, null, tint = c.onSurfaceVariant, modifier = Modifier.size(16.dp))
        Text("App info", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Box(Modifier.size(34.dp).tapHere(CircleShape), contentAlignment = Alignment.Center) {
            Text("⋮", style = MaterialTheme.typography.titleMedium)
        }
    }
    Text(
        "Allow restricted settings",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .align(Alignment.End)
            .clip(RoundedCornerShape(12.dp))
            .background(c.surface)
            .tapHere(RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

@Composable
private fun TurnOnPicture() = Picture("Foldate split screen in the list, its switch marked, and turned on.") {
    ServiceRow(locked = false, marked = true)
}

/** Foldate's entry in Accessibility settings. */
@Composable
private fun ServiceRow(locked: Boolean, marked: Boolean) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .then(if (marked) Modifier.tapHere(shape) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.alpha(if (locked) 0.45f else 1f)) { AppMark(size = 26.dp) }
        Column(Modifier.weight(1f).alpha(if (locked) 0.45f else 1f)) {
            Text(stringResource(R.string.split_access_label), style = MaterialTheme.typography.bodyMedium)
            Text(if (locked) "Off" else "On", style = MaterialTheme.typography.labelSmall, color = if (locked) c.onSurfaceVariant else c.primary)
        }
        // A switch, drawn: a real one would look like it could be used here.
        Box(
            Modifier
                .size(36.dp, 20.dp)
                .alpha(if (locked) 0.4f else 1f)
                .clip(CircleShape)
                .background(if (locked) c.outline else c.primary)
                .padding(3.dp),
            contentAlignment = if (locked) Alignment.CenterStart else Alignment.CenterEnd,
        ) { Box(Modifier.size(14.dp).clip(CircleShape).background(c.surface)) }
    }
}

private const val PREFS = "access_setup"
private const val STEP = "step"
private const val RESTRICTED = "restricted"
private const val LAST = 2
