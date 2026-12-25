package tv.jellybeam.player

import org.junit.Assert.assertEquals
import org.junit.Test

class QuarkLoadControlTest {
    private val mib = 1024L * 1024
    private val budget = QuarkLoadBudget(192 * mib)

    private fun decide(
        allocated: Long,
        borrowed: Long,
        free: Long = 64,
        bufferedMs: Long = 16_000,
        speed: Float = 1f,
        media3: Boolean = true,
    ) = budget.decide(media3, bufferedMs * 1000, speed, allocated * mib, borrowed * mib, free * mib)

    @Test fun sharedPagesOnlyCountOnce() {
        for (loan in listOf(0L, 8L, 12L, 24L)) {
            assertEquals(QuarkLoadDecision.CONTINUE, decide(103 + loan, loan))
            assertEquals(QuarkLoadDecision.BUDGET, decide(104 + loan, loan))
        }
        assertEquals(QuarkLoadDecision.BUDGET, decide(128, 32))
    }

    @Test fun protectsUnfilledWindowAndHeapMargin() {
        assertEquals(QuarkLoadDecision.HEAP, decide(80, 0, free = 40))
        assertEquals(QuarkLoadDecision.HEAP, decide(80, 12, free = 28))
        assertEquals(QuarkLoadDecision.HEAP, decide(80, 24, free = 16))
        assertEquals(QuarkLoadDecision.CONTINUE, decide(80, 24, free = 17))
    }

    @Test fun extendsOnlySoftTargetWithTimeAndMemoryAvailable() {
        assertEquals(QuarkLoadDecision.EXTEND, decide(84, 12, media3 = false))
        assertEquals(QuarkLoadDecision.MEDIA3, decide(84, 12, speed = 2f, media3 = false))
        assertEquals(QuarkLoadDecision.MEDIA3, decide(84, 12, bufferedMs = 14_999, media3 = false))
        assertEquals(QuarkLoadDecision.TIME, decide(84, 12, bufferedMs = 60_000, media3 = false))
        assertEquals(QuarkLoadDecision.HEAP, decide(84, 12, free = 20, media3 = false))
    }

    @Test fun startupStillRequiresMedia3Approval() {
        assertEquals(QuarkLoadDecision.CONTINUE, decide(116, 12, bufferedMs = 3_999))
        assertEquals(QuarkLoadDecision.MEDIA3, decide(116, 12, bufferedMs = 3_999, media3 = false))
        assertEquals(QuarkLoadDecision.BUDGET, decide(116, 12, bufferedMs = 4_000))
    }
}
