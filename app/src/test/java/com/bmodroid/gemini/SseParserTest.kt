package com.bmodroid.gemini

import org.junit.Assert.assertEquals
import org.junit.Test

class SseParserTest {

    private fun frame(text: String) =
        "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"$text\"}],\"role\":\"model\"}}]}"

    @Test
    fun `decodes text from consecutive data frames`() {
        val fixture = frame("Hello, ") + "\n\n" + frame("BMO!") + "\n\n"

        assertEquals(listOf("Hello, ", "BMO!"), SseParser().feed(fixture))
    }

    @Test
    fun `a frame split across two reads is buffered until complete`() {
        val parser = SseParser()
        val full = frame("split works") + "\n"
        val cut = 25 // mid-JSON, before the newline

        assertEquals(emptyList<String>(), parser.feed(full.substring(0, cut)))
        assertEquals(listOf("split works"), parser.feed(full.substring(cut)))
    }

    @Test
    fun `a malformed frame is skipped without killing the stream`() {
        val fixture = "data: {this is not valid json}\n\n" + frame("still here") + "\n\n"

        assertEquals(listOf("still here"), SseParser().feed(fixture))
    }

    @Test
    fun `frames without candidates are skipped`() {
        val fixture = "data: {\"usageMetadata\":{\"totalTokenCount\":5}}\n\n"

        assertEquals(emptyList<String>(), SseParser().feed(fixture))
    }

    @Test
    fun `blank lines and a DONE sentinel are ignored`() {
        assertEquals(emptyList<String>(), SseParser().feed("\n\ndata: [DONE]\n\n"))
    }

    @Test
    fun `multiple parts in one frame are concatenated`() {
        val fixture =
            "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"a\"},{\"text\":\"b\"}]}}]}\n"

        assertEquals(listOf("ab"), SseParser().feed(fixture))
    }

    @Test
    fun `end flushes a final line that has no trailing newline`() {
        val parser = SseParser()

        assertEquals(emptyList<String>(), parser.feed(frame("tail"))) // no newline yet
        assertEquals(listOf("tail"), parser.end())
    }

    @Test
    fun `CRLF framing is handled`() {
        assertEquals(listOf("crlf"), SseParser().feed(frame("crlf") + "\r\n"))
    }

    @Test
    fun `parses a verbatim frame captured from the live API`() {
        // Real gemini-flash-latest output: extra top-level fields, role/index, whitespace.
        val captured = "data: {\"candidates\": [{\"content\": {\"parts\": [{\"text\": " +
            "\"Yay, hello! I am BMO!\"}],\"role\": \"model\"},\"index\": 0}]," +
            "\"usageMetadata\": {\"totalTokenCount\": 319},\"modelVersion\": " +
            "\"gemini-3.6-flash\",\"responseId\": \"AiFwarPXO4iV1MkPk-ndgAE\"}\n\n"

        assertEquals(listOf("Yay, hello! I am BMO!"), SseParser().feed(captured))
    }
}
