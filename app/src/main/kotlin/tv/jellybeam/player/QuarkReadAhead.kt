package tv.jellybeam.player

import java.io.IOException
import java.io.InterruptedIOException
import java.util.ArrayDeque
import java.util.concurrent.Executor

/** One sequential reader, independent range producers and a fixed byte budget per stream. */
internal class QuarkReadAhead(
    start: Long,
    private val end: Long,
    private val blockSize: Int,
    parallelism: Int,
    budgetBytes: Int,
    private val executor: Executor,
    private val pages: QuarkPages? = null,
    // A non-blocking sample from the player thread. Null selects fixed ranges, negative means unknown.
    private val playableMs: (() -> Long)? = null,
    private val factory: (Long, Int, QuarkPrefetchBuffer) -> Request,
) {
    /** Run fills the entire supplied buffer or throws. Cancellation must also interrupt open(). */
    interface Request : Runnable {
        fun cancel()
    }

    init {
        require(start in 0..end && blockSize > 0 && parallelism > 0 && budgetBytes > 0)
    }

    // For large ranges each producer streams into a smaller ring instead of allocating a whole range.
    private val workers = minOf(parallelism, budgetBytes)
    private val window = minOf(blockSize, budgetBytes / workers)
    private val highWater = budgetBytes
    private val lowWater = maxOf((budgetBytes * 2L / 3).toInt(), (workers - 1) * window)
    private var urgent = false
    private var leadHolds = 0L
    private val monitor = Object()
    private val queue = ArrayDeque<Slot>()
    private val origin = start
    @Volatile var lastRangeStart: Long = -1L
        private set
    private var copies = 0L
    private var waits = 0L
    private var emptySince = 0L
    private var position = start
    private var next = start
    private val active = mutableSetOf<Slot>()
    private var reserved = 0
    private var cancelled = false
    private var failure: IOException? = null
    private var refill = true
    private var pumping = false

    private inner class Slot(val start: Long, val size: Int, val reserved: Int) {
        val buffer = QuarkPrefetchBuffer(size, reserved, pages)
        var request: Request? = null
        var consumed = false
    }

    fun start() = pump()

    /** Count only published bytes beyond the first gap, never the contiguous prefix. */
    private fun outOfOrderBytes(): Int {
        var gap = false
        var later = 0
        for (slot in queue) {
            if (gap) later += slot.buffer.bufferedBytes()
            else if (!slot.buffer.isComplete()) gap = true
        }
        return later
    }

    /** Make smaller reservations without cancelling in-flight requests or shrinking the byte budget. */
    private fun nextSize(): Int {
        val ms = playableMs?.invoke() ?: return blockSize
        if (ms > 8_000L) urgent = false
        if (ms in 0L until 3_000L) {
            val later = outOfOrderBytes()
            if (later > 0) urgent = true
            // A soft ceiling keeps two connections available even when a slow head monopolizes one.
            if (later >= blockSize && active.size >= 2) {
                leadHolds++
                return 0
            }
        }
        return if (urgent) maxOf(1, blockSize / 2) else blockSize
    }

    /** Serialize reservations so a later, parked ring cannot starve the first range in the executor. */
    private fun pump() {
        synchronized(monitor) {
            if (pumping) return
            pumping = true
        }
        while (true) {
            val slot = synchronized(monitor) {
                if (cancelled || failure != null || next == end || active.size == workers || !refill || reserved == highWater) {
                    pumping = false
                    return
                }
                val size = minOf(nextSize().toLong(), end - next).toInt()
                val cost = minOf(size, window)
                if (size == 0 || cost > highWater - reserved) {
                    if (active.isEmpty()) refill = false
                    pumping = false
                    return
                }
                Slot(next, size, cost).also {
                    queue.addLast(it)
                    active.add(it)
                    reserved += cost
                    next += size
                    monitor.notifyAll()
                }
            }
            try {
                executor.execute { produce(slot) }
            } catch (e: RuntimeException) {
                finish(slot, IOException("Quark range dispatch failed", e))
            }
        }
    }

    private fun produce(slot: Slot) {
        var error: IOException? = null
        try {
            if (synchronized(monitor) { cancelled }) return
            val request = factory(slot.start, slot.size, slot.buffer)
            val aborted = synchronized(monitor) {
                if (!cancelled) slot.request = request
                cancelled
            }
            if (aborted) request.cancel() else request.run()
        } catch (e: Exception) {
            error = e as? IOException ?: IOException("Quark range failed", e)
        } finally {
            finish(slot, error)
        }
    }

    private fun finish(slot: Slot, error: IOException?) {
        synchronized(monitor) {
            slot.request = null
            active.remove(slot)
            if (slot.consumed || cancelled) {
                slot.buffer.release()
                reserved -= slot.reserved
                if (reserved <= lowWater) refill = true
            }
            if (error != null && !cancelled && !slot.buffer.isComplete()) failure = error
            monitor.notifyAll()
            // Pause only when downloads have actually filled the cache, not on reservation.
            if (reserved == highWater && active.isEmpty()) refill = false
        }
        if (error != null) slot.buffer.fail(error)
        pump()
    }

    fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int {
        val slot = synchronized(monitor) {
            if (cancelled) throw InterruptedIOException("Quark read cancelled")
            check(position == this.position)
            if (length == 0) return 0
            if (position == end) return -1
            // The final bytes can be consumed while every worker is still closing its socket.
            while (queue.isEmpty()) {
                if (cancelled) throw InterruptedIOException("Quark read cancelled")
                failure?.let { throw it }
                try {
                    emptySince = System.nanoTime()
                    monitor.wait()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Quark read interrupted")
                } finally {
                    waits += System.nanoTime() - emptySince
                    emptySince = 0L
                }
            }
            queue.first
        }
        val count = slot.buffer.readAt((position - slot.start).toInt(), into, offset, length)
        val consumed = synchronized(monitor) {
            if (cancelled) throw InterruptedIOException("Quark read cancelled")
            lastRangeStart = slot.start
            this.position += count
            if (this.position == slot.start + slot.size) {
                val metrics = slot.buffer.sample()
                copies += metrics.copyNs
                waits += metrics.waitNs
                queue.removeFirst()
                // A drained slot is still charged to the budget until its producer releases the socket.
                slot.consumed = true
                if (slot !in active) {
                    slot.buffer.release()
                    reserved -= slot.reserved
                }
                if (reserved <= lowWater) refill = true
                true
            } else {
                false
            }
        }
        if (consumed) pump()
        return count
    }

    fun cancel() {
        val pending = synchronized(monitor) {
            if (cancelled) return
            cancelled = true
            monitor.notifyAll()
            (queue + active.filter { it.consumed }).map { it to it.request }.also { queue.clear() }
        }
        for ((slot, request) in pending) {
            slot.buffer.fail(InterruptedIOException("Quark read cancelled"))
            request?.cancel()
            synchronized(monitor) { if (slot !in active) slot.buffer.release() }
        }
    }

    // Leave the queue lock before scheduling network operations.
    fun blockedHead(): Request? = synchronized(monitor) {
        val head = queue.peekFirst() ?: return null
        if (cancelled || failure != null || head.buffer.isComplete() ||
            head.buffer.bufferedBytes() >= 256 * 1024 || outOfOrderBytes() < 4 * 1024 * 1024
        ) return null
        head.request
    }

    /** First two gaps in playback order, each paired with bytes published strictly after it. */
    fun predictiveCandidates(): List<Pair<Request, Int>> = synchronized(monitor) {
        if (cancelled || failure != null) return emptyList()
        var first: Request? = null
        var second: Request? = null
        var sawSecond = false
        var contiguous = 0
        var afterFirst = 0
        var afterSecond = 0
        for (slot in queue) {
            val sample = slot.buffer.sample()
            if (first == null) {
                contiguous += sample.ready
                if (contiguous >= 256 * 1024) return emptyList()
                // A reserved range may not have started yet. Never promote its successor.
                if (!sample.complete) first = slot.request ?: return emptyList()
            } else {
                afterFirst += sample.ready
                if (sawSecond) afterSecond += sample.ready
                else if (!sample.complete) {
                    sawSecond = true
                    second = slot.request
                }
            }
        }
        val head = first ?: return emptyList()
        if (second == null) listOf(head to afterFirst)
        else listOf(head to afterFirst, second to afterSecond)
    }

    fun consumedBytes(): Long = synchronized(monitor) { position - origin }

    fun snapshot(): String = synchronized(monitor) {
        var bytes = 0
        var contiguous = 0
        var gap = false
        var copyNs = copies
        var waitNs = waits + if (emptySince != 0L) System.nanoTime() - emptySince else 0L
        for (slot in queue) {
            val sample = slot.buffer.sample()
            bytes += sample.ready
            if (!gap) contiguous += sample.ready
            if (!sample.complete) gap = true
            copyNs += sample.copyNs
            waitNs += sample.waitNs
        }
        val reservedBytes = queue.sumOf { it.reserved } + active.sumOf { if (it.consumed) it.reserved else 0 }
        val filling = refill && !cancelled && failure == null && next < end
        "bufferedBytes=$bytes reservedBytes=$reservedBytes active=${active.size} refill=$filling " +
            "contiguous=$contiguous readBytes=${position - origin} waitUs=${waitNs / 1000} copyUs=${copyNs / 1000} " +
            "adaptive=${playableMs != null} urgent=$urgent leadHolds=$leadHolds"
    }
}
