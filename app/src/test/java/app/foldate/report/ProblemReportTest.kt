// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.report

import app.foldate.motion.AlwaysLook
import app.foldate.motion.MotionSettings
import app.foldate.motion.SavedDesign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProblemReportTest {
    @Test
    fun `parts with nothing in them are left out`() {
        val text = ProblemReport.text(listOf(ReportPart("Phone", listOf("a", "b")), ReportPart("Last crash", emptyList()), ReportPart("Settings", listOf("c"))))
        assertEquals("PHONE\na\nb\n\nSETTINGS\nc", text)
    }

    @Test
    fun `the settings leave out everything the user typed or picked`() {
        val always = AlwaysLook(
            on = true, message = "Call 555", pictures = listOf("holiday.jpg"), zone = "Asia/Tokyo", countTo = 20_000, countName = "Wedding",
        )
        val text = ProblemReport.settings(MotionSettings(always = always, designs = listOf(SavedDesign("Grandma", always)))).joinToString("\n")
        for (own in listOf("555", "holiday", "Tokyo", "20000", "Wedding", "Grandma")) assertFalse("$own is in it", own in text)
    }

    @Test
    fun `names of other apps and files are masked`() {
        assertEquals(
            "android.content.ActivityNotFoundException: Unable to find [an app]/[an app]",
            ProblemReport.masked("android.content.ActivityNotFoundException: Unable to find com.secret.bank/com.secret.bank.MainActivity"),
        )
        assertEquals("java.io.IOException: [a file] and [a file]", ProblemReport.masked("java.io.IOException: content://media/external/12 and /storage/emulated/0/me.jpg"))
        assertEquals("open [a file] failed", ProblemReport.masked("open /data/user/0/app.foldate/files/pictures/me.jpg failed"))
        val ours = "\tat app.foldate.motion.MotionService.onCreate(MotionService.kt:12)"
        assertEquals(ours, ProblemReport.masked(ours))
        assertEquals("app.foldate.split.SideHomeActivity in com.android.systemui", ProblemReport.masked("app.foldate.split.SideHomeActivity in com.android.systemui"))
    }

    @Test
    fun `reads Samsung's version number`() {
        assertEquals("6.1", ProblemReport.oneUiName(150_100))
        assertEquals("8.5", ProblemReport.oneUiName(170_500))
        assertNull(ProblemReport.oneUiName(0))
    }

    @Test
    fun `every reason has words`() {
        for (code in 0..20) assertTrue(ProblemReport.reason(code).isNotBlank())
    }
}
