package com.example.evkgnssreceiver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

class MeasurementService : Service() {
    private companion object {
        const val CHANNEL = "field_measurements"
        const val NOTIFICATION_ID = 101
        const val STOP = "com.example.evkgnssreceiver.STOP_MEASUREMENT"
    }

    private val manager by lazy { getSystemService(NotificationManager::class.java)!! }
    private var session: MeasurementSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastStatus = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val current = MeasurementSession.current
        if (intent?.action == STOP || current == null || !current.starting) {
            if (intent?.action == STOP) {
                session?.serviceStopped(this, stopAll = true)
                session = null
            }
            if (session == null) stopSelf()
            return START_NOT_STICKY
        }
        try {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "背景持續量測", NotificationManager.IMPORTANCE_LOW)
            )
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification("正在啟動量測"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
            // USB reads and IMU samples must continue between GPS updates with the screen off.
            val power = getSystemService(PowerManager::class.java)!!
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EVK:Measurement").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (error: RuntimeException) {
            Log.w("EVK", "Foreground measurement unavailable", error)
            current.serviceFailed()
            stopSelf()
            return START_NOT_STICKY
        }
        session = current
        current.serviceStarted(this)
        return START_NOT_STICKY
    }

    internal fun updateStatus(status: String) {
        if (status == lastStatus || session == null) return
        lastStatus = status
        manager.notify(NOTIFICATION_ID, notification(status))
    }

    private fun notification(status: String): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MeasurementService::class.java).setAction(STOP), flags
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("EVK GNSS 背景量測中")
            .setContentText(status.replace('\n', ' '))
            .setStyle(NotificationCompat.BigTextStyle().bigText(status))
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "停止記錄並中斷連線", stop)
            .build()
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        session?.serviceStopped(this, stopAll = false)
        session = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
