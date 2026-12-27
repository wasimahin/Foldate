// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.foldate.split

import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.AppContainer
import app.foldate.R
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.IconCache
import app.foldate.ui.LinkRow
import app.foldate.ui.PageColumn
import app.foldate.ui.PageHeader
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SettingRow
import app.foldate.ui.StatusPill
import app.foldate.ui.SwitchRow
import app.foldate.ui.theme.brandBrush
import kotlin.math.min

/** Split: Side Home beside any app, pairs that open side by side in one tap, and tips for One UI's own split screen. */
@Composable
fun SplitScreen(container: AppContainer, customizing: Boolean, onCustomize: (Boolean) -> Unit) {
    val store = container.pairs
    val launchables = container.launchables
    val icons = container.iconCache
    val context = LocalContext.current
    val pairs by store.pairs.collectAsStateWithLifecycle()
    val apps = launchables.current()
    val labels = remember(apps) { apps.orEmpty().associate { it.pkg to it.label } }
    fun label(pkg: String) = labels[pkg] ?: PairLauncher.label(context, pkg)

    var left by rememberSaveable { mutableStateOf<String?>(null) }
    var right by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }
    if (customizing) {
        SideHomeEditor(container) { onCustomize(false) }
        return
    }

    PageColumn {
        PageHeader("Split", "Two apps side by side, and a home screen for either half")

        SideHomeCard()
        SideHomeSection(container.sideHome)
        Section {
            LinkRow(
                "Customize Side Home",
                icon = FoldIcons.Edit,
                subtitle = "Widgets, your own layout, the background and choice of apps",
            ) { onCustomize(true) }
        }

        Section(
            title = "New pair",
            footer = "One tap opens both: from here, from Foldate's icon (touch and hold it) or from the pair's own " +
                "icon on your home screen.",
        ) {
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
                    Text(
                        "Pick two different apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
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

        SplitTips()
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

/** Side Home, shown working: one app on screen, a tap on the Side Home tile, and Side Home opening beside it. */
@Composable
private fun SideHomeCard() {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(brandBrush(isSystemInDarkTheme()))
            .padding(20.dp),
    ) {
        val demo = Modifier.semantics {
            contentDescription = "An app fills the screen. Quick Settings comes down and the Side Home tile is tapped: " +
                "the app moves to the left and a home screen opens on the right."
        }
        if (maxWidth >= WIDE_CARD) {
            // The inner screen: the picture beside the words.
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { SideHomeText() }
                SideHomeDemo(demo.size(width = 240.dp, height = 196.dp))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SideHomeDemo(demo.fillMaxWidth().height(150.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { SideHomeText() }
            }
        }
    }
}

@Composable
private fun SideHomeText() {
    Text("Side Home", style = MaterialTheme.typography.titleLarge, color = Color.White)
    Text(
        "A home screen for half the screen. In a split, swipe up the bar under one half and just that half goes to " +
            "Side Home. Or tap Side Home in Quick Settings: the app you're using moves over and Side Home opens beside it.",
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White.copy(alpha = 0.82f),
    )
}

/**
 * A small looping picture of the tile: one app filling the screen, Quick Settings coming down, a tap on the Side
 * Home tile, and the app moving to the left half while Side Home appears in the right.
 */
@Composable
internal fun SideHomeDemo(modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "demo").animateFloat(
        0f,
        1f,
        infiniteRepeatable(tween(DEMO_MS, easing = LinearEasing)),
        label = "t",
    )
    Canvas(modifier) {
        val dh = size.height
        val dw = min(size.width, dh * SCREEN_ASPECT)
        val device = Rect(Offset((size.width - dw) / 2f, 0f), Size(dw, dh))
        val pad = 5.dp.toPx()
        val gap = 4.dp.toPx()
        val fullW = dw - pad * 2
        val paneW = (fullW - gap) / 2f
        val paneH = dh - pad * 2
        val corner = CornerRadius(9.dp.toPx())

        drawRoundRect(Color.Black.copy(alpha = 0.16f), device.topLeft, device.size, CornerRadius(14.dp.toPx()))
        drawRoundRect(Color.White.copy(alpha = 0.5f), device.topLeft, device.size, CornerRadius(14.dp.toPx()), style = Stroke(1.2.dp.toPx()))

        // The timeline: Quick Settings comes down, the tile is tapped, Quick Settings goes up, the app makes room,
        // Side Home appears, then it all resets.
        val back = ease(phase(t, 0.86f, 0.97f))
        val shade = ease(phase(t, 0.10f, 0.24f)) * (1f - ease(phase(t, 0.36f, 0.48f)))
        val home = ease(phase(t, 0.46f, 0.62f)) * (1f - back)

        val screen = Rect(Offset(device.left + pad, device.top + pad), Size(fullW, paneH))
        val app = Rect(screen.topLeft, Size(fullW + (paneW - fullW) * home, paneH))
        val sideHome = Rect(Offset(screen.left + paneW + gap, screen.top), Size(paneW, paneH))

        drawPane(app, corner) { appMock(app, list = true, alpha = 1f) }
        if (home > 0f) drawPane(sideHome, corner) { homeMock(sideHome, home) }
        if (shade <= 0f) return@Canvas

        // Quick Settings, a row of tiles; the third is Side Home's.
        val shadeH = paneH * 0.44f
        val top = screen.top - shadeH * (1f - shade)
        val tile = Size(fullW * 0.19f, shadeH * 0.32f)
        val spacing = (fullW - tile.width * 4) / 5f
        val tileTop = top + (shadeH - tile.height) / 2f - 2.dp.toPx()
        val sideTile = Rect(Offset(screen.left + spacing * 3 + tile.width * 2, tileTop), tile)
        clipRect(screen.left, screen.top, screen.right, screen.bottom) {
            drawRoundRect(Color(0xFF101634).copy(alpha = 0.72f), Offset(screen.left, top), Size(fullW, shadeH), corner)
            repeat(4) { i ->
                val left = screen.left + spacing * (i + 1) + tile.width * i
                val on = i == 2
                drawRoundRect(
                    Color.White.copy(alpha = if (on) 0.92f else 0.2f),
                    Offset(left, tileTop),
                    tile,
                    CornerRadius(tile.height / 2f),
                )
            }
            // Side Home's mark on its tile: a grid of app dots.
            val dot = tile.height * 0.16f
            val step = dot * 1.6f
            val gx = sideTile.center.x - step
            val gy = sideTile.center.y - step
            for (r in 0..2) for (c in 0..2) {
                drawRoundRect(TILE_MARK, Offset(gx + c * step - dot / 2f, gy + r * step - dot / 2f), Size(dot, dot), CornerRadius(dot * 0.3f))
            }
            val handle = Size(fullW * 0.12f, 2.dp.toPx())
            drawRoundRect(
                Color.White.copy(alpha = 0.5f),
                Offset(screen.center.x - handle.width / 2f, top + shadeH - 6.dp.toPx()),
                handle,
                CornerRadius(handle.height),
            )
        }
        // The tap.
        val tap = phase(t, 0.24f, 0.28f) * (1f - phase(t, 0.32f, 0.37f))
        if (tap > 0f) {
            drawCircle(Color.White.copy(alpha = 0.3f * tap), 13.dp.toPx(), sideTile.center)
            drawCircle(Color.White.copy(alpha = 0.55f * tap), 7.dp.toPx(), sideTile.center)
        }
    }
}

private inline fun DrawScope.drawPane(pane: Rect, corner: CornerRadius, content: DrawScope.() -> Unit) {
    drawRoundRect(Color.White.copy(alpha = 0.14f), pane.topLeft, pane.size, corner)
    content()
}

/** A made-up app: a top bar, then either a list or a picture with lines under it. */
private fun DrawScope.appMock(pane: Rect, list: Boolean, alpha: Float) {
    if (alpha <= 0f) return
    val inset = 8.dp.toPx()
    val line = 4.dp.toPx()
    val r = CornerRadius(line)
    val w = pane.width - inset * 2
    var y = pane.top + inset
    drawRoundRect(Color.White.copy(alpha = 0.42f * alpha), Offset(pane.left + inset, y), Size(w * 0.55f, line * 1.4f), r)
    y += line * 4f
    if (list) {
        repeat(5) { i ->
            drawCircle(Color.White.copy(alpha = 0.32f * alpha), line * 1.6f, Offset(pane.left + inset + line * 1.6f, y + line * 1.6f))
            drawRoundRect(
                Color.White.copy(alpha = 0.26f * alpha),
                Offset(pane.left + inset + line * 4.6f, y + line * 0.4f),
                Size(w * (if (i % 2 == 0) 0.62f else 0.48f), line),
                r,
            )
            drawRoundRect(
                Color.White.copy(alpha = 0.16f * alpha),
                Offset(pane.left + inset + line * 4.6f, y + line * 2f),
                Size(w * 0.4f, line * 0.8f),
                r,
            )
            y += line * 5f
        }
    } else {
        val pic = pane.height * 0.36f
        drawRoundRect(Color.White.copy(alpha = 0.24f * alpha), Offset(pane.left + inset, y), Size(w, pic), CornerRadius(line * 1.6f))
        y += pic + line * 2.2f
        listOf(0.9f, 0.75f, 0.82f, 0.5f).forEach { f ->
            drawRoundRect(Color.White.copy(alpha = 0.2f * alpha), Offset(pane.left + inset, y), Size(w * f, line), r)
            y += line * 2.3f
        }
    }
}

/** Side Home in miniature: a search bar, a grid of app icons, and a dock. The icons arrive one after another. */
private fun DrawScope.homeMock(pane: Rect, alpha: Float) {
    val inset = 8.dp.toPx()
    val w = pane.width - inset * 2
    drawRoundRect(Color.Black.copy(alpha = 0.22f * alpha), pane.topLeft, pane.size, CornerRadius(9.dp.toPx()))
    val bar = 7.dp.toPx()
    drawRoundRect(Color.White.copy(alpha = 0.3f * alpha), Offset(pane.left + inset, pane.top + inset), Size(w, bar), CornerRadius(bar))
    val cols = 3
    val cell = w / cols
    val dot = cell * 0.5f
    for (row in 0 until 3) for (col in 0 until cols) {
        val i = row * cols + col
        val a = (alpha * 1.6f - i * 0.07f).coerceIn(0f, 1f)
        val cx = pane.left + inset + cell * (col + 0.5f)
        val cy = pane.top + inset + bar + 8.dp.toPx() + cell * 0.82f * (row + 0.5f)
        drawRoundRect(
            Color.White.copy(alpha = 0.88f * a),
            Offset(cx - dot / 2f, cy - dot / 2f + (1f - a) * 4.dp.toPx()),
            Size(dot, dot),
            CornerRadius(dot * 0.3f),
        )
    }
    val dockH = dot + 6.dp.toPx()
    val dockTop = pane.bottom - inset - dockH
    drawRoundRect(Color.White.copy(alpha = 0.2f * alpha), Offset(pane.left + inset, dockTop), Size(w, dockH), CornerRadius(dockH * 0.4f))
    repeat(3) { i ->
        val cx = pane.left + inset + w * (i + 1) / 4f
        drawRoundRect(
            Color.White.copy(alpha = 0.8f * alpha),
            Offset(cx - dot * 0.4f, dockTop + (dockH - dot * 0.8f) / 2f),
            Size(dot * 0.8f, dot * 0.8f),
            CornerRadius(dot * 0.24f),
        )
    }
}

private fun phase(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)

private fun ease(x: Float) = x * x * (3f - 2f * x)

/** Side Home's setup, once (Foldate's accessibility service), and its ways in: the bars under a split, and the tile. */
@Composable
private fun SideHomeSection(sideHome: SideHomeSettings) {
    val context = LocalContext.current
    val settings by sideHome.state.collectAsStateWithLifecycle()
    val connected by SplitAccess.connected.collectAsStateWithLifecycle()
    var accessOn by remember { mutableStateOf(SplitAccess.enabled(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { accessOn = SplitAccess.enabled(context) }

    if (!accessOn) {
        Section(title = "Set up, once") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Hint(
                    "To see which app is open and where, Side Home needs Foldate's accessibility service, Foldate " +
                        "split screen. Android warns that this means full control, as it does for every such " +
                        "service. Foldate only looks at where windows are and which apps they belong to, never " +
                        "what's in them, and sends nothing anywhere.",
                )
                AccessSetup()
            }
        }
    } else if (!connected) {
        Section {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Hint("Android has stopped Foldate split screen for now. Turn it off and on again in Accessibility settings.")
                FilledTonalButton(onClick = { SplitAccess.openSettings(context) }) { Text("Open Accessibility settings") }
            }
        }
    }

    Section(
        title = "Open Side Home",
        footer = "With the tile in a split, each half gets its own Side Home: tap Back on the side you want to keep, " +
            "and pick an app on the other. On the home screen, the tile opens Side Home in both halves.",
    ) {
        SwitchRow(
            "Bars under each half",
            checked = settings.bars,
            subtitle = "In a split, swipe up the bar under one half and just that half goes to Side Home. A tap on a " +
                "bar goes to the app as usual.",
            icon = FoldIcons.Split,
        ) { sideHome.setBars(it) }
        RowDivider()
        SettingRow(
            "Side Home tile",
            subtitle = "Swipe down from the top of the screen and tap Side Home. It opens beside the app you're using.",
            icon = FoldIcons.SideHome,
        ) {
            if (settings.tile) {
                StatusPill("Added", MaterialTheme.colorScheme.tertiary)
            } else {
                FilledTonalButton(onClick = { addTile(context, sideHome) }) { Text("Add") }
            }
        }
    }
}

/** Asks Android to put the Side Home tile in Quick Settings: one tap in the system's own prompt. */
internal fun addTile(context: Context, sideHome: SideHomeSettings) {
    val bar = context.getSystemService(StatusBarManager::class.java)
    val asked = runCatching {
        bar.requestAddTileService(
            ComponentName(context, SideHomeTile::class.java),
            "Side Home",
            android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_tile_side_home),
            context.mainExecutor,
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED,
                -> sideHome.setTile(true)
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
                else -> toast(context, "Add it yourself: open Quick Settings, tap the pencil, and drag Side Home in")
            }
        }
    }.isSuccess
    if (!asked) toast(context, "Add it yourself: open Quick Settings, tap the pencil, and drag Side Home in")
}

