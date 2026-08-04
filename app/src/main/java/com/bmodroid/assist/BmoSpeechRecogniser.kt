package com.bmodroid.assist

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Thin wrapper over the system [SpeechRecognizer]. Prefers the on-device recogniser (no network)
 * and falls back to the default. Must be created and driven on the main thread, which the
 * controller guarantees.
 *
 * Requires `RECORD_AUDIO`, granted before the power gesture fires — no Activity is foreground at
 * that moment, so an ungranted mic makes the whole flow fail silently.
 */
class BmoSpeechRecogniser(private val context: Context) {

    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())

    fun listen(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onNothing: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Speech recognition is unavailable on this device.")
            return
        }
        start(attempt = 0, onPartial, onFinal, onNothing, onError)
    }

    /** Start (or retry) a recognition. Recreating the recogniser back-to-back can bounce with a
     *  BUSY/CLIENT error before it ever listens; those are retried after a beat rather than treated
     *  as "heard nothing", which would leave BMO looking frozen on a quick follow-up. */
    private fun start(
        attempt: Int,
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onNothing: () -> Unit,
        onError: (String) -> Unit,
    ) {
        cancel()
        val recognizer = createRecognizer().also { this.recognizer = it }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) {
                firstResult(partialResults)?.let(onPartial)
            }

            override fun onResults(results: Bundle?) {
                val text = firstResult(results)
                // Tear the recogniser (and its open mic / AudioRecord) down *first*, then deliver the
                // result — so BMO builds/uses its playback track only once the mic is actually gone.
                // A track written to while the mic is still switching off comes up silent for its
                // first line, which muted the thinking-ack. Chaining here (rather than the old
                // fire-and-forget release) guarantees that ordering deterministically.
                releaseThen { if (text.isNullOrBlank()) onNothing() else onFinal(text) }
            }

            override fun onError(error: Int) {
                when {
                    // Transient churn from recreating the recogniser too fast — retry, don't give up.
                    error in TRANSIENT_ERRORS && attempt < MAX_ATTEMPTS ->
                        handler.postDelayed(
                            { start(attempt + 1, onPartial, onFinal, onNothing, onError) },
                            RETRY_DELAY_MS,
                        )
                    // The user simply didn't speak (or a hiccup we've stopped retrying) — quiet reset.
                    error in QUIET_ERRORS -> releaseThen { onNothing() }
                    else -> releaseThen { onError(errorMessage(error)) }
                }
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        recognizer.startListening(recognizerIntent())
    }

    /**
     * Free the microphone, then run [next] once teardown has actually happened — the "speak only
     * after the mic is gone" promise. Destroying a recogniser from inside its own callback isn't
     * allowed, so the destroy is posted; [next] is posted behind it so it lands on a later loop,
     * after the destroy (and the mic's unwind it kicks off) rather than racing ahead of it.
     */
    private fun releaseThen(next: () -> Unit) {
        val r = recognizer
        recognizer = null
        handler.post {
            runCatching { r?.destroy() }
            handler.post(next)
        }
    }

    fun cancel() {
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
    }

    private fun createRecognizer(): SpeechRecognizer =
        if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            Log.i(TAG, "using on-device recogniser")
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            Log.i(TAG, "using default recogniser")
            SpeechRecognizer.createSpeechRecognizer(context)
        }

    private fun recognizerIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }

    private fun firstResult(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private fun errorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is not granted."
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        -> "Network error while listening."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The recogniser is busy."
        else -> "Couldn't hear you (error $error)."
    }

    private companion object {
        const val TAG = "BmoAssist"
        const val MAX_ATTEMPTS = 3
        const val RETRY_DELAY_MS = 300L

        /** Errors that mean "the recogniser wasn't ready" — worth a quick retry. */
        val TRANSIENT_ERRORS = setOf(
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
        )

        /** Errors that just mean nothing was heard — reset quietly, no error bubble. */
        val QUIET_ERRORS = setOf(
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
        )
    }
}
