// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class)

package app.foldate.split

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.fit.AppScanner
import app.foldate.fit.IconCache
import app.foldate.fit.ScannedApp
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.PageColumn
import app.foldate.ui.PageHeader
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SettingRow

/** Split: open two apps side by side in one tap, from here, Foldate's icon or the home screen. */
@Composable
fun SplitScreen(store: PairStore, scanner: AppScanner, icons: IconCache) {
    val context = LocalContext.current
    val pairs by store.pairs.collectAsStateWithLifecycle()
    val apps by produceState<List<ScannedApp>?>(null) { value = scanner.scan() }
    val labels = remember(apps) { apps.orEmpty().associate { it.facts.packageName to it.facts.label } }
    fun label(pkg: String) = labels[pkg] ?: PairLauncher.label(context, pkg)

    var left by rememberSaveable { mutableStateOf<String?>(null) }
    var right by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }

    PageColumn {
        PageHeader("Split", "Two apps side by side, in one tap")
        Hint(
            "Save the apps you use together as a pair. One tap opens both in split screen: from here, from " +
                "Foldate's icon (touch and hold it) or from the pair's own icon on your home screen.",
            Modifier.padding(horizontal = 4.dp),
        )

        Section(title = "New pair") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Slot("Left", left, ::label, icons, Modifier.weight(1f)) { picking = 0 }
                    Slot("Right", right, ::label, icons, Modifier.weight(1f)) { picking = 1 }
                }
                val ready = left != null && right != null && left != right
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = ready,
                        onClick = {
                            store.add(AppPair(left!!, right!!))
                            left = null
                            right = null
                        },
                    ) { Text("Save pair") }
                    FilledTonalButton(enabled = ready, onClick = { PairLauncher.open(context, AppPair(left!!, right!!)) }) {
                        Text("Open now")
                    }
                }
                if (left != null && left == right) {
                    Text("Pick two different apps.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (pairs.isNotEmpty()) {
            Section(title = "Your pairs") {
                pairs.forEachIndexed { i, pair ->
                    if (i > 0) RowDivider()
                    PairCard(pair, ::label, icons, store)
                }
            }
        }

        MultiWindowTip()
    }

    picking?.let { side ->
        AppPicker(
            apps = apps,
            icons = icons,
            onDismiss = { picking = null },
            onPick = { pkg ->
                if (side == 0) left = pkg else right = pkg
                picking = null
            },
        )
    }
}

@Composable
private fun Slot(side: String, pkg: String?, label: (String) -> String, icons: IconCache, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (pkg != null) {
                AppIcon(pkg, icons, 40.dp)
            } else {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(FoldIcons.Plus, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
            }
            Column {
                Text(side, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(pkg?.let(label) ?: "Choose an app", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PairCard(pair: AppPair, label: (String) -> String, icons: IconCache, store: PairStore) {
    val context = LocalContext.current
    val missing = remember(pair) { listOf(pair.first, pair.second).filterNot { PairLauncher.installed(context, it) } }
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SplitIcon(pair, icons)
                Text("${label(pair.first)}  +  ${label(pair.second)}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            }
            if (missing.isNotEmpty()) {
                Text(
                    "${missing.joinToString(" and ") { label(it) }} isn't installed any more.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(enabled = missing.isEmpty(), onClick = { PairLauncher.open(context, pair) }) { Text("Open") }
                FilledTonalButton(onClick = { store.swap(pair) }) { Text("Swap sides") }
                FilledTonalButton(enabled = missing.isEmpty(), onClick = {
                    val ok = runCatching { PairLauncher.pin(context, pair) }.getOrDefault(false)
                    if (!ok) toast(context, "Your home screen doesn't take icons from apps")
                }) { Text("Add to home screen") }
                TextButton(onClick = { store.remove(pair) }) { Text("Remove") }
            }
        }
    }
}

/** Both icons side by side with a divider, like the pair's home-screen icon. */
@Composable
private fun SplitIcon(pair: AppPair, icons: IconCache) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(pair.first, icons, 32.dp)
            Box(Modifier.size(width = 2.dp, height = 26.dp).background(MaterialTheme.colorScheme.outlineVariant))
            AppIcon(pair.second, icons, 32.dp)
        }
    }
}

@Composable
private fun AppIcon(pkg: String, icons: IconCache, size: Dp) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(null, pkg, px) { value = icons.load(pkg, px) }
    val b = bitmap
    if (b != null) Image(b, contentDescription = null, modifier = Modifier.size(size))
    else Box(Modifier.size(size))
}

@Composable
private fun AppPicker(apps: List<ScannedApp>?, icons: IconCache, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.85f).padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search apps") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (apps == null) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                val shown = apps.filter { query.isBlank() || it.facts.label.contains(query.trim(), ignoreCase = true) }
                LazyColumn(Modifier.fillMaxWidth()) {
                    items(shown, key = { it.facts.packageName }) { app ->
                        ListItem(
                            headlineContent = { Text(app.facts.label) },
                            leadingContent = { AppIcon(app.facts.packageName, icons, 36.dp) },
                            modifier = Modifier.clickable { onPick(app.facts.packageName) },
                        )
                    }
                }
            }
        }
    }
}

/** Some apps refuse split screen; One UI can make every app take part. */
@Composable
private fun MultiWindowTip() {
    val context = LocalContext.current
    Section {
        SettingRow(
            "An app won't go into split screen?",
            subtitle = "Turn on Settings > Advanced features > Labs > Multi window for all apps. Apps that don't " +
                "support split screen then open side by side too; a few may look odd until their developers update them.",
            icon = FoldIcons.Split,
        )
        Box(Modifier.padding(start = 64.dp, bottom = 14.dp)) {
            FilledTonalButton(onClick = { openLabs(context) }) { Text("Open Settings") }
        }
    }
}

private fun openLabs(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        toast(context, "Couldn't open Settings")
    }
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
