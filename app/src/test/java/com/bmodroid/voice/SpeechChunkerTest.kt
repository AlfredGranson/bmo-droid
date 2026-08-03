package com.bmodroid.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechChunkerTest {

    @Test
    fun `a sentence split across two chunks emits once complete`() {
        val chunker = SpeechChunker()
        assertEquals(emptyList<String>(), chunker.feed("Hello, I am"))
        assertEquals(listOf("Hello, I am BMO."), chunker.feed(" BMO."))
    }

    @Test
    fun `two sentences in one chunk both come out`() {
        assertEquals(
            listOf("Hi there.", "How are you?"),
            SpeechChunker().feed("Hi there. How are you?"),
        )
    }

    @Test
    fun `markdown is stripped from the spoken copy`() {
        assertEquals(listOf("Hello world."), SpeechChunker().feed("**Hello** `world`."))
        assertEquals(listOf("Header here."), SpeechChunker().feed("## Header here."))
        // A markdown link within a single fragment reduces to its text.
        assertEquals(listOf("See the docs!"), SpeechChunker().feed("See [the docs](https://example/page)!"))
    }

    @Test
    fun `a leading list bullet is dropped`() {
        assertEquals(listOf("first item."), SpeechChunker().feed("- first item.\n"))
    }

    @Test
    fun `an emoji-only chunk produces nothing`() {
        assertEquals(emptyList<String>(), SpeechChunker().feed("😀🤖\n"))
    }

    @Test
    fun `a punctuation-only chunk is skipped`() {
        assertEquals(emptyList<String>(), SpeechChunker().feed("...\n"))
    }

    @Test
    fun `flush emits the trailing fragment exactly once`() {
        val chunker = SpeechChunker()
        assertEquals(emptyList<String>(), chunker.feed("no terminator here"))
        assertEquals(listOf("no terminator here"), chunker.flush())
        assertEquals(emptyList<String>(), chunker.flush())
    }
}
