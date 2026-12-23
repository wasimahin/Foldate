// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import org.junit.Assert.assertEquals
import org.junit.Test

class SideHistoryTest {
    private val installed = setOf("a", "b", "c", "d", "e", "f", "g", "other")

    @Test
    fun theDockLeadsWithHabitsThenRunningApps() {
        val dock = SideHistory.suggest(
            beside = listOf("a", "b", "c"),
            paired = listOf("d"),
            recent = listOf("e", "a"),
            other = "other",
            installed = installed,
            running = listOf("f", "b"),
        )
        assertEquals(listOf("a", "b", "f", "d", "e"), dock)
    }

    @Test
    fun theDockSkipsTheAppBesideItAndAppsThatAreGone() {
        val dock = SideHistory.suggest(
            beside = emptyList(),
            paired = listOf("other", "gone"),
            recent = listOf("c"),
            other = "other",
            installed = installed,
            running = listOf("gone", "g"),
        )
        assertEquals(listOf("g", "c"), dock)
    }

    @Test
    fun clearingLeavesTheSettingsInTheSameFile() {
        val keys = listOf("recent", "beside:com.a", "tile", "bars", "layout", "layouts", "placement")
        assertEquals(listOf("recent", "beside:com.a"), keys.filter { SideHistory.ours(it) })
    }
}
