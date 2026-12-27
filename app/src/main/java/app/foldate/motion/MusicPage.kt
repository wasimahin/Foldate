// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.Manifest
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.sound.ColorSpread
import app.foldate.sound.Hearing
import app.foldate.sound.MadeUpSound
import app.foldate.sound.SoundAccent
import app.foldate.sound.SoundAt
import app.foldate.sound.SoundDesign
import app.foldate.sound.SoundLook
import app.foldate.sound.SoundPainter
import app.foldate.sound.SoundPalette
import app.foldate.sound.SoundPart
import app.foldate.sound.SoundSource
import app.foldate.sound.WhenQuiet
import app.foldate.sound.WhilePlaying
import app.foldate.split.WallpaperWash
import app.foldate.ui.ChoiceBlock
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.Pills
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SectionBody
import app.foldate.ui.Segmented
import app.foldate.ui.SwitchRow

/** What a music mode's options are grouped by. */
private enum class MusicPart(val label: String) { MODE("Mode"), COLORS("Colors"), MOVEMENT("Motion"), SCREEN("Screen") }

/** The animation that moves to sound: whether it's on, which one, and everything about it. Only what matters to the chosen one is shown. */
@Composable
internal fun MusicPage(source: SoundSource, look: AlwaysLook, edit: ((AlwaysLook) -> AlwaysLook) -> Unit) {
    val s = look.sound
    val hearing by source.hearing.collectAsStateWithLifecycle()
    fun change(by: (SoundLook) -> SoundLook) = edit { it.copy(sound = by(it.sound)) }

    Section {
        SwitchRow("Music modes", look.music, subtitle = "While your phone plays something, the cover screen moves to it.", icon = FoldIcons.Music) { on ->
            edit { it.copy(music = on) }
        }
        if (look.music && (hearing == Hearing.NOT_ALLOWED || hearing == Hearing.REFUSED)) {
            RowDivider()
            HearingRow(source)
        }
    }
    if (hearing != Hearing.NOT_ALLOWED && hearing != Hearing.REFUSED) HearingWatch(source)
    if (!look.music) {
        Section(footer = "Pick one to start.") {
            SoundTiles(s, chosen = null) { v -> edit { it.copy(music = true, sound = it.sound.with(v)) } }
        }
        return
    }

    var part by rememberSaveable { mutableStateOf(MusicPart.MODE) }
    Segmented(MusicPart.entries, part, { it.label }) { part = it }
    when (part) {
        MusicPart.MODE -> ModePart(s, hearing, ::change)
        MusicPart.COLORS -> Section {
            Palettes(s, ::change)
            RowDivider()
            ChoiceBlock(
                "Colors go", ColorSpread.entries, s.spread, { it.label },
                subtitle = when (s.spread) {
                    ColorSpread.ACROSS -> "The bass has one color, and the highest notes another."
                    ColorSpread.LOUD -> "The stronger the sound, the further along the colors."
                    ColorSpread.TIME -> "They wander through all of them, slowly."
                },
            ) { v -> change { it.copy(spread = v) } }
            RowDivider()
            SwitchRow("Glow", s.glow, subtitle = "Soft light around everything that moves") { v -> change { it.copy(glow = v) } }
        }
        MusicPart.MOVEMENT -> Section {
            ChoiceBlock("Moves to", SoundPart.entries, s.part, { it.label }) { v -> change { it.copy(part = v) } }
            Amount("Feel", s.feel, "Calm", "Punchy") { v -> change { it.copy(feel = v) } }
            Amount("Strength", s.strength, "Gentle", "Strong") { v -> change { it.copy(strength = v) } }
            RowDivider()
            ChoiceBlock("On every beat", SoundAccent.entries, s.accent, { it.label }) { v -> change { it.copy(accent = v) } }
        }
        MusicPart.SCREEN -> Section(footer = "Listening stops by itself when nothing plays, so silence costs next to nothing.") {
            ChoiceBlock("Shown with it", WhilePlaying.entries, s.beside, { it.label }, subtitle = s.beside.blurb) { v -> change { it.copy(beside = v) } }
            RowDivider()
            ChoiceBlock("When nothing plays", WhenQuiet.entries, s.quiet, { it.label }, subtitle = s.quiet.blurb) { v -> change { it.copy(quiet = v) } }
        }
    }
}

