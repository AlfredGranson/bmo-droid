package com.bmodroid.voice

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class TokensFileTest {

    @Test
    fun `the committed tokens file matches what the model config generates`() {
        // Regenerate from the real bmo.onnx.json and assert it equals the committed tokens.txt —
        // so swapping the voice model can't silently leave a stale token file behind.
        val config = JSONObject(File("src/main/assets/voices/bmo.onnx.json").readText())
        val phonemeIdMap = config.getJSONObject("phoneme_id_map")
        val map = phonemeIdMap.keys().asSequence().associateWith { key ->
            val ids = phonemeIdMap.getJSONArray(key)
            (0 until ids.length()).map { ids.getInt(it) }
        }

        val committed = File("src/main/assets/voices/tokens.txt").readText()
        assertEquals(committed, TokensFile.generate(map))
    }
}
