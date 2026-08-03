package com.bmodroid.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleTimerTest {

    @Test
    fun `does not drain while streaming (before start)`() {
        val timer = BubbleTimer(totalMillis = 10_000L)
        // No start() called — the response is still streaming.
        assertEquals(0f, timer.progress(nowMillis = 50_000L), 0f)
        assertFalse(timer.isExpired(nowMillis = 50_000L))
    }

    @Test
    fun `drains to empty over the full duration once started`() {
        val timer = BubbleTimer(totalMillis = 10_000L)
        timer.start(nowMillis = 0L)

        assertEquals(0.5f, timer.progress(5_000L), 0.001f)
        assertFalse(timer.isExpired(9_999L))
        assertEquals(1f, timer.progress(10_000L), 0f)
        assertTrue(timer.isExpired(10_000L))
    }

    @Test
    fun `pause freezes the bar where it is`() {
        val timer = BubbleTimer(totalMillis = 10_000L)
        timer.start(0L)
        timer.pause(3_000L) // 30% drained

        assertEquals(0.3f, timer.progress(3_000L), 0.001f)
        // Later ticks do not move it.
        assertEquals(0.3f, timer.progress(99_000L), 0.001f)
        assertTrue(timer.paused)
    }

    @Test
    fun `a paused bubble never auto-closes`() {
        val timer = BubbleTimer(totalMillis = 10_000L)
        timer.start(0L)
        timer.pause(1_000L)

        assertFalse(timer.isExpired(1_000_000L))
    }

    @Test
    fun `remaining time counts down from full to zero`() {
        val timer = BubbleTimer(totalMillis = 10_000L)
        timer.start(0L)

        assertEquals(10_000L, timer.remainingMillis(0L))
        assertEquals(6_000L, timer.remainingMillis(4_000L))
        assertEquals(0L, timer.remainingMillis(10_000L))
    }
}
