package com.bmodroid.assist

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint

/**
 * Draws a [BubbleState] laid out by [BubbleLayout] onto a Canvas. Shared verbatim by both face
 * surfaces — the cover overlay's `View.onDraw` and the wallpaper engine's `draw()` — so the
 * bubble looks identical wherever the face currently is.
 */
object BubbleRenderer {

    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF01B1B1F.toInt() }
    private val trackBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF }
    private val trackFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7FE0D0.toInt() }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val scrollbarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF }

    /** Fixed text size (sp·density), so the measured height matches what is drawn. */
    private const val TEXT_SP = 15f

    /**
     * Measure [text] and lay the bubble out to fit it — one line to start, growing downward as
     * words stream in, capped so the panel height stays within [maxHeightPx] (the surface passes
     * its available space to the nav bar). Beyond the cap the newest lines are pinned into view and
     * the bubble scrolls. Used by both surfaces for drawing and hit-testing so they agree.
     */
    fun rects(
        anchorLeft: Float,
        anchorTop: Float,
        width: Float,
        minTouchPx: Float,
        density: Float,
        text: String,
        maxHeightPx: Float,
    ): BubbleRects {
        textPaint.textSize = TEXT_SP * density
        val columnWidth = BubbleLayout.textWidthFor(width).toInt().coerceAtLeast(1)
        val line = textPaint.descent() - textPaint.ascent()
        val maxTextHeight = (maxHeightPx - BubbleLayout.chromeHeight(width, minTouchPx)).coerceAtLeast(line)
        val measured = staticLayout(text.ifBlank { " " }, columnWidth).height.toFloat()
        val textHeight = measured.coerceIn(line, maxTextHeight)
        return BubbleLayout.compute(anchorLeft, anchorTop, width, textHeight, minTouchPx)
    }

    /**
     * How far the text can be scrolled up from its bottom (0 when it fits). Callers clamp their
     * drag to this and pass the result back to [draw] as `scrollUpPx`.
     */
    fun maxScrollPx(rects: BubbleRects, text: String, density: Float): Float {
        if (text.isEmpty()) return 0f
        textPaint.textSize = TEXT_SP * density
        val width = rects.text.width.toInt().coerceAtLeast(1)
        return (staticLayout(text, width).height - rects.text.height).coerceAtLeast(0f)
    }

    /**
     * @param scrollUpPx how far the reader has scrolled up from the bottom; 0 pins to the newest
     * line (the auto-follow position while streaming).
     */
    fun draw(canvas: Canvas, rects: BubbleRects, state: BubbleState, density: Float, scrollUpPx: Float = 0f) {
        textPaint.textSize = TEXT_SP * density
        val radius = 12f * density
        canvas.drawRoundRect(rects.panel.toRectF(), radius, radius, panelPaint)

        drawText(canvas, rects.text, state.text, scrollUpPx, density)
        drawClose(canvas, rects.close, density)
        if (state.totalMillis > 0L) {
            drawTrack(canvas, rects.track, state)
            drawReply(canvas, rects.reply, density)
            // Once paused, the countdown is stopped for good — the button vanishes.
            if (!state.paused) drawPause(canvas, rects.pause, density)
        }
    }

    private fun drawText(canvas: Canvas, box: Box, text: String, scrollUpPx: Float, density: Float) {
        val width = box.width.toInt()
        if (width <= 0 || text.isEmpty()) return
        val layout = staticLayout(text, width)

        val overflow = (layout.height - box.height).coerceAtLeast(0f)
        val scroll = scrollUpPx.coerceIn(0f, overflow)

        canvas.save()
        canvas.clipRect(box.toRectF())
        // Base position pins the newest line to the bottom; scrolling up reveals earlier text.
        canvas.translate(box.left, box.top - overflow + scroll)
        layout.draw(canvas)
        canvas.restore()

        if (overflow > 0f) drawScrollbar(canvas, box, layout.height.toFloat(), scroll, overflow, density)
    }

    private fun drawScrollbar(
        canvas: Canvas,
        box: Box,
        contentHeight: Float,
        scroll: Float,
        overflow: Float,
        density: Float,
    ) {
        val barWidth = 3f * density
        val thumbHeight = (box.height * box.height / contentHeight).coerceAtLeast(6f * density)
        // scroll/overflow: 0 = pinned to bottom (thumb low), 1 = scrolled to top (thumb high).
        val fromBottom = scroll / overflow
        val thumbTop = box.top + (box.height - thumbHeight) * (1f - fromBottom)
        val left = box.right - barWidth
        canvas.drawRoundRect(
            RectF(left, thumbTop, box.right, thumbTop + thumbHeight),
            barWidth / 2f, barWidth / 2f, scrollbarPaint,
        )
    }

    private fun staticLayout(text: String, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, textPaint, width)
            .setLineSpacing(0f, 1f)
            .build()

    private fun drawClose(canvas: Canvas, box: Box, density: Float) {
        iconPaint.strokeWidth = 2.5f * density
        val inset = box.width * 0.3f
        canvas.drawLine(box.left + inset, box.top + inset, box.right - inset, box.bottom - inset, iconPaint)
        canvas.drawLine(box.right - inset, box.top + inset, box.left + inset, box.bottom - inset, iconPaint)
    }

    private fun drawPause(canvas: Canvas, box: Box, density: Float) {
        iconPaint.strokeWidth = 2.5f * density
        val insetY = box.height * 0.3f
        val cx = (box.left + box.right) / 2f
        val gap = box.width * 0.1f
        canvas.drawLine(cx - gap, box.top + insetY, cx - gap, box.bottom - insetY, iconPaint)
        canvas.drawLine(cx + gap, box.top + insetY, cx + gap, box.bottom - insetY, iconPaint)
    }

    /** The email "reply" arrow — a left-pointing arrow whose tail turns down. Tap to ask a follow-up. */
    private fun drawReply(canvas: Canvas, box: Box, density: Float) {
        iconPaint.strokeWidth = 2.2f * density
        val w = box.width
        val h = box.height
        val tipX = box.left + w * 0.24f
        val tipY = box.top + h * 0.40f
        val barb = minOf(w, h) * 0.16f

        // Arrowhead pointing left.
        canvas.drawLine(tipX, tipY, tipX + barb, tipY - barb, iconPaint)
        canvas.drawLine(tipX, tipY, tipX + barb, tipY + barb, iconPaint)

        // Tail: right along the top, then a rounded corner turning down.
        val tail = Path().apply {
            moveTo(tipX, tipY)
            lineTo(box.right - w * 0.34f, tipY)
            quadTo(box.right - w * 0.22f, tipY, box.right - w * 0.22f, tipY + h * 0.16f)
            lineTo(box.right - w * 0.22f, box.bottom - h * 0.24f)
        }
        canvas.drawPath(tail, iconPaint)
    }

    private fun drawTrack(canvas: Canvas, box: Box, state: BubbleState) {
        val radius = box.height / 2f
        canvas.drawRoundRect(box.toRectF(), radius, radius, trackBgPaint)
        // Remaining time as a bar from the left; it shrinks as the countdown drains.
        val fraction = (state.remainingMillis.toFloat() / state.totalMillis).coerceIn(0f, 1f)
        if (fraction > 0f) {
            val fill = RectF(box.left, box.top, box.left + box.width * fraction, box.bottom)
            canvas.drawRoundRect(fill, radius, radius, trackFillPaint)
        }
    }

    private fun Box.toRectF() = RectF(left, top, right, bottom)
}
