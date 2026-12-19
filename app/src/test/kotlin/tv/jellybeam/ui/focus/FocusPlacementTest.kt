package tv.jellybeam.ui.focus

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusPlacementTest {
    private val clock = object : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(System.nanoTime())
    }

    @Test
    fun removedTargetReleasesPlacementAndAllowsReentry() = runBlocking(clock) {
        val memory = FocusMemory(null, null)
        val gate = mutableStateOf(false)
        var attempts = 0
        val stale = object : FocusTarget {
            override fun requestFocus(): Boolean {
                check(++attempts < 100)
                return false
            }
        }
        memory.withPlacement { assertFalse(requestCurrentTarget(gate) { stale }) }
        assertFalse(memory.isPlacing)
        assertFalse(gate.value)
        val replacement = object : FocusTarget {
            override fun requestFocus() = true
        }
        attempts = 0
        assertTrue(requestCurrentTarget(gate) { if (attempts == 0) stale else replacement })
        assertFalse(gate.value)
    }


    @Test
    fun `false return remains a failed placement`() {
        assertFalse(tryRequestFocus { false })
    }

    @Test
    fun `true return is a successful placement`() {
        assertTrue(tryRequestFocus { true })
    }

    @Test
    fun `unattached requester exception remains retryable`() {
        assertFalse(tryRequestFocus { throw IllegalStateException("not attached") })
    }
}
