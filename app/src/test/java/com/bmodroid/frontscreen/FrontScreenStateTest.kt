package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrontScreenStateTest {

    @Test
    fun `serializes both states`() {
        assertEquals("on", FrontScreenState.serialize(true))
        assertEquals("off", FrontScreenState.serialize(false))
    }

    @Test
    fun `round trips through serialization`() {
        assertTrue(FrontScreenState.parse(FrontScreenState.serialize(true)))
        assertFalse(FrontScreenState.parse(FrontScreenState.serialize(false)))
    }

    @Test
    fun `tolerates trailing whitespace and newlines from file writes`() {
        assertTrue(FrontScreenState.parse("on\n"))
        assertTrue(FrontScreenState.parse("  on  "))
    }

    @Test
    fun `is case insensitive`() {
        assertTrue(FrontScreenState.parse("ON"))
        assertTrue(FrontScreenState.parse("On"))
    }

    @Test
    fun `treats a missing file as off`() {
        assertFalse(FrontScreenState.parse(null))
    }

    @Test
    fun `treats empty or garbage content as off`() {
        assertFalse(FrontScreenState.parse(""))
        assertFalse(FrontScreenState.parse("   "))
        assertFalse(FrontScreenState.parse("enabled"))
        assertFalse(FrontScreenState.parse("1"))
        assertFalse(FrontScreenState.parse("true"))
    }

    @Test
    fun `builds the shared path from the package name`() {
        assertEquals(
            "/storage/emulated/0/Android/data/com.bmodroid/files/front_screen.state",
            FrontScreenState.filePathFor("com.bmodroid", FrontScreenState.INTENT_FILE_NAME),
        )
    }

    @Test
    fun `intent and wake request are distinct files`() {
        assertNotEquals(FrontScreenState.INTENT_FILE_NAME, FrontScreenState.WAKE_FILE_NAME)
    }

    @Test
    fun `builds the wake request path the server polls`() {
        assertEquals(
            "/storage/emulated/0/Android/data/com.bmodroid/files/wake_request.state",
            FrontScreenState.filePathFor("com.bmodroid", FrontScreenState.WAKE_FILE_NAME),
        )
    }
}
