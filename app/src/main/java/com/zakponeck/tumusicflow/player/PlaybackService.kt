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
    // Gestos con pantalla apagada + Wear OS (vía MediaSession).
    private var sensorManager: android.hardware.SensorManager? = null
    private var proximityNear = false
    private var lastWaveMs = 0L
    private var mediaButtonClicks = 0
    private var mediaButtonFirstMs = 0L
    private var lastQueueKey: String? = null
    private val store by lazy { com.zakponeck.tumusicflow.data.PlaylistStore(this) }
    private val gestureHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val proximityListener = object : android.hardware.SensorEventListener {
        override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
        override fun onSensorChanged(e: android.hardware.SensorEvent) {
            val max = e.sensor.maximumRange
            val near = e.values.firstOrNull()?.let { it < max } ?: return
            // Ola: tapar y destapar el sensor de proximidad con la pantalla apagada.
            if (proximityNear && !near) {
                val now = System.currentTimeMillis()
                val prefs = getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
                if (prefs.getBoolean("gestos_pantalla_apagada", false) && PlayerController.current != null) {
                    if (now - lastWaveMs in 250..900) { lastWaveMs = 0L; PlayerController.toggle() }
                    else { lastWaveMs = now; gestureHandler.postDelayed({
                        if (lastWaveMs == now) { lastWaveMs = 0L; PlayerController.next() }
                    }, 950) }
                }
            }
            proximityNear = near
        }
    }
    private fun updateProximityGesture() {
        val prefs = getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
        val want = prefs.getBoolean("gestos_pantalla_apagada", false) && PlayerController.isPlaying
        val sm = sensorManager ?: (getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager)
            .also { sensorManager = it }
        val sensor = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_PROXIMITY)
        if (sm == null || sensor == null) return
        sm.unregisterListener(proximityListener)
        if (want) sm.registerListener(proximityListener, sensor, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        mediaSession = MediaSessionCompat(this, "TuMusicFlow").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { if (!PlayerController.isPlaying) PlayerController.toggle() }
                override fun onPause() { if (PlayerController.isPlaying) PlayerController.toggle() }
                override fun onSkipToNext() = PlayerController.next()
                override fun onSkipToPrevious() = PlayerController.previous()
                override fun onSeekTo(pos: Long) = PlayerController.seekTo(pos)
                override fun onStop() { if (PlayerController.isPlaying) PlayerController.toggle() }
                override fun onSkipToQueueItem(id: Long) {
                    // Wear OS / Android Auto pueden saltar a un elemento de la cola.
                    com.zakponeck.tumusicflow.core.PlaybackMath
                        .queueIndex(id, PlayerController.queue.size)
                        ?.let { PlayerController.playAt(it) }
                }
                override fun onSetRating(rating: android.support.v4.media.RatingCompat?) {
                    // Corazón en Wear OS / Auto: favorito sí/no.
                    val track = PlayerController.current ?: return
                    if (rating?.hasHeart() == true) store.addFavorite(track)
                    else store.removeFrom(
                        com.zakponeck.tumusicflow.data.PlaylistStore.FAVORITES, track.uri)
                    refresh(this@PlaybackService)
                }
                override fun onCustomAction(action: String?, extras: android.os.Bundle?) {
                    when (action) {
                        ACTION_WEAR_NEXT -> PlayerController.next()
                        ACTION_WEAR_PREVIOUS -> PlayerController.previous()
                        ACTION_WEAR_TOGGLE -> PlayerController.toggle()
                    }
                }
                override fun onMediaButtonEvent(mediaButtonEvent: Intent?): Boolean {
                    val prefs = getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
                    if (!prefs.getBoolean("gestos_pantalla_apagada", false))
                        return super.onMediaButtonEvent(mediaButtonEvent)
                    val event = if (Build.VERSION.SDK_INT >= 33)
                        mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT, android.view.KeyEvent::class.java)
                    else @Suppress("DEPRECATION") mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    if (event == null || event.action != android.view.KeyEvent.ACTION_DOWN) return true
                    when (event.keyCode) {
                        android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> PlayerController.next()
                        android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> PlayerController.previous()
                        android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> if (!PlayerController.isPlaying) PlayerController.toggle()
                        android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> if (PlayerController.isPlaying) PlayerController.toggle()
                        android.view.KeyEvent.KEYCODE_HEADSETHOOK,
                        android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            // 1 toque play/pausa, 2 siguiente, 3 anterior (audífonos, pantalla apagada).
                            val now = System.currentTimeMillis()
                            if (now - mediaButtonFirstMs > 650) { mediaButtonClicks = 0; mediaButtonFirstMs = now }
                            mediaButtonClicks++
                            val clicks = mediaButtonClicks
                            gestureHandler.postDelayed({
                                if (mediaButtonClicks == clicks) {
                                    mediaButtonClicks = 0
                                    when (clicks) {
                                        1 -> PlayerController.toggle()
                                        2 -> PlayerController.next()
                                        else -> PlayerController.previous()
                                    }
                                }
                            }, 680)
                        }
                        else -> return super.onMediaButtonEvent(mediaButtonEvent)
                    }
                    return true
                }
            })
            // Cola visible para Wear OS / Android Auto.
            runCatching { setQueueTitle("Cola de Tu Music Flow") }
            isActive = true
        }
    }

    override fun onDestroy() {
        runCatching { sensorManager?.unregisterListener(proximityListener) }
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
        val override = track?.takeIf { !it.isRadio }?.let {
            com.zakponeck.tumusicflow.data.ArtworkLoader.overrideFile(this, it)
        }?.takeIf { it.exists() }
        val artKey = when {
            override != null -> "override:" + track!!.uri + ":" + override.lastModified()
            else -> artworkUri ?: uri
        }
        val art = if (artKey != null && artKey == cachedArtKey) cachedArt else null
        if (art == null && artKey != null) {
            artExecutor.execute {
                val loaded = loadArtwork(uri, artworkUri, override)
                if (loaded != null) {
                    cachedArtKey = artKey; cachedArt = loaded
                    // MediaSession/ExoPlayer solo en main y con estado fresco:
                    // si pausaste mientras cargaba la portada, la notificación
                    // no debe volver a mostrar "sonando" con posición vieja.
                    gestureHandler.post {
                        if (PlayerController.current?.uri == track?.uri) {
                            val playingNow = PlayerController.isPlaying
                            val positionNow = PlayerController.positionMs.toLong()
                            val durationNow = PlayerController.durationMs.toLong()
                                .takeIf { it > 0 } ?: duration
                            updateMediaSession(title, artist, album, durationNow, positionNow, playingNow, loaded)
                            val updated = buildNotification(title, subtitle, playingNow, positionNow, durationNow, loaded)
                            runCatching {
                                getSystemService(NotificationManager::class.java).notify(NOTIF_ID, updated)
                            }
                        }
                    }
                }
            }
        }
        updateProximityGesture()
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
        // Cola para Wear/Auto: reconstruir 100 items en cada refresh gastaba
        // CPU; solo cuando cambia la cola o la pista actual.
        // Identidad de la lista: editar el centro de la cola también refresca
        // Wear/Auto aunque tamaño, primera, última y actual no cambien.
        val queueKey = System.identityHashCode(PlayerController.queue).toString() + "|" +
            PlayerController.queue.size + "|" + (PlayerController.current?.uri ?: "")
        if (queueKey != lastQueueKey) {
            lastQueueKey = queueKey
            runCatching {
            val queueItems = PlayerController.queue.take(100).mapIndexed { i, t ->
                android.support.v4.media.session.MediaSessionCompat.QueueItem(
                    android.support.v4.media.MediaDescriptionCompat.Builder()
                        .setMediaId(i.toString()).setTitle(t.title)
                        .setSubtitle(t.artist).setDescription(t.album).build(), i.toLong())
            }
            session.setQueue(queueItems)
            }
        }
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, album)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, artist)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_DESCRIPTION, album)
                .putString(MediaMetadataCompat.METADATA_KEY_GENRE,
                    PlayerController.current?.genre.orEmpty())
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)
                .apply {
                    if (art != null) putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art)
                    val cur = PlayerController.current
                    if (cur != null) {
                        val fav = store.isFavorite(cur)
                        putRating(MediaMetadataCompat.METADATA_KEY_USER_RATING,
                            android.support.v4.media.RatingCompat.newHeartRating(fav))
                    }
                }
                .build()
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO or PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM or
                        PlaybackStateCompat.ACTION_SET_RATING
                )
                .setActiveQueueItemId(PlayerController.index.toLong())
                .addCustomAction(ACTION_WEAR_TOGGLE,
                    if (playing) "Pausar" else "Reproducir",
                    if (playing) android.R.drawable.ic_media_pause
                    else android.R.drawable.ic_media_play)
                .addCustomAction(ACTION_WEAR_NEXT, "Siguiente", android.R.drawable.ic_media_next)
                .addCustomAction(ACTION_WEAR_PREVIOUS, "Anterior", android.R.drawable.ic_media_previous)
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    position, if (playing) PlayerController.speed else 0f, SystemClock.elapsedRealtime()
                )
                .build()
        )
    }

    private fun loadArtwork(uri: String?, artworkUri: String?,
                            override: java.io.File? = null): Bitmap? {
        if (override != null && override.exists()) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                override.inputStream().use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 384 &&
                    bounds.outHeight / (sample * 2) >= 384) sample *= 2
                override.inputStream().use {
                    BitmapFactory.decodeStream(it, null,
                        BitmapFactory.Options().apply { inSampleSize = sample })
                }
            }.getOrNull()?.let { return it }
        }
        if (Build.VERSION.SDK_INT >= 29 && uri != null &&
            (uri.startsWith("content://") || uri.startsWith("file:"))) {
            runCatching { contentResolver.loadThumbnail(Uri.parse(uri), Size(384, 384), null) }
                .getOrNull()?.let { return it }
        }
        if (!artworkUri.isNullOrBlank() &&
            (artworkUri.startsWith("content://") || artworkUri.startsWith("file:"))) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(Uri.parse(artworkUri))?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 384 && bounds.outHeight / (sample * 2) >= 384) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                contentResolver.openInputStream(Uri.parse(artworkUri))?.use { BitmapFactory.decodeStream(it, null, opts) }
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
            .apply {
                val album = PlayerController.current?.album.orEmpty()
                if (album.isNotBlank() && !subtitle.contains(album)) setSubText(album)
            }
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
        com.zakponeck.tumusicflow.core.PlaybackMath.notificationProgress(position, duration)
            ?.let { builder.setProgress(1000, it, false) }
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
        const val ACTION_WEAR_TOGGLE = "com.zakponeck.tumusicflow.WEAR_TOGGLE"
        const val ACTION_WEAR_NEXT = "com.zakponeck.tumusicflow.WEAR_NEXT"
        const val ACTION_WEAR_PREVIOUS = "com.zakponeck.tumusicflow.WEAR_PREVIOUS"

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
