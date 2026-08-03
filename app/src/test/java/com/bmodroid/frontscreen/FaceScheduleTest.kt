package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceScheduleTest {

    @Test
    fun `the same slot always yields the same step`() {
        // Determinism is the whole point: every renderer must agree on a slot.
        for (slot in 0L..500L) {
            assertEquals(FaceSchedule.stepForSlot(slot), FaceSchedule.stepForSlot(slot))
        }
    }

    @Test
    fun `two independent callers agree on the current step`() {
        // Mimics two wallpaper engines computing the step for the same instant.
        val now = 1_234_567_890L
        val slot = Math.floorDiv(now, FaceSchedule.SLOT_MS)

        assertEquals(FaceSchedule.stepForSlot(slot), FaceSchedule.stepForSlot(slot))
    }

    @Test
    fun `every animate step names a known state`() {
        for (slot in 0L..2_000L) {
            (FaceSchedule.stepForSlot(slot) as? FaceStep.Animate)?.let {
                assertTrue(it.state in FacePlaylist.ANIMATION_STATES)
            }
        }
    }

    @Test
    fun `rests roughly half the slots`() {
        val n = 10_000L
        val rests = (0L until n).count { FaceSchedule.stepForSlot(it) == FaceStep.Rest }
        assertTrue("rest share $rests/$n", rests in (n * 0.45).toInt()..(n * 0.55).toInt())
    }
}
