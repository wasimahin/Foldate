// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalLayoutApi::class)

package app.foldate.motion

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import app.foldate.power.Boost
import app.foldate.power.BoostState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.device.DeviceProfile
import app.foldate.flow.FlowScreen
import app.foldate.flow.HingeProbe
import kotlinx.coroutines.flow.first
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The Flow tab: the fold and unfold animation, and the hinge probe that measures folding. */
@Composable
fun FlowTab(profile: DeviceProfile, probe: HingeProbe, hub: MotionHub) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        SecondaryTabRow(selectedTabIndex = page) {
            Tab(selected = page == 0, onClick = { page = 0 }, text = { Text("Animation") })
            Tab(selected = page == 1, onClick = { page = 1 }, text = { Text("Hinge probe") })
        }
        when (page) {
            0 -> MotionScreen(hub)
            else -> FlowScreen(profile, probe)
        }
    }
}

@Composable
fun MotionScreen(hub: MotionHub) {
    val settings by hub.settings.settings.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        ) {
            Text("Fold and unfold animation", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Foldate covers the moment the screens switch with an animation that follows the hinge, both " +
                    "ways. It works with no setup: the inner screen turns on when One UI decides (about halfway " +
                    "open) and the animation keeps pace with your hand. With the optional Shizuku boost it follows " +
                    "the exact angle, pauses when you pause, and turns the inner screen on as you start opening.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PreviewCard(settings)
            StyleCard(settings) { change -> hub.settings.update(change) }
            LiveCard(hub, settings)
        }
    }
}

// ── Preview ─────────────────────────────────────────────────────────────────

@Composable
private fun PreviewCard(settings: MotionSettings) {
    val density = LocalDensity.current.density
    val rig = remember { PreviewRig(settings) }
    val painter = remember(density) { VeilPainter(density) }
    val slider = rememberSliderState(0f, 0, 0f..180f)
    var playing by remember { mutableStateOf(false) }

    LaunchedEffect(settings) { rig.update(settings) }
    LaunchedEffect(rig) {
        while (true) {
            withFrameMillis {
                rig.tick(it)
                if (playing) slider.value = rig.shownAngle
            }
            if (!rig.busy) {
                playing = false
                // Nothing moving: sleep until the slider moves or a recording starts.
                val seen = rig.wake
                snapshotFlow { rig.wake }.first { it != seen }
            }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PreviewScreen(rig, painter, Modifier.align(Alignment.CenterHorizontally))

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                HingeDiagram(rig.shownAngle, Modifier.size(64.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${rig.shownAngle.roundToInt()}°  ·  ${phaseText(rig.phase, rig.motion, rig.inner)}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(rig.caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Slider(
                state = slider,
                onValueChange = {
                    playing = false
                    slider.value = it
                    rig.setHand(it, SystemClock.uptimeMillis())
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = {
                    playing = true
                    rig.playUnfold(SystemClock.uptimeMillis())
                }) { Text("Play an unfold") }
                OutlinedButton(onClick = {
                    playing = true
                    rig.playFold(SystemClock.uptimeMillis())
                }) { Text("Play a fold") }
            }
            Text(
                "The preview gets the hinge the way your phone reports it: in 11° steps, about 7 times a second. " +
                    "The recordings are your own folds and unfolds from December 10 and 11.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The inner screen (wide), or the cover screen standing in the middle of it when the phone is closed. */
@Composable
private fun PreviewScreen(rig: PreviewRig, painter: VeilPainter, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val look = rig.look
    val palette = remember(look) { look.palette(context) }
    Box(
        modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .aspectRatio(INNER_ASPECT)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black),
    ) {
        if (rig.inner) {
            VeiledScreen(true, look, rig.progress, rig.veil, palette, painter) { MockApp() }
            // Where the crease is.
            Box(
                Modifier
                    .align(Alignment.Center)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.08f)),
            )
        } else {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight()
                    .padding(vertical = 8.dp)
                    .aspectRatio(COVER_ASPECT)
                    .clip(RoundedCornerShape(12.dp)),
            ) {
                VeiledScreen(false, look, rig.progress, rig.veil, palette, painter) { MockCover() }
            }
        }
    }
}

/** A mock screen with the animation over it, drawn by the same code as the live overlay. */
@Composable
private fun VeiledScreen(
    inner: Boolean,
    look: VeilLook,
    progress: Float,
    veil: Boolean,
    palette: VeilPalette,
    painter: VeilPainter,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val vertical = if (inner) w >= h else h > w
        content()
        if (veil) {
            if (look.style.glass) {
                val panes = Glass.panes(look.style, look.from, w, h, progress, vertical, blurWorks = true)
                panes.forEach { pane ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(PaneShape(pane))
                            .blur(with(density) { pane.blurPx.toDp() }, BlurredEdgeTreatment.Unbounded),
                    ) { content() }
                }
                Canvas(Modifier.fillMaxSize()) { drawIntoCanvas { painter.drawPanes(it.nativeCanvas, panes, palette) } }
            } else {
                Canvas(Modifier.fillMaxSize()) {
                    drawIntoCanvas { painter.draw(it.nativeCanvas, size.width, size.height, progress, look, palette, vertical) }
                }
            }
        }
    }
}

/** Clips to one glass pane's rectangle. */
private class PaneShape(private val pane: GlassPane) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(Rect(pane.left, pane.top, pane.left + pane.width, pane.top + pane.height))
}

