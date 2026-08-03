package com.bmodroid.assist

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/**
 * A small indeterminate spinner — a rotating arc, the canvas equivalent of Android's standard
 * circular progress — shown in the top-right of BMO's face while he is thinking (waiting on
 * Gemini). It replaces the recording dot once the question has been asked, so it stays obvious BMO
 * is still working. Animated purely from wall-clock time, drawn on both face surfaces.
 */
object ThinkingSpinner {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xFF303030.toInt() // dark, so it reads on BMO's light face
    }

    private const val ROTATION_MILLIS = 900.0 // one full turn
    private const val SWEEP_DEGREES = 270f

    /** Draw the spinner in the top-right of the face box (`left..right`, `top..bottom` in canvas px). */
    fun draw(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        density: Float,
        nowMillis: Long,
    ) {
        val width = right - left
        val cx = right - width * 0.10f
        val cy = top + (bottom - top) * 0.14f
        val radius = width * 0.032f
        paint.strokeWidth = 2.6f * density

        val start = ((nowMillis % ROTATION_MILLIS.toLong()) / ROTATION_MILLIS * 360.0).toFloat()
        canvas.drawArc(
            RectF(cx - radius, cy - radius, cx + radius, cy + radius),
            start, SWEEP_DEGREES, false, paint,
        )
    }
}
