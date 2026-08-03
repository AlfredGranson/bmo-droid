package com.bmodroid.frontscreen

import android.graphics.Bitmap
import java.util.Random

/**
 * A deterministic, wall-clock-driven face animation.
 *
 * The frame shown is a pure function of the current time, so every renderer — the front
 * screen and each of the (often multiple) main-screen wallpaper engines — computes the
 * exact same frame at any instant. That keeps the two lock/home wallpaper engines in
 * lockstep (otherwise each ran its own random loop, which looked like two animations at
 * once) and makes the front and main screens animate identically.
 *
 * Time is divided into fixed slots; each slot independently either rests or plays one
 * state's frames, chosen by seeding [FacePlaylist] with the slot index.
 */
object FaceSchedule {

    /** Length of one rest-or-animate decision. */
    const val SLOT_MS = 3_000L

    /** How long each frame of a playing animation is held. */
    const val FRAME_MS = 320L

    /** The step for a given slot — deterministic, so all renderers agree. */
    fun stepForSlot(slot: Long): FaceStep = FacePlaylist.next(Random(slot))

    /** The bitmap to show at [nowMillis]. */
    fun frameFor(nowMillis: Long, frames: FaceFrames): Bitmap? {
        val slot = Math.floorDiv(nowMillis, SLOT_MS)
        return when (val step = stepForSlot(slot)) {
            FaceStep.Rest -> frames.rest
            is FaceStep.Animate -> {
                val stateFrames = frames.framesFor(step.state)
                if (stateFrames.isEmpty()) {
                    frames.rest
                } else {
                    val into = Math.floorMod(nowMillis, SLOT_MS) / FRAME_MS
                    stateFrames[(into % stateFrames.size).toInt()]
                }
            }
        }
    }
}
