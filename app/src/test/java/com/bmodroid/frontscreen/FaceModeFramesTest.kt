package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceModeFramesTest {

    @Test
    fun `cycle index advances in order and wraps`() {
        // Three frames, 500ms each.
        assertEquals(0, FaceModeFrames.cycleIndex(0L, 3))
        assertEquals(0, FaceModeFrames.cycleIndex(499L, 3))
        assertEquals(1, FaceModeFrames.cycleIndex(500L, 3))
        assertEquals(2, FaceModeFrames.cycleIndex(1_000L, 3))
        assertEquals(0, FaceModeFrames.cycleIndex(1_500L, 3)) // wrapped
    }

    @Test
    fun `cycle index is safe for empty frame lists`() {
        assertEquals(0, FaceModeFrames.cycleIndex(1234L, 0))
    }

    @Test
    fun `speaking flicker uses all frames including the closed-mouth frame 0`() {
        // Including frame 0 (mouth closed) lets the mouth open AND close while talking.
        val seen = mutableSetOf<Int>()
        for (t in 0 until 5_000 step 7) {
            val idx = FaceModeFrames.speakingIndex(t.toLong(), count = 3)
            assertTrue("index out of range at t=$t: $idx", idx in 0..2)
            seen += idx
        }
        assertEquals(setOf(0, 1, 2), seen)
    }

    @Test
    fun `speaking index collapses to 0 for a single frame`() {
        assertEquals(0, FaceModeFrames.speakingIndex(999L, count = 1))
    }

    @Test
    fun `the speaking flicker changes on consecutive slots`() {
        // Regression: seeding Random with a slot that increments by one froze the flicker on a
        // single frame. Consecutive 60ms slots must actually move the mouth.
        val indices = (0 until 30).map {
            FaceModeFrames.speakingIndex(it * FaceModeFrames.SPEAK_MS, count = 3)
        }
        assertTrue("flicker is stuck on one frame: $indices", indices.toSet().size > 1)
        val changes = (1 until indices.size).count { indices[it] != indices[it - 1] }
        assertTrue("flicker changes too rarely ($changes in 30): $indices", changes >= 5)
    }

    @Test
    fun `each mode ticks at its own rate`() {
        assertEquals(FaceModeFrames.SPEAK_MS, FaceModeFrames.intervalMillis(FaceMode.Speaking))
        assertEquals(FaceModeFrames.INDICATOR_TICK_MS, FaceModeFrames.intervalMillis(FaceMode.Listening))
        assertEquals(FaceModeFrames.INDICATOR_TICK_MS, FaceModeFrames.intervalMillis(FaceMode.Thinking))
        assertEquals(FaceSchedule.FRAME_MS, FaceModeFrames.intervalMillis(FaceMode.Ambient))
    }
}
