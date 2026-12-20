package com.zakponeck.tumusicflow.auto

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.MediaBrowserServiceCompat
import com.zakponeck.tumusicflow.data.MusicRepository
import com.zakponeck.tumusicflow.data.Track
import com.zakponeck.tumusicflow.player.PlayerController
import java.util.concurrent.Executors

/** Android Auto básico: explorar canciones/radios y controlar la reproducción. Sin Spotify. */
class AutoMediaService : MediaBrowserServiceCompat() {
    private lateinit var session: MediaSessionCompat
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var songs: List<Track> = emptyList()
    @Volatile private var radios: List<Track> = emptyList()

    override fun onCreate() {
        super.onCreate()
        session = MediaSessionCompat(this, "TuMusicFlowAuto").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { if (!PlayerController.isPlaying) PlayerController.toggle(); updateState() }
                override fun onPause() { if (PlayerController.isPlaying) PlayerController.toggle(); updateState() }
                override fun onSkipToNext() { PlayerController.next(); updateState() }
                override fun onSkipToPrevious() { PlayerController.previous(); updateState() }
                override fun onSeekTo(pos: Long) { PlayerController.seekTo(pos.toInt()); updateState() }
                override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                    if (mediaId != null) playMediaId(mediaId)
                }
                override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                    val q = query.orEmpty().trim().lowercase()
                    executor.execute {
                        loadAll()
                        val found = (songs + radios).firstOrNull {
                            q.isBlank() || it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
                        }
                        if (found != null) playTrack(found)
                    }
                }
            })
            isActive = true
        }
        sessionToken = session.sessionToken
        updateState()
        ticker.postDelayed(tickRunnable, 1000)
    }

    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private val tickRunnable = object : Runnable {
        // Mantiene al día título, posición y botón play/pausa que muestra Android Auto.
        override fun run() { runCatching { updateState() }; ticker.postDelayed(this, 1000) }
    }

    override fun onDestroy() {
        ticker.removeCallbacks(tickRunnable)
        runCatching { executor.shutdownNow() }
        runCatching { session.isActive = false; session.release() }
        super.onDestroy()
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot =
        BrowserRoot(ROOT, null)

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowserCompat.MediaItem>>) {
        result.detach()
        executor.execute {
            val items = mutableListOf<MediaBrowserCompat.MediaItem>()
            when (parentId) {
                ROOT -> {
                    items += browsable(SONGS, "Canciones", "Tu música local")
                    items += browsable(RADIOS, "Radio", "Estaciones incluidas")
                }
                SONGS -> { loadAll(); songs.take(500).forEach { items += playable("song:" + it.uri, it) } }
                RADIOS -> { loadAll(); radios.forEach { items += playable("radio:" + it.uri, it) } }
            }
            result.sendResult(items)
        }
    }

    private fun loadAll() {
        if (songs.isEmpty()) songs = runCatching { MusicRepository.loadLocalMusic(this) }.getOrDefault(emptyList())
        if (radios.isEmpty()) radios = runCatching { MusicRepository.loadBundledRadio(this) }.getOrDefault(emptyList())
    }

    private fun playMediaId(mediaId: String) {
        executor.execute {
            loadAll()
            val uri = mediaId.substringAfter(':', "")
            val track = (songs + radios).firstOrNull { it.uri == uri } ?: return@execute
            playTrack(track)
        }
    }

    private fun playTrack(track: Track) {
        val list = if (track.isRadio) radios else songs
        val index = list.indexOfFirst { it.uri == track.uri }.coerceAtLeast(0)
        // ExoPlayer debe tocarse en el hilo principal.
        android.os.Handler(mainLooper).post {
            PlayerController.playQueue(this, list.ifEmpty { listOf(track) }, index)
            updateState()
        }
    }

    private fun updateState() {
        val track = PlayerController.current
        if (track != null) {
            session.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, track.uri)
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.artist)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, track.album)
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, track.durationMs)
                    .build()
            )
        }
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH
                )
                .setState(
                    if (PlayerController.isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    PlayerController.positionMs.toLong(),
                    if (PlayerController.isPlaying) PlayerController.speed else 0f,
                    SystemClock.elapsedRealtime()
                ).build()
        )
    }

    private fun browsable(id: String, title: String, subtitle: String): MediaBrowserCompat.MediaItem {
        val desc = MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(subtitle).build()
        return MediaBrowserCompat.MediaItem(desc, MediaBrowserCompat.MediaItem.FLAG_BROWSABLE)
    }

    private fun playable(id: String, track: Track): MediaBrowserCompat.MediaItem {
        val desc = MediaDescriptionCompat.Builder()
            .setMediaId(id).setTitle(track.title)
            .setSubtitle(track.subtitle)
            .setMediaUri(Uri.parse(track.uri))
            .build()
        return MediaBrowserCompat.MediaItem(desc, MediaBrowserCompat.MediaItem.FLAG_PLAYABLE)
    }

    companion object {
        private const val ROOT = "root"
        private const val SONGS = "songs"
        private const val RADIOS = "radios"
    }
}
