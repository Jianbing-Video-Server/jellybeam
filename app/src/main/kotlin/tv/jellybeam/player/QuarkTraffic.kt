package tv.jellybeam.player

/** Per-queue control. Byte counters exclude duplicate payload and rates are bytes per wall second. */
internal class QuarkTraffic {
    data class Decision(val kind: String, val target: Int, val throughput: Long)

    private data class Point(val time: Long, val bytes: Long)
    private val samples = ArrayDeque<Point>()
    private var target = BASE
    private var changeAt = 0L
    private var nextProbe = 0L
    private var shortageSince = -1L
    private var spareSince = -1L
    private var underusedSince = -1L
    private var testing = false
    private val baseline = LongArray(MAX + 1)

    private fun setTarget(n: Int, now: Long, cooldown: Long = 0L) {
        target = n
        changeAt = now
        nextProbe = now + cooldown
        shortageSince = -1L
        spareSince = -1L
        underusedSince = -1L
        testing = false
    }

    @Synchronized
    fun sample(
        nowMs: Long,
        usefulBytes: Long,
        demandBps: Long,
        headBps: Long,
        peers: List<Long>,
        active: Int,
        urgent: Boolean,
    ): Decision {
        val last = samples.lastOrNull()
        if (last == null || nowMs <= last.time || nowMs - last.time > WINDOW || usefulBytes < last.bytes) {
            samples.clear()
            setTarget(BASE, nowMs)
        }
        samples.addLast(Point(nowMs, usefulBytes))
        while (samples.size > 2 && nowMs - samples[1].time >= WINDOW) samples.removeFirst()
        val span = nowMs - samples.first().time
        val rate = if (span > 0) ((usefulBytes - samples.first().bytes) * 1000.0 / span).toLong() else 0L
        val full = active >= target
        if (full && demandBps > 0) underusedSince = -1L
        else if (underusedSince < 0L) underusedSince = nowMs

        // A full buffer or a pause is not evidence for adding connections.
        if (underusedSince >= 0 && nowMs - underusedSince >= WINDOW) setTarget(BASE, nowMs)
        if (demandBps <= 0 || span < 1000 || active <= 0) {
            shortageSince = -1L
            spareSince = -1L
            return Decision("UNKNOWN", target, rate)
        }

        val valid = peers.filter { it > 0L }.sorted()
        val mid = valid.size / 2
        val typical = if (valid.isEmpty()) 0.0 else (valid[mid].toDouble() + valid[(valid.size - 1) / 2]) / 2
        val slowHead = headBps >= 0 && headBps < typical * 0.4
        val deficit = rate < demandBps * 0.9
        val kind = when {
            deficit && slowHead -> "MIXED"
            deficit -> "BANDWIDTH"
            slowHead -> "HOL"
            else -> "NORMAL"
        }
        if (!deficit || !full) shortageSince = -1L
        else if (shortageSince < 0L) shortageSince = nowMs
        if (urgent || rate < demandBps * 1.1) spareSince = -1L
        else if (spareSince < 0L) spareSince = nowMs

        // Exclude the first second of connection setup from the two-second comparison.
        val settled = nowMs - changeAt >= WINDOW + 1000
        when {
            target > BASE && spareSince >= 0 && nowMs - spareSince >= 5000 ->
                setTarget(target - 1, nowMs, 3000)
            testing && nowMs - changeAt >= 6000 && !full ->
                setTarget(target - 1, nowMs, 10000)
            settled && full && testing -> {
                if (rate < baseline[target] * 1.07) setTarget(target - 1, nowMs, 10000)
                else testing = false
            }
            settled && target > BASE && full && rate < baseline[target] * 0.90 ->
                setTarget(target - 1, nowMs, 10000)
            !testing && target < MAX && nowMs >= nextProbe && rate > 0L &&
                (target == BASE || rate >= baseline[target] * 1.07) &&
                shortageSince >= 0 && nowMs - shortageSince >= (if (urgent) 600 else 1600) &&
                nowMs - changeAt >= WINDOW -> {
                baseline[target + 1] = rate
                setTarget(target + 1, nowMs)
                testing = true
            }
        }
        return Decision(kind, target, rate)
    }

    private companion object {
        const val BASE = 3
        const val MAX = 6
        const val WINDOW = 2000L
    }
}
