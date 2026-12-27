// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetGridTest {
    private fun widget(id: Int, w: Int, h: Int, half: WidgetHalf = WidgetHalf.BOTH) = PlacedWidget(id, "com.example/.Widget$id", w, h, half)

    private fun spots(vararg widgets: PlacedWidget) = WidgetGrid.centered(WidgetGrid.pack(widgets.toList()))

    @Test
    fun `widgets take the first place they fit`() {
        val cells = WidgetGrid.pack(listOf(widget(1, 2, 2), widget(2, 2, 1), widget(3, 2, 1), widget(4, 4, 1)))
        assertEquals(listOf(WidgetCell(0, 0, 2, 2), WidgetCell(2, 0, 2, 1), WidgetCell(2, 1, 2, 1), WidgetCell(0, 2, 4, 1)), cells)
        assertEquals(3, WidgetGrid.rows(cells))
    }

    @Test
    fun `a small widget fills a gap left higher up`() {
        val cells = WidgetGrid.pack(listOf(widget(1, 3, 1), widget(2, 4, 1), widget(3, 1, 1)))
        assertEquals(WidgetCell(3, 0, 1, 1), cells[2])
    }

    @Test
    fun `widgets never overlap or leave the grid`() {
        val random = java.util.Random(7)
        repeat(200) {
            val all = List(random.nextInt(9)) { i -> widget(i, 1 + random.nextInt(4), 1 + random.nextInt(6)) }
            val seen = HashSet<Pair<Int, Int>>()
            for (c in WidgetGrid.pack(all)) {
                assertTrue(c.col >= 0 && c.col + c.w <= WidgetGrid.COLUMNS)
                for (x in c.col until c.col + c.w) for (y in c.row until c.row + c.h) assertTrue("$x,$y twice", seen.add(x to y))
            }
        }
    }

    @Test
    fun `a size the grid can't have is brought within it`() {
        assertEquals(WidgetCell(0, 0, 4, 6), WidgetGrid.pack(listOf(widget(1, 9, 20))).single())
    }

    @Test
    fun `rows with room left over are centered, together with what shares them`() {
        assertEquals(listOf(WidgetSpot(0.5f, 0f, 3, 2), WidgetSpot(0f, 2f, 4, 1)), spots(widget(1, 3, 2), widget(2, 4, 1)))
        assertEquals(
            listOf(WidgetSpot(0.5f, 0f, 1, 2), WidgetSpot(1.5f, 0f, 2, 1), WidgetSpot(1.5f, 1f, 2, 1)),
            spots(widget(1, 1, 2), widget(2, 2, 1), widget(3, 2, 1)),
        )
        assertEquals(emptyList<WidgetSpot>(), WidgetGrid.centered(emptyList()))
    }

    @Test
    fun `short widgets are level with the middle of a tall one`() {
        assertEquals(
            listOf(WidgetSpot(0f, 0f, 2, 2), WidgetSpot(2f, 0.5f, 1, 1), WidgetSpot(3f, 0.5f, 1, 1)),
            spots(widget(1, 2, 2), widget(2, 1, 1), widget(3, 1, 1)),
        )
        // A narrow one under a wide one, both beside a tall one.
        assertEquals(
            listOf(WidgetSpot(0f, 0f, 2, 2), WidgetSpot(2f, 0f, 2, 1), WidgetSpot(2.5f, 1f, 1, 1)),
            spots(widget(1, 2, 2), widget(2, 2, 1), widget(3, 1, 1)),
        )
    }

    @Test
    fun `centered widgets never overlap or leave the board`() {
        val chance = Random(7)
        repeat(2_000) {
            val all = List(chance.nextInt(1, 9)) { widget(it, chance.nextInt(1, 5), chance.nextInt(1, 5)) }
            val cells = WidgetGrid.pack(all)
            val spots = WidgetGrid.centered(cells)
            for (s in spots) assertTrue("$all", s.x >= 0f && s.x + s.w <= WidgetGrid.COLUMNS && s.y >= 0f && s.y + s.h <= WidgetGrid.rows(cells))
            for ((i, a) in spots.withIndex()) for (b in spots.drop(i + 1)) {
                assertTrue("$all", a.x + a.w <= b.x + 1e-3f || b.x + b.w <= a.x + 1e-3f || a.y + a.h <= b.y + 1e-3f || b.y + b.h <= a.y + 1e-3f)
            }
            assertEquals("as much room at both sides", spots.minOf { it.x }, WidgetGrid.COLUMNS - spots.maxOf { it.x + it.w }, 1e-3f)
        }
    }

    @Test
    fun `finds the widget under a finger`() {
        val cells = spots(widget(1, 2, 2), widget(2, 2, 1))
        assertEquals(0, WidgetGrid.at(cells, 1.9f, 1.9f))
        assertEquals(1, WidgetGrid.at(cells, 2f, 0.5f))
        assertEquals("it sits in the middle of the row", 1, WidgetGrid.at(cells, 3f, 1.4f))
        assertNull(WidgetGrid.at(cells, 3f, 1.6f))
        assertNull(WidgetGrid.at(cells, -0.1f, 0f))
    }

    @Test
    fun `starts at the size the widget asks for`() {
        assertEquals(3, WidgetGrid.span(3, 40f, 4))
        assertEquals(4, WidgetGrid.span(5, 40f, 4))
        // Android's own rule: 73 dp each, less the 16 dp between them.
        assertEquals(1, WidgetGrid.span(0, 40f, 4))
        assertEquals(2, WidgetGrid.span(0, 110f, 4))
        assertEquals(1, WidgetGrid.span(0, 0f, 4))
    }

    @Test
    fun `widgets survive being stored`() {
        val all = listOf(widget(12, 4, 2), widget(7, 1, 6, WidgetHalf.SECOND))
        assertEquals(all, PlacedWidget.decodeAll(PlacedWidget.encodeAll(all)))
        assertEquals(emptyList<PlacedWidget>(), PlacedWidget.decodeAll(null))
    }

    @Test
    fun `anything unreadable is skipped`() {
        val text = "1|com.a/.B|2|2|BOTH\nnonsense\nx|com.a/.B|2|2|BOTH\n2|nobody|2|2|BOTH\n3|com.a/.B|9|2|BOTH\n4|com.a/.B|2|0|BOTH\n5|com.a/.B|2|2|MIDDLE\n1|com.a/.C|2|2|BOTH"
        assertEquals(listOf(1 to WidgetHalf.BOTH, 5 to WidgetHalf.BOTH), PlacedWidget.decodeAll(text).map { it.id to it.half })
    }

    @Test
    fun `changes in one half leave the other half's widgets where they are`() {
        val left = widget(1, 2, 1, WidgetHalf.FIRST)
        val both = widget(2, 2, 1)
        val right = widget(3, 2, 1, WidgetHalf.SECOND)
        val all = listOf(left, right, both)
        val shown = listOf(left, both)
        assertEquals(listOf(both, right, left), withChanges(all, shown, listOf(both, left)))
        assertEquals(listOf(both, right), withChanges(all, shown, listOf(both)))
        val added = widget(4, 1, 1)
        assertEquals(listOf(left, right, both, added), withChanges(all, shown, listOf(left, both, added)))
        assertEquals(listOf(right), withChanges(all, shown, emptyList()))
    }
}
