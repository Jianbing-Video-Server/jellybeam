package tv.jellybeam.player

import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QuarkOverlapTest {
    private class Fixture(budget: Int = 16, enabled: Boolean = true, workers: Int = 2) : AutoCloseable {
        val pending = LinkedBlockingQueue<Runnable>()
        private val pool = Executors.newFixedThreadPool(workers + 1)
        val bodies = List(maxOf(workers + 1, 4)) { CountDownLatch(1) }
        val release = List(maxOf(workers + 1, 4)) { CountDownLatch(1) }
        val headers = List(maxOf(workers + 1, 4)) { CountDownLatch(1) }
        val cancelled = CountDownLatch(3)
        val first = AtomicReference<QuarkReadAhead.Request>()
        val thirdError = AtomicReference<IOException>()
        var failFirst = false
        val queue: QuarkReadAhead = QuarkReadAhead(0, maxOf(15L, workers * 4L + 3), 4, workers, budget, Executor { pending.add(it) }) { start, _, buffer ->
            request((start / 4).toInt(), buffer)
        }

        private fun request(i: Int, buffer: QuarkPrefetchBuffer) = object : QuarkReadAhead.Request {
            override fun run() {
                if (i == 0) first.set(this)
                headers[i].countDown()
                try {
                    queue.awaitBody(this)
                } catch (error: IOException) {
                    if (i == 2) thirdError.set(error)
                    throw error
                }
                bodies[i].countDown()
                check(release[i].await(3, TimeUnit.SECONDS))
                if (i == 0 && failFirst) throw EOFException("Incomplete first block")
                var pos = i * 4
                buffer.fill { bytes, offset, length ->
                    repeat(length) { bytes[offset + it] = (pos++).toByte() }
                    length
                }
            }

            override fun cancel() {
                cancelled.countDown()
            }
        }

        init {
            if (enabled) queue.enableOverlap()
            queue.start()
        }

        fun launch() = pool.submit(checkNotNull(pending.poll(1, TimeUnit.SECONDS)))

        fun startPair() {
            launch()
            launch()
            for (i in 0..1) assertTrue(bodies[i].await(1, TimeUnit.SECONDS))
        }

        fun overlap(): java.util.concurrent.Future<*> {
            startPair()
            assertTrue(queue.requestOverlap(first.get()))
            val third = launch()
            assertTrue(headers[2].await(1, TimeUnit.SECONDS))
            assertFalse(bodies[2].await(100, TimeUnit.MILLISECONDS))
            return third
        }

        override fun close() {
            queue.cancel()
            release.forEach { it.countDown() }
            pool.shutdownNow()
            assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS))
        }
    }

    @Test(timeout = 8000)
    fun oneExtraHeaderAtEverySupportedConcurrency() {
        for (n in 1..4) {
            Fixture(budget = 24, workers = n).use { f ->
                repeat(n) { f.launch() }
                repeat(n) { assertTrue(f.bodies[it].await(1, TimeUnit.SECONDS)) }
                assertTrue(f.queue.requestOverlap(f.first.get()))
                f.launch()
                assertTrue(f.headers[n].await(1, TimeUnit.SECONDS))
                assertFalse(f.bodies[n].await(80, TimeUnit.MILLISECONDS))
                assertEquals(n + 1, f.queue.activeCount())
                f.release[0].countDown()
                assertTrue(f.bodies[n].await(1, TimeUnit.SECONDS))
            }
        }
    }

    @Test(timeout = 6000)
    fun nextHeaderOverlapsButOnlyTwoBodiesRunAndBytesRemainOrdered() {
        Fixture().use { f ->
            val third = f.overlap()
            assertEquals(3, f.queue.activeCount())
            assertFalse(f.queue.requestOverlap(f.first.get()))
            assertTrue(f.pending.isEmpty())
            assertTrue(f.queue.snapshot().contains("reservedBytes=12 "))
            f.release[1].countDown()
            assertTrue(f.bodies[2].await(1, TimeUnit.SECONDS))
            f.release[2].countDown()
            third.get(1, TimeUnit.SECONDS)
            f.release[3].countDown()
            f.launch().get(1, TimeUnit.SECONDS)
            assertTrue(f.queue.snapshot().contains("reservedBytes=15 "))
            f.release[0].countDown()
            val bytes = ByteArray(15)
            var pos = 0
            while (pos < bytes.size) {
                val n = f.queue.read(pos.toLong(), bytes, pos, bytes.size - pos)
                assertTrue(n > 0)
                pos += n
            }
            assertArrayEquals(ByteArray(15) { it.toByte() }, bytes)
            assertEquals(-1, f.queue.read(15, bytes, 0, 1))
        }
    }

    @Test(timeout = 6000)
    fun noSpeculationWhenDisabledOrReservationsWouldExceedBudget() {
        for (enabled in listOf(true, false)) {
            Fixture(budget = if (enabled) 8 else 16, enabled = enabled).use { f ->
                f.startPair()
                assertFalse(f.queue.requestOverlap(f.first.get()))
                assertTrue(f.pending.isEmpty())
                assertEquals(2, f.queue.activeCount())
            }
        }
    }

    @Test(timeout = 6000)
    fun cancellingWakesParkedHeaderWithoutReadingItsBody() {
        Fixture().use { f ->
            val third = f.overlap()
            f.queue.cancel()
            third.get(1, TimeUnit.SECONDS)
            assertTrue(f.thirdError.get() is InterruptedIOException)
            assertEquals(1L, f.bodies[2].count)
            assertTrue(f.cancelled.await(1, TimeUnit.SECONDS))
            assertTrue(f.pending.isEmpty())
        }
    }

    @Test(timeout = 6000)
    fun earlierFailureReleasesParkedHeaderAndPreservesReadError() {
        Fixture().use { f ->
            val third = f.overlap()
            f.failFirst = true
            f.release[0].countDown()
            third.get(1, TimeUnit.SECONDS)
            assertTrue(f.thirdError.get() is IOException)
            assertEquals(1L, f.bodies[2].count)
            assertThrows(EOFException::class.java) { f.queue.read(0, ByteArray(4), 0, 4) }
        }
    }
}
