package com.bmodroid.gemini

import org.json.JSONException
import org.json.JSONObject

/**
 * Incremental parser for Gemini's `streamGenerateContent?alt=sse` response.
 *
 * The response is Server-Sent Events: one `data: {json}` line per event, separated by blank
 * lines. Bytes arrive in arbitrary chunks, so a single line can be split across reads — [feed]
 * buffers partial lines and only decodes complete ones. Each decoded event yields the text of
 * `candidates[0].content.parts[*].text`; frames without that shape (keep-alives, the trailing
 * usage-metadata frame, malformed JSON) are skipped rather than throwing.
 *
 * Pure and Android-free so it unit-tests on the host JVM.
 */
class SseParser {

    private val buffer = StringBuilder()

    /** Feed a chunk of the response; returns the text of any events that completed in it. */
    fun feed(chunk: String): List<String> {
        buffer.append(chunk)
        val out = mutableListOf<String>()
        while (true) {
            val newline = buffer.indexOf("\n")
            if (newline < 0) break
            val line = buffer.substring(0, newline)
            buffer.delete(0, newline + 1)
            textFromLine(line)?.let(out::add)
        }
        return out
    }

    /** Flush any final line left without a trailing newline when the stream ends. */
    fun end(): List<String> {
        if (buffer.isEmpty()) return emptyList()
        val line = buffer.toString()
        buffer.setLength(0)
        return textFromLine(line)?.let(::listOf) ?: emptyList()
    }

    private fun textFromLine(rawLine: String): String? {
        val line = rawLine.trim() // also drops a trailing '\r' from CRLF framing
        if (!line.startsWith(DATA_PREFIX)) return null
        val payload = line.substring(DATA_PREFIX.length).trim()
        if (payload.isEmpty() || payload == DONE) return null
        return textFromPayload(payload)
    }

    companion object {
        private const val DATA_PREFIX = "data:"
        private const val DONE = "[DONE]"

        /** Extract concatenated part text from one event's JSON payload, or null if it has none. */
        fun textFromPayload(payload: String): String? = try {
            val candidates = JSONObject(payload).optJSONArray("candidates")
            val content = candidates?.optJSONObject(0)?.optJSONObject("content")
            val parts = content?.optJSONArray("parts")
            if (parts == null || parts.length() == 0) {
                null
            } else {
                val text = buildString {
                    for (i in 0 until parts.length()) {
                        append(parts.optJSONObject(i)?.optString("text").orEmpty())
                    }
                }
                text.ifEmpty { null }
            }
        } catch (_: JSONException) {
            null // malformed frame — skip it, don't kill the stream
        }
    }
}
