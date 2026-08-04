package com.bmodroid.gemini

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Streams Gemini responses over plain [HttpURLConnection] — no third-party HTTP or Google SDK,
 * to keep the app's dependency list as light as the rest of the repo. `INTERNET` is already in
 * the manifest and `org.json` is on the platform.
 *
 * The API key is read lazily per call via [apiKeyProvider] (from settings), so a freshly pasted
 * key is picked up without reconstructing anything, and it is never logged.
 */
class GeminiClient(
    private val apiKeyProvider: () -> String,
    private val model: String = DEFAULT_MODEL,
) : GeminiSource {

    override fun ask(turns: List<ChatTurn>): Flow<String> = flow {
        val key = apiKeyProvider().trim()
        if (key.isEmpty()) {
            throw GeminiException("No Gemini API key set — add one in BMO's settings.")
        }

        val connection = (URL(endpoint()).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", key)
        }

        try {
            connection.outputStream.use { it.write(requestBody(turns).toByteArray()) }

            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                val body = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw GeminiException(friendlyError(status, body))
            }

            val parser = SseParser()
            connection.inputStream.bufferedReader().use { reader ->
                val chunk = CharArray(READ_CHUNK_CHARS)
                while (true) {
                    val read = reader.read(chunk)
                    if (read < 0) break
                    for (text in parser.feed(String(chunk, 0, read))) emit(text)
                }
                for (text in parser.end()) emit(text)
            }
        } catch (e: GeminiException) {
            throw e
        } catch (e: IOException) {
            throw GeminiException("Couldn't reach Gemini — check the network.", e)
        } finally {
            connection.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    private fun endpoint(): String =
        "https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse"

    private fun requestBody(turns: List<ChatTurn>): String {
        val contents = JSONArray()
        for (turn in turns) {
            contents.put(
                JSONObject()
                    .put("role", if (turn.role == ChatRole.User) "user" else "model")
                    .put("parts", JSONArray().put(JSONObject().put("text", turn.text))),
            )
        }
        val systemInstruction = JSONObject()
            .put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT)))
        return JSONObject()
            .put("contents", contents)
            .put("systemInstruction", systemInstruction)
            .toString()
    }

    /** Map an HTTP failure to a short line safe to show in BMO's bubble (no key, no raw dump). */
    private fun friendlyError(status: Int, body: String): String {
        val apiMessage = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrNull().orEmpty()
        return when (status) {
            400, 403 -> "Gemini rejected the request — check the API key. " + apiMessage
            429 -> "Gemini is rate-limiting — try again in a moment."
            in 500..599 -> "Gemini had a server error — try again."
            else -> "Gemini error $status. " + apiMessage
        }.trim()
    }

    companion object {
        // flash-lite: non-thinking, fast, and the most generous free daily quota. `gemini-flash-latest`
        // resolves to a *thinking* flash model whose free tier is only ~20 requests/DAY, which is easy
        // to exhaust in a few conversations (per-day cap, not per-minute).
        const val DEFAULT_MODEL = "gemini-flash-lite-latest"

        // BMO's voice, ported from be-more-agent's BASE_SYSTEM_PROMPT, with a hard brevity rule:
        // the bubble is a small panel on a ~4" cover display, so unbounded answers are unreadable.
        private const val SYSTEM_PROMPT =
            "You are BMO, a cute, curious, and helpful little robot from Adventure Time. " +
                "You are warm, playful, and earnest. Reply in at most two short sentences. " +
                "Three sentences are allowed if there is a need to compress a large amount of data, but should generally be avoided. " +
                "You may refer to yourself, but do not mention or reference other Adventure Time characters " +
                "(such as Finn, Jake, or Princess Bubblegum) unless the user is specifically asking about them."

        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val READ_CHUNK_CHARS = 1024
    }
}
