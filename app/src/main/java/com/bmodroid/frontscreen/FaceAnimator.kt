package com.bmodroid.frontscreen

import android.graphics.Bitmap
import android.os.Handler

/**
 * Ticks the face animation, handing each frame to [onFrame] to render — an ImageView on the
 * cover screen, a Canvas on the wallpaper.
 *
 * The frame is a pure function of [FaceMode] and wall-clock time ([FaceModeFrames]), so this
 * holds no animation state beyond the current mode: every animator instance (the cover overlay
 * plus each wallpaper engine) shows the identical frame at any moment. The tick rate follows the
 * mode — fast for the speaking flicker, slower for the ambient/listening/thinking loops.
 */
class FaceAnimator(
    private val frames: FaceFrames,
    private val handler: Handler,
    private val onFrame: (Bitmap?) -> Unit,
) {
    private var running = false
    private var mode: FaceMode = FaceMode.Ambient

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            onFrame(FaceModeFrames.frameFor(mode, System.currentTimeMillis(), frames))
            handler.postDelayed(this, FaceModeFrames.intervalMillis(mode))
        }
    }

    /** Switch face loops (e.g. into the speaking flicker); takes effect on the next frame. */
    fun setMode(mode: FaceMode) {
        if (this.mode == mode) return
        this.mode = mode
        if (running) {
            handler.removeCallbacks(tick)
            handler.post(tick)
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
