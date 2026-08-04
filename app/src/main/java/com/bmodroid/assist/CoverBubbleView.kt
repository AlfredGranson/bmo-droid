package com.bmodroid.assist

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View

/**
 * The speech bubble as a real [View], for the cover overlay (an accessibility window, where —
 * unlike the wallpaper — touches are delivered reliably). Sits on top of the face image; draws
 * the current [AssistState] bubble, routes taps on its `x` / `||` through [BubbleHitTest], and
 * lets the reader drag to scroll a long answer that has grown past its maximum height.
 */
@SuppressLint("ViewConstructor")
class CoverBubbleView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private var scrollUp = 0f
    private var lastTouchY = 0f
    private var scrolling = false

    /** Re-draw when the bubble state changes. */
    fun refresh() = invalidate()

    override fun onDraw(canvas: Canvas) {
        // Top-right indicator, even with no bubble (a continued conversation has no greeting prompt):
        // the recording dot while the mic is live, then the thinking spinner.
        val now = System.currentTimeMillis()
        when (AssistState.faceMode.value) {
            com.bmodroid.frontscreen.FaceMode.Listening ->
                RecordingDot.draw(canvas, 0f, 0f, width.toFloat(), height.toFloat(), now)
            com.bmodroid.frontscreen.FaceMode.Thinking ->
                ThinkingSpinner.draw(canvas, 0f, 0f, width.toFloat(), height.toFloat(), density, now)
            else -> Unit
        }

        val bubble = AssistState.bubble.value ?: return
        val rects = layout(bubble)
        // Auto-follow the newest line while streaming; clamp any manual scroll once it settles.
        scrollUp = if (bubble.streaming) 0f
        else scrollUp.coerceIn(0f, BubbleRenderer.maxScrollPx(rects, bubble.text, density))
        BubbleRenderer.draw(canvas, rects, bubble, density, scrollUp)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // The close `x` must always work (incl. error/greeting bubbles with no countdown).
        val bubble = AssistState.bubble.value ?: return false
        val rects = layout(bubble)
        val hit = BubbleHitTest.hit(rects, event.x, event.y)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (hit != BubbleHit.None) return true // a button press; act on UP
                val maxScroll = BubbleRenderer.maxScrollPx(rects, bubble.text, density)
                if (!bubble.streaming && maxScroll > 0f && rects.text.contains(event.x, event.y)) {
                    scrolling = true
                    lastTouchY = event.y
                    return true
                }
                return false // let the container consume non-button, non-scroll touches
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scrolling) return false
                val maxScroll = BubbleRenderer.maxScrollPx(rects, bubble.text, density)
                scrollUp = (scrollUp + (event.y - lastTouchY)).coerceIn(0f, maxScroll)
                lastTouchY = event.y
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (scrolling) {
                    scrolling = false
                    return true
                }
                when (hit) {
                    BubbleHit.Close -> ConversationController.closeBubble()
                    BubbleHit.Reply -> ConversationController.reply()
                    BubbleHit.Pause -> ConversationController.pauseTimer()
                    BubbleHit.None -> return false
                }
                return true
            }
        }
        return false
    }

    // On the cover, a compact box snapped to the bottom of the screen: up to three lines tall,
    // scrolling beyond that, so BMO's face stays clear above it.
    private fun layout(bubble: BubbleState): BubbleRects =
        BubbleRenderer.rectsSnappedToBottom(
            anchorLeft = width * 0.05f,
            width = width * 0.90f,
            bottomPx = height * 0.96f,
            maxLines = 3,
            minTouchPx = 40f * density,
            density = density,
            text = bubble.text,
        )
}