private fun phaseText(phase: VeilPhase, motion: Motion, inner: Boolean) = when (phase) {
    VeilPhase.IDLE, VeilPhase.DONE -> if (inner) "Open" else "Closed"
    VeilPhase.WAITING -> "Opening: asking for the inner screen"
    VeilPhase.FOLLOWING -> if (motion == Motion.OPENING) "Following your hand" else "Folding with your hand"
    VeilPhase.CLEARING -> if (inner) "Clearing" else "Clearing on the cover screen"
}

/** Side view of the phone: the lower half flat, the upper half at the hinge angle. */
@Composable
private fun HingeDiagram(angle: Float, modifier: Modifier = Modifier) {
    val fixed = MaterialTheme.colorScheme.outline
    val moving = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val pivot = Offset(size.width * 0.5f, size.height * 0.78f)
        val len = size.width * 0.42f
        val stroke = 4.dp.toPx()
        drawLine(fixed, pivot, Offset(pivot.x + len, pivot.y), stroke, StrokeCap.Round)
        val a = Math.toRadians(angle.toDouble())
        drawLine(moving, pivot, Offset(pivot.x + len * cos(a).toFloat(), pivot.y - len * sin(a).toFloat()), stroke, StrokeCap.Round)
        drawCircle(moving, stroke * 0.8f, pivot)
    }
}

/** A stand-in app on the inner screen: two columns of cards either side of the crease. */
@Composable
private fun MockApp() {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .background(c.surface)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(16.dp).clip(CircleShape).background(c.primary))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.height(9.dp).width(80.dp).clip(RoundedCornerShape(5.dp)).background(c.onSurface.copy(alpha = 0.25f)))
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MockTile(c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1.4f))
                MockTile(c.secondaryContainer, c.onSecondaryContainer, Modifier.weight(1f))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MockTile(c.tertiaryContainer, c.onTertiaryContainer, Modifier.weight(1f))
                MockTile(c.surfaceVariant, c.onSurfaceVariant, Modifier.weight(1.4f))
            }
        }
    }
}

/** A stand-in for the cover screen: one column of cards. */
@Composable
private fun MockCover() {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .background(c.surface)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.height(8.dp).width(40.dp).clip(RoundedCornerShape(4.dp)).background(c.onSurface.copy(alpha = 0.3f)))
        MockTile(c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1.2f))
        MockTile(c.secondaryContainer, c.onSecondaryContainer, Modifier.weight(1f))
        MockTile(c.surfaceVariant, c.onSurfaceVariant, Modifier.weight(1f))
    }
}

@Composable
private fun MockTile(bg: Color, ink: Color, modifier: Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.height(7.dp).fillMaxWidth(0.6f).clip(RoundedCornerShape(4.dp)).background(ink.copy(alpha = 0.55f)))
        Box(Modifier.height(5.dp).fillMaxWidth(0.85f).clip(RoundedCornerShape(3.dp)).background(ink.copy(alpha = 0.25f)))
        Box(Modifier.height(5.dp).fillMaxWidth(0.7f).clip(RoundedCornerShape(3.dp)).background(ink.copy(alpha = 0.25f)))
    }
}

