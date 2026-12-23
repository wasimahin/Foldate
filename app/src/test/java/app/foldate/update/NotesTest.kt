// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesTest {
    @Test
    fun readsTheChangelogsMarkdown() {
        val md = "Fixes for what\ntesters reported.\n\n### Fixed\n- **Doors** opened [the wrong](https://x.y/z)\n  way.\n- `Another`.\n"
        assertEquals(
            listOf(
                NoteLine.Plain("Fixes for what testers reported."),
                NoteLine.Heading("Fixed"),
                NoteLine.Bullet("**Doors** opened the wrong way."),
                NoteLine.Bullet("Another."),
            ),
            Notes.lines(md),
        )
    }

    @Test
    fun boldPiecesStandApart() {
        assertEquals(listOf("Doors" to true, " opened." to false), Notes.pieces("**Doors** opened."))
        assertEquals(listOf("Plain" to false), Notes.pieces("Plain"))
    }

    @Test
    fun theHeadlineIsTheOpeningWords() {
        assertEquals("Animated cover screens. And more.", Notes.headline("Animated cover\nscreens. And more.\n\n### Added\n- **Clocks**"))
    }

    @Test
    fun withoutOpeningWordsItNamesTheFirstThings() {
        assertEquals("New clocks, Rain", Notes.headline("### Added\n- **New clocks:** seven.\n- **Rain** too.\n- Small things."))
        assertEquals("", Notes.headline(""))
    }

    @Test
    fun aLongHeadlineEndsAtAWord() {
        val out = Notes.headline("word ".repeat(100), max = 30)
        assertTrue(out.endsWith("word…"))
        assertTrue(out.length <= 31)
    }
}
