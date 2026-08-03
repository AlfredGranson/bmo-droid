package com.bmodroid.assist

/**
 * A plain rectangle, off `android.graphics.RectF` so the bubble's layout maths and hit-testing
 * stay pure and unit-testable. All values are pixels in the target surface's coordinate space.
 */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
}

/** The laid-out pieces of the bubble, all in the target surface's coordinates. */
data class BubbleRects(
    val panel: Box,   // rounded background
    val text: Box,    // wrapped answer text
    val close: Box,   // the `x`, top-right corner
    val reply: Box,   // the mic, just left of the `x` — ask a follow-up
    val track: Box,   // progress bar along the bottom, drains left→right
    val pause: Box,   // the `||`, just left of the reply mic
)

/**
 * Lays the bubble out from a fixed **top-left anchor and width**, growing **downward** to fit the
 * measured text — one line to start (just under BMO's mouth), growing as words stream in. Callers
 * measure the text height (Android side) at [textWidthFor] and pass it in, keeping this pure.
 *
 * The touch targets — pause `||`, reply mic, and close `x` — sit in their own row in the
 * **top-right** (away from the bottom of the screen where launcher icons would cover them). The
 * answer text begins **below** that row and uses the **full width** of the box. A thin full-width
 * progress track runs along the bottom. Buttons are kept at least [minTouchPx] on a side (40dp px).
 */
object BubbleLayout {

    private const val PAD_FRACTION = 0.06f

    /** The width available for wrapped text — the full box width, since text sits below the buttons. */
    fun textWidthFor(width: Float): Float {
        val pad = width * PAD_FRACTION
        return (width - pad * 2f).coerceAtLeast(1f)
    }

    /** Everything but the text — top padding, the button row, the gap, the track, bottom padding. */
    fun chromeHeight(width: Float, minTouchPx: Float): Float {
        val pad = width * PAD_FRACTION
        return pad * 3f + minTouchPx + pad * 0.5f + trackHeight(minTouchPx)
    }

    fun compute(
        anchorLeft: Float,
        anchorTop: Float,
        width: Float,
        textHeightPx: Float,
        minTouchPx: Float,
    ): BubbleRects {
        val pad = width * PAD_FRACTION
        val gap = pad * 0.5f
        val right = anchorLeft + width

        // Top-right button row, right→left: close `x`, reply mic, pause `||`.
        val buttonTop = anchorTop + pad
        val close = Box(right - pad - minTouchPx, buttonTop, right - pad, buttonTop + minTouchPx)
        val reply = Box(close.left - gap - minTouchPx, buttonTop, close.left - gap, buttonTop + minTouchPx)
        val pause = Box(reply.left - gap - minTouchPx, buttonTop, reply.left - gap, buttonTop + minTouchPx)

        // Answer text: below the button row, full width, growing downward.
        val textTop = close.bottom + gap
        val text = Box(anchorLeft + pad, textTop, right - pad, textTop + textHeightPx)

        // Thin full-width drain track along the bottom.
        val trackTop = text.bottom + pad
        val track = Box(anchorLeft + pad, trackTop, right - pad, trackTop + trackHeight(minTouchPx))

        val panel = Box(anchorLeft, anchorTop, right, track.bottom + pad)
        return BubbleRects(panel = panel, text = text, close = close, reply = reply, track = track, pause = pause)
    }

    private fun trackHeight(minTouchPx: Float) = minTouchPx * 0.3f
}

/** What a touch on the bubble hit. */
enum class BubbleHit { Close, Reply, Pause, None }

object BubbleHitTest {
    fun hit(rects: BubbleRects, x: Float, y: Float): BubbleHit = when {
        rects.close.contains(x, y) -> BubbleHit.Close
        rects.reply.contains(x, y) -> BubbleHit.Reply
        rects.pause.contains(x, y) -> BubbleHit.Pause
        else -> BubbleHit.None
    }
}