// ── Style ───────────────────────────────────────────────────────────────────

@Composable
private fun StyleCard(settings: MotionSettings, update: ((MotionSettings) -> MotionSettings) -> Unit) {
    var editing by rememberSaveable { mutableIntStateOf(0) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Make it yours", style = MaterialTheme.typography.titleMedium)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("Unfolding", "Folding").forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = editing == i,
                        onClick = { editing = i },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = 2),
                    ) { Text(label) }
                }
            }
            if (editing == 0) {
                LookEditor(settings.unfold) { look -> update { it.copy(unfold = look) } }
            } else {
                SwitchRow("Animate folding", settings.foldOn) { on -> update { it.copy(foldOn = on) } }
                if (settings.foldOn) {
                    SwitchRow("Same look as unfolding", settings.foldSame) { on -> update { it.copy(foldSame = on) } }
                    if (!settings.foldSame) LookEditor(settings.fold) { look -> update { it.copy(fold = look) } }
                    Text(
                        "Stop part-way, as for Flex mode, and the animation clears after the rest time while the " +
                            "inner screen stays on.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()
            Text("Timing", style = MaterialTheme.typography.titleSmall)
            Choice("Feel", MotionFeel.entries, settings.feel, { it.label }) { v -> update { it.copy(feel = v) } }
            Choice("Fully revealed", RevealRange.entries, settings.reveal, { it.label }) { v -> update { it.copy(reveal = v) } }
            Choice("Finish when the hinge rests for", PauseFinish.entries, settings.pause, { it.label }) { v ->
                update { it.copy(pause = v) }
            }
            Text(
                "Shorter stops just pause the animation.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Choice("Hold the screen's rotation", RotationHold.entries, settings.rotationHold, { it.label }) { v ->
                update { it.copy(rotationHold = v) }
            }
            Text(
                if (settings.rotationHold == RotationHold.OFF) "The screen may turn while the animation plays."
                else "The screen won't turn while the animation plays, or for ${settings.rotationHold.label} after it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LookEditor(look: VeilLook, onChange: (VeilLook) -> Unit) {
    val context = LocalContext.current
    Choice("Style", VeilStyle.entries, look.style, { it.label }) { onChange(look.copy(style = it)) }
    Text(look.style.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (look.style.sweeps) {
        Choice("Direction", SweepFrom.entries, look.from, { it.label }) { onChange(look.copy(from = it)) }
    }
    Choice(if (look.style.glass) "Tint" else "Color", VeilColor.entries, look.color, { it.label }) { onChange(look.copy(color = it)) }
    val themeGlow = remember(look.color) { look.color.palette(context).glow }
    EdgePicker(look.edge, themeGlow) { onChange(look.copy(edge = it)) }
}

@Composable
private fun EdgePicker(edge: EdgeColor, themeGlow: Int, onPick: (EdgeColor) -> Unit) {
    val presets = EdgeColor.PRESETS.map { it.second }
    var customOpen by rememberSaveable { mutableStateOf(edge is EdgeColor.Custom && edge.argb !in presets) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Edge color", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ColorChip("Match", Color(themeGlow), selected = !customOpen && edge == EdgeColor.Theme) {
                customOpen = false
                onPick(EdgeColor.Theme)
            }
            EdgeColor.PRESETS.forEach { (name, argb) ->
                ColorChip(name, Color(argb), selected = !customOpen && edge == EdgeColor.Custom(argb)) {
                    customOpen = false
                    onPick(EdgeColor.Custom(argb))
                }
            }
            ColorChip("None", null, selected = !customOpen && edge == EdgeColor.None) {
                customOpen = false
                onPick(EdgeColor.None)
            }
            val current = (edge as? EdgeColor.Custom)?.argb ?: themeGlow
            ColorChip("Custom", if (customOpen) Color(current) else null, selected = customOpen, rainbow = !customOpen) {
                customOpen = true
                if (edge !is EdgeColor.Custom) onPick(EdgeColor.Custom(themeGlow))
            }
        }
        if (customOpen) {
            HsvPicker((edge as? EdgeColor.Custom)?.argb ?: themeGlow) { onPick(EdgeColor.Custom(it)) }
        }
    }
}

@Composable
private fun ColorChip(label: String, color: Color?, selected: Boolean, rainbow: Boolean = false, onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.outline
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = {
            val dot = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .border(1.dp, outline, CircleShape)
            when {
                rainbow -> Box(dot.background(Brush.sweepGradient(HUES)))
                color == null -> Box(dot)
                else -> Box(dot.background(color))
            }
        },
    )
}

/** Hue, saturation and brightness bars for a custom edge color. */
@Composable
private fun HsvPicker(argb: Int, onChange: (Int) -> Unit) {
    val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(argb, it) } }
    var hue by remember { mutableFloatStateOf(start[0].coerceIn(0f, 359.9f)) }
    var sat by remember { mutableFloatStateOf(start[1]) }
    var value by remember { mutableFloatStateOf(start[2]) }
    fun emit() = onChange(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))
    val shown = Color.hsv(hue, sat, value)
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(shown)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "#%06X".format(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)) and 0xFFFFFF),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
            )
        }
        GradientBar("Hue", hue / 360f, Brush.horizontalGradient(HUES), Color.hsv(hue, 1f, 1f)) {
            hue = (it * 360f).coerceIn(0f, 359.9f)
            emit()
        }
        GradientBar("Saturation", sat, Brush.horizontalGradient(listOf(Color.hsv(hue, 0f, value), Color.hsv(hue, 1f, value))), shown) {
            sat = it
            emit()
        }
        GradientBar("Brightness", value, Brush.horizontalGradient(listOf(Color.Black, Color.hsv(hue, sat, 1f))), shown) {
            value = it
            emit()
        }
    }
}

