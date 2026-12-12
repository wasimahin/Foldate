// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlainNotesTest {
    @Test
    fun turnsChangelogMarkdownIntoPlainText() {
        val md = "### Added\n- **Liquid glass** works with [every](https://x.y/z) animation.\n- `Frost` slider.\n"
        assertEquals("ADDED\n• Liquid glass works with every animation.\n• Frost slider.", plainNotes(md))
    }

    @Test
    fun cutsLongNotesAtAWord() {
        val out = plainNotes("word ".repeat(1_000), max = 30)
        assertTrue(out.endsWith("…"))
        assertTrue(out.length <= 31)
    }
}
