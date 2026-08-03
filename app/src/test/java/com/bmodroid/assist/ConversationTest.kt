package com.bmodroid.assist

import com.bmodroid.gemini.ChatRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationTest {

    private val ttl = 5 * 60 * 1000L // 5 minutes

    @Test
    fun `a new conversation is not active and starts with just the question`() {
        val c = Conversation(ttl)
        assertFalse(c.isActive(1_000L))
        assertEquals(listOf(ChatRole.User), c.startQuestion("hi", 1_000L).map { it.role })
        assertEquals(0, c.size) // not committed until the answer succeeds
    }

    @Test
    fun `a committed exchange makes the conversation active within the TTL`() {
        val c = Conversation(ttl)
        c.startQuestion("q1", 0L)
        c.commit("q1", "a1")
        assertEquals(2, c.size)
        assertTrue(c.isActive(ttl))          // exactly at the edge, still live
        assertFalse(c.isActive(ttl + 1))     // just past — expired
    }

    @Test
    fun `a follow-up within the window sends the history plus the new question`() {
        val c = Conversation(ttl)
        c.startQuestion("q1", 0L); c.commit("q1", "a1")
        val turns = c.startQuestion("q2", 60_000L)
        assertEquals(
            listOf(ChatRole.User, ChatRole.Model, ChatRole.User),
            turns.map { it.role },
        )
        assertEquals("q2", turns.last().text)
    }

    @Test
    fun `a question after the TTL drops the old history and starts fresh`() {
        val c = Conversation(ttl)
        c.startQuestion("q1", 0L); c.commit("q1", "a1")
        // Ask again well after the window — the old exchange is forgotten.
        val turns = c.startQuestion("q2", ttl + 1)
        assertEquals(listOf(ChatRole.User), turns.map { it.role })
        assertEquals(0, c.size)
    }

    @Test
    fun `the window resets on each question`() {
        val c = Conversation(ttl)
        c.startQuestion("q1", 0L); c.commit("q1", "a1")
        c.startQuestion("q2", 4 * 60 * 1000L); c.commit("q2", "a2") // within window, resets it
        // 4 minutes after q2 (8 total) — still active because the window reset at q2.
        assertTrue(c.isActive(4 * 60 * 1000L + ttl - 1))
    }

    @Test
    fun `clear forgets everything`() {
        val c = Conversation(ttl)
        c.startQuestion("q1", 0L); c.commit("q1", "a1")
        c.clear()
        assertEquals(0, c.size)
        assertFalse(c.isActive(1L))
    }
}
