package com.bmodroid.frontscreen

/** What the wake loop should do this iteration. */
enum class LoopAction {
    WAKE,
    SLEEP,
    IDLE,
}

/** Outcome of one iteration of the wake loop. */
data class WakeStep(
    val action: LoopAction,
    /** True when the request differs from the previous step — useful for logging. */
    val requestChanged: Boolean,
)

/**
 * The wake loop's state machine, extracted from the server's `while` loop so its
 * awkward cases are testable without a device.
 *
 * Behaviours worth being deliberate about:
 *  - A wake is only recorded when it *succeeds* ([recordWakeSucceeded]), so a failed
 *    call retries next poll instead of going quiet for a full interval.
 *  - [WakeRequest.SLEEP] fires exactly once, on the transition. Re-sending it every
 *    poll would fight anything else that legitimately lights the panel.
 *  - Leaving [WakeRequest.ON] clears the last-wake timestamp, so returning to it lights
 *    the panel at once rather than after the remainder of a stale interval.
 */
class WakeLoop(private val refreshIntervalMillis: Long) {

    init {
        require(refreshIntervalMillis > 0) { "refresh interval must be positive" }
    }

    private var lastWakeAtMillis: Long? = null
    private var lastRequest: WakeRequest? = null

    fun step(request: WakeRequest, nowMillis: Long): WakeStep {
        val changed = lastRequest != request
        if (changed) {
            lastRequest = request
            if (request != WakeRequest.ON) lastWakeAtMillis = null
        }

        val action = when (request) {
            // Only on the transition: repeated sleeps would be a nuisance, not a fix.
            WakeRequest.SLEEP -> if (changed) LoopAction.SLEEP else LoopAction.IDLE

            WakeRequest.OFF -> LoopAction.IDLE

            WakeRequest.ON -> when (
                WakePolicy.next(
                    enabled = true,
                    lastWakeAtMillis = lastWakeAtMillis,
                    nowMillis = nowMillis,
                    refreshIntervalMillis = refreshIntervalMillis,
                )
            ) {
                WakeAction.Wake -> LoopAction.WAKE
                WakeAction.Idle -> LoopAction.IDLE
            }
        }

        return WakeStep(action = action, requestChanged = changed)
    }

    fun recordWakeSucceeded(nowMillis: Long) {
        lastWakeAtMillis = nowMillis
    }
}
