package com.bmodroid.setup

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import com.bmodroid.assist.AssistantRole
import com.bmodroid.frontscreen.FrontScreenAccessibilityService
import com.bmodroid.frontscreen.FrontScreenState
import com.bmodroid.frontscreen.ServerHeartbeat
import com.bmodroid.frontscreen.SettingsStore
import java.io.File

/** Builds the live list of setup requirements for the panel, checking each against the device. */
object SetupChecks {

    /** The one-time adb grant the user can copy for [RequirementId.WriteSecureSettings]. */
    const val WRITE_SECURE_SETTINGS_ADB =
        "adb shell pm grant com.bmodroid android.permission.WRITE_SECURE_SETTINGS"

    fun evaluate(context: Context): List<Requirement> = Requirements.ordered(
        listOf(
            accessibility(context),
            assistant(context),
            microphone(context),
            apiKey(context),
            writeSecureSettings(context),
            wakeServer(context),
        ),
    )

    private fun accessibility(context: Context): Requirement {
        val component = ComponentName(context, FrontScreenAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        val on = enabled.split(':').any { it.equals(component, ignoreCase = true) }
        return Requirement(
            RequirementId.Accessibility,
            "Accessibility service",
            "Draws BMO's face on the cover display.",
            granted(on),
            if (on) null else FixKind.OpenAccessibilitySettings,
        )
    }

    private fun assistant(context: Context): Requirement {
        val claimed = AssistantRole.isClaimed(context)
        return Requirement(
            RequirementId.Assistant,
            "Digital assistant",
            "Lets a power-button long-press open BMO instead of Google.",
            granted(claimed),
            if (claimed) null else FixKind.RequestAssistantRole,
        )
    }

    private fun microphone(context: Context): Requirement {
        val on = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        return Requirement(
            RequirementId.Microphone,
            "Microphone",
            "Captures your spoken question for the assistant.",
            granted(on),
            if (on) null else FixKind.RequestMicrophone,
        )
    }

    private fun apiKey(context: Context): Requirement {
        val set = SettingsStore(context).load().geminiApiKey.isNotBlank()
        // The key field is right here in settings, so the row is informational (no fix button).
        return Requirement(
            RequirementId.ApiKey,
            "Gemini API key",
            "Needed for the assistant to answer. Paste one in the field above.",
            granted(set),
            null,
        )
    }

    private fun writeSecureSettings(context: Context): Requirement {
        val on = context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
        // Not a runtime permission — it can only be granted once over adb, so the fix is to copy
        // that command. It is still a fixable (Missing) row, not Unavailable.
        return Requirement(
            RequirementId.WriteSecureSettings,
            "Secure settings access",
            "One-time adb grant; lets BMO switch the assistant and enable wireless debugging.",
            granted(on),
            if (on) null else FixKind.CopyAdbGrant,
        )
    }

    private fun wakeServer(context: Context): Requirement {
        val heartbeat = runCatching {
            File(context.getExternalFilesDir(null), FrontScreenState.HEARTBEAT_FILE_NAME)
                .takeIf { it.isFile }?.readText()
        }.getOrNull()
        val alive = ServerHeartbeat.isAlive(heartbeat, System.currentTimeMillis())
        return Requirement(
            RequirementId.WakeServer,
            "Helper service",
            "Powers the cover display and sets the live wallpaper.",
            granted(alive),
            if (alive) null else FixKind.StartWakeServer,
        )
    }

    private fun granted(ok: Boolean) =
        if (ok) RequirementStatus.Granted else RequirementStatus.Missing
}
