package com.bmodroid.frontscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class FrontScreenStateTest {

    @Test
    fun `builds the wake-request path the server polls`() {
        assertEquals(
            "/storage/emulated/0/Android/data/com.bmodroid/files/wake_request.state",
            FrontScreenState.filePathFor("com.bmodroid", FrontScreenState.WAKE_FILE_NAME),
        )
    }
}
