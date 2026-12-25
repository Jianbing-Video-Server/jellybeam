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
import okhttp3.OkHttpClient
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.FutureTask
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

internal class QuarkPrefetchRegistry(val pages: QuarkPages) {
    fun active() = readers.any { it.prefetchActive() }
    private val readers = CopyOnWriteArraySet<QuarkRangeDataSource>()
    fun logBuffers(playableMs: Long, loading: Boolean, pos: Long, state: Int, event: String, speed: Float, playing: Boolean) {
        readers.forEach { it.logBuffers(playableMs, loading, pos, state, event, speed, playing) }
    }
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
    private val adaptive: Boolean = false,
    private val hedge: Int = 0,
    private val earlyGet: Boolean = false,
) : DataSource by upstream {
    // One trace per exchange, with no signed URLs or headers in the diagnostic output.
    private class RangeTrace {
        val created = System.nanoTime()
        var summary = ""
    }

    private val measuredCalls by lazy {
        (calls as? OkHttpClient)?.newBuilder()?.addNetworkInterceptor { chain ->
            val request = chain.request()
            val trace = request.tag(RangeTrace::class.java)
            val connected = System.nanoTime()
            val response = chain.proceed(request)
            if (trace != null) {
                val setupUs = (connected - trace.created) / 1000
                val headerUs = (System.nanoTime() - connected) / 1000
                trace.summary = " setupUs=$setupUs headerUs=$headerUs conn=${System.identityHashCode(chain.connection())} proto=${response.protocol}"
            }
            response
        }?.build() ?: calls
    }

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
    @Volatile private var queue: QuarkReadAhead? = null
    private var foreground: RangeCall? = null
    private var epoch = 0L
    private var retired = false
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

    // Sequential reads only. Prefetch already reports cumulative wire bytes on the playback tick.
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
        Log.d(logTag, "range host=$host start=$start length=$size prefetch=$aheadCount${exchange.trace?.summary.orEmpty()}")
    }

    /** Owns a single HTTP exchange so a UI seek can interrupt the socket even during open(). */
    private inner class RangeCall(prefetch: Boolean = true) {
        val trace = if (prefetch) RangeTrace() else null
        private var call: Call? = null
        private var cancelled = false
        val source: DataSource
        val http: OkHttpDataSource

        init {
            val pending = ThreadLocal<Call?>()
            val factory = Call.Factory { request ->
                val next = if (trace == null) calls.newCall(request)
                    else measuredCalls.newCall(request.newBuilder().tag(RangeTrace::class.java, trace).build())
                next.also { newCall ->
                    synchronized(this) {
                        call = newCall
                        if (cancelled) newCall.cancel()
                    }
                }
            }
            http = OkHttpDataSource.Factory(TrackingCallFactory(factory, pending)).createDataSource()
            // The prefetch ring already coalesces extractor reads. Fill its pages directly.
            source = CancelingDataSource(http, pending, readAhead = !prefetch)
            listeners.forEach(source::addTransferListener)
        }

        @Synchronized fun cancel() {
            cancelled = true
            call?.cancel()
        }
    }

    private var watch: ScheduledFuture<*>? = null
    private var stats = QuarkRescue(false)

    private inner class Smart {
        val traffic = QuarkTraffic()
        val resumed = AtomicLong()
        var preempts = 0
        var splits = 0
        var nextAction = 0L
        var slow: Fetch? = null
        private var demand = 0L
        private var lastDemand = 0L

        fun update(scheduler: QuarkReadAhead, candidates: List<Triple<QuarkReadAhead.Request, Int, Int>>,
                   state: String, counters: QuarkRescue) {
            val now = System.nanoTime() / 1_000_000
            val group = candidates.mapNotNull { it.first as? Fetch }
            val head = group.firstOrNull()
            if (head != null && head.demand > 0) {
                demand = head.demand
                lastDemand = now
            }
            if (now - lastDemand > 1200) demand = 0
            val peers = group.drop(1).map { it.speed }.filter { it > 0 }.sorted()
            val active = scheduler.activeCount()
            val urgent = state == "CRITICAL" || state == "WARNING"
            val decision = traffic.sample(now, counters.wire.get() - counters.duplicates.get(), demand,
                head?.speed ?: -1L, peers, active, urgent)
            val local = decision.kind == "HOL" || decision.kind == "MIXED"
            val target = decision.target.coerceAtMost(scheduler.capacity())
            if (local && urgent && head != null && peers.isNotEmpty() && head.speed > 0 &&
                slow === head && now >= nextAction) {
                val helperRate = peers[peers.size / 2]
                val cut = QuarkDispatch.splitOffset(head.buffer.publishedBytes(), head.size, head.speed, helperRate, 350)
                if (cut != null) {
                    val extra = 700 + (head.size - cut) * 1000L / helperRate
                    val donor = candidates.drop(2).asReversed().firstOrNull { (item, distance, _) ->
                        val f = item as Fetch
                        QuarkDispatch.canLend(distance, demand, playableAheadMs,
                            f.size - f.buffer.publishedBytes(), f.speed, extra)
                    }?.first as? Fetch
                    val spare = scheduler.reserveHelper()
                    if (spare || donor != null) {
                        val accepted = head.assist(cut, if (spare) null else donor, scheduler)
                        if (accepted) {
                            splits++
                            if (!spare) preempts++
                            nextAction = now + 3000
                        } else if (spare) scheduler.releaseHelper()
                    }
                }
            }
            slow = if (local && urgent) head else null
            // Only constrain disorder when the head itself is slow, never starve a bandwidth probe.
            scheduler.scheduleDeadline(if (local && target == 3) state else "NORMAL")
            scheduler.setTarget(target)
            Log.d(TAG, "smart kind=${decision.kind} target=$target throughput=${decision.throughput} " +
                "active=$active splits=$splits preempts=$preempts resumed=$resumed")
        }
    }

    private inner class Fetch(
        val start: Long,
        val size: Int,
        val target: Uri,
        val total: Long,
        val buffer: QuarkPrefetchBuffer,
        val counters: QuarkRescue,
        val smart: Smart?,
        val overlap: QuarkReadAhead?,
    ) : QuarkReadAhead.Request {
        private val lane = QuarkLane()
        @Volatile private var current: RangeCall? = null
        private var assigned = false
        var speed = -1L
        var demand = 0L
        private val exchange = RangeCall()
        private val begin = System.nanoTime()
        private var backup: RangeCall? = null
        private var task: FutureTask<Unit>? = null
        @Volatile private var cancelled = false
        private var finishing = false
        @Volatile private var openedNs = 0L
        private var sampleNs = 0L
        private var sampleOffset = 0
        private var previousNs = 0L
        private var previousOffset = 0

        // Two adjacent sampling windows keep the estimate responsive without timing each read.
        private fun recentRate(now: Long, offset: Int): Long {
            val opened = openedNs
            if (opened == 0L || offset == 0) return 0
            if (sampleNs == 0L) sampleNs = opened
            val elapsed = (now - (if (previousNs == 0L) opened else previousNs)).coerceAtLeast(1)
            val rate = (offset - previousOffset) * 1_000_000_000L / elapsed
            if (now - sampleNs >= 200_000_000L) {
                previousNs = sampleNs
                previousOffset = sampleOffset
                sampleNs = now
                sampleOffset = offset
            }
            return rate
        }

        @Synchronized override fun cancel() {
            cancelled = true
            exchange.cancel()
            current?.cancel()
            backup?.cancel()
            buffer.fail(InterruptedIOException("Quark prefetch cancelled"))
        }

        private fun receive(call: RangeCall, data: ByteArray, off: Int, length: Int): Int {
            val n = call.source.read(data, off, length)
            if (n > 0) {
                counters.wire.addAndGet(n.toLong())
                if (smart == null && call !== exchange) counters.rescue.addAndGet(n.toLong())
            }
            return n
        }

        private fun race(call: RangeCall, from: Int) =
            buffer.fillRacing(from, { counters.duplicates.addAndGet(it.toLong()) }) { bytes, off, n ->
                receive(call, bytes, off, n)
            }

        fun deadline(
            policy: QuarkDeadline, distance: Int, later: Int, rank: Int, contiguous: Int,
        ): String {
            if (cancelled || buffer.isComplete()) return "UNKNOWN"
            val now = System.nanoTime()
            val offset = buffer.publishedBytes()
            val rate = recentRate(now, offset)
            val idle = ((now - buffer.lastProgressNs()) / 1_000_000L).coerceAtLeast(0)
            val d = policy.evaluate(now / 1_000_000L, contiguous, later, size - offset, rate, idle, distance, rank == 0)
            speed = if (rate == 0L && idle < 500) -1L else rate
            demand = d.demandBps
            Log.d(TAG, "deadline state=${d.state} slackMs=${d.slackMs} dueMs=${d.dueMs} etaMs=${d.etaMs} " +
                "demandBps=${d.demandBps} rank=$rank start=$start rate=$rate distance=$distance later=$later")
            return d.state
        }

        @Synchronized fun checkHead(playable: Long = 0, later: Int = 0, next: Boolean = false) {
            if (cancelled || finishing || backup != null || buffer.isComplete()) return
            val now = System.nanoTime()
            val age = (now - begin) / 1_000_000
            val idle = (now - buffer.lastProgressNs()) / 1_000_000
            val offset = buffer.publishedBytes()
            val prediction = counters.predictor
            val rate = if (prediction == null) 0L else recentRate(now, offset)
            val eligible = prediction?.allow(playable, later, age, idle, size - offset, rate, next)
                ?: counters.slow(age, idle, size - offset)
            if (!eligible || !counters.racing.compareAndSet(false, true)) return
            val other = RangeCall()
            backup = other
            val rescueTask = FutureTask<Unit> {
                var started = false
                var won = false
                try {
                    val from = buffer.publishedBytes()
                    if (from < size && !cancelled) {
                        started = true
                        counters.hedges.incrementAndGet()
                        Log.d(TAG, "hedge start=$start offset=$from ageMs=$age idleMs=$idle next=$next rate=$rate later=$later playable=$playable")
                        openRange(other, target, start + from, (size - from).toLong(), total)
                        if (race(other, from)) {
                            won = true
                            counters.wins.incrementAndGet()
                            exchange.cancel()
                        }
                    }
                } catch (_: Exception) {
                    // A rejected or interrupted speculative read must not fail the original.
                } finally {
                    if (started && prediction != null && !cancelled) {
                        counters.finished(won, System.nanoTime() / 1_000_000_000L)
                    }
                    try { other.source.close() } finally { counters.racing.set(false) }
                }
            }
            task = rescueTask
            pool.execute(rescueTask)
        }

        @Synchronized fun assist(cut: Int, donor: Fetch?, scheduler: QuarkReadAhead): Boolean {
            if (assigned || finishing || cancelled || buffer.isComplete()) return false
            val helper = RangeCall()
            val job = FutureTask<Unit> {
                try {
                    if (cancelled) throw InterruptedIOException("Tail cancelled")
                    openRange(helper, target, start + cut, (size - cut).toLong(), total)
                    buffer.fillTail { b, o, n -> receive(helper, b, o, n) }
                } catch (_: Exception) {
                    buffer.abortTail()
                } finally {
                    try { helper.source.close() } finally { if (donor == null) scheduler.releaseHelper() }
                }
            }
            val reserve = { buffer.reserveTail(cut) }
            if (donor != null) {
                if (donor.assigned || !donor.lane.lend(job, reserve) { donor.current?.cancel() }) return false
                donor.assigned = true
            } else {
                if (!reserve()) return false
                pool.execute(job)
            }
            assigned = true
            task = job
            backup = helper
            return true
        }

        private fun smartRun(controller: Smart) {
            var retry = false
            do {
                var problem: IOException? = null
                try {
                    lane.run({ cancelled }, { buffer.isComplete() }) { resumed ->
                        val call = RangeCall()
                        current = call
                        val from = buffer.publishedBytes()
                        try {
                            if (cancelled) throw InterruptedIOException("Cancelled")
                            openRange(call, target, start + from, (size - from).toLong(), total)
                            if (resumed) controller.resumed.incrementAndGet()
                            openedNs = System.nanoTime()
                            buffer.fillPrimary({ call.cancel() }) { b, o, n -> receive(call, b, o, n) }
                        } finally {
                            current = null
                            call.source.close()
                        }
                    }
                } catch (e: IOException) {
                    problem = e
                } finally {
                    val join = synchronized(this) {
                        finishing = true
                        if (!buffer.isComplete()) backup?.cancel()
                        task
                    }
                    if (join != null) {
                        var interrupted = false
                        while (true) {
                            try {
                                join.get()
                                break
                            } catch (_: InterruptedException) {
                                interrupted = true
                                backup?.cancel()
                            } catch (_: java.util.concurrent.ExecutionException) {
                                break
                            }
                        }
                        buffer.abortTail()
                        if (interrupted) Thread.currentThread().interrupt()
                    }
                }
                if (buffer.isComplete()) break
                if (retry || task == null || cancelled) throw problem ?: EOFException("Incomplete smart read")
                retry = true
            } while (true)
            val us = ((System.nanoTime() - begin) / 1000).coerceAtLeast(1)
            Log.d(TAG, "done=$start bytes=$size us=$us Bps=${size * 1_000_000L / us}")
        }

        // Start one more GET near the tail. The configured worker count still limits body readers.
        private fun fillOverlapping(owner: QuarkReadAhead) {
            owner.awaitBody(this)
            val bodyStart = System.nanoTime()
            Log.d(TAG, "body=$start gateUs=${(bodyStart - openedNs) / 1000}")
            var written = 0
            var checkAt = size - owner.maxLeadBytes
            buffer.fill { data, off, n ->
                val count = receive(exchange, data, off, n)
                if (count > 0) {
                    written += count
                    if (written >= checkAt && written < size) {
                        val lead = owner.leadBytes(written, bodyStart)
                        if (size - written <= lead && owner.requestOverlap(this)) {
                            Log.d(TAG, "advance=$start left=${size - written}")
                            checkAt = Int.MAX_VALUE
                        } else {
                            checkAt = written + 64 * 1024
                        }
                    }
                }
                count
            }
        }

        override fun run() {
            if (cancelled) return
            if (smart != null) return smartRun(smart)
            var error: IOException? = null
            try {
                openRange(exchange, target, start, size.toLong(), total)
                openedNs = System.nanoTime()
                if (overlap != null) fillOverlapping(overlap)
                else if (counters.enabled) race(exchange, 0)
                else buffer.fill { data, off, n -> receive(exchange, data, off, n) }
            } catch (e: IOException) {
                error = e
            } finally {
                val pending = synchronized(this) {
                    finishing = true
                    if (cancelled || buffer.isComplete()) backup?.cancel()
                    task
                }
                try {
                    pending?.get()
                } catch (e: InterruptedException) {
                    backup?.cancel()
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Interrupted joining rescue")
                } catch (_: java.util.concurrent.ExecutionException) {
                    // Completion is checked against the contiguous prefix below.
                } finally {
                    exchange.source.close()
                }
            }
            if (!buffer.isComplete()) throw error ?: EOFException("Incomplete Quark range")
            val us = ((System.nanoTime() - begin) / 1000).coerceAtLeast(1)
            if (counters.enabled && backup == null && size == chunkSize.toInt()) {
                counters.record(us / 1000)
                val openMs = (openedNs - begin) / 1_000_000
                counters.predictor?.record(openMs, (us / 1000 - openMs).coerceAtLeast(1), size)
            }
            Log.d(TAG, "done=$start bytes=$size us=$us Bps=${size * 1_000_000L / us}")
        }
    }

    // Only the loader closes DataSources. UI invalidation can promptly cancel their OkHttp calls.
    @Synchronized
    fun invalidate(retire: Boolean) {
        epoch++
        retired = retired || retire
        watch?.cancel(false)
        watch = null
        if (queue != null) Log.d(TAG, "hedgeEnd ${stats.snapshot()}")
        queue?.cancel()
        queue = null
        foreground?.cancel()
    }

    @Volatile private var playableAheadMs = -1L
    private var lastEdge = -1L
    private var lastOffset = 0L
    @Volatile private var deadlinePolicy: QuarkDeadline? = null
    private var previousQueue: Int? = null

    fun prefetchActive() = queue != null

    fun logBuffers(playableMs: Long, loading: Boolean, pos: Long, state: Int, event: String, speed: Float, playing: Boolean) {
        val active = queue ?: return
        playableAheadMs = playableMs
        val id = System.identityHashCode(active)
        val edge = pos + playableMs
        val offset = active.consumedBytes()
        val policy = deadlinePolicy
        if (active === queue) policy?.playback(System.nanoTime() / 1_000_000L, pos, playableMs, offset, speed, playing)
        if (id != previousQueue || edge < lastEdge) {
            previousQueue = id
            lastEdge = edge
            lastOffset = offset
        }
        // Container bytes per media second, smoothed over at least three seconds of buffered timeline.
        val estimate = if (edge - lastEdge >= 3000 && offset >= lastOffset) {
            val bps = (offset - lastOffset) * 8000L / (edge - lastEdge)
            lastEdge = edge
            lastOffset = offset
            bps
        } else -1L
        val gc = android.os.Debug.getRuntimeStat("art.gc.gc-count")
        val blocking = android.os.Debug.getRuntimeStat("art.gc.blocking-gc-time")
        Log.d(TAG, "event=$event id=$id state=$state pos=$pos playableMs=$playableMs loading=$loading " +
            "gc=$gc blockingGcMs=$blocking mediaBps=$estimate ${active.snapshot()} ${stats.snapshot()}")
    }

    private fun newQueue(target: Uri): QuarkReadAhead {
        val total = end
        val budget = minOf(24L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8).toInt()
        val workers = if (blockSize > budget) 1 else aheadCount
        playableAheadMs = -1L
        val feedback: (() -> Long)? = if (adaptive && !mobile) ({ playableAheadMs }) else null
        val eligible = !adaptive && !mobile && blockSize == 4194304L && budget / workers >= blockSize
        val counters = QuarkRescue(eligible && hedge in 1..2, hedge == 2)
        val smart = if (eligible && hedge == 5 && workers == 3) Smart() else null
        val policy = if (smart != null || (eligible && hedge in 3..4)) QuarkDeadline() else null
        deadlinePolicy = policy
        stats = counters
        val early = QuarkOverlap.enabled(eligible, workers, hedge, earlyGet) && budget / (workers + 1) >= blockSize
        Log.d(TAG, "plan mode=$hedge early=$early hedge=${counters.enabled} adaptive=$adaptive block=$blockSize workers=$workers budget=$budget")
        lateinit var scheduler: QuarkReadAhead
        scheduler = QuarkReadAhead(position, total, blockSize.toInt(), workers, budget, pool, registry.pages, feedback) { start, size, buffer ->
            Fetch(start, size, target, total, buffer, counters, smart, if (early) scheduler else null)
        }
        if (early) scheduler.enableOverlap()
        if (policy != null) {
            watch = timer.scheduleWithFixedDelay({
                if (queue !== scheduler) return@scheduleWithFixedDelay
                val candidates = scheduler.deadlineCandidates(if (smart == null) 2 else 6)
                val contiguous = candidates.firstOrNull()?.second ?: 0
                var state = "UNKNOWN"
                candidates.forEachIndexed { rank, (req, distance, later) ->
                    val risk = (req as? Fetch)?.deadline(policy, distance, later, rank, contiguous) ?: "UNKNOWN"
                    if (rank == 0) state = risk
                    else if (risk == "CRITICAL" && state == "NORMAL") state = "WARNING"
                }
                if (hedge == 4) scheduler.scheduleDeadline(state)
                smart?.update(scheduler, candidates, state, counters)
            }, 200, 200, TimeUnit.MILLISECONDS)
        } else if (counters.enabled) {
            watch = timer.scheduleWithFixedDelay({
                val playable = playableAheadMs
                if (queue !== scheduler) return@scheduleWithFixedDelay
                if (counters.predictor != null) {
                    if (counters.withinBudget(System.nanoTime() / 1_000_000_000L) && playable in 0L..8000L) {
                        scheduler.predictiveCandidates().forEachIndexed { index, (request, later) ->
                            (request as? Fetch)?.checkHead(playable, later, index > 0)
                        }
                    }
                } else if (playable in 0L until 4000L) {
                    (scheduler.blockedHead() as? Fetch)?.checkHead()
                }
            }, 100, 100, TimeUnit.MILLISECONDS)
        }
        return scheduler
    }

    // Only the loader mutates these handles. The UI only reads them under the same monitor to cancel.
    private var readEpoch = -1L
    private fun clearCurrent() {
        val old = synchronized(this) {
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
                    if (generateSequence<Throwable>(e) { it.cause }.any { it is RangeUnsupported }) {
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
        val dynamic = adaptive && aheadCount > 0
        val boundary = remaining == 0L
        val before = if (boundary || dynamic) SystemClock.elapsedRealtimeNanos() else 0L
        if (boundary) {
            synchronized(this) {
                if (generation != epoch || retired) return 0
                remaining = minOf(blockSize, end - position)
                if (aheadCount == 0) {
                    foreground = RangeCall(prefetch = false)
                } else if (queue == null) {
                    val scheduler = newQueue(target)
                    queue = scheduler
                    scheduler.start()
                }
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
        val slot = queue
        val max = minOf(length.toLong(), remaining).toInt()
        val count = if (aheadCount == 0) {
            checkNotNull(foreground).source.read(buffer, offset, max).also { if (it > 0) payload(it) }
        } else {
            if (slot == null) return 0
            slot.read(position, buffer, offset, max)
        }
        if (count <= 0) throw EOFException("Incomplete CDN byte range")
        if (if (dynamic) slot?.lastRangeStart == position else boundary) {
            val elapsed = (SystemClock.elapsedRealtimeNanos() - before) / 1_000_000.0
            Log.d(logTag, "boundary start=$position waitMs=$elapsed first=$first")
            first = false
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
        const val ADAPTIVE = -1
        private val timer by lazy {
            Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "Quark-rescue").apply { isDaemon = true } }
        }
        fun scheduling(context: Context) = prefs(context).run {
            val mode = getInt("hedge_mode", if (getBoolean("hedge", false)) 1 else 0)
            val settings = QuarkOverlap.settings(mode, if (contains(QuarkOverlap.KEY)) getBoolean(QuarkOverlap.KEY, false) else null)
            if (mode != settings.mode) {
                edit().putInt("hedge_mode", settings.mode).putBoolean(QuarkOverlap.KEY, settings.early).apply()
            }
            settings
        }
        val sizes = listOf(0, 2, ADAPTIVE, 4, 8, 16, 32, 50, 64, 100, 128, 200, 256)
        fun prefs(context: Context) = context.getSharedPreferences("quark_playback", Context.MODE_PRIVATE)
        fun size(context: Context) = prefs(context).getInt("chunk_mib", 2).takeIf { it in sizes } ?: 2
        fun prefetchCount(context: Context) = prefs(context).getInt("prefetch_count", 0).takeIf { it in 0..4 } ?: 0
    }
}
