package com.bmodroid.frontscreen

import android.graphics.Bitmap

/**
 * Picks the face bitmap for a given [FaceMode] at a given instant. The timings are ported from
 * be-more-agent's `agent.py:update_animation`:
 *
 * | Mode      | Behaviour                                   | Interval |
 * | Ambient   | the existing random rest/animate playlist   | as today |
 * | Listening | cycle the `listening` frames in order       | 500ms    |
 * | Thinking  | cycle the `thinking` frames in order        | 500ms    |
 * | Speaking  | a **random** frame each tick, skipping idx 0| ~60ms    |
 * | Error     | hold the single `error` frame               | —        |
 *
 * Frame **selection is a pure function of time** (like [FaceSchedule]), so every renderer — the
 * cover overlay and each wallpaper engine — shows the same frame at the same instant. The index
 * maths ([cycleIndex]/[speakingIndex]) are Bitmap-free so they unit-test on the host JVM.
 */
object FaceModeFrames {

    /** Frame duration for the ordered listening/thinking cycles. */
    const val CYCLE_MS = 500L

    /** Frame duration for the fast speaking flicker (be-more-agent uses ~50ms). */
    const val SPEAK_MS = 60L

    /**
     * Listening and thinking redraw often so their top-right indicators (the pulsing recording dot
     * and the spinning thinking spinner) animate smoothly; the face itself still cycles at CYCLE_MS.
     */
    const val INDICATOR_TICK_MS = 80L

    fun frameFor(mode: FaceMode, nowMillis: Long, frames: FaceFrames): Bitmap? = when (mode) {
        FaceMode.Ambient -> FaceSchedule.frameFor(nowMillis, frames)
        FaceMode.Listening -> cyclic(frames.framesFor("listening"), nowMillis, frames.rest)
        FaceMode.Thinking -> cyclic(frames.framesFor("thinking"), nowMillis, frames.rest)
        FaceMode.Speaking -> flicker(frames.framesFor("speaking"), nowMillis, frames.rest)
        FaceMode.Error -> frames.framesFor("error").firstOrNull() ?: frames.rest
    }

    /** How often [FaceAnimator] should tick in a given mode (the mode's frame duration). */
    fun intervalMillis(mode: FaceMode): Long = when (mode) {
        FaceMode.Speaking -> SPEAK_MS
        FaceMode.Listening, FaceMode.Thinking -> INDICATOR_TICK_MS
        FaceMode.Ambient, FaceMode.Error -> FaceSchedule.FRAME_MS
    }

    /** Index into an ordered cycle of [count] frames at [nowMillis]. */
    fun cycleIndex(nowMillis: Long, count: Int): Int =
        if (count <= 0) 0 else (Math.floorDiv(nowMillis, CYCLE_MS) % count).toInt()

    /**
     * A pseudo-random speaking frame for the flicker, across **all** frames — frame 0 is a
     * closed-mouth pose, so including it lets the mouth open and close (natural talking) rather
     * than only cycling the open shapes. Derived purely from the time slot so all renderers agree.
     *
     * The slot is run through a splitmix64 finalizer before use: seeding `java.util.Random` with a
     * slot that increments by one each tick gives long runs of the same value for a small bound,
     * which froze the flicker — the scramble decorrelates adjacent slots so the mouth actually moves.
     */
    fun speakingIndex(nowMillis: Long, count: Int): Int {
        if (count <= 1) return 0
        val slot = Math.floorDiv(nowMillis, SPEAK_MS)
        var z = slot + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        z = z xor (z ushr 31)
        return Math.floorMod(z, count.toLong()).toInt()
    }

    private fun cyclic(frames: List<Bitmap>, nowMillis: Long, fallback: Bitmap?): Bitmap? =
        if (frames.isEmpty()) fallback else frames[cycleIndex(nowMillis, frames.size)]

    private fun flicker(frames: List<Bitmap>, nowMillis: Long, fallback: Bitmap?): Bitmap? = when {
        frames.isEmpty() -> fallback
        frames.size == 1 -> frames[0]
        else -> frames[speakingIndex(nowMillis, frames.size)]
    }
}
