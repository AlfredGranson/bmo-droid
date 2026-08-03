package com.bmodroid.frontscreen

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceArbiterTest {

    @Test
    fun `face is on main right after the main marks it`() {
        val now = 100_000L
        FaceArbiter.markFaceOnMain(now)

        assertTrue(FaceArbiter.isFaceOnMain(now))
        assertTrue(FaceArbiter.isFaceOnMain(now + 500))
    }

    @Test
    fun `face leaves the main once the mark goes stale`() {
        val now = 200_000L
        FaceArbiter.markFaceOnMain(now)

        // Well past the freshness window: the main stopped showing him (app / lock / page).
        assertFalse(FaceArbiter.isFaceOnMain(now + 5_000))
    }
}
