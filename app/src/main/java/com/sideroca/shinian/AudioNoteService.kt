package com.sideroca.shinian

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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * 音频条后台播放的前台服务：只要 AudioNotePlayer 还在播放，就把进程保持在前台，
 * 锁屏/切到别的 App 也继续播；用户暂停/停止/播完时通知和前台状态一起收起。
 */
class AudioNoteService : Service() {

    companion object {
        private const val CHANNEL_ID = "shinian_audio_playback"
        private const val NOTIFICATION_ID = 4101
        const val ACTION_STOP = "com.sideroca.shinian.ACTION_STOP_AUDIO"

        fun start(ctx: Context) {
            try {
                val i = Intent(ctx, AudioNoteService::class.java)
                ContextCompat.startForegroundService(ctx, i)
            } catch (_: Throwable) {}
        }

        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, AudioNoteService::class.java)) } catch (_: Throwable) {}
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        try {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "笔记音频播放",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "笔记里的音频条后台播放"
                    setSound(null, null)
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        } catch (_: Throwable) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            try { AudioNotePlayer.stop() } catch (_: Throwable) {}
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val stopIntent = Intent(this, AudioNoteService::class.java).setAction(ACTION_STOP)
            val stopPi = PendingIntent.getService(
                this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val openPi = PendingIntent.getActivity(
                this, 2, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val title = AudioNotePlayer.currentTitleOrNull()?.takeIf { it.isNotBlank() } ?: "拾念"
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText("音频播放中")
                .setContentIntent(openPi)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .addAction(android.R.drawable.ic_media_pause, "停止", stopPi)
                .build()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Throwable) {
            // 极端情况下前台服务起不来也不能影响播放器本身
            try { startForeground(NOTIFICATION_ID, buildFallbackNotification()) } catch (_: Throwable) {}
        }
        return START_NOT_STICKY
    }

    private fun buildFallbackNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("拾念")
            .setContentText("音频播放中")
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Throwable) {}
        super.onDestroy()
    }
}
