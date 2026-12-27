// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.BuildConfig
import app.foldate.ui.FoldIcons
import app.foldate.ui.MenuPage
import app.foldate.ui.MenuPages
import app.foldate.ui.PageHeader
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private const val UNFOLDING = "UNFOLDING"
private const val FOLDING = "FOLDING"
private const val MATERIAL = "MATERIAL"
private const val TIMING = "TIMING"
private const val SPEED = "SPEED"
private const val RECENT = "RECENT"

/** Building a custom animation: a page under the one it was started from. */
private const val MAKING = "MAKING"

/** The Flow tab: the animation that covers every fold and unfold. */
@Composable
fun FlowTab(hub: MotionHub, wide: Boolean, chosen: String?, onChoose: (String?) -> Unit) {
    val settings by hub.settings.settings.collectAsStateWithLifecycle()
    val status by hub.status.collectAsStateWithLifecycle()
    fun update(change: (MotionSettings) -> MotionSettings) = hub.settings.update(change)
    // The custom animation being made or changed, and the page it's for.
    var draft by remember { mutableStateOf<CustomAnimation?>(null) }
    var draftFor by remember { mutableStateOf(UNFOLDING) }
    // Which of the two looks "Glass and color" is about, when they differ.
    var foldingMaterial by rememberSaveable { mutableStateOf(false) }
    fun edit(custom: CustomAnimation, page: String) {
        draft = custom
        draftFor = page
        onChoose(MAKING)
    }
    fun finish() {
        onChoose(draftFor)
        draft = null
    }

    val pages = buildList {
        add(
            MenuPage(UNFOLDING, "Unfolding", FoldIcons.Expand, "Look", nameOf(settings.unfold), preview = true) {
                LookSection(settings.unfold, settings, ::update, { edit(it, UNFOLDING) }) { l -> update { it.copy(unfold = l) } }
            },
        )
        val folding = when {
            !settings.foldOn -> "Off"
            settings.foldSame -> "Same look"
            else -> nameOf(settings.fold)
        }
        add(
            MenuPage(FOLDING, "Folding", FoldIcons.Hinge, "Look", folding, preview = true) {
                FoldingPage(settings, ::update) { edit(it, FOLDING) }
            },
        )
        val material = settings.unfold.let { if (it.glass) "Glass" else it.color.label }
        add(MenuPage(MATERIAL, "Glass and color", FoldIcons.Drop, "Look", material, preview = true) { MaterialPage(settings, foldingMaterial, { foldingMaterial = it }, ::update) })
        add(MenuPage(TIMING, "Timing", FoldIcons.Timer, "Movement", settings.feel.label, preview = true) { TimingSection(settings, ::update) })
        // Until the animation has started, Foldate can't tell whether this phone lets it wake the screen.
        if (!status.connected || status.canSwitch) {
            val speed = if (settings.earlyWake) settings.wakeSpeed.label else "Off"
            add(MenuPage(SPEED, "Speed", FoldIcons.Bolt, "Movement", speed) { SpeedSection(hub, settings) })
        }
        if (BuildConfig.DEBUG) add(MenuPage(RECENT, "Recent folds", FoldIcons.Doc, "Testing") { ActivitySection(hub) })
        draft?.let { d ->
            val isNew = settings.customs.none { it.id == d.id }
            add(
                MenuPage(MAKING, if (isNew) "Make your own" else "Edit ${d.name}", FoldIcons.Edit, preview = true, under = draftFor) {
                    CustomEditor(
                        d,
                        onChange = { draft = it },
                        onSave = { saved ->
                            update { s -> s.withCustom(saved).let { if (draftFor == FOLDING) it.copy(fold = it.fold.copy(custom = saved)) else it.copy(unfold = it.unfold.copy(custom = saved)) } }
                            finish()
                        },
                        onCancel = ::finish,
                    )
                },
            )
        }
    }
    OnThisPhone(hub) {
        MenuPages(
            wide, pages, chosen,
            onChoose = {
                draft = null
                onChoose(it)
            },
            preview = { key, high ->
                val making = draft
                if (key == MAKING && making != null) {
                    val look = if (draftFor == FOLDING) settings.fold else settings.unfold
                    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) { LoopPreview(look.copy(custom = making), high) }
                } else {
                    FlowPreview(settings, folding = key == FOLDING || (key == MATERIAL && foldingMaterial && settings.foldsItsOwnWay), high)
                }
            },
        ) { beside, high ->
            PageHeader("Flow", "The animation that covers every fold and unfold")
            LiveCard(hub, settings, picture = high.takeIf { !beside })
        }
    }
}

