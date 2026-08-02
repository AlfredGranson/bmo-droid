package com.bmodroid.frontscreen

import android.content.Context

/**
 * Durable, idiomatic persistence for [AppSettings], backed by SharedPreferences.
 *
 * The settings themselves survive reboots. Separately, [armedBootId] records which boot
 * the settings were last applied on — the accessibility service treats the feature as off
 * until this matches the current [BootId], so a reboot starts from a safe off state until
 * the app is opened and re-arms it.
 *
 * Shared between the app UI and the accessibility service, which run in the same process.
 */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        frontScreenEnabled = prefs.getBoolean(KEY_FRONT_SCREEN_ENABLED, false),
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putBoolean(KEY_FRONT_SCREEN_ENABLED, settings.frontScreenEnabled)
            .apply()
    }

    /** Convenience for updating one field without clobbering the rest. */
    fun update(transform: (AppSettings) -> AppSettings) = save(transform(load()))

    /** The boot on which the settings were last applied; empty until first armed. */
    var armedBootId: String
        get() = prefs.getString(KEY_ARMED_BOOT_ID, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_ARMED_BOOT_ID, value).apply() }

    private companion object {
        const val PREFS_NAME = "bmo_settings"
        const val KEY_FRONT_SCREEN_ENABLED = "front_screen_enabled"
        const val KEY_ARMED_BOOT_ID = "armed_boot_id"
    }
}
