package com.bmodroid.frontscreen

import java.io.File

/**
 * The kernel's per-boot identifier.
 *
 * `/proc/sys/kernel/random/boot_id` is a UUID regenerated on every boot and is
 * world-readable, so both the app and the shell-side server can read it. Anchoring the
 * runtime activation to it makes the feature default to off after a reboot until the app
 * re-arms it for the current boot.
 */
object BootId {
    private const val PATH = "/proc/sys/kernel/random/boot_id"

    /** The current boot id, or empty if it cannot be read (treated as "never armed"). */
    fun current(): String =
        runCatching { File(PATH).readText().trim() }.getOrDefault("")
}
