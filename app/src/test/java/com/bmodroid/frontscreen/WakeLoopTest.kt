package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeLoopTest {

    private val interval = 20_000L

    private fun loop() = WakeLoop(interval)

    @Test
    fun `wakes on the first ON step`() {
        val step = loop().step(WakeRequest.ON, nowMillis = 1_000L)

        assertEquals(LoopAction.WAKE, step.action)
        assertTrue(step.requestChanged)
    }

    @Test
    fun `goes idle once a successful wake is recorded`() {
        val loop = loop()
        loop.step(WakeRequest.ON, 1_000L)
        loop.recordWakeSucceeded(1_000L)

        val step = loop.step(WakeRequest.ON, 1_000L + interval - 1)

        assertEquals(LoopAction.IDLE, step.action)
        assertFalse(step.requestChanged)
    }

    @Test
    fun `wakes again once the interval elapses`() {
        val loop = loop()
        loop.step(WakeRequest.ON, 1_000L)
        loop.recordWakeSucceeded(1_000L)

        assertEquals(LoopAction.WAKE, loop.step(WakeRequest.ON, 1_000L + interval).action)
    }

    @Test
    fun `retries immediately when a wake was not recorded as successful`() {
        val loop = loop()
        assertEquals(LoopAction.WAKE, loop.step(WakeRequest.ON, 1_000L).action)

        // No recordWakeSucceeded - the call failed, so the next step must try again
        // rather than falling silent for a whole interval.
        assertEquals(LoopAction.WAKE, loop.step(WakeRequest.ON, 1_100L).action)
    }

    @Test
    fun `sleeps exactly once on the transition into SLEEP`() {
        val loop = loop()
        loop.step(WakeRequest.ON, 1_000L)
        loop.recordWakeSucceeded(1_000L)

        assertEquals(LoopAction.SLEEP, loop.step(WakeRequest.SLEEP, 2_000L).action)
        // Repeating it would fight anything else that legitimately lights the panel.
        assertEquals(LoopAction.IDLE, loop.step(WakeRequest.SLEEP, 3_000L).action)
        assertEquals(LoopAction.IDLE, loop.step(WakeRequest.SLEEP, 60_000L).action)
    }

    @Test
    fun `OFF never touches the panel even across many polls`() {
        val loop = loop()

        repeat(10) { i ->
            assertEquals(LoopAction.IDLE, loop.step(WakeRequest.OFF, i * interval).action)
        }
    }

    @Test
    fun `folding after being on does not sleep the panel`() {
        val loop = loop()
        loop.step(WakeRequest.ON, 1_000L)
        loop.recordWakeSucceeded(1_000L)

        // OFF is what folding produces, and it must not power the panel down.
        assertEquals(LoopAction.IDLE, loop.step(WakeRequest.OFF, 2_000L).action)
    }

    @Test
    fun `returning to ON wakes immediately rather than waiting out the old interval`() {
        val loop = loop()
        loop.step(WakeRequest.ON, 1_000L)
        loop.recordWakeSucceeded(1_000L)
        loop.step(WakeRequest.OFF, 2_000L)

        // Only 2s after the last wake - without the reset this would idle.
        val step = loop.step(WakeRequest.ON, 3_000L)

        assertEquals(LoopAction.WAKE, step.action)
        assertTrue(step.requestChanged)
    }

    @Test
    fun `reports no transition while the request is unchanged`() {
        val loop = loop()
        loop.step(WakeRequest.OFF, 1_000L)

        assertFalse(loop.step(WakeRequest.OFF, 2_000L).requestChanged)
    }

    @Test
    fun `sustains a steady wake cadence over a long run`() {
        val loop = loop()
        var now = 0L
        var wakes = 0

        // Poll every 2s for 5 minutes, mimicking the server loop.
        repeat(150) {
            if (loop.step(WakeRequest.ON, now).action == LoopAction.WAKE) {
                wakes++
                loop.recordWakeSucceeded(now)
            }
            now += 2_000L
        }

        // Wakes land at t=0, 20s, 40s ... 280s; the next would be 300s, past the run.
        assertEquals(15, wakes)
    }

    @Test
    fun `a full switch-on, fold, unfold, switch-off cycle behaves`() {
        val loop = loop()
        var now = 0L
        fun step(request: WakeRequest) = loop.step(request, now).action.also { now += 2_000L }

        assertEquals(LoopAction.WAKE, step(WakeRequest.ON))
        loop.recordWakeSucceeded(0L)
        assertEquals(LoopAction.IDLE, step(WakeRequest.ON))
        assertEquals(LoopAction.IDLE, step(WakeRequest.OFF))   // folded
        assertEquals(LoopAction.WAKE, step(WakeRequest.ON))    // unfolded
        loop.recordWakeSucceeded(now)
        assertEquals(LoopAction.SLEEP, step(WakeRequest.SLEEP)) // switched off
        assertEquals(LoopAction.IDLE, step(WakeRequest.SLEEP))
    }

    @Test
    fun `rejects a non-positive refresh interval`() {
        assertThrows(IllegalArgumentException::class.java) { WakeLoop(0L) }
        assertThrows(IllegalArgumentException::class.java) { WakeLoop(-1L) }
    }
}
