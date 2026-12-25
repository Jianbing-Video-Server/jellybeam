package tv.jellybeam.player

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.FutureTask

class QuarkDispatchTest {
    @Test(timeout = 3000) fun preemptSplitAndResumeWithoutHoles() {
        val head = QuarkPrefetchBuffer(16)
        val donor = QuarkPrefetchBuffer(16)
        val lane = QuarkLane()
        var cancelled = false
        var boundary = false
        val offsets = mutableListOf<Int>()
        val tail = FutureTask<Unit> {
            head.fillTail { b, i, n -> b.fill(2, i, i + n); n }
        }
        lane.run({ false }, { donor.isComplete() }) { resumed ->
            offsets.add(donor.publishedBytes())
            donor.fillPrimary { b, i, n ->
                if (!resumed && i == 0) {
                    b.fill(3, i, i + 5)
                    5
                } else if (!resumed) {
                    assertTrue(lane.lend(tail, { head.reserveTail(8) }) { cancelled = true })
                    assertTrue(cancelled)
                    throw IOException("loan")
                } else {
                    assertTrue(tail.isDone)
                    assertFalse(lane.lend(tail, { true }) {})
                    b.fill(4, i, i+n)
                    n
                }
            }
        }
        tail.get()
        head.fillPrimary({ boundary = true }) { b, i, n -> b.fill(1, i, i + n); n }
        assertTrue(boundary)
        assertEquals(listOf(0, 5), offsets)
        for ((slot, prefix, mark) in listOf(Triple(head, 8, 1), Triple(donor, 5, 3))) {
            val data = ByteArray(16)
            assertEquals(16, slot.readAt(0, data, 0, 16))
            assertArrayEquals(ByteArray(16) { if (it < prefix) mark.toByte() else (mark+1).toByte() }, data)
        }
    }

    @Test fun costAndDeadlineGate() {
        val m = 1024 * 1024
        val cut = QuarkDispatch.splitOffset(m, 4*m, m.toLong(), 5L*m/2, 250)
        assertTrue(cut != null && cut in (2*m)..(21*m/10))
        assertNull(QuarkDispatch.splitOffset(3*m, 4*m, 4L*m, m.toLong(), 350))
        assertFalse(QuarkDispatch.canLend(m, 8L*m, 500, 2*m, m.toLong(), 800))
        assertTrue(QuarkDispatch.canLend(9*m, 8L*m, 3000, 2*m, 2L*m, 800))
    }
}
