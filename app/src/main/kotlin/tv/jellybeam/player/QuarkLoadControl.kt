package tv.jellybeam.player

import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.Allocation
import java.util.IdentityHashMap

/** Keep the original Allocation with each loan. Only zero-offset pages from the non-preallocated pool are used. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class MediaPages(private val allocator: DefaultAllocator) : QuarkPages {
    private val loans = IdentityHashMap<ByteArray, Allocation>()
    override val pageSize get() = allocator.individualAllocationLength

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

/** Gate only active Quark read-ahead. Keep the extractor moving when it cannot yet supply playable samples. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class QuarkLoadControl(
    private val allocator: DefaultAllocator,
    private val registry: QuarkPrefetchRegistry,
) : DefaultLoadControl(
    allocator,
    15_000, 15_000, 60_000, 60_000,
    BufferingInfo.INITIAL_RESUME_THRESHOLD_MS.toInt(), BufferingInfo.INITIAL_RESUME_THRESHOLD_MS.toInt(),
    BufferingInfo.REBUFFER_RESUME_THRESHOLD_MS.toInt(), BufferingInfo.REBUFFER_RESUME_THRESHOLD_MS.toInt(),
    64 * 1024 * 1024, true, true, 0, false, emptyMap(),
) {
    private val heap = Runtime.getRuntime().maxMemory()
    private val ceiling = mediaBudget(heap)
    private val ahead = minOf(24L * 1024 * 1024, heap / 8)

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        if (!super.shouldContinueLoading(parameters)) return false
        if (!registry.active() || parameters.bufferedDurationUs < START_MS * 1000L * parameters.playbackSpeed) return true
        val runtime = Runtime.getRuntime()
        val free = heap - runtime.totalMemory() + runtime.freeMemory() + allocator.unusedBytesAllocated
        return allocator.totalBytesAllocated < ceiling - ahead && free > ahead + heap / 12
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        super.shouldStartPlayback(parameters) &&
            (!registry.active() || parameters.bufferedDurationUs >= START_MS * 1000L * parameters.playbackSpeed)

    companion object {
        const val START_MS = 4_000L
    }
}
