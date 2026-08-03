package com.bmodroid.frontscreen

/**
 * All persisted user settings.
 *
 * The default values here are also the **post-boot defaults**: what each setting reads as
 * after a reboot, until the app is opened and re-applies the persisted values for the
 * current boot (see [SettingsResolver]).
 *
 * Add a setting by adding a field with its default here and a matching line in
 * [SettingsStore.load] / [SettingsStore.save] — nothing else needs to change.
 */
data class AppSettings(
    /**
     * Master switch. When off, every feature is disabled regardless of the individual
     * switches — the cover panel sleeps and the wallpaper clears — so the app has no
     * effect and draws no extra battery. On by default.
     */
    val masterEnabled: Boolean = true,
    /** Show the agent face on the cover display. Off until the app arms it this boot. */
    val frontScreenEnabled: Boolean = false,
    /** Show the BMO wallpaper on the main display. On until the app arms it this boot. */
    val mainScreenEnabled: Boolean = true,
) {
    /** Front screen as it actually applies, after the master gate. */
    val effectiveFront: Boolean get() = masterEnabled && frontScreenEnabled

    /** Main screen as it actually applies, after the master gate. */
    val effectiveMain: Boolean get() = masterEnabled && mainScreenEnabled
}

/**
 * Resolves which settings are in effect for the current boot.
 *
 * Persisted values only take hold once the app has run this boot ([armedThisBoot]);
 * before that, the post-boot defaults apply.
 */
object SettingsResolver {
    fun effective(persisted: AppSettings, armedThisBoot: Boolean): AppSettings =
        if (armedThisBoot) persisted else AppSettings()
}
