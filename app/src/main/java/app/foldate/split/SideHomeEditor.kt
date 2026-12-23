// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.foldate.split

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.motion.Amount
import app.foldate.motion.CoverColor
import app.foldate.ui.ChoiceBlock
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.IconCache
import app.foldate.ui.LinkRow
import app.foldate.ui.PageColumn
import app.foldate.ui.Pill
import app.foldate.ui.PictureBox
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SettingRow
import app.foldate.ui.SwitchRow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which list of apps is being chosen. */
private enum class Choosing(val title: String) { PICKED("Apps in Side Home"), HIDDEN("Hide apps"), DOCK("Apps in the dock") }

/** Customize Side Home: a live picture of it, and everything that can be changed. Changes apply at once. */
@Composable
internal fun SideHomeEditor(sideHome: SideHomeSettings, history: SideHistory, launchables: Launchables, icons: IconCache, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val layout by sideHome.layout.collectAsStateWithLifecycle()
    val apps = launchables.current()
    var choosing by rememberSaveable { mutableStateOf<Choosing?>(null) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The half of the inner screen it will really have, as wide as it's tall enough to be read.
        if (maxWidth >= 620.dp) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(300.dp).fillMaxHeight().padding(start = 24.dp, top = 8.dp, bottom = 24.dp)) {
                    EditorHeader(onClose)
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Preview(layout, launchables, icons) }
                }
                PageColumn(Modifier.weight(1f), padding = PaddingValues(start = 20.dp, end = 24.dp, top = 20.dp, bottom = 32.dp)) {
                    Controls(sideHome, history, layout, apps, icons) { choosing = it }
                }
            }
        } else {
            PageColumn {
                EditorHeader(onClose)
                Box(Modifier.fillMaxWidth().height(360.dp), contentAlignment = Alignment.Center) { Preview(layout, launchables, icons) }
                Controls(sideHome, history, layout, apps, icons) { choosing = it }
            }
        }
    }

    choosing?.let { what ->
        val chosen = when (what) {
            Choosing.PICKED -> layout.picked
            Choosing.HIDDEN -> layout.hidden
            Choosing.DOCK -> layout.dockApps
        }
        AppsPicker(what.title, apps, chosen, icons, max = if (what == Choosing.DOCK) SideLayout.MAX_DOCK else Int.MAX_VALUE, onDismiss = { choosing = null }) { next ->
            val now = sideHome.layout.value
            sideHome.setLayout(
                when (what) {
                    Choosing.PICKED -> now.copy(picked = next)
                    Choosing.HIDDEN -> now.copy(hidden = next)
                    Choosing.DOCK -> now.copy(dockApps = next)
                },
            )
        }
    }
}

@Composable
private fun EditorHeader(onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        IconButton(onClick = onClose) { Icon(FoldIcons.Back, "Back") }
        Text("Side Home", style = MaterialTheme.typography.headlineMedium)
    }
}

/** Side Home itself, at the size it has in one half of the Fold 8, drawn smaller. Touching it does nothing. */
@Composable
private fun Preview(layout: SideLayout, launchables: Launchables, icons: IconCache) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val scale = minOf(maxWidth / HALF_W, maxHeight / HALF_H)
        Box(
            Modifier
                .size(HALF_W * scale, HALF_H * scale)
                .border(3.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp))
                .padding(3.dp)
                .clip(RoundedCornerShape(21.dp))
                .clearAndSetSemantics { contentDescription = "Preview of Side Home" },
            contentAlignment = Alignment.TopStart,
        ) {
            Box(
                Modifier
                    .graphicsLayer { transformOrigin = TransformOrigin.Center; scaleX = scale; scaleY = scale }
                    .align(Alignment.Center)
                    .requiredSize(HALF_W, HALF_H),
            ) {
                SideHomeScreen(
                    apps = launchables, icons = icons, layout = layout, revealed = true,
                    suggestions = { installed -> installed.sorted().take(SideLayout.MAX_DOCK) }, suggestionsReady = true,
                    previous = null, other = null, canSwap = false, canFullScreen = false,
                    onOpen = {}, onBack = {}, onFullOther = {}, onSwap = {}, preview = true,
                )
            }
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                },
            )
        }
    }
}

