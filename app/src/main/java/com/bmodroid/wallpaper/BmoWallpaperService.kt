package com.bmodroid.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import com.bmodroid.frontscreen.FaceAnimator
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

        // Smooths the low-resolution face art when scaled up, so its curves are not jagged.
        private val facePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val screenPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        /** 0 on the home page, rising towards 1 as the user swipes to other pages. */
        private var pageOffset = 0f
        private var visible = false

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
            draw()
        }

        override fun onDestroy() {
            animator?.stop()
            handler.removeCallbacksAndMessages(null)
            super.onDestroy()
        }

        private fun draw() {
            val holder = surfaceHolder
            val canvas = runCatching { holder.lockCanvas() }.getOrNull() ?: return
            try {
                // Body teal everywhere. On other home pages that is all we draw.
                canvas.drawColor(BmoPalette.BODY_TEAL)
                if (pageOffset <= HOME_PAGE_OFFSET_MAX) {
                    drawFace(canvas)
                    BmoBody.drawCutoutRow(canvas)
                    BmoBody.drawButtons(canvas)
                }
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }

        /**
         * The face as BMO's "screen": a rounded panel filled with the face art's own
         * (lighter) teal, inset from the edges so the body teal reads as a rounded border
         * around it.
         */
        private fun drawFace(canvas: Canvas) {
            val face = currentFace ?: frames?.rest ?: return
            val faces = frames ?: return

            val w = canvas.width.toFloat()
            val h = canvas.height.toFloat()
            // Moved up towards the top; the cutout row and buttons follow below it.
            val screen = RectF(w * 0.07f, h * 0.04f, w * 0.93f, h * 0.42f)
            val radius = w * 0.05f

            screenPaint.color = faces.backgroundColor
            canvas.drawRoundRect(screen, radius, radius, screenPaint)

            val clip = Path().apply { addRoundRect(screen, radius, radius, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawBitmap(face, null, fitCentre(face, screen), facePaint)
            canvas.restore()
        }

        private fun fitCentre(bitmap: Bitmap, target: RectF): RectF {
            val scale = minOf(target.width() / bitmap.width, target.height() / bitmap.height)
            val w = bitmap.width * scale
            val h = bitmap.height * scale
            val left = target.left + (target.width() - w) / 2f
            val top = target.top + (target.height() - h) / 2f
            return RectF(left, top, left + w, top + h)
        }
    }

    private companion object {
        /** Below this xOffset we are on the home page and draw the face and controls. */
        const val HOME_PAGE_OFFSET_MAX = 0.05f
    }
}
