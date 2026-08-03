package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class FacePlaylistTest {

    @Test
    fun `every animate step names a known state`() {
        val random = Random(1)
        repeat(1_000) {
            val step = FacePlaylist.next(random)
            if (step is FaceStep.Animate) {
                assertTrue(
                    "unexpected state ${step.state}",
                    step.state in FacePlaylist.AMBIENT_STATES,
                )
            }
        }
    }

    @Test
    fun `rests roughly half the time`() {
        val random = Random(42)
        val n = 10_000
        val rests = (0 until n).count { FacePlaylist.next(random) == FaceStep.Rest }

        // 50% target; allow a generous band so the test is not flaky.
        assertTrue("rest share was ${rests.toDouble() / n}", rests in (n * 0.45).toInt()..(n * 0.55).toInt())
    }

    @Test
    fun `each animation state actually comes up over many draws`() {
        val random = Random(7)
        val seen = mutableSetOf<String>()
        repeat(5_000) {
            (FacePlaylist.next(random) as? FaceStep.Animate)?.let { seen += it.state }
        }

        assertEquals(FacePlaylist.AMBIENT_STATES.toSet(), seen)
    }

    @Test
    fun `the rest asset lives under the rest state folder`() {
        assertTrue(FacePlaylist.REST_ASSET.startsWith("faces/${FacePlaylist.REST_STATE}/"))
    }

    @Test
    fun `the ambient pool never selects speaking or error`() {
        // BMO must not randomly look like he is talking or erroring when idle.
        assertTrue("speaking" !in FacePlaylist.AMBIENT_STATES)
        assertTrue("error" !in FacePlaylist.AMBIENT_STATES)
    }

    @Test
    fun `all states is a superset of the ambient pool and includes speaking and error`() {
        assertTrue(FacePlaylist.ALL_STATES.containsAll(FacePlaylist.AMBIENT_STATES))
        assertTrue("speaking" in FacePlaylist.ALL_STATES)
        assertTrue("error" in FacePlaylist.ALL_STATES)
    }
}
