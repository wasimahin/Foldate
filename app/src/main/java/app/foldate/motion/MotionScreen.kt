// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalLayoutApi::class)

package app.foldate.motion

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.BuildConfig
import app.foldate.power.Boost
import app.foldate.power.ShizukuSetup
import app.foldate.power.BoostState
import app.foldate.ui.ChoiceBlock
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.PageColumn
import app.foldate.ui.PageHeader
import app.foldate.ui.Pills
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.Segmented
import app.foldate.ui.SettingRow
import app.foldate.ui.StatusPill
import app.foldate.ui.SwitchRow
import app.foldate.ui.theme.brandBrush
import kotlin.math.cos
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.first

/** The Flow tab: the animation that covers every fold and unfold. */
@Composable
fun FlowTab(hub: MotionHub, wide: Boolean) {
    MotionScreen(hub, wide) { PageHeader("Flow", "The animation that covers every fold and unfold") }
}

/** The animation's page. On the inner screen the preview stays on the left while the settings scroll on the right. */
@Composable
fun MotionScreen(hub: MotionHub, wide: Boolean, header: @Composable () -> Unit) {
    val settings by hub.settings.settings.collectAsStateWithLifecycle()
    val update: ((MotionSettings) -> MotionSettings) -> Unit = { hub.settings.update(it) }
    OnThisPhone(hub) {
        MotionPages(hub, wide, settings, update, header)
    }
}

/** Previews inside are drawn in the shape of this phone's inner screen. */
@Composable
private fun OnThisPhone(hub: MotionHub, content: @Composable () -> Unit) {
    val screen by hub.crease.screen.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalInnerScreen provides screen, content = content)
}

@Composable
private fun MotionPages(
    hub: MotionHub,
    wide: Boolean,
    settings: MotionSettings,
    update: ((MotionSettings) -> MotionSettings) -> Unit,
    header: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (wide && maxWidth >= 700.dp) {
            Row(Modifier.fillMaxSize()) {
                PageColumn(Modifier.weight(0.47f), padding = PaddingValues(start = 24.dp, end = 10.dp, top = 8.dp, bottom = 32.dp)) {
                    header()
                    LiveCard(hub, settings)
                    PreviewCard(settings)
                    SpeedSection(hub, settings)
                    if (BuildConfig.DEBUG) ActivitySection(hub)
                }
                PageColumn(Modifier.weight(0.53f), padding = PaddingValues(start = 10.dp, end = 24.dp, top = 20.dp, bottom = 32.dp)) {
                    StyleSections(settings, update)
                }
            }
        } else {
            PageColumn {
                header()
                LiveCard(hub, settings)
                PreviewCard(settings)
                StyleSections(settings, update)
                SpeedSection(hub, settings)
                if (BuildConfig.DEBUG) ActivitySection(hub)
            }
        }
    }
}

// ── Preview ─────────────────────────────────────────────────────────────────

@Composable
private fun PreviewCard(settings: MotionSettings) {
    val rig = remember { PreviewRig(settings) }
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

    Section(footer = "Plays real folds and unfolds recorded on a phone. Drag the slider to move the hinge yourself.") {
        Box(Modifier.fillMaxWidth().padding(10.dp), contentAlignment = Alignment.Center) { PreviewScreen(rig) }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HingeDiagram(rig.shownAngle, Modifier.size(40.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${rig.shownAngle.roundToInt()}°  ·  ${phaseText(rig.phase, rig.motion, rig.inner)}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Hint(rig.caption)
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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        playing = true
                        rig.playUnfold(SystemClock.uptimeMillis())
                    },
                    modifier = Modifier.weight(1f),
                ) { PlayLabel("Play an unfold") }
                FilledTonalButton(
                    onClick = {
                        playing = true
                        rig.playFold(SystemClock.uptimeMillis())
                    },
                    modifier = Modifier.weight(1f),
                ) { PlayLabel("Play a fold") }
            }
        }
    }
}

@Composable
private fun PlayLabel(text: String) {
    Icon(FoldIcons.Play, null, Modifier.size(16.dp))
    Spacer(Modifier.width(8.dp))
    Text(text, maxLines = 1)
}

/** The inner screen (wide), or the cover screen standing in the middle of it when the phone is closed. */
@Composable
private fun PreviewScreen(rig: PreviewRig, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val look = PreviewFreeze.look ?: rig.look
    val palette = remember(look) { look.palette(context) }
    val screen = LocalInnerScreen.current
    Box(
        modifier
            .widthIn(max = screen.previewWidth(460.dp))
            .fillMaxWidth()
            .aspectRatio(screen.aspect)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black),
    ) {
        val frozen = PreviewFreeze.at
        if (frozen != null) {
            VeiledScreen(true, look, frozen.first, true, palette, frozen.second, 14.dp) { MockApp() }
        } else if (rig.inner) {
            VeiledScreen(true, look, rig.progress, rig.veil, palette, rig.speed, 14.dp) { MockApp() }
            // Where the crease is.
            Box(
                Modifier
                    .align(Alignment.Center)
                    .then(if (screen.upright) Modifier.width(1.dp).fillMaxHeight() else Modifier.height(1.dp).fillMaxWidth())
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
                VeiledScreen(false, look, rig.progress, rig.veil, palette, rig.speed, 12.dp) { MockCover() }
            }
        }
    }
}