@Composable
private fun Controls(
    sideHome: SideHomeSettings,
    history: SideHistory,
    layout: SideLayout,
    apps: List<Launchable>?,
    icons: IconCache,
    onChoose: (Choosing) -> Unit,
) {
    fun change(next: SideLayout) = sideHome.setLayout(next)
    Layouts(sideHome, layout)

    Section(title = "Arrangement") {
        ChoiceBlock("Apps as", SideArrange.entries, layout.arrange, { it.label }) { change(layout.copy(arrange = it)) }
        RowDivider()
        ChoiceBlock("Icon size", SideIcons.entries, layout.icons, { it.label }) { change(layout.copy(icons = it)) }
        if (layout.arrange == SideArrange.GRID) {
            RowDivider()
            ChoiceBlock("Icons in a row", SideLayout.COLUMNS, layout.columns, { if (it == 0) "Auto" else "$it" }) { change(layout.copy(columns = it)) }
            RowDivider()
            SwitchRow("App names", layout.labels) { change(layout.copy(labels = it)) }
        }
        RowDivider()
        ChoiceBlock("Search bar", SidePlace.entries, layout.search, { it.label }) { change(layout.copy(search = it)) }
    }

    Section(title = "Apps") {
        ChoiceBlock("Show", SideShow.entries, layout.show, { it.label }) { change(layout.copy(show = it)) }
        if (layout.show == SideShow.MINE) {
            Chosen(layout.picked, apps, icons, "Choose apps", { onChoose(Choosing.PICKED) }) { change(sideHome.layout.value.copy(picked = it)) }
        } else {
            RowDivider()
            LinkRow(
                "Hide apps",
                subtitle = when (val n = layout.hidden.size) {
                    0 -> "None hidden. Searching still finds hidden apps."
                    1 -> "1 app hidden. Searching still finds it."
                    else -> "$n apps hidden. Searching still finds them."
                },
            ) { onChoose(Choosing.HIDDEN) }
        }
        RowDivider()
        ChoiceBlock(
            "Dock", SideDock.entries, layout.dock, { it.label },
            subtitle = "The row at the bottom. Suggestions are apps you've opened beside the other one before.",
        ) { change(layout.copy(dock = it)) }
        if (layout.dock == SideDock.MINE) {
            Chosen(layout.dockApps, apps, icons, "Choose up to ${SideLayout.MAX_DOCK}", { onChoose(Choosing.DOCK) }) {
                change(sideHome.layout.value.copy(dockApps = it))
            }
        }
        RowDivider()
        var remembers by remember { mutableStateOf(!history.isEmpty()) }
        SettingRow(
            "Forget opened apps",
            subtitle = if (remembers) {
                "Side Home remembers the apps you open from it, for suggestions. The list stays on this phone."
            } else {
                "Nothing remembered."
            },
        ) {
            TextButton(onClick = { history.clear(); remembers = false }, enabled = remembers) { Text("Clear") }
        }
    }

    Background(sideHome, layout)
}

