// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.AppContainer
import app.foldate.MainActivity
import app.foldate.motion.Countdown
import app.foldate.motion.Pictures
import app.foldate.motion.SlideEvery
import app.foldate.motion.dayOf
import app.foldate.split.AppPicker
import app.foldate.split.PairLauncher
import app.foldate.split.current
import app.foldate.ui.ChoiceBlock
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.LinkRow
import app.foldate.ui.PageColumn
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.widgets.PlacedWidget
import app.foldate.widgets.WidgetGrid
import java.util.Calendar

/** A page with a preview that stays in view, beside the controls or above them, and one button at the top. */
@Composable
private fun EditorPage(
    title: String, done: String, onDone: () -> Unit, onBack: () -> Unit, cover: Boolean, ready: Boolean = true, preview: @Composable BoxScope.() -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    val header = @Composable {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(FoldIcons.Back, "Back") }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            Button(onClick = onDone, enabled = ready) { Text(done) }
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (maxWidth >= 700.dp) {
                Column(Modifier.fillMaxSize()) {
                    header()
                    Row(Modifier.fillMaxSize()) {
                        WidgetGround(cover, Modifier.weight(0.46f).fillMaxHeight().padding(start = 20.dp, bottom = 20.dp), content = preview)
                        PageColumn(Modifier.weight(0.54f), padding = PaddingValues(start = 16.dp, end = 20.dp, bottom = 32.dp), content = controls)
                    }
                }
            } else {
                val tall = maxHeight
                Column(Modifier.fillMaxSize()) {
                    header()
                    WidgetGround(cover, Modifier.fillMaxWidth().padding(horizontal = 16.dp).height((tall * 0.3f).coerceIn(150.dp, 250.dp)), content = preview)
                    PageColumn(Modifier.weight(1f), content = controls)
                }
            }
        }
    }
}

/** The look all of Foldate's own widgets share, tried out on a few of them. */
@Composable
internal fun LookPage(container: AppContainer, cover: Boolean, onClose: () -> Unit) {
    val store = container.widgets
    val look by store.look.collectAsStateWithLifecycle()
    val source = container.widgetFeed.own
    val today = remember { dayOf(Calendar.getInstance()) }
    EditorPage("Look", "Done", onClose, onClose, cover, preview = {
        val all = listOf(
            OwnSpec(Kind.CLOCK, Face.LINE) to (4 to 2), OwnSpec(Kind.FOLDS, Face.COUNT) to (2 to 2), OwnSpec(Kind.BATTERY, Face.BATTERY_RING) to (2 to 2),
        )
        BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            // Side by side in a low space, and as on a home screen in a tall one.
            val tall = maxHeight > maxWidth * 0.8f
            val across = if (tall) 4 else 8
            val cell = min(min(maxWidth / across, maxHeight / if (tall) 4.2f else 2.1f), 84.dp)
            val spots = if (tall) listOf(0 to 0, 0 to 2, 2 to 2) else listOf(0 to 0, 4 to 0, 6 to 0)
            Box(Modifier.size(cell * across, cell * if (tall) 4 else 2)) {
                all.forEachIndexed { i, (spec, size) ->
                    val placed = PlacedWidget(0, OwnSpec.PROVIDER, size.first, size.second, own = spec.copy(day = today + 23))
                    OwnPreview(source, placed, Modifier.padding(start = cell * spots[i].first, top = cell * spots[i].second).size(cell * size.first - 10.dp, cell * size.second - 10.dp))
                }
            }
        }
    }) {
        Section(footer = "Every widget from Foldate takes this look, in Side Home and on the cover screen, unless you gave it one of its own.") {
            LookControls(store, look, store::setLook)
        }
    }
}

private enum class Tap(val label: String) { USUAL("The usual"), NOTHING("Nothing"), APP("An app") }

