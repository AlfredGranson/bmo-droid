package com.bmodroid.assist

import com.bmodroid.gemini.ChatRole
import com.bmodroid.gemini.ChatTurn

/**
 * The live back-and-forth with BMO, kept so follow-up questions have context.
 *
 * A conversation stays alive until [ttlMillis] after the last question; a question asked after that
 * drops the old history and starts fresh (freeing the memory). The TTL resets on every question.
 * Only completed exchanges are remembered — [startQuestion] returns the turns to send but does not
 * commit the question, so a failed answer leaves nothing dangling; [commit] records the pair once
 * it succeeds. Pure and clock-injected, so it unit-tests without real time.
 */
class Conversation(private val ttlMillis: Long) {

    private val turns = mutableListOf<ChatTurn>()
    private var lastQuestionMillis = 0L

    /** Number of committed turns (each exchange is two: a user turn and a model turn). */
    val size: Int get() = turns.size

    /** Whether a conversation is still live — it has history and is within the TTL of its last question. */
    fun isActive(nowMillis: Long): Boolean =
        turns.isNotEmpty() && nowMillis - lastQuestionMillis <= ttlMillis

    /**
     * Begin a question. Expires and clears the previous conversation if it is older than the TTL,
     * resets the window, and returns the turns to send to the LLM: the kept history plus this
     * question (which is not committed yet — [commit] does that on success).
     */
    fun startQuestion(question: String, nowMillis: Long): List<ChatTurn> {
        if (turns.isNotEmpty() && nowMillis - lastQuestionMillis > ttlMillis) turns.clear()
        lastQuestionMillis = nowMillis
        return turns + ChatTurn(ChatRole.User, question)
    }

    /** Record a completed exchange so it is remembered for the next question. */
    fun commit(question: String, answer: String) {
        turns.add(ChatTurn(ChatRole.User, question))
        turns.add(ChatTurn(ChatRole.Model, answer))
    }

    /** Forget everything — e.g. when the assistant is turned off. */
    fun clear() {
        turns.clear()
        lastQuestionMillis = 0L
    }
}
