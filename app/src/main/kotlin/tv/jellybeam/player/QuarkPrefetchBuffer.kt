package tv.jellybeam.player

import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException

internal interface QuarkPages {
    val pageSize: Int
    fun take(): ByteArray
    fun recycle(page: ByteArray)
}

/** A sequential reader consumes one contiguous prefix. Only a full window can race two sources. */
internal class QuarkPrefetchBuffer(private val size: Int, capacity: Int = MAX_WINDOW_BYTES, private val pool: QuarkPages? = null) {
    private val limit = minOf(size, capacity).also { require(it > 0) }
    private val pageSize = pool?.pageSize ?: limit
    private val pages = Array((limit - 1) / pageSize + 1) { pool?.take() ?: ByteArray(pageSize) }
    private var released = false

    // A cancelled socket may still be writing directly into an unpublished page.
    fun release() = synchronized(monitor) {
        if (!released) {
            released = true
            recycleIfIdle()
            monitor.notifyAll()
        }
    }

    private fun recycleIfIdle() {
        if (released && !primaryRunning && !tailRunning && pool != null) pages.forEach(pool::recycle)
    }

    private val monitor = Object()
    private var published = 0
    private var progressNs = System.nanoTime()
    private var consumed = 0
    private var failure: IOException? = null

    private var primaryRunning = false
    private var primaryFence = 0
    private var tailRunning = false
    private var tailStart = size
    private var tailEnd = size
    private var tailAborted = false

    private var copyNs = 0L
    private var waitNs = 0L
    private var waitingSince = 0L

    data class Sample(val ready: Int, val complete: Boolean, val copyNs: Long, val waitNs: Long)

    fun sample(): Sample = synchronized(monitor) {
        val pending = if (waitingSince == 0L) 0L else System.nanoTime() - waitingSince
        Sample(published - consumed, published == size, copyNs, waitNs + pending)
    }

    fun bufferedBytes(): Int = synchronized(monitor) { published - consumed }
    fun isComplete(): Boolean = synchronized(monitor) { published == size }
    fun publishedBytes(): Int = synchronized(monitor) { published }
    fun lastProgressNs(): Long = synchronized(monitor) { progressNs }

    /** A socket owns its entire outstanding read, including bytes it may not return. */
    fun reserveTail(offset: Int): Boolean = synchronized(monitor) {
        if (limit != size || released || failure != null || tailStart != size ||
            offset >= size || offset <= published || offset < primaryFence
        ) return false
        tailStart = offset
        tailEnd = offset
        tailAborted = false
        true
    }

    fun abortTail() = synchronized(monitor) {
        if (tailStart != size) {
            tailAborted = true
            resetAbortedIfIdle()
            monitor.notifyAll()
        }
    }

    private fun resetAbortedIfIdle() {
        if (tailAborted && !primaryRunning && !tailRunning) {
            tailStart = size
            tailEnd = size
            tailAborted = false
        }
    }

    /** Resume from publishedBytes() only after both prior writers have returned. */
    fun fillPrimary(
        onBoundary: () -> Unit = {},
        read: (ByteArray, Int, Int) -> Int,
    ) = fillRegion(false, onBoundary, read)

    fun fillTail(read: (ByteArray, Int, Int) -> Int) = fillRegion(true, {}, read)

    private fun checkWindow() {
        if (released) throw InterruptedIOException("Released Quark window")
        failure?.let { throw it }
    }

    private fun fillRegion(tail: Boolean, onBoundary: () -> Unit, read: (ByteArray, Int, Int) -> Int) {
        require(limit == size)
        synchronized(monitor) {
            checkWindow()
            if (tail) {
                if (tailAborted || tailStart == size) throw InterruptedIOException("Tail cancelled")
                check(!tailRunning && tailEnd == tailStart)
                tailRunning = true
            } else {
                check(!primaryRunning)
                primaryRunning = true
            }
        }
        try {
            while (true) {
                val cursor: Int
                val length: Int
                synchronized(monitor) {
                    checkWindow()
                    if (tail && tailAborted) throw InterruptedIOException("Tail cancelled")
                    if (!tail && published >= tailStart) {
                        while (published < size && !tailAborted) {
                            awaitChange()
                            checkWindow()
                        }
                        if (published < size) throw EOFException("Incomplete Quark tail")
                        return
                    }
                    cursor = if (tail) tailEnd else published
                    if (cursor == size) return
                    val stop = if (tail) size else tailStart
                    length = minOf(stop - cursor, pageSize - cursor % pageSize, 64 * 1024)
                    if (!tail) primaryFence = cursor + length
                }
                val count = read(pages[cursor / pageSize], cursor % pageSize, length)
                if (count <= 0) throw EOFException("Incomplete Quark region")
                check(count <= length)
                val reachedBoundary = synchronized(monitor) {
                    checkWindow()
                    if (tail) {
                        if (tailAborted) throw InterruptedIOException("Tail cancelled")
                        tailEnd += count
                        if (published < tailStart) return@synchronized false
                    } else {
                        published += count
                        primaryFence = published
                    }
                    if (published >= tailStart) published = tailEnd
                    progressNs = System.nanoTime()
                    monitor.notifyAll()
                    !tail && tailStart < size && published >= tailStart
                }
                if (reachedBoundary) onBoundary()
            }
        } finally {
            synchronized(monitor) {
                if (tail) {
                    tailRunning = false
                    if (tailEnd < size) tailAborted = true
                } else {
                    primaryRunning = false
                    primaryFence = published
                }
                resetAbortedIfIdle()
                recycleIfIdle()
                monitor.notifyAll()
            }
        }
    }