/** Places to start from, and the user's own. */
@Composable
private fun Layouts(sideHome: SideHomeSettings, layout: SideLayout) {
    val saved by sideHome.saved.collectAsStateWithLifecycle()
    var naming by rememberSaveable { mutableStateOf(false) }
    Section(title = "Layouts", footer = "Foldate's layouts change the arrangement. Yours bring back everything: the apps and the background too.") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SideLayout.PRESETS.forEach { p ->
                    Pill(p.name, layout.arrangedLike(p) == layout && saved.none { it == layout }) { sideHome.setLayout(layout.arrangedLike(p).copy(name = "")) }
                }
            }
            if (saved.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    saved.forEach { mine ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Pill(mine.name, mine == layout) { sideHome.setLayout(mine) }
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).clickable(onClickLabel = "Delete ${mine.name}", role = Role.Button) { sideHome.forget(mine.name) },
                                contentAlignment = Alignment.Center,
                            ) { Icon(FoldIcons.Close, "Delete ${mine.name}", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
            FilledTonalButton(onClick = { naming = true }) { Text("Save this layout") }
        }
    }
    if (naming) {
        var name by rememberSaveable { mutableStateOf(layout.name) }
        fun save() {
            if (name.isBlank()) return
            sideHome.saveAs(name)
            naming = false
        }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save this layout") },
            text = {
                // The keyboard's own key saves too: a floating keyboard can cover the button.
                OutlinedTextField(
                    name, { name = it.take(24).replace("\n", "") }, label = { Text("Name") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { save() }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Background(sideHome: SideHomeSettings, layout: SideLayout) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val box = remember { PictureBox(context, SideHomeSettings.PICTURES) }
    var adding by remember { mutableStateOf(false) }
    fun change(next: SideLayout) = sideHome.setLayout(next)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        adding = true
        scope.launch {
            box.add(listOf(uri)).firstOrNull()?.let { change(sideHome.layout.value.copy(picture = it, back = SideBack.PICTURE)) }
            adding = false
        }
    }
    // Copies that neither this layout nor a saved one uses go at once, but never while a new one is being added.
    val saved by sideHome.saved.collectAsStateWithLifecycle()
    LaunchedEffect(layout.picture, saved, adding) {
        if (!adding) withContext(Dispatchers.IO) { box.keepOnly(sideHome.picturesInUse()) }
    }
    Section(title = "Background") {
        ChoiceBlock("Behind the apps", SideBack.entries, layout.back, { it.label }) { change(layout.copy(back = it)) }
        if (layout.back == SideBack.COLORS) {
            CoverColor(layout.color) { change(layout.copy(color = it)) }
        } else {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(
                        enabled = !adding,
                        onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    ) { Text(if (layout.picture == null) "Choose a picture" else "Change picture") }
                    if (adding) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
                Hint(
                    "Android doesn't let apps read your wallpaper. To match it, choose the same picture here. Foldate keeps " +
                        "its own copy, on this phone only.",
                )
            }
            if (layout.picture != null) {
                RowDivider()
                SwitchRow("One picture across both halves", layout.spread, subtitle = "Each half shows its part of it, like a wallpaper.") {
                    change(layout.copy(spread = it))
                }
                Amount("Darker", layout.dim, "As it is", "Nearly black") { change(layout.copy(dim = it)) }
                Amount("Blur", layout.blur, "Sharp", "Very soft") { change(layout.copy(blur = it)) }
            }
        }
    }
}

/** The apps chosen for a place, in order. Touch and hold one to move it. */
@Composable
private fun Chosen(
    pkgs: List<String>, apps: List<Launchable>?, icons: IconCache, button: String, onChoose: () -> Unit, onChange: (List<String>) -> Unit,
) {
    val byPkg = remember(apps) { apps.orEmpty().associateBy { it.pkg } }
    val there = pkgs.filter { it in byPkg }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (there.isNotEmpty()) {
            OrderGrid(there, { byPkg[it]?.label ?: it }, icons, onChange)
            if (there.size > 1) Hint("Touch and hold an app to move it.")
        }
        FilledTonalButton(onClick = onChoose) { Text(button) }
    }
}

