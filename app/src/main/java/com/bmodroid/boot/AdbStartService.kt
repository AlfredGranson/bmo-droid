package com.bmodroid.boot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import com.bmodroid.adb.AdbStarter
import kotlin.concurrent.thread

/**
 * Foreground service that starts the shell server after boot.
 *
 * A `BOOT_COMPLETED` receiver has almost no time and background-network limits, whereas
 * the self-start does adb over the network — so the work runs here, in a short-lived
 * foreground service, then the service stops itself.
 */
class AdbStartService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        thread {
            val outcome = runCatching { AdbStarter.start(this) }.getOrNull()
            Log.i(TAG, "boot auto-start outcome: $outcome")
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Startup", NotificationManager.IMPORTANCE_LOW),
            )
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("bmo-droid")
            .setContentText("Starting…")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .build()
    }

    companion object {
        private const val TAG = "BmoBoot"
        private const val CHANNEL_ID = "bmo_startup"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            val intent = Intent(context, AdbStartService::class.java)
            context.startForegroundService(intent)
        }
    }
}
