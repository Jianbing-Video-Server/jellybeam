package tv.jellybeam.player

internal object QuarkOverlap {
    private const val LEGACY_MODE = 6
    const val MAX_LEAD = 768 * 1024
    private const val HEADER_MS = 140L
    const val KEY = "early_get"

    data class Settings(val mode: Int, val early: Boolean)

    fun settings(mode: Int, saved: Boolean?) =
        Settings(mode.takeIf { it in 0..5 } ?: 0, saved ?: (mode == LEGACY_MODE))

    fun enabled(eligible: Boolean, workers: Int, scheduling: Int, early: Boolean) =
        early && eligible && workers in 1..4 && scheduling == 0

    // Keep the established request timing independent of worker count.
    fun leadBytes(read: Int, elapsedNs: Long): Int =
        (read * HEADER_MS / maxOf(1L, elapsedNs / 1_000_000L)).coerceIn(64L * 1024, MAX_LEAD.toLong()).toInt()
}
