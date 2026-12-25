package tv.jellybeam.player

import java.io.EOFException
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkReadAheadTest {
    private class Tasks : Executor {
        val pending = ArrayDeque<Runnable>()

        override fun execute(command: Runnable) {
            pending.addLast(command)
        }

        fun drain() {
            while (pending.isNotEmpty()) pending.removeFirst().run()
        }
    }

    private fun request(onCancel: () -> Unit = {}, body: () -> Unit) = object : QuarkReadAhead.Request {
        override fun run() = body()
        override fun cancel() = onCancel()
    }

    private fun QuarkPrefetchBuffer.publish(start: Long) {
        var next = start
        fill { bytes, offset, length ->
            repeat(length) { bytes[offset + it] = (next++).toByte() }
            length
        }
    }

    @Test(timeout = 5000)
    fun fullQueueRefillsAfterOneWholeSlotIsReleased() {
        val tasks = Tasks()
        val starts = mutableListOf<Long>()
        val ahead = QuarkReadAhead(0, 64, 4, 2, 16, tasks) { start, _, buffer ->
            request {
                starts += start
                buffer.publish(start)
            }
        }
        ahead.start()
        assertEquals(2, tasks.pending.size)
        tasks.drain()
        assertEquals(listOf(0L, 4L, 8L, 12L), starts)
        assertTrue(ahead.snapshot().contains("bufferedBytes=16 reservedBytes=16"))
        val out = ByteArray(8)
        assertTrue(ahead.snapshot().contains("refill=false"))
        assertEquals(3, ahead.read(0, out, 0, 3))
        assertTrue(tasks.pending.isEmpty())
        assertEquals(1, ahead.read(3, out, 3, 1))
        assertEquals(1, tasks.pending.size)
        assertTrue(ahead.snapshot().contains("bufferedBytes=12 reservedBytes=16 active=1 refill=true"))
        tasks.drain()
        assertEquals(listOf(0L, 4L, 8L, 12L, 16L), starts)
        assertTrue(ahead.snapshot().contains("bufferedBytes=16 reservedBytes=16"))
        assertEquals(4, ahead.read(4, out, 4, 4))
        tasks.drain()
        assertEquals(listOf(0L, 4L, 8L, 12L, 16L, 20L), starts)
        assertArrayEquals(ByteArray(8) { it.toByte() }, out)
        ahead.cancel()
    }

    @Test(timeout = 5000)
    fun cancelBeforeRefillExecutesDoesNotOpenAnotherRequest() {
        val tasks = Tasks()
        val starts = mutableListOf<Long>()
        val ahead = QuarkReadAhead(0, 64, 4, 3, 24, tasks) { start, _, buffer ->
            starts += start
            request { buffer.publish(start) }
        }
        ahead.start()
        tasks.drain()
        assertEquals(4, ahead.read(0, ByteArray(4), 0, 4))
        assertEquals(1, tasks.pending.size)
        ahead.cancel()
        tasks.drain()
        assertEquals(listOf(0L, 4L, 8L, 12L, 16L, 20L), starts)
        assertEquals(0, ahead.activeCount())
    }

    @Test(timeout = 5000)
    fun outOfOrderCompletionKeepsByteOrderAndClipsFinalRange() {
        val tasks = Tasks()
        val ranges = mutableListOf<Pair<Long, Int>>()
        val base = 1L shl 34
        val ahead = QuarkReadAhead(base, base + 11, 4, 2, 16, tasks) { start, size, buffer ->
            request {
                ranges += start to size
                buffer.publish(start)
            }
        }
        ahead.start()
        tasks.pending.removeLast().run()
        assertTrue(ahead.snapshot().contains("bufferedBytes=4 "))
        assertTrue(ahead.snapshot().contains("contiguous=0 "))
        tasks.drain()
        assertTrue(ahead.snapshot().contains("contiguous=11 "))
        assertEquals(listOf(base + 4 to 4, base to 4, base + 8 to 3), ranges)
        val out = ByteArray(11)
        var offset = 0
        while (offset < out.size) {
            val n = ahead.read(base + offset, out, offset, minOf(3, out.size - offset))
            assertTrue(n > 0)
            offset += n
        }
        assertArrayEquals(ByteArray(11) { it.toByte() }, out)
        assertEquals(-1, ahead.read(base + 11, out, 0, 1))
        ahead.cancel()
    }

    @Test(timeout = 5000)
    fun failureSurfacesAtFailedRangeWithoutSkippingBytes() {
        val tasks = Tasks()
        val ahead = QuarkReadAhead(0, 12, 4, 2, 16, tasks) { start, _, buffer ->
            request {
                if (start == 4L) throw EOFException("short range")
                buffer.publish(start)
            }
        }
        ahead.start()
        tasks.drain()
        val out = ByteArray(4)
        assertEquals(4, ahead.read(0, out, 0, 4))
        assertArrayEquals(byteArrayOf(0, 1, 2, 3), out)
        assertThrows(EOFException::class.java) { ahead.read(4, out, 0, 4) }
        ahead.cancel()
    }

    @Test(timeout = 5000)
    fun cancellationWakesReaderAndCancelsInFlightRequestsWithoutRefilling() {
        val pool = Executors.newFixedThreadPool(3)
        val running = CountDownLatch(2)
        val reading = CountDownLatch(1)
        val cancelled = CountDownLatch(2)
        val submitted = AtomicInteger()
        val ahead = QuarkReadAhead(0, 64, 4, 2, 16, pool) { _, _, _ ->
            submitted.incrementAndGet()
            request(onCancel = { cancelled.countDown() }) {
                running.countDown()
                check(cancelled.await(2, TimeUnit.SECONDS))
            }
        }
        try {
            ahead.start()
            assertTrue(running.await(2, TimeUnit.SECONDS))
            val reader = pool.submit<Throwable> {
                reading.countDown()
                assertThrows(InterruptedIOException::class.java) { ahead.read(0, ByteArray(4), 0, 4) }
            }
            assertTrue(reading.await(2, TimeUnit.SECONDS))
            ahead.cancel()
            assertTrue(cancelled.await(2, TimeUnit.SECONDS))
            reader.get(2, TimeUnit.SECONDS)
            pool.shutdown()
            assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS))
            assertEquals(2, submitted.get())
        } finally {
            ahead.cancel()
            pool.shutdownNow()
        }
    }

    @Test(timeout = 5000)
    fun oversizedRangesStreamThroughABoundedWindow() {
        val pool = Executors.newFixedThreadPool(2)
        val ahead = QuarkReadAhead(0, 57, 17, 2, 8, pool) { start, _, buffer ->
            request { buffer.publish(start) }
        }
        try {
            ahead.start()
            val out = ByteArray(57)
            var offset = 0
            while (offset < out.size) {
                val n = ahead.read(offset.toLong(), out, offset, minOf(3, out.size - offset))
                assertTrue(n > 0)
                offset += n
                assertTrue(ahead.snapshot().substringAfter("reservedBytes=").substringBefore(" ").toInt() <= 8)
            }
            assertArrayEquals(ByteArray(57) { it.toByte() }, out)
            assertEquals(-1, ahead.read(57, out, 0, 1))
        } finally {
            ahead.cancel()
            pool.shutdownNow()
        }
    }

    @Test(timeout = 5000)
    fun drainedRangeWaitsForSingleWorkerToFinishClosing() {
        val pool = Executors.newFixedThreadPool(2)
        val reading = CountDownLatch(1)
        val allowClose = CountDownLatch(1)
        val ahead = QuarkReadAhead(0, 8, 4, 1, 8, pool) { start, _, buffer ->
            request {
                buffer.publish(start)
                if (start == 0L) check(allowClose.await(2, TimeUnit.SECONDS))
            }
        }
        try {
            ahead.start()
            val out = ByteArray(8)
            assertEquals(4, ahead.read(0, out, 0, 4))
            val second = pool.submit<Int> {
                reading.countDown()
                ahead.read(4, out, 4, 4)
            }
            assertTrue(reading.await(2, TimeUnit.SECONDS))
            assertThrows(TimeoutException::class.java) { second.get(100, TimeUnit.MILLISECONDS) }
            allowClose.countDown()
            assertEquals(4, second.get(2, TimeUnit.SECONDS))
            assertArrayEquals(ByteArray(8) { it.toByte() }, out)
        } finally {
            allowClose.countDown()
            ahead.cancel()
            pool.shutdownNow()
        }
    }

    @Test(timeout = 5000)
    fun pagesCrossBoundariesAndAreReusedOnlyAfterConsumption() {
        val tasks = Tasks()
        val pages = object : QuarkPages {
            override val pageSize = 3
            val free = ArrayDeque<ByteArray>()
            val used = mutableSetOf<ByteArray>()
            var allocations = 0
            override fun take(): ByteArray = (free.removeFirstOrNull() ?: ByteArray(pageSize).also { allocations++ })
                .also { check(used.add(it)) }
            override fun recycle(page: ByteArray) {
                check(used.remove(page))
                page.fill(-1)
                free.addLast(page)
            }
        }
        val q = QuarkReadAhead(0, 67, 8, 2, 24, tasks, pages) { start, _, buffer ->
            request { buffer.publish(start) }
        }
        q.start()
        val result = ByteArray(67)
        var pos = 0
        while (pos < result.size) {
            tasks.drain()
            pos += q.read(pos.toLong(), result, pos, result.size - pos)
        }
        assertArrayEquals(ByteArray(67) { it.toByte() }, result)
        assertEquals(9, pages.allocations)
        assertTrue(pages.used.isEmpty())
        val cancelled = QuarkReadAhead(0, 64, 8, 2, 24, tasks, pages) { _, _, _ -> error("cancelled") }
        cancelled.start()
        cancelled.cancel()
        tasks.drain()
        assertTrue(pages.used.isEmpty())
    }

    @Test
    fun heapReservesOneThirdAndNeverBudgetsMoreThan128MiB() {
        val mib = 1024L * 1024
        assertEquals(128 * mib, mediaBudget(192 * mib))
        assertEquals(128 * mib, mediaBudget(512 * mib))
        assertEquals(64 * mib, mediaBudget(96 * mib))
    }

    @Test(timeout = 5000)
    fun lowPlayableTimeAndGapShrinkNewRangesUntilRecoveryWithoutChangingByteBudget() {
        val tasks = Tasks()
        var playable = 2_999L
        val ranges = mutableListOf<Pair<Long, Int>>()
        val ahead = QuarkReadAhead(0, 43, 4, 3, 24, tasks, playableMs = { playable }) { start, size, buffer ->
            request {
                ranges += start to size
                buffer.publish(start)
            }
        }
        ahead.start()
        tasks.pending.removeLast().run()
        // With the third range already cached, do not start a fourth beyond the gap.
        assertEquals(2, tasks.pending.size)
        assertTrue(ahead.snapshot().contains("contiguous=0 "))
        tasks.pending.removeLast().run()
        // Retain two producers even when the first range is slow.
        assertEquals(2, tasks.pending.size)
        playable = 5_000L
        tasks.drain()
        assertEquals(listOf(4, 4, 4) + List(6) { 2 }, ranges.sortedBy { it.first }.map { it.second })
        assertTrue(ahead.snapshot().contains("bufferedBytes=24 reservedBytes=24"))

        val out = ByteArray(43)
        playable = 8_001L
        var position = 0
        while (position < out.size) {
            position += ahead.read(position.toLong(), out, position, minOf(3, out.size - position))
            tasks.drain()
            assertTrue(ahead.snapshot().substringAfter("reservedBytes=").substringBefore(' ').toInt() <= 24)
        }
        assertEquals(listOf(4, 4, 4, 4, 3), ranges.filter { it.first >= 24 }.map { it.second })
        assertArrayEquals(ByteArray(43) { it.toByte() }, out)
        assertEquals(-1, ahead.read(43, out, 0, 1))
        ahead.cancel()
    }

    @Test(timeout = 5000)
    fun unknownOrHealthyBufferDoesNotLimitFutureRequestsAndLowTimeAloneDoesNotShrink() {
        for (time in listOf(-1L, 3_000L, 8_001L, 100L)) {
            val tasks = Tasks()
            val sizes = mutableListOf<Int>()
            val ahead = QuarkReadAhead(0, 24, 4, 3, 24, tasks, playableMs = { time }) { start, size, buffer ->
                request {
                    sizes += size
                    buffer.publish(start)
                }
            }
            ahead.start()
            if (time != 100L) tasks.pending.removeLast().run()
            tasks.drain()
            assertEquals(List(6) { 4 }, sizes)
            ahead.cancel()
        }
    }

    @Test(timeout = 5000)
    fun cancellingDuringLeadHoldDoesNotDispatchQueuedRanges() {
        val tasks = Tasks()
        val started = mutableListOf<Long>()
        val ahead = QuarkReadAhead(0, 64, 4, 3, 24, tasks, playableMs = { 500L }) { start, _, buffer ->
            request {
                started += start
                buffer.publish(start)
            }
        }
        ahead.start()
        tasks.pending.removeLast().run()
        assertEquals(2, tasks.pending.size)
        ahead.cancel()
        tasks.drain()
        assertEquals(listOf(8L), started)
        assertThrows(InterruptedIOException::class.java) { ahead.read(0, ByteArray(1), 0, 1) }
    }
}
