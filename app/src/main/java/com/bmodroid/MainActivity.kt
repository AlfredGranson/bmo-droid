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
import com.bmodroid.frontscreen.FrontScreenState
import java.io.File

class MainActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences(PREFS_NAME, MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val initial = readEnabled()
        // Re-publish the persisted intent to the file the shell server reads, so a state
        // that survived in preferences is honoured even if that file was cleared (external
        // storage wiped, a reboot, a fresh server run).
        writeIntentFile(initial)

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var enabled by remember { mutableStateOf(initial) }

                    FrontScreenSettings(
                        enabled = enabled,
                        onEnabledChange = {
                            enabled = it
                            setEnabled(it)
                        },
                        startCommand = START_COMMAND,
                    )
                }
            }
        }
    }

    /** The switch value, persisted in preferences so it survives restarts and reboots. */
    private fun readEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    private fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        writeIntentFile(enabled)
    }

    /**
     * Mirrors the switch to a file in external storage. The switch only records intent;
     * turning the panel on needs shell privilege, so the wake server polls this file.
     */
    private fun writeIntentFile(enabled: Boolean) {
        runCatching {
            File(getExternalFilesDir(null), FrontScreenState.INTENT_FILE_NAME)
                .writeText(FrontScreenState.serialize(enabled))
        }
    }

    private companion object {
        const val PREFS_NAME = "bmo_front_screen"
        const val KEY_ENABLED = "enabled"

        val START_COMMAND = """
            adb shell CLASSPATH=${'$'}(pm path com.bmodroid | cut -d: -f2) \
              app_process / com.bmodroid.shell.WakeServer
        """.trimIndent()
    }
}

@Composable
fun FrontScreenSettings(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    startCommand: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.enable_front_screen),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = enabled, onCheckedChange = onEnabledChange)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.enable_front_screen_description),
            style = MaterialTheme.typography.bodyMedium,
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
