// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.BuildConfig
import kotlinx.coroutines.launch

/** Checks for an update when the app opens and shows the prompt. Put once at the top of the app. */
@Composable
fun UpdatePrompt(updater: Updater) {
    val state by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { updater.checkOnLaunch() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { updater.resumeInstall() }

    when (val s = state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = { updater.later() },
            title = { Text("Update available: ${s.release.version}") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text("You have ${updater.installed}.${if (s.release.prerelease) " This is a beta." else ""}")
                    if (s.release.notes.isNotBlank()) {
                        Text(
                            s.release.notes.trim().take(1_500),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { scope.launch { updater.download(s.release) } }) { Text("Update") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { updater.skip(s.release) }) { Text("Skip this version") }
                    TextButton(onClick = { updater.later() }) { Text("Later") }
                }
            },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Downloading ${s.release.version}") },
            text = { LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {},
        )
        is UpdateState.NeedsInstallPermission -> AlertDialog(
            onDismissRequest = { updater.later() },
            title = { Text("One more step") },
            text = {
                Text(
                    "Android asks once whether Foldate may install its own updates. Turn on \"Allow from this " +
                        "source\", then come back here and the update continues.",
                )
            },
            confirmButton = { TextButton(onClick = { updater.openInstallPermission() }) { Text("Open setting") } },
            dismissButton = { TextButton(onClick = { updater.later() }) { Text("Later") } },
        )
        is UpdateState.Installing -> AlertDialog(
            onDismissRequest = { updater.later() },
            title = { Text("Installing ${s.release.version}") },
            text = { Text("Confirm the install when Android asks. Foldate restarts as the new version.") },
            confirmButton = { TextButton(onClick = { updater.later() }) { Text("OK") } },
        )
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = { updater.later() },
            title = { Text("Update") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = { updater.later() }) { Text("OK") } },
        )
        is UpdateState.UpToDate -> AlertDialog(
            onDismissRequest = { updater.later() },
            title = { Text("Up to date") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = { updater.later() }) { Text("OK") } },
        )
        UpdateState.Idle, UpdateState.Checking -> Unit
    }
}

/** About Foldate: version, updates, project links. */
@Composable
fun AboutDialog(updater: Updater, onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs by updater.settings.collectAsStateWithLifecycle()
    val state by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val repo = "https://github.com/${BuildConfig.UPDATE_REPO}"
    fun open(url: String) = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    var licence by remember { mutableStateOf<String?>(null) }
    licence?.let { asset -> LicenceDialog(asset) { licence = null } }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Foldate ${updater.installed}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Free and open source. Foldate has no ads, no tracking and no account. Its only network use is " +
                        "checking GitHub for updates, which you can turn off here.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (updater.enabled) {
                    SwitchLine("Check for updates when I open Foldate", prefs.autoCheck) { on -> updater.setPrefs { it.copy(autoCheck = on) } }
                    SwitchLine("Include beta versions", prefs.beta) { on -> updater.setPrefs { it.copy(beta = on) } }
                    TextButton(
                        onClick = { scope.launch { updater.check(manual = true) } },
                        enabled = state !is UpdateState.Checking,
                    ) { Text(if (state is UpdateState.Checking) "Checking…" else "Check now") }
                } else {
                    Text("This is a test build; it doesn't update itself.", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                Text(
                    "Licensed under the GNU GPL, version 3 or later. © 2026 Wasi Mahin and the Foldate contributors.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row {
                    TextButton(onClick = { licence = "licenses/GPL-3.0.txt" }) { Text("Foldate licence") }
                    TextButton(onClick = { licence = "licenses/notices.txt" }) { Text("Open-source notices") }
                }
                TextButton(onClick = { open(repo) }) { Text("Project on GitHub") }
                TextButton(onClick = { open("$repo/issues/new/choose") }) { Text("Report a problem or suggest an idea") }
                TextButton(onClick = { open("$repo/blob/main/PRIVACY.md") }) { Text("Privacy") }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** Shows a licence text bundled in the app's assets. */
@Composable
private fun LicenceDialog(asset: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val text = remember(asset) {
        runCatching { context.assets.open(asset).bufferedReader().use { it.readText() } }.getOrElse { "Couldn't open $asset" }
    }
    AlertDialog(
        onDismissRequest = onClose,
        text = {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
