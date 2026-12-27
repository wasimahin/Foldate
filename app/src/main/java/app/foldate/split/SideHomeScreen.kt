// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.foldate.ui.IconCache
import app.foldate.ui.FoldIcons
import app.foldate.widgets.HeldWidgets
import app.foldate.widgets.PlacedWidget
import app.foldate.widgets.WidgetBoard
import app.foldate.widgets.WidgetFeed
import kotlinx.coroutines.delay

/** Side Home's widgets: [widgets] are the ones this half shows, in order. */
class SideBoard(
    val feed: WidgetFeed,
    val widgets: List<PlacedWidget>,
    val held: HeldWidgets,
    val onChange: (List<PlacedWidget>) -> Unit,
    val onAdd: () -> Unit,
    val onCustomize: () -> Unit,
    /** A tap on one of Foldate's own widgets. */
    val onOpen: (Intent) -> Unit = {},
    val onPair: (AppPair) -> Unit = {},
)

private val Ink = Color.White
private val LabelShadow = Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 8f)

/**
 * Side Home's screen, arranged by [layout]: by default a wash of your wallpaper's colours ([Backdrop]), with a glass
 * search bar at the top, the app grid like a home screen, and a glass dock of suggestions at the bottom, within reach
 * of your thumb. [preview] draws it small in Foldate's settings, clear of the system bars there.
 */
@Composable
fun SideHomeScreen(
    apps: Launchables,
    icons: IconCache,
    layout: SideLayout,
    revealed: Boolean,
    suggestions: (installed: Set<String>) -> List<String>,
    suggestionsReady: Boolean,
    previous: String?,
    other: String?,
    canSwap: Boolean,
    canFullScreen: Boolean,
    onOpen: (Launchable) -> Unit,
    onBack: () -> Unit,
    onFullOther: () -> Unit,
    onSwap: () -> Unit,
    preview: Boolean = false,
    onUpdate: (() -> Unit)? = null,
    board: SideBoard? = null,
) {
    val all = apps.current()
    var query by remember { mutableStateOf("") }
    // The other half's app is already open beside this one, so it isn't offered here. Searching looks through all apps.
    val shown = remember(all, query, layout) {
        val here = all.orEmpty().filter { it.pkg != other }
        if (query.isBlank()) layout.apps(here) else Launchables.search(here, query)
    }
    val byPkg = remember(all) { all.orEmpty().associateBy { it.pkg } }
    // Not the app Back brings back: it has its own button.
    val dock = remember(all, suggestionsReady, layout) {
        layout.dockFrom(all.orEmpty().filter { it.pkg != other }) {
            if (suggestionsReady) suggestions(byPkg.keys - setOfNotNull(previous)).mapNotNull { byPkg[it] } else emptyList()
        }
    }
    val focus = LocalFocusManager.current
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) BackHandler { editing = false }
    fun edit() {
        if (board == null || preview) return
        focus.clearFocus()
        query = ""
        editing = true
    }
    // At the top of the apps, and it scrolls with them. While searching, only the apps are of interest.
    val top: (@Composable () -> Unit)? = if (board == null || query.isNotBlank() || board.widgets.isEmpty()) null else {
        { WidgetBoard(board.feed, board.widgets, board.held, editing, ::edit, board.onChange, Modifier.padding(bottom = 6.dp), board.onOpen, board.onPair) }
    }
    val bottom: (@Composable () -> Unit)? = if (board == null || query.isNotBlank() || editing) null else {
        {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                val some = board.widgets.isNotEmpty()
                Chip(if (some) "Edit widgets" else "Add widgets", leadingApp = null, icon = if (some) FoldIcons.Edit else FoldIcons.Plus, icons = icons) {
                    if (some) edit() else board.onAdd()
                }
            }
        }
    }

    // The whole screen settles in as one piece, then the grid follows.
    val appear by animateFloatAsState(if (revealed) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 420f), label = "appear")

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = appear }
            .pointerInput(board != null) {
                detectTapGestures(onLongPress = if (board == null) null else { _ -> edit() }) {
                    focus.clearFocus()
                    editing = false
                }
            },
    ) {
        Backdrop(layout, preview)
        // A soft shade top and bottom, so the search bar and dock sit on something calm.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.22f), 0.25f to Color.Transparent, 0.75f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.3f))))
        Column(
            Modifier
                .fillMaxSize()
                .then(if (preview) Modifier.padding(vertical = 24.dp) else Modifier.windowInsetsPadding(WindowInsets.safeDrawing))
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            val search = @Composable { SearchBar(query, onChange = { query = it }, onGo = { shown.firstOrNull()?.let(onOpen) }) }
            if (editing && board != null) {
                Row(Modifier.fillMaxWidth().height(50.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Chip("Add", leadingApp = null, icon = FoldIcons.Plus, icons = icons, onClick = board.onAdd)
                    Chip("Customize", leadingApp = null, icon = FoldIcons.Edit, icons = icons, onClick = board.onCustomize)
                    Spacer(Modifier.weight(1f))
                    Chip("Done", leadingApp = null, icon = FoldIcons.Check, icons = icons) { editing = false }
                }
            } else {
                if (layout.search == SidePlace.TOP) search()
                Actions(previous, other, byPkg[other]?.label, canSwap, canFullScreen, icons, onBack, onFullOther, onSwap)
            }
            if (onUpdate != null && query.isBlank() && !editing) {
                Row(Modifier.padding(top = 10.dp)) {
                    Chip("New version of Foldate", leadingApp = null, icon = FoldIcons.Download, icons = icons, onClick = onUpdate)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val open: (Launchable) -> Unit = if (editing) { _ -> editing = false } else onOpen
                Box(Modifier.fillMaxSize()) {
                    if (layout.arrange == SideArrange.LIST) {
                        AppList(shown, layout, icons, revealed, top, bottom, faded = editing, open)
                    } else {
                        AppGrid(shown, layout, icons, revealed, top, bottom, faded = editing, open)
                    }
                }
                if (all != null && shown.isEmpty()) {
                    Text(
                        if (query.isBlank()) "No apps chosen yet. Pick them in Foldate, under Split > Apps." else "No apps called “${query.trim()}”",
                        color = Ink.copy(alpha = 0.85f),
                        style = TextStyle(fontSize = 15.sp, shadow = LabelShadow),
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 40.dp),
                    )
                }
            }
            if (layout.search == SidePlace.BOTTOM && !editing) {
                search()
                Spacer(Modifier.height(12.dp))
            }
            AnimatedVisibility(dock.isNotEmpty() && query.isBlank() && !editing, enter = fadeIn(), exit = fadeOut()) {
                Dock(dock, icons, revealed, onOpen)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** Glass: a light frosted fill with a bright rim on top, like light catching the edge of a pane of glass. */
private fun Modifier.glass(shape: RoundedCornerShape, fill: Float = 0.16f): Modifier = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = fill + 0.06f), Color.White.copy(alpha = fill - 0.04f))))
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.28f))), shape)

