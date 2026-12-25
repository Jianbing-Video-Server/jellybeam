package tv.jellybeam.player

import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.FutureTask

/** A producer can lend its HTTP slot once. The helper completes before the donor reopens. */
internal class QuarkLane {
    private var work: FutureTask<Unit>? = null
    private var running = false
    private var lent = false

    @Synchronized fun lend(job: FutureTask<Unit>, reserve: () -> Boolean, cancel: () -> Unit): Boolean {
        if (lent || !running || !reserve()) return false
        lent = true
        work = job
        cancel()
        return true
    }

    fun run(stopped: () -> Boolean, complete: () -> Boolean, transfer: (Boolean) -> Unit) {
        var resumed = false
        while (!stopped() && !complete()) {
            synchronized(this) { running = true }
            var problem: IOException? = null
            var job: FutureTask<Unit>? = null
            try {
                transfer(resumed)
            } catch (e: IOException) {
                problem = e
            } finally {
                synchronized(this) {
                    running = false
                    job = work
                    work = null
                }
                job?.run()
            }
            if (job == null) {
                if (problem != null) throw problem
                return
            }
            resumed = true
        }
        if (stopped()) throw InterruptedIOException("Cancelled range loan")
    }
}

internal object QuarkDispatch {
    // Balance completion times, allowing the new request time to open. Avoid tiny tails.
    fun splitOffset(done: Int, size: Int, primaryBps: Long, helperBps: Long, openMs: Long): Int? {
        if (primaryBps <= 0 || helperBps <= 0 || size - done < 1024 * 1024) return null
        val left = (size - done).toDouble()
        val seconds = (left + helperBps * openMs / 1000.0) / (primaryBps + helperBps)
        val primary = (primaryBps * seconds).toInt().coerceAtLeast(256 * 1024)
        if (left - primary < 512 * 1024 || (left - primary) / primaryBps < 0.35) return null
        return done + primary
    }

    fun canLend(distance: Int, demand: Long, playableMs: Long, remaining: Int, rate: Long, extraMs: Long): Boolean {
        if (demand <= 0 || rate <= 0 || remaining < 1024 * 1024 || playableMs <= 0) return false
        val slack = playableMs + distance * 1000L / demand - remaining * 1000L / rate
        return slack > extraMs + 500
    }
}
