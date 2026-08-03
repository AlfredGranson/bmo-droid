package com.bmodroid.gemini

import org.junit.Assert.assertEquals
import org.junit.Test

class ApiKeyMaskTest {

    @Test
    fun `blank key previews as empty`() {
        assertEquals("", ApiKeyMask.preview(""))
        assertEquals("", ApiKeyMask.preview("   "))
    }

    @Test
    fun `a real-length key shows first and last four`() {
        assertEquals("AIza…7f3c", ApiKeyMask.preview("AIzaSyD1234567890abcdef7f3c"))
    }

    @Test
    fun `short keys are fully masked so nothing meaningful leaks`() {
        assertEquals("…", ApiKeyMask.preview("AIza"))
        assertEquals("…", ApiKeyMask.preview("12345678"))
    }

    @Test
    fun `surrounding whitespace is ignored`() {
        assertEquals("AIza…7f3c", ApiKeyMask.preview("  AIzaSyD1234567890abcdef7f3c  "))
    }
}
