package tv.jellybeam.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.Call
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

internal class QuarkPrefetchRegistry {
    private val readers = CopyOnWriteArraySet<QuarkRangeDataSource>()
    fun attach(reader: QuarkRangeDataSource) { readers.add(reader) }
    fun detach(reader: QuarkRangeDataSource) { readers.remove(reader) }
    fun invalidate(retire: Boolean = false) { readers.forEach { it.invalidate(retire) } }
}

/** Split original CDN reads after redirects; mobile uses an independent sequential range policy. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class QuarkRangeDataSource(
    private val upstream: DataSource,
    private val chunkSize: Long,
    private val prefetchCount: Int,
    private val calls: Call.Factory,
    private val registry: QuarkPrefetchRegistry,
    private val inheritedSource: String? = null,
) : DataSource by upstream {
    private class RangeUnsupported : IOException()
    private var originalHeaders: Map<String, List<String>>? = null
    override fun getResponseHeaders() = originalHeaders ?: upstream.responseHeaders
    private var cdn: Uri? = null
    private var mobileOrigin: DataSpec? = null
    private var renewAt = Long.MAX_VALUE
    private var mobile = false
    private val blockSize get() = if (mobile) 4L * 1024 * 1024 else chunkSize
    private val aheadCount get() = if (mobile) 0 else prefetchCount
    private val logTag get() = if (mobile) "MobileRange" else TAG
    private var position = 0L
    private var end = 0L
    private var remaining = 0L
    private var first = true
    private var current: Fetch? = null
    private var foreground: RangeCall? = null
    private var epoch = 0L
    private var retired = false
    private val ahead = LinkedHashMap<Long, Fetch>()
    private val listeners = mutableListOf<TransferListener>()
    private var unreportedBytes = 0
    private var lastReport = 0L

    override fun addTransferListener(transferListener: TransferListener) {
        listeners.add(transferListener)
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val length = upstream.open(dataSpec)
        val resolved = upstream.uri ?: return length
        val provider = inheritedSource ?: upstream.responseHeaders[SOURCE_HEADER]?.firstOrNull()
        val policy = cloudReadPolicy(provider, resolved.host)
        mobile = policy == CloudReadPolicy.MOBILE
        if (policy == CloudReadPolicy.DIRECT || (!mobile && chunkSize <= 0) ||
            resolved.scheme != "https" ||
            dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET || length <= 0 ||
            dataSpec.length != C.LENGTH_UNSET.toLong()) return length

        originalHeaders = upstream.responseHeaders
        Log.d(logTag, "CDN policy=$policy via=${if (provider == null) "host" else "ticket"} host=${resolved.host}")
        upstream.close()
        cdn = resolved
        mobileOrigin = dataSpec.takeIf { mobile && it.uri != resolved }
        renewAt = if (mobile) mobileRenewAt(resolved) else Long.MAX_VALUE
        if (mobile) Log.i(logTag, "Opened mobile stream; renewable=${mobileOrigin != null}")
        position = dataSpec.position
        end = Math.addExact(position, length)
        remaining = 0
        first = true
        synchronized(this) { retired = false }
        registry.attach(this)
        return length
    }

    @Synchronized
    private fun payload(count: Int, flush: Boolean = false) {
        unreportedBytes += count
        if (!flush && unreportedBytes < 64 * 1024) return
        val now = SystemClock.elapsedRealtime()
        if (unreportedBytes > 0 && (flush || now - lastReport >= 500)) {
            Log.d(logTag, "payload bytes=$unreportedBytes")
            unreportedBytes = 0
            lastReport = now
        }
    }

    private fun openRange(exchange: RangeCall, target: Uri, start: Long, size: Long, total: Long, origin: DataSpec? = null) {
        val source = exchange.source
        val spec = origin?.buildUpon()?.setPosition(start)?.setLength(size)?.build() ?: DataSpec.Builder().setUri(target).setPosition(start).setLength(size).build()
        source.open(spec)
        val actual = source.responseHeaders.entries.firstOrNull {
            it.key.equals("Content-Range", ignoreCase = true)
        }?.value?.firstOrNull()
        val host = source.uri?.host
        if (source.uri?.scheme != "https" || host.isNullOrEmpty()) throw IOException("Invalid CDN redirect")
        if (exchange.http.responseCode == 200) throw RangeUnsupported()
        if (!validRange(exchange.http.responseCode, actual, start, size, total)) {
            throw IOException("Unexpected CDN byte range")
        }
        Log.d(logTag, "range host=$host start=$start length=$size prefetch=$aheadCount")
    }

    /** Owns a single HTTP exchange so a UI seek can interrupt the socket even during open(). */
    private inner class RangeCall {
        private var call: Call? = null
        private var cancelled = false
        val source: DataSource
        val http: OkHttpDataSource

        init {
            val pending = ThreadLocal<Call?>()
            val factory = Call.Factory { request ->
                calls.newCall(request).also { newCall ->
                    synchronized(this) {
                        call = newCall
                        if (cancelled) newCall.cancel()
                    }
                }
            }
            http = OkHttpDataSource.Factory(TrackingCallFactory(factory, pending)).createDataSource()
            source = CancelingDataSource(http, pending)
            listeners.forEach(source::addTransferListener)
        }

        @Synchronized fun cancel() {
            cancelled = true
            call?.cancel()
        }
    }

    private inner class Fetch(val start: Long, val size: Int, val target: Uri, val total: Long) : Runnable {
        val buffer = QuarkPrefetchBuffer(size)
        private val exchange = RangeCall()
        @Volatile private var cancelled = false

        fun cancel() {
            cancelled = true
            exchange.cancel()
            buffer.fail(InterruptedIOException("Quark prefetch cancelled"))
        }

        override fun run() {
            if (cancelled) return
            val source = exchange.source
            try {
                openRange(exchange, target, start, size.toLong(), total)
                buffer.fill { bytes, offset, length ->
                    source.read(bytes, offset, length).also { if (it > 0) payload(it) }
                }
            } catch (e: Exception) {
                buffer.fail(if (e is IOException) e else IOException("Quark prefetch failed", e))
            } finally {
                source.close()
            }
        }
    }

    // Only the loader closes DataSources. UI invalidation can promptly cancel their OkHttp calls.
    @Synchronized
    fun invalidate(retire: Boolean) {
        epoch++
        retired = retired || retire
        for (fetch in ahead.values) fetch.cancel()
        ahead.clear()
        current?.cancel()
        foreground?.cancel()
    }

    @Synchronized
    private fun fillAhead(target: Uri, next: Long, generation: Long) {
        if (epoch != generation || retired) return
        var start = next
        repeat(aheadCount) {
            if (start >= end) return
            val size = minOf(blockSize, end - start).toInt()
            if (start !in ahead) {
                val fetch = Fetch(start, size, target, end)
                ahead[start] = fetch
                pool.execute(fetch)
            }
            start += size
        }
    }

    // Only the loader mutates these handles. The UI only reads them under the same monitor to cancel.
    private var readEpoch = -1L
    private fun clearCurrent() {
        val old = synchronized(this) {
            current = null
            foreground.also { foreground = null }
        }
        old?.source?.close()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (cdn == null) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        if (position == end) return C.RESULT_END_OF_INPUT
        var mobileRetries = 0
        var rejected = false
        while (true) {
            val generation = synchronized(this) {
                if (retired || Thread.currentThread().isInterrupted) throw InterruptedIOException("Quark read cancelled")
                epoch
            }
            if (generation != readEpoch) {
                clearCurrent()
                remaining = 0
                readEpoch = generation
            }
            try {
                val result = readRange(checkNotNull(cdn), generation, buffer, offset, length, rejected)
                if (result > 0) return result
            } catch (e: IOException) {
                if (synchronized(this) { retired } || Thread.currentThread().isInterrupted) throw e
                if (synchronized(this) { generation == epoch }) {
                    if (e is RangeUnsupported) {
                        val target = checkNotNull(cdn)
                        invalidate(retire = false)
                        clearCurrent()
                        cdn = null
                        upstream.open(DataSpec.Builder().setUri(target).setPosition(position).build())
                        if (upstream.uri?.scheme != "https") throw IOException("Invalid CDN redirect")
                        Log.i(logTag, "CDN ignored Range, reading directly at byte $position")
                        return upstream.read(buffer, offset, length)
                    }
                    val forbidden = generateSequence<Throwable>(e) { it.cause }
                        .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                        .any { it.responseCode == 403 }
                    if (forbidden && mobileOrigin != null && !rejected) {
                        rejected = true
                        clearCurrent()
                        remaining = 0
                        continue
                    }
                    if (!mobile || mobileRetries >= 2 || (e !is EOFException && e !is java.net.ProtocolException && e.cause !is java.net.ProtocolException)) throw e
                    mobileRetries++
                    Log.w(logTag, "Reopening incomplete range at byte $position")
                    clearCurrent()
                    remaining = 0
                }
                // A seek inside Media3's existing buffer may reuse this loader. Reopen at the next unconsumed byte.
            }
        }
    }

    private fun readRange(target: Uri, generation: Long, buffer: ByteArray, offset: Int, length: Int, rejected: Boolean): Int {
        val boundary = remaining == 0L
        val before = if (boundary) SystemClock.elapsedRealtimeNanos() else 0L
        if (boundary) {
            synchronized(this) {
                if (generation != epoch || retired) return 0
                remaining = minOf(blockSize, end - position)
                current = ahead.remove(position)
                if (current == null) foreground = RangeCall()
            }
            foreground?.let {
                val origin = mobileOrigin?.takeIf { rejected || System.currentTimeMillis() >= renewAt }
                openRange(it, target, position, remaining, end, origin)
                if (origin != null) {
                    val fresh = checkNotNull(it.source.uri)
                    cdn = fresh
                    renewAt = maxOf(mobileRenewAt(fresh), System.currentTimeMillis() + 10_000)
                    Log.i(logTag, "Renewed mobile URL at byte $position (reason=${if (rejected) "403" else "expiry"}, changed=${fresh != target})")
                }
            }
        }
        val slot = current
        val max = minOf(length.toLong(), remaining).toInt()
        val count = if (slot == null) {
            checkNotNull(foreground).source.read(buffer, offset, max).also { if (it > 0) payload(it) }
        } else {
            slot.buffer.readAt((position - slot.start).toInt(), buffer, offset, max)
        }
        if (count <= 0) throw EOFException("Incomplete CDN byte range")
        if (boundary) {
            val elapsed = (SystemClock.elapsedRealtimeNanos() - before) / 1_000_000.0
            Log.d(logTag, "boundary start=$position waitMs=$elapsed first=$first")
            first = false
            if (aheadCount > 0) fillAhead(target, position + remaining, generation)
        }
        position += count
        remaining -= count
        if (remaining == 0L) clearCurrent()
        return count
    }

    override fun getUri(): Uri? = cdn ?: upstream.uri
    override fun close() {
        registry.detach(this)
        invalidate(retire = true)
        clearCurrent()
        cdn = null
        originalHeaders = null
        mobileOrigin = null
        payload(0, flush = true)
        upstream.close()
    }

    companion object {
        private fun mobileRenewAt(uri: Uri): Long {
            val issued = uri.getQueryParameter("X-Amz-Date") ?: return Long.MAX_VALUE
            val seconds = uri.getQueryParameter("X-Amz-Expires")?.toLongOrNull()?.takeIf { it in 1..604800 } ?: return Long.MAX_VALUE
            val format = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", java.util.Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val start = format.parse(issued, java.text.ParsePosition(0))?.time ?: return Long.MAX_VALUE
            return start + seconds * 1000 - minOf(60_000L, seconds * 200)
        }

        private const val TAG = "QuarkRange"
        // A full window can park its producer; another active reader must still be able to start its own bounded set.
        private val pool = Executors.newCachedThreadPool { task -> Thread(task, "Quark-prefetch").apply { isDaemon = true } }
        val sizes = listOf(0, 2, 4, 8, 16, 32, 50, 64, 100, 128, 200, 256)
        fun prefs(context: Context) = context.getSharedPreferences("quark_playback", Context.MODE_PRIVATE)
        fun size(context: Context) = prefs(context).getInt("chunk_mib", 2).takeIf { it in sizes } ?: 2
        fun prefetchCount(context: Context) = prefs(context).getInt("prefetch_count", 0).takeIf { it in 0..4 } ?: 0
    }
}
