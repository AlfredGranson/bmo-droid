package com.bmodroid.wallpaper

import android.app.KeyguardManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import com.bmodroid.frontscreen.FaceAnimator
import com.bmodroid.frontscreen.FaceArbiter
import com.bmodroid.frontscreen.FaceFrames

/**
 * The main-screen live wallpaper: BMO.
 *
 * On the home page it draws the animated face on the top half (over the face art's own,
 * lighter teal) and BMO's controls on the bottom half (over the body teal). Swiping to
 * another home page fades the content out, leaving just the body teal — so other pages
 * are a plain teal backdrop.
 *
 * Activated and cleared by the shell server via [com.bmodroid.frontscreen] tooling when
 * the "Enable main screen" setting changes; setting a live wallpaper needs a privilege
 * the app does not hold.
 */
class BmoWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = BmoEngine()

    private inner class BmoEngine : Engine() {

        private val handler = Handler(Looper.getMainLooper())
        private var frames: FaceFrames? = null
        private var animator: FaceAnimator? = null
        private var currentFace: Bitmap? = null

        /** 0 on the home page, rising towards 1 as the user swipes to other pages. */
        private var pageOffset = 0f
        private var visible = false

        /** The inner (main) display is tall; the cover display is near-square. */
        private var isInnerDisplay = false

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            val faces = FaceFrames.load(assets)
            frames = faces
            currentFace = faces.rest
            animator = FaceAnimator(faces, handler) { bitmap ->
                currentFace = bitmap
                draw()
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) animator?.start() else animator?.stop()
            if (visible) draw()
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int,
        ) {
            pageOffset = xOffset
            draw()
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int,
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            isInnerDisplay = height > width * 1.4f
            draw()
        }

        override fun onDestroy() {
            animator?.stop()
            handler.removeCallbacksAndMessages(null)
            super.onDestroy()
        }

        private fun draw() {
            val faces = frames ?: return
            val holder = surfaceHolder
            val canvas = runCatching { holder.lockCanvas() }.getOrNull() ?: return
            try {
                if (pageOffset <= HOME_PAGE_OFFSET_MAX) {
                    // On the lock screen, hold the idle face static (no animation).
                    val locked = isLocked()
                    BmoScene.draw(canvas, faces, if (locked) faces.idle else currentFace)

                    // While BMO is on the inner screen — the home screen OR the lock screen
                    // (both show his face) — claim him for the main so the front screen stays
                    // off (one BMO at a time).
                    if (isInnerDisplay && visible) {
                        FaceArbiter.markFaceOnMain(System.currentTimeMillis())
                    }
                } else {
                    // Other home pages: body teal only.
                    canvas.drawColor(BmoPalette.BODY_TEAL)
                }
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }

        private fun isLocked(): Boolean =
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    }

    private companion object {
        /** Below this xOffset we are on the home page and draw the face and controls. */
        const val HOME_PAGE_OFFSET_MAX = 0.05f
    }
}
