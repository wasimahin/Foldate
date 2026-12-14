// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

/**
 * One window as Android's accessibility window list reports it, in plain numbers so the reading below runs in unit
 * tests. [layer] is its place in the stack: higher is nearer the top.
 */
data class Win(
    val kind: Kind,
    val bounds: Box,
    val pkg: String? = null,
    val title: String? = null,
    val layer: Int = 0,
    val focused: Boolean = false,
) {
    enum class Kind { APP, DIVIDER, KEYBOARD, SYSTEM, OTHER }

    val area: Long get() = bounds.width.toLong().coerceAtLeast(0) * bounds.height.toLong().coerceAtLeast(0)
}

/**
 * Finds the split, or the one app, on screen from the window list Foldate's accessibility service sees.
 *
 * The split's divider is a window of its own ([Win.Kind.DIVIDER]); the halves lie either side of it, and each half's
 * app is the topmost app window that fills most of it (a dialog over an app is smaller, a pop-up window straddles
 * or floats). Without a divider in the list, two app windows that sit side by side (or stacked) and together cover
 * the screen count too.
 *
 * While the keyboard or the notification shade is open there's nothing to act on; the tile uses what was there before.
 */
object WindowSplit {
    /** Side Home's window title, which tells it apart from Foldate's other screens. */
    const val SIDE_HOME_TITLE = "Side Home"

    fun split(windows: List<Win>, display: Box, self: String? = null): SplitSnapshot? {
        if (covered(windows, display)) return null
        val apps = apps(windows)
        val displayArea = display.width.toLong() * display.height
        // A full-screen app on top hides any split under it.
        if (apps.first().area * 10 >= displayArea * 9) return null

        val halves = halvesFromDividers(windows, display) ?: halvesFromApps(apps, display) ?: return null
        val sideBySide = halves.first().height >= display.height * 0.9f
        val panes = halves.mapIndexed { i, half ->
            val app = apps.firstOrNull { fills(it.bounds, half) } ?: return null
            val side = when {
                i in 1 until halves.lastIndex -> Side.MIDDLE
                sideBySide && i == 0 -> Side.LEFT
                sideBySide -> Side.RIGHT
                i == 0 -> Side.TOP
                else -> Side.BOTTOM
            }
            val activity = if (app.pkg == self && app.title == SIDE_HOME_TITLE) SideHomeActivity::class.java.name else app.title.orEmpty()
            Pane(side, TaskEntry(id = -1, pkg = app.pkg ?: return null, activity = activity, bounds = app.bounds, visible = true, rootId = -1))
        }
        val focused = panes.firstOrNull { p -> apps.any { it.focused && fills(it.bounds, p.bounds) } }?.side
        return SplitSnapshot(panes, display, focused = focused)
    }

    /**
     * One app filling the screen, as the two halves it would split into (left and right on a wide screen, top and
     * bottom on a tall one). Not the home screen or Recents ([skip] holds the home apps), and not Foldate itself.
     */
    fun fullScreen(windows: List<Win>, display: Box, self: String?, skip: Set<String>): SplitSnapshot? {
        if (covered(windows, display)) return null
        val app = apps(windows).first()
        val pkg = app.pkg ?: return null
        val displayArea = display.width.toLong() * display.height
        if (app.area * 10 < displayArea * 9) return null
        if (pkg in skip || pkg == self) return null
        val wide = display.width >= display.height
        val halves = if (wide) {
            listOf(Side.LEFT to Box(display.left, display.top, display.centerX, display.bottom), Side.RIGHT to Box(display.centerX, display.top, display.right, display.bottom))
        } else {
            listOf(Side.TOP to Box(display.left, display.top, display.right, display.centerY), Side.BOTTOM to Box(display.left, display.centerY, display.right, display.bottom))
        }
        val panes = halves.map { (side, half) ->
            Pane(side, TaskEntry(id = -1, pkg = pkg, activity = app.title.orEmpty(), bounds = half, visible = true, rootId = -1))
        }
        return SplitSnapshot(panes, display, single = true)
    }

