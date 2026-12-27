// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import app.foldate.split.AppPair
import app.foldate.ui.FoldIcons
import app.foldate.widgets.own.OwnView
import kotlin.math.roundToInt

/** Keeps the widgets' views while a list scrolls them out of sight and back. */
class HeldWidgets {
    internal val views = HashMap<Int, OnGrid>()
}

/** [all] after the widgets in [before] (the ones this half shows) became [after]: the others keep their places. */
internal fun withChanges(all: List<PlacedWidget>, before: List<PlacedWidget>, after: List<PlacedWidget>): List<PlacedWidget> {
    val shown = before.map { it.id }.toSet()
    val next = after.iterator()
    return all.mapNotNull { if (it.id !in shown) it else if (next.hasNext()) next.next() else null } + next.asSequence()
}

/**
 * Widgets in a grid of four across. While [editing], they can be dragged into another order, resized by the corner and
 * removed; otherwise they work as on any home screen, and [onHold] is a long press on one. A tap on one of Foldate's own may
 * open an app ([onOpen]) or a pair ([onPair]); other apps' widgets open what they like themselves.
 */
@Composable
fun WidgetBoard(
    feed: WidgetFeed,
    widgets: List<PlacedWidget>,
    held: HeldWidgets,
    editing: Boolean,
    onHold: () -> Unit,
    onChange: (List<PlacedWidget>) -> Unit,
    modifier: Modifier = Modifier,
    onOpen: (Intent) -> Unit = {},
    onPair: (AppPair) -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val hold by rememberUpdatedState(onHold)
    val commit by rememberUpdatedState(onChange)
    val open by rememberUpdatedState(onOpen)
    val openPair by rememberUpdatedState(onPair)
    var list by remember(widgets) { mutableStateOf(widgets) }
    var moving by remember { mutableStateOf<Int?>(null) }
    var at by remember { mutableStateOf(Offset.Zero) }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cellW = (maxWidth - GAP * (WidgetGrid.COLUMNS - 1)) / WidgetGrid.COLUMNS
        val cellH = min(cellW, MAX_CELL_H)
        val stepX = with(density) { (cellW + GAP).toPx() }
        val stepY = with(density) { (cellH + GAP).toPx() }
        val cells = remember(list) { WidgetGrid.pack(list) }
        val spots = remember(cells) { WidgetGrid.centered(cells) }
        val rows = WidgetGrid.rows(cells)
        Box(Modifier.fillMaxWidth().height(if (rows == 0) 0.dp else cellH * rows + GAP * (rows - 1))) {
            list.forEachIndexed { index, widget ->
                key(widget.id) {
                    val cell = cells[index]
                    val home = spots[index].let { IntOffset((it.x * stepX).roundToInt(), (it.y * stepY).roundToInt()) }
                    val mine = moving == widget.id
                    val spot by animateIntOffsetAsState(
                        if (mine) IntOffset(at.x.roundToInt(), at.y.roundToInt()) else home,
                        if (mine || !editing) snap() else spring(dampingRatio = 0.82f, stiffness = 500f),
                        label = "widget",
                    )
                    Box(
                        Modifier
                            .offset { spot }
                            .zIndex(if (mine) 1f else 0f)
                            .size(cellW * cell.w + GAP * (cell.w - 1), cellH * cell.h + GAP * (cell.h - 1))
                            .graphicsLayer { if (mine) { scaleX = 1.04f; scaleY = 1.04f; alpha = 0.92f } },
                    ) {
                        val own = widget.own
                        val info = remember(widget.id) { if (own == null) feed.info(widget.id) else null }
                        AndroidView<View>(
                            factory = {
                                held.views.getOrPut(widget.id) { feed.view(context, widget) }.view.also { v -> (v.parent as? ViewGroup)?.removeView(v) }
                            },
                            update = {
                                val on = it as OnGrid
                                on.placed = widget
                                on.onHold = { hold() }
                                if (on is OwnView) {
                                    on.onOpen = { intent -> open(intent) }
                                    on.onPair = { pair -> openPair(pair) }
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (info == null && own == null) {
                            Box(Modifier.fillMaxSize().clip(SHAPE).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                                Text("This widget isn’t available right now", Modifier.padding(12.dp), color = Color.White, fontSize = 13.sp)
                            }
                        }
                        if (editing) {
                            fun change(next: PlacedWidget) {
                                list = list.map { if (it.id == next.id) next else it }
                                commit(list)
                            }
                            fun shift(by: Int): Boolean {
                                val from = list.indexOfFirst { it.id == widget.id }
                                val to = from + by
                                if (to !in list.indices) return false
                                list = list.toMutableList().apply { add(to, removeAt(from)) }
                                commit(list)
                                return true
                            }
                            fun sized(w: Int, h: Int): Boolean {
                                val next = widget.sized(w, h)
                                if (next.w != w || next.h != h) return false
                                change(next)
                                return true
                            }
                            // The last one it changed places with: not again until it has left it, or big and small ones
                            // would go back and forth.
                            var swapped by remember { mutableStateOf<Int?>(null) }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .border(2.dp, Color.White.copy(alpha = 0.85f), SHAPE)
                                    .semantics {
                                        contentDescription = "${own?.kind?.label ?: info?.loadLabel(context.packageManager) ?: "Widget"}, ${widget.w} by ${widget.h}"
                                        customActions = listOf(
                                            CustomAccessibilityAction("Move earlier") { shift(-1) },
                                            CustomAccessibilityAction("Move later") { shift(1) },
                                            CustomAccessibilityAction("Wider") { sized(widget.w + 1, widget.h) },
                                            CustomAccessibilityAction("Narrower") { sized(widget.w - 1, widget.h) },
                                            CustomAccessibilityAction("Taller") { sized(widget.w, widget.h + 1) },
                                            CustomAccessibilityAction("Shorter") { sized(widget.w, widget.h - 1) },
                                        )
                                    }
                                    // Also restarted by a change to the list, or it would go on moving things in the old one.
                                    .pointerInput(widget.id, widgets, stepX, stepY) {
                                        detectDragGestures(
                                            onDragStart = {
                                                val now = WidgetGrid.centered(WidgetGrid.pack(list))[list.indexOfFirst { it.id == widget.id }]
                                                at = Offset(now.x * stepX, now.y * stepY)
                                                moving = widget.id
                                                swapped = null
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDragEnd = { moving = null; commit(list) },
                                            onDragCancel = { moving = null; commit(list) },
                                        ) { change, by ->
                                            change.consume()
                                            at += by
                                            val from = list.indexOfFirst { it.id == widget.id }
                                            val packed = WidgetGrid.pack(list)
                                            val now = WidgetGrid.centered(packed)
                                            val x = at.x / stepX + now[from].w / 2f
                                            val y = at.y / stepY + now[from].h / 2f
                                            val to = WidgetGrid.at(now, x, y) ?: if (y >= WidgetGrid.rows(packed)) list.lastIndex else from
                                            if (to == from) swapped = null
                                            else if (list[to].id != swapped) {
                                                swapped = list[to].id
                                                list = list.toMutableList().apply { add(to, removeAt(from)) }
                                            }
                                        }
                                    },
                            )
                            RoundButton(FoldIcons.Close, "Remove", Modifier.align(Alignment.TopStart)) {
                                list = list.filter { it.id != widget.id }
                                held.views.remove(widget.id)
                                commit(list)
                                feed.remove(widget)
                            }
                            if (own != null || info?.hasSettings == true) {
                                RoundButton(FoldIcons.Edit, "Widget settings", Modifier.align(Alignment.TopEnd)) {
                                    context.startActivity(WidgetPickerActivity.settings(context, widget.id))
                                }
                            }
                            Text(
                                widget.half.label,
                                color = Color.White,
                                fontSize = 11.sp,
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.66f))
                                    .clickable(role = Role.Button, onClickLabel = "Change which half") {
                                        change(widget.copy(half = WidgetHalf.entries[(widget.half.ordinal + 1) % WidgetHalf.entries.size]))
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(44.dp)
                                    .pointerInput(widget.id, widgets, stepX, stepY) {
                                        var pulled = Offset.Zero
                                        var from = widget
                                        detectDragGestures(
                                            onDragStart = {
                                                pulled = Offset.Zero
                                                from = list.first { it.id == widget.id }
                                            },
                                            onDragEnd = { commit(list) },
                                            onDragCancel = { commit(list) },
                                        ) { change, by ->
                                            change.consume()
                                            pulled += by
                                            val now = list.first { it.id == widget.id }
                                            val next = now.sized((from.w + pulled.x / stepX).roundToInt(), (from.h + pulled.y / stepY).roundToInt())
                                            if (now != next) {
                                                list = list.map { if (it.id == widget.id) next else it }
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.BottomEnd,
                            ) {
                                Box(Modifier.padding(5.dp).size(20.dp).clip(CircleShape).background(Color.White).border(5.dp, Color(0xFF4C6FFF), CircleShape))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.size(40.dp).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(13.dp))
        }
    }
}

private val GAP: Dp = 10.dp
private val MAX_CELL_H: Dp = 92.dp
private val SHAPE = RoundedCornerShape(22.dp)
