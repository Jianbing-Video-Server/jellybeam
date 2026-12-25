package tv.jellybeam.player

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class QuarkSlowLaneTest {
    @Test(timeout = 5000)
    fun slowHeadBorrowsBusyWorkerAndBothRangesRemainByteExact() {
        val m = 1024 * 1024
        val size = 4*m
        val head = QuarkPrefetchBuffer(size, size)
        val donor = QuarkPrefetchBuffer(size, size)
        val busy = CountDownLatch(2)
        val pause = CountDownLatch(1)
        val lane = QuarkLane()
        val pool = Executors.newFixedThreadPool(2)
        val bytes = ByteArray(2*size) { ((it*37) xor (it ushr 11)).toByte() }
        val offsets = mutableListOf<Int>()
        try {
            val h = pool.submit {
                head.fillPrimary { b, off, n ->
                    if (off == m) {
                        busy.countDown()
                        assertTrue(pause.await(3, TimeUnit.SECONDS))
                    }
                    bytes.copyInto(b, off, off, off+n)
                    n
                }
            }
            val d = pool.submit {
                lane.run({ false }, { donor.isComplete() }) { resumed ->
                    offsets.add(donor.publishedBytes())
                    donor.fillPrimary { b, off, n ->
                        if (!resumed && off == m) {
                            busy.countDown()
                            assertTrue(interrupt.await(3, TimeUnit.SECONDS))
                            throw IOException("preempted")
                        }
                        bytes.copyInto(b, off, size+off, size+off+n)
                        n
                    }
                }
            }
            assertTrue(busy.await(3, TimeUnit.SECONDS))
            val traffic = QuarkTraffic()
            val peers = listOf(3L*m, 3L*m)
            traffic.sample(0, 0, 6L*m, m.toLong(), peers, 3, true)
            assertEquals("HOL", traffic.sample(1500, 10L*m, 6L*m, m.toLong(), peers, 3, true).kind)
            val split = requireNotNull(QuarkDispatch.splitOffset(m, size, m.toLong(), peers.first(), 350))
            val extra = 700 + (size-split)*1000L/peers.first()
            assertTrue(QuarkDispatch.canLend(16*m, 6L*m, 1500, size-m, peers.first(), extra))
            val job = FutureTask<Unit> {
                head.fillTail { b, off, n -> bytes.copyInto(b, off, off, off+n); n }
            }
            assertTrue(lane.lend(job, { head.reserveTail(split) }) { interrupt.countDown() })
            job.get(3, TimeUnit.SECONDS)
            assertEquals(m, head.publishedBytes())
            pause.countDown()
            h.get()
            d.get()
            assertEquals(listOf(0, m), offsets)
            val actual = ByteArray(2*size)
            for ((i, buf) in listOf(head, donor).withIndex()) {
                var pos = 0
                while (pos < size) pos += buf.readAt(pos, actual, i*size+pos, size-pos)
                buf.release()
            }
            assertArrayEquals(bytes, actual)
        } finally {
            pause.countDown()
            interrupt.countDown()
            pool.shutdownNow()
        }
    }
    private val interrupt = CountDownLatch(1)
}
