package com.bmodroid.assist

/**
 * The auto-dismiss countdown for the speech bubble. Pure and clock-injected (callers pass
 * `nowMillis`) so it unit-tests without real time.
 *
 * The drain begins only once the answer is finished — on the **later** of [streamCompleted] (the
 * text finished) and [speechCompleted] (BMO finished talking, when the voice is on). Construct with
 * `awaitSpeech = false` and speech is treated as already done, so the drain begins at
 * stream-complete. A **paused** bubble never auto-closes — the `||` action freezes the bar where it
 * is, forever. There is deliberately no resume; a fresh question makes a new timer.
 */
class BubbleTimer(
    val totalMillis: Long = DEFAULT_TOTAL_MILLIS,
    awaitSpeech: Boolean = false,
) {

    private var startMillis: Long? = null // when the drain began; null until both completions land
    private var frozen: Float? = null     // set by pause(); the bar holds here indefinitely
    private var streamDone = false
    private var speechDone = !awaitSpeech

    val paused: Boolean get() = frozen != null

    /** The answer text finished streaming. */
    fun streamCompleted(nowMillis: Long) {
        streamDone = true
        maybeBegin(nowMillis)
    }

    /** BMO finished speaking the answer aloud (only awaited when the voice is on). */
    fun speechCompleted(nowMillis: Long) {
        speechDone = true
        maybeBegin(nowMillis)
    }

    private fun maybeBegin(nowMillis: Long) {
        if (streamDone && speechDone && startMillis == null && frozen == null) startMillis = nowMillis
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
