// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.foldate.fit

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.device.DeviceProfile
import app.foldate.device.InnerShape
import app.foldate.ui.FoldIcons
import app.foldate.ui.PageHeader
import app.foldate.ui.Pill
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SectionBody
import app.foldate.ui.SettingRow
import app.foldate.ui.theme.verdictColor

@Composable
fun FitScreen(
    profile: DeviceProfile,
    vm: FitViewModel,
    icons: IconCache,
    modifier: Modifier = Modifier,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(profile) { vm.setProfile(profile) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }

    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<FitVerdict?>(null) }
    var selectedPkg by rememberSaveable { mutableStateOf<String?>(null) }

    val visible = remember(state.rows, query, filter) {
        state.rows
            .filter { filter == null || it.prediction.verdict == filter }
            .filter {
                query.isBlank() ||
                    it.app.facts.label.contains(query, ignoreCase = true) ||
                    it.app.facts.packageName.contains(query, ignoreCase = true)
            }
            .sortedWith(compareBy({ it.prediction.verdict.sortOrder }, { it.app.facts.label.lowercase() }))
    }
    val selected = state.rows.firstOrNull { it.app.facts.packageName == selectedPkg }
    // On the unfolded inner screen, show list and details side by side.
    val twoPane = profile.windowWidthDp >= 840

    Row(modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.padding(horizontal = 20.dp)) { PageHeader("Fit", "How each of your apps fits the inner screen") }
            DeviceBanner(profile)
            when {
                state.loading -> CenteredBox { CircularProgressIndicator() }
                state.error != null -> MessageState(
                    title = "Couldn't read your apps",
                    body = state.error ?: "",
                    action = "Try again",
                    onAction = { vm.refresh(force = true) },
                )
                else -> {
                    FilterBar(
                        rows = state.rows,
                        filter = filter,
                        onFilter = { filter = it },
                        query = query,
                        onQuery = { query = it },
                    )
                    if (visible.isEmpty()) {
                        MessageState(
                            title = "No apps match",
                            body = "Clear the search or pick another filter.",
                            action = "Show all",
                            onAction = { query = ""; filter = null },
                        )
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp)) {
                            itemsIndexed(visible, key = { _, r -> r.app.facts.packageName }) { i, row ->
                                // One rounded group: round the first row's top and the last row's bottom.
                                val r = 24.dp
                                val shape = RoundedCornerShape(
                                    topStart = if (i == 0) r else 0.dp,
                                    topEnd = if (i == 0) r else 0.dp,
                                    bottomStart = if (i == visible.lastIndex) r else 0.dp,
                                    bottomEnd = if (i == visible.lastIndex) r else 0.dp,
                                )
                                Column(Modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                                    if (i > 0) RowDivider(72.dp)
                                    AppRow(
                                        row = row,
                                        icons = icons,
                                        highlighted = twoPane && row.app.facts.packageName == selectedPkg,
                                        onClick = { selectedPkg = row.app.facts.packageName },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (twoPane) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (selected != null) {
                    FitDetail(
                        row = selected,
                        icons = icons,
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 24.dp, top = 28.dp, bottom = 32.dp),
                    )
                } else {
                    CenteredBox {
                        Text(
                            "Pick an app to see how it fits the inner screen.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (!twoPane && selected != null) {
        ModalBottomSheet(onDismissRequest = { selectedPkg = null }) {
            FitDetail(
                row = selected,
                icons = icons,
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
            )
        }
    }
}

val FitVerdict.label: String
    get() = when (this) {
        FitVerdict.FILLS -> "Fills the screen"
        FitVerdict.PROBABLY_FILLS -> "Probably fine"
        FitVerdict.LIKELY_BOXED -> "Likely boxed in"
        FitVerdict.MAY_BE_BOXED -> "Check it"
        FitVerdict.GAME -> "Game"
    }

@Composable
private fun DeviceBanner(profile: DeviceProfile) {
    val note = when {
        !profile.isSupported && !profile.isFoldable ->
            "Foldate is built for the Galaxy Z Fold 8 and Fold 8 Ultra. On this device, predictions are a rough guide."
        profile.innerShape == InnerShape.UNKNOWN ->
            "Unfold the phone once so Foldate can learn the inner screen's shape."
        !profile.onInnerScreen ->
            "Folded. Predictions are for the inner screen."
        profile.innerShape == InnerShape.WIDE -> "Inner screen: wide, landscape-first."
        else -> "Inner screen: tall, portrait-first."
    }
    Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
        Section {
            SettingRow(profile.title, subtitle = note, icon = FoldIcons.Fit)
        }
    }
}

@Composable
private fun FilterBar(
    rows: List<FitViewModel.Row>,
    filter: FitVerdict?,
    onFilter: (FitVerdict?) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
) {
    val counts = remember(rows) { rows.groupingBy { it.prediction.verdict }.eachCount() }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp)) {
        TextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            placeholder = { Text("Search apps") },
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 12.dp),
        ) {
            Pill("All ${rows.size}", filter == null) { onFilter(null) }
            FitVerdict.entries.sortedBy { it.sortOrder }.forEach { v ->
                Pill("${v.label} ${counts[v] ?: 0}", filter == v, leading = { VerdictDot(v) }) { onFilter(if (filter == v) null else v) }
            }
        }
    }
}

