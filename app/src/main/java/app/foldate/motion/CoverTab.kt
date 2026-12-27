// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.AppContainer
import app.foldate.BuildConfig
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.MenuRow
import app.foldate.ui.PageColumn
import app.foldate.ui.PageHeader
import app.foldate.ui.PictureBox
import app.foldate.ui.RowDivider
import app.foldate.ui.Section
import app.foldate.ui.SectionBody
import app.foldate.ui.SwitchRow
import kotlin.math.roundToInt

/** What the Cover tab's menu leads to, each on a page of its own. [group] is the heading it's under. */
private enum class CoverPage(val title: String, val icon: ImageVector, val group: CoverGroup) {
    DESIGNS("Designs", FoldIcons.Spark, CoverGroup.LOOK),
    BACKGROUND("Background", FoldIcons.Picture, CoverGroup.LOOK),
    CLOCK("Clock", FoldIcons.Clock, CoverGroup.LOOK),
    TEXT("Date and text", FoldIcons.Letters, CoverGroup.LOOK),
    WIDGETS("Widgets", FoldIcons.Widgets, CoverGroup.LOOK),
    LAYOUT("Layout", FoldIcons.Layout, CoverGroup.LOOK),
    MUSIC("Music modes", FoldIcons.Music, CoverGroup.MUSIC),
    SCREEN("Brightness", FoldIcons.Sun, CoverGroup.SCREEN),
    FOLDING("Opening and folding", FoldIcons.Hinge, CoverGroup.SCREEN),
}

private enum class CoverGroup(val title: String) { LOOK("Look"), MUSIC("Music"), SCREEN("Screen") }

/**
 * The Cover tab: what the outer screen does while the phone is open, and while it opens and folds. It's a short menu, and
 * everything is one tap away from it. On the inner screen the menu stays where it is and the page opens beside it.
 */
@Composable
fun CoverTab(container: AppContainer, wide: Boolean) {
    val hub = container.motion
    val settings by hub.settings.settings.collectAsStateWithLifecycle()
    val status by hub.status.collectAsStateWithLifecycle()
    val header = @Composable { PageHeader("Cover", "What the cover screen shows while your phone is open") }
    // Debug builds show it everywhere, so it can be checked on the emulator, which can't light both.
    val unable = status.connected && !status.canLightBoth
    val note = @Composable {
        when {
            !settings.live -> Section { SectionBody { Hint("This needs Fold animation, which is off. Turn it on in Flow.") } }
            unable -> Section { SectionBody { Hint("This phone doesn't let apps light both screens, so there's nothing to set up here.") } }
        }
    }
    if (unable && !BuildConfig.DEBUG) {
        PageColumn {
            header()
            note()
        }
        return
    }
    val look = settings.always
    val context = LocalContext.current
    val box = remember { PictureBox(context, CoverScreen.ALWAYS_PICTURES) }
    var chosen by rememberSaveable { mutableStateOf<CoverPage?>(null) }
    // With the always-on screen off, only what happens while folding is left to set up.
    val open = chosen?.takeIf { look.on || it == CoverPage.FOLDING }
    // Each page is where it was when it's opened again.
    val places = rememberSaveableStateHolder()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tall = maxHeight
        if (wide && maxWidth >= 660.dp) {
            val page = open ?: if (look.on) CoverPage.DESIGNS else CoverPage.FOLDING
            Row(Modifier.fillMaxSize()) {
                PageColumn(Modifier.width(320.dp), padding = PaddingValues(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 32.dp)) {
                    header()
                    note()
                    CoverMenu(container, settings, selected = page) { chosen = it }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (page != CoverPage.FOLDING) Preview(page, look, box, container, (tall * 0.38f).coerceIn(150.dp, 300.dp), Modifier.padding(top = 20.dp))
                    places.SaveableStateProvider(page.name) {
                        PageColumn(Modifier.weight(1f), padding = PaddingValues(start = 10.dp, end = 24.dp, top = 16.dp, bottom = 32.dp)) {
                            Text(page.title, Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                            CoverPageContent(page, container, settings, box)
                        }
                    }
                }
            }
        } else if (open == null) {
            places.SaveableStateProvider("menu") {
                PageColumn {
                    header()
                    note()
                    if (look.on) Preview(null, look, box, container, (tall * 0.36f).coerceIn(150.dp, 260.dp))
                    CoverMenu(container, settings, selected = null) { chosen = it }
                }
            }
        } else {
            BackHandler { chosen = null }
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, end = 16.dp, top = 8.dp)) {
                    IconButton(onClick = { chosen = null }) { Icon(FoldIcons.Back, "Back") }
                    Text(
                        open.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (open != CoverPage.FOLDING) Preview(open, look, box, container, (tall * 0.32f).coerceIn(150.dp, 300.dp), Modifier.padding(vertical = 8.dp))
                places.SaveableStateProvider(open.name) {
                    PageColumn(Modifier.weight(1f)) { CoverPageContent(open, container, settings, box) }
                }
            }
        }
    }
}

