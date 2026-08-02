package com.bmodroid.frontscreen

import android.view.Display
import org.junit.Assert.assertEquals
import org.junit.Test

class InnerDisplayStatesTest {

    @Test
    fun `treats an on screen as on`() {
        assertEquals(
            InnerDisplayState.ON,
            InnerDisplayStates.fromDisplayState(Display.STATE_ON),
        )
    }

    @Test
    fun `treats an off screen as off - this is the folded case`() {
        assertEquals(
            InnerDisplayState.OFF,
            InnerDisplayStates.fromDisplayState(Display.STATE_OFF),
        )
    }

    @Test
    fun `treats dozing as off so an idle phone does not light the cover panel`() {
        assertEquals(
            InnerDisplayState.OFF,
            InnerDisplayStates.fromDisplayState(Display.STATE_DOZE),
        )
        assertEquals(
            InnerDisplayState.OFF,
            InnerDisplayStates.fromDisplayState(Display.STATE_DOZE_SUSPEND),
        )
    }

    @Test
    fun `treats on-suspend as on since the panel is still lit`() {
        assertEquals(
            InnerDisplayState.ON,
            InnerDisplayStates.fromDisplayState(Display.STATE_ON_SUSPEND),
        )
    }

    @Test
    fun `reports unknown for unrecognised states`() {
        assertEquals(
            InnerDisplayState.UNKNOWN,
            InnerDisplayStates.fromDisplayState(Display.STATE_UNKNOWN),
        )
        assertEquals(InnerDisplayState.UNKNOWN, InnerDisplayStates.fromDisplayState(99))
    }
}
