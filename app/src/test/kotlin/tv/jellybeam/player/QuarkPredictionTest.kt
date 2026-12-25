package tv.jellybeam.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkPredictionTest {
    private val policy = QuarkPrediction()
    private val mib = 1024 * 1024

    @Test
    fun stallsRespectBothDynamicThresholds() {
        for ((playable, later, idle) in listOf(
            Triple(999L, 0, 150L),
            Triple(1000L, mib / 2, 200L),
            Triple(2000L, mib, 300L),
            Triple(4000L, 4 * mib, 500L),
            Triple(8000L, 4 * mib, 500L),
        )) {
            fun check(lag: Int, pause: Long) =
                policy.allow(playable, lag, 1200, pause, mib, 0, false)
            assertTrue(check(later, idle))
            assertFalse(check(later, idle - 1))
            if (later > 0) assertFalse(check(later - 1, idle))
        }
    }

    @Test
    fun suppressesOpeningRequestsShortTailsAndUnknownOrSafeBuffer() {
        assertFalse(policy.allow(0, 0, 300, 300, mib, 0, false))
        assertFalse(policy.allow(0, 0, 1500, 500, mib / 4 - 1, 0, false))
        assertFalse(policy.allow(-1, 4 * mib, 1500, 500, mib, 0, false))
        assertFalse(policy.allow(8001, 4 * mib, 1500, 500, mib, 0, false))
    }

    @Test
    fun requiresMoreThanTwoHundredMillisecondsOfPredictedAdvantage() {
        repeat(5) { policy.record(300, 500, mib) }
        assertFalse(policy.allow(800, 0, 900, 5, mib, mib.toLong(), false))
        assertTrue(policy.allow(800, 0, 900, 5, mib, mib - 1L, false))
    }

    @Test
    fun adaptsToTypicalOpenAndTransferTimeDespiteIsolatedOutliers() {
        repeat(21) { policy.record(300, 500, mib) }
        policy.record(8000, 8000, mib)
        policy.record(300, 0, mib)
        fun predicted() = policy.allow(800, 0, 2000, 5, mib, 800000, false)
        assertTrue(predicted())
        repeat(21) { policy.record(700, 700, mib) }
        assertFalse(predicted())
    }

    @Test
    fun upcomingBlockMustBeAtRiskOfMissingPlaybackDeadline() {
        assertTrue(policy.allow(1500, mib, 900, 5, mib, 500000, true))
        assertFalse(policy.allow(3000, mib, 900, 5, mib, 500000, true))
        assertTrue(policy.allow(3000, mib, 900, 5, mib, 500000, false))
    }
}
