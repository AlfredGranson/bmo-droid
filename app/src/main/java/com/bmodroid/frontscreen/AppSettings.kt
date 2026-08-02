package com.bmodroid.frontscreen

/**
 * All persisted user settings.
 *
 * Add a new setting by adding a field with a default here and a matching line in
 * [SettingsStore.load] / [SettingsStore.save] — nothing else needs to change.
 */
data class AppSettings(
    val frontScreenEnabled: Boolean = false,
)
