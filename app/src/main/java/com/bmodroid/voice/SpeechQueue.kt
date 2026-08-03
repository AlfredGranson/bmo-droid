package com.bmodroid.voice

/**
 * The sentence queue behind the speaking worker (`agent.py`'s `_tts_worker`): sentences are
 * enqueued as they are chunked and handed out one at a time. [clear] drops everything for an
 * instant interruption, and [isSpeaking] tracks whether BMO is still talking — which gates the
 * speaking face and the bubble countdown.
 *
 * Pure, so interruption is testable without audio hardware.
 */
class SpeechQueue {

    private val items = ArrayDeque<String>()

    /** True from the first enqueue until the queue drains or is cleared. */
    var isSpeaking: Boolean = false
        private set

    val size: Int get() = items.size

    fun enqueue(sentence: String) {
        items.addLast(sentence)
        isSpeaking = true
    }

    /** The next sentence to speak, or null when the queue is empty (which ends speaking). */
    fun next(): String? {
        val item = items.removeFirstOrNull()
        if (item == null) isSpeaking = false
        return item
    }

    /** Interruption — drop everything still queued and stop speaking immediately. */
    fun clear() {
        items.clear()
        isSpeaking = false
    }
}
