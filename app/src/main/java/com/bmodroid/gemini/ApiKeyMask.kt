package com.bmodroid.gemini

/**
 * Renders a saved API key as a short masked preview for the settings screen — the screen gets
 * looked at with other people around, so the full key is never shown once entered.
 *
 * Pure so it unit-tests on the host JVM, matching the repo convention.
 */
object ApiKeyMask {

    /**
     * A masked preview like `AIza…7f3c`: the first and last four characters with the middle
     * hidden. Blank in, blank out; very short keys are fully masked so nothing meaningful leaks.
     */
    fun preview(key: String): String {
        val trimmed = key.trim()
        return when {
            trimmed.isEmpty() -> ""
            trimmed.length <= 8 -> "…"
            else -> "${trimmed.take(4)}…${trimmed.takeLast(4)}"
        }
    }
}
