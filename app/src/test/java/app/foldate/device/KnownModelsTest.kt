// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KnownModelsTest {
    @Test fun `Fold 8 codes`() {
        assertEquals(ModelFamily.FOLD8, KnownModels.familyFor("SM-F971U"))
        assertEquals(ModelFamily.FOLD8, KnownModels.familyFor("sm-f971u1"))
    }

    @Test fun `Fold 8 Ultra codes as reported`() {
        assertEquals(ModelFamily.FOLD8_ULTRA, KnownModels.familyFor("SM-F976B"))
    }

    @Test fun `other phones are unknown`() {
        assertNull(KnownModels.familyFor("SM-F966B")) // Fold 7
        assertNull(KnownModels.familyFor("Pixel 9 Pro Fold"))
    }
}
