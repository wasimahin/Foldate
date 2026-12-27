// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

import app.foldate.motion.SlideEvery
import app.foldate.widgets.PlacedWidget
import app.foldate.widgets.WidgetGrid
import app.foldate.widgets.WidgetHalf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnWidgetTest {
    private val full = OwnSpec(
        kind = Kind.COUNTDOWN, face = Face.COUNT_RING, look = OwnLook(Material.COLOR, Lettering.DOTS, color = null, through = 0.25f, words = false),
        day = 20_835, name = "Lisbon & back | day=1\nsecond line, 100%", from = -3, pictures = listOf("1-0", "1-1"), every = SlideEvery.DAY,
        pair = "com.a/com.b", opens = OwnSpec.NOTHING,
    )

    @Test
    fun `a widget comes back as it was saved`() {
        assertEquals(full, OwnSpec.decode(full.encode()))
        for (kind in Kind.entries) assertEquals(OwnSpec(kind), OwnSpec.decode(OwnSpec(kind).encode()))
    }

    @Test
    fun `any name fits in the list of widgets`() {
        val placed = listOf(
            PlacedWidget(-2, OwnSpec.PROVIDER, 2, 2, WidgetHalf.FIRST, full),
            PlacedWidget(41, "com.a/com.a.Clock", 4, 1),
            PlacedWidget(-1, OwnSpec.PROVIDER, 4, 2, own = OwnSpec(Kind.CLOCK)),
        )
        assertEquals(placed, PlacedWidget.decodeAll(PlacedWidget.encodeAll(placed)))
    }

    @Test
    fun `a widget from a newer Foldate is left out, and an unknown design falls back`() {
        assertNull(PlacedWidget.decode("-1|foldate/own|2|2|BOTH|kind=TELEPORT"))
        assertNull(PlacedWidget.decode("-1|foldate/own|2|2|BOTH"))
        assertEquals(Face.STACKED, OwnSpec.decode("kind=CLOCK&face=HOLOGRAM&every=NEVER")?.face)
        // A design of another kind is no design of this one.
        assertEquals(Face.STACKED, OwnSpec.decode("kind=CLOCK&face=FULL")?.face)
    }

    @Test
    fun `picture names can't lead out of the folder`() {
        assertEquals(listOf("1-0", "x"), OwnSpec.decode("kind=PHOTO&pictures=..%2F1-0%2F.%2F%2Fx")?.pictures)
    }

    @Test
    fun `every size of every widget has a design that fills it`() {
        for (kind in Kind.entries) for (w in kind.leastW..WidgetGrid.COLUMNS) for (h in 1..kind.mostH) {
            assertTrue("$kind at $w by $h", kind.faces.any { it.suits(w, h) })
            for (face in kind.faces) assertTrue("$kind $face at $w by $h", kind.faceAt(face, w, h).suits(w, h))
        }
    }

    @Test
    fun `every design suits the size it starts out with`() {
        for (kind in Kind.entries) for (face in kind.faces) {
            assertEquals(face, kind.faceAt(face, face.w, face.h))
            assertEquals(face.w to face.h, PlacedWidget(-1, OwnSpec.PROVIDER, face.w, face.h, own = OwnSpec(kind, face)).sized(face.w, face.h).let { it.w to it.h })
        }
        // Each design belongs to one widget, so it can be told by its name.
        assertEquals(Face.entries.size, Kind.entries.sumOf { it.faces.size })
    }

    @Test
    fun `a size a widget can't have becomes the closest one`() {
        val year = PlacedWidget(-1, OwnSpec.PROVIDER, 4, 2, own = OwnSpec(Kind.YEAR))
        assertEquals(2 to 4, year.sized(1, 9).let { it.w to it.h })
        assertEquals(6, year.copy(own = OwnSpec(Kind.PHOTO)).sized(2, 9).h)
    }

    @Test
    fun `a look comes back as it was saved, and odd values don't break it`() {
        for ((_, look) in OwnLook.PRESETS) assertEquals(look, OwnLook.decode(look.encode()))
        assertEquals(full.look, OwnLook.decode(full.look!!.encode()))
        assertNull(OwnLook.decode(null))
        assertNull(OwnLook.decode(""))
        assertEquals(OwnLook(corners = 1f), OwnLook.decode("material=LAVA&corners=7&through=NaN&color=red&words=maybe"))
    }

    @Test
    fun `saved looks keep their names`() {
        val saved = listOf(SavedLook("Mine & yours", OwnLook(Material.LIGHT)), SavedLook("2 = 2", OwnLook(color = null)))
        assertEquals(saved, SavedLook.decodeAll(SavedLook.encodeAll(saved)))
        assertEquals(emptyList<SavedLook>(), SavedLook.decodeAll("material=GLASS\nname=\n"))
    }

    @Test
    fun `words and accents can be read on every surface, whatever the color`() {
        val colors = OwnLook.COLORS.map { it.second } + listOf(0xFF000000, 0xFF808080, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00).map { it.toInt() }
        for (material in listOf(Material.DARK, Material.LIGHT, Material.COLOR)) for (color in colors) {
            val p = OwnLook(material, color = color, through = 0f).palette(0xFF303C64.toInt())
            assertTrue("$material ${Integer.toHexString(color)} words", contrast(p.ink, p.surface) >= 4.5)
            assertTrue("$material ${Integer.toHexString(color)} accent", contrast(p.accent, p.surface) >= 3.0)
            assertTrue("$material ${Integer.toHexString(color)} on accent", contrast(p.onAccent, p.accent) >= 3.0)
        }
    }

    @Test
    fun `the dot lettering has whole letters`() {
        assertTrue(DotFont.has("0123456789 ABCDEFGHIJKLMNOPQRSTUVWXYZ 3h 12m 9:41 1,024 98% 128° -/."))
        assertFalse(DotFont.has("Łódź"))
        for ((c, rows) in DotFont.all) {
            assertEquals("$c", DotFont.ROWS, rows.size)
            assertEquals("$c", 1, rows.map { it.length }.distinct().size)
            assertTrue("$c", rows.all { row -> row.all { it == '#' || it == '.' } })
        }
    }
}
