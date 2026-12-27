// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.widget.RemoteViews
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import app.foldate.motion.dayOf
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.IconCache
import app.foldate.widgets.own.Face
import app.foldate.widgets.own.Family
import app.foldate.widgets.own.Kind
import app.foldate.widgets.own.LookRow
import app.foldate.widgets.own.OwnPreview
import app.foldate.widgets.own.OwnSource
import app.foldate.widgets.own.OwnSpec
import app.foldate.widgets.own.WidgetGround
import java.util.Calendar
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class WidgetsOf(val pkg: String, val label: String, val widgets: List<Choice>)

private class Choice(val info: AppWidgetProviderInfo, val label: String)

/** Foldate's own widgets, live, and below them every other widget on the phone, by app. [cover]: they're for the cover screen. */
@Composable
internal fun WidgetPicker(
    feed: WidgetFeed, store: WidgetStore, icons: IconCache, cover: Boolean, onOwn: (Kind, Face) -> Unit, onLook: () -> Unit,
    onPick: (AppWidgetProviderInfo) -> Unit, onClose: () -> Unit,
) {
    val context = LocalContext.current
    val all by produceState<List<WidgetsOf>?>(null) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            feed.available().groupBy { it.provider.packageName }.map { (pkg, widgets) ->
                val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
                WidgetsOf(pkg, label, widgets.map { Choice(it, runCatching { it.loadLabel(pm) }.getOrNull().orEmpty().ifBlank { label }) })
            }.sortedBy { it.label.lowercase() }
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val shown = remember(all, query) {
        val q = query.trim()
        if (q.isEmpty()) all else all?.mapNotNull { app ->
            if (app.label.contains(q, ignoreCase = true)) return@mapNotNull app
            app.widgets.filter { it.label.contains(q, ignoreCase = true) }.takeIf { it.isNotEmpty() }?.let { WidgetsOf(app.pkg, app.label, it) }
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.padding(start = 8.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(FoldIcons.Back, "Back") }
                Text("Add a widget", style = MaterialTheme.typography.headlineSmall)
            }
            OutlinedTextField(
                query, { query = it }, label = { Text("Search widgets") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            val list = shown
            val own = remember(query, cover) { kinds(query.trim(), cover) }
            when {
                own.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (query.isBlank()) item(key = "looks") { LookRow(store, Modifier.padding(top = 4.dp, bottom = 12.dp), onLook) }
                    own.groupBy { it.family }.forEach { (family, kinds) ->
                        item(key = family.name) { Gallery(feed.own, family, kinds, cover, onOwn) }
                    }
                    if (list == null || list.isNotEmpty()) {
                        item(key = "apps") { Text("From your apps", Modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium) }
                    }
                    if (list == null) item(key = "wait") { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                    val before = own.groupBy { it.family }.size + if (query.isBlank()) 2 else 1
                    itemsIndexed(list.orEmpty(), key = { _, app -> app.pkg }) { i, app ->
                        val expanded = open == app.pkg || (query.isNotBlank() && list.orEmpty().size <= 4)
                        AppWidgets(app, icons, expanded, onToggle = {
                            open = if (expanded) null else app.pkg
                            // Its widgets open below it, which may be off the screen.
                            if (!expanded) scope.launch { scroll.animateScrollToItem(before + i) }
                        }, onPick)
                    }
                }
                list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                list.isEmpty() -> Hint("No widgets called “${query.trim()}”", Modifier.padding(24.dp))
                else -> LazyColumn(Modifier.fillMaxSize(), scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
                    itemsIndexed(list, key = { _, app -> app.pkg }) { i, app ->
                        val expanded = open == app.pkg || list.size <= 4
                        AppWidgets(app, icons, expanded, onToggle = {
                            open = if (expanded) null else app.pkg
                            if (!expanded) scope.launch { scroll.animateScrollToItem(i) }
                        }, onPick)
                    }
                }
            }
        }
    }
}

/** Foldate's widgets that match [query]. Pairs open with a tap, so they aren't for the cover screen, which ignores touch. */
private fun kinds(query: String, cover: Boolean): List<Kind> = Kind.entries.filter { kind ->
    !(cover && kind == Kind.PAIRS) && (query.isEmpty() || listOf(kind.label, kind.about, "Foldate").any { it.contains(query, ignoreCase = true) })
}

/** Widgets of one kind of use, as they'd look on a home screen. */
@Composable
private fun Gallery(source: OwnSource, family: Family, kinds: List<Kind>, cover: Boolean, onPick: (Kind, Face) -> Unit) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp)) {
        Text(family.label, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleMedium)
        Hint(family.about, Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp))
        WidgetGround(cover, Modifier.fillMaxWidth(), corner = 28.dp) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                val across = if (maxWidth >= 600.dp) 8 else 4
                // A little less than all of it: each width is rounded to whole pixels, and together they mustn't come out wider.
                val cell = min((maxWidth - 2.dp - GALLERY_GAP * (across - 1)) / across, 88.dp)
                FlowRow(
                    Modifier.width(cell * across + GALLERY_GAP * (across - 1) + 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(GALLERY_GAP), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    kinds.forEachIndexed { i, kind ->
                        // An odd one out would leave a hole, so the first is a wide one then.
                        val wide = if (i == 0 && kinds.size % 2 == 1) kind.faces.firstOrNull { it.w == 4 && it.h == 2 } else null
                        val face = wide ?: kind.faces.first { it.w == 2 }
                        val w = cell * face.w + GALLERY_GAP * (face.w - 1)
                        val placed = remember(face) { PlacedWidget(0, OwnSpec.PROVIDER, face.w, face.h, own = OwnSpec(kind, face, day = dayOf(Calendar.getInstance()) + 23)) }
                        Column(
                            Modifier
                                .width(w)
                                .clip(RoundedCornerShape(20.dp))
                                .clickable(role = Role.Button, onClickLabel = "Choose") { onPick(kind, face) }
                                .padding(bottom = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OwnPreview(source, placed, Modifier.size(w, cell * face.h + GALLERY_GAP * (face.h - 1)))
                            Text(kind.label, color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppWidgets(app: WidgetsOf, icons: IconCache, expanded: Boolean, onToggle: () -> Unit, onPick: (AppWidgetProviderInfo) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 12.dp, vertical = 3.dp).clip(RoundedCornerShape(20.dp)).background(if (expanded) c.surfaceContainerLow else c.background)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onToggle).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AppPicture(app.pkg, icons, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Hint(if (app.widgets.size == 1) "1 widget" else "${app.widgets.size} widgets")
            }
            Icon(FoldIcons.ChevronRight, null, Modifier.size(18.dp).rotate(if (expanded) 90f else 0f), tint = c.onSurfaceVariant)
        }
        AnimatedVisibility(expanded) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) { app.widgets.forEach { WidgetCard(it, app.pkg, icons) { onPick(it.info) } } }
        }
    }
}

