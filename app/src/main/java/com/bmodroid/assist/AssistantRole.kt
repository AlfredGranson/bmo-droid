package com.bmodroid.assist

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.util.Log

/**
 * Claims or releases the device's digital-assistant hook so a power-button long-press targets BMO
 * instead of Google.
 *
 * The `voice_interaction_service` secure setting is what the power gesture invokes; writing it (and
 * `assistant`) is enough to redirect the gesture, and the app can do it with `WRITE_SECURE_SETTINGS`
 * alone — no shell `cmd role` needed (verified on device: the gesture hit BMO with the role still on
 * Google). [release] restores whoever held it before, so turning the switch off returns the power
 * button to stock Gemini.
 */
object AssistantRole {

    private const val TAG = "BmoAssist"
    private const val KEY_ASSISTANT = "assistant"
    private const val KEY_VOICE_INTERACTION = "voice_interaction_service"

    /** Documented Google Assistant component to fall back to when we have no stored previous. */
    private const val GSA =
        "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService"

    private const val PREFS = "bmo_assistant_role"
    private const val KEY_PREVIOUS = "previous_assistant"

    fun isClaimed(context: Context): Boolean =
        current(context) == bmoComponent(context)

    /** Point the assistant hook at BMO. Returns false if the secure write was denied. */
    fun claim(context: Context): Boolean {
        val bmo = bmoComponent(context)
        val existing = current(context)
        return runCatching {
            // Remember who held it (unless it is already us) so we can hand it back later.
            if (existing != null && existing != bmo) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_PREVIOUS, existing).apply()
            }
            write(context, bmo)
        }.onFailure { Log.e(TAG, "claim assistant failed — is WRITE_SECURE_SETTINGS granted?", it) }
            .isSuccess
    }

    /** Hand the assistant hook back to whoever had it (Google), restoring the stock power button. */
    fun release(context: Context): Boolean {
        val previous = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PREVIOUS, null) ?: GSA
        return runCatching { write(context, previous) }
            .onFailure { Log.e(TAG, "release assistant failed", it) }
            .isSuccess
    }

    private fun write(context: Context, component: String) {
        val resolver = context.contentResolver
        Settings.Secure.putString(resolver, KEY_VOICE_INTERACTION, component)
        Settings.Secure.putString(resolver, KEY_ASSISTANT, component)
    }

    private fun current(context: Context): String? =
        Settings.Secure.getString(context.contentResolver, KEY_VOICE_INTERACTION)

    private fun bmoComponent(context: Context): String =
        ComponentName(context, BmoVoiceInteractionService::class.java).flattenToString()
}
