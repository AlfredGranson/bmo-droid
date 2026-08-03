package com.bmodroid.voice

/**
 * Generates the sherpa-onnx `tokens.txt` from a Piper model's `phoneme_id_map` — one `symbol id`
 * line per symbol, ordered by id (the format sherpa's own piper models ship). Kept pure and with a
 * test that regenerates from the real `bmo.onnx.json` and asserts it matches the committed
 * `tokens.txt` asset, so a swapped voice model can't silently drift out of sync with its tokens.
 */
object TokensFile {

    fun generate(phonemeIdMap: Map<String, List<Int>>): String =
        phonemeIdMap.entries
            .sortedBy { it.value.first() }
            .joinToString(separator = "\n", postfix = "\n") { "${it.key} ${it.value.first()}" }
}
