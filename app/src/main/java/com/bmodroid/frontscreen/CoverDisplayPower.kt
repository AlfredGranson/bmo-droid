package com.bmodroid.frontscreen

/** Result of a power request against the cover display. */
sealed interface PowerOutcome {
    data object Success : PowerOutcome

    /** The power service could not be reached — almost always means we are not shell. */
    data object ServiceUnavailable : PowerOutcome

    data class Failed(val reason: String) : PowerOutcome
}

/**
 * Controls the cover display's power.
 *
 * The panel lives in power group 1, which the system keeps asleep while the phone is
 * open. Both directions need `android.permission.DEVICE_POWER`, which apps cannot hold
 * — hence the shell-side implementation.
 */
interface CoverDisplayPower {
    fun wake(uptimeMillis: Long): PowerOutcome
    fun sleep(uptimeMillis: Long): PowerOutcome
}

object PowerConstants {
    /** Power group holding the cover display, per `dumpsys display`. */
    const val COVER_GROUP_ID = 1

    /** Logical display id of the cover panel. */
    const val COVER_DISPLAY_ID = 1

    /** `PowerManager.WAKE_REASON_APPLICATION`, confirmed by the on-device wake trace. */
    const val WAKE_REASON_APPLICATION = 2

    /** `PowerManager.GO_TO_SLEEP_REASON_APPLICATION`. */
    const val SLEEP_REASON_APPLICATION = 0
}
