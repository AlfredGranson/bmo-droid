package com.bmodroid.assist

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.PI
import kotlin.math.sin

/**
 * A red "recording" dot that slowly pulses in the top-right of BMO's face while the mic is live
 * (drawn only in [com.bmodroid.frontscreen.FaceMode.Listening]). Shared by both face surfaces —
 * the wallpaper and the cover overlay — and animated purely from wall-clock time, so any redraw
 * shows the right brightness.
 */
object RecordingDot {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.RED }

    private const val PERIOD_MILLIS = 1_600.0 // one slow pulse
    private const val MIN_ALPHA = 0.25f

    /**
     * Draw the dot in the top-right of the face box (`left..right`, `top..bottom` in canvas px).
     */
    fun draw(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        nowMillis: Long,
    ) {
        val width = right - left
        val cx = right - width * 0.10f
        val cy = top + (bottom - top) * 0.14f
        val radius = width * 0.028f

        val phase = (nowMillis % PERIOD_MILLIS.toLong()) / PERIOD_MILLIS
        val pulse = MIN_ALPHA + (1f - MIN_ALPHA) * (0.5f + 0.5f * sin(phase * 2 * PI).toFloat())
        paint.alpha = (pulse * 255f).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, radius, paint)
    }
}
