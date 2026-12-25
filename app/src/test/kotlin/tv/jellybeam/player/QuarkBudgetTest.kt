package tv.jellybeam.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkBudgetTest {
    @Test fun duplicateBudgetRecovers() {
        val q = QuarkRescue(true, true)
        assertTrue(q.withinBudget(1))
        q.wire.set(1000)
        q.duplicates.set(30)
        assertTrue(q.withinBudget(2))
        q.duplicates.incrementAndGet()
        assertFalse(q.withinBudget(3))
        assertTrue(q.withinBudget(63))
    }

    @Test fun winningBreaksMissStreak() {
        val q = QuarkRescue(true, true)
        repeat(2) { q.finished(false, 1) }
        q.finished(true, 2)
        repeat(2) { q.finished(false, 3) }
        assertTrue(q.withinBudget(3))
        q.finished(false, 4)
        assertFalse(q.withinBudget(13))
        assertTrue(q.withinBudget(14))
    }
}
