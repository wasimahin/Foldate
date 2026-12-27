// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets

import android.content.ComponentName
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.AppContainer
import app.foldate.ui.ChoiceBlock
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.LinkRow
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.widgets.own.OwnIcon
import app.foldate.widgets.own.lookName

/** In a Customize page: the widgets in one place, to add to, resize and remove. */
@Composable
fun WidgetSection(
    container: AppContainer,
    widgets: List<PlacedWidget>,
    place: WidgetPlace,
    footer: String,
    most: Int = Int.MAX_VALUE,
    title: String? = "Widgets",
    extra: (@Composable () -> Unit)? = null,
    onChange: (List<PlacedWidget>) -> Unit,
) {
    val context = LocalContext.current
    Section(title = title, footer = footer) {
        widgets.forEachIndexed { i, widget ->
            if (i > 0) RowDivider(66.dp)
            WidgetRow(
                container, widget, place,
                onUp = if (i == 0) null else { { onChange(widgets.toMutableList().apply { add(i - 1, removeAt(i)) }) } },
                onEdit = { next -> onChange(widgets.map { if (it.id == widget.id) next else it }) },
                onRemove = {
                    onChange(widgets - widget)
                    container.widgetFeed.remove(widget)
                },
            )
        }
        if (widgets.any { it.own != null }) {
            val look by container.widgets.look.collectAsStateWithLifecycle()
            val saved by container.widgets.savedLooks.collectAsStateWithLifecycle()
            RowDivider()
            LinkRow("Look of Foldate's widgets", subtitle = lookName(look, saved)) { context.startActivity(WidgetPickerActivity.look(context, place)) }
        }
        if (widgets.isNotEmpty() && extra != null) {
            RowDivider()
            extra()
        }
        if (widgets.isEmpty()) Hint("Foldate's own, such as clocks, folds, countdowns and photos, or any widget from your apps.", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp))
        FilledTonalButton(
            enabled = widgets.size < most,
            onClick = { context.startActivity(WidgetPickerActivity.add(context, place)) },
            modifier = Modifier.padding(16.dp),
        ) { Text(if (widgets.isEmpty()) "Add a widget" else "Add another") }
    }
}

/** One widget: a tap opens its size and place. */
@Composable
private fun WidgetRow(
    container: AppContainer, widget: PlacedWidget, place: WidgetPlace, onUp: (() -> Unit)?, onEdit: (PlacedWidget) -> Unit, onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val halves = place == WidgetPlace.SIDE_HOME
    val own = widget.own
    val info = remember(widget.id) { if (own == null) container.widgetFeed.info(widget.id) else null }
    val pkg = remember(widget.id) { ComponentName.unflattenFromString(widget.provider)?.packageName.orEmpty() }
    val px = with(LocalDensity.current) { 34.dp.roundToPx() }
    val icon by produceState<ImageBitmap?>(null, pkg) { if (own == null) value = container.iconCache.load(pkg, px) }
    var open by rememberSaveable(widget.id) { mutableStateOf(false) }
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = if (open) "Close" else "Change its size") { open = !open }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (own != null) OwnIcon(container.widgetFeed.own, own, cover = !halves, size = 34.dp)
        else Box(Modifier.size(34.dp)) { icon?.let { Image(it, null, Modifier.fillMaxSize()) } }
        Column(Modifier.weight(1f)) {
            Text(own?.kind?.label ?: info?.loadLabel(context.packageManager) ?: "Not available right now", style = MaterialTheme.typography.bodyLarge)
            Hint(if (!halves || widget.half == WidgetHalf.BOTH) "${widget.w} × ${widget.h}" else "${widget.w} × ${widget.h}, ${widget.half.label.lowercase()}")
        }
        Icon(FoldIcons.ChevronRight, null, Modifier.size(18.dp).rotate(if (open) 90f else 0f), tint = tint)
    }
    AnimatedVisibility(open) {
        Column {
            if (own != null) {
                FilledTonalButton(onClick = { context.startActivity(WidgetPickerActivity.settings(context, widget.id)) }, modifier = Modifier.padding(start = 16.dp, top = 4.dp)) {
                    Text("Design and options")
                }
            }
            ChoiceBlock("Width", ((own?.kind?.leastW ?: 1)..WidgetGrid.COLUMNS).toList(), widget.w, { "$it" }) { onEdit(widget.sized(it, widget.h)) }
            ChoiceBlock("Height", (1..(own?.kind?.mostH ?: 4)).toList(), widget.h, { "$it" }) { onEdit(widget.sized(widget.w, it)) }
            if (halves) ChoiceBlock("Show in", WidgetHalf.entries, widget.half, { it.label }) { onEdit(widget.copy(half = it)) }
            FlowRow(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 10.dp)) {
                if (onUp != null) TextButton(onClick = onUp) { Text("Move up") }
                if (info?.hasSettings == true) {
                    TextButton(onClick = { context.startActivity(WidgetPickerActivity.settings(context, widget.id)) }) { Text("Its settings") }
                }
                TextButton(onClick = onRemove) { Text("Remove") }
            }
        }
    }
}
