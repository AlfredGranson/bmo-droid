package com.bmodroid.frontscreen

import android.graphics.Bitmap
import android.os.Handler
import android.os.SystemClock
import java.util.Random

/**
 * Drives the face animation: each cycle either rests or plays one random state's frames,
 * per [FacePlaylist]. The consumer supplies [onFrame] to render whatever is current — an
 * ImageView on the cover screen, a Canvas on the wallpaper.
 *
 * Cancellation is by the [running] flag; every scheduled step bails if it is cleared.
 */
class FaceAnimator(
    private val frames: FaceFrames,
    private val handler: Handler,
    private val random: Random = Random(),
    private val onFrame: (Bitmap?) -> Unit,
) {
    private var running = false

    fun start() {
        if (running) return
        running = true
        nextCycle()
    }

    fun stop() {
        running = false
    }

    private fun nextCycle() {
        if (!running) return
        when (val step = FacePlaylist.next(random)) {
            FaceStep.Rest -> {
                onFrame(frames.rest)
                handler.postDelayed({ nextCycle() }, REST_MILLIS)
            }
            is FaceStep.Animate -> playAnimation(step.state)
        }
    }

    private fun playAnimation(state: String) {
        val stateFrames = frames.framesFor(state).takeIf { it.isNotEmpty() }
        if (stateFrames == null) {
            handler.postDelayed({ nextCycle() }, 0)
            return
        }

        val startedAt = SystemClock.uptimeMillis()
        fun frameAt(index: Int) {
            if (!running) return
            onFrame(stateFrames[index % stateFrames.size])
            if (SystemClock.uptimeMillis() - startedAt >= ANIMATION_MILLIS) {
                nextCycle()
            } else {
                handler.postDelayed({ frameAt(index + 1) }, FRAME_MILLIS)
            }
        }
        frameAt(0)
    }

    private companion object {
        const val REST_MILLIS = 3_000L
        const val FRAME_MILLIS = 320L
        const val ANIMATION_MILLIS = 2_000L
    }
}