/** For screenshots in debug builds: the preview held at (progress, speed). See MainActivity. */
object PreviewFreeze {
    var at by mutableStateOf<Pair<Float, Float>?>(null)
    var look by mutableStateOf<VeilLook?>(null)
}

/** A mock screen with the animation over it, drawn by the same code as the live overlay. */
@Composable
private fun VeiledScreen(
    inner: Boolean,
    look: VeilLook,
    progress: Float,
    veil: Boolean,
    palette: VeilPalette,
    speed: Float,
    corner: Dp,
    detail: Float = 1f,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        // The phone as it's normally held; on the cover screen, the hinge is along one of the long edges.
        val vertical = if (inner) LocalInnerScreen.current.upright else h > w
        // A small copy of the real screen, so details sized in dp (edges, rims, bezels) shrink with it.
        // [detail] draws them larger, for pictures too small to show them at true size.
        val scale = density.density * w / (if (inner) LocalInnerScreen.current.width.toFloat() else REAL_COVER_WIDTH) * detail
        // Blur only if the live animation will get it too, so the preview never promises more than the phone does.
        val blurWorks = rememberWindowBlur()
        val painter = remember(scale) { VeilPainter(scale) }
        val radius = with(density) { corner.toPx() }
        content()
        if (veil) {
            val g = Reveal.geometry(look, w, h, progress, vertical, speed, scale, radius)
            if (g != null && Reveal.blurs(look) && blurWorks) {
                // One blurred copy of the screen for each strength of blur, showing through its regions.
                g.blur.groupBy { it.strength to it.edge }.values.forEach { regions ->
                    val px = Reveal.blurPx(look, g, regions[0], w, h)
                    if (px >= 0.5f) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(RegionShape(regions))
                                .blur(with(density) { px.toDp() }, BlurredEdgeTreatment.Unbounded),
                        ) { content() }
                    }
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                drawIntoCanvas {
                    painter.draw(
                        it.nativeCanvas, size.width, size.height, progress, look, palette, vertical, speed, g,
                        blurOn = blurWorks, screenRadius = radius,
                    )
                }
            }
        }
    }
}

/**
 * Whether the live animation's glass will be blurred: by Android's blur between apps (which follows battery saver
 * and accessibility), or on One UI, which turns that off, by One UI's own ([SemBlur]).
 */
@Composable
private fun rememberWindowBlur(): Boolean {
    val context = LocalContext.current
    val wm = remember(context) { context.getSystemService(WindowManager::class.java) }
    var enabled by remember { mutableStateOf(wm.isCrossWindowBlurEnabled) }
    DisposableEffect(wm) {
        val listener = java.util.function.Consumer<Boolean> { enabled = it }
        wm.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
        onDispose { wm.removeCrossWindowBlurEnabledListener(listener) }
    }
    val oneUi = remember(context) { SemBlur.enabled(context) }
    return enabled || oneUi
}

/** Clips to a set of blur regions. */
private class RegionShape(private val regions: List<BlurRegion>) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        regions.forEach {
            val r = it.rect
            path.addRoundRect(RoundRect(r.l, r.t, r.r, r.b, CornerRadius(r.tl), CornerRadius(r.tr), CornerRadius(r.br), CornerRadius(r.bl)))
        }
        return Outline.Generic(path)
    }
}

