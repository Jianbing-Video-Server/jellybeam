package tv.jellybeam.player

import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkSplitBufferTest {
    private val body = ByteArray(29) { (it + 19).toByte() }
    private var recycled = 0
    private val pages = object : QuarkPages {
        override val pageSize = 5
        override fun take() = ByteArray(pageSize)
        override fun recycle(page: ByteArray) {
            page.fill(-1)
            recycled++
        }
    }
    private val b = QuarkPrefetchBuffer(body.size, body.size, pages)

    private fun source(start: Int, end: Int = body.size): (ByteArray, Int, Int) -> Int {
        var p = start
        return { data, off, len ->
            val n = minOf(end - p, len)
            body.copyInto(data, off, p, p + n)
            p += n
            n
        }
    }

    private fun verify() {
        assertTrue(b.isComplete())
        val out = ByteArray(body.size)
        var p = 0
        while (p < out.size) p += b.readAt(p, out, p, out.size - p)
        assertArrayEquals(body, out)
    }

    @Test(timeout = 5000)
    fun reservesOnlyBeyondLiveWriteAndHidesEarlyTail() {
        val input = source(0, 13)
        b.fillPrimary { data, off, n ->
            if (b.publishedBytes() == 0) {
                assertFalse(b.reserveTail(4))
                assertTrue(b.reserveTail(13))
                assertFalse(b.reserveTail(20))
                b.fillTail(source(13))
                assertEquals(0, b.publishedBytes())
            }
            input(data, off, n)
        }
        verify()
    }

    @Test(timeout = 5000)
    fun partialTailFailurePreservesJoinedPrefix() {
        assertTrue(b.reserveTail(13))
        val input = source(0, 13)
        assertThrows(EOFException::class.java) {
            b.fillPrimary { data, off, n ->
                if (b.publishedBytes() == 0) {
                    assertThrows(EOFException::class.java) { b.fillTail(source(13, 19)) }
                }
                input(data, off, n)
            }
        }
        assertEquals(19, b.publishedBytes())
        b.fillPrimary(read = source(19))
        verify()
    }

    @Test(timeout = 5000)
    fun failedPrimaryDropsDisjointTailAfterJoinAndResumes() {
        assertTrue(b.reserveTail(17))
        b.fillTail(source(17))
        assertThrows(EOFException::class.java) { b.fillPrimary(read = source(0, 7)) }
        b.abortTail()
        assertEquals(7, b.publishedBytes())
        b.fillPrimary(read = source(7))
        verify()
    }

    @Test(timeout = 5000)
    fun primaryWaitsWhileReaderCanDrainTail() {
        val executor = Executors.newSingleThreadExecutor()
        val atBoundary = CountDownLatch(1)
        try {
            assertTrue(b.reserveTail(13))
            val primary = executor.submit {
                b.fillPrimary(onBoundary = { atBoundary.countDown() }, read = source(0, 13))
            }
            assertTrue(atBoundary.await(2, TimeUnit.SECONDS))
            assertEquals(13, b.publishedBytes())
            val tail = source(13)
            b.fillTail { data, off, n ->
                assertFalse(primary.isDone)
                assertTrue(b.publishedBytes() >= 13)
                tail(data, off, n)
            }
            primary.get(2, TimeUnit.SECONDS)
            verify()
        } finally {
            executor.shutdownNow()
        }
    }

    @Test(timeout = 5000)
    fun abortBeforeOpeningTailUnblocksPrimary() {
        val input = source(0, 13)
        assertThrows(IOException::class.java) {
            b.fillPrimary { data, off, n ->
                if (b.publishedBytes() == 0) {
                    assertTrue(b.reserveTail(13))
                    b.abortTail()
                }
                input(data, off, n)
            }
        }
        assertEquals(13, b.publishedBytes())
        b.fillPrimary(read = source(13))
        verify()
    }

    @Test(timeout = 5000)
    fun releaseDefersRecyclingUntilBothDirectWritersExit() {
        assertThrows(InterruptedIOException::class.java) {
            b.fillPrimary { data, off, _ ->
                assertTrue(b.reserveTail(12))
                assertThrows(InterruptedIOException::class.java) {
                    b.fillTail { dest, offset, _ ->
                        b.release()
                        assertEquals(0, recycled)
                        dest[offset] = 9
                        1
                    }
                }
                assertEquals(0, recycled)
                data[off] = 7
                1
            }
        }
        assertEquals(6, recycled)
        assertEquals(0, b.publishedBytes())
        b.release()
        assertEquals(6, recycled)
    }
}