/** One UI's own split screen does a lot, but its best parts are off by default or hard to find. */
@Composable
private fun SplitTips() {
    val context = LocalContext.current
    Section(title = "One UI's split screen") {
        SettingRow(
            "Swipe in with two fingers",
            subtitle = "Turn on Settings > Advanced features > Multi window > Swipe for split screen; it's off on new " +
                "phones. Then, in any app, swipe in with two fingers from the side or bottom edge.",
            icon = FoldIcons.Split,
        )
        RowDivider(64.dp)
        SettingRow(
            "Keep the taskbar on screen",
            subtitle = "Settings > Display > Taskbar > Taskbar style > Stay on screen. Then drag an app from the " +
                "taskbar to either side, or into a third spot.",
            icon = FoldIcons.Expand,
        )
        RowDivider(64.dp)
        SettingRow(
            "Resize and rearrange",
            subtitle = "Drag the divider toward an app to make it bigger. Tap the handle on the divider to swap sides " +
                "or change the layout.",
            icon = FoldIcons.Swap,
        )
        RowDivider(64.dp)
        SettingRow(
            "An app won't go into split screen?",
            subtitle = "Turn on Settings > Advanced features > Labs > Multi window for all apps. A few apps may look " +
                "odd until their developers update them.",
            icon = FoldIcons.Lab,
        )
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        LinkRow("Open Settings", external = true) { openSettings(context) }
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
                PickerIcon(pkg, icons, 40.dp)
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
            PickerIcon(pair.first, icons, 32.dp)
            Box(Modifier.size(width = 2.dp, height = 26.dp).background(MaterialTheme.colorScheme.outlineVariant))
            PickerIcon(pair.second, icons, 32.dp)
        }
    }
}

