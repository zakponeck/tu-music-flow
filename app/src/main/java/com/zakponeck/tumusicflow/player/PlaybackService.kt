package com.zakponeck.tumusicflow.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Size
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.zakponeck.tumusicflow.MainActivity
import com.zakponeck.tumusicflow.R
import com.zakponeck.tumusicflow.data.Track

/**
 * Notificación de reproducción con MediaSession: portada, progreso y controles
 * anterior/play-pausa/siguiente en barra de notificaciones y pantalla de bloqueo.
 *
 * Android 13+ exige el permiso POST_NOTIFICATIONS en tiempo de ejecución
 * (lo pide MainActivity al reproducir); sin él, la notificación no aparece
 * aunque el servicio en primer plano sí corra.
 */
class PlaybackService : Service() {
    private var mediaSession: MediaSessionCompat? = null
    private val artExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var cachedArtKey: String? = null
    @Volatile private var cachedArt: Bitmap? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        mediaSession = MediaSessionCompat(this, "TuMusicFlow").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { if (!PlayerController.isPlaying) PlayerController.toggle() }
                override fun onPause() { if (PlayerController.isPlaying) PlayerController.toggle() }
                override fun onSkipToNext() = PlayerController.next()
                override fun onSkipToPrevious() = PlayerController.previous()
                override fun onSeekTo(pos: Long) = PlayerController.seekTo(pos.toInt())
                override fun onStop() { if (PlayerController.isPlaying) PlayerController.toggle() }
            })
            isActive = true
        }
    }

    override fun onDestroy() {
        runCatching { artExecutor.shutdownNow() }
        runCatching { mediaSession?.isActive = false; mediaSession?.release() }
        mediaSession = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> PlayerController.toggle()
            ACTION_NEXT -> PlayerController.next()
            ACTION_PREVIOUS -> PlayerController.previous()
        }
        val track = PlayerController.current
        val title = track?.title ?: intent?.getStringExtra(EXTRA_TITLE) ?: getString(R.string.app_name)
        val subtitle = track?.subtitle ?: intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty()
        val artist = track?.artist?.ifBlank { subtitle } ?: subtitle
        val album = track?.album.orEmpty()
        val uri = if (track?.isRadio == false) track.uri else intent?.getStringExtra(EXTRA_URI)
        val artworkUri = track?.takeIf { !it.isRadio }?.artworkUri
        val playing = PlayerController.isPlaying
        val position = PlayerController.positionMs.toLong()
        val duration = PlayerController.durationMs.toLong()
            .takeIf { it > 0 } ?: (track?.durationMs ?: 0L)
        // Portada: caché o hilo de fondo; onStartCommand no se bloquea
        // decodificando (antes pausar desde la notificación se sentía lento).
        val artKey = artworkUri ?: uri
        val art = if (artKey != null && artKey == cachedArtKey) cachedArt else null
        if (art == null && artKey != null) {
            artExecutor.execute {
                val loaded = loadArtwork(uri, artworkUri)
                if (loaded != null) {
                    cachedArtKey = artKey; cachedArt = loaded
                    // ExoPlayer solo se toca desde el hilo principal.
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        // Solo actualiza si sigue sonando la misma pista.
                        if (PlayerController.current?.let { it.artworkUri == artKey || it.uri == artKey } == true) {
                            val nowPlaying = PlayerController.isPlaying
                            updateMediaSession(title, artist, album,
                                PlayerController.durationMs.toLong().takeIf { it > 0 } ?: duration,
                                PlayerController.positionMs.toLong(), nowPlaying, loaded)
                            val updated = buildNotification(title, subtitle, nowPlaying,
                                PlayerController.positionMs.toLong(),
                                PlayerController.durationMs.toLong().takeIf { it > 0 } ?: duration, loaded)
                            runCatching {
                                getSystemService(NotificationManager::class.java).notify(NOTIF_ID, updated)
                            }
                        }
                    }
                }
            }
        }
        updateMediaSession(title, artist, album, duration, position, playing, art)
        val notification = buildNotification(title, subtitle, playing, position, duration, art)
        // Android 12+ puede negar pasar a primer plano desde segundo plano: no tumbar la app.
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else startForeground(NOTIF_ID, notification)
        }
        if (track == null) {
            // Servicio reiniciado o cola vaciada (p. ej. se borró el archivo que sonaba):
            // no dejar una notificación vacía ni el servicio vivo sin motivo.
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!playing) {
            // En pausa la notificación se queda pero se puede descartar deslizando.
            stopForeground(STOP_FOREGROUND_DETACH)
        }
        // El estado del reproductor vive en memoria: si el sistema mata el proceso,
        // reiniciar el servicio sin cola no serviría de nada.
        return START_NOT_STICKY
    }

    private fun updateMediaSession(
        title: String, artist: String, album: String,
        duration: Long, position: Long, playing: Boolean, art: Bitmap?
    ) {
        val session = mediaSession ?: return
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, album)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)
                .apply { if (art != null) putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art) }
                .build()
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO or PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    position, if (playing) PlayerController.speed else 0f, SystemClock.elapsedRealtime()
                )
                .build()
        )
    }

    private fun loadArtwork(uri: String?, artworkUri: String?): Bitmap? {
        if (Build.VERSION.SDK_INT >= 29 && uri != null) {
            runCatching { contentResolver.loadThumbnail(Uri.parse(uri), Size(384, 384), null) }
                .getOrNull()?.let { return it }
        }
        if (artworkUri != null) {
            runCatching {
                contentResolver.openInputStream(Uri.parse(artworkUri))?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun actionIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this, requestCode,
            Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun buildNotification(
        title: String, subtitle: String, playing: Boolean,
        position: Long, duration: Long, art: Bitmap?
    ): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Canal nuevo: el anterior era IMPORTANCE_LOW y Android no deja
            // subir la importancia de un canal ya creado. Sin sonido ni vibración,
            // pero visible en la barra (LOW la esconde/minimiza en muchos teléfonos).
            val channel = NotificationChannel(
                CHANNEL_ID, getString(R.string.notif_canal), NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
            runCatching { manager.deleteNotificationChannel(OLD_CHANNEL_ID) }
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_music)
            .setContentTitle(title).setContentText(subtitle).setContentIntent(openApp)
            .setOngoing(playing).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .addAction(android.R.drawable.ic_media_previous, "Anterior", actionIntent(ACTION_PREVIOUS, 1))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pausar" else "Reproducir", actionIntent(ACTION_TOGGLE, 2)
            )
            .addAction(android.R.drawable.ic_media_next, "Siguiente", actionIntent(ACTION_NEXT, 3))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        }
        if (duration > 0) {
            builder.setProgress(duration.toInt(), position.toInt().coerceIn(0, duration.toInt()), false)
        }
        if (art != null) builder.setLargeIcon(art)
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "reproduccion_v2"
        private const val OLD_CHANNEL_ID = "reproduccion"
        private const val NOTIF_ID = 1001
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_SUBTITLE = "subtitle"
        private const val EXTRA_URI = "uri"
        const val ACTION_TOGGLE = "com.zakponeck.tumusicflow.TOGGLE"
        const val ACTION_NEXT = "com.zakponeck.tumusicflow.NEXT"
        const val ACTION_PREVIOUS = "com.zakponeck.tumusicflow.PREVIOUS"

        @Volatile private var lastRefreshKey: String? = null
        @Volatile private var lastRefreshMs: Long = 0L

        fun start(context: Context, track: Track) {
            val intent = Intent(context, PlaybackService::class.java)
                .putExtra(EXTRA_TITLE, track.title).putExtra(EXTRA_SUBTITLE, track.subtitle)
                .putExtra(EXTRA_URI, if (track.isRadio) null else track.uri)
            // Android 12+ puede lanzar ForegroundServiceStartNotAllowedException
            // si se intenta desde segundo plano; nunca debe tumbar la app.
            runCatching { ContextCompat.startForegroundService(context.applicationContext, intent) }
        }
        fun refresh(context: Context) {
            val track = PlayerController.current ?: return
            val key = track.uri + "|" + PlayerController.isPlaying + "|" + track.artist
            val now = System.currentTimeMillis()
            if (key == lastRefreshKey && now - lastRefreshMs < 700) return
            lastRefreshKey = key; lastRefreshMs = now
            start(context, track)
        }
    }
}
