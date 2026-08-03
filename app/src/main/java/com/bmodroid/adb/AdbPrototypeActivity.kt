package com.bmodroid.adb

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Throwaway prototype: prove the app can pair with the device's own adbd over wireless
 * debugging, connect over loopback, and run a shell command as uid 2000 — entirely
 * on-device, no computer. If this works, it becomes the boot self-start mechanism.
 */
class AdbPrototypeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Driveable from adb so the pairing flow can be tested without screen-tapping:
        //   am start -n .../.adb.AdbPrototypeActivity --es action pair --ei pair_port N --es code C
        //   am start -n .../.adb.AdbPrototypeActivity --es action run  --ei connect_port N --es cmd id
        when (intent.getStringExtra("action")) {
            "pair" -> pair(
                intent.getIntExtra("pair_port", -1).toString(),
                intent.getStringExtra("code").orEmpty(),
            ) { android.util.Log.i(TAG, "PAIR_RESULT: $it") }
            "run" -> connectAndRun(
                intent.getIntExtra("connect_port", -1).toString(),
                intent.getStringExtra("cmd").orEmpty().ifBlank { "id" },
            ) { android.util.Log.i(TAG, "RUN_RESULT: $it") }
            "autostart" -> lifecycleScope.launch {
                val r = withContext(Dispatchers.IO) { AdbStarter.start(this@AdbPrototypeActivity) }
                android.util.Log.i(TAG, "AUTOSTART_RESULT: $r")
            }
        }

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AdbPrototypeScreen(
                        onPair = ::pair,
                        onConnectAndRun = ::connectAndRun,
                    )
                }
            }
        }
    }

    private fun pair(pairPort: String, code: String, onResult: (String) -> Unit) {
        val port = pairPort.toIntOrNull()
        if (port == null || code.isBlank()) {
            onResult("Enter a valid pairing port and code.")
            return
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val ok = AdbManager.getInstance(this@AdbPrototypeActivity)
                        .pair(HOST, port, code.trim())
                    if (ok) "Paired ✓" else "Pairing returned false."
                }.getOrElse { "Pairing failed: ${it.javaClass.simpleName}: ${it.message}" }
            }
            onResult(result)
        }
    }

    private fun connectAndRun(connectPort: String, command: String, onResult: (String) -> Unit) {
        val port = connectPort.toIntOrNull()
        if (port == null) {
            onResult("Enter a valid connect port.")
            return
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val adb = AdbManager.getInstance(this@AdbPrototypeActivity)
                    val connected = adb.connect(HOST, port)
                    if (!connected) return@runCatching "connect() returned false."
                    val output = adb.openStream("shell:${command.ifBlank { "id" }}").readAll()
                    "connected ✓\n\$ ${command.ifBlank { "id" }}\n$output"
                }.getOrElse { "Connect/run failed: ${it.javaClass.simpleName}: ${it.message}" }
            }
            onResult(result)
        }
    }

    private companion object {
        const val HOST = "127.0.0.1"
        const val TAG = "BmoAdbProto"
    }
}

@Composable
private fun AdbPrototypeScreen(
    onPair: (pairPort: String, code: String, onResult: (String) -> Unit) -> Unit,
    onConnectAndRun: (connectPort: String, command: String, onResult: (String) -> Unit) -> Unit,
) {
    var pairPort by remember { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("id") }
    var output by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text("ADB self-connect prototype", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "In Developer options → Wireless debugging, open \"Pair device with pairing " +
                "code\" for the pairing port + code. The connect port is on the main " +
                "Wireless debugging screen (after the colon).",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(16.dp))

        Text("1. Pair (one-time)", style = MaterialTheme.typography.titleMedium)
        NumberField("Pairing port", pairPort) { pairPort = it }
        OutlinedTextField(
            value = pairCode,
            onValueChange = { pairCode = it },
            label = { Text("Pairing code") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { onPair(pairPort, pairCode) { output = it } }) { Text("Pair") }

        Spacer(Modifier.height(24.dp))
        Text("2. Connect & run", style = MaterialTheme.typography.titleMedium)
        NumberField("Connect port", connectPort) { connectPort = it }
        OutlinedTextField(
            value = command,
            onValueChange = { command = it },
            label = { Text("Shell command") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { onConnectAndRun(connectPort, command) { output = it } }) {
            Text("Connect & run")
        }

        Spacer(Modifier.height(24.dp))
        Text("Output", style = MaterialTheme.typography.titleMedium)
        Text(output.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun NumberField(label: String, value: String, onValueChange: (String) -> Unit) {
    Row {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