@Composable
private fun SearchBar(query: String, onChange: (String) -> Unit, onGo: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Row(
        Modifier.fillMaxWidth().height(50.dp).glass(shape).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(FoldIcons.Search, null, tint = Ink.copy(alpha = 0.9f), modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search apps", color = Ink.copy(alpha = 0.72f), fontSize = 16.sp)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = Ink, fontSize = 16.sp),
                cursorBrush = SolidColor(Ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onGo() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                FoldIcons.Close,
                "Clear",
                tint = Ink.copy(alpha = 0.85f),
                modifier = Modifier.size(18.dp).pointerInput(Unit) { detectTapGestures { onChange("") } },
            )
        }
    }
}

/**
 * Back to the app that was here, swap sides, or give the other app the whole screen. That last one closes Side Home, so
 * it says which app fills the screen and stands apart on the right: on the left, alone, it was taken for a way home.
 */
@Composable
private fun Actions(
    previous: String?,
    other: String?,
    otherName: String?,
    canSwap: Boolean,
    canFullScreen: Boolean,
    icons: IconCache,
    onBack: () -> Unit,
    onFullOther: () -> Unit,
    onSwap: () -> Unit,
) {
    if (previous == null && !canFullScreen && !canSwap) return
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (previous != null) Chip("Back", leadingApp = previous, icon = FoldIcons.Back, icons = icons, onClick = onBack)
        // With Back there too, it's short, so the other app's name still fits.
        if (canSwap) Chip(if (previous == null) "Swap sides" else "Swap", leadingApp = null, icon = FoldIcons.Swap, icons = icons, onClick = onSwap)
        // A long name gives way, never the words after it.
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (canFullScreen && other != null) {
                Chip(" full screen", leadingApp = other, icon = FoldIcons.Expand, icons = icons, name = otherName ?: "Other app", onClick = onFullOther)
            }
        }
    }
}

