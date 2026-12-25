package tv.jellybeam.player

import org.junit.Assert.*
import org.junit.Test

class QuarkOverlapPolicyTest {
    @Test fun independentSwitchRespectsConcurrencyAndOtherSchedulers() {
        for (n in 1..4) {
            assertTrue(QuarkOverlap.enabled(true, n, 0, true))
            assertFalse(QuarkOverlap.enabled(true, n, 0, false))
            assertFalse(QuarkOverlap.enabled(false, n, 0, true))
            for (mode in 1..5) assertFalse(QuarkOverlap.enabled(true, n, mode, true))
        }
        assertFalse(QuarkOverlap.enabled(true, 0, 0, true))
        assertFalse(QuarkOverlap.enabled(true, 5, 0, true))
    }

    @Test fun migrateOnlyLegacyEarlyModeAndKeepExplicitChoices() {
        assertEquals(QuarkOverlap.Settings(0, true), QuarkOverlap.settings(6, null))
        assertEquals(QuarkOverlap.Settings(0, false), QuarkOverlap.settings(6, false))
        for (mode in 0..5) {
            assertEquals(QuarkOverlap.Settings(mode, false), QuarkOverlap.settings(mode, null))
            assertEquals(QuarkOverlap.Settings(mode, true), QuarkOverlap.settings(mode, true))
        }
    }

    @Test fun estimatedLeadIsBounded() {
        assertEquals(560000, QuarkOverlap.leadBytes(3600000, 900000000))
        assertEquals(768 * 1024, QuarkOverlap.leadBytes(3600000, 0))
        assertEquals(64 * 1024, QuarkOverlap.leadBytes(3600000, 12000000000L))
    }
}
