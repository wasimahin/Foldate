// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.AppContainer
import app.foldate.BuildConfig
import app.foldate.ui.FoldIcons
import app.foldate.ui.Hint
import app.foldate.ui.MenuPage
import app.foldate.ui.MenuPages
import app.foldate.ui.PageColumn
import app.foldate.ui.PageHeader
import app.foldate.ui.PictureBox
import app.foldate.ui.Section
import app.foldate.ui.SectionBody
import app.foldate.ui.SwitchRow
import kotlin.math.roundToInt

/** What the Cover tab's menu leads to, each on a page of its own. [group] is the heading it's under. */
private enum class CoverPage(val title: String, val icon: ImageVector, val group: String) {
    DESIGNS("Designs", FoldIcons.Spark, "Look"),
    BACKGROUND("Background", FoldIcons.Picture, "Look"),
    CLOCK("Clock", FoldIcons.Clock, "Look"),
    TEXT("Date and text", FoldIcons.Letters, "Look"),
    WIDGETS("Widgets", FoldIcons.Widgets, "Look"),
    LAYOUT("Layout", FoldIcons.Layout, "Look"),
    MUSIC("Music modes", FoldIcons.Music, "Music"),
    SCREEN("Brightness", FoldIcons.Sun, "Screen"),
    FOLDING("Opening and folding", FoldIcons.Hinge, "Screen"),
}

/** The Cover tab: what the outer screen does while the phone is open, and while it opens and folds. */
@Composable
fun CoverTab(container: AppContainer, wide: Boolean, chosen: String?, onChoose: (String?) -> Unit) {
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
    val widgets by container.widgets.cover.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val box = remember { PictureBox(context, CoverScreen.ALWAYS_PICTURES) }
    // With the always-on screen off, only what happens while folding is left to set up.
    val pages = CoverPage.entries.filter { look.on || it == CoverPage.FOLDING }.map { page ->
        MenuPage(page.name, page.title, page.icon, page.group, valueOf(page, settings, widgets.size), preview = page != CoverPage.FOLDING) {
            CoverPageContent(page, container, settings, box)
        }
    }
    MenuPages(
        wide, pages, chosen, onChoose,
        preview = { key, high -> Preview(key == CoverPage.MUSIC.name, look, box, container, high) },
    ) { beside, high ->
        header()
        note()
        // The menu shows it as it is, music mode and all.
        if (look.on && !beside) AlwaysPreview(look, box, container, Modifier.fillMaxWidth().height(high), demo = false)
        Section(footer = if (look.on) null else "While the phone is open, the screen on its back shows a clock, widgets, pictures, or an animation that moves to your music.") {
            SwitchRow("Always-on cover screen", look.on) { v -> hub.settings.update { it.copy(always = it.always.copy(on = v)) } }
        }
    }
}

/** The cover screen as it is now. On a page about something else, a music mode doesn't get in the way of it. */
@Composable
private fun Preview(music: Boolean, look: AlwaysLook, box: PictureBox, container: AppContainer, high: Dp) {
    AlwaysPreview(if (music) look else look.copy(music = false), box, container, Modifier.fillMaxWidth().height(high), demo = music)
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
