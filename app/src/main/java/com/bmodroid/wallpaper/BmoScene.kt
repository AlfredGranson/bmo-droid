package com.bmodroid.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.bmodroid.frontscreen.FaceFrames

/**
 * Draws the full BMO composition — body teal, the face on its rounded screen, the cutout
 * row and the buttons — onto a Canvas.
 *
 * Shared so the live wallpaper and the static lock-screen image render identically.
 */
object BmoScene {

    private val facePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val screenPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(canvas: Canvas, frames: FaceFrames, faceBitmap: Bitmap?) {
        canvas.drawColor(BmoPalette.BODY_TEAL)
        drawFace(canvas, frames, faceBitmap ?: frames.rest)
        BmoBody.drawCutoutRow(canvas)
        BmoBody.drawButtons(canvas)
    }

    private fun drawFace(canvas: Canvas, frames: FaceFrames, face: Bitmap?) {
        face ?: return
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        val screen = RectF(w * 0.07f, h * 0.04f, w * 0.93f, h * 0.42f)
        val radius = w * 0.05f

        screenPaint.color = frames.backgroundColor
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
