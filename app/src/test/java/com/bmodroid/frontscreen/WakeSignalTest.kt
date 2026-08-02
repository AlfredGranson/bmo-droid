package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class WakeSignalTest {

    private val boot = "boot-aaaa"

    @Test
    fun `round trips a request stamped with the current boot`() {
        for (request in WakeRequest.entries) {
            val raw = WakeSignal.serialize(boot, request)
            assertEquals(request, WakeSignal.parse(raw, boot))
        }
    }

    @Test
    fun `a request from a previous boot is treated as off`() {
        val raw = WakeSignal.serialize("boot-OLD", WakeRequest.ON)

        assertEquals(WakeRequest.OFF, WakeSignal.parse(raw, boot))
    }

    @Test
    fun `an unreadable current boot id fails safe to off`() {
        val raw = WakeSignal.serialize(boot, WakeRequest.ON)

        assertEquals(WakeRequest.OFF, WakeSignal.parse(raw, currentBootId = ""))
    }

    @Test
    fun `missing or malformed content is off`() {
        assertEquals(WakeRequest.OFF, WakeSignal.parse(null, boot))
        assertEquals(WakeRequest.OFF, WakeSignal.parse("", boot))
        assertEquals(WakeRequest.OFF, WakeSignal.parse(boot, boot)) // no second line
    }

    @Test
    fun `tolerates a trailing newline on the boot id line`() {
        val raw = "$boot\n${WakeRequest.ON.serialize()}"

        assertEquals(WakeRequest.ON, WakeSignal.parse(raw, boot))
    }
}