@Composable
private fun WidgetCard(choice: Choice, pkg: String, icons: IconCache, onPick: () -> Unit) {
    val density = LocalDensity.current.density
    val info = choice.info
    val w = WidgetGrid.span(info.targetCellWidth, info.minWidth / density, WidgetGrid.COLUMNS)
    val h = WidgetGrid.span(info.targetCellHeight, info.minHeight / density, WidgetGrid.MAX_ROWS)
    Column(
        Modifier
            .width(170.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClickLabel = "Add", onClick = onPick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { WidgetPicture(info, pkg, icons, w, h) }
        Text(choice.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Hint("$w × $h")
    }
}

/** What the widget looks like: its app's picture of it, or the widget itself with nothing in it, or just the app's icon. */
@Composable
private fun WidgetPicture(info: AppWidgetProviderInfo, pkg: String, icons: IconCache, w: Int, h: Int) {
    val context = LocalContext.current
    val picture by produceState<Pair<Boolean, ImageBitmap?>>(false to null, info.provider) {
        value = true to withContext(Dispatchers.IO) {
            runCatching {
                val d = info.loadPreviewImage(context, 0) ?: return@runCatching null
                val scale = minOf(1f, PICTURE_PX / maxOf(d.intrinsicWidth, d.intrinsicHeight, 1))
                d.toBitmap((d.intrinsicWidth * scale).roundToInt().coerceAtLeast(1), (d.intrinsicHeight * scale).roundToInt().coerceAtLeast(1)).asImageBitmap()
            }.getOrNull()
        }
    }
    val (ready, bitmap) = picture
    when {
        !ready -> Unit
        bitmap != null -> Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        info.previewLayout != 0 -> {
            // At its real size, drawn smaller.
            val wide = 84.dp * w
            val high = 84.dp * h
            val scale = minOf(146.dp / wide, 120.dp / high, 1f)
            Box(Modifier.size(wide * scale, high * scale), contentAlignment = Alignment.Center) {
                AndroidView(
                    factory = { ctx ->
                        AppWidgetHostView(ctx).apply {
                            setAppWidget(0, info)
                            setPadding(0, 0, 0, 0)
                            updateAppWidget(RemoteViews(info.provider.packageName, info.previewLayout))
                        }
                    },
                    modifier = Modifier.requiredSize(wide, high).graphicsLayer { scaleX = scale; scaleY = scale },
                )
                // It's only a picture: the card is what's pressed.
                Box(Modifier.fillMaxSize().clickable(enabled = false) {})
            }
        }
        else -> AppPicture(pkg, icons, 56.dp)
    }
}

@Composable
private fun AppPicture(pkg: String, icons: IconCache, size: Dp) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(null, pkg, px) { value = icons.load(pkg, px) }
    Box(Modifier.size(size)) { bitmap?.let { Image(it, null, Modifier.fillMaxSize()) } }
}

private const val PICTURE_PX = 480f
private val GALLERY_GAP = 10.dp