    /** Both requests use private scratch. Only the producer extending the prefix writes shared pages. */
    fun fillRacing(
        offset: Int,
        onDuplicate: (Int) -> Unit,
        read: (ByteArray, Int, Int) -> Int,
    ): Boolean {
        require(limit == size)
        require(offset in 0..publishedBytes())
        val scratch = ByteArray(minOf(64 * 1024, size - offset))
        var cursor = offset
        while (cursor < size) {
            synchronized(monitor) {
                if (released) throw InterruptedIOException("Released Quark window")
                failure?.let { throw it }
                if (published == size) return false
            }
            val available = minOf(scratch.size, size - cursor)
            val count = read(scratch, 0, available)
            if (count <= 0) throw EOFException("Incomplete Quark byte range")
            check(count <= available)
            val end = cursor + count
            val duplicate = synchronized(monitor) {
                if (released) throw InterruptedIOException("Released Quark window")
                failure?.let { throw it }
                val overlap = minOf(end, published) - cursor
                if (end > published) {
                    val beforeCopy = System.nanoTime()
                    while (published < end) {
                        val local = published % pageSize
                        val n = minOf(pageSize - local, end - published)
                        val from = published - cursor
                        scratch.copyInto(pages[published / pageSize], local, from, from + n)
                        published += n
                    }
                    progressNs = System.nanoTime()
                    copyNs += progressNs - beforeCopy
                    monitor.notifyAll()
                }
                overlap
            }
            if (duplicate > 0) onDuplicate(duplicate)
            if (end == size) return duplicate < count
            cursor = end
        }
        return false
    }

    fun fill(read: (ByteArray, Int, Int) -> Int) {
        var written = 0
        while (written < size) {
            val offset = written % limit
            val available = synchronized(monitor) {
                while (written - consumed == limit && failure == null) awaitChange()
                failure?.let { throw it }
                val free = limit - (written - consumed)
                minOf(free, pageSize - offset % pageSize, limit - offset, size - written, 64 * 1024)
            }
            // The reader can free more space while network I/O fills this unpublished region.
            val count = read(pages[offset / pageSize], offset % pageSize, available)
            if (count <= 0) throw EOFException("Incomplete Quark byte range")
            check(count <= available)
            written += count
            synchronized(monitor) {
                failure?.let { throw it }
                published = written
                progressNs = System.nanoTime()
                monitor.notifyAll()
            }
        }
    }

    fun fail(error: IOException) {
        synchronized(monitor) {
            if (failure == null) failure = error
            monitor.notifyAll()
        }
    }

    fun readAt(position: Int, into: ByteArray, offset: Int, length: Int): Int = synchronized(monitor) {
        if (released) throw InterruptedIOException("Released Quark window")
        check(position == consumed)
        if (published == consumed) {
            waitingSince = System.nanoTime()
            try {
                while (published == consumed) {
                    checkWindow()
                    awaitChange()
                }
            } finally {
                waitNs += System.nanoTime() - waitingSince
                waitingSince = 0L
            }
        }
        if (released) throw InterruptedIOException("Released Quark window")
        val start = consumed % limit
        val count = minOf(length, published - consumed, limit - start, pageSize - start % pageSize)
        val local = start % pageSize
        val beforeCopy = System.nanoTime()
        pages[start / pageSize].copyInto(into, offset, local, local + count)
        copyNs += System.nanoTime() - beforeCopy
        consumed += count
        monitor.notifyAll()
        count
    }

    private fun awaitChange() {
        try {
            monitor.wait()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Quark read interrupted")
        }
    }

    companion object {
        private const val MAX_WINDOW_BYTES = 2 * 1024 * 1024
    }
}
