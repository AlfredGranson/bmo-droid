package com.bmodroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.bmodroid.adb.AdbStarter
import com.bmodroid.boot.AdbStartService
import com.bmodroid.frontscreen.BootId
import com.bmodroid.frontscreen.DeviceCapabilities
import com.bmodroid.frontscreen.FrontScreenState
import com.bmodroid.frontscreen.FaceFrames
import com.bmodroid.frontscreen.ServerHeartbeat
import com.bmodroid.frontscreen.SettingsStore
import com.bmodroid.wallpaper.LockWallpaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the settings screen shows about the helper server. */
enum class Status { RUNNING, STOPPED, NEEDS_SETUP, NEEDS_PAIRING, START_FAILED }

class MainActivity : ComponentActivity() {

    private val settings by lazy { SettingsStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val initial = settings.load()
        // Arm the current boot: the accessibility service treats the front screen as off
        // after a reboot until the app has run and applied the persisted setting.
        settings.armedBootId = BootId.current()
        // The main-screen wallpaper has no dependence on the cover display, so the app
        // publishes its state directly for the server rather than routing through the
        // accessibility service — that way it works even when a11y is off. The published
        // value is master-gated, so the master switch controls the wallpaper too.
        writeMainScreen(initial.effectiveMain)
        applyLockWallpaper(initial.effectiveMain)

        // On launch, reflect reality: if the master is on the server should be running,
        // but if it died (or has not been started this boot) surface that rather than lie.
        writeControl(if (initial.masterEnabled) "run" else "shutdown")

        val hasCoverDisplay = DeviceCapabilities.hasCoverDisplay(this)

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var masterEnabled by remember { mutableStateOf(initial.masterEnabled) }
                    var frontEnabled by remember { mutableStateOf(initial.frontScreenEnabled) }
                    var mainEnabled by remember { mutableStateOf(initial.mainScreenEnabled) }
                    var starting by remember { mutableStateOf(false) }
                    var status by remember { mutableStateOf(if (isServerAlive()) Status.RUNNING else Status.STOPPED) }

                    SettingsScreen(
                        masterEnabled = masterEnabled,
                        starting = starting,
                        onMasterChange = { on ->
                            masterEnabled = on
                            settings.update { it.copy(masterEnabled = on) }
                            if (on) {
                                // Turn the server on, and hold the other switches disabled
                                // behind a spinner until it has actually come up.
                                writeControl("run")
                                writeMainScreen(mainEnabled)
                                applyLockWallpaper(mainEnabled)
                                starting = true
                                lifecycleScope.launch {
                                    status = startServerAndWait()
                                    starting = false
                                }
                            } else {
                                // Turn everything off: tell the server to exit, clear state.
                                writeControl("shutdown")
                                writeMainScreen(false)
                                applyLockWallpaper(false)
                                status = Status.STOPPED
                            }
                        },
                        frontEnabled = frontEnabled,
                        onFrontChange = {
                            frontEnabled = it
                            settings.update { current -> current.copy(frontScreenEnabled = it) }
                        },
                        mainEnabled = mainEnabled,
                        onMainChange = {
                            mainEnabled = it
                            settings.update { current -> current.copy(mainScreenEnabled = it) }
                            writeMainScreen(it && masterEnabled)
                            applyLockWallpaper(it && masterEnabled)
                        },
                        hasCoverDisplay = hasCoverDisplay,
                        status = status,
                    )
                }
            }
        }
    }

    /**
     * Starts the shell server and waits for its heartbeat.
     *
     * The actual start runs in [AdbStartService] — a foreground service — not here, so a
     * ~15s adb handshake is not tied to this activity's lifecycle (backgrounding the app
     * mid-start must not cancel it). This only starts the service and polls for liveness.
     */
    private suspend fun startServerAndWait(): Status {
        if (!AdbStarter.hasWriteSecureSettings(this)) return Status.NEEDS_SETUP
        clearOutcome()
        AdbStartService.start(this)
        return withContext(Dispatchers.IO) {
            if (awaitServerAlive()) Status.RUNNING else outcomeStatus()
        }
    }

    /** Polls the heartbeat until the server is alive, or times out. */
    private fun awaitServerAlive(timeoutMs: Long = 20_000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (isServerAlive()) return true
            Thread.sleep(400)
        }
        return isServerAlive()
    }

    private fun clearOutcome() {
        runCatching { File(getExternalFilesDir(null), AdbStarter.OUTCOME_FILE).delete() }
    }

    /** Maps the service's recorded start outcome to a status when the server did not come up. */
    private fun outcomeStatus(): Status {
        val raw = runCatching {
            File(getExternalFilesDir(null), AdbStarter.OUTCOME_FILE).takeIf { it.isFile }?.readText()
        }.getOrNull()?.trim()
        return when (raw) {
            "PairingRequired" -> Status.NEEDS_PAIRING
            "NoWriteSecureSettings" -> Status.NEEDS_SETUP
            else -> Status.START_FAILED
        }
    }

    /** The still idle-BMO inner lock wallpaper follows the main-screen setting. */
    private fun applyLockWallpaper(enabled: Boolean) {
        if (enabled) LockWallpaper.apply(this, FaceFrames.load(assets)) else LockWallpaper.clear(this)
    }

    /** Mirror the (master-gated) main-screen setting to the file the shell server reads. */
    private fun writeMainScreen(enabled: Boolean) {
        runCatching {
            File(getExternalFilesDir(null), FrontScreenState.MAIN_FILE_NAME)
                .writeText(if (enabled) "on" else "off")
        }
    }

    private fun writeControl(value: String) {
        runCatching {
            File(getExternalFilesDir(null), FrontScreenState.CONTROL_FILE_NAME).writeText(value)
        }
    }

    /**
     * Whether the shell server is running, from its heartbeat file. When it is not, both
     * switches silently do nothing (only the server has the privilege to power the cover
     * panel and change the wallpaper), so the UI surfaces this.
     */
    private fun isServerAlive(): Boolean {
        val raw = runCatching {
            File(getExternalFilesDir(null), FrontScreenState.HEARTBEAT_FILE_NAME)
                .takeIf { it.isFile }?.readText()
        }.getOrNull()
        return ServerHeartbeat.isAlive(raw, System.currentTimeMillis())
    }
}

