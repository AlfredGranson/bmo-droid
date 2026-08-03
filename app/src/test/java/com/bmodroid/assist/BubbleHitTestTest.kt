package com.bmodroid.assist

import org.junit.Assert.assertEquals
import org.junit.Test

class BubbleHitTestTest {

    private val rects = BubbleLayout.compute(
        anchorLeft = 100f, anchorTop = 200f, width = 600f, textHeightPx = 50f, minTouchPx = 40f,
    )

    private fun centre(box: Box) = (box.left + box.right) / 2f to (box.top + box.bottom) / 2f

    @Test
    fun `a touch in the close button closes`() {
        val (x, y) = centre(rects.close)
        assertEquals(BubbleHit.Close, BubbleHitTest.hit(rects, x, y))
    }

    @Test
    fun `a touch in the pause button pauses`() {
        val (x, y) = centre(rects.pause)
        assertEquals(BubbleHit.Pause, BubbleHitTest.hit(rects, x, y))
    }

    @Test
    fun `a touch in the reply mic replies`() {
        val (x, y) = centre(rects.reply)
        assertEquals(BubbleHit.Reply, BubbleHitTest.hit(rects, x, y))
    }

    @Test
    fun `a touch in the text hits nothing`() {
        val (x, y) = centre(rects.text)
        assertEquals(BubbleHit.None, BubbleHitTest.hit(rects, x, y))
    }

    @Test
    fun `a touch in the gap between two buttons hits neither`() {
        // The small gap between the pause and reply buttons.
        val x = (rects.pause.right + rects.reply.left) / 2f
        val y = (rects.pause.top + rects.pause.bottom) / 2f
        assertEquals(BubbleHit.None, BubbleHitTest.hit(rects, x, y))
    }

    @Test
    fun `a touch outside the whole bubble hits nothing`() {
        assertEquals(BubbleHit.None, BubbleHitTest.hit(rects, 0f, 0f))
    }
}
