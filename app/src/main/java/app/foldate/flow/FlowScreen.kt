// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.flow

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun FlowScreen(profile: DeviceProfile, probe: HingeProbe, modifier: Modifier = Modifier) {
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

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        ) {
            Text("Hinge probe", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Keep this screen open, then fold and unfold the phone. Foldate records what the hinge sensor " +
                    "tells apps and when the screens switch. Set Continue apps on cover screen to Always for " +
                    "Foldate so it stays open while folded.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            VerdictCard(state)
            SensorsCard(state)
            TimelineCard(state)

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { copyReport(context, state) }) { Text("Copy report") }
                OutlinedButton(onClick = { probe.clear() }) { Text("Clear") }
            }

            HorizontalDivider()
            Text("Coming next in Flow", style = MaterialTheme.typography.titleMedium)
            listOf(
                "Motion layer: a frosted, hinge-following animation over whatever is on screen, and a soft hold " +
                    "through the moment the screens switch, so you never see the black gap.",
                "Early wake (Power mode): lights the inner screen as soon as you start opening, at about 30° " +
                    "instead of about 120°.",
                "Fold latency meter: measures each unfold so you can see the difference.",
            ).forEach { Text("• $it", style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

private const val BACKGROUND_GRACE_MS = 60_000L

@Composable
private fun VerdictCard(state: ProbeState) {
    val kind = state.kind
    val public = state.publicSensor
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(HingeAnalysis.title(kind), style = MaterialTheme.typography.titleLarge)
                    if (!state.running) {
                        Text("Paused", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
                Text(
                    public?.last?.let { "${it.roundToInt()}°" } ?: "–",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(HingeAnalysis.explain(kind, public?.resolution))
            if (state.publicSeen.isNotEmpty()) {
                Text(
                    "Angles seen: ${state.publicSeen.sorted().joinToString { "$it°" }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun SensorsCard(state: ProbeState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Hinge sensors on this phone", style = MaterialTheme.typography.titleMedium)
            if (state.sensors.isEmpty()) {
                Text("None found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.sensors.forEach { s ->
                Column {
                    Text(
                        if (s.isPublic) "${s.name} (Android's public hinge sensor)" else "${s.name} (vendor sensor)",
                        fontWeight = FontWeight.Medium,
                    )
                    val listener = when (s.registered) {
                        true -> "${s.events} readings"
                        false -> "Android won't let apps read it"
                        null -> "starting…"
                    }
                    Text(
                        "${s.vendor} · type ${s.type} · steps of ${s.resolution.cleanNumber()}° · $listener",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            state.displays.takeIf { it.isNotEmpty() }?.let {
                Text(
                    it.joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TimelineCard(state: ProbeState) {
    val moments = HingeAnalysis.moments(state.events)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Fold timeline", style = MaterialTheme.typography.titleMedium)
            if (moments.isEmpty()) {
                Text(
                    if (state.events.isEmpty()) {
                        "Nothing yet. Fold or unfold the phone and each one shows up here, newest first."
                    } else {
                        "No screen switch yet. Open the phone all the way, or close it all the way."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HingeAnalysis.overview(moments).forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            moments.asReversed().take(5).forEachIndexed { i, m ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        HingeAnalysis.title(m) + if (i == 0) " (latest)" else "",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    HingeAnalysis.summary(m).forEach {
                        Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                    HingeAnalysis.timeline(m).forEach {
                        Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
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
