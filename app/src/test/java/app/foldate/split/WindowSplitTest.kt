// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Window lists as Foldate's accessibility service saw them on an Android 16 large-screen emulator (2208 x 1840). */
class WindowSplitTest {
    private val display = Box(0, 0, 2208, 1840)
    private val statusBar = Win(Win.Kind.SYSTEM, Box(0, 0, 2208, 74), layer = 2)
    private val divider = Win(Win.Kind.DIVIDER, Box(1041, 815, 1167, 1025), title = "Split screen divider", layer = 1)
    private val chrome = Win(Win.Kind.APP, Box(0, 0, 1091, 1840), "com.android.chrome", "Chrome", layer = 0)
    private val clock = Win(Win.Kind.APP, Box(1117, 0, 2208, 1840), "com.google.android.deskclock", "Clock", layer = 0)
    private val handles = listOf(
        Win(Win.Kind.OTHER, Box(409, 1688, 682, 1756), title = "Foldate Side Home handle", layer = 3),
        Win(Win.Kind.OTHER, Box(1526, 1688, 1799, 1756), title = "Foldate Side Home handle", layer = 3),
    )

    @Test fun findsTheHalvesEitherSideOfTheDivider() {
        val s = WindowSplit.split(handles + statusBar + divider + chrome + clock, display)!!
        assertEquals(listOf(Side.LEFT, Side.RIGHT), s.panes.map { it.side })
        assertEquals("com.android.chrome", s.pane(Side.LEFT)!!.pkg)
        assertEquals("com.google.android.deskclock", s.pane(Side.RIGHT)!!.pkg)
        assertEquals("com.android.chrome", s.other(Side.RIGHT)!!.pkg)
        assertEquals(0.494f, s.ratio, 0.01f)
    }

    @Test fun knowsSideHomeFromFoldatesOtherScreens() {
        val sideHome = Win(Win.Kind.APP, Box(1117, 0, 2208, 1840), "app.foldate", WindowSplit.SIDE_HOME_TITLE, layer = 0)
        val s = WindowSplit.split(listOf(statusBar, divider, chrome, sideHome), display, self = "app.foldate")!!
        assertEquals(SideHomeActivity::class.java.name, s.pane(Side.RIGHT)!!.task.activity)
        val other = sideHome.copy(title = "Foldate")
        assertEquals("Foldate", WindowSplit.split(listOf(divider, chrome, other), display, self = "app.foldate")!!.pane(Side.RIGHT)!!.task.activity)
    }

    @Test fun theTopmostWindowThatFillsAHalfIsItsApp() {
        // A dialog over Chrome is smaller than the half; a pop-up window floats over both.
        val dialog = Win(Win.Kind.APP, Box(200, 600, 900, 1200), "com.android.chrome", "Dialog", layer = 5)
        val popUp = Win(Win.Kind.APP, Box(700, 300, 1500, 1300), "com.example.notes", "Notes", layer = 6)
        val s = WindowSplit.split(listOf(popUp, dialog, divider, chrome, clock), display)!!
        assertEquals("com.android.chrome", s.pane(Side.LEFT)!!.pkg)
        assertEquals("com.google.android.deskclock", s.pane(Side.RIGHT)!!.pkg)
    }

    @Test fun stackedHalves() {
        val wide = Win(Win.Kind.DIVIDER, Box(900, 900, 1300, 960), layer = 1)
        val top = Win(Win.Kind.APP, Box(0, 0, 2208, 915), "a.top", layer = 0)
        val bottom = Win(Win.Kind.APP, Box(0, 945, 2208, 1840), "b.bottom", layer = 0)
        val s = WindowSplit.split(listOf(wide, top, bottom), display)!!
        assertEquals(listOf(Side.TOP, Side.BOTTOM), s.panes.map { it.side })
        assertEquals("b.bottom", s.pane(Side.BOTTOM)!!.pkg)
    }

    @Test fun withoutADividerTwoAppsSideBySideStillCount() {
        val s = WindowSplit.split(listOf(statusBar, chrome, clock), display)!!
        assertEquals("com.google.android.deskclock", s.pane(Side.RIGHT)!!.pkg)
    }

    @Test fun noSplitWhenSomethingCoversIt() {
        // The keyboard is up.
        val keyboard = Win(Win.Kind.KEYBOARD, Box(0, 1100, 2208, 1840), layer = 4)
        assertNull(WindowSplit.split(listOf(keyboard, divider, chrome, clock), display))
        // The notification shade (a big system window above the apps).
        val shade = Win(Win.Kind.SYSTEM, display, layer = 4)
        assertNull(WindowSplit.split(listOf(shade, divider, chrome, clock), display))
        // A full-screen app on top.
        val full = Win(Win.Kind.APP, display, "com.android.settings", layer = 2)
        assertNull(WindowSplit.split(listOf(full, divider, chrome, clock), display))
    }

