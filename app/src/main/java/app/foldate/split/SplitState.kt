// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

/** A rectangle in screen pixels. Plain numbers so the window reading runs in unit tests. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
}

/** One app's task as Android lists it: its id, the app it belongs to and where it sits. */
data class TaskEntry(val id: Int, val pkg: String, val activity: String, val bounds: Box, val visible: Boolean, val rootId: Int)

/** Which part of the screen a split app has. */
enum class Side { LEFT, MIDDLE, RIGHT, TOP, BOTTOM }

/** An app in one part of a split. */
data class Pane(val side: Side, val task: TaskEntry) {
    val pkg get() = task.pkg
    val bounds get() = task.bounds
}

/**
 * The split on screen: two apps (or three on One UI 9) sharing one display. [panes] run left to right, or top to
 * bottom when the apps are stacked.
 *
 * With [single], one app fills the screen and [panes] are the two halves it would split into, both its own: Side
 * Home can go into either, and the app moves to the other. [focused] is the half you're using, when known.
 */
data class SplitSnapshot(val panes: List<Pane>, val display: Box, val single: Boolean = false, val focused: Side? = null) {
    val sideBySide get() = panes.first().side == Side.LEFT
    fun pane(side: Side) = panes.firstOrNull { it.side == side }

    /** In a two-app split, the app that isn't on [side]. */
    fun other(side: Side) = panes.takeIf { it.size == 2 }?.firstOrNull { it.side != side }

    /** The first pane's share of the screen along the split, from 0 to 1. */
    val ratio: Float
        get() {
            val first = panes.first().bounds
            return if (sideBySide) first.width.toFloat() / display.width else first.height.toFloat() / display.height
        }
}
