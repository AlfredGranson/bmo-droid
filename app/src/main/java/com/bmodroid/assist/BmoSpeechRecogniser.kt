package com.bmodroid.assist

import android.content.Context
import android.content.Intent
import android.os.Bundle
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

    fun listen(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onNothing: () -> Unit,
        onError: (String) -> Unit,
    ) {
        cancel()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Speech recognition is unavailable on this device.")
            return
        }

        val recognizer = createRecognizer().also { this.recognizer = it }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) {
                firstResult(partialResults)?.let(onPartial)
            }

            override fun onResults(results: Bundle?) {
                val text = firstResult(results)
                if (text.isNullOrBlank()) onNothing() else onFinal(text)
            }

            override fun onError(error: Int) {
                // No speech — and transient recogniser hiccups — are a quiet "heard nothing", not a
                // failure worth an error bubble. Only genuine problems (network, permissions) show.
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
                    -> onNothing()
                    else -> onError(errorMessage(error))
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

    fun cancel() {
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
    }
}
