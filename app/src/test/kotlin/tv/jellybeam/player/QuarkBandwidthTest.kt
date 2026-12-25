package tv.jellybeam.player

import org.junit.Assert.assertEquals
import org.junit.Test

class QuarkBandwidthTest {
    private val policy = QuarkBandwidth()

    private fun window(
        bodyMs: Long = 740,
        gapMs: Long = 130,
        leadMs: Int = 140,
        rateKBps: Double = 9500.0,
        count: Int = 8,
    ) {
        repeat(count) {
            policy.sample(bodyMs * 1_000_000L, gapMs * 1_000_000L, leadMs, rateKBps)
        }
    }

    @Test
    fun higherBodyCostThanHandoffSavingsLimitsTheNextRequestAfterAFullWindow() {
        assertEquals(190, policy.limitMs())
        window()
        window(820, 100, 170, 9200.0, count = 7)
        assertEquals(190, policy.limitMs())
        window(820, 100, 170, 9200.0, count = 1)
        assertEquals(150, policy.limitMs())
    }

    @Test
    fun recoveryWaitsThreeWindowsThenTestsOneStepAtATime() {
        window()
        window(820, 100, 170, 9200.0)
        repeat(3) {
            window(leadMs = 150)
            assertEquals(150, policy.limitMs())
        }
        window(leadMs = 150)
        assertEquals(160, policy.limitMs())
        repeat(6) { window(leadMs = policy.limitMs()) }
        assertEquals(190, policy.limitMs())
    }

    @Test
    fun shorterHandoffsCanJustifySlowerBodies() {
        window()
        window(780, 60, 170)
        assertEquals(190, policy.limitMs())
    }

    @Test
    fun clearContiguousThroughputGainOutweighsHigherTimingCost() {
        window()
        window(820, 100, 170, 10000.0)
        assertEquals(190, policy.limitMs())
    }

    @Test
    fun unchangedLeadDoesNotAttributeNetworkSlowdownToEarlierDispatch() {
        window()
        window(820, 100, 140, 9200.0)
        assertEquals(190, policy.limitMs())
    }

    @Test
    fun missingThroughputBreaksTheComparisonWithAnOlderWindow() {
        window()
        window(rateKBps = 0.0, count = 1)
        window(820, 100, 170, 9200.0)
        assertEquals(190, policy.limitMs())
    }

    @Test
    fun isolatedSlowResponseDoesNotPenalizeEveryReader() {
        window()
        window(1800, 0, 170, count = 1)
        window(740, 100, 170, count = 7)
        assertEquals(190, policy.limitMs())
    }

    @Test
    fun cumulativeCostDuringGradualRampIsComparedToTheOriginalBaseline() {
        window()
        window(750, 125, 150)
        window(760, 120, 160)
        assertEquals(190, policy.limitMs())
        window(770, 115, 170)
        assertEquals(150, policy.limitMs())
    }

    @Test
    fun bandwidthLimitAlsoCapsTheStaggeredReader() {
        val controller = QuarkAdaptiveLead(policy)
        val ms = 1_000_000L
        val start = 2000L * ms
        controller.onBody(230 * ms, 0, start, 0)
        controller.onBody(230 * ms, 0, start + 40 * ms, 0)
        window(leadMs = 130)
        window(820, 100, 150, 9200.0)
        assertEquals(130, controller.effectiveLeadMs)
        assertEquals(650_000, controller.leadBytes(3_600_000, 720 * ms, start + 720 * ms))
    }
}
