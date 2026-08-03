package com.bmodroid.wallpaper

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * BMO's teal body and its controls, drawn programmatically.
 *
 * Recreated from the reference mock rather than shipping the image, so there is no title
 * text, margin line or border to strip, and it stays crisp at any display size. Positions
 * are fractions of the full canvas, matching the mock's layout. Colours are estimated
 * from the mock — tweak [BmoPalette] to match exactly.
 */
object BmoPalette {
    /** Body teal — the panel everything sits on, and the background on other home pages. */
    val BODY_TEAL = Color.rgb(0x57, 0xBC, 0x96)
    val OUTLINE = Color.rgb(0x15, 0x2A, 0x3B)
    val CUTOUT = Color.rgb(0x1A, 0x1A, 0x1A)
    val DPAD = Color.rgb(0xFF, 0xE1, 0x3B)
    val TRIANGLE = Color.rgb(0xA8, 0xC5, 0xE0)
    val GREEN = Color.rgb(0x7A, 0xC0, 0x43)
    val PINK = Color.rgb(0xF0, 0x29, 0x5E)
    val NAVY = Color.rgb(0x1F, 0x5C, 0x86)
}

object BmoBody {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = BmoPalette.OUTLINE
    }

    /** The camera cutout bar and the sensor dot to its right, sitting just below the face. */
    fun drawCutoutRow(canvas: Canvas) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        stroke.strokeWidth = minOf(w, h) * 0.006f

        val cy = h * 0.47f
        val barHeight = h * 0.028f
        // Left edge lines up with the left of the D-pad (cx 0.24 − arm-length 0.135), and
        // it reaches a little further right. Corners nearly square, not a pill.
        val bar = RectF(w * 0.105f, cy - barHeight / 2f, w * 0.66f, cy + barHeight / 2f)
        val radius = barHeight * 0.18f
        fill.color = BmoPalette.CUTOUT
        canvas.drawRoundRect(bar, radius, radius, fill)

        circle(canvas, w * 0.76f, cy, w * 0.024f, BmoPalette.NAVY)
    }

    /** The D-pad, triangle, green circle, big pink circle and the two pills, in the lower area. */
    fun drawButtons(canvas: Canvas) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        val unit = w
        stroke.strokeWidth = unit * 0.010f

        dpad(canvas, cx = w * 0.24f, cy = h * 0.585f, arm = unit * 0.045f)
        triangle(canvas, cx = w * 0.57f, cy = h * 0.575f, size = unit * 0.15f)
        circle(canvas, w * 0.80f, h * 0.585f, unit * 0.062f, BmoPalette.GREEN)
        circle(canvas, w * 0.62f, h * 0.715f, unit * 0.10f, BmoPalette.PINK)
        pill(canvas, w * 0.21f, h * 0.815f, unit * 0.12f, unit * 0.045f)
        pill(canvas, w * 0.35f, h * 0.815f, unit * 0.12f, unit * 0.045f)
    }

    private fun circle(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        fill.color = color
        canvas.drawCircle(cx, cy, r, fill)
        canvas.drawCircle(cx, cy, r, stroke)
    }

    private fun dpad(canvas: Canvas, cx: Float, cy: Float, arm: Float) {
        fill.color = BmoPalette.DPAD
        val long = arm * 3f
        val short = arm
        val radius = arm * 0.5f
        // Union the two arms into one outline, otherwise stroking each rounded rect leaves
        // the overlap edges showing as a box in the middle of the cross.
        val horizontal = Path().apply {
            addRoundRect(RectF(cx - long, cy - short, cx + long, cy + short), radius, radius, Path.Direction.CW)
        }
        val vertical = Path().apply {
            addRoundRect(RectF(cx - short, cy - long, cx + short, cy + long), radius, radius, Path.Direction.CW)
        }
        val plus = Path().apply { op(horizontal, vertical, Path.Op.UNION) }
        canvas.drawPath(plus, fill)
        canvas.drawPath(plus, stroke)
    }

    private fun triangle(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        fill.color = BmoPalette.TRIANGLE
        val half = size / 2f
        val path = Path().apply {
            moveTo(cx, cy - half)
            lineTo(cx + half, cy + half)
            lineTo(cx - half, cy + half)
            close()
        }
        canvas.drawPath(path, fill)
        canvas.drawPath(path, stroke)
    }

    private fun pill(canvas: Canvas, cx: Float, cy: Float, width: Float, height: Float) {
        fill.color = BmoPalette.NAVY
        val rect = RectF(cx - width / 2, cy - height / 2, cx + width / 2, cy + height / 2)
        val r = height / 2f
        canvas.drawRoundRect(rect, r, r, fill)
        canvas.drawRoundRect(rect, r, r, stroke)
    }
}
