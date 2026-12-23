// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.graphics.Color as Argb
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.foldate.ui.ChoiceBlock
import app.foldate.ui.FoldIcons
import app.foldate.ui.PageColumn
import app.foldate.ui.PictureBox
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SwitchRow
import java.util.Calendar
import kotlinx.coroutines.delay

/** Customize the always-on cover screen: the real thing, which stays in view, and everything that can be changed. */
@Composable
internal fun AlwaysEditor(hub: MotionHub, settings: MotionSettings, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val look = settings.always
    val context = LocalContext.current
    val box = remember { PictureBox(context, CoverScreen.ALWAYS_PICTURES) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 620.dp) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(300.dp).fillMaxHeight().padding(start = 24.dp, top = 8.dp, bottom = 24.dp)) {
                    EditorHeader(onClose)
                    // As wide as there's room for, so its height comes from that.
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        AlwaysPreview(look, box, Modifier.height(minOf(maxHeight, maxWidth / COVER_ASPECT)))
                    }
                }
                PageColumn(Modifier.weight(1f), padding = PaddingValues(start = 20.dp, end = 24.dp, top = 20.dp, bottom = 32.dp)) {
                    Controls(hub, look, box)
                }
            }
        } else {
            val tall = maxHeight
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.padding(start = 8.dp)) { EditorHeader(onClose) }
                AlwaysPreview(look, box, Modifier.fillMaxWidth().padding(vertical = 8.dp).height((tall * 0.32f).coerceIn(150.dp, 300.dp)))
                PageColumn(Modifier.weight(1f)) { Controls(hub, look, box) }
            }
        }
    }
}

