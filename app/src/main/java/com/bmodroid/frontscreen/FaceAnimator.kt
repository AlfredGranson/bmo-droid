package com.bmodroid.frontscreen

import android.graphics.Bitmap
import android.os.Handler

/**
 * Ticks the face animation, handing each frame to [onFrame] to render — an ImageView on
 * the cover screen, a Canvas on the wallpaper.
 *
 * The frame itself comes from [FaceSchedule], a pure function of wall-clock time, so this
 * holds no animation state: every animator instance (and there are several — the front
 * screen plus each wallpaper engine) shows the identical frame at any moment.
 */
class FaceAnimator(
    private val frames: FaceFrames,
    private val handler: Handler,
    private val onFrame: (Bitmap?) -> Unit,
) {
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            onFrame(FaceSchedule.frameFor(System.currentTimeMillis(), frames))
            handler.postDelayed(this, FaceSchedule.FRAME_MS)
        }
    }

    fun start() {
        if (running) return
        running = true
        handler.post(tick)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tick)
    }
}
