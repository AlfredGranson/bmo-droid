package com.bmodroid.voice

/**
 * BMO's voice. Callers hand it whole sentences and never see the TTS engine — leaving room for a
 * second backend later (the assist plan notes Gemini TTS as a possible swap) without touching the
 * controller.
 */
interface BmoVoice {

    /** Load the model ahead of time (call when the conversation starts listening) so it is hot. */
    fun prepare()

    /** Queue a cleaned sentence to speak. No-op when muted (silent mode / in a call). */
    fun speak(text: String)

    /** True while BMO is still talking or has sentences queued — gates the face and the countdown. */
    val isSpeaking: Boolean

    /** Interrupt now: stop the current audio and drop everything queued. */
    fun stop()

    /** Free the model and audio resources. */
    fun release()
}
