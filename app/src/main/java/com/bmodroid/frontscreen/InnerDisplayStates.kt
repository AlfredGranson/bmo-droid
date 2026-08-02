package com.bmodroid.frontscreen

import android.view.Display

/** Maps the framework's display power constants onto [InnerDisplayState]. */
object InnerDisplayStates {

    fun fromDisplayState(state: Int): InnerDisplayState = when (state) {
        Display.STATE_ON, Display.STATE_ON_SUSPEND -> InnerDisplayState.ON

        // Dozing is an ambient/always-on mode, not an in-use screen. Treated as off so
        // the cover panel is not lit for a phone sitting idle on a desk.
        Display.STATE_OFF, Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND ->
            InnerDisplayState.OFF

        else -> InnerDisplayState.UNKNOWN
    }
}
