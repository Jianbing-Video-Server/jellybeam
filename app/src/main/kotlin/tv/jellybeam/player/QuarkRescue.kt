package tv.jellybeam.player

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** One race at a time; request times include opening the CDN connection. */
internal class QuarkRescue(val enabled: Boolean, predictive: Boolean = false) {
    val predictor = if (enabled && predictive) QuarkPrediction() else null
    private data class Traffic(val second: Long, val read: Long, val redundant: Long)
    private val history = ArrayDeque<Traffic>()
    private var misses = 0
    private var cooldownUntil = 0L

    @Synchronized fun withinBudget(second: Long): Boolean {
        if (history.lastOrNull()?.second != second) {
            history.addLast(Traffic(second, wire.get(), duplicates.get()))
        }
        while (history.first().second < second - 60) history.removeFirst()
        val base = history.first()
        return second >= cooldownUntil &&
            (duplicates.get() - base.redundant) * 100 <= (wire.get() - base.read) * 3
    }

    @Synchronized fun finished(won: Boolean, second: Long) {
        misses = if (won) 0 else misses + 1
        if (misses >= 3) {
            cooldownUntil = second + 10
            misses = 0
        }
    }

    val racing = AtomicBoolean()
    val wire = AtomicLong()
    val rescue = AtomicLong()
    val duplicates = AtomicLong()
    val hedges = AtomicLong()
    val wins = AtomicLong()
    private val recent = ArrayDeque<Long>()

    @Synchronized fun record(ms: Long) {
        if (recent.size == 40) recent.removeFirst()
        recent.addLast(ms)
    }

    @Synchronized fun slow(ageMs: Long, idleMs: Long, remaining: Int): Boolean {
        if (remaining < 256 * 1024) return false
        val threshold = if (recent.size < 8) 2100L else recent.sorted()[(recent.size * 95 - 1) / 100]
        return idleMs >= 500 || ageMs >= maxOf(900L, threshold)
    }

    fun snapshot() = "wire=$wire rescueBytes=$rescue duplicates=$duplicates hedges=$hedges wins=$wins"
}
