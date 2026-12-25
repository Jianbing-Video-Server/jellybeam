package tv.jellybeam.player

import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkDeadlineQueueTest {
    private class Jobs : Executor {
        val pending = mutableListOf<Runnable>()
        override fun execute(command: Runnable) { pending += command }
    }

    private class Fetch(val offset: Long, val action: () -> Unit) : QuarkReadAhead.Request {
        override fun run() = action()
        override fun cancel() = Unit
    }

    @Test fun gapsIncludeEarlierMissingBytesAndExcludeConsumedPrefix() {
        val jobs = Jobs()
        lateinit var queue: QuarkReadAhead
        var observed = emptyList<Triple<Long, Int, Int>>()
        queue = QuarkReadAhead(20, 40, 4, 5, 20, jobs) { start, _, buffer ->
            Fetch(start) {
                if (start == 24L) jobs.pending[3].run()
                if (start == 32L) observed = queue.deadlineCandidates().map { (r, distance, later) ->
                    Triple((r as Fetch).offset, distance, later)
                }
                buffer.fill { _, _, n -> n }
            }
        }
        queue.start()
        for (i in listOf(0, 2, 4)) jobs.pending[i].run()
        assertEquals(2, queue.read(20, ByteArray(2), 0, 2))
        jobs.pending[1].run()
        assertEquals(listOf(Triple(24L, 2, 8), Triple(32L, 10, 4)), observed)
        queue.cancel()
        assertTrue(queue.deadlineCandidates().isEmpty())
    }

    @Test fun warningDefersThirdWorkerButRecoveryImmediatelyResumes() {
        val jobs = Jobs()
        val queue = QuarkReadAhead(0, 24, 4, 3, 20, jobs) { start, _, buffer ->
            Fetch(start) { buffer.fill { _, _, n -> n } }
        }
        queue.scheduleDeadline("WARNING")
        assertTrue(jobs.pending.isEmpty())
        queue.start()
        jobs.pending[2].run()
        assertEquals(3, jobs.pending.size)
        assertTrue(queue.snapshot().contains("deadlineHolds=1"))
        jobs.pending[1].run()
        assertEquals(4, jobs.pending.size)
        queue.scheduleDeadline("RECOVERY")
        assertEquals(5, jobs.pending.size)
        queue.cancel()
        queue.scheduleDeadline("NORMAL")
        assertEquals(5, jobs.pending.size)
    }

    @Test fun criticalPairsAreAdjacentBoundedAndDoNotSplitTheTail() {
        val jobs = Jobs()
        val mib = 1024 * 1024
        val calls = mutableListOf<Pair<Long, Int>>()
        val queue = QuarkReadAhead(0, 5L * mib, 4 * mib, 3, 12 * mib, jobs) { start, size, buffer ->
            Fetch(start) {
                calls += start to size
                buffer.fill { _, _, n -> n }
            }
        }
        queue.scheduleDeadline("CRITICAL")
        queue.start()
        jobs.pending.forEach { it.run() }
        assertEquals(listOf(0L to 2 * mib, 2L * mib to 2 * mib, 4L * mib to mib), calls)
        assertTrue(queue.snapshot().contains("deadlineSplits=1"))
        assertTrue(queue.snapshot().contains("reservedBytes=${5 * mib}"))
        queue.cancel()
    }
}
