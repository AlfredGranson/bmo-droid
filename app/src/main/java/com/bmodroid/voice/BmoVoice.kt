package com.bmodroid.voice

/**
 * BMO's voice. Callers hand it whole sentences and never see the TTS engine — leaving room for a
 * second backend later (the assist plan notes Gemini TTS as a possible swap) without touching the
 * controller.
 */
interface BmoVoice {

    /** Load the model ahead of time (call when the conversation starts listening) so it is hot. */
    fun prepare()

    /**
     * Start keeping the audio pipeline warm (a silence trickle) for an imminent conversation, so the
     * first spoken line — and the short ack right after the microphone — isn't lost to cold-start
     * warm-up. Call when a conversation begins (trigger/reply). Auto-stops after a spell of silence.
     */
    fun warmUp()

    /**
     * Queue a cleaned sentence to speak. Returns a monotonic **utterance id** (or -1 when nothing
     * was queued — muted / in a call). Callers keep the id to match [playback] back to this line,
     * which stays valid even if the audio worker restarts between utterances. No-op when muted.
     */
    fun speak(text: String): Int

    /** True while BMO is still talking or has sentences queued — gates the countdown. */
    val isSpeaking: Boolean

    /**
     * A snapshot of the utterance **actually coming out of the speaker right now**, from the audio
     * device's real playback head ([AudioTrack.getTimestamp], with a wall-clock fallback during
     * warm-up) — so text and the mouth track true playback progress, latency included, rather than a
     * timer. [VoicePlayback.seq] is -1 when nothing is playing.
     */
    val playback: VoicePlayback

    /** Interrupt now: stop the current audio and drop everything queued. */
    fun stop()

    /** Free the model and audio resources. */
    fun release()
}

/**
 * Where BMO's voice is, tracked by wall-clock from the moment the worker starts each utterance.
 *
 * Time-based rather than reading `AudioTrack.getPlaybackHeadPosition()` because that head proved to
 * intermittently stay stuck at 0 (which would hang the reveal). The estimate is exact for the
 * audio's real length and can never stall, so text and face stay in step and the pipeline can't
 * deadlock.
 *
 * @property seq monotonic id (from [BmoVoice.speak]) of the utterance playing now, or -1 if idle.
 * @property elapsedMillis how long it has been playing.
 * @property durationMillis its total length. `elapsedMillis >= durationMillis` means it has finished.
 */
data class VoicePlayback(val seq: Int, val elapsedMillis: Long, val durationMillis: Long) {
    companion object {
        val NONE = VoicePlayback(seq = -1, elapsedMillis = 0L, durationMillis = 0L)
    }
}
