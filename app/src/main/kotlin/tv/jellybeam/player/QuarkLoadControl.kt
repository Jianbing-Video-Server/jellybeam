package tv.jellybeam.player

import android.os.SystemClock
import android.util.Log
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.upstream.Allocation
import androidx.media3.exoplayer.upstream.DefaultAllocator
import java.util.IdentityHashMap

/** Keep the original Allocation with each loan. Only zero-offset pages from the non-preallocated pool are used. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class MediaPages(private val allocator: DefaultAllocator) : QuarkPages {
    private val loans = IdentityHashMap<ByteArray, Allocation>()
    override val pageSize get() = allocator.individualAllocationLength

    @Synchronized fun loanedBytes() = loans.size.toLong() * pageSize

    @Synchronized override fun take(): ByteArray {
        val page = allocator.allocate()
        check(page.offset == 0 && page.data.size == pageSize)
        loans[page.data] = page
        return page.data
    }

    @Synchronized override fun recycle(page: ByteArray) {
        allocator.release(checkNotNull(loans.remove(page)))
    }
}

internal fun mediaBudget(heap: Long) = minOf(128L * 1024 * 1024, heap * 2 / 3)

internal enum class QuarkLoadDecision(val load: Boolean) {
    CONTINUE(true), EXTEND(true), MEDIA3(false), TIME(false), BUDGET(false), HEAP(false)
}

private const val MIN_MS = 15_000
private const val MAX_MS = 60_000

/** Only unused download capacity needs reserving because borrowed pages are already in allocated. */
internal class QuarkLoadBudget(private val heap: Long) {
    private val ceiling = mediaBudget(heap)
    private val ahead = minOf(24L * 1024 * 1024, heap / 8)

    fun decide(
        media3: Boolean,
        bufferedUs: Long,
        speed: Float,
        allocated: Long,
        borrowed: Long,
        available: Long,
    ): QuarkLoadDecision {
        if (bufferedUs >= MAX_MS * 1000L) return QuarkLoadDecision.TIME
        // Respect Media3's early heap-pressure veto and let the extractor reach startup.
        if (!media3 && bufferedUs < MIN_MS * 1000L * maxOf(1f, speed)) return QuarkLoadDecision.MEDIA3
        if (bufferedUs < QuarkLoadControl.START_MS * 1000L * speed) return QuarkLoadDecision.CONTINUE

        val reserve = (ahead - minOf(allocated, borrowed)).coerceAtLeast(0)
        if (allocated + reserve >= ceiling) return QuarkLoadDecision.BUDGET
        if (available <= reserve + heap / 12) return QuarkLoadDecision.HEAP
        return if (media3) QuarkLoadDecision.CONTINUE else QuarkLoadDecision.EXTEND
    }
}

/** Gate only active Quark read-ahead. Keep the extractor moving when it cannot yet supply playable samples. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class QuarkLoadControl(
    private val allocator: DefaultAllocator,
    private val registry: QuarkPrefetchRegistry,
) : DefaultLoadControl(
    allocator,
    MIN_MS, MIN_MS, MAX_MS, MAX_MS,
    BufferingInfo.INITIAL_RESUME_THRESHOLD_MS.toInt(), BufferingInfo.INITIAL_RESUME_THRESHOLD_MS.toInt(),
    BufferingInfo.REBUFFER_RESUME_THRESHOLD_MS.toInt(), BufferingInfo.REBUFFER_RESUME_THRESHOLD_MS.toInt(),
    64 * 1024 * 1024, true, true, 0, false, emptyMap(),
) {
    private val heap = Runtime.getRuntime().maxMemory()
    private val budget = QuarkLoadBudget(heap)
    private var lastLogMs = -5_000L
    private var lastDecision: QuarkLoadDecision? = null

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val media3 = super.shouldContinueLoading(parameters)
        if (parameters.playerId == PlayerId.PRELOAD || !registry.active()) return media3
        val runtime = Runtime.getRuntime()
        val pages = registry.pages
        val borrowed: Long
        val allocated: Long
        synchronized(pages) {
            borrowed = (pages as? MediaPages)?.loanedBytes() ?: 0L
            allocated = allocator.totalBytesAllocated.toLong()
        }
        val available = heap - runtime.totalMemory() + runtime.freeMemory() + allocator.unusedBytesAllocated
        val bufferedUs = parameters.bufferedDurationUs
        val decision = budget.decide(media3, bufferedUs, parameters.playbackSpeed, allocated, borrowed, available)
        val now = SystemClock.elapsedRealtime()
        if (now - lastLogMs >= (if (lastDecision == decision) 5_000L else 500L)) {
            lastDecision = decision
            lastLogMs = now
            Log.d("QuarkRange", "loadDecision=$decision media3=$media3 bufferedMs=${bufferedUs / 1000} " +
                "allocated=$allocated borrowed=$borrowed available=$available")
        }
        return decision.load
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        super.shouldStartPlayback(parameters) &&
            (!registry.active() || parameters.bufferedDurationUs >= START_MS * 1000L * parameters.playbackSpeed)

    companion object {
        const val START_MS = 4_000L
    }
}
