package com.bmodroid.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleLayoutTest {

    private val anchorLeft = 100f
    private val anchorTop = 200f
    private val width = 600f
    private val minTouch = 40f
    private val rects = BubbleLayout.compute(anchorLeft, anchorTop, width, textHeightPx = 50f, minTouch)

    @Test
    fun `the panel is anchored at the top-left and spans the given width`() {
        assertEquals(anchorLeft, rects.panel.left, 0.01f)
        assertEquals(anchorTop, rects.panel.top, 0.01f)
        assertEquals(anchorLeft + width, rects.panel.right, 0.01f)
    }

    @Test
    fun `the panel grows downward as the text gets taller`() {
        val short = BubbleLayout.compute(anchorLeft, anchorTop, width, textHeightPx = 50f, minTouch)
        val tall = BubbleLayout.compute(anchorLeft, anchorTop, width, textHeightPx = 300f, minTouch)
        assertTrue(tall.panel.bottom > short.panel.bottom)
        assertEquals(short.panel.top, tall.panel.top, 0.01f) // only grows down
    }

    @Test
    fun `the three buttons share the top row, ordered pause reply close`() {
        assertEquals(rects.close.top, rects.reply.top, 0.01f)
        assertEquals(rects.close.top, rects.pause.top, 0.01f)
        assertTrue("pause left of reply", rects.pause.right <= rects.reply.left)
        assertTrue("reply left of close", rects.reply.right <= rects.close.left)
        assertTrue(rects.close.right <= rects.panel.right)
    }

    @Test
    fun `the text sits below the button row and uses the full width`() {
        assertTrue("text should start below the buttons", rects.text.top >= rects.close.bottom)
        assertEquals(BubbleLayout.textWidthFor(width), rects.text.width, 0.01f)
        // Full width: left near the panel's left edge, right near its right edge.
        assertTrue(rects.text.left < rects.pause.left)
        assertTrue(rects.text.right >= rects.close.right - 0.01f)
    }

    @Test
    fun `the track is a thin full-width bar below the text`() {
        assertTrue(rects.track.top > rects.text.bottom)
        assertEquals(rects.text.left, rects.track.left, 0.01f)
        assertEquals(rects.text.right, rects.track.right, 0.01f)
        assertTrue("track is thin", rects.track.height < minTouch)
    }

    @Test
    fun `buttons honour the minimum touch size`() {
        listOf(rects.close, rects.reply, rects.pause).forEach {
            assertTrue(it.width >= minTouch - 0.01f)
            assertTrue(it.height >= minTouch - 0.01f)
        }
    }

    @Test
    fun `everything stays inside the panel`() {
        listOf(rects.text, rects.close, rects.reply, rects.pause, rects.track).forEach { box ->
            assertTrue("$box escapes left", box.left >= rects.panel.left - 0.01f)
            assertTrue("$box escapes right", box.right <= rects.panel.right + 0.01f)
            assertTrue("$box escapes top", box.top >= rects.panel.top - 0.01f)
            assertTrue("$box escapes bottom", box.bottom <= rects.panel.bottom + 0.01f)
        }
    }

    @Test
    fun `chrome height plus text height equals the panel height`() {
        val textHeight = 50f
        val panelHeight = rects.panel.height
        assertEquals(panelHeight, BubbleLayout.chromeHeight(width, minTouch) + textHeight, 0.01f)
    }
}
