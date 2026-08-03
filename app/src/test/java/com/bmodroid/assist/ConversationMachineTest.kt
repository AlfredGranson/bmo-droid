package com.bmodroid.assist

import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationMachineTest {

    private fun reduce(state: ConversationState, event: ConversationEvent) =
        ConversationMachine.reduce(state, event)

    @Test
    fun `triggering from any state resets to listening`() {
        val states = listOf(
            ConversationState.Idle,
            ConversationState.Listening,
            ConversationState.Thinking,
            ConversationState.Speaking("half an answer", complete = false),
            ConversationState.Failed("boom"),
        )
        states.forEach { state ->
            assertEquals(ConversationState.Listening, reduce(state, ConversationEvent.Triggered))
        }
    }

    @Test
    fun `hearing nothing returns to idle`() {
        assertEquals(
            ConversationState.Idle,
            reduce(ConversationState.Listening, ConversationEvent.HeardNothing),
        )
    }

    @Test
    fun `a final transcript moves to thinking`() {
        assertEquals(
            ConversationState.Thinking,
            reduce(ConversationState.Listening, ConversationEvent.HeardFinal("what time is it")),
        )
    }

    @Test
    fun `the first token flips thinking to speaking`() {
        assertEquals(
            ConversationState.Speaking("Hi", complete = false),
            reduce(ConversationState.Thinking, ConversationEvent.Token("Hi")),
        )
    }

    @Test
    fun `subsequent tokens accumulate onto the answer`() {
        val afterFirst = reduce(ConversationState.Thinking, ConversationEvent.Token("Hi"))
        val afterSecond = reduce(afterFirst, ConversationEvent.Token(" there"))
        assertEquals(ConversationState.Speaking("Hi there", complete = false), afterSecond)
    }

    @Test
    fun `stream complete marks the current answer complete without losing text`() {
        val speaking = ConversationState.Speaking("All done", complete = false)
        assertEquals(
            ConversationState.Speaking("All done", complete = true),
            reduce(speaking, ConversationEvent.StreamComplete),
        )
    }

    @Test
    fun `a stream failure shows the error`() {
        assertEquals(
            ConversationState.Failed("no network"),
            reduce(ConversationState.Thinking, ConversationEvent.StreamFailed("no network")),
        )
    }

    @Test
    fun `closing the bubble or the timer expiring returns to idle`() {
        val speaking = ConversationState.Speaking("done", complete = true)
        assertEquals(ConversationState.Idle, reduce(speaking, ConversationEvent.BubbleClosed))
        assertEquals(ConversationState.Idle, reduce(speaking, ConversationEvent.TimerExpired))
    }

    @Test
    fun `re-triggering mid-answer replaces it with a fresh listen`() {
        val speaking = ConversationState.Speaking("partial", complete = false)
        assertEquals(ConversationState.Listening, reduce(speaking, ConversationEvent.Triggered))
    }
}