@Composable
private fun Chip(text: String, leadingApp: String?, icon: ImageVector, icons: IconCache, name: String? = null, onClick: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.6f, stiffness = 700f), label = "chip")
    Row(
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .height(36.dp)
            .glass(RoundedCornerShape(18.dp), fill = 0.14f)
            .pointerInput(onClick) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { onClick() },
                )
            }
            .padding(start = 10.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = Ink, modifier = Modifier.size(16.dp))
        if (leadingApp != null) AppIcon(leadingApp, icons, 20.dp)
        Row(Modifier.weight(1f, fill = false)) {
            if (name != null) {
                Text(
                    name, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
            }
            Text(text, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun AppGrid(
    apps: List<Launchable>, layout: SideLayout, icons: IconCache, revealed: Boolean,
    top: (@Composable () -> Unit)?, bottom: (@Composable () -> Unit)?, faded: Boolean, onOpen: (Launchable) -> Unit,
) {
    val state = rememberLazyGridState()
    LazyVerticalGrid(
        columns = if (layout.columns > 0) GridCells.Fixed(layout.columns) else GridCells.Adaptive((layout.icons.dp + 28).dp),
        state = state,
        contentPadding = PaddingValues(top = 18.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize().fadeEdges(),
    ) {
        if (top != null) item(TOP, span = { GridItemSpan(maxLineSpan) }, contentType = TOP) { top() }
        itemsIndexed(apps, key = { _, a -> a.pkg }) { i, app ->
            Rise(i, revealed, faded) {
                AppTile(app, icons, layout.icons.dp.dp, showLabel = layout.labels, Modifier.fillMaxWidth()) { onOpen(app) }
            }
        }
        if (bottom != null) item(BOTTOM, span = { GridItemSpan(maxLineSpan) }, contentType = BOTTOM) { bottom() }
    }
}

/** One app to a line, for picking by name. */
@Composable
private fun AppList(
    apps: List<Launchable>, layout: SideLayout, icons: IconCache, revealed: Boolean,
    top: (@Composable () -> Unit)?, bottom: (@Composable () -> Unit)?, faded: Boolean, onOpen: (Launchable) -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp), modifier = Modifier.fillMaxSize().fadeEdges()) {
        if (top != null) item(TOP, contentType = TOP) { top() }
        itemsIndexed(apps, key = { _, a -> a.pkg }) { i, app ->
            Rise(i, revealed, faded) {
                var pressed by remember { mutableStateOf(false) }
                val lit by animateFloatAsState(if (pressed) 0.16f else 0f, tween(120), label = "row")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = lit))
                        .pointerInput(app.pkg) {
                            detectTapGestures(
                                onPress = {
                                    pressed = true
                                    tryAwaitRelease()
                                    pressed = false
                                },
                                onTap = { onOpen(app) },
                            )
                        }
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            contentDescription = app.label
                            onClick { onOpen(app); true }
                        }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    AppIcon(app.pkg, icons, (layout.icons.dp * 0.8f).dp)
                    Text(
                        app.label,
                        color = Ink,
                        style = TextStyle(fontSize = (13 + layout.icons.dp / 18).sp, shadow = LabelShadow),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (bottom != null) item(BOTTOM, contentType = BOTTOM) { bottom() }
    }
}

/** Icons scrolling past the top and bottom of the grid fade out rather than being cut off. */
private fun Modifier.fadeEdges(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val edge = 22.dp.toPx() / size.height
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, edge to Color.Black, 1f - edge * 1.6f to Color.Black, 1f to Color.Transparent),
            blendMode = BlendMode.DstIn,
        )
    }

/** Each icon rises a few dp into place, one row after another, the first time the screen appears. */
@Composable
private fun Rise(index: Int, revealed: Boolean, faded: Boolean, content: @Composable () -> Unit) {
    val progress = remember { Animatable(if (index > MAX_STAGGER) 1f else 0f) }
    LaunchedEffect(revealed) {
        if (!revealed || progress.value == 1f) return@LaunchedEffect
        delay(index.coerceAtMost(MAX_STAGGER) * STAGGER_MS)
        progress.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
    }
    val lift = with(LocalDensity.current) { 14.dp.toPx() }
    val strength by animateFloatAsState(if (faded) 0.3f else 1f, tween(200), label = "faded")
    Box(Modifier.graphicsLayer { alpha = progress.value * strength; translationY = (1f - progress.value) * lift }) { content() }
}

@Composable
private fun Dock(apps: List<Launchable>, icons: IconCache, revealed: Boolean, onOpen: (Launchable) -> Unit) {
    val slide = remember { Animatable(0f) }
    LaunchedEffect(revealed) { if (revealed) slide.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 380f)) }
    val lift = with(LocalDensity.current) { 40.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .graphicsLayer { translationY = (1f - slide.value) * lift; alpha = slide.value }
                .widthIn(max = maxWidth)
                .glass(RoundedCornerShape(30.dp), fill = 0.18f)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            apps.forEach { app -> AppTile(app, icons, 56.dp, showLabel = false) { onOpen(app) } }
        }
    }
}

@Composable
private fun AppTile(
    app: Launchable, icons: IconCache, size: Dp, showLabel: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.55f, stiffness = 800f), label = "press")
    Column(
        modifier
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = app.label
                onClick { onClick(); true }
            }
            .pointerInput(app.pkg) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { onClick() },
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) { AppIcon(app.pkg, icons, size) }
        if (showLabel) {
            Text(
                app.label,
                color = Ink,
                style = TextStyle(fontSize = 12.5.sp, shadow = LabelShadow, textAlign = TextAlign.Center),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun AppIcon(pkg: String, icons: IconCache, size: Dp) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(null, pkg, px) { value = icons.load(pkg, px) }
    Box(Modifier.size(size)) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize()) }
    }
}

/** Keys of the grid's first and last rows. No app's package name has a space. */
private const val TOP = "the widgets"
private const val BOTTOM = "the edit button"
private const val MAX_STAGGER = 24
private const val STAGGER_MS = 14L