/** Icons in a grid that can be dragged into another order. */
@Composable
private fun OrderGrid(pkgs: List<String>, label: (String) -> String, icons: IconCache, onChange: (List<String>) -> Unit) {
    val haptics = LocalHapticFeedback.current
    var order by remember(pkgs) { mutableStateOf(pkgs) }
    var held by remember { mutableStateOf<String?>(null) }
    var at by remember { mutableStateOf(Offset.Zero) }
    val commit by rememberUpdatedState(onChange)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / CELL_W).toInt().coerceAtLeast(1)
        val cell = maxWidth / columns
        val cellW = with(LocalDensity.current) { cell.toPx() }
        val cellH = with(LocalDensity.current) { CELL_H.toPx() }
        val rows = (order.size + columns - 1) / columns
        fun place(i: Int) = Offset(i % columns * cellW, i / columns * cellH)
        Box(Modifier.fillMaxWidth().height(CELL_H * rows)) {
            order.forEach { pkg ->
                key(pkg) {
                    val i = order.indexOf(pkg)
                    val moving = held == pkg
                    val home = place(i).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) }
                    val spot by animateIntOffsetAsState(
                        if (moving) IntOffset(at.x.roundToInt(), at.y.roundToInt()) else home,
                        if (moving) snap() else spring(dampingRatio = 0.8f, stiffness = 500f),
                        label = "spot",
                    )
                    fun shift(by: Int): Boolean {
                        val now = order.indexOf(pkg)
                        val to = now + by
                        if (to !in order.indices) return false
                        order = order.toMutableList().apply { add(to, removeAt(now)) }
                        commit(order)
                        return true
                    }
                    Column(
                        Modifier
                            .offset { spot }
                            .zIndex(if (moving) 1f else 0f)
                            .width(cell)
                            .height(CELL_H)
                            .graphicsLayer { if (moving) { scaleX = 1.12f; scaleY = 1.12f } }
                            .semantics(mergeDescendants = true) {
                                contentDescription = label(pkg)
                                customActions = listOf(
                                    CustomAccessibilityAction("Move earlier") { shift(-1) },
                                    CustomAccessibilityAction("Move later") { shift(1) },
                                )
                            }
                            // Also restarted by a change to the list, or it would go on moving things in the old one.
                            .pointerInput(pkg, pkgs, columns, cellW) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        at = place(order.indexOf(pkg))
                                        held = pkg
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragEnd = {
                                        held = null
                                        commit(order)
                                    },
                                    onDragCancel = {
                                        held = null
                                        order = pkgs
                                    },
                                ) { change, by ->
                                    change.consume()
                                    at += by
                                    val col = ((at.x + cellW / 2) / cellW).toInt().coerceIn(0, columns - 1)
                                    val row = ((at.y + cellH / 2) / cellH).toInt().coerceAtLeast(0)
                                    val to = (row * columns + col).coerceIn(0, order.lastIndex)
                                    val from = order.indexOf(pkg)
                                    if (to != from) order = order.toMutableList().apply { add(to, removeAt(from)) }
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PickerIcon(pkg, icons, 46.dp)
                        Text(
                            label(pkg),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Ticks for any number of apps. New ones go to the end; the order of the rest stays. */
@Composable
private fun AppsPicker(
    title: String, apps: List<Launchable>?, chosen: List<String>, icons: IconCache, max: Int, onDismiss: () -> Unit, onChange: (List<String>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    // The ones chosen when it opened come first, so they're easy to find; they don't jump about while you tick.
    val first = remember { chosen.toSet() }
    // Apps no longer installed don't count towards the most allowed.
    val there = remember(apps, chosen) { apps.orEmpty().map { it.pkg }.toSet().let { all -> chosen.filter { it in all } } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.85f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text("Done") }
            }
            OutlinedTextField(query, { query = it }, label = { Text("Search apps") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            if (apps == null) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                val shown = remember(apps, query) { Launchables.search(apps, query).let { l -> if (query.isBlank()) l.sortedBy { it.pkg !in first } else l } }
                LazyColumn(Modifier.fillMaxWidth()) {
                    items(shown, key = { it.pkg }) { app ->
                        val on = app.pkg in there
                        val full = !on && there.size >= max
                        ListItem(
                            headlineContent = { Text(app.label) },
                            leadingContent = { PickerIcon(app.pkg, icons, 36.dp) },
                            trailingContent = { Checkbox(on, null, enabled = !full) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .toggleable(on, enabled = !full, role = Role.Checkbox) { want -> onChange(if (want) there + app.pkg else there - app.pkg) },
                        )
                    }
                }
            }
        }
    }
}

/** One half of the Fold 8's inner screen, as Side Home gets it. */
private val HALF_W: Dp = 400.dp
private val HALF_H: Dp = 700.dp
private val CELL_W = 74.dp
private val CELL_H = 74.dp
