package tv.jellybeam.player

import kotlin.math.roundToLong

/** One stream, one monotonic clock. Rates are bytes per wall second at the current playback speed. */
internal class QuarkDeadline {
    data class Decision(
        val state: String,
        val slackMs: Long,
        val dueMs: Long,
        val etaMs: Long,
        val demandBps: Long,
    )

    private data class Point(val edge: Long, val consumed: Long)
    private val samples = ArrayDeque<Point>()
    private val windows = longArrayOf(1000, 3000, 10000, 30000)
    private val weights = intArrayOf(3, 4, 2, 1)
    private var mediaRate = 0L
    private var position = -1L
    private var clock = -1L
    private var playable = 0L
    private var multiplier = 1.0
    private var running = false
    private var state = "NORMAL"
    private var recoveringSince = 0L

    @Synchronized
    fun playback(nowMs: Long, posMs: Long, playableMs: Long, consumed: Long, speed: Float, playing: Boolean) {
        val edge = posMs + playableMs
        val last = samples.lastOrNull()
        val valid = posMs >= 0 && playableMs >= 0 && consumed >= 0 && speed.isFinite() && speed > 0
        if (!valid || nowMs < clock || posMs < position ||
            (last != null && (edge < last.edge - 250 || consumed < last.consumed))
        ) {
            samples.clear()
            mediaRate = 0L
            state = "NORMAL"
        }
        running = playing && valid
        if (!valid) return
        clock = nowMs
        position = posMs
        playable = playableMs
        multiplier = speed.toDouble()
        if (!running) state = "NORMAL"

        // Retain a fixed anchor through extractor bursts while the buffered edge stands still.
        val anchor = samples.lastOrNull()
        if (anchor != null && (edge - anchor.edge < 250 || consumed == anchor.consumed)) return
        samples.addLast(Point(edge, consumed))
        while (samples.size > 2 && edge - samples[1].edge >= windows.last()) samples.removeFirst()
        var sum = 0.0
        var weight = 0
        for (i in windows.indices) {
            val base = samples.lastOrNull { edge - it.edge >= windows[i] } ?: samples.first()
            val span = edge - base.edge
            if (span < 500) continue
            sum += (consumed - base.consumed) * 1000.0 / span * weights[i]
            weight += weights[i]
        }
        if (weight > 0) mediaRate = (sum / weight).roundToLong()
    }

    @Synchronized
    fun evaluate(
        nowMs: Long,
        contiguous: Int,
        later: Int,
        remaining: Int,
        rateBps: Long,
        idleMs: Long,
        distance: Int,
        head: Boolean = true,
    ): Decision {
        val age = nowMs - clock
        if (!running || age !in 0L..2500L || remaining <= 0 || mediaRate <= 0 ||
            (rateBps <= 0 && idleMs < 500)
        ) return UNKNOWN
        val demand = (mediaRate * multiplier).roundToLong().coerceAtLeast(1)
        // Slack is linear over each range. Test the first and last byte rather than requiring a full block upfront.
        val firstDue = (playable / multiplier - age).coerceAtLeast(0.0) +
            maxOf(contiguous, distance, 0) * 1000.0 / demand
        val deficit = rateBps < demand
        val due = (firstDue + if (deficit) remaining * 1000.0 / demand else 0.0).roundToLong()
        // A stopped range has no finite ETA. Bound the pessimistic estimate for telemetry.
        val eta = when {
            rateBps <= 0 -> 60_000L
            deficit -> (remaining * 1000.0 / rateBps).roundToLong()
            else -> 0L
        }
        val slack = due - eta
        // Later bytes cannot bridge a hole. Allow one extra connection setup interval when bytes are stranded.
        val warning = if (later > 0) 1300L else 1000L
        val next = when {
            slack <= 0 -> "CRITICAL"
            slack < warning -> "WARNING"
            !head || state == "NORMAL" -> "NORMAL"
            state != "RECOVERY" -> "RECOVERY"
            nowMs - recoveringSince < 1000 || slack < 1800 -> "RECOVERY"
            else -> "NORMAL"
        }
        if (head) {
            if (next == "RECOVERY" && state != next) recoveringSince = nowMs
            state = next
        }
        return Decision(next, slack, due, eta, demand)
    }

    private companion object {
        val UNKNOWN = Decision("UNKNOWN", 0, 0, 0, 0)
    }
}
