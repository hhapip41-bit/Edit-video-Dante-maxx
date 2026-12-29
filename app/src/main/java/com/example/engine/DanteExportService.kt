package com.example.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Foreground notification host for active video exports.
 * Optimized for Android 10 through Android 17 (API 29-37):
 * - Declares FOREGROUND_SERVICE_TYPE_DATA_SYNC on API 29+.
 * - Handles Android 15+ (API 35+) dataSync timeout callback cleanly to avoid system crashes.
 * - Uses PendingIntent.FLAG_IMMUTABLE on notification tap for Android 12+ compliance.
 */
class DanteExportService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForegroundSafely()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        ensureChannel(this)
        val notification = buildNotification(
            context = this,
            text = intent?.getStringExtra(EXTRA_TITLE) ?: "Mengekspor video Dante Cut…",
            progressPercent = 0,
            indeterminate = true,
        )
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        }.getOrDefault(false)
        if (!started) {
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Required safety for Android 15/16/17 (API 35+) dataSync foreground service time limit.
        stopForegroundSafely()
        stopSelf(startId)
    }

    override fun onDestroy() {
        stopForegroundSafely()
        super.onDestroy()
    }

    private fun stopForegroundSafely() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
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
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            val contentIntent = launchIntent?.let {
                PendingIntent.getActivity(
                    context,
                    0,
                    it.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            builder
                .setContentTitle("Dante Cut")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setProgress(100, progressPercent, indeterminate)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
            if (contentIntent != null) {
                builder.setContentIntent(contentIntent)
            }
            return builder.build()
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
