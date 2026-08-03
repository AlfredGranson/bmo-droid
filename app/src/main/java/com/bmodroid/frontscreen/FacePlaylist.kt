package com.bmodroid.frontscreen

import java.util.Random

/** What the face loop should do for the next stretch of time. */
sealed interface FaceStep {
    /** Sit on the standard rest face. */
    data object Rest : FaceStep

    /** Play the named state's frames as a short animation. */
    data class Animate(val state: String) : FaceStep
}

/**
 * Decides what the cover face does next.
 *
 * Half the time it rests on the standard face; the rest of the time it plays one
 * randomly chosen state animation. Single-frame states (idle, capturing) are still
 * "animations" — they just hold their one frame.
 *
 * Pure and seedable so the distribution can be tested without a device.
 */
object FacePlaylist {

    /** The rest face, also the default the loop falls back to. */
    const val REST_STATE = "listening"
    const val REST_ASSET = "faces/listening/listen 01.png"

    /**
     * States eligible for a random ambient turn. Deliberately excludes `speaking` and `error`
     * — BMO must not randomly look like he is talking or erroring when nothing is happening.
     */
    val AMBIENT_STATES = listOf("thinking", "listening", "capturing", "idle")

    /** Every face-asset folder, so [FaceFrames.load] decodes them all (incl. speaking/error). */
    val ALL_STATES = listOf(
        "thinking", "listening", "capturing", "idle", "speaking", "error", "warmup",
    )

    /** Chance, in percent, of resting rather than animating on a given cycle. */
    const val REST_PERCENT = 50

    fun next(random: Random): FaceStep =
        if (random.nextInt(100) < REST_PERCENT) {
            FaceStep.Rest
        } else {
            FaceStep.Animate(AMBIENT_STATES[random.nextInt(AMBIENT_STATES.size)])
        }
}
