// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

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
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("You have ${updater.installed}.${if (s.release.prerelease) " This is a beta." else ""}")
                    if (s.release.notes.isNotBlank()) ReleaseNotes(s.release.notes)
                }
            },
            confirmButton = { Button(onClick = { updater.download(s.release) }) { Text("Update") } },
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
            text = { Text("Foldate closes for a moment and opens again as the new version. If Android asks, tap Update.") },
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
