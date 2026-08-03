package com.bmodroid.voice

/**
 * Splits a streamed answer into speakable sentences as tokens arrive — the port of `agent.py`'s
 * `chat_and_respond` / `speak` streaming split, so BMO can start talking before the whole reply
 * has landed.
 *
 * A sentence is emitted when a terminator (`.!?` or newline) arrives. Each is cleaned for speech:
 * markdown is stripped (Gemini emits it; Piper would read `**` and backticks as noise) and only
 * word characters, whitespace and basic punctuation survive. Sentences with no letters or digits
 * are dropped. Pure — no Android types — so it unit-tests on the host JVM.
 */
class SpeechChunker {

    private val buffer = StringBuilder()

    /** Feed a streamed chunk; returns any complete, speakable sentences it completed. */
    fun feed(chunk: String): List<String> {
        buffer.append(chunk)
        return drain(includeTail = false)
    }

    /** At stream end, emit any trailing fragment that never got a terminator. */
    fun flush(): List<String> = drain(includeTail = true)

    private fun drain(includeTail: Boolean): List<String> {
        val out = mutableListOf<String>()
        while (true) {
            val end = firstTerminator()
            if (end < 0) break
            emit(buffer.substring(0, end + 1), out)
            buffer.delete(0, end + 1)
        }
        if (includeTail && buffer.isNotBlank()) {
            emit(buffer.toString(), out)
            buffer.setLength(0)
        }
        return out
    }

    private fun firstTerminator(): Int {
        for (i in buffer.indices) if (buffer[i] in TERMINATORS) return i
        return -1
    }

    private fun emit(raw: String, out: MutableList<String>) {
        val cleaned = clean(raw)
        if (cleaned.any { it.isLetterOrDigit() }) out.add(cleaned)
    }

    private companion object {
        val TERMINATORS = charArrayOf('.', '!', '?', '\n')

        private val LINK = Regex("""\[([^]]*)]\([^)]*\)""")   // [text](url) -> text
        private val LEADING_BULLET = Regex("""^\s*[-*+]\s+""") // "- item" / "* item"
        private val DISALLOWED = Regex("""[^\w\s,.!?:-]""")    // matches agent.py's clean

        fun clean(raw: String): String {
            var s = LINK.replace(raw) { it.groupValues[1] }
            s = LEADING_BULLET.replace(s, "")
            s = DISALLOWED.replace(s, "")
            return s.trim()
        }
    }
}
