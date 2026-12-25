package tv.jellybeam.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkTrafficTest {
    private val policy = QuarkTraffic()
    private var time = 0L
    private var bytes = 0L
    private var active = 3

    private fun step(
        speed: Long = 6000,
        demand: Long = 20000,
        head: Long = 2000,
        workers: Int = active,
        urgent: Boolean = true,
    ): QuarkTraffic.Decision {
        time += 200
        bytes += speed / 5
        return policy.sample(time, bytes, demand, head, listOf(1000, 3000), workers, urgent)
            .also { active = it.target }
    }

    @Test fun distinguishesHeadFromTotalShortage() {
        assertEquals("UNKNOWN", step().kind)
        repeat(6) { step() }
        assertEquals("NORMAL", step(demand = 4000).kind)
        assertEquals("HOL", step(demand = 4000, head = 600).kind)
        assertEquals("MIXED", step(head = 0).kind)
        assertEquals("BANDWIDTH", step(head = -1).kind)
        assertEquals(6000L, step().throughput)
    }

    @Test fun keepsAdditionalWorkersOnlyForRealGains() {
        val targets = mutableSetOf<Int>()
        repeat(90) { targets.add(step(speed = active * 2000L).target) }
        assertEquals(setOf(3, 4, 5, 6), targets)
        assertEquals(6, active)
        repeat(110) { step(speed = active * 2000L, demand = 3000, urgent = false) }
        assertEquals(3, active)
    }

    @Test fun backsOffAndCoolsDownOnSharedBottleneck() {
        repeat(12) { step() }
        assertEquals(4, active)
        repeat(20) { step() }
        assertEquals(3, active)
        repeat(35) { assertEquals(3, step().target) }
    }

    @Test fun discardsOldRatesOnSeekOrClockDiscontinuity() {
        repeat(12) { step() }
        bytes = 0
        assertEquals(QuarkTraffic.Decision("UNKNOWN", 3, 0), step())
        repeat(12) { step() }
        time += 5000
        assertEquals("UNKNOWN", step().kind)
        assertEquals(3, active)
    }

    @Test fun noProbeForIdleOrUnderusedPool() {
        repeat(60) { assertEquals(3, step(workers = 2).target) }
        repeat(12) { step() }
        assertEquals(4, active)
        repeat(20) { step(demand = 0, workers = 0) }
        assertEquals(3, active)
    }

    @Test fun retractsSuccessfulProbeIfPathDegrades() {
        repeat(12) { step() }
        repeat(17) { step(speed = 8000, demand = 8200) }
        assertEquals(4, active)
        repeat(15) { step(speed = 3000) }
        assertTrue(active == 3)
    }
}
