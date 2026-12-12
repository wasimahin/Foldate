// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.flow

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.device.DeviceProfile
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.IconTile
import app.foldate.ui.PageColumn
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SettingRow
import app.foldate.ui.StatusPill
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun FlowScreen(profile: DeviceProfile, probe: HingeProbe, header: @Composable () -> Unit) {
    val state by probe.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Listen while this tab is showing. When the app leaves the screen (often because the phone
    // was folded), keep listening briefly so that fold is still recorded, then stop.
    DisposableEffect(probe) {
        probe.start()
        onDispose { probe.stop() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { probe.start() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { probe.stopAfter(BACKGROUND_GRACE_MS) }
    LaunchedEffect(profile.windowWidthDp, profile.onInnerScreen) {
        probe.noteWindow(profile.windowWidthDp, profile.onInnerScreen)
    }

    PageColumn {
        header()
        Hint(
            "Keep this page open, then fold and unfold the phone. Foldate records what the hinge sensor tells apps " +
                "and when the screens switch. Set Continue apps on cover screen to Always for Foldate so it stays " +
                "open while folded.",
            Modifier.padding(horizontal = 4.dp),
        )
        VerdictCard(state)
        SensorsCard(state)
        TimelineCard(state)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { copyReport(context, state) }) { Text("Copy report") }
            FilledTonalButton(onClick = { probe.clear() }) { Text("Clear") }
        }
    }
}

private const val BACKGROUND_GRACE_MS = 60_000L

@Composable
private fun VerdictCard(state: ProbeState) {
    val kind = state.kind
    val public = state.publicSensor
    Section {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconTile(FoldIcons.Hinge, MaterialTheme.colorScheme.primary, size = 44.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(HingeAnalysis.title(kind), style = MaterialTheme.typography.titleMedium)
                    if (!state.running) StatusPill("Paused", MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    public?.last?.let { "${it.roundToInt()}°" } ?: "–",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(HingeAnalysis.explain(kind, public?.resolution), style = MaterialTheme.typography.bodyMedium)
            if (state.publicSeen.isNotEmpty()) {
                Hint("Angles seen: ${state.publicSeen.sorted().joinToString { "$it°" }}")
            }
        }
    }
}

@Composable
private fun SensorsCard(state: ProbeState) {
    Section(title = "Hinge sensors on this phone") {
        if (state.sensors.isEmpty()) SettingRow("None found")
        state.sensors.forEachIndexed { i, s ->
            if (i > 0) RowDivider()
            val listener = when (s.registered) {
                true -> "${s.events} readings"
                false -> "Android won't let apps read it"
                null -> "starting…"
            }
            SettingRow(
                if (s.isPublic) "${s.name} (Android's public hinge sensor)" else "${s.name} (vendor sensor)",
                subtitle = "${s.vendor} · type ${s.type} · steps of ${s.resolution.cleanNumber()}° · $listener",
            )
        }
        state.displays.takeIf { it.isNotEmpty() }?.let {
            RowDivider()
            Hint(it.joinToString("\n"), Modifier.padding(16.dp))
        }
    }
}

@Composable
private fun TimelineCard(state: ProbeState) {
    val moments = HingeAnalysis.moments(state.events)
    Section(title = "Fold timeline") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (moments.isEmpty()) {
                Hint(
                    if (state.events.isEmpty()) {
                        "Nothing yet. Fold or unfold the phone and each one shows up here, newest first."
                    } else {
                        "No screen switch yet. Open the phone all the way, or close it all the way."
                    },
                )
            }
            HingeAnalysis.overview(moments).forEach { Hint(it) }
            moments.asReversed().take(5).forEachIndexed { i, m ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(HingeAnalysis.title(m), style = MaterialTheme.typography.titleSmall)
                        if (i == 0) StatusPill("Latest", MaterialTheme.colorScheme.primary)
                    }
                    HingeAnalysis.summary(m).forEach {
                        Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                    HingeAnalysis.timeline(m).forEach {
                        Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun Float.cleanNumber(): String =
    if (this == roundToInt().toFloat()) roundToInt().toString() else String.format(Locale.US, "%.2f", this)

private fun copyReport(context: Context, state: ProbeState) {
    val text = HingeAnalysis.report(state, Build.MODEL, Build.DISPLAY, Build.VERSION.SDK_INT)
    // Android 13+ shows its own confirmation when something is copied, so no toast.
    context.getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText("Foldate hinge report", text))
}
