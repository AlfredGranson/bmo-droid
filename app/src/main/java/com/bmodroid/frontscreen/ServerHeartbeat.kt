package com.bmodroid.frontscreen

/**
 * Decides whether the shell wake server is alive from its heartbeat file.
 *
 * The server writes wall-clock millis to the heartbeat file each loop (~2/sec). If the
 * most recent value is within [FRESH_MILLIS] of now, the server is running; otherwise it
 * has died (or was never started) and both switches will silently do nothing until it is
 * restarted. Pure so the freshness rule is unit tested.
 */
object ServerHeartbeat {

    /** A heartbeat older than this means the server is not running. */
    const val FRESH_MILLIS = 5_000L

    fun isAlive(rawHeartbeat: String?, nowMillis: Long): Boolean {
        val beat = rawHeartbeat?.trim()?.toLongOrNull() ?: return false
        // A future timestamp (clock changed) is treated as alive rather than dead.
        if (beat > nowMillis) return true
        return nowMillis - beat <= FRESH_MILLIS
    }
}
