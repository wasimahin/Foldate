// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.fit

import app.foldate.device.InnerShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FitRulesTest {

    private fun app(
        targetSdk: Int,
        lock: OrientationLock = OrientationLock.NONE,
        optedOut: Boolean = false,
        game: Boolean = false,
        userOverride: Boolean = true,
    ) = AppFacts(
        packageName = "com.example.app",
        label = "Example",
        targetSdk = targetSdk,
        isGame = game,
        optedOutOfResizing = optedOut,
        userOverrideAllowed = userOverride,
        orientationLock = lock,
    )

    private val android17 = 37
    private val android16 = 36

    @Test fun `API 37 app on Android 17 fills even if it opted out`() {
        val p = FitRules.predict(app(37, OrientationLock.PORTRAIT, optedOut = true), android17, InnerShape.WIDE)
        assertEquals(FitVerdict.FILLS, p.verdict)
        assertFalse(p.settingsMenuHelps)
    }

    @Test fun `API 36 app without opt-out fills`() {
        val p = FitRules.predict(app(36, OrientationLock.PORTRAIT), android17, InnerShape.WIDE)
        assertEquals(FitVerdict.FILLS, p.verdict)
    }

    @Test fun `API 36 app that opted out and locks portrait is boxed on a wide screen`() {
        val p = FitRules.predict(app(36, OrientationLock.PORTRAIT, optedOut = true), android17, InnerShape.WIDE)
        assertEquals(FitVerdict.LIKELY_BOXED, p.verdict)
        assertTrue(p.settingsMenuHelps)
    }

    @Test fun `old portrait-locked app is boxed on the wide Fold 8`() {
        val p = FitRules.predict(app(35, OrientationLock.PORTRAIT), android17, InnerShape.WIDE)
        assertEquals(FitVerdict.LIKELY_BOXED, p.verdict)
    }

    @Test fun `old portrait-locked app only needs a check on the tall Ultra`() {
        val p = FitRules.predict(app(35, OrientationLock.PORTRAIT), android17, InnerShape.TALL)
        assertEquals(FitVerdict.MAY_BE_BOXED, p.verdict)
    }

    @Test fun `old landscape-locked app is boxed on the tall Ultra`() {
        val p = FitRules.predict(app(33, OrientationLock.LANDSCAPE), android17, InnerShape.TALL)
        assertEquals(FitVerdict.LIKELY_BOXED, p.verdict)
    }

    @Test fun `older app with no lock probably fills, like Chrome on API 34`() {
        val p = FitRules.predict(app(34), android17, InnerShape.WIDE)
        assertEquals(FitVerdict.PROBABLY_FILLS, p.verdict)
        assertFalse(p.settingsMenuHelps)
        assertTrue(FitRules.advice(p).first().contains("Nothing to do"))
    }

    @Test fun `pre-Android 7 app with no lock needs a check`() {
        val p = FitRules.predict(app(23), android17, InnerShape.WIDE)
        assertEquals(FitVerdict.MAY_BE_BOXED, p.verdict)
        assertTrue(p.settingsMenuHelps)
    }

    @Test fun `orientation lock that suits the screen still needs a check`() {
        val p = FitRules.predict(app(34, OrientationLock.LANDSCAPE), android17, InnerShape.WIDE)
        assertEquals(FitVerdict.MAY_BE_BOXED, p.verdict)
    }

    @Test fun `unknown shape never claims boxed`() {
        val p = FitRules.predict(app(35, OrientationLock.PORTRAIT), android17, InnerShape.UNKNOWN)
        assertEquals(FitVerdict.MAY_BE_BOXED, p.verdict)
    }

    @Test fun `games are exempt from forced resizing`() {
        val p = FitRules.predict(app(37, OrientationLock.PORTRAIT, game = true), android17, InnerShape.WIDE)
        assertEquals(FitVerdict.GAME, p.verdict)
    }

    @Test fun `opt-out still works for API 37 apps on an Android 16 phone`() {
        val p = FitRules.predict(app(37, OrientationLock.PORTRAIT, optedOut = true), android16, InnerShape.WIDE)
        assertEquals(FitVerdict.LIKELY_BOXED, p.verdict)
    }

    @Test fun `apps that block the user menu get no settings route`() {
        val p = FitRules.predict(app(35, OrientationLock.PORTRAIT, userOverride = false), android17, InnerShape.WIDE)
        assertEquals(FitVerdict.LIKELY_BOXED, p.verdict)
        assertFalse(p.settingsMenuHelps)
        assertTrue(FitRules.advice(p).first().contains("can't change"))
    }

    @Test fun `every prediction explains itself`() {
        for (target in 21..37) for (lock in OrientationLock.entries) for (shape in InnerShape.entries) {
            val p = FitRules.predict(app(target, lock), android17, shape)
            assertTrue("no reasons for $target $lock $shape", p.reasons.isNotEmpty())
            assertTrue(FitRules.advice(p).isNotEmpty())
        }
    }

    @Test fun `android names`() {
        assertEquals("Android 17", FitRules.androidName(37))
        assertEquals("Android 12L", FitRules.androidName(32))
        assertEquals("Android 8", FitRules.androidName(26))
        assertEquals("Android 6 or older", FitRules.androidName(23))
        assertEquals("API level 38", FitRules.androidName(38))
    }
}
