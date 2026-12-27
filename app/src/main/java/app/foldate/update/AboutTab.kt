// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import app.foldate.AppContainer
import app.foldate.AppMark
import app.foldate.BuildConfig
import app.foldate.report.ReportPage
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.MenuLink
import app.foldate.ui.MenuPage
import app.foldate.ui.MenuPages
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SectionBody
import app.foldate.ui.Segmented
import app.foldate.ui.SettingRow
import app.foldate.ui.StatusPill
import app.foldate.ui.SwitchRow

/** The About tab: the version, updates, help and the project's links. */
@Composable
fun AboutTab(container: AppContainer, wide: Boolean, chosen: String?, onChoose: (String?) -> Unit, onGuide: () -> Unit) {
    val updater = container.updater
    val context = LocalContext.current
    val state by updater.state.collectAsStateWithLifecycle()
    val prefs by updater.settings.collectAsStateWithLifecycle()
    val repo = "https://github.com/${BuildConfig.UPDATE_REPO.ifEmpty { "wasimahin/Foldate" }}"
    fun open(url: String) = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    val updates = when (state) {
        is UpdateState.Available -> "Update ready"
        is UpdateState.Downloading -> "Downloading"
        is UpdateState.Installing -> "Installing"
        is UpdateState.UpToDate -> "Up to date"
        UpdateState.Checking -> "Checking…"
        else -> if (!updater.enabled) "Test build" else if (prefs.autoCheck) "Automatic" else "Off"
    }
    val rows = listOf(
        MenuPage("UPDATES", "Updates", FoldIcons.Download, "Foldate", updates) { UpdatesPage(updater, state) },
        MenuPage("NEWS", "What's new", FoldIcons.Spark, "Foldate") { NewsPage(updater) },
        MenuLink("Setup guide", FoldIcons.Play, "Help", onClick = onGuide),
        MenuPage("REPORT", "Report a problem", FoldIcons.Bug, "Help") { ReportPage(container, repo) },
        MenuLink("Source code", FoldIcons.Code, "Project", external = true) { open(repo) },
        MenuLink("Suggest an idea", FoldIcons.Plus, "Project", external = true) { open("$repo/issues/new?template=feature_request.yml") },
        MenuLink("Privacy", FoldIcons.Shield, "Project", external = true) { open("$repo/blob/main/PRIVACY.md") },
        MenuPage("LICENCES", "Licences", FoldIcons.Doc, "Project") { LicencesPage() },
    )
    MenuPages(wide, rows, chosen, onChoose) { beside, _ ->
        AboutTop(updater)
        // An update is worth more than a word in the menu. Beside the menu, its own page is what's open first.
        val waiting = state is UpdateState.Available || state is UpdateState.Downloading || state is UpdateState.Installing
        if (waiting && !beside) Section { UpdateStatusRow(updater, state) { updater.checkNow() } }
    }
}

/** What Foldate is, and which version. */
@Composable
private fun AboutTop(updater: Updater) {
    Column(
        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppMark(size = 68.dp)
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
}

/** Where updates stand, and how they're found and installed. */
@Composable
private fun ColumnScope.UpdatesPage(updater: Updater, state: UpdateState) {
    if (!updater.enabled) {
        Section {
            SettingRow("This build doesn't update itself", subtitle = "Test builds are updated from the computer that made them.", icon = FoldIcons.Download)
        }
        return
    }
    val prefs by updater.settings.collectAsStateWithLifecycle()
    var notices by remember { mutableStateOf(updater.canNotify) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notices = updater.canNotify }
    Section { UpdateStatusRow(updater, state) { updater.checkNow() } }
    Section(
        footer = "Updates come straight from Foldate's releases on GitHub. Each download is checked against GitHub's " +
            "checksum, and Android installs it only if it's signed with the same key as this copy. Updates " +
            "are Foldate's only network use.",
    ) {
        SwitchRow(
            "Check automatically",
            prefs.autoCheck,
            subtitle = "When you open Foldate, and about twice a day in the background",
            icon = FoldIcons.Refresh,
        ) { on -> updater.setPrefs { it.copy(autoCheck = on) } }
        RowDivider(66.dp)
        AutoInstallRow(updater)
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
}

/** What the installed version brought. */
@Composable
private fun NewsPage(updater: Updater) {
    val notes = remember { updater.notes() }
    Section { SectionBody { if (notes.isEmpty()) Hint("This version came without notes.") else ReleaseNotes(notes) } }
}

/** Foldate's licence and those of what it's built with, in full. */
@Composable
private fun ColumnScope.LicencesPage() {
    val context = LocalContext.current
    var notices by rememberSaveable { mutableStateOf(false) }
    Hint(
        "Foldate is licensed under the GNU GPL, version 3 or later. © 2026 Wasi Mahin and the Foldate contributors.",
        Modifier.padding(horizontal = 4.dp),
    )
    Segmented(listOf(false, true), notices, { if (it) "Open-source notices" else "Foldate's licence" }) { notices = it }
    val asset = if (notices) "licenses/notices.txt" else "licenses/GPL-3.0.txt"
    val text = remember(asset) {
        runCatching { context.assets.open(asset).bufferedReader().use { it.readText() } }.getOrElse { "Couldn't open $asset" }
    }
    Section { Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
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
        is UpdateState.Installing -> SettingRow("Installing ${state.release.version}", subtitle = "Foldate closes for a moment", icon = FoldIcons.Download)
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
