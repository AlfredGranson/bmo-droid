package com.bmodroid.gemini

import kotlinx.coroutines.flow.Flow

/**
 * A source of Gemini responses, streamed token-by-token.
 *
 * Kept an interface so the HTTP-streaming backend ([GeminiClient]) can later be joined by an
 * alternative (e.g. scraping the Gemini app) without touching callers. The returned [Flow]
 * emits text chunks as they arrive and completes when the response is done; it fails with
 * [GeminiException] for a missing key, an HTTP error, or a network failure.
 */
interface GeminiSource {
    fun ask(prompt: String): Flow<String>
}

/** A user-presentable failure from a [GeminiSource] — its message is safe to show in the bubble. */
class GeminiException(message: String, cause: Throwable? = null) : Exception(message, cause)
