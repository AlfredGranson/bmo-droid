package com.bmodroid.assist

import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/** Hands back a [BmoVoiceInteractionSession] when the assistant is invoked. */
class BmoVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        BmoVoiceInteractionSession(this)
}
