// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import android.graphics.Color as Argb
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.AppContainer
import app.foldate.split.WallpaperWash
import app.foldate.ui.ChoiceBlock
import app.foldate.ui.Hint
import app.foldate.ui.PictureBox
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SwitchRow
import app.foldate.widgets.WidgetPlace
import app.foldate.widgets.WidgetSection
import java.util.Calendar
import kotlinx.coroutines.delay

/** Finished designs to start from, and the user's own. */
@Composable
internal fun DesignsPage(container: AppContainer, settings: MotionSettings) {
    val hub = container.motion
    val look = settings.always
    Section(footer = "Your pictures, widgets, message, music mode and brightness stay as they are.") {
        DesignTiles(look) { next -> hub.settings.update { it.copy(always = it.always.designedLike(next)) } }
    }
    Section(title = "Your own") { Designs(hub, settings) }
}

@Composable
internal fun BackgroundPage(container: AppContainer, look: AlwaysLook, box: PictureBox, edit: ((AlwaysLook) -> AlwaysLook) -> Unit) {
    Section(footer = if (look.music) "While something plays, your music mode takes its place." else null) {
        ChoiceBlock("Show", AlwaysBack.entries, look.back, { it.label }) { v -> edit { it.copy(back = v) } }
        when (look.back) {
            AlwaysBack.ANIMATED -> SceneTiles(look) { v -> edit { it.copy(scene = v) } }
            AlwaysBack.PICTURES -> {
                Pictures(look.pictures, box, clean = { container.motion.settings.settings.value.always.pictures }) { change ->
                    edit { it.copy(pictures = change(it.pictures)) }
                }
                if (look.pictures.size > 1) {
                    RowDivider()
                    ChoiceBlock("Change every", SlideEvery.entries, look.every, { it.label }) { v -> edit { it.copy(every = v) } }
                }
                RowDivider()
                SwitchRow("Fill the screen", look.fill, subtitle = "Off shows the whole picture, with black around it.") { v -> edit { it.copy(fill = v) } }
            }
            AlwaysBack.GLOW -> CoverColor(look.color) { v -> edit { it.copy(color = v) } }
            AlwaysBack.BLACK -> Hint("The easiest on the battery: black takes no light.", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
        }
    }
    if (look.back == AlwaysBack.ANIMATED) {
        Section(title = "Adjust") {
            CoverColor(look.tint, usual = "Its own", usualColor = Color(ScenePainter.mainColor(look.scene))) { v -> edit { it.copy(tint = v) } }
            Amount("Speed", look.speed, "Slow", "Fast") { v -> edit { it.copy(speed = v) } }
            Amount("How much", look.amount, "A little", "A lot") { v -> edit { it.copy(amount = v) } }
        }
    }
}

@Composable
internal fun ClockPage(look: AlwaysLook, edit: ((AlwaysLook) -> AlwaysLook) -> Unit) {
    Section { FaceTiles(look) { v -> edit { it.copy(clock = v) } } }
    if (look.clock != ClockFace.NONE) {
        Section(title = "Adjust") {
            Amount("Size", look.clockSize, "Small", "Large", divider = false) { v -> edit { it.copy(clockSize = v) } }
            RowDivider()
            ChoiceBlock(
                "Thickness", ClockWeight.entries, look.weight, { it.label },
                subtitle = if (look.weight == ClockWeight.MIXED && look.clock != ClockFace.DIAL) "The hours stand out from the minutes." else null,
            ) { v -> edit { it.copy(weight = v) } }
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
    }
    Section(title = "Font and color", footer = "For the date and text too.") {
        ChoiceBlock("Font", ClockFont.entries, look.font, { it.label }) { v -> edit { it.copy(font = v) } }
        RowDivider()
        CoverColor(look.ink, usual = "White", usualColor = Color.White) { v -> edit { it.copy(ink = v) } }
    }
}

@Composable
internal fun TextPage(look: AlwaysLook, edit: ((AlwaysLook) -> AlwaysLook) -> Unit) {
    Section(footer = "The clock and text move a little every minute, which is kinder to the screen.") {
        val today = remember { Calendar.getInstance() }
        ChoiceBlock("Date", DateStyle.entries, look.date, { s -> s.skeleton?.let { ClockPainter.dateText(it, today) } ?: "Off" }) { v ->
            edit { it.copy(date = v) }
        }
        RowDivider()
        SwitchRow("Battery level", look.battery, subtitle = "And how long until it's full, while it charges") { v -> edit { it.copy(battery = v) } }
        RowDivider()
        SwitchRow("Next alarm", look.alarm, subtitle = "When there's one in the next 24 hours") { v -> edit { it.copy(alarm = v) } }
        Amount("Text size", look.textSize, "Small", "Large") { v -> edit { it.copy(textSize = v) } }
    }
    Section(title = "More to show") {
        Message(look.message) { text -> edit { it.copy(message = text) } }
        RowDivider()
        SecondClock(look.zone) { id -> edit { it.copy(zone = id) } }
        RowDivider()
        Countdown(look.countTo, look.countName, onDay = { day -> edit { it.copy(countTo = day) } }) { name -> edit { it.copy(countName = name) } }
    }
}

@Composable
internal fun WidgetsPage(container: AppContainer, look: AlwaysLook, edit: ((AlwaysLook) -> AlwaysLook) -> Unit) {
    val widgets by container.widgets.cover.collectAsStateWithLifecycle()
    WidgetSection(
        container, widgets, WidgetPlace.COVER, most = MAX_WIDGETS, title = null,
        footer = "They're for looking at: the back of the phone doesn't react to touch, so your hand can't press anything. Everyone " +
            "around you can see them, so think twice about mail and messages.",
        extra = {
            ChoiceBlock("Where", WidgetsAt.entries, look.widgetsAt, { if (look.turn.degrees % 180 == 0) it.label else it.sideways }) { v ->
                edit { it.copy(widgetsAt = v) }
            }
        },
    ) { container.widgets.setCover(it) }
}

@Composable
internal fun LayoutPage(look: AlwaysLook, edit: ((AlwaysLook) -> AlwaysLook) -> Unit) = Section(footer = "Widgets make room for the clock and text by themselves.") {
    ChoiceBlock("Clock and text", TextPlace.entries, look.place, { it.label }) { v -> edit { it.copy(place = v) } }
    RowDivider()
    ChoiceBlock("Side", TextSide.entries, look.side, { it.label }) { v -> edit { it.copy(side = v) } }
    RowDivider()
    ChoiceBlock("Which way up", AlwaysTurn.entries, look.turn, { it.label }, subtitle = "For a phone standing on its side") { v -> edit { it.copy(turn = v) } }
}

@Composable
internal fun ScreenPage(look: AlwaysLook, edit: ((AlwaysLook) -> AlwaysLook) -> Unit) = Section(
    footer = "It uses the least battery with a black background and low brightness, and the most with an animation. It goes off with the " +
        "inner screen, and steps aside for the camera, battery saver and a hot phone.",
) {
    Amount("Brightness", look.brightness, "Dim", "Bright", divider = false) { v -> edit { it.copy(brightness = v) } }
    RowDivider()
    ChoiceBlock("At night", AtNight.entries, look.night, { it.label }, subtitle = NIGHT_HOURS) { v -> edit { it.copy(night = v) } }
    RowDivider()
    ChoiceBlock(
        "Stay on", StayOn.entries, look.stay, { it.label },
        subtitle = if (look.stay == StayOn.ALWAYS) null else "Then it goes off, to save battery, until you next open or unlock the phone.",
    ) { v -> edit { it.copy(stay = v) } }
    RowDivider()
    SwitchRow("Only while charging", look.chargingOnly) { v -> edit { it.copy(chargingOnly = v) } }
}

/** Every finished design as a small cover screen. */
@Composable
private fun DesignTiles(look: AlwaysLook, onPick: (AlwaysLook) -> Unit) {
    // Trying one doesn't lose what the user had made: it stays here to go back to.
    var yours by remember { mutableStateOf<AlwaysLook?>(null) }
    val ready = AlwaysLook.PRESETS.map { (name, preset) -> name to look.designedLike(preset) }
    val all = listOfNotNull(yours?.let { "Yours" to look.designedLike(it) }) + ready
    val context = LocalContext.current
    val time = sceneClock()
    val at = remember { tenPastTen() }
    Tiles(
        all, 3, 0.8f, all.firstOrNull { it.second == look }, { it.first },
        onPick = { next ->
            if (ready.none { it.second == look }) yours = look
            onPick(next.second)
        },
        front = { (name, preset) ->
            val clock = remember(name) { ClockPainter(context) }
            // Only the design: what else is on the screen would be too small to tell.
            val shown = preset.copy(battery = false, alarm = false, message = "", zone = null, countTo = null, turn = AlwaysTurn.UP);
            { drawIntoCanvas { clock.draw(it.nativeCanvas, size.width, size.height, shown, at, over = false) } }
        },
    ) { (name, preset) ->
        val scenes = remember(name) { ScenePainter() }
        val glow = remember(name) { CoverPainter(WallpaperWash.of(context)) };
        {
            drawIntoCanvas {
                when (preset.back) {
                    AlwaysBack.ANIMATED -> scenes.draw(it.nativeCanvas, size.width, size.height, preset.scene, preset.tint, preset.amount, time.value)
                    AlwaysBack.GLOW, AlwaysBack.PICTURES ->
                        glow.drawBack(it.nativeCanvas, size.width, size.height, CoverLook(style = CoverStyle.GLOW, color = preset.color, drift = 0f), 0f)
                    AlwaysBack.BLACK -> Unit
                }
            }
        }
    }
}

/** Ten past ten, when every kind of clock looks its best. */
private fun tenPastTen(): Calendar =
    Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE, 10); set(Calendar.SECOND, 34) }

/** Every animation, small and moving, in the chosen color. */
@Composable
internal fun SceneTiles(look: AlwaysLook, onPick: (AlwaysScene) -> Unit) {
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
    val at = remember { tenPastTen() }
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
internal fun sceneClock(): State<Double> = produceState(60.0) {
    var last = withFrameNanos { it }
    while (true) {
        delay(24)
        val now = withFrameNanos { it }
        value += ((now - last) / 1e9).coerceAtMost(0.1)
        last = now
    }
}

/** Options as pictures, [across] to a row; [picture] gives what to draw in each, and [front] what goes over it but seldom changes. */
@Composable
internal fun <T> Tiles(
    options: List<T>,
    across: Int,
    aspect: Float,
    selected: T?,
    label: (T) -> String,
    onPick: (T) -> Unit,
    front: (@Composable (T) -> (DrawScope.() -> Unit))? = null,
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
                        ) {
                            Canvas(Modifier.fillMaxSize(), picture(option))
                            if (front != null) Canvas(Modifier.fillMaxSize(), front(option))
                        }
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

private const val MAX_WIDGETS = 4
private const val NIGHT_HOURS = "From 10 in the evening to 7 in the morning"
