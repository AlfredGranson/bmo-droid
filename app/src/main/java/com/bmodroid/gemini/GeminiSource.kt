package com.bmodroid.gemini

import kotlinx.coroutines.flow.Flow

/** Who said a turn in the conversation — maps to Gemini's `user` / `model` content roles. */
enum class ChatRole { User, Model }

/** One turn of the back-and-forth sent to Gemini for context. */
data class ChatTurn(val role: ChatRole, val text: String)

/**
 * A source of Gemini responses, streamed token-by-token.
 *
 * Takes the whole conversation ([turns], oldest first, ending with the newest user question) so
 * BMO can answer with context. Kept an interface so the HTTP-streaming backend ([GeminiClient]) can
 * later be joined by an alternative (e.g. scraping the Gemini app) without touching callers. The
 * returned [Flow] emits text chunks as they arrive and completes when the response is done; it
 * fails with [GeminiException] for a missing key, an HTTP error, or a network failure.
 */
interface GeminiSource {
    fun ask(turns: List<ChatTurn>): Flow<String>
}

/** A user-presentable failure from a [GeminiSource] — its message is safe to show in the bubble. */
class GeminiException(message: String, cause: Throwable? = null) : Exception(message, cause)