/** One widget: its design, its size, what it shows and how it looks. [onChange] changes it at once; [adding] is one that isn't in place yet. */
@Composable
internal fun OwnEditor(container: AppContainer, placed: PlacedWidget, cover: Boolean, adding: Boolean, onChange: (PlacedWidget) -> Unit, onDone: () -> Unit, onBack: () -> Unit) {
    val spec = placed.own ?: return
    val kind = spec.kind
    val source = container.widgetFeed.own
    val store = container.widgets
    val shared by store.look.collectAsStateWithLifecycle()
    // Pictures are being copied: closing now would leave them out.
    var busy by remember { mutableStateOf(false) }
    fun edit(next: OwnSpec) = onChange(placed.copy(own = next))

    EditorPage(kind.label, if (adding) "Add" else "Done", onDone, onBack, cover, ready = !busy, preview = {
        BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            val (w, h) = sizeOf(placed.w, placed.h, maxWidth, maxHeight)
            OwnPreview(source, placed, Modifier.size(w, h))
        }
    }) {
        Section(title = "Design", footer = kind.about) {
            FaceTiles(source, placed, cover) { face ->
                // A design that can't fill this size brings its own.
                val fits = face.suits(placed.w, placed.h)
                onChange(placed.copy(w = if (fits) placed.w else face.w, h = if (fits) placed.h else face.h, own = spec.copy(face = face)))
            }
            RowDivider()
            ChoiceBlock("Width", (kind.leastW..WidgetGrid.COLUMNS).toList(), placed.w, { "$it" }) { onChange(placed.sized(it, placed.h)) }
            ChoiceBlock("Height", (1..kind.mostH).toList(), placed.h, { "$it" }) { onChange(placed.sized(placed.w, it)) }
            val shown = kind.faceAt(spec.face, placed.w, placed.h)
            if (shown != spec.face) Hint("${spec.face.label} doesn't fit this size, so it shows ${shown.label}.", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
        }
        Options(container, placed, onBusy = { busy = it }, edit = ::edit)
        if (!cover && kind != Kind.PAIRS) Taps(container, spec, ::edit)
        Section(
            title = "Look",
            footer = if (spec.look == null) "Changes here go for every widget from Foldate." else "Only this widget. The others keep the look they share.",
        ) {
            ChoiceBlock("Change it for", listOf(false, true), spec.look != null, { if (it) "Only this one" else "All of them" }) { mine -> edit(spec.copy(look = if (mine) shared else null)) }
            RowDivider()
            LookControls(store, spec.look ?: shared) { next -> if (spec.look == null) store.setLook(next) else edit(spec.copy(look = next)) }
        }
    }
}

/** [w] by [h] cells as large as they'd really be, or smaller if that doesn't fit. */
private fun sizeOf(w: Int, h: Int, inW: Dp, inH: Dp): Pair<Dp, Dp> {
    val wide = CELL * w - GAP
    val high = CELL * h - GAP
    val scale = minOf(inW / wide, inH / high, 1.15f)
    return wide * scale to high * scale
}