private fun nameOf(look: VeilLook) = look.custom?.name ?: look.style.label

/**
 * The animation on a small phone, playing real recorded folds, with a slider to move its hinge by hand. It plays by
 * itself whenever something about it changes, so every choice shows what it does.
 */
@Composable
private fun FlowPreview(settings: MotionSettings, folding: Boolean, high: Dp) {
    val rig = remember { PreviewRig(settings) }
    val slider = rememberSliderState(0f, 0, 0f..180f)
    var playing by remember { mutableStateOf(false) }
    fun play(fold: Boolean) {
        playing = true
        if (fold) rig.playFold(SystemClock.uptimeMillis()) else rig.playUnfold(SystemClock.uptimeMillis())
    }

    LaunchedEffect(settings, folding) {
        rig.update(settings)
        // Not for every step while a slider is dragged, only once it rests.
        delay(PLAY_AFTER_MS)
        play(folding)
    }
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

    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
        val aspect = LocalInnerScreen.current.aspect
        val room = maxWidth
        // The picture as tall as the controls beside it leave room for; on a slim cover screen they go below it.
        val picture = minOf(high, (room - CONTROLS_W - 18.dp) / aspect)
        val controls: @Composable (Boolean) -> Unit = { slim ->
            Controls(
                rig, slider.value, slim, ::play,
            ) { angle ->
                playing = false
                slider.value = angle
                rig.setHand(angle, SystemClock.uptimeMillis())
            }
        }
        if (picture >= LEAST_PICTURE) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                PreviewScreen(rig, picture)
                Box(Modifier.width(minOf(room - picture * aspect - 18.dp, 280.dp))) { controls(false) }
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PreviewScreen(rig, minOf(high * 0.8f, room / aspect))
                controls(true)
            }
        }
    }
}

/** What the hinge is doing, a slider to move it, and the two recordings. [slim]: in as little height as possible. */
@Composable
private fun Controls(rig: PreviewRig, angle: Float, slim: Boolean, onPlay: (fold: Boolean) -> Unit, onHand: (Float) -> Unit) {
    val slide = @Composable { modifier: Modifier ->
        Slider(angle, onHand, modifier.semantics { contentDescription = "Hinge angle" }, valueRange = 0f..180f)
    }
    val buttons = @Composable { modifier: Modifier ->
        Button({ onPlay(false) }, modifier, contentPadding = BUTTON_PADDING) { PlayLabel("Unfold") }
        FilledTonalButton({ onPlay(true) }, modifier, contentPadding = BUTTON_PADDING) { PlayLabel("Fold") }
    }
    if (slim) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            slide(Modifier.weight(1f))
            buttons(Modifier)
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HingeDiagram(rig.shownAngle, Modifier.size(34.dp))
            Column {
                Text("${rig.shownAngle.roundToInt()}°", style = MaterialTheme.typography.titleSmall)
                Text(
                    phaseText(rig.phase, rig.motion, rig.inner),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        slide(Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.weight(1f)) }
    }
}

@Composable
private fun PlayLabel(text: String) {
    Icon(FoldIcons.Play, null, Modifier.size(14.dp))
    Spacer(Modifier.width(6.dp))
    Text(text, maxLines = 1, softWrap = false)
}

/** What each phase of the animation means, in a few words. */
private fun phaseText(phase: VeilPhase, motion: Motion, inner: Boolean) = when (phase) {
    VeilPhase.IDLE, VeilPhase.DONE -> if (inner) "Open" else "Closed"
    VeilPhase.WAITING -> "Waking the screen"
    VeilPhase.FOLLOWING -> if (motion == Motion.OPENING) "Opening" else "Folding"
    VeilPhase.CLEARING -> "Clearing"
}

/** How long after a change the preview plays it. */
private const val PLAY_AFTER_MS = 250L

/** The least room the controls need beside the picture, and the smallest picture worth putting them beside. */
private val CONTROLS_W = 200.dp
private val LEAST_PICTURE = 140.dp
private val BUTTON_PADDING = PaddingValues(horizontal = 12.dp)
