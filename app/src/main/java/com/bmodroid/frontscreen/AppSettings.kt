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
    /**
     * Answer the power-button long-press with BMO (Gemini) instead of Google. Off by default and
     * until the app arms it this boot — so a reboot always returns the power button to stock until
     * the app is opened (it hijacks a system gesture).
     */
    val assistEnabled: Boolean = false,
    /**
     * Speak BMO's answers aloud in his Piper voice. Defaults **on** — unlike [frontScreenEnabled],
     * `true` is safe as a post-boot default because voice can only make noise during an assistant
     * response, and [assistEnabled] is itself off after a reboot until the app re-arms it. There is
     * no path to surprise audio from a freshly booted phone.
     */
    val voiceEnabled: Boolean = true,
    /**
     * Gemini API key for the assistant feature, pasted in on the settings screen. User data,
     * not a feature toggle: it is preserved across the post-boot reset (see [SettingsResolver])
     * and never logged or written to a world-readable file.
     */
    val geminiApiKey: String = "",
    /**
     * Testing toggle: when on, the assistant skips Gemini entirely and returns a canned
     * "Gemini Mock Response" so the whole flow can be exercised without spending API tokens or
     * hitting the rate limit. Off by default.
     */
    val geminiMockEnabled: Boolean = false,
) {
    /** Front screen as it actually applies, after the master gate. */
    val effectiveFront: Boolean get() = masterEnabled && frontScreenEnabled

    /** Main screen as it actually applies, after the master gate. */
    val effectiveMain: Boolean get() = masterEnabled && mainScreenEnabled

    /** The assistant takeover as it actually applies, after the master gate. */
    val effectiveAssist: Boolean get() = masterEnabled && assistEnabled

    /** Speaking answers aloud, after the master gate (in practice also gated by the assist flow). */
    val effectiveVoice: Boolean get() = masterEnabled && voiceEnabled
}

/**
 * Resolves which settings are in effect for the current boot.
 *
 * Persisted values only take hold once the app has run this boot ([armedThisBoot]);
 * before that, the post-boot defaults apply.
 */
object SettingsResolver {
    fun effective(persisted: AppSettings, armedThisBoot: Boolean): AppSettings =
        if (armedThisBoot) {
            persisted
        } else {
            // Post-boot defaults for the feature toggles, but the API key is user data — it must
            // survive a reboot, not blank out until the app is re-armed.
            AppSettings(geminiApiKey = persisted.geminiApiKey)
        }
}
