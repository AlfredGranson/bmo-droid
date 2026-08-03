package com.bmodroid.assist

import android.service.voice.VoiceInteractionService

/**
 * Registers BMO as the device's digital assistant, so a long-press of the power button targets
 * BMO instead of Google's assistant. This class itself is just the registration point; the work
 * happens in [BmoVoiceInteractionSession].
 */
class BmoVoiceInteractionService : VoiceInteractionService()
