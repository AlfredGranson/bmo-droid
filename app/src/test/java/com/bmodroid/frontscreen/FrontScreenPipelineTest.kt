package com.bmodroid.frontscreen

import android.view.Display
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Covers the whole path the two processes share: the intent file the switch writes, the
 * inner-display reading, the resulting overlay visibility, and the request file the
 * shell server parses back.
 *
 * The pieces have their own tests; this pins the composition, which is where the cover
 * panel previously stayed lit over Motorola's own UI while folded.
 */
class FrontScreenPipelineTest {

    /** Mirrors what the accessibility service writes and the server then reads. */
    private fun run(intentFileContents: String?, displayState: Int): Pair<Boolean, WakeRequest> {
        val plan = FrontScreenController.plan(
            enabled = FrontScreenState.parse(intentFileContents),
            innerDisplay = InnerDisplayStates.fromDisplayState(displayState),
        )
        val serialisedThenParsed = WakeRequest.parse(plan.wakeRequest.serialize())
        return plan.showOverlay to serialisedThenParsed
    }

    @Test
    fun `switch on and phone open shows the clock and keeps the panel awake`() {
        assertEquals(true to WakeRequest.ON, run("on", Display.STATE_ON))
    }

    @Test
    fun `switching off while open hides the clock and powers the panel down`() {
        assertEquals(false to WakeRequest.SLEEP, run("off", Display.STATE_ON))
    }

    @Test
    fun `folding hides the clock and leaves the panel to the system`() {
        assertEquals(false to WakeRequest.OFF, run("on", Display.STATE_OFF))
        assertEquals(false to WakeRequest.OFF, run("off", Display.STATE_OFF))
    }

    @Test
    fun `a missing intent file behaves as switched off`() {
        assertEquals(false to WakeRequest.SLEEP, run(null, Display.STATE_ON))
    }

    @Test
    fun `corrupt intent contents never leave the panel lit`() {
        for (contents in listOf("", "   ", "yes", "true", "1")) {
            val (visible, _) = run(contents, Display.STATE_ON)
            assertEquals("expected hidden for intent contents '$contents'", false, visible)
        }
    }

    @Test
    fun `an idle dozing phone leaves the panel alone`() {
        assertEquals(false to WakeRequest.OFF, run("on", Display.STATE_DOZE))
    }

    @Test
    fun `the panel is only kept awake when the overlay is actually visible`() {
        val states = listOf(
            Display.STATE_ON,
            Display.STATE_OFF,
            Display.STATE_DOZE,
            Display.STATE_UNKNOWN,
        )

        for (intent in listOf("on", "off", null)) {
            for (state in states) {
                val (visible, request) = run(intent, state)
                if (request == WakeRequest.ON) {
                    assertEquals(
                        "panel kept awake with no overlay for intent=$intent state=$state",
                        true,
                        visible,
                    )
                }
            }
        }
    }

    @Test
    fun `sleep is never requested while the phone is folded`() {
        for (intent in listOf("on", "off", null)) {
            val (_, request) = run(intent, Display.STATE_OFF)
            assertEquals(
                "sleep requested while folded for intent=$intent",
                WakeRequest.OFF,
                request,
            )
        }
    }
}
