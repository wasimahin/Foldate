// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.AppMark
import app.foldate.BuildConfig
import app.foldate.ui.FoldIcons
import app.foldate.ui.LinkRow
import app.foldate.ui.PageColumn
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SettingRow
import app.foldate.ui.StatusPill
import app.foldate.ui.SwitchRow
import kotlinx.coroutines.launch

/** Checks for an update whenever the app comes to the front, and shows the prompt. Put once at the top of the app. */
@Composable
fun UpdatePrompt(updater: Updater) {
    val state by updater.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        updater.resumeInstall()
        updater.checkOnOpen()
    }

    when (val s = state) {
        is UpdateState.Available -> if (s.ask) AlertDialog(
            onDismissRequest = { updater.later() },
            title = { Text("Update available: ${s.release.version}") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text("You have ${updater.installed}.${if (s.release.prerelease) " This is a beta." else ""}")
                    if (s.release.notes.isNotBlank()) {
                        Text(
                            plainNotes(s.release.notes),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { updater.download(s.release) }) { Text("Update") } },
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
            confirmButton = {
                val again = s.release
                if (again == null) {
                    TextButton(onClick = { updater.later() }) { Text("OK") }
                } else {
                    TextButton(onClick = { updater.download(again) }) { Text("Try again") }
                }
            },
            dismissButton = if (s.release != null) {
                { TextButton(onClick = { updater.later() }) { Text("Close") } }
            } else {
                null
            },
        )
        // About shows these where you asked.
        UpdateState.Idle, UpdateState.Checking, is UpdateState.UpToDate -> Unit
    }
}