@Composable
private fun EditorHeader(onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        IconButton(onClick = onClose) { Icon(FoldIcons.Back, "Back") }
        Text("Always-on", style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable
private fun Controls(hub: MotionHub, look: AlwaysLook, box: PictureBox) {
    fun edit(change: (AlwaysLook) -> AlwaysLook) = hub.settings.update { it.copy(always = change(it.always)) }

    Section(title = "Start from", footer = "Your pictures, message and brightness stay as they are.") {
        Presets(look, Modifier.padding(16.dp)) { next -> edit { it.designedLike(next) } }
    }

    Section(title = "Background") {
        ChoiceBlock("Show", AlwaysBack.entries, look.back, { it.label }) { v -> edit { it.copy(back = v) } }
        when (look.back) {
            AlwaysBack.ANIMATED -> {
                SceneTiles(look) { v -> edit { it.copy(scene = v) } }
                CoverColor(look.tint, usual = "Its own", usualColor = Color(ScenePainter.mainColor(look.scene))) { v -> edit { it.copy(tint = v) } }
                Amount("Speed", look.speed, "Slow", "Fast") { v -> edit { it.copy(speed = v) } }
                Amount("How much", look.amount, "A little", "A lot") { v -> edit { it.copy(amount = v) } }
            }
            AlwaysBack.PICTURES -> {
                Pictures(look, { hub.settings.settings.value.always }, box) { edit(it) }
                if (look.pictures.size > 1) {
                    ChoiceBlock("Change every", SlideEvery.entries, look.every, { it.label }) { v -> edit { it.copy(every = v) } }
                }
                SwitchRow("Fill the screen", look.fill, subtitle = "Off shows the whole picture, with black around it.") { v -> edit { it.copy(fill = v) } }
            }
            AlwaysBack.GLOW -> CoverColor(look.color) { v -> edit { it.copy(color = v) } }
            AlwaysBack.BLACK -> Unit
        }
    }

    Section(title = "Clock") {
        FaceTiles(look) { v -> edit { it.copy(clock = v) } }
        if (look.clock != ClockFace.NONE) {
            Amount("Size", look.clockSize, "Small", "Large") { v -> edit { it.copy(clockSize = v) } }
            RowDivider()
            ChoiceBlock(
                "Thickness", ClockWeight.entries, look.weight, { it.label },
                subtitle = if (look.weight == ClockWeight.MIXED && look.clock != ClockFace.DIAL) "The hours stand out from the minutes." else null,
            ) { v -> edit { it.copy(weight = v) } }
        }
        if (look.clock.digits) {
            RowDivider()
            ChoiceBlock("Hours", HourStyle.entries, look.hours, { it.label }) { v -> edit { it.copy(hours = v) } }
        }
        if (look.clock.seconds) {
            RowDivider()
            SwitchRow("Seconds", look.seconds, subtitle = if (look.clock == ClockFace.RING) "The ring goes round once a minute." else null) { v ->
                edit { it.copy(seconds = v) }
            }
        }
    }

    Section(title = "Text", footer = "The clock and text move a little every minute, which is kinder to the screen.") {
        ChoiceBlock("Font", ClockFont.entries, look.font, { it.label }, subtitle = "For the clock too") { v -> edit { it.copy(font = v) } }
        RowDivider()
        CoverColor(look.ink, usual = "White", usualColor = Color.White) { v -> edit { it.copy(ink = v) } }
        RowDivider()
        val today = remember { Calendar.getInstance() }
        ChoiceBlock("Date", DateStyle.entries, look.date, { s -> s.skeleton?.let { ClockPainter.dateText(it, today) } ?: "Off" }) { v ->
            edit { it.copy(date = v) }
        }
        RowDivider()
        SwitchRow("Battery level", look.battery) { v -> edit { it.copy(battery = v) } }
        RowDivider()
        SwitchRow("Next alarm", look.alarm, subtitle = "When there's one in the next 24 hours") { v -> edit { it.copy(alarm = v) } }
        RowDivider()
        Message(look.message) { text -> edit { it.copy(message = text) } }
        Amount("Text size", look.textSize, "Small", "Large") { v -> edit { it.copy(textSize = v) } }
    }

    Section(title = "Position") {
        ChoiceBlock("Height", TextPlace.entries, look.place, { it.label }) { v -> edit { it.copy(place = v) } }
        RowDivider()
        ChoiceBlock("Side", TextSide.entries, look.side, { it.label }) { v -> edit { it.copy(side = v) } }
        RowDivider()
        ChoiceBlock("Which way up", AlwaysTurn.entries, look.turn, { it.label }, subtitle = "For a phone standing on its side") { v ->
            edit { it.copy(turn = v) }
        }
    }

    Section(title = "Screen", footer = if (look.back == AlwaysBack.ANIMATED) "An animated background uses the most battery." else null) {
        Amount("Brightness", look.brightness, "Dim", "Bright", divider = false) { v -> edit { it.copy(brightness = v) } }
        RowDivider()
        SwitchRow("Only while charging", look.chargingOnly) { v -> edit { it.copy(chargingOnly = v) } }
    }
}

/** Every animation, small and moving, in the chosen color. */
@Composable
private fun SceneTiles(look: AlwaysLook, onPick: (AlwaysScene) -> Unit) {
    val time = sceneClock()
    Tiles(AlwaysScene.entries, 3, 1.05f, look.scene, { it.label }, onPick) { scene ->
        val painter = remember { ScenePainter() }
        return@Tiles { drawIntoCanvas { painter.draw(it.nativeCanvas, size.width, size.height, scene, look.tint, look.amount, time.value) } }
    }
}

/** Every clock, in the chosen font and thickness. */
@Composable
private fun FaceTiles(look: AlwaysLook, onPick: (ClockFace) -> Unit) {
    val context = LocalContext.current
    // At ten past ten, when every kind of clock looks its best.
    val at = remember { Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE, 10); set(Calendar.SECOND, 34) } }
    Tiles(ClockFace.entries, 4, 1f, look.clock, { it.label }, onPick) { face ->
        val painter = remember { ClockPainter(context) }
        return@Tiles {
            drawIntoCanvas {
                it.nativeCanvas.drawColor(Argb.BLACK)
                painter.drawFace(it.nativeCanvas, size.width, size.height, look.copy(clock = face), at)
            }
        }
    }
}

/** Seconds, moving on about 30 times a second while it's read on screen. */
@Composable
private fun sceneClock(): State<Double> = produceState(60.0) {
    var last = withFrameNanos { it }
    while (true) {
        delay(24)
        val now = withFrameNanos { it }
        value += ((now - last) / 1e9).coerceAtMost(0.1)
        last = now
    }
}

/** Options as pictures, [across] to a row; [picture] gives what to draw in each. */
@Composable
private fun <T> Tiles(
    options: List<T>,
    across: Int,
    aspect: Float,
    selected: T,
    label: (T) -> String,
    onPick: (T) -> Unit,
    picture: @Composable (T) -> (DrawScope.() -> Unit),
) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.chunked(across).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { option ->
                    val on = option == selected
                    val ring by animateColorAsState(if (on) c.primary else Color.Transparent, tween(180), label = "tile")
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .selectable(on, role = Role.RadioButton) { onPick(option) }
                            .padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspect)
                                .border(2.dp, ring, RoundedCornerShape(14.dp))
                                .padding(4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black),
                        ) { Canvas(Modifier.fillMaxSize(), picture(option)) }
                        Text(
                            label(option),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (on) c.primary else c.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
