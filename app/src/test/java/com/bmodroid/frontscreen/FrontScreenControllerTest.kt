package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class FrontScreenControllerTest {

    private fun plan(enabled: Boolean, inner: InnerDisplayState, faceOnMain: Boolean = false) =
        FrontScreenController.plan(enabled, inner, faceOnMain)

    @Test
    fun `switch on, open, and BMO not on the main animates on the cover`() {
        val plan = plan(true, InnerDisplayState.ON, faceOnMain = false)

        assertEquals(FrontScreenPlan(showOverlay = true, wakeRequest = WakeRequest.ON), plan)
    }

    @Test
    fun `BMO on the main powers the cover off (one screen at a time)`() {
        val plan = plan(true, InnerDisplayState.ON, faceOnMain = true)

        assertEquals(FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.SLEEP), plan)
    }

    @Test
    fun `switching off while open powers the panel down again`() {
        val plan = plan(false, InnerDisplayState.ON)

        assertEquals(FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.SLEEP), plan)
    }

    @Test
    fun `folding hands the panel back without powering it down`() {
        // OFF, never SLEEP: when folded the cover panel is the primary screen, and
        // sleeping it would black out the display the user just turned towards them.
        assertEquals(
            FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.OFF),
            plan(true, InnerDisplayState.OFF),
        )
    }

    @Test
    fun `an unknown inner display state is treated like folded`() {
        assertEquals(
            FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.OFF),
            plan(true, InnerDisplayState.UNKNOWN),
        )
    }

    @Test
    fun `the overlay is shown only when open, enabled, and BMO is not on the main`() {
        val showing = buildList {
            for (enabled in listOf(true, false)) {
                for (state in InnerDisplayState.entries) {
                    for (onMain in listOf(true, false)) {
                        if (plan(enabled, state, onMain).showOverlay) add(Triple(enabled, state, onMain))
                    }
                }
            }
        }

        assertEquals(listOf(Triple(true, InnerDisplayState.ON, false)), showing)
    }

    @Test
    fun `sleep is only ever requested while the phone is open`() {
        for (enabled in listOf(true, false)) {
            for (state in InnerDisplayState.entries) {
                for (onMain in listOf(true, false)) {
                    val p = plan(enabled, state, onMain)
                    if (p.wakeRequest == WakeRequest.SLEEP) {
                        assertEquals("sleep requested with innerDisplay=$state", InnerDisplayState.ON, state)
                    }
                }
            }
        }
    }

    @Test
    fun `the panel is never left awake without the overlay on it`() {
        for (enabled in listOf(true, false)) {
            for (state in InnerDisplayState.entries) {
                for (onMain in listOf(true, false)) {
                    val p = plan(enabled, state, onMain)
                    if (p.wakeRequest == WakeRequest.ON) {
                        assertEquals(
                            "panel awake with no overlay for enabled=$enabled state=$state onMain=$onMain",
                            true,
                            p.showOverlay,
                        )
                    }
                }
            }
        }
    }
}
