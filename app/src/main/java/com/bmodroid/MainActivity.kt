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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.bmodroid.frontscreen.BootId
import com.bmodroid.frontscreen.SettingsStore

class MainActivity : ComponentActivity() {

    private val settings by lazy { SettingsStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val initial = settings.load()
        // Arm the current boot: the accessibility service treats the feature as off after a
        // reboot until the app has run and applied the persisted setting for this boot.
        settings.armedBootId = BootId.current()

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var frontEnabled by remember { mutableStateOf(initial.frontScreenEnabled) }
                    var mainEnabled by remember { mutableStateOf(initial.mainScreenEnabled) }

                    SettingsScreen(
                        frontEnabled = frontEnabled,
                        onFrontChange = {
                            frontEnabled = it
                            settings.update { current -> current.copy(frontScreenEnabled = it) }
                        },
                        mainEnabled = mainEnabled,
                        onMainChange = {
                            mainEnabled = it
                            settings.update { current -> current.copy(mainScreenEnabled = it) }
                        },
                        startCommand = START_COMMAND,
                    )
                }
            }
        }
    }

    private companion object {
        // setsid + nohup + full redirection detaches the server from the adb shell that
        // starts it, so it survives the connection closing and the screen turning off. A
        // plain `app_process` is a child of that shell and dies with it (SIGHUP on
        // screen-off/doze), leaving the panel stuck dark with no way to recover from the app.
        // Re-running this is safe — the server replaces any previous instance itself (by
        // pid file), so this command is always the recovery step.
        val START_COMMAND = """
            adb shell "setsid sh -c 'CLASSPATH=${'$'}(pm path com.bmodroid | cut -d: -f2) \
              nohup app_process / com.bmodroid.shell.WakeServer \
              </dev/null >/data/local/tmp/bmo_server.log 2>&1 &'"
        """.trimIndent()
    }
}

@Composable
fun SettingsScreen(
    frontEnabled: Boolean,
    onFrontChange: (Boolean) -> Unit,
    mainEnabled: Boolean,
    onMainChange: (Boolean) -> Unit,
    startCommand: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        SettingRow(
            title = stringResource(R.string.enable_front_screen),
            description = stringResource(R.string.enable_front_screen_description),
            checked = frontEnabled,
            onCheckedChange = onFrontChange,
        )
        Spacer(modifier = Modifier.height(24.dp))
        SettingRow(
            title = stringResource(R.string.enable_main_screen),
            description = stringResource(R.string.enable_main_screen_description),
            checked = mainEnabled,
            onCheckedChange = onMainChange,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.wake_server_instructions),
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = startCommand, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SettingRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(text = description, style = MaterialTheme.typography.bodyMedium)
}
