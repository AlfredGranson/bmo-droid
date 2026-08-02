package com.bmodroid.frontscreen

/** What the wake loop should do at this moment. */
sealed interface WakeAction {
    data object Wake : WakeAction
    data object Idle : WakeAction
}

/**
 * Decides when to re-issue a wake for the cover display.
 *
 * A wake is a one-shot: the system starts its screen-off countdown immediately
 * afterwards, so staying lit means re-waking before that expires. Pure logic, so the
 * timing rules are covered by JVM tests rather than by watching a phone.
 */
object WakePolicy {

    fun next(
        enabled: Boolean,
        lastWakeAtMillis: Long?,
        nowMillis: Long,
        refreshIntervalMillis: Long,
    ): WakeAction {
        require(refreshIntervalMillis > 0) { "refresh interval must be positive" }

        if (!enabled) return WakeAction.Idle
        if (lastWakeAtMillis == null) return WakeAction.Wake

        // Clock going backwards would otherwise wedge the loop until it caught up.
        if (nowMillis < lastWakeAtMillis) return WakeAction.Wake

        val elapsed = nowMillis - lastWakeAtMillis
        return if (elapsed >= refreshIntervalMillis) WakeAction.Wake else WakeAction.Idle
    }
}
