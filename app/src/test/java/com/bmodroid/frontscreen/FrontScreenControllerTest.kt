package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class FrontScreenControllerTest {

    @Test
    fun `switch on and phone open shows the clock and keeps the panel awake`() {
        val plan = FrontScreenController.plan(true, InnerDisplayState.ON)

        assertEquals(FrontScreenPlan(showOverlay = true, wakeRequest = WakeRequest.ON), plan)
    }

    @Test
    fun `switching off while open powers the panel down again`() {
        val plan = FrontScreenController.plan(false, InnerDisplayState.ON)

        assertEquals(FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.SLEEP), plan)
    }

    @Test
    fun `folding hands the panel back without powering it down`() {
        val plan = FrontScreenController.plan(true, InnerDisplayState.OFF)

        // OFF, never SLEEP: when folded the cover panel is the primary screen, and
        // sleeping it would black out the display the user just turned towards them.
        assertEquals(FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.OFF), plan)
    }

    @Test
    fun `an unknown inner display state is treated like folded`() {
        val plan = FrontScreenController.plan(true, InnerDisplayState.UNKNOWN)

        assertEquals(FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.OFF), plan)
    }

    @Test
    fun `switched off and folded still leaves the panel alone`() {
        val plan = FrontScreenController.plan(false, InnerDisplayState.OFF)

        assertEquals(FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.OFF), plan)
    }

    @Test
    fun `the overlay is shown in exactly one combination`() {
        val showing = buildList {
            for (enabled in listOf(true, false)) {
                for (state in InnerDisplayState.entries) {
                    if (FrontScreenController.plan(enabled, state).showOverlay) {
                        add(enabled to state)
                    }
                }
            }
        }

        assertEquals(listOf(true to InnerDisplayState.ON), showing)
    }

    @Test
    fun `sleep is only ever requested while the phone is open`() {
        for (enabled in listOf(true, false)) {
            for (state in InnerDisplayState.entries) {
                val plan = FrontScreenController.plan(enabled, state)
                if (plan.wakeRequest == WakeRequest.SLEEP) {
                    assertEquals(
                        "sleep requested with innerDisplay=$state",
                        InnerDisplayState.ON,
                        state,
                    )
                }
            }
        }
    }

    @Test
    fun `powersPanelDown is set only for the switch-off-while-open plan`() {
        // This is the plan whose power-down must lead the overlay teardown.
        for (enabled in listOf(true, false)) {
            for (state in InnerDisplayState.entries) {
                val plan = FrontScreenController.plan(enabled, state)
                assertEquals(
                    "powersPanelDown mismatch for enabled=$enabled state=$state",
                    plan.wakeRequest == WakeRequest.SLEEP,
                    plan.powersPanelDown,
                )
            }
        }
    }

    @Test
    fun `switching off while open is the plan that powers the panel down`() {
        assertEquals(true, FrontScreenController.plan(false, InnerDisplayState.ON).powersPanelDown)
        assertEquals(false, FrontScreenController.plan(true, InnerDisplayState.ON).powersPanelDown)
        assertEquals(false, FrontScreenController.plan(true, InnerDisplayState.OFF).powersPanelDown)
    }

    @Test
    fun `the panel is never left awake without the overlay on it`() {
        for (enabled in listOf(true, false)) {
            for (state in InnerDisplayState.entries) {
                val plan = FrontScreenController.plan(enabled, state)
                if (plan.wakeRequest == WakeRequest.ON) {
                    assertEquals(
                        "panel kept awake with no overlay for enabled=$enabled state=$state",
                        true,
                        plan.showOverlay,
                    )
                }
            }
        }
    }
}