/** The animation on its own, playing over and over: for trying out a custom animation as it's built. */
@Composable
private fun LoopPreview(look: VeilLook, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val palette = remember(look.color, look.edge) { look.palette(context) }
    val t by rememberInfiniteTransition(label = "loop").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(LOOP_MS, easing = LinearEasing)),
        label = "loop",
    )
    // Covered for a moment, then a 1.3 s reveal, then a pause with it open.
    val x = ((t - 0.15f) / 0.5f).coerceIn(0f, 1f)
    val progress = x * x * (3f - 2f * x)
    val speed = if (x in 0.001f..0.999f) 6f * x * (1f - x) / (0.5f * LOOP_MS / 1000f) else 0f
    val screen = LocalInnerScreen.current
    Box(
        modifier
            .widthIn(max = screen.previewWidth(360.dp))
            .fillMaxWidth()
            .aspectRatio(screen.aspect)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black),
    ) {
        VeiledScreen(true, look, progress, progress < 0.999f, palette, speed, 12.dp) { MockApp() }
    }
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
private fun StyleSections(settings: MotionSettings, update: ((MotionSettings) -> MotionSettings) -> Unit) {
    var editing by rememberSaveable { mutableIntStateOf(0) }
    val saveCustom: (CustomAnimation) -> Unit = { c ->
        update { s ->
            val list = if (s.customs.any { it.id == c.id }) s.customs.map { if (it.id == c.id) c else it } else s.customs + c
            fun fix(l: VeilLook) = if (l.custom?.id == c.id) l.copy(custom = c) else l
            s.copy(customs = list, unfold = fix(s.unfold), fold = fix(s.fold))
        }
    }
    val deleteCustom: (String) -> Unit = { id ->
        update { s ->
            fun fix(l: VeilLook) = if (l.custom?.id == id) l.copy(custom = null) else l
            s.copy(customs = s.customs.filterNot { it.id == id }, unfold = fix(s.unfold), fold = fix(s.fold))
        }
    }
    val unfolding = editing == 0
    val look = if (unfolding) settings.unfold else settings.fold
    val setLook: (VeilLook) -> Unit = { l -> update { if (unfolding) it.copy(unfold = l) else it.copy(fold = l) } }
    val ownLook = unfolding || (settings.foldOn && !settings.foldSame)

    Section(
        title = "Animation",
        footer = if (!unfolding && settings.foldOn) {
            "Stop part-way, as for Flex mode, and the animation clears after the rest time while the inner screen stays on."
        } else {
            null
        },
    ) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
            Segmented(listOf(0, 1), editing, { if (it == 0) "Unfolding" else "Folding" }) { editing = it }
        }
        if (!unfolding) {
            SwitchRow("Animate folding", settings.foldOn) { on -> update { it.copy(foldOn = on) } }
            if (settings.foldOn) {
                RowDivider()
                SwitchRow("Same look as unfolding", settings.foldSame) { on -> update { it.copy(foldSame = on) } }
            }
        }
        if (ownLook) LookEditor(look, settings.customs, saveCustom, deleteCustom, setLook)
    }
    if (ownLook) MaterialSection(look, setLook)
    TimingSection(settings, update)
}

/** Which animation: tiles showing each one, the chosen one's description, and its options. */
@Composable
private fun LookEditor(
    look: VeilLook,
    customs: List<CustomAnimation>,
    onSaveCustom: (CustomAnimation) -> Unit,
    onDeleteCustom: (String) -> Unit,
    onChange: (VeilLook) -> Unit,
) {
    var draft by remember { mutableStateOf<CustomAnimation?>(null) }
    StyleGrid(
        look,
        customs,
        onPick = onChange,
        onNew = if (customs.size < MAX_CUSTOMS) {
            { draft = CustomAnimation(newCustomId(), "My animation ${customs.size + 1}") }
        } else {
            null
        },
    )
    val custom = look.custom
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hint("${custom?.shape?.blurb ?: look.style.blurb}.")
        if (custom == null && look.style.sweeps) {
            EditorChoice("Direction", SweepFrom.entries, look.from, { it.label }) { onChange(look.copy(from = it)) }
        }
        if (custom == null && look.style.turns) {
            EditorChoice("Direction", OpenWay.entries, look.way, { it.label }) { onChange(look.copy(way = it)) }
            Hint(
                when (look.way) {
                    OpenWay.FOLD -> "Opens away from the crease, whichever way you hold the phone. If that looks turned on yours, pick another."
                    OpenWay.SIDEWAYS -> "Always opens to the left and right of the screen."
                    OpenWay.UPRIGHT -> "Always opens to the top and bottom of the screen."
                },
            )
        }
        if (custom != null && draft == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { draft = custom }) {
                    Icon(FoldIcons.Edit, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Edit")
                }
                TextButton(onClick = { onDeleteCustom(custom.id) }) { Text("Delete") }
            }
        }
        draft?.let { d ->
            CustomEditor(
                start = d,
                isNew = customs.none { it.id == d.id },
                look = look,
                onSave = { saved ->
                    onSaveCustom(saved)
                    onChange(look.copy(custom = saved))
                    draft = null
                },
                onCancel = { draft = null },
            )
        }
    }
}

private sealed interface Tile {
    data class Style(val style: VeilStyle) : Tile
    data class Custom(val custom: CustomAnimation) : Tile
    data object New : Tile
}

