package tv.jellybeam.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkDeadlineTest {
    private val q = QuarkDeadline()

    private fun prime(speed: Float = 1f) {
        q.playback(0, 0, 2000, 0, speed, true)
        q.playback(1000, 1000, 2000, 1_000_000, speed, true)
    }

    private fun inspect(now: Long, rate: Long, distance: Int = 0, head: Boolean = true) =
        q.evaluate(now, 0, 0, 4_000_000, rate, 0, distance, head)

    @Test
    fun streamingNeedsOnlyTheFirstByteAtTheFirstDeadline() {
        prime()
        val a = inspect(1000, 1_000_000)
        assertEquals(2000L, a.slackMs)
        assertEquals("NORMAL", a.state)
        val b = inspect(1000, 500_000)
        assertEquals(6000L, b.dueMs)
        assertEquals(8000L, b.etaMs)
        assertEquals("CRITICAL", b.state)
    }

    @Test
    fun distanceAndSpeedAreAppliedExactlyOnce() {
        prime(2f)
        val a = inspect(1500, 2_000_000, 1_000_000)
        assertEquals(2_000_000L, a.demandBps)
        assertEquals(1000L, a.dueMs)
        val b = q.evaluate(1500, 1_000_000, 8_000_000, 4_000_000, 2_000_000, 0, 1_000_000)
        assertEquals(a.dueMs, b.dueMs)
        assertEquals("WARNING", b.state)
    }

    @Test
    fun pauseSeekStaleAndUnreadyNeverTrigger() {
        assertEquals("UNKNOWN", inspect(0, 1).state)
        prime()
        assertEquals("UNKNOWN", inspect(4000, 1).state)
        q.playback(4001, 1500, 2000, 1_500_000, 1f, false)
        assertEquals("UNKNOWN", inspect(4001, 1).state)
        q.playback(4002, 0, 2000, 0, 1f, true)
        assertEquals("UNKNOWN", inspect(4002, 1).state)
    }

    @Test
    fun slowNextRangeDoesNotChangeHeadRecovery() {
        prime()
        assertEquals("CRITICAL", inspect(1000, 250_000, 1_000_000, false).state)
        assertEquals("NORMAL", inspect(1000, 2_000_000).state)
        assertEquals("CRITICAL", inspect(1000, 250_000).state)
        assertEquals("RECOVERY", inspect(1100, 2_000_000).state)
        assertEquals("RECOVERY", inspect(1900, 2_000_000, 1_000_000).state)
        assertEquals("NORMAL", inspect(2100, 2_000_000, 1_000_000).state)
    }

    @Test
    fun longIdleIsDifferentFromOpening() {
        prime()
        assertEquals("UNKNOWN", inspect(1100, 0).state)
        assertEquals("CRITICAL", q.evaluate(1500, 0, 0, 4000, 0, 500, 0).state)
    }

    @Test
    fun multiWindowRateFollowsBurstsWithoutUsingWallDuration() {
        prime()
        for (i in 2L..31L) q.playback(i * 1000, i * 1000, 2000, i * 1_000_000, 1f, true)
        q.playback(31250, 31250, 2750, 34_000_000, 1f, true)
        val demand = inspect(31250, 2_000_000).demandBps
        assertTrue(demand in 1_500_000L..2_500_000L)
    }
}
