// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.split

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppPairTest {
    @Test
    fun pairsSurviveSavingAndLoading() {
        val pairs = listOf(AppPair("com.android.chrome", "com.google.android.gm"), AppPair("a.b", "c.d"))
        assertEquals(pairs, AppPair.decodeAll(AppPair.encodeAll(pairs)))
    }

    @Test
    fun brokenOrRepeatedLinesAreDropped() {
        val text = "com.a|com.b\n\ncom.a|com.b\njunk\ncom.c|com.c\n|com.d\ncom.e|com.f|com.g\n com.h | com.i "
        assertEquals(listOf(AppPair("com.a", "com.b"), AppPair("com.h", "com.i")), AppPair.decodeAll(text))
        assertEquals(emptyList<AppPair>(), AppPair.decodeAll(null))
        assertNull(AppPair.decode("same|same"))
    }

    @Test
    fun swappingKeepsBothAppsAndChangesTheShortcutId() {
        val p = AppPair("left.app", "right.app")
        assertEquals(AppPair("right.app", "left.app"), p.swapped())
        assertEquals("pair:left.app|right.app", p.id)
        assertEquals(p, p.swapped().swapped())
    }
}
