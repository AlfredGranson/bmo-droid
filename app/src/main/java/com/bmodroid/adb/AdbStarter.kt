package com.bmodroid.adb

import android.content.Context
import android.provider.Settings
import android.util.Log
import java.io.File

/** Outcome of trying to start the shell server over the device's own adb. */
sealed interface StartOutcome {
    data object Started : StartOutcome
    data object NoWriteSecureSettings : StartOutcome
    data object PairingRequired : StartOutcome
    data class Failed(val reason: String) : StartOutcome
}

/**
 * Starts the shell [com.bmodroid.shell.WakeServer] on-device, with no computer.
 *
 * Enables wireless debugging (needs WRITE_SECURE_SETTINGS), connects to the device's own
 * adbd over loopback via libadb's mDNS auto-discovery, runs the detached start command as
 * shell, then turns wireless debugging back off to minimise the exposure window. The
 * server it spawns outlives the connection, so dropping the connection and disabling
 * debugging afterwards is fine.
 */
object AdbStarter {

    private const val TAG = "BmoAdbStart"
    private const val CONNECT_TIMEOUT_MS = 15_000L

    /** The detached WakeServer launch — same shape as the manual command, run as shell. */
    private const val START_COMMAND =
        "setsid sh -c 'CLASSPATH=\$(pm path com.bmodroid | cut -d: -f2) " +
            "nohup app_process / com.bmodroid.shell.WakeServer " +
            "</dev/null >/data/local/tmp/bmo_server.log 2>&1 &'"

    const val OUTCOME_FILE = "adb_start_outcome"

    /** Blocking; call off the main thread. */
    fun start(context: Context): StartOutcome {
        val outcome = doStart(context)
        // Persist for the UI, which drives the start via a service and cannot see the return.
        runCatching {
            File(context.applicationContext.getExternalFilesDir(null), OUTCOME_FILE)
                .writeText(outcome::class.simpleName ?: "Failed")
        }
        return outcome
    }

    private fun doStart(context: Context): StartOutcome {
        val app = context.applicationContext
        if (!hasWriteSecureSettings(app)) return StartOutcome.NoWriteSecureSettings

        val wasEnabled = wirelessDebugEnabled(app)
        return try {
            if (!wasEnabled) setWirelessDebug(app, true)
            val adb = AdbManager.getInstance(app)
            if (!adb.autoConnect(app, CONNECT_TIMEOUT_MS)) {
                return StartOutcome.Failed("could not connect to local adbd")
            }
            // The detached launch closes its shell stream the instant it forks, so reading
            // the stream throws even though the command ran — expected, and ignored. The
            // caller confirms the server actually came up via its heartbeat file.
            runCatching { adb.openStream("shell:$START_COMMAND").readAll() }
            adb.close()
            Log.i(TAG, "WakeServer start command issued")
            StartOutcome.Started
        } catch (e: io.github.muntashirakon.adb.AdbPairingRequiredException) {
            StartOutcome.PairingRequired
        } catch (t: Throwable) {
            Log.e(TAG, "start failed", t)
            StartOutcome.Failed(t.message ?: t.javaClass.simpleName)
        } finally {
            // Leave wireless debugging as we found it; the server is already detached.
            if (!wasEnabled) runCatching { setWirelessDebug(app, false) }
        }
    }

    fun hasWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun wirelessDebugEnabled(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, ADB_WIFI, 0) == 1

    private fun setWirelessDebug(context: Context, on: Boolean) {
        Settings.Global.putInt(context.contentResolver, ADB_WIFI, if (on) 1 else 0)
        if (on) Thread.sleep(WIFI_SETTLE_MS) // let adbd advertise its mDNS service
    }

    private const val ADB_WIFI = "adb_wifi_enabled"
    private const val WIFI_SETTLE_MS = 1_500L
}
