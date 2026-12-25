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
    private var workers = minOf(parallelism, budgetBytes)
    private var helping = false
    private val window = minOf(blockSize, budgetBytes / workers)
    private val highWater = budgetBytes
    private var urgent = false
    private var leadHolds = 0L
    private var deadlineState = "UNKNOWN"
    private var secondHalf = false
    private var deadlineHolds = 0L
    private var deadlineSplits = 0L
    private var started = false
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
    private var pumping = false
    private var overlap = false
    private var adaptiveLead: QuarkAdaptiveLead? = null
    private var earlyOpens = 0L
    private var bodyWaitNs = 0L

    private inner class Slot(val start: Long, val size: Int, val reserved: Int) {
        val buffer = QuarkPrefetchBuffer(size, reserved, pages)
        var request: Request? = null
        var consumed = false
        var dispatchedNext = false
        val reservedNs = if (adaptiveLead != null) System.nanoTime() else 0L
        var bodyStarted = false
        var bodyStartNs = 0L
        var appliedLeadMs = 0
    }

    fun enableOverlap() = synchronized(monitor) {
        check(!started)
        overlap = workers in 1..4 && playableMs == null && window == blockSize
        if (overlap && workers == 2 && blockSize == 4 * 1024 * 1024) adaptiveLead = QuarkAdaptiveLead()
    }

    val maxLeadBytes: Int
        get() = if (adaptiveLead != null) QuarkAdaptiveLead.MAX_LEAD else QuarkOverlap.MAX_LEAD

    fun leadBytes(read: Int, bodyStartNs: Long): Int {
        val now = System.nanoTime()
        val policy = adaptiveLead ?: return QuarkOverlap.leadBytes(read, now - bodyStartNs)
        return synchronized(monitor) { policy.leadBytes(read, now - bodyStartNs, now) }
    }

    // Count only the prefix that can be read without waiting for a missing range.
    private fun contiguousEnd(): Long {
        for (slot in queue) {
            val published = slot.buffer.publishedBytes()
            if (published < slot.size) return slot.start + published
        }
        return next
    }

    /** Allow one more HTTP open, reserving its full window before leaving the queue lock. */
    fun requestOverlap(request: Request): Boolean {
        val nextSlot = synchronized(monitor) {
            if (!overlap || cancelled || failure != null || pumping || helping ||
                active.size != workers || next == end || deadlineState != "UNKNOWN"
            ) return false
            val trigger = active.firstOrNull { it.request === request } ?: return false
            if (!trigger.bodyStarted || trigger.consumed || trigger.dispatchedNext) return false
            val size = minOf(blockSize.toLong(), end - next).toInt()
            if (size > highWater - reserved) return false
            trigger.dispatchedNext = true
            adaptiveLead?.let { trigger.appliedLeadMs = it.effectiveLeadMs }
            earlyOpens++
            reserveSlot(size, size)
        }
        submit(nextSlot)
        return true
    }

    /** Count earlier reservations even before their headers arrive so a fast successor cannot steal a body slot. */
    fun awaitBody(request: Request) {
        synchronized(monitor) {
            if (!overlap) return
            if (cancelled) throw InterruptedIOException("Quark read cancelled")
            val slot = active.firstOrNull { it.request === request } ?: throw IOException("Inactive Quark request")
            val arrival = System.nanoTime()
            while (true) {
                if (cancelled) throw InterruptedIOException("Quark read cancelled")
                failure?.let { throw it }
                if (active.count { it.start < slot.start } < workers) {
                    adaptiveLead?.let {
                        val now = System.nanoTime()
                        slot.bodyStartNs = now
                        it.onBody(arrival - slot.reservedNs, now - arrival, now, contiguousEnd())
                    }
                    slot.bodyStarted = true
                    return
                }
                val waitStart = System.nanoTime()
                try {
                    monitor.wait()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Quark body wait interrupted")
                } finally {
                    bodyWaitNs += System.nanoTime() - waitStart
                }
            }
        }
    }

    fun start() {
        synchronized(monitor) { started = true }
        pump()
    }

    /** Revisit deferred work on recovery even if no producer has completed since the last decision. */
    fun scheduleDeadline(state: String) {
        val resume = synchronized(monitor) {
            if (cancelled || failure != null || deadlineState == state) return
            deadlineState = state
            started
        }
        if (resume) pump()
    }

    fun setTarget(count: Int) {
        val changed = synchronized(monitor) {
            val bounded = count.coerceIn(1, maxOf(1, highWater / window))
            if (workers == bounded || cancelled) return
            workers = bounded
            started
        }
        if (changed) pump()
    }

    fun reserveHelper(): Boolean = synchronized(monitor) {
        if (cancelled || helping || failure != null || active.size >= workers) return false
        helping = true
        true
    }

    fun releaseHelper() {
        synchronized(monitor) { helping = false }
        pump()
    }

    fun capacity(): Int = highWater / window

    fun activeCount(): Int = synchronized(monitor) { active.size + if (helping) 1 else 0 }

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
        // Finish an already budgeted pair even if playback recovered between dispatches.
        if (secondHalf) {
            secondHalf = false
            return blockSize / 2
        }
        val critical = deadlineState == "CRITICAL"
        if (critical || deadlineState == "WARNING") {
            val leadLimit = if (critical) blockSize / 2 else blockSize
            if (active.size >= 2 && outOfOrderBytes() >= maxOf(1, leadLimit)) {
                deadlineHolds++
                return 0
            }
            // Split only an unissued full range with room for both halves and both workers.
            if (critical && blockSize == 4 * 1024 * 1024 && workers - active.size >= 2 &&
                end - next >= blockSize && highWater - reserved >= blockSize
            ) {
                deadlineSplits++
                secondHalf = true
                return blockSize / 2
            }
        }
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
                if (cancelled || failure != null || next == end || active.size + (if (helping) 1 else 0) >= workers || reserved == highWater) {
                    pumping = false
                    return
                }
                val size = minOf(nextSize().toLong(), end - next).toInt()
                val cost = minOf(size, window)
                // Retry on the next slot release as soon as the next range fits.
                if (size == 0 || cost > highWater - reserved) {
                    pumping = false
                    return
                }
                reserveSlot(size, cost)
            }
            submit(slot)
        }
    }

    private fun reserveSlot(size: Int, cost: Int) = Slot(next, size, cost).also {
        queue.addLast(it)
        active.add(it)
        reserved += cost
        next += size
        monitor.notifyAll()
    }

    private fun submit(slot: Slot) {
        try {
            executor.execute { produce(slot) }
        } catch (e: RuntimeException) {
            finish(slot, IOException("Quark range dispatch failed", e))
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
            if (slot.bodyStarted && !cancelled && error == null) adaptiveLead?.let {
                val now = System.nanoTime()
                it.onFinish(now, now - slot.bodyStartNs, slot.appliedLeadMs.takeIf { lead -> lead > 0 } ?: it.effectiveLeadMs)
            }
            slot.request = null
            active.remove(slot)
            if (slot.consumed || cancelled) {
                slot.buffer.release()
                reserved -= slot.reserved
            }
            if (error != null && !cancelled && !slot.buffer.isComplete()) failure = error
            monitor.notifyAll()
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

    /** Each gap is measured from the reader cursor, including any earlier missing bytes. */
    fun deadlineCandidates(limit: Int = 2): List<Triple<Request, Int, Int>> = synchronized(monitor) {
        if (cancelled || failure != null) return emptyList()
        val result = ArrayList<Triple<Request, Int, Int>>(2)
        var behind = 0
        var accept = true
        for (slot in queue) {
            val sample = slot.buffer.sample()
            behind += sample.ready
            if (!accept || sample.complete) continue
            val request = slot.request
            // An unstarted slot still owns its position in playback order.
            if (request == null) {
                accept = false
                continue
            }
            val missingAt = maxOf(slot.start, position) + sample.ready
            val distance = (missingAt - position).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            result.add(Triple(request, distance, behind))
            accept = result.size < limit
        }
        result.map { (request, distance, prefix) -> Triple(request, distance, behind - prefix) }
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
        val filling = !cancelled && failure == null &&
            (active.isNotEmpty() || (next < end && minOf(window.toLong(), end - next) <= highWater - reserved))
        "bufferedBytes=$bytes reservedBytes=$reservedBytes active=${active.size} refill=$filling " +
            "contiguous=$contiguous readBytes=${position - origin} waitUs=${waitNs / 1000} copyUs=${copyNs / 1000} " +
            "adaptive=${playableMs != null} urgent=$urgent leadHolds=$leadHolds " +
            "deadlineHolds=$deadlineHolds deadlineSplits=$deadlineSplits" +
            if (overlap) " bodies=${active.count { it.bodyStarted }} earlyOpens=$earlyOpens bodyWaitUs=${bodyWaitNs / 1000}" +
                (adaptiveLead?.let { " " + it.snapshot() } ?: "") else ""
    }
}
