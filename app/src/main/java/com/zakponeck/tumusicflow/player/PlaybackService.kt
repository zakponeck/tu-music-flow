package com.zakponeck.tumusicflow.player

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
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.zakponeck.tumusicflow.MainActivity
import com.zakponeck.tumusicflow.R
import com.zakponeck.tumusicflow.data.Track

/**
 * Servicio en primer plano mínimo: mantiene vivo el proceso y muestra
 * qué suena. Controles completos MediaSession = v0.2 (roadmap).
 */
class PlaybackService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: getString(R.string.app_name)
        val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty()
        val notification = buildNotification(title, subtitle, intent?.getStringExtra(EXTRA_URI))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        return START_STICKY
    }

    private fun buildNotification(title: String, subtitle: String, uri: String?): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_canal),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (uri != null && Build.VERSION.SDK_INT >= 29) {
            runCatching { contentResolver.loadThumbnail(Uri.parse(uri), Size(256, 256), null) }
                .getOrNull()?.let { builder.setLargeIcon(it) }
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "reproduccion"
        private const val NOTIF_ID = 1001
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_SUBTITLE = "subtitle"
        private const val EXTRA_URI = "uri"

        fun start(context: Context, track: Track) {
            val intent = Intent(context, PlaybackService::class.java)
                .putExtra(EXTRA_TITLE, track.title)
                .putExtra(EXTRA_SUBTITLE, track.subtitle)
                .putExtra(EXTRA_URI, if (track.isRadio) null else track.uri)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
