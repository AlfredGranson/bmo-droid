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
    fun `the front screen defaults off and the main screen defaults on`() {
        assertEquals(false, AppSettings().frontScreenEnabled)
        assertEquals(true, AppSettings().mainScreenEnabled)
    }

    @Test
    fun `master defaults on`() {
        assertEquals(true, AppSettings().masterEnabled)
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
