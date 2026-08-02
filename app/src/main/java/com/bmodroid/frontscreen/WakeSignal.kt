package com.bmodroid.frontscreen

/**
 * Boot-scoped serialization of a [WakeRequest] for the app→server file.
 *
 * The file lives in external storage and survives reboots, so a stale "on" from a
 * previous boot must not wake the panel before the app has re-armed this boot. Stamping
 * the current boot id and rejecting a mismatch makes the server default to off after a
 * reboot until the accessibility service rewrites the file for the current boot.
 *
 * Format: `<bootId>\n<request>`.
 */
object WakeSignal {

    fun serialize(bootId: String, request: WakeRequest): String =
        "$bootId\n${request.serialize()}"

    fun parse(raw: String?, currentBootId: String): WakeRequest {
        // An empty current boot id means we could not read it — fail safe to off rather
        // than trusting a stamp we cannot verify.
        if (currentBootId.isEmpty()) return WakeRequest.OFF

        val lines = raw?.split("\n") ?: return WakeRequest.OFF
        if (lines.size < 2) return WakeRequest.OFF
        if (lines[0].trim() != currentBootId) return WakeRequest.OFF
        return WakeRequest.parse(lines[1])
    }
}