@Composable
private fun AppRow(
    row: FitViewModel.Row,
    icons: IconCache,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AppIcon(row.app.facts.packageName, icons, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(row.app.facts.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VerdictDot(row.prediction.verdict)
                Text(
                    row.prediction.verdict.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = verdictColor(row.prediction.verdict),
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        Icon(FoldIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun FitDetail(row: FitViewModel.Row, icons: IconCache, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val facts = row.app.facts
    val p = row.prediction
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(facts.packageName, icons, 56.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(facts.label, style = MaterialTheme.typography.headlineSmall)
                Text(
                    facts.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        VerdictPill(p.verdict)

        Section(title = "Why") {
            SectionBody {
                p.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
        }
        Section(title = "What to do") {
            SectionBody {
                FitRules.advice(p).forEachIndexed { i, step ->
                    Text("${i + 1}. $step", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { openAppSettings(context, facts.packageName) }) { Text("Open app settings") }
            FilledTonalButton(onClick = { openApp(context, facts.packageName) }) { Text("Open app") }
        }
        Section(title = "Details") {
            Fact("Built for", "${FitRules.androidName(facts.targetSdk)} (API ${facts.targetSdk})")
            Fact(
                "Orientation",
                when (facts.orientationLock) {
                    OrientationLock.NONE -> "Not locked"
                    OrientationLock.PORTRAIT -> "Locked to portrait"
                    OrientationLock.LANDSCAPE -> "Locked to landscape"
                },
            )
            Fact("Opted out of resizing", if (facts.optedOutOfResizing) "Yes" else "No")
            Fact("Samsung's ratio menu", if (facts.userOverrideAllowed) "Allowed" else "Blocked by the app")
            Fact("Game", if (facts.isGame) "Yes" else "No", last = row.app.versionName == null)
            row.app.versionName?.let { Fact("Version", it, last = true) }
        }
        Text(
            "This is a prediction from the app's settings. Reports from other owners will refine it in a later version.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Fact(name: String, value: String, last: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
    if (!last) RowDivider()
}

@Composable
private fun VerdictPill(v: FitVerdict) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(verdictColor(v).copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        VerdictDot(v)
        Spacer(Modifier.width(8.dp))
        Text(v.label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun VerdictDot(v: FitVerdict) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(verdictColor(v)))
}

@Composable
private fun AppIcon(pkg: String, icons: IconCache, size: Dp) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val icon by produceState<ImageBitmap?>(initialValue = null, pkg, px) { value = icons.load(pkg, px) }
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Box(
            Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    }
}

@Composable
private fun CenteredBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun MessageState(title: String, body: String, action: String, onAction: () -> Unit) {
    CenteredBox {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onAction) { Text(action) }
        }
    }
}

private fun openAppSettings(context: Context, pkg: String) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Couldn't open settings for this app.", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, "Couldn't open settings for this app.", Toast.LENGTH_SHORT).show()
    }
}

private fun openApp(context: Context, pkg: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(pkg)
    if (intent == null) {
        Toast.makeText(context, "This app can't be opened directly.", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "This app can't be opened directly.", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, "This app can't be opened directly.", Toast.LENGTH_SHORT).show()
    }
}
