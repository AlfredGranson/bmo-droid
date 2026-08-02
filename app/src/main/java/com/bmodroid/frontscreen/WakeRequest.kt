package com.bmodroid.frontscreen

/**
 * What the app wants done with the cover display's power.
 *
 * Three states rather than a boolean, because "stop keeping it awake" and "turn it off"
 * are different intentions and confusing them breaks the phone:
 *
 *  - [ON]    — keep the panel awake; the switch is on and the phone is open.
 *  - [SLEEP] — actively power the panel down. The user turned the switch off while the
 *              phone was open, so we must undo the wake we caused.
 *  - [OFF]   — do nothing at all. The phone is folded, so the cover display is the
 *              primary screen and belongs to the system. Sleeping it here would black
 *              out the screen the user is about to look at.
 */
enum class WakeRequest {
    ON,
    SLEEP,
    OFF,
    ;

    fun serialize(): String = name.lowercase()

    companion object {
        /** Unrecognised input means "hands off" — the safe choice for the user. */
        fun parse(raw: String?): WakeRequest {
            val token = raw?.trim()?.lowercase() ?: return OFF
            return entries.firstOrNull { it.serialize() == token } ?: OFF
        }
    }
}