/** A bar you tap or drag along, painted with [brush]. */
@Composable
private fun GradientBar(label: String, fraction: Float, brush: Brush, thumb: Color, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .pointerInput(Unit) { detectTapGestures { change((it.x / size.width).coerceIn(0f, 1f)) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { c, _ ->
                        c.consume()
                        change((c.position.x / size.width).coerceIn(0f, 1f))
                    }
                }
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    setProgress { v ->
                        change(v.coerceIn(0f, 1f))
                        true
                    }
                },
        ) {
            val barH = 12.dp.toPx()
            val top = (size.height - barH) / 2f
            drawRoundRect(brush, topLeft = Offset(0f, top), size = Size(size.width, barH), cornerRadius = CornerRadius(barH / 2f))
            val r = 11.dp.toPx()
            val x = (fraction * size.width).coerceIn(r, size.width - r)
            drawCircle(Color.White, r, Offset(x, size.height / 2f))
            drawCircle(thumb, r - 3.dp.toPx(), Offset(x, size.height / 2f))
        }
    }
}

@Composable
private fun <T> Choice(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onTinted: Boolean = false,
    onPick: (T) -> Unit,
) {
    // On a tinted card the usual selected color matches the card, so use the primary color there.
    val colors = if (onTinted) {
        FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        )
    } else {
        FilterChipDefaults.filterChipColors()
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onPick(option) },
                    label = { Text(label(option)) },
                    colors = colors,
                )
            }
        }
    }
}

// ── Live ────────────────────────────────────────────────────────────────────