/** The cover screen as it is now. On a page about something else, a music mode doesn't get in the way of it. */
@Composable
private fun Preview(page: CoverPage?, look: AlwaysLook, box: PictureBox, container: AppContainer, high: Dp, modifier: Modifier = Modifier) = Box(modifier) {
    val music = page == CoverPage.MUSIC
    AlwaysPreview(if (page == null || music) look else look.copy(music = false), box, container, Modifier.fillMaxWidth().height(high), demo = music)
}

@Composable
private fun CoverMenu(container: AppContainer, settings: MotionSettings, selected: CoverPage?, onOpen: (CoverPage) -> Unit) {
    val look = settings.always
    Section(footer = if (look.on) null else "While the phone is open, the screen on its back shows a clock, widgets, pictures, or an animation that moves to your music.") {
        SwitchRow("Always-on cover screen", look.on) { v -> container.motion.settings.update { it.copy(always = it.always.copy(on = v)) } }
    }
    val widgets by container.widgets.cover.collectAsStateWithLifecycle()
    for (group in CoverGroup.entries) {
        val pages = CoverPage.entries.filter { it.group == group && (look.on || it == CoverPage.FOLDING) }
        if (pages.isEmpty()) continue
        Section(title = group.title) {
            pages.forEachIndexed { i, page ->
                if (i > 0) RowDivider(62.dp)
                MenuRow(page.title, page.icon, valueOf(page, settings, widgets.size), selected = page == selected) { onOpen(page) }
            }
        }
    }
}

/** What each page is set to, in a word or two. */
private fun valueOf(page: CoverPage, settings: MotionSettings, widgets: Int): String {
    val look = settings.always
    return when (page) {
        CoverPage.DESIGNS -> AlwaysLook.PRESETS.firstOrNull { look.designedLike(it.second) == look }?.first
            ?: settings.designs.firstOrNull { look.designedLike(it.look) == look }?.name ?: "Yours"
        CoverPage.BACKGROUND -> if (look.back == AlwaysBack.ANIMATED) look.scene.label else look.back.label
        CoverPage.CLOCK -> look.clock.label
        CoverPage.TEXT -> {
            val shown = listOfNotNull(
                "Date".takeIf { look.date != DateStyle.OFF }, "Battery".takeIf { look.battery }, "Alarm".takeIf { look.alarm },
                "Message".takeIf { look.message.isNotBlank() }, "City".takeIf { look.zone != null }, "Countdown".takeIf { look.countTo != null },
            )
            if (shown.size > 1) "${shown.first()} +${shown.size - 1}" else shown.firstOrNull() ?: "None"
        }
        CoverPage.WIDGETS -> if (widgets == 0) "None" else "$widgets"
        CoverPage.LAYOUT -> if (look.side == TextSide.CENTER) look.place.label else "${look.place.label} ${look.side.label.lowercase()}"
        CoverPage.MUSIC -> if (look.music) look.sound.design.label else "Off"
        CoverPage.SCREEN -> "${(look.brightness * 100).roundToInt()}%"
        CoverPage.FOLDING -> if (settings.bothScreens) "On" else "Off"
    }
}

@Composable
private fun CoverPageContent(page: CoverPage, container: AppContainer, settings: MotionSettings, box: PictureBox) {
    val look = settings.always
    fun edit(change: (AlwaysLook) -> AlwaysLook) = container.motion.settings.update { it.copy(always = change(it.always)) }
    when (page) {
        CoverPage.DESIGNS -> DesignsPage(container, settings)
        CoverPage.BACKGROUND -> BackgroundPage(container, look, box, ::edit)
        CoverPage.CLOCK -> ClockPage(look, ::edit)
        CoverPage.TEXT -> TextPage(look, ::edit)
        CoverPage.WIDGETS -> WidgetsPage(container, look, ::edit)
        CoverPage.LAYOUT -> LayoutPage(look, ::edit)
        CoverPage.MUSIC -> MusicPage(container.sound, look, ::edit)
        CoverPage.SCREEN -> ScreenPage(look, ::edit)
        CoverPage.FOLDING -> CoverSection(container.motion, settings)
    }
}
