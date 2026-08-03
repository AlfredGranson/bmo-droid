package com.bmodroid.assist

import android.content.Context
import android.os.Bundle
import android.service.voice.VoiceInteractionSession

/**
 * The session the system shows when BMO is invoked as the assistant. It is a **trigger, not a
 * UI**: [setUiEnabled] is turned off so nothing renders on the inner display, and [onShow] just
 * kicks the conversation and hides again. All visible output goes to BMO's face surface via
 * [AssistState].
 */
class BmoVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {

    override fun onCreate() {
        super.onCreate()
        setUiEnabled(false)
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        ConversationController.trigger(context)
        hide()
    }
}
