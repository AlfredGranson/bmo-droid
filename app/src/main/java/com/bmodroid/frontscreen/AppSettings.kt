package com.bmodroid.frontscreen

/**
 * All persisted user settings.
 *
 * The default values here are also the **post-boot defaults**: what each setting reads as
 * after a reboot, until the app is opened and re-applies the persisted values for the
 * current boot (see [SettingsResolver]). So a default doubles as "the value on a fresh
 * install" and "the value on a fresh boot before the app has run".
 *
 * Add a setting by adding a field with its default here and a matching line in
 * [SettingsStore.load] / [SettingsStore.save] — nothing else needs to change.
 */
data class AppSettings(
    /** Show the agent face on the cover display. Off until the app arms it this boot. */
    val frontScreenEnabled: Boolean = false,
    /** Placeholder — not wired to anything yet. On until the app arms it this boot. */
    val mainScreenEnabled: Boolean = true,
)

/**
 * Resolves which settings are in effect for the current boot.
 *
 * Persisted values only take hold once the app has run this boot ([armedThisBoot]);
 * before that, the post-boot defaults apply. This is what makes the front screen default
 * off and the main screen default on after a reboot, regardless of what was persisted,
 * until the app is opened.
 */
object SettingsResolver {
    fun effective(persisted: AppSettings, armedThisBoot: Boolean): AppSettings =
        if (armedThisBoot) persisted else AppSettings()
}