@Composable
private fun FaceTiles(source: OwnSource, placed: PlacedWidget, cover: Boolean, onPick: (Face) -> Unit) {
    val spec = placed.own ?: return
    val now = spec.kind.faceAt(spec.face, placed.w, placed.h)
    WidgetGround(cover, Modifier.fillMaxWidth().padding(12.dp), corner = 18.dp) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            spec.kind.faces.forEach { face ->
                val ring by animateColorAsState(if (face == now) Color.White else Color.Transparent, tween(180), label = "face")
                Column(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .selectable(face == now, role = Role.RadioButton) { onPick(face) }
                        .semantics { contentDescription = face.label }
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val (w, h) = sizeOf(face.w, face.h, 200.dp, 86.dp)
                    Box(Modifier.border(2.dp, ring, RoundedCornerShape(16.dp)).padding(5.dp).height(86.dp), contentAlignment = Alignment.Center) {
                        OwnPreview(source, PlacedWidget(0, OwnSpec.PROVIDER, face.w, face.h, own = spec.copy(face = face)), Modifier.size(w, h))
                    }
                    Text(face.label, color = Color.White, fontSize = 12.sp, fontWeight = if (face == now) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

/** What only this kind of widget has. */
@Composable
private fun Options(container: AppContainer, placed: PlacedWidget, onBusy: (Boolean) -> Unit, edit: (OwnSpec) -> Unit) {
    val spec = placed.own ?: return
    val context = LocalContext.current
    val source = container.widgetFeed.own
    when (spec.kind) {
        Kind.SCREENS, Kind.FOLDS -> {
            val counting by container.motion.running.collectAsStateWithLifecycle()
            var asking by rememberSaveable { mutableStateOf(false) }
            Section(
                title = "What it counts",
                footer = "Counted from now on, on this phone only: the numbers are never sent anywhere or backed up. Foldate counts while Fold animation is on" +
                    if (counting) "." else ", and it's off right now.",
            ) { LinkRow("Start counting again", subtitle = "Clears every number so far") { asking = true } }
            if (asking) {
                AlertDialog(
                    onDismissRequest = { asking = false },
                    title = { Text("Clear the numbers?") },
                    text = { Text("Folds and time on each screen start again from zero. This can't be undone.") },
                    confirmButton = {
                        TextButton(onClick = {
                            source.folds.clear()
                            asking = false
                        }) { Text("Clear") }
                    },
                    dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
                )
            }
        }
        Kind.HINGE -> {
            val exact = remember { HingeNow.isExact(HingeNow.sensor(context)) }
            if (!exact) Section { Hint("Your phone tells apps only whether it's closed, part open or flat, not the exact angle. So that's what this shows.", Modifier.padding(16.dp)) }
        }
        Kind.COUNTDOWN -> Section {
            Countdown(
                spec.day, spec.name, past = true,
                onDay = { day -> edit(spec.copy(day = day, from = if (day == null) null else dayOf(Calendar.getInstance()))) },
                onName = { edit(spec.copy(name = it)) },
            )
        }
        Kind.PHOTO -> Section(title = "Pictures") {
            Box(Modifier.padding(top = 14.dp)) {
                Pictures(spec.pictures, source.pictures, clean = null, onBusy = onBusy) { change -> edit(spec.copy(pictures = change(spec.pictures))) }
            }
            if (spec.pictures.size > 1) {
                RowDivider()
                ChoiceBlock("Change every", SlideEvery.entries, spec.every, { it.label }) { edit(spec.copy(every = it)) }
            }
        }
        Kind.PAIRS -> {
            val pairs by container.pairs.pairs.collectAsStateWithLifecycle()
            val one = spec.kind.faceAt(spec.face, placed.w, placed.h) == Face.ONE
            Section(title = "Pairs", footer = if (one || pairs.size < 2) null else "It shows the first ones in your list, as many as fit.") {
                if (one && pairs.size > 1) {
                    ChoiceBlock("Shows", pairs, pairs.firstOrNull { it.encode() == spec.pair } ?: pairs.first(), { "${PairLauncher.label(context, it.first)} + ${PairLauncher.label(context, it.second)}" }) {
                        edit(spec.copy(pair = it.encode()))
                    }
                    RowDivider()
                }
                LinkRow(if (pairs.isEmpty()) "Make a pair" else "Your pairs", subtitle = "Two apps that open side by side") { context.startActivity(MainActivity.splitSetup(context)) }
            }
        }
        Kind.CLOCK, Kind.CALENDAR, Kind.YEAR, Kind.BATTERY -> Unit
    }
}

@Composable
private fun Taps(container: AppContainer, spec: OwnSpec, edit: (OwnSpec) -> Unit) {
    val context = LocalContext.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    val usual = when (spec.kind) {
        Kind.CLOCK -> "Opens your clock app"
        Kind.CALENDAR, Kind.COUNTDOWN, Kind.YEAR -> "Opens your calendar"
        Kind.BATTERY -> "Opens your phone's battery page"
        Kind.PHOTO -> "Shows the next picture"
        Kind.SCREENS, Kind.FOLDS, Kind.HINGE, Kind.PAIRS -> null
    }
    val now = when (spec.opens) {
        null -> if (usual == null) Tap.NOTHING else Tap.USUAL
        OwnSpec.NOTHING -> Tap.NOTHING
        else -> Tap.APP
    }
    Section {
        ChoiceBlock(
            "When you tap it", if (usual == null) listOf(Tap.NOTHING, Tap.APP) else Tap.entries, now, { it.label },
            subtitle = when (now) {
                Tap.USUAL -> usual
                Tap.NOTHING -> null
                Tap.APP -> "Opens ${PairLauncher.label(context, spec.opens.orEmpty())}"
            },
        ) {
            when (it) {
                Tap.USUAL -> edit(spec.copy(opens = null))
                Tap.NOTHING -> edit(spec.copy(opens = if (usual == null) null else OwnSpec.NOTHING))
                Tap.APP -> choosing = true
            }
        }
    }
    if (choosing) {
        AppPicker(container.launchables.current(), container.iconCache, onDismiss = { choosing = false }) {
            edit(spec.copy(opens = it))
            choosing = false
        }
    }
}

private val CELL = 85.dp
private val GAP = 10.dp