/** Every animation as a small live picture, in the current material, so you see what you're choosing. */
@Composable
private fun StyleGrid(look: VeilLook, customs: List<CustomAnimation>, onPick: (VeilLook) -> Unit, onNew: (() -> Unit)?) {
    val tiles = VeilStyle.entries.map { Tile.Style(it) } + customs.map { Tile.Custom(it) } + listOfNotNull(Tile.New.takeIf { onNew != null })
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        val cols = (maxWidth / 104.dp).toInt().coerceIn(3, 6)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tiles.chunked(cols).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { t ->
                        val m = Modifier.weight(1f)
                        when (t) {
                            is Tile.Style -> {
                                val l = look.copy(style = t.style, custom = null)
                                StyleTile(l, t.style.label, look.custom == null && look.style == t.style, m) { onPick(l) }
                            }
                            is Tile.Custom -> {
                                val l = look.copy(custom = t.custom)
                                StyleTile(l, t.custom.name, look.custom?.id == t.custom.id, m) { onPick(l) }
                            }
                            Tile.New -> NewTile(m) { onNew?.invoke() }
                        }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun StyleTile(look: VeilLook, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val ring by animateColorAsState(if (selected) c.primary else Color.Transparent, tween(180), label = "tile")
    val context = LocalContext.current
    val palette = remember(look.color, look.edge) { look.palette(context) }
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(TILE_ASPECT)
                .border(2.dp, ring, RoundedCornerShape(14.dp))
                .padding(4.dp)
                .clip(RoundedCornerShape(10.dp)),
        ) {
            // A little more frost than chosen, so the shape still reads this small.
            val shown = if (look.glass) look.copy(frost = max(look.frost, 0.4f)) else look
            VeiledScreen(true, shown, tileMoment(look), true, palette, 0f, 10.dp, detail = 2.4f) { TileBackdrop() }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) c.primary else c.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The moment each tile shows: far enough in that the shape reads. */
private fun tileMoment(look: VeilLook): Float = when {
    look.custom != null -> 0.4f
    look.style == VeilStyle.IRIS -> 0.36f
    look.style == VeilStyle.FOCUS || look.style == VeilStyle.FADE -> 0.25f
    else -> 0.42f
}

@Composable
private fun NewTile(modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(TILE_ASPECT)
                .padding(4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(c.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(FoldIcons.Plus, null, tint = c.primary, modifier = Modifier.size(24.dp))
        }
        Text("Make your own", style = MaterialTheme.typography.labelMedium, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What the tiles' animations play over: a bright wallpaper and a couple of cards, so glass has something to bend. */
@Composable
private fun TileBackdrop() {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(Color(0xFF5B6CFF), Color(0xFF22B3C8), Color(0xFFFFB26B)))),
    ) {
        Column(Modifier.fillMaxSize().padding(7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.height(5.dp).fillMaxWidth(0.45f).clip(CircleShape).background(Color.White.copy(alpha = 0.85f)))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.55f)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(Color(0xFF1B1E3A).copy(alpha = 0.55f)))
                    Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.4f)))
                }
            }
        }
    }
}

/** What the animation is made of: liquid glass and how frosted it is, its tint, and its edge. */
@Composable
private fun MaterialSection(look: VeilLook, onChange: (VeilLook) -> Unit) {
    val context = LocalContext.current
    val blurWorks = rememberWindowBlur()
    Section(title = "Material") {
        SwitchRow(
            "Liquid glass",
            look.glass,
            subtitle = "Clear glass over the app, bending the light at its edges",
            icon = FoldIcons.Drop,
            iconTint = MaterialTheme.colorScheme.tertiary,
        ) { onChange(look.copy(glass = it)) }
        if ((look.glass || Reveal.blurs(look)) && !blurWorks) {
            Hint(
                "Blur is off on this phone right now (in power saving, with reduced transparency, or always on some " +
                    "phones), so the glass is tinted instead. The preview shows it as it will look.",
                Modifier.padding(start = 64.dp, end = 16.dp, bottom = 14.dp),
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
        if (look.glass) {
            RowDivider()
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Frost", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(Frost.label(look.frost), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                Slider(value = look.frost, onValueChange = { onChange(look.copy(frost = it)) })
                Row {
                    Hint("Clear as water", Modifier.weight(1f))
                    Hint("Frosted")
                }
            }
        }
        RowDivider()
        val swatches = remember(context) { VeilColor.entries.associateWith { Color(it.palette(context).veil) } }
        SwatchBlock(if (look.glass) "Tint" else "Color") {
            VeilColor.entries.forEach { v ->
                Swatch(v.label, swatches[v], selected = look.color == v) { onChange(look.copy(color = v)) }
            }
        }
        RowDivider()
        val themeGlow = remember(look.color) { look.color.palette(context).glow }
        EdgePicker(look.edge, themeGlow) { onChange(look.copy(edge = it)) }
    }
}

@Composable
internal fun SwatchBlock(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

/** How the edge of each piece is lit. */
@Composable
private fun EdgePicker(edge: EdgeColor, themeGlow: Int, onPick: (EdgeColor) -> Unit) {
    val presets = EdgeColor.PRESETS.map { it.second }
    var customOpen by rememberSaveable { mutableStateOf(edge is EdgeColor.Custom && edge.argb !in presets) }
    fun pick(e: EdgeColor) {
        customOpen = false
        onPick(e)
    }
    SwatchBlock("Edge") {
        Swatch("Colorless", null, selected = !customOpen && edge == EdgeColor.Clear, kind = SwatchKind.CLEAR) { pick(EdgeColor.Clear) }
        Swatch("Match", Color(themeGlow), selected = !customOpen && edge == EdgeColor.Theme) { pick(EdgeColor.Theme) }
        EdgeColor.PRESETS.forEach { (name, argb) ->
            Swatch(name, Color(argb), selected = !customOpen && edge == EdgeColor.Custom(argb)) { pick(EdgeColor.Custom(argb)) }
        }
        Swatch("None", null, selected = !customOpen && edge == EdgeColor.None, kind = SwatchKind.NONE) { pick(EdgeColor.None) }
        val current = (edge as? EdgeColor.Custom)?.argb ?: themeGlow
        Swatch(
            "Custom",
            if (customOpen) Color(current) else null,
            selected = customOpen,
            kind = if (customOpen) SwatchKind.COLOR else SwatchKind.RAINBOW,
        ) {
            customOpen = true
            if (edge !is EdgeColor.Custom) onPick(EdgeColor.Custom(themeGlow))
        }
    }
    if (customOpen) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
            HsvPicker((edge as? EdgeColor.Custom)?.argb ?: themeGlow) { onPick(EdgeColor.Custom(it)) }
        }
    }
}

