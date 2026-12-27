// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import java.net.URLDecoder
import java.net.URLEncoder

enum class SideArrange(val label: String) { GRID("Grid"), LIST("List") }

/** An app icon's size in dp. */
enum class SideIcons(val label: String, val dp: Int) { SMALL("Small", 46), MEDIUM("Medium", 58), LARGE("Large", 74) }

enum class SidePlace(val label: String) { TOP("Top"), BOTTOM("Bottom"), OFF("Off") }

enum class SideDock(val label: String) { SUGGESTED("Suggestions"), MINE("My apps"), OFF("Off") }

enum class SideShow(val label: String) { ALL("All apps"), MINE("Only my picks") }

enum class SideBack(val label: String) { COLORS("Colors"), PICTURE("Picture") }

/** Everything the user can change about Side Home. The defaults are Side Home as it always was. */
data class SideLayout(
    /** What the user called it, once saved. */
    val name: String = "",
    val arrange: SideArrange = SideArrange.GRID,
    val icons: SideIcons = SideIcons.MEDIUM,
    /** Icons in a row; 0 fits as many as there's room for. */
    val columns: Int = 0,
    val labels: Boolean = true,
    val search: SidePlace = SidePlace.TOP,
    val dock: SideDock = SideDock.SUGGESTED,
    val dockApps: List<String> = emptyList(),
    val show: SideShow = SideShow.ALL,
    /** For [SideShow.MINE]: the apps to show, in the user's order. */
    val picked: List<String> = emptyList(),
    /** For [SideShow.ALL]: apps left out. Searching still finds them. */
    val hidden: List<String> = emptyList(),
    val back: SideBack = SideBack.COLORS,
    /** The backdrop's color; null takes the wallpaper's own. */
    val color: Int? = null,
    /** A file name in Side Home's [app.foldate.ui.PictureBox]. */
    val picture: String? = null,
    /** The picture covers the whole screen, and each half shows its part of it. */
    val spread: Boolean = false,
    /** How much darker, and how blurred, the picture is: 0 to 1. */
    val dim: Float = 0.25f,
    val blur: Float = 0f,
) {
    /** What's in the grid or list, before any searching. */
    fun apps(all: List<Launchable>): List<Launchable> = when (show) {
        SideShow.ALL -> if (hidden.isEmpty()) all else hidden.toHashSet().let { h -> all.filter { it.pkg !in h } }
        SideShow.MINE -> ordered(all, picked)
    }

    /** What's in the dock. [suggested] is asked only when it's wanted, and never brings up a hidden app. */
    fun dockFrom(all: List<Launchable>, suggested: () -> List<Launchable>): List<Launchable> = when (dock) {
        SideDock.SUGGESTED -> suggested().filter { show == SideShow.MINE || it.pkg !in hidden }
        SideDock.MINE -> ordered(all, dockApps)
        SideDock.OFF -> emptyList()
    }

    private fun ordered(all: List<Launchable>, pkgs: List<String>): List<Launchable> {
        val byPkg = all.associateBy { it.pkg }
        return pkgs.mapNotNull { byPkg[it] }
    }

    /** This layout arranged like [other], keeping the apps and the background. */
    fun arrangedLike(other: SideLayout) = copy(
        arrange = other.arrange, icons = other.icons, columns = other.columns, labels = other.labels, search = other.search, dock = other.dock,
    )

    /** The name of the saved layout it is, or of the one of Foldate's it's arranged like. */
    fun called(saved: List<SideLayout>): String =
        saved.firstOrNull { it == this }?.name ?: PRESETS.firstOrNull { arrangedLike(it) == this }?.name ?: "Yours"

    fun encode(): String = listOf(
        "name" to name, "arrange" to arrange.name, "icons" to icons.name, "columns" to "$columns", "labels" to "$labels",
        "search" to search.name, "dock" to dock.name, "dockApps" to dockApps.joinToString(","), "show" to show.name,
        "picked" to picked.joinToString(","), "hidden" to hidden.joinToString(","), "back" to back.name,
        "color" to (color?.toString() ?: ""), "picture" to picture.orEmpty(), "spread" to "$spread", "dim" to "$dim", "blur" to "$blur",
    ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

    companion object {
        const val MAX_DOCK = 5

        /** Anything missing or unknown (from an older or newer Foldate) takes its default. */
        fun decode(text: String?): SideLayout? {
            if (text.isNullOrBlank()) return null
            val map = text.split('&').mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null else part.take(i) to runCatching { URLDecoder.decode(part.substring(i + 1), "UTF-8") }.getOrDefault("")
            }.toMap()
            val d = SideLayout()
            fun list(key: String) = map[key].orEmpty().split(',').filter { it.isNotBlank() }.distinct()
            return SideLayout(
                name = map["name"].orEmpty(),
                arrange = pick(map["arrange"], d.arrange),
                icons = pick(map["icons"], d.icons),
                columns = map["columns"]?.toIntOrNull()?.takeIf { it in COLUMNS } ?: d.columns,
                labels = map["labels"]?.toBooleanStrictOrNull() ?: d.labels,
                search = pick(map["search"], d.search),
                dock = pick(map["dock"], d.dock),
                dockApps = list("dockApps").take(MAX_DOCK),
                show = pick(map["show"], d.show),
                picked = list("picked"),
                hidden = list("hidden"),
                back = pick(map["back"], d.back),
                color = map["color"]?.toIntOrNull(),
                picture = map["picture"]?.takeIf { it.isNotBlank() },
                spread = map["spread"]?.toBooleanStrictOrNull() ?: d.spread,
                dim = (map["dim"]?.toFloatOrNull()?.takeIf { it.isFinite() } ?: d.dim).coerceIn(0f, 1f),
                blur = (map["blur"]?.toFloatOrNull()?.takeIf { it.isFinite() } ?: d.blur).coerceIn(0f, 1f),
            )
        }

        private inline fun <reified E : Enum<E>> pick(name: String?, fallback: E): E =
            enumValues<E>().firstOrNull { it.name == name } ?: fallback

        /** 0 is automatic. */
        val COLUMNS = listOf(0, 2, 3, 4, 5, 6)

        /** Places to start from. */
        val PRESETS = listOf(
            SideLayout("Classic"),
            SideLayout("Big icons", icons = SideIcons.LARGE, columns = 3, search = SidePlace.BOTTOM, dock = SideDock.OFF),
            SideLayout("Compact", icons = SideIcons.SMALL, columns = 6, labels = false),
            SideLayout("List", arrange = SideArrange.LIST, dock = SideDock.OFF),
            SideLayout("Just apps", search = SidePlace.OFF, dock = SideDock.OFF),
        )
    }
}
