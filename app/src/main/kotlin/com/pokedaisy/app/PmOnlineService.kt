package com.pokedaisy.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Keeps the process running while a Project PM online session is active. Without it Android freezes
 * the app a few seconds after it goes to the background, the relay link drops, and on reconnect the
 * host hands out a new player role, which breaks the pairing used to start co-op battles.
 */
class PmOnlineService : Service() {
    companion object {
        private const val CHANNEL_ID = "pm_online"
        private const val NOTIFICATION_ID = 7833

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, PmOnlineService::class.java))
            } catch (_: Exception) {
                // Not allowed right now (app in the background): the session still works while visible
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PmOnlineService::class.java))
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Online play", NotificationManager.IMPORTANCE_MIN)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Online play")
            .setContentText("Online game in progress. The connection stays open in the background.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
