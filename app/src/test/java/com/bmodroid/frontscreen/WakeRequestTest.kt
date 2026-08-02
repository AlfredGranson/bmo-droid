package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class WakeRequestTest {

    @Test
    fun `serializes to stable lowercase tokens`() {
        assertEquals("on", WakeRequest.ON.serialize())
        assertEquals("sleep", WakeRequest.SLEEP.serialize())
        assertEquals("off", WakeRequest.OFF.serialize())
    }

    @Test
    fun `every value round trips`() {
        for (request in WakeRequest.entries) {
            assertEquals(request, WakeRequest.parse(request.serialize()))
        }
    }

    @Test
    fun `tolerates whitespace and casing from file writes`() {
        assertEquals(WakeRequest.ON, WakeRequest.parse(" on\n"))
        assertEquals(WakeRequest.SLEEP, WakeRequest.parse("SLEEP"))
        assertEquals(WakeRequest.OFF, WakeRequest.parse("Off "))
    }

    @Test
    fun `a missing file means hands off`() {
        assertEquals(WakeRequest.OFF, WakeRequest.parse(null))
    }

    @Test
    fun `unrecognised content fails safe to off rather than sleep`() {
        // Failing to OFF matters: defaulting to SLEEP would power down the cover panel
        // while it is the primary screen.
        for (raw in listOf("", "   ", "true", "1", "wake", "on!", "sleepy")) {
            assertEquals("expected OFF for '$raw'", WakeRequest.OFF, WakeRequest.parse(raw))
        }
    }
}
