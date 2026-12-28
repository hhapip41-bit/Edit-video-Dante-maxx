package com.example.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Minimal foreground notification host for active video exports.
 * Keeps export alive cleanly and displays live rendering percentage when user switches apps.
 */
class DanteExportService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel(this)
        val notification = buildNotification(
            context = this,
            text = intent?.getStringExtra(EXTRA_TITLE) ?: "Mengekspor video Dante Cut…",
            progressPercent = 0,
            indeterminate = true,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    companion object {
        const val CHANNEL_ID = "dante_cut_export"
        const val NOTIFICATION_ID = 2401
        const val ACTION_STOP = "com.example.dantecut.STOP_EXPORT_SERVICE"
        const val EXTRA_TITLE = "extra_title"

        fun notifyProgress(context: Context, percent: Int, text: String) {
            runCatching {
                ensureChannel(context)
                val mgr = context.getSystemService(NotificationManager::class.java) ?: return
                val clamped = percent.coerceIn(0, 100)
                val notification = buildNotification(
                    context = context,
                    text = text,
                    progressPercent = clamped,
                    indeterminate = false,
                )
                mgr.notify(NOTIFICATION_ID, notification)
            }
        }

        private fun buildNotification(
            context: Context,
            text: String,
            progressPercent: Int,
            indeterminate: Boolean,
        ): Notification {
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context)
            }
            return builder
                .setContentTitle("Dante Cut")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setProgress(100, progressPercent, indeterminate)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build()
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val mgr = context.getSystemService(NotificationManager::class.java) ?: return
                mgr.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Ekspor Dante Cut", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }
}
