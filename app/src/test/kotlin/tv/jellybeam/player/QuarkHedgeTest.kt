package tv.jellybeam.player

import java.io.EOFException
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkHedgeTest {
    private val body = ByteArray(9) { (it + 17).toByte() }
    private val duplicate = AtomicInteger()

    private fun consume(buffer: QuarkPrefetchBuffer): ByteArray {
        val out = ByteArray(body.size)
        var pos = 0
        while (pos < out.size) pos += buffer.readAt(pos, out, pos, out.size - pos)
        assertEquals(0, buffer.bufferedBytes())
        return out
    }

    private fun finish(buffer: QuarkPrefetchBuffer, start: Int): Boolean {
        var pos = start
        return buffer.fillRacing(start, { duplicate.addAndGet(it) }) { dest, offset, length ->
            val n = minOf(2, length)
            body.copyInto(dest, offset, pos, pos + n)
            pos += n
            n
        }
    }

    @Test(timeout = 5000)
    fun hedgeFinishesUnreadSuffixWhilePrimaryReadIsInFlight() {
        val buffer = QuarkPrefetchBuffer(body.size)
        val waiting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newSingleThreadExecutor()
        try {
            val original = pool.submit<Boolean> {
                var pos = 0
                buffer.fillRacing(0, { duplicate.addAndGet(it) }) { dest, offset, length ->
                    if (pos == 3) {
                        waiting.countDown()
                        check(release.await(3, TimeUnit.SECONDS))
                    }
                    val n = minOf(3, length)
                    body.copyInto(dest, offset, pos, pos + n)
                    pos += n
                    n
                }
            }
            assertTrue(waiting.await(3, TimeUnit.SECONDS))
            assertEquals(3, buffer.publishedBytes())
            assertTrue(finish(buffer, buffer.publishedBytes()))
            release.countDown()
            assertFalse(original.get(3, TimeUnit.SECONDS))
            assertEquals(3, duplicate.get())
            assertArrayEquals(body, consume(buffer))
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test(timeout = 5000)
    fun primaryWinsEvenIfHedgeAlreadyOpenedAtAnEarlierOffset() {
        val buffer = QuarkPrefetchBuffer(body.size)
        val waiting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newSingleThreadExecutor()
        try {
            val rescue = pool.submit<Boolean> {
                buffer.fillRacing(0, { duplicate.addAndGet(it) }) { dest, offset, length ->
                    waiting.countDown()
                    check(release.await(3, TimeUnit.SECONDS))
                    dest[offset] = body.first()
                    minOf(length, 1)
                }
            }
            assertTrue(waiting.await(3, TimeUnit.SECONDS))
            assertTrue(finish(buffer, 0))
            release.countDown()
            assertFalse(rescue.get(3, TimeUnit.SECONDS))
            assertEquals(1, duplicate.get())
            assertArrayEquals(body, consume(buffer))
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test(timeout = 5000)
    fun truncatedProducerLeavesPrefixForOverlappingFallbackAcrossPages() {
        val pages = object : QuarkPages {
            override val pageSize = 3
            override fun take() = ByteArray(pageSize)
            override fun recycle(page: ByteArray) = Unit
        }
        val buffer = QuarkPrefetchBuffer(body.size, body.size, pages)
        var pos = 0
        assertThrows(EOFException::class.java) {
            buffer.fillRacing(0, { duplicate.addAndGet(it) }) { dest, offset, length ->
                if (pos == 5) return@fillRacing -1
                val n = minOf(5 - pos, length)
                body.copyInto(dest, offset, pos, pos + n)
                pos += n
                n
            }
        }
        assertEquals(5, buffer.publishedBytes())
        assertFalse(buffer.isComplete())
        assertTrue(finish(buffer, 2))
        assertEquals(3, duplicate.get())
        assertArrayEquals(body, consume(buffer))
    }

    @Test(timeout = 5000)
    fun cancellationDuringNetworkReadForbidsLatePublication() {
        val buffer = QuarkPrefetchBuffer(body.size)
        assertThrows(InterruptedIOException::class.java) {
            buffer.fillRacing(0, { duplicate.addAndGet(it) }) { dest, offset, _ ->
                buffer.fail(InterruptedIOException("cancelled"))
                dest[offset] = body.first()
                1
            }
        }
        assertEquals(0, buffer.publishedBytes())
        assertThrows(InterruptedIOException::class.java) { buffer.readAt(0, ByteArray(1), 0, 1) }
    }

    @Test(timeout = 5000)
    fun releasedPagesCannotBeWrittenByALateProducer() {
        val page = ByteArray(body.size)
        val pages = object : QuarkPages {
            override val pageSize = page.size
            override fun take() = page
            override fun recycle(page: ByteArray) = page.fill(-1)
        }
        val buffer = QuarkPrefetchBuffer(body.size, body.size, pages)
        assertThrows(InterruptedIOException::class.java) {
            buffer.fillRacing(0, { duplicate.addAndGet(it) }) { dest, offset, _ ->
                buffer.release()
                dest[offset] = body.first()
                1
            }
        }
        assertArrayEquals(ByteArray(page.size) { -1 }, page)
    }
}