/** About Foldate, as a page: the version, updates and the project's links. */
@Composable
fun AboutScreen(updater: Updater, onGuide: () -> Unit) {
    val context = LocalContext.current
    val prefs by updater.settings.collectAsStateWithLifecycle()
    val state by updater.state.collectAsStateWithLifecycle()
    var notices by remember { mutableStateOf(updater.canNotify) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notices = updater.canNotify }
    val repo = "https://github.com/${BuildConfig.UPDATE_REPO.ifEmpty { "wasimahin/Foldate" }}"
    fun open(url: String) = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    var licence by remember { mutableStateOf<String?>(null) }
    licence?.let { asset -> LicenceDialog(asset) { licence = null } }

    PageColumn {
        Column(
            Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppMark(size = 76.dp)
            Text("Foldate", style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Version ${updater.installed}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (updater.installed.contains('-')) StatusPill("Beta", MaterialTheme.colorScheme.tertiary)
            }
            Text(
                "Free and open source. No ads, no tracking, no account.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }

        Section(
            title = "Updates",
            footer = if (updater.enabled) {
                "Updates come straight from Foldate's releases on GitHub. Each download is checked against GitHub's " +
                    "checksum, and Android installs it only if it's signed with the same key as this copy. Checking " +
                    "is Foldate's only network use."
            } else {
                null
            },
        ) {
            if (!updater.enabled) {
                SettingRow("This build doesn't update itself", subtitle = "Test builds are updated from the computer that made them.", icon = FoldIcons.Download)
                return@Section
            }
            UpdateStatusRow(updater, state) { updater.checkNow() }
            RowDivider(66.dp)
            SwitchRow(
                "Check automatically",
                prefs.autoCheck,
                subtitle = "When you open Foldate, and about twice a day in the background",
                icon = FoldIcons.Refresh,
            ) { on -> updater.setPrefs { it.copy(autoCheck = on) } }
            if (prefs.autoCheck && !notices) {
                RowDivider(66.dp)
                SettingRow(
                    "Update notices are off",
                    subtitle = "Allow Foldate's notifications to hear about an update without opening it",
                    icon = FoldIcons.Info,
                    iconTint = MaterialTheme.colorScheme.tertiary,
                ) { FilledTonalButton(onClick = { updater.openNotificationSettings() }) { Text("Allow") } }
            }
            RowDivider(66.dp)
            SwitchRow(
                "Include betas",
                prefs.beta,
                subtitle = "New features first, while they're being tested",
                icon = FoldIcons.Lab,
                iconTint = MaterialTheme.colorScheme.tertiary,
            ) { on -> updater.setPrefs { it.copy(beta = on) } }
        }

        Section(title = "Help") {
            LinkRow("Setup guide", FoldIcons.Play, subtitle = "Every step again: the animation, Side Home and Shizuku") { onGuide() }
        }

        Section(title = "Project") {
            LinkRow("Source code on GitHub", FoldIcons.Code, external = true) { open(repo) }
            RowDivider(66.dp)
            LinkRow("Report a problem or suggest an idea", FoldIcons.Bug, external = true) { open("$repo/issues/new/choose") }
            RowDivider(66.dp)
            LinkRow("Privacy", FoldIcons.Shield, external = true) { open("$repo/blob/main/PRIVACY.md") }
        }

        Section(
            title = "Licences",
            footer = "Licensed under the GNU GPL, version 3 or later. © 2026 Wasi Mahin and the Foldate contributors.",
        ) {
            LinkRow("Foldate's licence", FoldIcons.Doc, subtitle = "GNU GPL 3.0 or later") { licence = "licenses/GPL-3.0.txt" }
            RowDivider(66.dp)
            LinkRow("Open-source notices", FoldIcons.Doc) { licence = "licenses/notices.txt" }
        }
    }
}

/** Where updates stand, and the one thing to do about it. */
@Composable
private fun UpdateStatusRow(updater: Updater, state: UpdateState, onCheck: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val last = updater.lastChecked
    val lastText = if (last > 0) "Last checked ${DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)}" else "Not checked yet"
    when (state) {
        is UpdateState.Available -> SettingRow(
            "Version ${state.release.version} is ready",
            subtitle = if (state.release.prerelease) "A beta" else "A new release",
            icon = FoldIcons.Download,
            iconTint = c.tertiary,
        ) {
            Button(onClick = { updater.download(state.release) }) { Text("Update") }
        }
        is UpdateState.Downloading -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Downloading ${state.release.version}", style = MaterialTheme.typography.bodyLarge)
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
        }
        is UpdateState.Installing -> SettingRow("Installing ${state.release.version}", subtitle = "Confirm when Android asks", icon = FoldIcons.Download)
        else -> SettingRow(
            when (state) {
                UpdateState.Checking -> "Checking…"
                is UpdateState.UpToDate -> "You're up to date"
                else -> "Foldate ${updater.installed}"
            },
            subtitle = if (state is UpdateState.UpToDate) state.message else lastText,
            icon = if (state is UpdateState.UpToDate) FoldIcons.Check else FoldIcons.Refresh,
            iconTint = if (state is UpdateState.UpToDate) c.tertiary else c.primary,
        ) {
            if (state == UpdateState.Checking) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
            } else {
                FilledTonalButton(onClick = onCheck) { Text("Check now") }
            }
        }
    }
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

/** The lines of [markdown] with those wrapped only to fit a file's width joined up again. */
private fun unwrapped(markdown: String): List<String> {
    val out = ArrayList<String>()
    for (line in markdown.lines()) {
        val t = line.trim()
        val last = out.lastOrNull().orEmpty()
        // A gap, a heading or a new item starts afresh; so does whatever follows a gap or a heading.
        val fresh = t.isEmpty() || t.startsWith("#") || t.startsWith("- ") || last.isEmpty() || last.startsWith("#")
        if (fresh) out += t else out[out.lastIndex] = "$last $t"
    }
    return out
}

/** A release's notes, written in Markdown for GitHub, as plain text for the prompt. */
internal fun plainNotes(markdown: String, max: Int = 1_500): String {
    val text = unwrapped(markdown).joinToString("\n") { line ->
        val t = line.trimEnd()
        when {
            t.startsWith("### ") -> t.removePrefix("### ").uppercase()
            t.startsWith("## ") -> t.removePrefix("## ")
            t.startsWith("- ") -> "• " + t.removePrefix("- ")
            else -> t
        }
    }
        .replace("**", "")
        .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
        .replace("`", "")
        .trim()
    return if (text.length <= max) text else text.take(max).substringBeforeLast(' ') + "…"
}
