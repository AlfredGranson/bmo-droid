package com.bmodroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.bmodroid.adb.AdbStarter
import com.bmodroid.assist.AssistantRole
import com.bmodroid.assist.ConversationController
import com.bmodroid.boot.AdbStartService
import com.bmodroid.frontscreen.BootId
import com.bmodroid.frontscreen.DeviceCapabilities
import com.bmodroid.frontscreen.FrontScreenState
import com.bmodroid.frontscreen.FaceFrames
import com.bmodroid.frontscreen.ServerHeartbeat
import com.bmodroid.frontscreen.SettingsStore
import com.bmodroid.gemini.ApiKeyMask
import com.bmodroid.setup.FixKind
import com.bmodroid.setup.Requirement
import com.bmodroid.setup.RequirementStatus
import com.bmodroid.setup.Requirements
import com.bmodroid.setup.SetupChecks
import com.bmodroid.wallpaper.LockWallpaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the settings screen shows about the helper server. */
enum class Status { RUNNING, STOPPED, NEEDS_SETUP, NEEDS_PAIRING, START_FAILED }

private const val REQ_MICROPHONE = 4201

class MainActivity : ComponentActivity() {

    private val settings by lazy { SettingsStore(this) }

    /** Live setup requirements for the panel; re-checked on every resume. */
    private val requirements = mutableStateOf<List<Requirement>>(emptyList())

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
        // Apply the persisted assistant takeover (claims/releases the power-button gesture).
        applyAssistant(initial.effectiveAssist)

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
                    var assistEnabled by remember { mutableStateOf(initial.assistEnabled) }
                    var voiceEnabled by remember { mutableStateOf(initial.voiceEnabled) }
                    var mockEnabled by remember { mutableStateOf(initial.geminiMockEnabled) }
                    var apiKey by remember { mutableStateOf(initial.geminiApiKey) }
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
                                applyAssistant(assistEnabled)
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
                                applyAssistant(false)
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
                        assistEnabled = assistEnabled,
                        onAssistChange = {
                            assistEnabled = it
                            settings.update { current -> current.copy(assistEnabled = it) }
                            applyAssistant(it && masterEnabled)
                        },
                        voiceEnabled = voiceEnabled,
                        onVoiceChange = {
                            voiceEnabled = it
                            settings.update { current -> current.copy(voiceEnabled = it) }
                            // Turning it off mid-answer goes silent immediately; the bubble stays.
                            if (!it) ConversationController.silenceVoice()
                        },
                        mockEnabled = mockEnabled,
                        onMockChange = {
                            mockEnabled = it
                            settings.update { current -> current.copy(geminiMockEnabled = it) }
                        },
                        hasCoverDisplay = hasCoverDisplay,
                        status = status,
                        apiKey = apiKey,
                        onApiKeyChange = { key ->
                            apiKey = key
                            settings.update { it.copy(geminiApiKey = key) }
                        },
                        requirements = requirements.value,
                        onFix = ::onFix,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The user grants these in other apps/screens and comes back — re-check so rows are fresh.
        requirements.value = SetupChecks.evaluate(this)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        requirements.value = SetupChecks.evaluate(this)
    }

    /** Act on a setup row's fix button. Every launch is wrapped so a missing OEM screen never crashes. */
    private fun onFix(fix: FixKind) {
        when (fix) {
            FixKind.OpenAccessibilitySettings ->
                launchOrSettings(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))

            FixKind.RequestAssistantRole -> {
                val roleManager = getSystemService(android.app.role.RoleManager::class.java)
                val intent = roleManager?.createRequestRoleIntent(android.app.role.RoleManager.ROLE_ASSISTANT)
                if (intent != null) launchOrSettings(intent)
                else launchOrSettings(android.content.Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS))
            }

            FixKind.RequestMicrophone ->
                requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_MICROPHONE)

            FixKind.CopyAdbGrant -> {
                val clipboard = getSystemService(android.content.ClipboardManager::class.java)
                clipboard?.setPrimaryClip(
                    android.content.ClipData.newPlainText("adb", SetupChecks.WRITE_SECURE_SETTINGS_ADB),
                )
                android.widget.Toast.makeText(this, R.string.setup_copied, android.widget.Toast.LENGTH_SHORT).show()
            }

            FixKind.StartWakeServer -> AdbStartService.start(this)

            FixKind.FocusApiKey -> Unit // the key field is above the panel
        }
    }

    private fun launchOrSettings(intent: android.content.Intent) {
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }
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

    /**
     * Claim or release the power-button assistant per the (master-gated) assistant setting. Off
     * hands the gesture back to stock Gemini and tears down any conversation in flight.
     */
    private fun applyAssistant(enabled: Boolean) {
        if (enabled) {
            AssistantRole.claim(this)
            // Warm the voice model now so BMO's spoken greeting isn't slow on the first press.
            ConversationController.prewarm(this)
        } else {
            AssistantRole.release(this)
            ConversationController.stop()
        }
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
    assistEnabled: Boolean,
    onAssistChange: (Boolean) -> Unit,
    voiceEnabled: Boolean,
    onVoiceChange: (Boolean) -> Unit,
    mockEnabled: Boolean,
    onMockChange: (Boolean) -> Unit,
    hasCoverDisplay: Boolean,
    status: Status,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    requirements: List<Requirement>,
    onFix: (FixKind) -> Unit,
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
        SettingRow(
            title = stringResource(R.string.enable_assistant),
            description = stringResource(R.string.enable_assistant_description),
            checked = assistEnabled,
            onCheckedChange = onAssistChange,
            enabled = childrenEnabled,
        )
        Spacer(modifier = Modifier.height(24.dp))
        SettingRow(
            title = stringResource(R.string.enable_voice),
            description = stringResource(R.string.enable_voice_description),
            checked = voiceEnabled,
            onCheckedChange = onVoiceChange,
            enabled = childrenEnabled,
        )
        Spacer(modifier = Modifier.height(24.dp))
        SettingRow(
            title = stringResource(R.string.enable_mock_gemini),
            description = stringResource(R.string.enable_mock_gemini_description),
            checked = mockEnabled,
            onCheckedChange = onMockChange,
            enabled = childrenEnabled,
        )
        Spacer(modifier = Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(24.dp))
        ApiKeyRow(apiKey = apiKey, onApiKeyChange = onApiKeyChange)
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

        if (requirements.isNotEmpty()) {
            Spacer(modifier = Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(24.dp))
            SetupSection(requirements = requirements, onFix = onFix)
        }
    }
}

