// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The animations people make: saving, changing and deleting them. */
class CustomsTest {
    private val first = CustomAnimation("a", "First")
    private val second = CustomAnimation("b", "Second")

    @Test
    fun aNewOneGoesLast() {
        val s = MotionSettings().withCustom(first).withCustom(second)
        assertEquals(listOf(first, second), s.customs)
        // Saving doesn't choose it.
        assertNull(s.unfold.custom)
    }

    @Test
    fun aChangedOneChangesWhereverItsUsed() {
        val s = MotionSettings(customs = listOf(first, second)).let { it.copy(unfold = it.unfold.copy(custom = first), fold = it.fold.copy(custom = second)) }
        val changed = first.copy(name = "Better", soft = !first.soft)
        val next = s.withCustom(changed)
        assertEquals(listOf(changed, second), next.customs)
        assertEquals(changed, next.unfold.custom)
        assertEquals(second, next.fold.custom)
    }

    @Test
    fun aDeletedOneIsGoneAndTheStyleComesBack() {
        val s = MotionSettings(customs = listOf(first, second)).let { it.copy(unfold = it.unfold.copy(custom = first), fold = it.fold.copy(custom = second)) }
        val next = s.withoutCustom("a")
        assertEquals(listOf(second), next.customs)
        assertNull(next.unfold.custom)
        assertEquals(s.unfold.style, next.unfold.style)
        assertEquals(second, next.fold.custom)
    }
}
