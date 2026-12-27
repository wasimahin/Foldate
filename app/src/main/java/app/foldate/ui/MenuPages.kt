// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A row of a tab's menu. Rows of the same [group] share a card under that heading. */
sealed interface MenuEntry {
    val title: String
    val icon: ImageVector
    val group: String
}

/**
 * One row of a tab's menu and the page it opens. [value] says what the page is set to, in a word or two. [preview]:
 * the tab's preview stays in view above the page.
 */
class MenuPage(
    val key: String,
    override val title: String,
    override val icon: ImageVector,
    override val group: String = "",
    val value: String = "",
    val preview: Boolean = false,
    /** For a page opened from another one instead of from the menu: that one's key, which Back goes to. */
    val under: String? = null,
    /** The page itself, told whether the menu is beside it. */
    val content: @Composable ColumnScope.(beside: Boolean) -> Unit,
) : MenuEntry

/** A row of a tab's menu that opens something else: a web page ([external]), or a screen of its own. */
class MenuLink(
    override val title: String,
    override val icon: ImageVector,
    override val group: String,
    val external: Boolean = false,
    val onClick: () -> Unit,
) : MenuEntry

/**
 * A tab as a short menu, with everything one tap away from it. On the cover screen a page takes the menu's place, with
 * Back to return; on the inner screen the menu stays where it is and the page opens beside it.
 *
 * [chosen] is the open page's key, or null for the menu. [top] comes before the menu's rows: the tab's title and
 * whatever matters most in it. It's told whether a page is open beside it, and how tall a picture there may be.
 * [preview] draws the tab's picture for pages that have one, as tall as it's told.
 */
@Composable
fun MenuPages(
    wide: Boolean,
    rows: List<MenuEntry>,
    chosen: String?,
    onChoose: (String?) -> Unit,
    preview: (@Composable (key: String, high: Dp) -> Unit)? = null,
    top: @Composable ColumnScope.(beside: Boolean, high: Dp) -> Unit,
) {
    val pages = rows.filterIsInstance<MenuPage>()
    val open = pages.firstOrNull { it.key == chosen }
    // Each page is where it was when it's opened again.
    val places = rememberSaveableStateHolder()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tall = maxHeight
        if (wide && maxWidth >= BESIDE) {
            val page = open ?: pages.first()
            BackHandler(enabled = page.under != null) { onChoose(page.under) }
            Row(Modifier.fillMaxSize()) {
                PageColumn(Modifier.width(320.dp), padding = PaddingValues(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 32.dp)) {
                    top(true, 0.dp)
                    MenuRows(rows, selected = page.under ?: page.key, onChoose)
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (page.preview && preview != null) {
                        Column(Modifier.padding(top = 20.dp)) { preview(page.key, (tall * 0.38f).coerceIn(150.dp, 300.dp)) }
                    }
                    places.SaveableStateProvider(page.key) {
                        PageColumn(Modifier.weight(1f), padding = PaddingValues(start = 10.dp, end = 24.dp, top = 16.dp, bottom = 32.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (page.under != null) IconButton(onClick = { onChoose(page.under) }) { Icon(FoldIcons.Back, "Back") }
                                Text(page.title, Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                            }
                            page.content(this, true)
                        }
                    }
                }
            }
        } else if (open == null) {
            places.SaveableStateProvider(MENU) {
                PageColumn {
                    top(false, (tall * 0.36f).coerceIn(150.dp, 260.dp))
                    MenuRows(rows, selected = null, onChoose)
                }
            }
        } else {
            BackHandler { onChoose(open.under) }
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, end = 16.dp, top = 8.dp)) {
                    IconButton(onClick = { onChoose(open.under) }) { Icon(FoldIcons.Back, "Back") }
                    Text(
                        open.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (open.preview && preview != null) {
                    Column(Modifier.padding(vertical = 8.dp)) { preview(open.key, (tall * 0.32f).coerceIn(150.dp, 300.dp)) }
                }
                places.SaveableStateProvider(open.key) {
                    PageColumn(Modifier.weight(1f)) { open.content(this, false) }
                }
            }
        }
    }
}

@Composable
private fun MenuRows(rows: List<MenuEntry>, selected: String?, onChoose: (String?) -> Unit) {
    val listed = rows.filter { it !is MenuPage || it.under == null }
    for ((group, entries) in listed.groupBy { it.group }) {
        Section(title = group.ifEmpty { null }) {
            entries.forEachIndexed { i, entry ->
                if (i > 0) RowDivider(62.dp)
                when (entry) {
                    is MenuPage -> MenuRow(entry.title, entry.icon, entry.value, selected = entry.key == selected) { onChoose(entry.key) }
                    is MenuLink -> MenuRow(entry.title, entry.icon, "", external = entry.external, onClick = entry.onClick)
                }
            }
        }
    }
}

/** The key the menu's own place is kept under. */
private const val MENU = "menu"

/** From this width, the menu and a page fit beside each other. */
private val BESIDE = 660.dp
