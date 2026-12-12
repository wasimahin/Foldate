// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.lab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

/** Lab tab: the standalone-mode experiment. Plain-app access only; nothing here needs Shizuku or a computer. */
@Composable
fun LabScreen(lab: LabRecorder) {
    val context = LocalContext.current
    val s by lab.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { lab.watchStates() }
    val now by produceState(System.currentTimeMillis(), s.recording) {
        while (s.recording) {
            value = System.currentTimeMillis()
            delay(500)
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
            .widthIn(max = 640.dp),
    ) {
        Text("Lab: what a plain app can see", style = MaterialTheme.typography.headlineSmall)
        Text(
            "An experiment for the no-setup mode. It uses only what any app may use: no Shizuku, no computer.",
            style = MaterialTheme.typography.bodyMedium,
        )

        LabCard("Screen states") {
            Text("Listening: ${s.access}")
            Text("Now: ${s.current ?: "no change seen yet"}")
            if (s.supported.isNotEmpty()) Text("Phone's states: ${s.supported}", style = MaterialTheme.typography.bodySmall)
            s.changes.forEach { Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
        }

        LabCard("Ask for the inner screen") {
            Text(
                "Close the phone, open Foldate on the cover screen, then tap the button. If the phone allows it, the " +
                    "inner screen turns on for 3 seconds and Foldate then lets go.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = { lab.ask("OPENED") }) { Text("Ask now") }
            s.request?.let { Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
        }

        LabCard("Sensor recording") {
            if (s.recording) {
                val secs = (now - s.startedAt) / 1000
                Text("Recording: ${secs / 60}:${"%02d".format(secs % 60)}, ${s.samples} samples")
                OutlinedButton(onClick = { LabService.stop(context) }) { Text("Stop recording") }
            } else {
                Text("Records every motion and magnetic sensor while you fold and unfold. Stops by itself after 15 minutes.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { LabService.start(context) }) { Text("Start recording") }
                    if (s.file != null) OutlinedButton(onClick = { lab.copyToDownloads() }) { Text("Copy to Downloads") }
                }
            }
            s.file?.let { Text("File: $it", style = MaterialTheme.typography.bodySmall) }
            s.copied?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (s.sensors.isNotEmpty()) {
                Text("${s.sensors.size} sensors", style = MaterialTheme.typography.labelLarge)
                s.sensors.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun LabCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
