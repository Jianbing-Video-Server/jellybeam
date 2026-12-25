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

    // The producer has returned and no reader can enter after ownership is relinquished.
    fun release() = synchronized(monitor) {
        if (!released) {
            released = true
            if (pool != null) pages.forEach(pool::recycle)
        }
    }

    private val monitor = Object()
    private var published = 0
    private var progressNs = System.nanoTime()
    private var consumed = 0
    private var failure: IOException? = null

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
                    failure?.let { throw it }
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