@Composable
private fun SetupSection(requirements: List<Requirement>, onFix: (FixKind) -> Unit) {
    Text(text = stringResource(R.string.setup_title), style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = stringResource(
            if (Requirements.isReady(requirements)) R.string.setup_ready else R.string.setup_incomplete,
        ),
        style = MaterialTheme.typography.bodyMedium,
    )
    Spacer(modifier = Modifier.height(12.dp))

    requirements.forEach { requirement ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(requirement.label, style = MaterialTheme.typography.titleMedium)
                Text(
                    requirement.why,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            StatusPill(requirement.status)
        }
        requirement.fix?.let { fix ->
            TextButton(onClick = { onFix(fix) }) { Text(stringResource(fixLabel(fix))) }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun StatusPill(status: RequirementStatus) {
    val (labelRes, color) = when (status) {
        RequirementStatus.Granted -> R.string.setup_status_ready to Color(0xFF2E7D32)
        RequirementStatus.Missing -> R.string.setup_status_missing to Color(0xFFB26A00)
        RequirementStatus.Unavailable -> R.string.setup_status_unavailable to Color(0xFF757575)
    }
    Text(text = stringResource(labelRes), style = MaterialTheme.typography.labelLarge, color = color)
}

private fun fixLabel(fix: FixKind): Int = when (fix) {
    FixKind.OpenAccessibilitySettings -> R.string.setup_fix_open_settings
    FixKind.RequestAssistantRole -> R.string.setup_fix_set_assistant
    FixKind.RequestMicrophone -> R.string.setup_fix_grant_mic
    FixKind.CopyAdbGrant -> R.string.setup_fix_copy_command
    FixKind.StartWakeServer -> R.string.setup_fix_start
    FixKind.FocusApiKey -> R.string.setup_fix_open_settings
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

/**
 * The Gemini API-key field. Editable while empty (or after tapping Change); once a key is saved
 * it collapses to a masked preview so the full value is not shown with people around.
 */
@Composable
private fun ApiKeyRow(
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
) {
    var editing by remember { mutableStateOf(apiKey.isBlank()) }
    // Re-seed the draft whenever the saved key changes (e.g. after a save collapses the row).
    var draft by remember(apiKey) { mutableStateOf(apiKey) }

    Text(
        text = stringResource(R.string.gemini_api_key),
        style = MaterialTheme.typography.titleMedium,
    )
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = stringResource(R.string.gemini_api_key_description),
        style = MaterialTheme.typography.bodyMedium,
    )
    Spacer(modifier = Modifier.height(8.dp))

    if (editing) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.gemini_api_key_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(
            onClick = {
                val trimmed = draft.trim()
                onApiKeyChange(trimmed)
                // Collapse to the masked view once a real key is saved; stay open if cleared.
                editing = trimmed.isEmpty()
            },
        ) { Text(stringResource(R.string.gemini_api_key_save)) }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = ApiKeyMask.preview(apiKey).ifEmpty {
                    stringResource(R.string.gemini_api_key_missing)
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { draft = apiKey; editing = true }) {
                Text(stringResource(R.string.gemini_api_key_change))
            }
        }
    }
}
