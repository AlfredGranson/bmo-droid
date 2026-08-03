package com.bmodroid.assist

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Required stub. A `<voice-interaction-service>` must name a [RecognitionService] in the same
 * APK, but BMO never routes to it — it uses the system recogniser directly via
 * [com.bmodroid.assist.BmoSpeechRecogniser]. So every call here immediately errors.
 */
class BmoRecognitionService : RecognitionService() {

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) = Unit

    override fun onStopListening(listener: Callback?) = Unit
}
