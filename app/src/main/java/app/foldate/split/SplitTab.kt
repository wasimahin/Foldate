// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldate.AppContainer
import app.foldate.ui.FoldIcons
import app.foldate.ui.MenuPage
import app.foldate.ui.MenuPages
import app.foldate.ui.PageHeader

/** What the Split tab's menu leads to. [group] is the heading it's under; [preview] keeps a picture of Side Home in view. */
internal enum class SplitPage(val title: String, val icon: ImageVector, val group: String, val preview: Boolean = false) {
    WAYS("Opening it", FoldIcons.SwipeUp, "Side Home"),
    LAYOUT("Layout", FoldIcons.Layout, "Side Home", preview = true),
    APPS("Apps", FoldIcons.Apps, "Side Home", preview = true),
    WIDGETS("Widgets", FoldIcons.Widgets, "Side Home", preview = true),
    BACKGROUND("Background", FoldIcons.Picture, "Side Home", preview = true),
    PAIRS("App pairs", FoldIcons.Split, "Split screen"),
    TIPS("Tips", FoldIcons.Spark, "Split screen"),
}

/** The Split tab: Side Home beside any app, pairs that open side by side in one tap, and tips for One UI's own split screen. */
@Composable
internal fun SplitTab(container: AppContainer, wide: Boolean, chosen: String?, onChoose: (String?) -> Unit) {
    val context = LocalContext.current
    val sideHome = container.sideHome
    val ways by sideHome.state.collectAsStateWithLifecycle()
    val layout by sideHome.layout.collectAsStateWithLifecycle()
    val saved by sideHome.saved.collectAsStateWithLifecycle()
    val widgets by container.widgets.side.collectAsStateWithLifecycle()
    val pairs by container.pairs.pairs.collectAsStateWithLifecycle()
    var accessOn by remember { mutableStateOf(SplitAccess.enabled(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { accessOn = SplitAccess.enabled(context) }

    fun valueOf(page: SplitPage): String = when (page) {
        SplitPage.WAYS -> when {
            !accessOn -> "Not set up"
            ways.bars && ways.tile -> "Bars, tile"
            ways.bars -> "Bars"
            ways.tile -> "Tile"
            else -> "Off"
        }
        SplitPage.LAYOUT -> layout.called(saved)
        SplitPage.APPS -> when {
            layout.show == SideShow.MINE -> "${layout.picked.size} picked"
            layout.hidden.isNotEmpty() -> "${layout.hidden.size} hidden"
            else -> "All"
        }
        SplitPage.WIDGETS -> if (widgets.isEmpty()) "None" else "${widgets.size}"
        SplitPage.BACKGROUND -> layout.back.label
        SplitPage.PAIRS -> if (pairs.isEmpty()) "None" else "${pairs.size}"
        SplitPage.TIPS -> ""
    }
    val pages = SplitPage.entries.map { page ->
        MenuPage(page.name, page.title, page.icon, page.group, valueOf(page), page.preview) { beside ->
            when (page) {
                SplitPage.WAYS -> {
                    // On the cover screen the menu already shows it.
                    if (beside) SideHomeCard()
                    WaysPage(sideHome, accessOn)
                }
                SplitPage.LAYOUT -> SideLayoutPage(sideHome)
                SplitPage.APPS -> SideAppsPage(container)
                SplitPage.WIDGETS -> SideWidgetsPage(container)
                SplitPage.BACKGROUND -> SideBackgroundPage(sideHome)
                SplitPage.PAIRS -> PairsPage(container)
                SplitPage.TIPS -> TipsPage()
            }
        }
    }
    MenuPages(wide, pages, chosen, onChoose, preview = { _, high -> SideHomePreview(container, high) }) { beside, _ ->
        PageHeader("Split", "Two apps side by side, and a home screen for either half")
        if (!beside) SideHomeCard(onSetUp = if (accessOn) null else { { onChoose(SplitPage.WAYS.name) } })
    }
}
