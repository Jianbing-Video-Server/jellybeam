package tv.jellybeam.player

/** Per-queue estimates use completed, uncontested requests only. Rates are bytes per second. */
internal class QuarkPrediction {
    private val opens = LongArray(21)
    private val rates = LongArray(21)
    private var count = 0
    private var index = 0
    private var typicalOpenMs = 300L
    private var typicalBps = 2_700_000L

    @Synchronized
    fun record(openMs: Long, bodyMs: Long, bytes: Int) {
        if (openMs < 0 || bodyMs <= 0 || bytes <= 0) return
        opens[index] = openMs
        rates[index] = (bytes * 1000L / bodyMs).coerceAtLeast(1)
        index = (index + 1) % opens.size
        if (count < opens.size) count++
        if (count >= 3) {
            typicalOpenMs = opens.copyOf(count).apply { sort() }[count / 2]
            typicalBps = rates.copyOf(count).apply { sort() }[count / 2]
        }
    }

    @Synchronized
    fun allow(
        playableMs: Long,
        laterBytes: Int,
        ageMs: Long,
        idleMs: Long,
        remaining: Int,
        recentBps: Long,
        next: Boolean,
    ): Boolean {
        if (playableMs !in 0L..8000L || remaining < 256 * 1024) return false
        val minimumLater: Int
        val idleLimit: Long
        when {
            playableMs < 1000 -> {
                minimumLater = 0
                idleLimit = 150
            }
            playableMs < 2000 -> {
                minimumLater = 512 * 1024
                idleLimit = 200
            }
            playableMs < 4000 -> {
                minimumLater = 1024 * 1024
                idleLimit = 300
            }
            else -> {
                minimumLater = 4 * 1024 * 1024
                idleLimit = 500
            }
        }
        if (laterBytes < minimumLater) return false
        // Do not mistake ordinary connection setup for a stalled transfer.
        if (ageMs < typicalOpenMs + idleLimit) return false
        if (recentBps <= 0) return idleMs >= idleLimit
        val primaryMs = remaining * 1000.0 / recentBps
        if (next && primaryMs <= playableMs) return false
        val rescueMs = typicalOpenMs + remaining * 1000.0 / typicalBps
        return primaryMs > rescueMs + 200
    }
}
