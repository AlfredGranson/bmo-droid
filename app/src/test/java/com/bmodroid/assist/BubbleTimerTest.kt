package com.bmodroid.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleTimerTest {

    @Test
    fun `does not drain until the stream completes`() {
        val timer = BubbleTimer(totalMillis = 10_000L)
        // streamCompleted not called yet — the response is still streaming.
        assertEquals(0f, timer.progress(nowMillis = 50_000L), 0f)
        assertFalse(timer.isExpired(nowMillis = 50_000L))
    }

    @Test
    fun `drains to empty over the full duration once the stream completes`() {
        val timer = BubbleTimer(totalMillis = 10_000L)
        timer.streamCompleted(nowMillis = 0L)

        assertEquals(0.5f, timer.progress(5_000L), 0.001f)
        assertFalse(timer.isExpired(9_999L))
        assertEquals(1f, timer.progress(10_000L), 0f)
        assertTrue(timer.isExpired(10_000L))
    }

    @Test
    fun `with voice on, the drain waits for speech and begins on the later of the two`() {
        val timer = BubbleTimer(totalMillis = 10_000L, awaitSpeech = true)
        timer.streamCompleted(1_000L) // text done first, but BMO is still talking
        // Does not drain while still speaking.
        assertEquals(0f, timer.progress(5_000L), 0f)
        assertFalse(timer.isExpired(50_000L))

        timer.speechCompleted(6_000L) // BMO stops talking — drain begins now
        assertEquals(0f, timer.progress(6_000L), 0.001f)
        assertEquals(0.4f, timer.progress(10_000L), 0.001f)
        assertTrue(timer.isExpired(16_000L))
    }

    @Test
    fun `speech completing before the stream still begins at the later event`() {
        val timer = BubbleTimer(totalMillis = 10_000L, awaitSpeech = true)
        timer.speechCompleted(2_000L)
        assertEquals(0f, timer.progress(9_000L), 0f) // stream not done yet
        timer.streamCompleted(4_000L)
        assertEquals(0.5f, timer.progress(9_000L), 0.001f)
    }

    @Test
    fun `pause freezes the bar where it is`() {
        val timer = BubbleTimer(totalMillis = 10_000L)
        timer.streamCompleted(0L)
        timer.pause(3_000L) // 30% drained

        assertEquals(0.3f, timer.progress(3_000L), 0.001f)
        assertEquals(0.3f, timer.progress(99_000L), 0.001f)
        assertTrue(timer.paused)
    }

    @Test
    fun `a paused bubble never auto-closes`() {
        val timer = BubbleTimer(totalMillis = 10_000L)
        timer.streamCompleted(0L)
        timer.pause(1_000L)

        assertFalse(timer.isExpired(1_000_000L))
    }

    @Test
    fun `remaining time counts down from full to zero`() {
        val timer = BubbleTimer(totalMillis = 10_000L)
        timer.streamCompleted(0L)

        assertEquals(10_000L, timer.remainingMillis(0L))
        assertEquals(6_000L, timer.remainingMillis(4_000L))
        assertEquals(0L, timer.remainingMillis(10_000L))
    }
}
