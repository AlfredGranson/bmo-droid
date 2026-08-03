package com.bmodroid.frontscreen

/**
 * State of the inner (main) display.
 *
 * Used as a proxy for "the phone is open and in use". The hinge angle itself is not
 * readable by an ordinary app — of the seven device states only OPENED and
 * HALF_OPENED_MAIN are `app_accessible`, and the vendor's posture property needs hidden
 * API. The inner display is public, and folding the phone reliably turns it off.
 *
 * The trade-off: the inner screen also switches off on idle timeout while open, which
 * this treats the same as folded. That is the behaviour we want anyway — an idle phone
 * should not be lighting its cover panel.
 */
enum class InnerDisplayState {
    ON,
    OFF,
    UNKNOWN,
}

/** Everything the two processes need to agree on for a given moment. */
data class FrontScreenPlan(
    val showOverlay: Boolean,
    val wakeRequest: WakeRequest,
) {
    /**
     * True when applying this plan powers the cover panel down.
     *
     * The caller must power down *before* unloading the overlay: hiding the clock first
     * would flash the live, touchable launcher behind it for as long as the panel takes
     * to go dark.
     */
    val powersPanelDown: Boolean get() = wakeRequest == WakeRequest.SLEEP
}

/**
 * Single source of truth for what should be happening to the cover display.
 *
 * Kept free of Android types so the whole matrix is covered by fast JVM tests.
 */
object FrontScreenController {

    fun plan(
        enabled: Boolean,
        innerDisplay: InnerDisplayState,
        faceOnMain: Boolean,
    ): FrontScreenPlan = when (innerDisplay) {
        // Folded or idle: the cover panel is the system's primary screen. Hide our
        // overlay and do not touch its power - sleeping it here would black out the
        // screen the user just turned towards themselves.
        InnerDisplayState.OFF, InnerDisplayState.UNKNOWN ->
            FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.OFF)

        InnerDisplayState.ON -> when {
            // Switched off while open: undo the wake we caused and return to stock (dark
            // cover panel while the phone is open).
            !enabled -> FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.SLEEP)

            // BMO is being looked at on the main screen. Only one screen at a time, so power
            // the cover panel off entirely rather than sit lit with a blank face-background.
            faceOnMain -> FrontScreenPlan(showOverlay = false, wakeRequest = WakeRequest.SLEEP)

            // Nothing on the main: animate him on the cover.
            else -> FrontScreenPlan(showOverlay = true, wakeRequest = WakeRequest.ON)
        }
    }
}
