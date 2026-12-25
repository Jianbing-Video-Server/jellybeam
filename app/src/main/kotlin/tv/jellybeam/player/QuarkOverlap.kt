package tv.jellybeam.player

internal object QuarkOverlap {
    const val MODE = 6
    const val MAX_LEAD = 768 * 1024
    private const val HEADER_MS = 140L

    fun enabled(eligible: Boolean, workers: Int, mode: Int) = eligible && workers == 2 && mode == MODE

    // Bound speculation to the last 768 KiB even if a burst makes the observed rate very high.
    fun leadBytes(read: Int, elapsedNs: Long): Int =
        (read * HEADER_MS / maxOf(1L, elapsedNs / 1_000_000L)).coerceIn(64L * 1024, MAX_LEAD.toLong()).toInt()
}
