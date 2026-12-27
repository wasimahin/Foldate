// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets

import app.foldate.widgets.own.OwnSpec
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Which half of the screen a widget is in, for Side Home. [FIRST] is the left (or top) one. */
enum class WidgetHalf(val label: String) { BOTH("Both halves"), FIRST("Left half only"), SECOND("Right half only") }

/**
 * One widget the user added: Android's number for it, whose it is ([provider], as `package/class`), and its size in the grid.
 * Foldate's own have [own], and a number below zero, which Android never gives out.
 */
data class PlacedWidget(
    val id: Int, val provider: String, val w: Int, val h: Int, val half: WidgetHalf = WidgetHalf.BOTH, val own: OwnSpec? = null,
) {
    fun encode() = "$id|$provider|$w|$h|${half.name}" + own?.let { "|${it.encode()}" }.orEmpty()

    /** The closest size to [w] by [h] that this widget can have. */
    fun sized(w: Int, h: Int) = copy(
        w = w.coerceIn(own?.kind?.leastW ?: 1, WidgetGrid.COLUMNS),
        h = h.coerceIn(1, own?.kind?.mostH ?: WidgetGrid.MAX_ROWS),
    )

    companion object {
        fun decode(line: String): PlacedWidget? {
            val p = line.split('|')
            if (p.size < 5 || '/' !in p[1]) return null
            // One of Foldate's own that this version doesn't know is left out, like a widget whose app is gone.
            val own = if (p[1] == OwnSpec.PROVIDER) OwnSpec.decode(p.getOrNull(5)) ?: return null else null
            return PlacedWidget(
                id = p[0].toIntOrNull() ?: return null,
                provider = p[1],
                w = p[2].toIntOrNull()?.takeIf { it in 1..WidgetGrid.COLUMNS } ?: return null,
                h = p[3].toIntOrNull()?.takeIf { it in 1..WidgetGrid.MAX_ROWS } ?: return null,
                half = WidgetHalf.entries.firstOrNull { it.name == p[4] } ?: WidgetHalf.BOTH,
                own = own,
            )
        }

        fun decodeAll(text: String?): List<PlacedWidget> = text.orEmpty().lines().mapNotNull { decode(it) }.distinctBy { it.id }

        fun encodeAll(widgets: List<PlacedWidget>) = widgets.joinToString("\n") { it.encode() }
    }
}

/** Where a widget is in the grid, in cells. */
data class WidgetCell(val col: Int, val row: Int, val w: Int, val h: Int)

/** Where a widget is drawn, in cells from the grid's top left: not always a whole number of them. */
data class WidgetSpot(val x: Float, val y: Float, val w: Int, val h: Int)

/** Widgets in a grid [COLUMNS] wide: each takes the first place it fits, in order, so there are never gaps to tidy up. */
object WidgetGrid {
    const val COLUMNS = 4
    const val MAX_ROWS = 6

    fun pack(widgets: List<PlacedWidget>): List<WidgetCell> {
        val taken = ArrayList<BooleanArray>()
        fun row(i: Int): BooleanArray {
            while (taken.size <= i) taken += BooleanArray(COLUMNS)
            return taken[i]
        }
        return widgets.map { widget ->
            val w = widget.w.coerceIn(1, COLUMNS)
            val h = widget.h.coerceIn(1, MAX_ROWS)
            var top = 0
            while (true) {
                val col = (0..COLUMNS - w).firstOrNull { left -> (top until top + h).all { r -> (left until left + w).none { row(r)[it] } } }
                if (col != null) {
                    for (r in top until top + h) for (c in col until col + w) row(r)[c] = true
                    return@map WidgetCell(col, top, w, h)
                }
                top++
            }
            @Suppress("UNREACHABLE_CODE") error("a widget always fits further down")
        }
    }

    fun rows(cells: List<WidgetCell>): Int = cells.maxOfOrNull { it.row + it.h } ?: 0

    /**
     * Where each widget goes, in cells, once what's left over is shared out evenly: a row that isn't full sits in the middle, and
     * so does a short widget beside a tall one.
     */
    fun centered(cells: List<WidgetCell>): List<WidgetSpot> {
        if (cells.isEmpty()) return emptyList()
        val all = arrange(cells.indices.toList(), cells)
        val left = (COLUMNS - all.w) / 2f
        return cells.mapIndexed { i, c -> all.at.getValue(i).let { (x, y) -> WidgetSpot(left + x, y, c.w, c.h) } }
    }

    /** Some widgets as one block, [w] by [h], and where each is in it. */
    private class Block(val w: Float, val h: Float, val at: Map<Int, Pair<Float, Float>>)

    private fun arrange(some: List<Int>, cells: List<WidgetCell>): Block {
        some.singleOrNull()?.let { return Block(cells[it].w.toFloat(), cells[it].h.toFloat(), mapOf(it to (0f to 0f))) }
        val rows = apart(some, { cells[it].row }) { cells[it].h }
        if (rows.size > 1) {
            val parts = rows.map { arrange(it, cells) }
            val wide = parts.maxOf { it.w }
            val at = HashMap<Int, Pair<Float, Float>>()
            var y = 0f
            for (p in parts) {
                for ((i, spot) in p.at) at[i] = spot.first + (wide - p.w) / 2f to spot.second + y
                y += p.h
            }
            return Block(wide, y, at)
        }
        val columns = apart(some, { cells[it].col }) { cells[it].w }
        if (columns.size > 1) {
            val parts = columns.map { arrange(it, cells) }
            val high = parts.maxOf { it.h }
            val at = HashMap<Int, Pair<Float, Float>>()
            var x = 0f
            for (p in parts) {
                for ((i, spot) in p.at) at[i] = spot.first + x to spot.second + (high - p.h) / 2f
                x += p.w
            }
            return Block(x, high, at)
        }
        // They interlock: they keep their places.
        val left = some.minOf { cells[it].col }
        val top = some.minOf { cells[it].row }
        return Block(
            (some.maxOf { cells[it].col + cells[it].w } - left).toFloat(), (some.maxOf { cells[it].row + cells[it].h } - top).toFloat(),
            some.associateWith { (cells[it].col - left).toFloat() to (cells[it].row - top).toFloat() },
        )
    }

    /** [some] in the groups that no widget reaches across, along one direction. */
    private fun apart(some: List<Int>, start: (Int) -> Int, size: (Int) -> Int): List<List<Int>> {
        val groups = ArrayList<MutableList<Int>>()
        var end = 0
        for (i in some.sortedBy(start)) {
            if (groups.isEmpty() || start(i) >= end) groups += ArrayList<Int>()
            groups.last() += i
            end = maxOf(end, start(i) + size(i))
        }
        return groups
    }

    /** The widget to change places with when one is dragged so its middle is at [x], [y] (in cells), or null for none. */
    fun at(spots: List<WidgetSpot>, x: Float, y: Float): Int? =
        spots.indexOfFirst { x >= it.x && x < it.x + it.w && y >= it.y && y < it.y + it.h }.takeIf { it >= 0 }

    /** A size in dp as cells, for a widget that doesn't say how many it wants: about 73 dp each, as Android advises. */
    fun cellsFor(dp: Float): Int = ceil((dp + 16f) / 73f).roundToInt().coerceAtLeast(1)

    /** How big a widget starts out: [target] is what it asks for in cells (0 for nothing), [minDp] its smallest size. */
    fun span(target: Int, minDp: Float, most: Int): Int = (if (target > 0) target else cellsFor(minDp)).coerceIn(1, most)
}