@Composable
private fun LiveCard(hub: MotionHub, settings: MotionSettings) {
    val context = LocalContext.current
    val status by hub.status.collectAsStateWithLifecycle()
    val reports by hub.reports.collectAsStateWithLifecycle()
    val boost by hub.boost.state.collectAsStateWithLifecycle()
    var canOverlay by remember { mutableStateOf(hub.canDrawOverlays()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canOverlay = hub.canDrawOverlays()
        hub.boost.refresh()
    }
    LaunchedEffect(settings.live, status.running, canOverlay, boost) {
        if (!settings.live || !canOverlay) return@LaunchedEffect
        if (!status.running) {
            MotionService.start(context)
        } else if (status.link != null && status.link != hub.desiredLink()) {
            // Shizuku just became ready (or stopped): restart on the right feed.
            MotionService.stop(context)
            MotionService.start(context)
        }
    }
    val switches = status.link == LinkKind.SHIZUKU || status.link == LinkKind.BRIDGE

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Live on your phone", style = MaterialTheme.typography.titleMedium)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Display over other apps", style = MaterialTheme.typography.labelLarge)
                    Text(
                        if (canOverlay) "Allowed" else "Needed to draw the animation over other apps",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (!canOverlay) {
                    Button(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }) { Text("Allow") }
                }
            }
            SwitchRow("Live animation", settings.live, enabled = canOverlay) { on ->
                hub.settings.update { it.copy(live = on) }
                if (on) MotionService.start(context) else MotionService.stop(context)
            }
            if (status.running) {
                Text(
                    "Mode: ${status.link?.label ?: "starting"}. ${status.feed}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            HorizontalDivider()
            BoostSection(hub.boost, boost)

            if (switches) {
                SwitchRow("Wake the inner screen early", settings.earlyWake) { on ->
                    hub.settings.update { it.copy(earlyWake = on) }
                }
                if (settings.earlyWake) {
                    Choice("How quickly", WakeSpeed.entries, settings.wakeSpeed, { it.label }, onTinted = true) { v ->
                        hub.settings.update { it.copy(wakeSpeed = v) }
                    }
                    Text(settings.wakeSpeed.blurb, style = MaterialTheme.typography.bodySmall)
                }
            }

            if (status.running) {
                val details = listOfNotNull(
                    status.states.takeIf { it.isNotEmpty() }?.let { "States: $it" },
                    status.earlyWake.takeIf { it.isNotEmpty() }?.let { "Early wake: $it" },
                    status.overlayFlag.takeIf { it.isNotEmpty() },
                    status.error?.let { "Problem: $it" },
                )
                details.forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
            if (reports.isNotEmpty()) {
                HorizontalDivider()
                Text("Recent folds and unfolds", style = MaterialTheme.typography.labelLarge)
                reports.forEach {
                    Text("${it.number}. ${it.summary()}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** The optional Shizuku boost, one step at a time. */
@Composable
private fun BoostSection(boost: Boost, state: BoostState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (state == BoostState.READY) "Shizuku boost: on" else "Make it faster with Shizuku (optional)",
            style = MaterialTheme.typography.labelLarge,
        )
        when (state) {
            BoostState.READY -> Text(
                "Foldate reads the exact hinge angle and turns the inner screen on as you start opening. After you " +
                    "restart your phone, open Shizuku and tap Start again.",
                style = MaterialTheme.typography.bodySmall,
            )
            BoostState.NOT_INSTALLED -> {
                Text(
                    "Without setup, the inner screen turns on when One UI decides (about halfway open), and the " +
                        "animation estimates the angle between a few checkpoints. Shizuku, a free helper app, lets " +
                        "Foldate read the exact angle and turn the inner screen on as you start opening. Setup " +
                        "takes about two minutes, once.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { boost.installShizuku() }) { Text("Install Shizuku") }
                    OutlinedButton(onClick = { boost.openGuide() }) { Text("How it works") }
                }
            }
            BoostState.NOT_RUNNING -> {
                Text(
                    "Shizuku is installed but not started:\n" +
                        "1. Turn on Developer options: Settings > About phone > Software information, tap Build " +
                        "number 7 times.\n" +
                        "2. Open Shizuku and choose Start via Wireless debugging. The first time, tap Pairing and " +
                        "follow its steps (Wi-Fi needed).\n" +
                        "3. Tap Start, then come back here.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { boost.openShizuku() }) { Text("Open Shizuku") }
                    OutlinedButton(onClick = { boost.openDeveloperOptions() }) { Text("Developer options") }
                }
            }
            BoostState.TOO_OLD -> {
                Text("This Shizuku is too old. Update it, then start it again.", style = MaterialTheme.typography.bodySmall)
                Button(onClick = { boost.installShizuku() }) { Text("Update Shizuku") }
            }
            BoostState.NEEDS_PERMISSION -> {
                Text("Shizuku is running. Allow Foldate to use it.", style = MaterialTheme.typography.bodySmall)
                Button(onClick = { boost.askPermission() }) { Text("Allow Foldate") }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

private val HUES = listOf(0f, 60f, 120f, 180f, 240f, 300f, 359.9f).map { Color.hsv(it, 1f, 1f) }

/** The Fold 8's inner screen, 2448 × 1848, and cover screen, 1248 × 1972. */
private const val INNER_ASPECT = 2448f / 1848f
private const val COVER_ASPECT = 1248f / 1972f
