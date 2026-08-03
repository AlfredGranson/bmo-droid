package com.bmodroid.adb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlin.concurrent.thread

/**
 * Test hook: pairs via a broadcast so triggering it does not bring an activity to the
 * foreground — which would dismiss the system pairing dialog and close its port. Lets the
 * pairing run while that dialog stays open.
 *
 *   am broadcast -a com.bmodroid.PAIR --ei pair_port N --es code C -n com.bmodroid/.adb.AdbPairReceiver
 */
class AdbPairReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val port = intent.getIntExtra("pair_port", -1)
        val code = intent.getStringExtra("code").orEmpty()
        val app = context.applicationContext
        thread {
            val result = runCatching {
                val ok = AdbManager.getInstance(app).pair("127.0.0.1", port, code.trim())
                if (ok) "Paired ✓" else "pair() returned false"
            }.getOrElse { "Pairing failed: ${it.javaClass.simpleName}: ${it.message}" }
            Log.i(TAG, "PAIR_RESULT: $result")
        }
    }

    private companion object {
        const val TAG = "BmoAdbProto"
    }
}
