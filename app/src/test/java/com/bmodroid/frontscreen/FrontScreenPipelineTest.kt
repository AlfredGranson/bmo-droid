package com.bmodroid.frontscreen

import android.view.Display
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Covers the whole path the two processes share: the persisted switch, the inner-display
 * reading, the resulting overlay visibility, and the boot-scoped wake request the shell
 * server parses back.
 *
 * The pieces have their own tests; this pins the composition, which is where the cover
 * panel previously stayed lit over Motorola's own UI while folded.
 */
class FrontScreenPipelineTest {

    private val boot = "boot-test"

    /** Mirrors what the accessibility service computes and writes, and what the server reads. */
    private fun run(enabled: Boolean, displayState: Int): Pair<Boolean, WakeRequest> {
        val plan = FrontScreenController.plan(
            enabled = enabled,
            innerDisplay = InnerDisplayStates.fromDisplayState(displayState),
            faceOnMain = false,
        )
        // Round-trip the request through the boot-scoped file format the server reads.
        val serverSees = WakeSignal.parse(WakeSignal.serialize(boot, plan.wakeRequest), boot)
        return plan.showOverlay to serverSees
    }

    @Test
    fun `switch on and phone open shows the face and keeps the panel awake`() {
        assertEquals(true to WakeRequest.ON, run(enabled = true, Display.STATE_ON))
    }

    @Test
    fun `switching off while open hides the face and powers the panel down`() {
        assertEquals(false to WakeRequest.SLEEP, run(enabled = false, Display.STATE_ON))
    }

    @Test
    fun `folding hides the face and leaves the panel to the system`() {
        assertEquals(false to WakeRequest.OFF, run(enabled = true, Display.STATE_OFF))
        assertEquals(false to WakeRequest.OFF, run(enabled = false, Display.STATE_OFF))
    }

    @Test
    fun `an idle dozing phone leaves the panel alone`() {
        assertEquals(false to WakeRequest.OFF, run(enabled = true, Display.STATE_DOZE))
    }

    @Test
    fun `the panel is only kept awake when the face is actually visible`() {
        val states = listOf(
            Display.STATE_ON,
            Display.STATE_OFF,
            Display.STATE_DOZE,
            Display.STATE_UNKNOWN,
        )

        for (enabled in listOf(true, false)) {
            for (state in states) {
                val (visible, request) = run(enabled, state)
                if (request == WakeRequest.ON) {
                    assertEquals(
                        "panel kept awake with no face for enabled=$enabled state=$state",
                        true,
                        visible,
                    )
                }
            }
        }
    }

    @Test
    fun `sleep is never requested while the phone is folded`() {
        for (enabled in listOf(true, false)) {
            val (_, request) = run(enabled, Display.STATE_OFF)
            assertEquals(
                "sleep requested while folded for enabled=$enabled",
                WakeRequest.OFF,
                request,
            )
        }
    }

    @Test
    fun `a request stamped for a previous boot reaches the server as off`() {
        val plan = FrontScreenController.plan(
            enabled = true,
            innerDisplay = InnerDisplayState.ON,
            faceOnMain = false,
        )
        val stale = WakeSignal.serialize("boot-OLD", plan.wakeRequest)

        assertEquals(WakeRequest.OFF, WakeSignal.parse(stale, boot))
    }
}
