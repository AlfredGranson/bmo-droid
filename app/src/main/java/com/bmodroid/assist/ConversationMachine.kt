package com.bmodroid.assist

/**
 * The conversation's state, driven by the power-button assistant flow. Pure — no Android types —
 * so it unit-tests on the host JVM like [com.bmodroid.frontscreen.FacePlaylist].
 */
sealed interface ConversationState {
    data object Idle : ConversationState
    data object Listening : ConversationState
    data object Thinking : ConversationState
    data class Speaking(val text: String, val complete: Boolean) : ConversationState
    data class Failed(val message: String) : ConversationState
}

/** Everything that can move the conversation forward. */
sealed interface ConversationEvent {
    /** The power gesture fired. Resets to listening from wherever we were — one conversation only. */
    data object Triggered : ConversationEvent
    data class HeardFinal(val text: String) : ConversationEvent
    data object HeardNothing : ConversationEvent
    data class Token(val chunk: String) : ConversationEvent
    data object StreamComplete : ConversationEvent
    data class StreamFailed(val reason: String) : ConversationEvent
    data object BubbleClosed : ConversationEvent
    data object TimerExpired : ConversationEvent
}

/** Pure reducer for [ConversationState]. Total: every event is defined from every state. */
object ConversationMachine {

    fun reduce(state: ConversationState, event: ConversationEvent): ConversationState =
        when (event) {
            // A new question always replaces whatever is on screen.
            ConversationEvent.Triggered -> ConversationState.Listening
            ConversationEvent.HeardNothing -> ConversationState.Idle
            is ConversationEvent.HeardFinal -> ConversationState.Thinking
            is ConversationEvent.Token -> when (state) {
                // Accumulate onto the current answer; the first token flips Thinking → Speaking.
                is ConversationState.Speaking -> state.copy(text = state.text + event.chunk)
                else -> ConversationState.Speaking(event.chunk, complete = false)
            }
            ConversationEvent.StreamComplete -> when (state) {
                is ConversationState.Speaking -> state.copy(complete = true)
                else -> state
            }
            is ConversationEvent.StreamFailed -> ConversationState.Failed(event.reason)
            ConversationEvent.BubbleClosed -> ConversationState.Idle
            ConversationEvent.TimerExpired -> ConversationState.Idle
        }
}