    @Test fun noSplitMidTransitionOrOnHome() {
        // The split's apps leave the list for a moment while it changes.
        assertNull(WindowSplit.split(listOf(statusBar, divider), display))
        val launcher = Win(Win.Kind.APP, display, "com.google.android.apps.nexuslauncher", layer = 0)
        assertNull(WindowSplit.split(listOf(statusBar, launcher), display))
        // One app beside empty space isn't a split.
        assertNull(WindowSplit.split(listOf(divider, chrome), display))
    }

    @Test fun sideHopKnowsWhichHalfItIsIn() {
        assertEquals(Side.LEFT, SideHop.halfOf(Box(0, 0, 1091, 1840), display))
        assertEquals(Side.RIGHT, SideHop.halfOf(Box(1117, 0, 2208, 1840), display))
        assertEquals(Side.RIGHT, SideHop.halfOf(Box(663, 0, 2208, 1840), display)) // 30:70
        assertEquals(Side.TOP, SideHop.halfOf(Box(0, 0, 2208, 915), display))
        assertEquals(Side.BOTTOM, SideHop.halfOf(Box(0, 945, 2208, 1840), display))
        assertNull(SideHop.halfOf(display, display))
        assertNull(SideHop.halfOf(Box(400, 300, 1400, 1300), display)) // a pop-up window
        assertNull(SideHop.halfOf(Box(0, 0, 0, 0), display))
    }

    // ── One app on its own ──────────────────────────────────────────────────

    private val settings = Win(Win.Kind.APP, Box(0, 0, 2208, 1840), "com.android.settings", "Settings", layer = 0)
    private val home = setOf("com.google.android.apps.nexuslauncher", "com.android.systemui")

    @Test fun oneAppSplitsIntoTwoHalvesItOwns() {
        val s = WindowSplit.fullScreen(listOf(statusBar, settings), display, "app.foldate", home)!!
        assertTrue(s.single)
        assertEquals(listOf(Side.LEFT, Side.RIGHT), s.panes.map { it.side })
        assertEquals(Box(0, 0, 1104, 1840), s.pane(Side.LEFT)!!.bounds)
        assertEquals(Box(1104, 0, 2208, 1840), s.pane(Side.RIGHT)!!.bounds)
        // Side Home on the right puts the app on the left: "the other app" is the app itself.
        assertEquals("com.android.settings", s.other(Side.RIGHT)!!.pkg)
        // Not a split.
        assertNull(WindowSplit.split(listOf(statusBar, settings), display))
    }

    @Test fun aTallScreenSplitsTopAndBottom() {
        val tall = Box(0, 0, 1840, 2208)
        val app = settings.copy(bounds = tall)
        val bar = statusBar.copy(bounds = Box(0, 0, 1840, 74))
        val s = WindowSplit.fullScreen(listOf(bar, app), tall, null, home)!!
        assertEquals(listOf(Side.TOP, Side.BOTTOM), s.panes.map { it.side })
        assertFalse(s.sideBySide)
    }

    @Test fun notTheHomeScreenFoldateOrAnythingCovered() {
        val launcher = settings.copy(pkg = "com.google.android.apps.nexuslauncher")
        assertNull(WindowSplit.fullScreen(listOf(statusBar, launcher), display, null, home))
        val foldate = settings.copy(pkg = "app.foldate")
        assertNull(WindowSplit.fullScreen(listOf(statusBar, foldate), display, "app.foldate", home))
        val keyboard = Win(Win.Kind.KEYBOARD, Box(0, 1100, 2208, 1840), layer = 4)
        assertNull(WindowSplit.fullScreen(listOf(statusBar, settings, keyboard), display, null, home))
        val shade = Win(Win.Kind.SYSTEM, Box(0, 0, 2208, 1840), layer = 5)
        assertNull(WindowSplit.fullScreen(listOf(shade, settings), display, null, home))
        assertTrue(WindowSplit.covered(listOf(shade, settings), display))
        // A dialog over the app: not the app on its own.
        val dialog = Win(Win.Kind.APP, Box(500, 500, 1700, 1300), "com.android.settings", "Dialog", layer = 1)
        assertNull(WindowSplit.fullScreen(listOf(statusBar, settings, dialog), display, null, home))
    }

    @Test fun aVideoWithTheWholeScreenStillCounts() {
        // The tile acts on what you were watching, status bar or not.
        assertNotNull(WindowSplit.fullScreen(listOf(settings), display, null, home))
    }

    @Test fun knowsWhichHalfYouAreUsing() {
        val s = WindowSplit.split(listOf(statusBar, divider, chrome, clock.copy(focused = true)), display)!!
        assertEquals(Side.RIGHT, s.focused)
        assertNull(WindowSplit.split(listOf(statusBar, divider, chrome, clock), display)!!.focused)
    }
}
