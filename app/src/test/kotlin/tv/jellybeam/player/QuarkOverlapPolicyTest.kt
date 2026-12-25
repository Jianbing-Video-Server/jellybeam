package tv.jellybeam.player

import org.junit.Assert.*
import org.junit.Test

class QuarkOverlapPolicyTest {
    @Test fun onlyExplicitEligibleTwoWorkerMode() {
        assertTrue(QuarkOverlap.enabled(true, 2, 6))
        assertFalse(QuarkOverlap.enabled(false, 2, 6))
        for (workers in listOf(0, 1, 3, 4)) assertFalse(QuarkOverlap.enabled(true, workers, 6))
        for (mode in 0..5) assertFalse(QuarkOverlap.enabled(true, 2, mode))
    }

    @Test fun estimatedLeadIsBounded() {
        assertEquals(560000, QuarkOverlap.leadBytes(3600000, 900000000))
        assertEquals(768 * 1024, QuarkOverlap.leadBytes(3600000, 0))
        assertEquals(64 * 1024, QuarkOverlap.leadBytes(3600000, 12000000000L))
    }
}