internal enum class SwatchKind { COLOR, CLEAR, NONE, RAINBOW }

/** A round color to pick, with its name under it. */
@Composable
internal fun Swatch(label: String, color: Color?, selected: Boolean, kind: SwatchKind = SwatchKind.COLOR, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val ring by animateColorAsState(if (selected) c.primary else Color.Transparent, tween(180), label = "swatch")
    val fill = when (kind) {
        SwatchKind.RAINBOW -> Modifier.background(Brush.sweepGradient(HUES))
        SwatchKind.CLEAR -> Modifier
            .background(Brush.linearGradient(listOf(Color(0xFFB8C4FF), Color(0xFF9EE6F0))))
            .drawWithContent {
                drawContent()
                // A drop of clear glass: a bright rim and a highlight.
                drawCircle(Color.White.copy(alpha = 0.55f), size.minDimension / 2f - 1.5.dp.toPx(), style = Stroke(2.dp.toPx()))
                drawCircle(Color.White.copy(alpha = 0.8f), size.minDimension * 0.1f, center.copy(x = size.width * 0.34f, y = size.height * 0.32f))
            }
        SwatchKind.NONE -> Modifier
            .background(c.surfaceContainerHigh)
            .drawBehind {
                drawLine(c.onSurfaceVariant.copy(alpha = 0.6f), Offset(size.width * 0.25f, size.height * 0.75f), Offset(size.width * 0.75f, size.height * 0.25f), 2.dp.toPx(), StrokeCap.Round)
            }
        SwatchKind.COLOR -> Modifier.background(color ?: Color.Transparent)
    }
    Column(
        Modifier
            .width(62.dp)
            .clip(RoundedCornerShape(14.dp))
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .size(42.dp)
                .border(2.dp, ring, CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .then(fill)
                .border(1.dp, c.outline.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected && kind == SwatchKind.COLOR && color != null) {
                val ink = if (0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue > 0.6f) Color.Black else Color.White
                Icon(FoldIcons.Check, null, tint = ink, modifier = Modifier.size(16.dp))
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) c.primary else c.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TimingSection(settings: MotionSettings, update: ((MotionSettings) -> MotionSettings) -> Unit) {
    Section(title = "Timing") {
        ChoiceBlock("Feel", MotionFeel.entries, settings.feel, { it.label }, subtitle = "How closely the animation follows your hand") { v ->
            update { it.copy(feel = v) }
        }
        RowDivider()
        ChoiceBlock("Fully revealed", RevealRange.entries, settings.reveal, { it.label }, subtitle = "The hinge angle where the app is all there") { v ->
            update { it.copy(reveal = v) }
        }
        RowDivider()
        ChoiceBlock(
            "Finish when the hinge rests for",
            PauseFinish.entries,
            settings.pause,
            { it.label },
            subtitle = "Shorter stops just pause the animation",
        ) { v -> update { it.copy(pause = v) } }
        RowDivider()
        ChoiceBlock(
            "Hold the screen's rotation",
            RotationHold.entries,
            settings.rotationHold,
            { it.label },
            subtitle = if (settings.rotationHold == RotationHold.OFF) {
                "The screen may turn while the animation plays"
            } else {
                "The screen won't turn while the animation plays, or for ${settings.rotationHold.label} after it"
            },
        ) { v -> update { it.copy(rotationHold = v) } }
    }
}

/** Builds a custom animation, playing it as it changes. */
@Composable
private fun CustomEditor(
    start: CustomAnimation,
    isNew: Boolean,
    look: VeilLook,
    onSave: (CustomAnimation) -> Unit,
    onCancel: () -> Unit,
) {
    var c by remember(start.id) { mutableStateOf(start) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (isNew) "Make your own animation" else "Edit ${start.name}", style = MaterialTheme.typography.titleMedium)
        LoopPreview(look.copy(custom = c), Modifier.align(Alignment.CenterHorizontally))
        OutlinedTextField(
            value = c.name,
            onValueChange = { c = c.copy(name = it.take(MAX_NAME)) },
            label = { Text("Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        EditorChoice("Shape", RevealShape.entries, c.shape, { it.label }) { c = c.copy(shape = it) }
        Hint(c.shape.blurb)
        if (c.shape.hasAxis) EditorChoice("Direction", RevealAxis.entries, c.axis, { it.label }) { c = c.copy(axis = it) }
        if (c.shape.hasFrom) EditorChoice("Starts", RevealFrom.entries, c.from, { it.label }) { c = c.copy(from = it) }
        if (c.shape.hasAngle) {
            Text(
                "Angle: " + if (c.angle == 0) "straight" else "${abs(c.angle)}° ${if (c.angle > 0) "right" else "left"}",
                style = MaterialTheme.typography.labelLarge,
            )
            Slider(
                value = c.angle.toFloat(),
                onValueChange = { c = c.copy(angle = (it / ANGLE_STEP).roundToInt() * ANGLE_STEP) },
                valueRange = -CustomAnimation.MAX_ANGLE.toFloat()..CustomAnimation.MAX_ANGLE.toFloat(),
                steps = 2 * CustomAnimation.MAX_ANGLE / ANGLE_STEP - 1,
                modifier = Modifier.semantics { contentDescription = "Angle" },
            )
        }
        if (c.shape.hasCount) {
            Text("Slats: ${c.count}", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = c.count.toFloat(),
                onValueChange = { c = c.copy(count = it.roundToInt()) },
                valueRange = CustomAnimation.MIN_SLATS.toFloat()..CustomAnimation.MAX_SLATS.toFloat(),
                steps = CustomAnimation.MAX_SLATS - CustomAnimation.MIN_SLATS - 1,
            )
        }
        if (c.shape.canSoften) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Soft edges", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checked = c.soft, onCheckedChange = { on -> c = c.copy(soft = on) })
            }
        }
        EditorChoice("Pace", RevealPace.entries, c.pace, { it.label }) { c = c.copy(pace = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(c.copy(name = c.name.trim().ifBlank { "My animation" })) }) { Text("Save") }
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}

@Composable
private fun <T> EditorChoice(title: String, options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        val short = options.size <= 4 && options.sumOf { label(it).length } <= 28
        if (short) Segmented(options, selected, label, onPick = onPick) else Pills(options, selected, label, onPick = onPick)
    }
}

private fun newCustomId(): String = "c" + System.currentTimeMillis().toString(36)

/** Hue, saturation and brightness bars for a custom edge color. */
@Composable
internal fun HsvPicker(argb: Int, onChange: (Int) -> Unit) {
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

// ── Live ────────────────────────────────────────────────────────────────────

/** The hero: whether the animation is on, and anything it needs before it can be. */
@Composable
private fun LiveCard(hub: MotionHub, settings: MotionSettings) {
    val context = LocalContext.current
    val status by hub.status.collectAsStateWithLifecycle()
    var canOverlay by remember { mutableStateOf(hub.canDrawOverlays()) }
    var unrestricted by remember { mutableStateOf(runsUnrestricted(context)) }
    // Tapped "Allow display over other apps": turn the animation on as soon as the permission is there.
    var enableWhenAllowed by rememberSaveable { mutableStateOf(false) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun turnOn() {
        hub.settings.update { it.copy(live = true) }
        MotionService.start(context)
        // Once, and optional: the notification has a Turn off button, but the animation works without it.
        val prefs = context.getSharedPreferences("setup", Context.MODE_PRIVATE)
        if (!notificationsAllowed(context) && !prefs.getBoolean("askedNotifications", false)) {
            prefs.edit { putBoolean("askedNotifications", true) }
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canOverlay = hub.canDrawOverlays()
        unrestricted = runsUnrestricted(context)
        hub.boost.refresh()
        if (enableWhenAllowed && canOverlay) {
            enableWhenAllowed = false
            turnOn()
        }
    }
    // The service picks its own feed (and moves to Shizuku and back by itself); this only makes sure it runs.
    LaunchedEffect(settings.live, status.running, canOverlay) {
        if (settings.live && canOverlay && !status.running) MotionService.start(context)
    }
    val on = settings.live && canOverlay
    val ink = Color.White
    val soft = Color.White.copy(alpha = 0.82f)
    val onWhite = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF2A37B4))

    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(brandBrush(isSystemInDarkTheme()))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Fold animation", style = MaterialTheme.typography.titleLarge, color = ink)
                Text(liveLine(on, status), style = MaterialTheme.typography.bodyMedium, color = soft)
            }
            Switch(
                checked = on,
                enabled = canOverlay,
                onCheckedChange = { want ->
                    if (want) {
                        turnOn()
                    } else {
                        hub.settings.update { it.copy(live = false) }
                        MotionService.stop(context)
                    }
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF2A37B4),
                    checkedTrackColor = Color.White,
                    checkedBorderColor = Color.Transparent,
                    uncheckedThumbColor = Color.White.copy(alpha = 0.85f),
                    uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                    uncheckedBorderColor = Color.White.copy(alpha = 0.6f),
                    disabledUncheckedThumbColor = Color.White.copy(alpha = 0.5f),
                    disabledUncheckedTrackColor = Color.White.copy(alpha = 0.08f),
                    disabledUncheckedBorderColor = Color.White.copy(alpha = 0.35f),
                ),
            )
        }
        if (!canOverlay) {
            Text(
                "First, let Foldate draw over other apps. Android asks for this because the animation sits on top " +
                    "of whatever app is open.",
                style = MaterialTheme.typography.bodySmall,
                color = soft,
            )
            Button(
                onClick = {
                    enableWhenAllowed = true
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                colors = onWhite,
            ) { Text("Allow display over other apps") }
        } else if (on) {
            Text(
                "Try it: with your phone unlocked, close it and open it again. Android doesn't let apps draw over " +
                    "the lock screen, so there's no animation while it's locked.",
                style = MaterialTheme.typography.bodySmall,
                color = soft,
            )
            if (!unrestricted) {
                Text(
                    "To save battery, your phone may stop Foldate in the background, and the animation with it. " +
                        "Letting it run unrestricted keeps it on; it only works while the hinge moves.",
                    style = MaterialTheme.typography.bodySmall,
                    color = soft,
                )
                Button(onClick = { askUnrestricted(context) }, colors = onWhite) { Text("Keep it running") }
            }
        }
        status.error?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .background(Color(0x55000000))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * The unfolding look, for Foldate's first-run guide: the animation playing on its own, every built-in one to pick
 * from, what it's made of, and whether folding gets one too. The Flow tab has the rest.
 */
@Composable
internal fun GuideLookPicker(hub: MotionHub) {
    val settings by hub.settings.settings.collectAsStateWithLifecycle()
    val look = settings.unfold
    val setLook: (VeilLook) -> Unit = { l -> hub.settings.update { it.copy(unfold = l) } }
    OnThisPhone(hub) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LoopPreview(look) }
            Section(title = "Animation") {
                Spacer(Modifier.height(12.dp))
                StyleGrid(look, settings.customs, setLook, onNew = null)
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    MaterialSection(look, setLook)
    Section {
        SwitchRow(
            "Animate folding too",
            settings.foldOn,
            subtitle = "Covers the inner screen as you close the phone",
            icon = FoldIcons.Flow,
        ) { on -> hub.settings.update { it.copy(foldOn = on) } }
    }
}

/** One plain line on what live mode is doing. */
private fun liveLine(on: Boolean, status: LiveStatus): String = when {
    !on -> "Off"
    !status.running -> "Starting…"
    !status.connected -> status.feed.ifEmpty { "Starting…" }
    status.link == LinkKind.SHIZUKU -> "On, with the Shizuku boost"
    status.link == LinkKind.BRIDGE -> "On, through the Mac bridge"
    else -> "On, with no setup"
}

/** How quickly the inner screen wakes: the optional Shizuku boost and early wake. */
@Composable
private fun SpeedSection(hub: MotionHub, settings: MotionSettings) {
    val status by hub.status.collectAsStateWithLifecycle()
    val boost by hub.boost.state.collectAsStateWithLifecycle()
    Section(title = "Speed") {
        BoostRows(hub.boost, boost, noSetupWakes = status.link == LinkKind.STANDARD && status.canSwitch)
        if (status.canSwitch) {
            RowDivider(64.dp)
            SwitchRow(
                "Wake the inner screen early",
                settings.earlyWake,
                subtitle = "Turns it on as you start opening",
                icon = FoldIcons.Timer,
            ) { want -> hub.settings.update { it.copy(earlyWake = want) } }
            if (settings.earlyWake) {
                RowDivider(64.dp)
                ChoiceBlock("How quickly", WakeSpeed.entries, settings.wakeSpeed, { it.label }, subtitle = settings.wakeSpeed.blurb) { v ->
                    hub.settings.update { it.copy(wakeSpeed = v) }
                }
            }
        }
    }
}

/** The optional Shizuku boost, one step at a time. */
@Composable
private fun BoostRows(boost: Boost, state: BoostState, noSetupWakes: Boolean) {
    val c = MaterialTheme.colorScheme
    val ready = state == BoostState.READY
    SettingRow(
        "Shizuku boost",
        subtitle = if (ready) "Reading the exact hinge angle" else "Optional, for the smoothest animation",
        icon = FoldIcons.Bolt,
        iconTint = if (ready) c.tertiary else c.primary,
    ) {
        StatusPill(if (ready) "On" else "Off", if (ready) c.tertiary else c.onSurfaceVariant)
    }
    Column(Modifier.padding(start = 64.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ready) {
            Hint(
                "The animation follows your hand all the way and pauses when you pause. After you restart your " +
                    "phone, open Shizuku and tap Start again; until then Foldate uses no-setup mode.",
            )
        } else {
            ShizukuSetup(
                boost,
                state,
                why =
                    if (noSetupWakes) {
                        "Foldate already turns the inner screen on as you start opening. Between the few checkpoints " +
                            "Android gives apps it estimates the hinge angle, so if you pause partway the animation " +
                            "may run ahead. Shizuku, a free helper app, lets Foldate read the exact angle. Setup " +
                            "takes about two minutes, once."
                    } else {
                        "Without setup, your phone may turn the inner screen on only about halfway open, so the animation plays " +
                            "over the second half of the movement. Shizuku, a free helper app, lets Foldate read the " +
                            "exact angle and turn the inner screen on as you start opening. Setup takes about two " +
                            "minutes, once."
                    },
            )
        }
    }
}

/** Debug builds: the last few folds and unfolds, and what the service is doing, for when something seems off. */
@Composable
private fun ActivitySection(hub: MotionHub) {
    val status by hub.status.collectAsStateWithLifecycle()
    val reports by hub.reports.collectAsStateWithLifecycle()
    var details by rememberSaveable { mutableStateOf(false) }
    if (reports.isEmpty() && !status.running) return
    Section(title = "Recent folds and unfolds") {
        if (reports.isEmpty()) {
            SettingRow("None yet", subtitle = "Close and open your phone, and each one shows up here")
        }
        reports.forEachIndexed { i, r ->
            if (i > 0) RowDivider()
            Text(
                "${r.number}. ${r.summary()}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        if (status.running) {
            RowDivider()
            SettingRow("Technical details", onClick = { details = !details }) {
                Text(if (details) "Hide" else "Show", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (details) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOfNotNull(
                        status.feed.takeIf { it.isNotEmpty() }?.let { "Feed: $it" },
                        status.states.takeIf { it.isNotEmpty() }?.let { "States: $it" },
                        status.earlyWake.takeIf { it.isNotEmpty() }?.let { "Early wake: $it" },
                        status.overlayFlag.takeIf { it.isNotEmpty() },
                    ).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

private val HUES = listOf(0f, 60f, 120f, 180f, 240f, 300f, 359.9f).map { Color.hsv(it, 1f, 1f) }

/** This phone's inner screen, so previews have its shape. */
private val LocalInnerScreen = compositionLocalOf { InnerScreen() }

private val InnerScreen.aspect get() = width.toFloat() / height

/** As wide as [most] on a wide screen like the Fold 8's; a taller one is narrower, so it takes about as much room. */
private fun InnerScreen.previewWidth(most: Dp): Dp = minOf(most, most * 0.8f * aspect)

/** The Fold 8's cover screen's width in pixels, held upright. */
private const val REAL_COVER_WIDTH = 1248f

/** Degrees between the angle slider's stops. */
private const val ANGLE_STEP = 5

private const val LOOP_MS = 2600
private const val TILE_ASPECT = 1.2f
private const val MAX_CUSTOMS = 12
private const val MAX_NAME = 24

/** Whether the phone leaves Foldate alone in the background (One UI's "Unrestricted" battery setting). */
internal fun runsUnrestricted(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

@SuppressLint("BatteryLife") // The animation must keep running in the background; asked for once, on the user's tap.
internal fun askUnrestricted(context: Context) {
    val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
    val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    for (intent in listOf(ask, fallback)) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        }
    }
}

internal fun notificationsAllowed(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
