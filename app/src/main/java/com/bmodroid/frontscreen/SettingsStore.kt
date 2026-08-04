package com.bmodroid.frontscreen

import android.content.Context

/**
 * Durable, idiomatic persistence for [AppSettings], backed by SharedPreferences.
 *
 * The settings survive reboots. Separately, [armedBootId] records which boot they were
 * last applied on; [effective] returns the post-boot defaults until that matches the
 * current [BootId], so a reboot starts from the default state until the app is opened and
 * re-arms it.
 *
 * Shared between the app UI and the accessibility service, which run in the same process.
 */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val defaults = AppSettings()

    fun load(): AppSettings = AppSettings(
        masterEnabled = prefs.getBoolean(KEY_MASTER, defaults.masterEnabled),
        frontScreenEnabled = prefs.getBoolean(KEY_FRONT_SCREEN, defaults.frontScreenEnabled),
        mainScreenEnabled = prefs.getBoolean(KEY_MAIN_SCREEN, defaults.mainScreenEnabled),
        assistEnabled = prefs.getBoolean(KEY_ASSIST, defaults.assistEnabled),
        voiceEnabled = prefs.getBoolean(KEY_VOICE, defaults.voiceEnabled),
        geminiApiKey = prefs.getString(KEY_GEMINI_API_KEY, defaults.geminiApiKey).orEmpty(),
        geminiMockEnabled = prefs.getBoolean(KEY_GEMINI_MOCK, defaults.geminiMockEnabled),
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putBoolean(KEY_MASTER, settings.masterEnabled)
            .putBoolean(KEY_FRONT_SCREEN, settings.frontScreenEnabled)
            .putBoolean(KEY_MAIN_SCREEN, settings.mainScreenEnabled)
            .putBoolean(KEY_ASSIST, settings.assistEnabled)
            .putBoolean(KEY_VOICE, settings.voiceEnabled)
            .putString(KEY_GEMINI_API_KEY, settings.geminiApiKey)
            .putBoolean(KEY_GEMINI_MOCK, settings.geminiMockEnabled)
            .apply()
    }

    /** Update one field without clobbering the rest. */
    fun update(transform: (AppSettings) -> AppSettings) = save(transform(load()))

    /** The boot on which the settings were last applied; empty until first armed. */
    var armedBootId: String
        get() = prefs.getString(KEY_ARMED_BOOT_ID, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_ARMED_BOOT_ID, value).apply() }

    fun isArmedThisBoot(): Boolean {
        val boot = BootId.current()
        return boot.isNotEmpty() && armedBootId == boot
    }

    /** Settings in effect for the current boot: persisted once armed, defaults until then. */
    fun effective(): AppSettings = SettingsResolver.effective(load(), isArmedThisBoot())

    private companion object {
        const val PREFS_NAME = "bmo_settings"
        const val KEY_MASTER = "master_enabled"
        const val KEY_FRONT_SCREEN = "front_screen_enabled"
        const val KEY_MAIN_SCREEN = "main_screen_enabled"
        const val KEY_ASSIST = "assist_enabled"
        const val KEY_VOICE = "voice_enabled"
        const val KEY_GEMINI_API_KEY = "gemini_api_key"
        const val KEY_GEMINI_MOCK = "gemini_mock_enabled"
        const val KEY_ARMED_BOOT_ID = "armed_boot_id"
    }
}
