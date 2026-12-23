// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.ui.FoldIcons
import app.foldate.ui.IconTile
import app.foldate.ui.PageColumn
import app.foldate.ui.Section
import app.foldate.ui.SectionBody
import app.foldate.ui.SettingRow
import app.foldate.ui.SwitchRow
import app.foldate.ui.theme.brandBrush

/**
 * What's new in this version, once, the first time Foldate is open after an update. Foldate is set up once and then
 * mostly works out of sight, so this is where new features get seen.
 */
@Composable
fun WhatsNew(updater: Updater, onClose: () -> Unit) {
    val notes = remember { updater.notes() }
    if (notes.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    BackHandler { onClose() }
    val c = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = c.background, contentColor = c.onBackground) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            PageColumn(Modifier.weight(1f), maxWidth = 640.dp) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .clip(MaterialTheme.shapes.large)
                        .background(brandBrush(isSystemInDarkTheme()))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IconTile(FoldIcons.Check, Color.White, size = 52.dp)
                    Text("Foldate is up to date", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                    Text(
                        "You now have ${updater.installed}. Here's what's new.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.86f),
                    )
                }
                Section { SectionBody { ReleaseNotes(notes) } }
                if (updater.enabled) Section(title = "Next time") { AutoInstallRow(updater) }
            }
            HorizontalDivider(thickness = 1.dp, color = c.outlineVariant)
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                Button(onClick = onClose, modifier = Modifier.widthIn(min = 200.dp)) { Text("Continue") }
            }
        }
    }
}

/** A release's notes, laid out: headings, and points whose first words stand out. */
@Composable
internal fun ReleaseNotes(markdown: String, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val lines = remember(markdown) { Notes.lines(markdown) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (line in lines) {
            val text = buildAnnotatedString {
                for ((piece, bold) in Notes.pieces(line.text)) {
                    if (bold) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = c.onSurface)) { append(piece) } else append(piece)
                }
            }
            when (line) {
                is NoteLine.Heading -> Text(
                    line.text.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = c.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
                is NoteLine.Plain -> Text(text, style = MaterialTheme.typography.bodyMedium, color = c.onSurface)
                is NoteLine.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(c.primary))
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** The switch for updating by itself, and the one Android setting it needs when that's missing. */
@Composable
internal fun AutoInstallRow(updater: Updater) {
    val prefs by updater.settings.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(updater.canInstall) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = updater.canInstall }
    SwitchRow(
        "Update by itself",
        prefs.autoInstall && prefs.autoCheck,
        subtitle = "At a quiet moment, such as overnight, about a day after a new version comes out",
        icon = FoldIcons.Download,
    ) { updater.setAutoInstall(it) }
    if (prefs.autoInstall && prefs.autoCheck && !allowed) {
        SettingRow(
            "One more step",
            subtitle = "Android asks once whether Foldate may install its own updates. Turn on “Allow from this source”.",
            icon = FoldIcons.Info,
            iconTint = MaterialTheme.colorScheme.tertiary,
        ) { FilledTonalButton(onClick = { updater.openInstallPermission() }) { Text("Allow") } }
    }
}
