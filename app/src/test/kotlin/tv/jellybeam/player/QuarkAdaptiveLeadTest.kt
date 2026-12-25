package tv.jellybeam.player

import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkAdaptiveLeadTest {
    private val policy = QuarkAdaptiveLead()
    private val ms = 1_000_000L
    private val range = 4L * 1024 * 1024
    private var now = 2_000L * ms
    private var contiguous = 0L

    init {
        policy.onBody(230 * ms, 0, now, contiguous)
    }

    // Hold the sampled body speed constant so decisions reflect only the handoff history.
    private fun lead() = policy.leadBytes(3_600_000, 720 * ms, now)

    private fun handoff(bytes: Long = range, gateMs: Long = 0, openMs: Long = 230) {
        now += 420 * ms
        contiguous += bytes
        policy.onFinish(now - if (gateMs == 0L) 120 * ms else 0L)
        policy.onBody(openMs * ms, gateMs * ms, now, contiguous)
    }

    @Test
    fun onlyFixedFourMiBOverlapWithTwoWorkersEnablesAdaptation() {
        val mib = 1024 * 1024
        fun cap(workers: Int, size: Int = 4, budget: Int = 24, enabled: Boolean = true): Int {
            val idle = Executor { error("Unexpected dispatch") }
            val queue = QuarkReadAhead(0, 100L * mib, size * mib, workers, budget * mib, idle) { _, _, _ ->
                error("Unexpected request")
            }
            if (enabled) queue.enableOverlap()
            return queue.maxLeadBytes
        }
        assertEquals(QuarkAdaptiveLead.MAX_LEAD, cap(2))
        for (workers in listOf(1, 3, 4)) assertEquals(QuarkOverlap.MAX_LEAD, cap(workers))
        for (size in listOf(2, 8)) assertEquals(QuarkOverlap.MAX_LEAD, cap(2, size))
        assertEquals(QuarkOverlap.MAX_LEAD, cap(2, enabled = false))
        assertEquals(QuarkOverlap.MAX_LEAD, cap(2, budget = 4))
    }

    @Test
    fun twoFinishesBeforeEitherSuccessorPreserveBothHandoffSamples() {
        val baseline = lead()
        repeat(4) {
            now += 840 * ms
            policy.onFinish(now - 160 * ms)
            policy.onFinish(now - 120 * ms)
            contiguous += 2 * range
            policy.onBody(230 * ms, 0, now - 40 * ms, contiguous)
            policy.onBody(230 * ms, 0, now, contiguous)
        }
        assertTrue(lead() > baseline)
    }

    @Test
    fun coldStartKeepsTheFixedPolicyAndBounds() {
        for (elapsed in listOf(0L, 720 * ms, 12000 * ms)) {
            assertEquals(QuarkOverlap.leadBytes(3_600_000, elapsed), policy.leadBytes(3_600_000, elapsed, now))
        }
    }

    @Test
    fun sustainedLateHeadersIncreaseLeadGraduallyWithinTheByteBudget() {
        val baseline = lead()
        handoff()
        assertEquals(baseline, lead())
        repeat(7) { handoff() }
        assertEquals(baseline + 50_000, lead())
        repeat(128) { handoff() }
        assertTrue(lead() in (baseline + 1)..950_000)
        assertTrue(policy.leadBytes(3_600_000, 1, now) <= 1024 * 1024)
        assertEquals(64 * 1024, policy.leadBytes(3_600_000, 12_000 * ms, now))
    }

    @Test
    fun lessContiguousProgressBacksOffEvenWhenHeaderLatencyIsUnchanged() {
        repeat(16) { handoff() }
        val advanced = lead()
        repeat(8) { handoff(bytes = range / 2) }
        assertTrue(lead() < advanced)
        val reduced = lead()
        repeat(24) { handoff() }
        assertEquals(reduced, lead())
        repeat(8) { handoff() }
        assertTrue(lead() > reduced)
    }

    @Test
    fun queueIdleTimeDoesNotCountAsLateHeaders() {
        val baseline = lead()
        repeat(7) { handoff() }
        now += 1_000 * ms
        policy.onFinish(now - 700 * ms)
        policy.onBody(230 * ms, 0, now, contiguous)
        repeat(7) { handoff() }
        assertEquals(baseline, lead())
    }

    @Test
    fun shorterHeaderLatencyShrinksTheLead() {
        val baseline = lead()
        repeat(8) { handoff(openMs = 120) }
        assertTrue(lead() < baseline)
    }

    @Test
    fun parkedResponsesBackOffEvenAtStableThroughput() {
        repeat(16) { handoff() }
        val advanced = lead()
        repeat(8) { handoff(gateMs = 120) }
        assertTrue(lead() < advanced)
    }

    @Test
    fun closeStartsOnlyAdvanceTheEarlierReader() {
        val baseline = lead()
        policy.onBody(230 * ms, 0, now + 40 * ms, 0)
        assertTrue(policy.leadBytes(3_600_000, 720 * ms, now + 720 * ms) > baseline)
        assertEquals(baseline, policy.leadBytes(3_600_000, 720 * ms, now + 760 * ms))
    }

    @Test
    fun wellSeparatedStartsKeepTheirExistingTiming() {
        val baseline = lead()
        policy.onBody(230 * ms, 0, now + 300 * ms, 0)
        assertEquals(baseline, policy.leadBytes(3_600_000, 720 * ms, now + 720 * ms))
        assertEquals(baseline, policy.leadBytes(3_600_000, 720 * ms, now + 1020 * ms))
    }
}