@Composable
fun SettingsScreen(
    masterEnabled: Boolean,
    starting: Boolean,
    onMasterChange: (Boolean) -> Unit,
    frontEnabled: Boolean,
    onFrontChange: (Boolean) -> Unit,
    mainEnabled: Boolean,
    onMainChange: (Boolean) -> Unit,
    hasCoverDisplay: Boolean,
    status: Status,
    modifier: Modifier = Modifier,
) {
    // While the server is starting, the master switch and the feature switches are all
    // locked until it has come up.
    val childrenEnabled = masterEnabled && !starting

    Column(
        modifier = modifier
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        SettingRow(
            title = stringResource(R.string.enable_bmo),
            description = stringResource(R.string.enable_bmo_description),
            checked = masterEnabled,
            onCheckedChange = onMasterChange,
            enabled = !starting,
            trailing = { if (starting) CircularProgressIndicator(Modifier.size(24.dp)) },
        )
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(24.dp))

        SettingRow(
            title = stringResource(R.string.enable_front_screen),
            description = stringResource(
                if (hasCoverDisplay) R.string.enable_front_screen_description
                else R.string.no_cover_display,
            ),
            checked = frontEnabled && hasCoverDisplay,
            onCheckedChange = onFrontChange,
            // No cover display on this device → the front feature can never work here.
            enabled = childrenEnabled && hasCoverDisplay,
        )
        Spacer(modifier = Modifier.height(24.dp))
        SettingRow(
            title = stringResource(R.string.enable_main_screen),
            description = stringResource(R.string.enable_main_screen_description),
            checked = mainEnabled,
            onCheckedChange = onMainChange,
            enabled = childrenEnabled,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = stringResource(
                when {
                    starting -> R.string.server_starting
                    status == Status.RUNNING -> R.string.server_running
                    status == Status.NEEDS_SETUP -> R.string.server_needs_setup
                    status == Status.NEEDS_PAIRING -> R.string.server_needs_pairing
                    status == Status.START_FAILED -> R.string.server_start_failed
                    else -> R.string.server_stopped
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun SettingRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    trailing: @Composable (() -> Unit)? = null,
) {
    val contentAlpha = if (enabled) 1f else 0.38f
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            trailing()
            Spacer(modifier = Modifier.height(0.dp))
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
    )
}
