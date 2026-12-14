// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.lab

import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.motion.BlurRoute
import app.foldate.motion.SemBlur
import app.foldate.ui.Hint
import app.foldate.ui.PageColumn
import app.foldate.ui.PageHeader
import app.foldate.ui.Section
import app.foldate.ui.SectionBody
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

    PageColumn {
        PageHeader("Lab", "Experiments: what a plain app can see")
        Hint(
            "Tools for testing Foldate on a phone. They use only what any app may use: no Shizuku, no computer.",
            Modifier.padding(horizontal = 4.dp),
        )

        GlassBlurCard()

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
                FilledTonalButton(onClick = { LabService.stop(context) }) { Text("Stop recording") }
            } else {
                Text("Records every motion and magnetic sensor while you fold and unfold. Stops by itself after 15 minutes.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { LabService.start(context) }) { Text("Start recording") }
                    if (s.file != null) FilledTonalButton(onClick = { lab.copyToDownloads() }) { Text("Copy to Downloads") }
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

/** Which blur glass can use on this phone, with a button to try each way over this screen. */
@Composable
private fun GlassBlurCard() {
    val context = LocalContext.current
    val test = remember { GlassBlurTest(context) }
    DisposableEffect(Unit) { onDispose { test.stop() } }
    var result by remember { mutableStateOf<String?>(null) }
    val android = remember { runCatching { context.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled }.getOrDefault(false) }
    val oneUi = remember { SemBlur.enabled(context) }
    fun play(route: BlurRoute) {
        result = "Playing…"
        test.play(route) { result = it }
    }
    LabCard("Glass blur") {
        Text(
            "Which blur Foldate can use for glass on this phone. Each button plays glass over this screen for about " +
                "5 seconds: doors parting, then a circle opening. Touch the screen to stop it.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text("Android's blur between apps: ${if (android) "on" else "off"}")
        Text(
            "One UI's blur: " + when {
                oneUi -> "found"
                SemBlur.available -> "found, but off (power saving or reduced transparency)"
                else -> "not found"
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { play(BlurRoute.ANDROID) }) { Text("Android's") }
            Button(onClick = { play(BlurRoute.ONE_UI) }) { Text("One UI's") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { play(BlurRoute.ONE_UI_DRAWN) }) { Text("One UI's, drawn") }
            FilledTonalButton(onClick = { play(BlurRoute.NONE) }) { Text("No blur") }
        }
        result?.let { Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
        Text("One UI's blur: ${SemBlur.report}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LabCard(title: String, content: @Composable () -> Unit) {
    Section(title = title) {
        SectionBody { content() }
    }
}
