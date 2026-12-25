package tv.jellybeam.player

/** Per-stream controller for two readers, serialized by the read-ahead monitor. */
internal class QuarkAdaptiveLead(private val bandwidth: QuarkBandwidth? = QuarkBandwidth()) {
    companion object {
        const val MAX_LEAD = 1024 * 1024
        private const val MS = 1_000_000L
        private const val WINDOW = 8
        private const val BASE = 140
        private const val STEP = 10
        private const val MAX_MS = 190
    }

    var leadMs = BASE
        private set
    private var olderStart: Long? = null
    private var newerStart: Long? = null
    private data class Completion(val endNs: Long, val bodyNs: Long, val lead: Int)
    private val freedSlots = java.util.ArrayDeque<Completion>(2)
    val effectiveLeadMs get() = minOf(leadMs, bandwidth?.limitMs() ?: MAX_MS)
    private val completed = arrayOfNulls<Completion>(WINDOW)
    private val gaps = LongArray(WINDOW)
    private var windowStart = 0L
    private var windowEnd = 0L
    private var count = 0
    private var openSum = 0L
    private var waitSum = 0L
    private var gateSum = 0L
    private var rate = 0.0
    private var previousBytes = 0L
    private var previousNs = 0L
    private var cooldown = 0
    private var backoffs = 0

    fun leadBytes(read: Int, elapsedNs: Long, nowNs: Long = 0L): Int {
        // Break coincident starts by advancing the older reader only, never idling a free slot.
        val older = olderStart
        val newer = newerStart
        val stagger = older != null && newer != null && newer - older in 1 until 120 * MS &&
            nowNs - elapsedNs - older in 0 until minOf(2 * MS, newer - older)
        val ms = minOf(bandwidth?.limitMs() ?: MAX_MS, leadMs + if (stagger && cooldown == 0) STEP else 0)
        val cap = (QuarkOverlap.MAX_LEAD + (ms - BASE) / STEP * 65536).coerceAtMost(MAX_LEAD)
        return (read.toLong() * ms / maxOf(1L, elapsedNs / MS)).coerceIn(65536L, cap.toLong()).toInt()
    }

    fun onFinish(nowNs: Long, bodyNs: Long = 0L, lead: Int = effectiveLeadMs) {
        freedSlots.addLast(Completion(nowNs, bodyNs, lead))
    }

    fun onBody(openNs: Long, gateNs: Long, nowNs: Long, contiguousEnd: Long) {
        olderStart = newerStart
        newerStart = nowNs
        val freed = freedSlots.pollFirst()
        // Ignore startup, queue backpressure and non-network idle time.
        if (freed == null || nowNs - freed.endNs !in 0..openNs + 30 * MS || nowNs <= windowStart) {
            previousBytes = 0L
            previousNs = 0L
            bandwidth?.resetBaseline()
            rate = 0.0
            reset(nowNs, contiguousEnd)
            return
        }

        completed[count] = freed
        gaps[count] = nowNs - freed.endNs
        openSum += openNs.coerceIn(0L, 400 * MS)
        waitSum += nowNs - freed.endNs
        gateSum += gateNs.coerceAtLeast(0L)
        if (++count < WINDOW) return

        val target = (openSum / WINDOW / MS - 15).toInt().coerceIn(80, MAX_MS)
        // Span two windows so one out-of-order response cannot dominate a boundary.
        val bytes = (contiguousEnd - windowEnd).coerceAtLeast(0L)
        val elapsed = nowNs - windowStart
        val speed = (bytes + previousBytes).toDouble() * MS / (elapsed + previousNs)
        // Pair the body timings with contiguous progress from the same window.
        bandwidth?.let { policy ->
            val currentRate = bytes.toDouble() * MS / elapsed
            for (i in completed.indices) {
                val sample = checkNotNull(completed[i])
                policy.sample(sample.bodyNs, gaps[i], sample.lead, currentRate)
            }
        }
        previousBytes = bytes
        previousNs = elapsed
        val slower = rate > 0 && speed < rate * 0.92
        when {
            gateSum > WINDOW * 20 * MS || leadMs > target + STEP -> retreat(80)
            slower -> retreat(minOf(BASE, leadMs))
            cooldown > 0 -> cooldown--
            speed > 0 && waitSum > WINDOW * 25 * MS && leadMs + STEP <= target -> leadMs += STEP
        }
        rate = speed
        reset(nowNs, contiguousEnd)
    }

    private fun retreat(floor: Int) {
        leadMs = maxOf(floor, leadMs - 2 * STEP)
        cooldown = 3
        backoffs++
    }

    private fun reset(nowNs: Long, contiguousEnd: Long) {
        windowStart = nowNs
        windowEnd = contiguousEnd
        count = 0
        openSum = 0
        waitSum = 0
        gateSum = 0
    }

    fun snapshot() = "leadMs=$leadMs leadBackoffs=$backoffs leadRateKBps=${rate.toLong()}" +
        (bandwidth?.let { " " + it.snapshot() } ?: "")
}
