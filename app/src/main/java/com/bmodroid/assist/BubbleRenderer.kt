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
     * Cover-overlay variant: the bubble grows **upward from a fixed bottom edge** ([bottomPx]),
     * capped at [maxLines] text lines — beyond that the text scrolls. The main surface keeps the
     * downward-growing [rects] above; the cover wants a compact box pinned to the bottom of its
     * near-square screen so BMO's face stays clear above it.
     */
    fun rectsSnappedToBottom(
        anchorLeft: Float,
        width: Float,
        bottomPx: Float,
        maxLines: Int,
        minTouchPx: Float,
        density: Float,
        text: String,
    ): BubbleRects {
        textPaint.textSize = TEXT_SP * density
        val columnWidth = BubbleLayout.textWidthFor(width).toInt().coerceAtLeast(1)
        val line = textPaint.descent() - textPaint.ascent()
        val measured = staticLayout(text.ifBlank { " " }, columnWidth).height.toFloat()
        val textHeight = measured.coerceIn(line, line * maxLines)
        val panelHeight = BubbleLayout.chromeHeight(width, minTouchPx) + textHeight
        return BubbleLayout.compute(anchorLeft, bottomPx - panelHeight, width, textHeight, minTouchPx)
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
        // Panel and tail are unioned into one region and filled once, so they read as a single
        // piece (no seam where the tail meets the bubble edge, and no double-drawn alpha).
        val bubble = Path().apply { addRoundRect(rects.panel.toRectF(), radius, radius, Path.Direction.CW) }
        bubble.op(Path().also { addTail(it, rects.panel, density) }, Path.Op.UNION)
        canvas.drawPath(bubble, panelPaint)

        drawText(canvas, rects.text, state.text, scrollUpPx, density)
        drawClose(canvas, rects.close, density)
        if (state.totalMillis > 0L) {
            drawTrack(canvas, rects.track, state)
            drawReply(canvas, rects.reply, density)
            // Once paused, the countdown is stopped for good — the button vanishes.
            if (!state.paused) drawPause(canvas, rects.pause, density)
        }
    }

    /**
     * Adds a little speech-bubble tail to [path], on the panel's top-left — set in from the
     * (rounded) corner, onto the flat top edge, thinning to a point that leans up and to the right
     * toward BMO's face above. A tapered pointer with gently concave sides (the natural comic-bubble
     * tail), not a curled hook. Its base dips [overlap] into the panel so the union with the panel
     * fills as one seamless piece. Shared by both surfaces.
     */
    private fun addTail(path: Path, panel: Box, density: Float) {
        val inset = 22f * density   // in from the corner, clear of the corner radius
        val base = 36f * density    // width where the tail meets the bubble edge
        val rise = 32f * density    // how far the tip rises above the bubble
        val lean = 18f * density    // rightward lean of the tip — the "coming from BMO" angle
        val overlap = 6f * density  // dip the base into the panel so the two shapes merge

        val top = panel.top
        val baseY = top + overlap
        val baseLeft = panel.left + inset
        val baseRight = baseLeft + base
        val baseMid = baseLeft + base * 0.5f
        val tipX = baseMid + lean
        val tipY = top - rise

        path.apply {
            moveTo(baseLeft, baseY)
            quadTo(baseMid - 5f * density, top - rise * 0.55f, tipX, tipY) // left side, slight concave
            quadTo(baseMid + 10f * density, top - rise * 0.55f, baseRight, baseY) // right side back to base
            close()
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
