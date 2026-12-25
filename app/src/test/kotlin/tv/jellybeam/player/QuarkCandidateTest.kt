package tv.jellybeam.player

import java.io.EOFException
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkCandidateTest {
    private class Pending : Executor {
        val tasks = mutableListOf<Runnable>()
        override fun execute(command: Runnable) {
            tasks += command
        }
    }

    private class Fetch(val index: Int, val action: () -> Unit) : QuarkReadAhead.Request {
        override fun run() = action()
        override fun cancel() = Unit
    }

    @Test
    fun reportsTwoGapsCountingOnlyDataBeyondEachGap() {
        val pending = Pending()
        lateinit var ahead: QuarkReadAhead
        var observed = emptyList<Pair<Int, Int>>()
        ahead = QuarkReadAhead(0, 21, 4, 6, 24, pending) { start, _, buffer ->
            val i = (start / 4).toInt()
            Fetch(i) {
                // Nested calls keep three requests in flight while later ranges have completed.
                when (i) {
                    0 -> pending.tasks[2].run()
                    2 -> pending.tasks[4].run()
                    4 -> observed = ahead.predictiveCandidates().map { (r, n) -> (r as Fetch).index to n }
                }
                buffer.fill { _, _, n -> n }
            }
        }
        ahead.start()
        for (i in listOf(1, 3, 5, 0)) pending.tasks[i].run()
        assertEquals(listOf(0 to 9, 2 to 5), observed)
        assertTrue(ahead.predictiveCandidates().isEmpty())
        ahead.cancel()
    }

    @Test
    fun contiguousPrefixSuppressesRescueUntilConsumed() {
        val threshold = 256 * 1024
        val pending = Pending()
        lateinit var ahead: QuarkReadAhead
        ahead = QuarkReadAhead(0, threshold + 1L, threshold, 2, threshold * 2, pending) { start, _, buffer ->
            Fetch(start.toInt()) {
                if (start != 0L) {
                    assertTrue(ahead.predictiveCandidates().isEmpty())
                    assertEquals(1, ahead.read(0, ByteArray(1), 0, 1))
                    assertEquals(0, ahead.predictiveCandidates().single().second)
                }
                buffer.fill { _, _, n -> n }
            }
        }
        ahead.start()
        pending.tasks.forEach { it.run() }
        ahead.cancel()
    }

    @Test
    fun noPromotionAcrossUnstartedHeadAndNoRescueAfterFailureOrCancel() {
        val pending = Pending()
        lateinit var ahead: QuarkReadAhead
        ahead = QuarkReadAhead(0, 12, 4, 3, 12, pending) { start, _, _ ->
            Fetch(start.toInt()) {
                if (start == 8L) throw EOFException()
                if (start == 4L) {
                    assertTrue(ahead.predictiveCandidates().isEmpty())
                    pending.tasks[0].run()
                } else {
                    assertEquals(2, ahead.predictiveCandidates().size)
                    pending.tasks[2].run()
                    assertTrue(ahead.predictiveCandidates().isEmpty())
                    ahead.cancel()
                    assertTrue(ahead.predictiveCandidates().isEmpty())
                }
            }
        }
        ahead.start()
        pending.tasks[1].run()
    }
}
