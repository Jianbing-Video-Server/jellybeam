package tv.jellybeam.player

/** Bound the two-reader lead when opening earlier costs more body time than it saves. */
internal class QuarkBandwidth {
    private companion object {
        const val WINDOW = 8
        const val MAX_MS = 190
        const val MIN_MS = 100
        const val STEP = 10
    }

    private data class Window(val body: Double, val gap: Double, val lead: Double, val rate: Double)

    private var limit = MAX_MS
    private var cooldown = 0
    private var retreats = 0
    private var reference: Window? = null
    private var age = 0
    private var count = 0
    private var body = 0.0
    private var gap = 0.0
    private var lead = 0
    private var rate = 0.0
    private var slowest = 0L
    private var pairedGap = 0L

    fun limitMs(): Int = limit

    fun sample(bodyNs: Long, gapNs: Long, leadMs: Int, rateKBps: Double) {
        if (rateKBps <= 0 || !rateKBps.isFinite() || bodyNs <= 0 || gapNs < 0) {
            resetBaseline()
            return
        }
        body += bodyNs
        gap += gapNs
        lead += leadMs.coerceIn(0, MAX_MS)
        rate += rateKBps
        // Discard one isolated slow response together with its own handoff.
        if (bodyNs > slowest) {
            slowest = bodyNs
            pairedGap = gapNs
        }
        if (++count < WINDOW) return
        val scale = (WINDOW - 1) * 1_000_000.0
        val current = Window((body - slowest) / scale, (gap - pairedGap) / scale, lead.toDouble() / WINDOW, rate / WINDOW)
        clear()
        val base = reference
        val probing = base != null && current.lead >= base.lead + STEP / 2
        if (cooldown > 0) {
            cooldown--
        } else if (base != null && probing && contention(base, current)) {
            limit = ((current.lead / STEP).toInt() * STEP - 2 * STEP).coerceIn(MIN_MS, limit)
            retreats++
            cooldown = 3
        } else {
            limit = minOf(MAX_MS, limit + STEP)
            // Keep a short baseline through a gradual ramp so small regressions can accumulate.
            if (probing && ++age < 4) return
        }
        reference = current
        age = 0
    }

    private fun contention(base: Window, current: Window): Boolean {
        val penalty = current.body - base.body
        val saving = maxOf(0.0, base.gap - current.gap)
        val margin = maxOf(8.0, base.body * 0.015)
        return penalty > saving + margin && current.rate <= base.rate * 1.02
    }

    fun resetBaseline() {
        clear()
        reference = null
        age = 0
    }

    private fun clear() {
        count = 0
        body = 0.0
        gap = 0.0
        lead = 0
        rate = 0.0
        slowest = 0
        pairedGap = 0
    }

    fun snapshot() = "bwLimitMs=$limit bwRetreats=$retreats bwCooldown=$cooldown"
}
