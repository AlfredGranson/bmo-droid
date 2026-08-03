package com.bmodroid.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechQueueTest {

    @Test
    fun `sentences come out in order then null`() {
        val queue = SpeechQueue()
        queue.enqueue("one"); queue.enqueue("two"); queue.enqueue("three")
        assertEquals("one", queue.next())
        assertEquals("two", queue.next())
        assertEquals("three", queue.next())
        assertNull(queue.next())
    }

    @Test
    fun `clear mid-queue hands out nothing further`() {
        val queue = SpeechQueue()
        queue.enqueue("one"); queue.enqueue("two"); queue.enqueue("three")
        assertEquals("one", queue.next())
        queue.clear()
        assertNull(queue.next())
        assertEquals(0, queue.size)
    }

    @Test
    fun `isSpeaking tracks the queue's life`() {
        val queue = SpeechQueue()
        assertFalse(queue.isSpeaking)
        queue.enqueue("one")
        assertTrue(queue.isSpeaking)
        queue.next()            // handed out the only item
        assertNull(queue.next()) // draining sets it false
        assertFalse(queue.isSpeaking)
    }

    @Test
    fun `clear stops speaking`() {
        val queue = SpeechQueue()
        queue.enqueue("one")
        queue.clear()
        assertFalse(queue.isSpeaking)
    }
}