    /**
     * Nothing to act on: no app, the keyboard is up, or something big of the system's is over the apps (the shade,
     * Recents, a system dialog). The tile remembers what was on screen before them.
     */
    fun covered(windows: List<Win>, display: Box): Boolean {
        if (display.width <= 0 || display.height <= 0) return true
        if (windows.any { it.kind == Win.Kind.KEYBOARD && it.area > 0 }) return true
        val apps = apps(windows)
        if (apps.isEmpty()) return true
        val displayArea = display.width.toLong() * display.height
        val topApp = apps.first().layer
        return windows.any { it.kind == Win.Kind.SYSTEM && it.layer > topApp && it.area * 2 > displayArea }
    }

    /** The app windows, topmost first. */
    private fun apps(windows: List<Win>) = windows.filter { it.kind == Win.Kind.APP && it.area > 0 }.sortedByDescending { it.layer }

    /** The parts of the screen between the dividers (a tall divider splits left from right, a wide one top from bottom). */
    private fun halvesFromDividers(windows: List<Win>, display: Box): List<Box>? {
        val dividers = windows.filter { it.kind == Win.Kind.DIVIDER && it.area > 0 }
        if (dividers.isEmpty()) return null
        val upright = dividers.first().bounds.height > dividers.first().bounds.width
        val cuts = dividers.filter { (it.bounds.height > it.bounds.width) == upright }
            .map { if (upright) it.bounds.centerX else it.bounds.centerY }
            .filter { if (upright) it in display.left + 1 until display.right else it in display.top + 1 until display.bottom }
            .distinct().sorted()
        if (cuts.isEmpty()) return null
        val edges = listOf(if (upright) display.left else display.top) + cuts + (if (upright) display.right else display.bottom)
        return edges.zipWithNext().map { (a, b) ->
            if (upright) Box(a, display.top, b, display.bottom) else Box(display.left, a, display.right, b)
        }
    }

    /** No divider listed: the top two big app windows, if they share the screen without overlapping. */
    private fun halvesFromApps(apps: List<Win>, display: Box): List<Box>? {
        val displayArea = display.width.toLong() * display.height
        val big = apps.filter { it.area * 5 >= displayArea }
        val a = big.getOrNull(0)?.bounds ?: return null
        val b = big.drop(1).firstOrNull { overlap(it.bounds, a) * 20 < minOf(it.area, area(a)) }?.bounds ?: return null
        val sideBySide = a.height >= display.height * 0.85f && b.height >= display.height * 0.85f
        val stacked = a.width >= display.width * 0.85f && b.width >= display.width * 0.85f
        if (!sideBySide && !stacked) return null
        if ((area(a) + area(b)) * 10 < displayArea * 8) return null
        val (first, second) = if (sideBySide) listOf(a, b).sortedBy { it.left } else listOf(a, b).sortedBy { it.top }
        // Each half runs to the middle of the gap between them.
        return if (sideBySide) {
            val cut = (first.right + second.left) / 2
            listOf(Box(display.left, display.top, cut, display.bottom), Box(cut, display.top, display.right, display.bottom))
        } else {
            val cut = (first.bottom + second.top) / 2
            listOf(Box(display.left, display.top, display.right, cut), Box(display.left, cut, display.right, display.bottom))
        }
    }

    /** An app window that's essentially this half: inside it, and covering most of it. */
    private fun fills(w: Box, half: Box): Boolean {
        val shared = overlap(w, half)
        return shared * 10 >= area(w) * 9 && shared * 10 >= area(half) * 6
    }

    private fun area(b: Box) = b.width.toLong().coerceAtLeast(0) * b.height.toLong().coerceAtLeast(0)

    private fun overlap(a: Box, b: Box): Long {
        val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return if (w <= 0 || h <= 0) 0 else w.toLong() * h
    }
}
