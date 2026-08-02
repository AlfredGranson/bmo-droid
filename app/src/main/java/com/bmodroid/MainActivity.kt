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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var enabled by remember { mutableStateOf(readState()) }

                    FrontScreenSettings(
                        enabled = enabled,
                        onEnabledChange = {
                            enabled = it
                            writeState(it)
                        },
                        startCommand = START_COMMAND,
                    )
                }
            }
        }
    }

    private fun stateFile(): File =
        File(getExternalFilesDir(null), FrontScreenState.INTENT_FILE_NAME)

    private fun readState(): Boolean = FrontScreenState.parse(
        runCatching { stateFile().takeIf { it.isFile }?.readText() }.getOrNull(),
    )

    /**
     * The switch only records intent. Turning the panel on requires shell privilege, so
     * the wake server polls this file and acts on it.
     */
    private fun writeState(enabled: Boolean) {
        runCatching { stateFile().writeText(FrontScreenState.serialize(enabled)) }
    }

    private companion object {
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
