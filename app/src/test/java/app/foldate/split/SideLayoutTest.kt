// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import android.content.ComponentName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SideLayoutTest {
    private fun app(pkg: String) = Launchable(pkg, pkg.uppercase(), ComponentName(pkg, "Main"))
    private val all = listOf("a", "b", "c", "d").map(::app)
    private fun List<Launchable>.pkgs() = map { it.pkg }

    @Test
    fun aLayoutComesBackAsItWasSaved() {
        val mine = SideLayout(
            name = "Work & play = 50%\n, ü", arrange = SideArrange.LIST, icons = SideIcons.LARGE, columns = 4, labels = false, search = SidePlace.BOTTOM,
            dock = SideDock.MINE, dockApps = listOf("com.a", "com.b"), show = SideShow.MINE, picked = listOf("com.z", "com.a"),
            hidden = listOf("com.h"), back = SideBack.PICTURE, color = -123456, picture = "17-0", spread = true, dim = 0.5f, blur = 0.75f,
        )
        val text = mine.encode()
        assertTrue("one line, so a list of them can be stored", '\n' !in text)
        assertEquals(mine, SideLayout.decode(text))
        assertEquals(SideLayout(), SideLayout.decode(SideLayout().encode()))
    }

    @Test
    fun whatItDoesntKnowTakesTheDefault() {
        assertNull(SideLayout.decode(null))
        assertNull(SideLayout.decode(""))
        assertEquals(SideLayout(labels = false), SideLayout.decode("arrange=SPIRAL&columns=99&dim=NaN&labels=false&nonsense&=x&new=1"))
        assertEquals(1f, SideLayout.decode("dim=7")!!.dim)
    }

    @Test
    fun itShowsTheAppsThatWereChosen() {
        assertEquals(listOf("a", "b", "c", "d"), SideLayout().apps(all).pkgs())
        assertEquals(listOf("a", "d"), SideLayout(hidden = listOf("b", "c", "gone")).apps(all).pkgs())
        // Only the picks, in the user's order. One that was uninstalled is left out.
        assertEquals(listOf("d", "a"), SideLayout(show = SideShow.MINE, picked = listOf("d", "gone", "a"), hidden = listOf("a")).apps(all).pkgs())
        assertTrue(SideLayout(show = SideShow.MINE).apps(all).isEmpty())
    }

    @Test
    fun theDockFollowsItsOwnChoice() {
        val suggested = { listOf(app("b"), app("c")) }
        assertEquals(listOf("b", "c"), SideLayout().dockFrom(all, suggested).pkgs())
        assertEquals("never a hidden app", listOf("c"), SideLayout(hidden = listOf("b")).dockFrom(all, suggested).pkgs())
        assertEquals(listOf("d", "a"), SideLayout(dock = SideDock.MINE, dockApps = listOf("d", "a")).dockFrom(all, suggested).pkgs())
        assertTrue(SideLayout(dock = SideDock.OFF).dockFrom(all) { error("not asked for") }.isEmpty())
    }

    @Test
    fun startingFromAnotherLayoutKeepsAppsAndBackground() {
        val mine = SideLayout(show = SideShow.MINE, picked = listOf("a"), back = SideBack.PICTURE, picture = "p", dim = 0.4f)
        for (p in SideLayout.PRESETS) {
            val next = mine.arrangedLike(p)
            assertEquals(p.arrange, next.arrange)
            assertEquals(p.columns, next.columns)
            assertEquals(mine, next.arrangedLike(SideLayout()))
        }
        assertEquals("the first is Side Home as it always was", SideLayout(), SideLayout().arrangedLike(SideLayout.PRESETS.first()))
    }

    @Test
    fun aLayoutIsCalledWhatItWasSavedAsOrWhatItsArrangedLike() {
        val classic = SideLayout()
        assertEquals("Classic", classic.called(emptyList()))
        // The apps and the background don't change what it's called; the arrangement does.
        assertEquals("Classic", classic.copy(picked = listOf("a"), back = SideBack.PICTURE).called(emptyList()))
        assertEquals("Yours", classic.copy(icons = SideIcons.LARGE).called(emptyList()))
        val mine = classic.copy(name = "Work", icons = SideIcons.LARGE)
        assertEquals("Work", mine.called(listOf(mine)))
        assertEquals("Yours", mine.copy(labels = false).called(listOf(mine)))
    }
}
