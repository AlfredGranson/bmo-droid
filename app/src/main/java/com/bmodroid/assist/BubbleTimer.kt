package com.bmodroid.assist

/**
 * The auto-dismiss countdown for the speech bubble. Pure and clock-injected (callers pass
 * `nowMillis`) so it unit-tests without real time.
 *
 * Two rules from the plan: the drain does **not** start while the response is still streaming
 * (the caller only calls [start] on completion), and a **paused** bubble never auto-closes — the
 * `||` action freezes the bar where it is, forever. There is deliberately no resume; a fresh
 * question makes a new timer.
 */
class BubbleTimer(val totalMillis: Long = DEFAULT_TOTAL_MILLIS) {

    private var startMillis: Long? = null // when the drain began; null while streaming / not started
    private var frozen: Float? = null     // set by pause(); the bar holds here indefinitely

    val paused: Boolean get() = frozen != null

    /** Begin draining. Called when the response completes; no-op if already started or paused. */
    fun start(nowMillis: Long) {
        if (startMillis == null && frozen == null) startMillis = nowMillis
    }

    /** The `||` action: freeze the bar where it currently sits. */
    fun pause(nowMillis: Long) {
        if (frozen == null) {
            frozen = progress(nowMillis)
            startMillis = null
        }
    }

    /** Fraction drained, 0f (full) → 1f (empty). 0 while streaming (before [start]). */
    fun progress(nowMillis: Long): Float {
        frozen?.let { return it }
        val start = startMillis ?: return 0f
        return ((nowMillis - start).toFloat() / totalMillis).coerceIn(0f, 1f)
    }

    fun remainingMillis(nowMillis: Long): Long =
        ((1f - progress(nowMillis)) * totalMillis).toLong()

    /** True once fully drained. A paused or not-yet-started timer never expires. */
    fun isExpired(nowMillis: Long): Boolean =
        frozen == null && startMillis != null && progress(nowMillis) >= 1f

    companion object {
        const val DEFAULT_TOTAL_MILLIS = 10_000L
    }
}

/**
 * Pure snapshot of the bubble for the render layer. Built by the controller from the current
 * answer text and [BubbleTimer]; the Canvas renderer (a later step) consumes it.
 */
data class BubbleState(
    val text: String,
    val streaming: Boolean,
    val paused: Boolean,
    val remainingMillis: Long,
    val totalMillis: Long,
)