@Composable
internal fun PickerIcon(pkg: String, icons: IconCache, size: Dp) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(null, pkg, px) { value = icons.load(pkg, px) }
    val b = bitmap
    if (b != null) Image(b, contentDescription = null, modifier = Modifier.size(size))
    else Box(Modifier.size(size))
}

/** Every app that can be opened, to choose one from. */
@Composable
internal fun AppPicker(apps: List<Launchable>?, icons: IconCache, onDismiss: () -> Unit, onPick: (String) -> Unit) {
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
                val q = query.trim()
                val shown = Launchables.search(apps, q)
                LazyColumn(Modifier.fillMaxWidth()) {
                    items(shown, key = { it.pkg }) { app ->
                        ListItem(
                            headlineContent = { Text(app.label) },
                            leadingContent = { PickerIcon(app.pkg, icons, 36.dp) },
                            modifier = Modifier.clickable { onPick(app.pkg) },
                        )
                    }
                }
            }
        }
    }
}

internal fun openAppInfo(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
    }
}

private fun openSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        toast(context, "Couldn't open Settings")
    }
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

private const val DEMO_MS = 4200

/** Side Home's mark on its tile in the demo: Foldate's blue. */
private val TILE_MARK = Color(0xFF4353F0)

/** From this width the Side Home card puts its picture beside the words. */
private val WIDE_CARD = 560.dp

/** The inner screen's width over its height, near enough for a picture. */
private const val SCREEN_ASPECT = 1.2f
