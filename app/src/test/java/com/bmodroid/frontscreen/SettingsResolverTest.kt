package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsResolverTest {

    @Test
    fun `persisted values apply once armed this boot`() {
        val persisted = AppSettings(frontScreenEnabled = true, mainScreenEnabled = false)

        assertEquals(persisted, SettingsResolver.effective(persisted, armedThisBoot = true))
    }

    @Test
    fun `before arming, the post-boot defaults apply regardless of what was persisted`() {
        val persisted = AppSettings(frontScreenEnabled = true, mainScreenEnabled = false)

        val effective = SettingsResolver.effective(persisted, armedThisBoot = false)

        // Front defaults off, main defaults on — the intended state right after a reboot.
        assertEquals(false, effective.frontScreenEnabled)
        assertEquals(true, effective.mainScreenEnabled)
        assertEquals(AppSettings(), effective)
    }

    @Test
    fun `the API key survives the post-boot reset even before arming`() {
        val persisted = AppSettings(frontScreenEnabled = true, geminiApiKey = "AIza-secret")

        val effective = SettingsResolver.effective(persisted, armedThisBoot = false)

        // Feature toggles fall back to defaults, but the key is user data and must persist.
        assertEquals(false, effective.frontScreenEnabled)
        assertEquals("AIza-secret", effective.geminiApiKey)
    }

    @Test
    fun `voice defaults on`() {
        assertEquals(true, AppSettings().voiceEnabled)
    }

    @Test
    fun `master gates the voice`() {
        assertEquals(false, AppSettings(masterEnabled = false, voiceEnabled = true).effectiveVoice)
        assertEquals(true, AppSettings(masterEnabled = true, voiceEnabled = true).effectiveVoice)
    }

    @Test
    fun `voice resets to its default after a reboot, unlike the API key`() {
        // Persisted off, but a reboot (not armed) returns it to the default on — it is a feature
        // toggle, not special-cased with a pass-through like the API key.
        val persisted = AppSettings(voiceEnabled = false, geminiApiKey = "AIza-key")
        val effective = SettingsResolver.effective(persisted, armedThisBoot = false)
        assertEquals(true, effective.voiceEnabled)
        assertEquals("AIza-key", effective.geminiApiKey)
    }

    @Test
    fun `the front screen defaults off and the main screen defaults on`() {
        assertEquals(false, AppSettings().frontScreenEnabled)
        assertEquals(true, AppSettings().mainScreenEnabled)
    }

    @Test
    fun `master defaults on`() {
        assertEquals(true, AppSettings().masterEnabled)
    }

    @Test
    fun `the assistant defaults off`() {
        assertEquals(false, AppSettings().assistEnabled)
    }

    @Test
    fun `master gates the assistant`() {
        assertEquals(false, AppSettings(masterEnabled = false, assistEnabled = true).effectiveAssist)
        assertEquals(true, AppSettings(masterEnabled = true, assistEnabled = true).effectiveAssist)
    }

    @Test
    fun `the assistant is off after a reboot until armed, even if persisted on`() {
        // It hijacks the power button, so a reboot must return to stock until the app is opened.
        val persisted = AppSettings(assistEnabled = true)
        assertEquals(false, SettingsResolver.effective(persisted, armedThisBoot = false).assistEnabled)
    }

    @Test
    fun `master off forces both features off however they are set`() {
        val settings = AppSettings(
            masterEnabled = false,
            frontScreenEnabled = true,
            mainScreenEnabled = true,
        )

        assertEquals(false, settings.effectiveFront)
        assertEquals(false, settings.effectiveMain)
    }

    @Test
    fun `master on lets each feature through per its own switch`() {
        val settings = AppSettings(
            masterEnabled = true,
            frontScreenEnabled = true,
            mainScreenEnabled = false,
        )

        assertEquals(true, settings.effectiveFront)
        assertEquals(false, settings.effectiveMain)
    }

    @Test
    fun `arming preserves a persisted value that matches the default`() {
        // main persisted on (its default) with front toggled off — arming must keep both.
        val persisted = AppSettings(frontScreenEnabled = false, mainScreenEnabled = true)

        assertEquals(persisted, SettingsResolver.effective(persisted, armedThisBoot = true))
    }
}