/** Which one, and its shape. */
@Composable
private fun ModePart(s: SoundLook, hearing: Hearing, change: ((SoundLook) -> SoundLook) -> Unit) {
    val design = s.design
    Section(
        footer = when (hearing) {
            Hearing.HEARING -> "It's moving to what's playing now."
            Hearing.WAITING -> "Play something and it moves to that. Until then, the preview shows a made-up song."
            else -> "The preview moves to a made-up song."
        },
    ) {
        SoundTiles(s) { v -> change { it.with(v) } }
        Hint(design.blurb, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
    }
    Section(title = "Ready-made") {
        // What's shown with it and in silence stays: it's about the screen, not the design.
        val ready = SoundLook.PRESETS.map { (name, look) -> name to look.copy(quiet = s.quiet, beside = s.beside) }
        Pills(ready, ready.firstOrNull { it.second == s }, { it?.first.orEmpty() }, Modifier.padding(16.dp)) { v -> if (v != null) change { v.second } }
    }
    Section(title = "Shape") {
        Amount("Size", s.size, "Small", "Large", divider = false) { v -> change { it.copy(size = v) } }
        design.detail?.let { (low, high) ->
            Amount(if (design == SoundDesign.LINE || design == SoundDesign.ORB) "Shape" else "How many", s.detail, low, high) { v -> change { it.copy(detail = v) } }
        }
        if (design.thick) Amount("Thickness", s.thickness, "Thin", "Thick") { v -> change { it.copy(thickness = v) } }
        if (design.home != null) {
            RowDivider()
            ChoiceBlock("Where", SoundAt.entries, s.at, { it.label }) { v -> change { it.copy(at = v) } }
        }
        if (design.mirrors) {
            RowDivider()
            SwitchRow("Mirrored", s.mirror, subtitle = "Both sides are the same, with the bass in the middle.") { v -> change { it.copy(mirror = v) } }
        }
        if (design.caps) {
            RowDivider()
            SwitchRow("Falling marks", s.caps, subtitle = "They stay at the highest point for a moment, then fall.") { v -> change { it.copy(caps = v) } }
        }
    }
}

/** Notices when the permission is taken away in Android's settings, or given there. */
@Composable
private fun HearingWatch(source: SoundSource) = LifecycleResumeEffect(source) {
    source.recheck()
    onPauseOrDispose { }
}

/** Asks for what the sound animation needs, in plain words, or says why it doesn't work. */
@Composable
internal fun HearingRow(source: SoundSource) {
    HearingWatch(source)
    val hearing by source.hearing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun refusedOnce() = activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true
    // Android stops asking after two refusals; from then on it's only in its settings.
    var settingsOnly by rememberSaveable { mutableStateOf(false) }
    var before by rememberSaveable { mutableStateOf(false) }
    var askedAt by rememberSaveable { mutableLongStateOf(0L) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { given ->
        // Refused again, or answered before anyone could have. Closing the question isn't refusing.
        settingsOnly = !given && !refusedOnce() && (before || SystemClock.uptimeMillis() - askedAt < NOT_SHOWN_MS)
        source.recheck()
    }
    when (hearing) {
        Hearing.NOT_ALLOWED -> SectionBody {
            Text("Let Foldate hear what's playing", style = MaterialTheme.typography.bodyLarge)
            Hint(
                "Foldate looks at the sound your phone is playing, draws it, and forgets it. Nothing is recorded, kept or sent, and the " +
                    "microphone is never turned on. Android has no gentler question for this, so it asks whether Foldate may record audio. " +
                    "Choose “While using the app”.",
            )
            if (settingsOnly) {
                Hint("Android won't ask again. In the app's settings, open Permissions, then Microphone, and allow it.")
                Button(onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }
                }) { Text("Open settings") }
            } else {
                Button(onClick = {
                    before = refusedOnce()
                    askedAt = SystemClock.uptimeMillis()
                    ask.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text("Allow") }
            }
        }
        Hearing.REFUSED -> SectionBody {
            Text("Foldate can't hear what's playing", style = MaterialTheme.typography.bodyLarge)
            Hint("Another app that shows sound may be using it. Close that one, or restart the phone, then play something again.")
            Button(onClick = { source.recheck() }) { Text("Try again") }
        }
        else -> Unit
    }
}

/** Every design, small and moving, in the chosen colors. */
@Composable
private fun SoundTiles(look: SoundLook, chosen: SoundDesign? = look.design, onPick: (SoundDesign) -> Unit) {
    val time: State<Double> = sceneClock()
    val wallpaper = wallpaperLight()
    Tiles(SoundDesign.entries, 3, 1.05f, chosen, { it.label }, onPick) { design ->
        val painter = remember { SoundPainter().also { it.wallpaper = wallpaper } }
        val last = remember { doubleArrayOf(0.0) }
        return@Tiles {
            val now = time.value
            val dt = (now - last[0]).coerceIn(0.0, 0.1).toFloat()
            last[0] = now
            drawIntoCanvas { painter.draw(it.nativeCanvas, size.width, size.height, look.with(design), MadeUpSound.at(now), dt) }
        }
    }
}

@Composable
private fun wallpaperLight(): IntArray {
    val context = LocalContext.current
    return remember { WallpaperWash.of(context).let { intArrayOf(it.first.toArgb(), it.second.toArgb(), it.third.toArgb()) } }
}

@Composable
private fun Palettes(look: SoundLook, onChange: ((SoundLook) -> SoundLook) -> Unit) {
    val wallpaper = wallpaperLight()
    // As they're drawn.
    val painter = remember { SoundPainter().also { it.wallpaper = wallpaper } }
    SwatchBlock("Palette") {
        SoundPalette.entries.forEach { p ->
            val colors = painter.colors(look.copy(palette = p)).map { Color(it) }
            Swatch(p.label, colors[1], selected = p == look.palette, brush = Brush.linearGradient(colors)) { onChange { it.copy(palette = p) } }
        }
    }
    if (look.palette == SoundPalette.CUSTOM) {
        CoverColor(look.first, title = "From", usual = "Blue", usualColor = Color(SoundLook.FIRST)) { v -> onChange { it.copy(first = v) } }
        CoverColor(look.second, title = "To", usual = "Pink", usualColor = Color(SoundLook.SECOND)) { v -> onChange { it.copy(second = v) } }
    }
}

/** Quicker than this, Android gave the answer itself, without asking. */
private const val NOT_SHOWN_MS = 400L
