package com.bmodroid.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.bmodroid.assist.AssistantRole
import com.bmodroid.frontscreen.BootId
import com.bmodroid.frontscreen.FrontScreenState
import com.bmodroid.frontscreen.SettingsStore
import java.io.File

/**
 * Starts the shell server automatically after boot — but only if the persisted master
 * switch is on. If it was left off, boot does nothing, matching the user's intent.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        // The assistant takeover is off after a reboot until the app is opened (it hijacks the
        // power button), so hand the gesture back to stock if BMO still holds it.
        if (AssistantRole.isClaimed(context)) {
            AssistantRole.release(context)
            Log.i(TAG, "released assistant on boot — power button back to stock")
        }

        val settings = SettingsStore(context)
        if (!settings.load().masterEnabled) {
            Log.i(TAG, "master off — not auto-starting")
            return
        }

        // Apply the persisted settings for this boot, then let the server start.
        settings.armedBootId = BootId.current()
        val effective = settings.effective()
        writeControl(context, "run")
        writeMainScreen(context, effective.effectiveMain)

        Log.i(TAG, "master on — starting server after boot")
        AdbStartService.start(context)
    }

    private fun writeControl(context: Context, value: String) {
        runCatching {
            File(context.getExternalFilesDir(null), FrontScreenState.CONTROL_FILE_NAME)
                .writeText(value)
        }
    }

    private fun writeMainScreen(context: Context, enabled: Boolean) {
        runCatching {
            File(context.getExternalFilesDir(null), FrontScreenState.MAIN_FILE_NAME)
                .writeText(if (enabled) "on" else "off")
        }
    }

    private companion object {
        const val TAG = "BmoBoot"
    }
}
