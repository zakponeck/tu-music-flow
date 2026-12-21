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

/** Android Auto: canciones, álbumes, artistas, géneros, carpetas y radio. Sin Spotify. */
class AutoMediaService : MediaBrowserServiceCompat() {
    private lateinit var session: MediaSessionCompat
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var songs: List<Track> = emptyList()
    @Volatile private var radios: List<Track> = emptyList()
    @Volatile private var loadedAtMs = 0L

    override fun onCreate() {
        super.onCreate()
        session = MediaSessionCompat(this, "TuMusicFlowAuto").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { if (!PlayerController.isPlaying) PlayerController.toggle(); updateState() }
                override fun onPause() { if (PlayerController.isPlaying) PlayerController.toggle(); updateState() }
                override fun onSkipToNext() { PlayerController.next(); updateState() }
                override fun onSkipToPrevious() { PlayerController.previous(); updateState() }
                override fun onSeekTo(pos: Long) { PlayerController.seekTo(pos); updateState() }
                override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                    if (mediaId != null) playMediaId(mediaId)
                }
                override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                    val q = sinAcentos(query.orEmpty().trim())
                    runCatching { executor.execute {
                        loadAll()
                        val found = (songs + radios).filter {
                            q.isBlank() || sinAcentos(it.title).contains(q) ||
                                sinAcentos(it.artist).contains(q) || sinAcentos(it.album).contains(q)
                        }
                        if (found.isNotEmpty()) {
                            android.os.Handler(mainLooper).post {
                                PlayerController.playQueue(this@AutoMediaService, found.take(200), 0)
                                updateState()
                            }
                        }
                    } }
                }
                override fun onStop() { if (PlayerController.isPlaying) PlayerController.toggle(); updateState() }
                override fun onSkipToQueueItem(id: Long) {
                    com.zakponeck.tumusicflow.core.PlaybackMath
                        .queueIndex(id, PlayerController.queue.size)
                        ?.let { PlayerController.playAt(it); updateState() }
                }
            })
            isActive = true
        }
        sessionToken = session.sessionToken
        updateState()
    }

    override fun onDestroy() {
        runCatching { executor.shutdownNow() }
        runCatching { session.isActive = false; session.release() }
        super.onDestroy()
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot =
        BrowserRoot(ROOT, null)

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowserCompat.MediaItem>>) {
        result.detach()
        runCatching { executor.execute {
            val items = mutableListOf<MediaBrowserCompat.MediaItem>()
            when {
                parentId == ROOT -> {
                    items += browsable(RECENT, "Recientes", "Lo último que escuchaste")
                    items += browsable(FAVORITES, "Favoritos", "Tus favoritos")
                    items += browsable(SONGS, "Canciones", "Tu música local")
                    items += browsable(ALBUMS, "Álbumes", "Por álbum")
                    items += browsable(ARTISTS, "Artistas", "Por artista")
                    items += browsable(GENRES, "Géneros", "Por género")
                    items += browsable(FOLDERS, "Carpetas", "Por carpeta")
                    items += browsable(RADIOS, "Radio", "Estaciones incluidas")
                }
                parentId == SONGS -> { loadAll(); songs.take(500).forEach { items += playable("song:" + it.uri, it) } }
                parentId == RECENT -> {
                    val store = com.zakponeck.tumusicflow.data.PlaylistStore(this)
                    store.recents().take(100).forEach { items += playable("song:" + it.uri, it) }
                }
                parentId == FAVORITES -> {
                    val store = com.zakponeck.tumusicflow.data.PlaylistStore(this)
                    store.tracks(com.zakponeck.tumusicflow.data.PlaylistStore.FAVORITES)
                        .take(500).forEach { items += playable("song:" + it.uri, it) }
                }
                parentId == RADIOS -> { loadAll(); radios.forEach { items += playable("radio:" + it.uri, it) } }
                parentId in listOf(ALBUMS, ARTISTS, GENRES, FOLDERS) -> {
                    loadAll()
                    groupValues(parentId).take(300).forEach { (value, count, cover) ->
                        items += browsable("group:$parentId:$value", value, "$count canciones", cover)
                    }
                }
                parentId.startsWith("group:") -> {
                    loadAll()
                    val rest = parentId.removePrefix("group:")
                    val kind = rest.substringBefore(':')
                    val value = rest.substringAfter(':', "")
                    songs.filter { groupKey(kind, it) == value }
                        .sortedWith(compareBy({ it.album.lowercase() }, { it.trackNumber }, { it.title.lowercase() }))
                        .take(500).forEach { items += playable("song:" + it.uri, it) }
                }
            }
            result.sendResult(items)
        } }
    }

    private fun sinAcentos(text: String): String =
        java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")

    private fun groupKey(kind: String, t: Track): String = when (kind) {
        ALBUMS -> t.album.ifBlank { "Álbum desconocido" }
        ARTISTS -> t.artist.ifBlank { "Artista desconocido" }
        GENRES -> t.genre.ifBlank { "Sin género" }
        else -> t.folder.ifBlank { "Sin carpeta" }
    }

    private fun groupValues(kind: String): List<Triple<String, Int, Track?>> {
        // Una pasada sin crear listas por grupo (biblioteca grande en el coche).
        val counts = LinkedHashMap<String, Pair<Int, Track?>>()
        for (t in songs) {
            val k = groupKey(kind, t)
            val old = counts[k]
            counts[k] = (old?.first ?: 0) + 1 to (old?.second ?: t.takeIf { it.albumId > 0 })
        }
        return counts.entries.map { Triple(it.key, it.value.first, it.value.second) }
            .sortedBy { it.first.lowercase() }
    }

    private fun loadAll() {
        // Cache con caducidad: canciones nuevas aparecen sin reiniciar Auto.
        if (songs.isEmpty() || System.currentTimeMillis() - loadedAtMs > 5 * 60_000L) {
            songs = runCatching { MusicRepository.loadLocalMusic(this) }.getOrDefault(songs)
            loadedAtMs = System.currentTimeMillis()
        }
        if (radios.isEmpty()) radios = runCatching { MusicRepository.loadBundledRadio(this) }.getOrDefault(emptyList())
    }

    private fun playMediaId(mediaId: String) {
        runCatching { executor.execute {
            loadAll()
            val uri = mediaId.substringAfter(':', "")
            val store = com.zakponeck.tumusicflow.data.PlaylistStore(this)
            val track = (songs + radios).firstOrNull { it.uri == uri }
                ?: store.recents().firstOrNull { it.uri == uri }
                ?: store.tracks(com.zakponeck.tumusicflow.data.PlaylistStore.FAVORITES)
                    .firstOrNull { it.uri == uri }
                ?: return@execute
            playTrack(track)
        } }
    }

    private fun playTrack(track: Track) {
        val list = if (track.isRadio) radios else songs
        val index = list.indexOfFirst { it.uri == track.uri }.coerceAtLeast(0)
        // Ventana alrededor de la elegida: no construir 5k MediaItem en main.
        val start = (index - 20).coerceAtLeast(0)
        val window = if (list.isEmpty()) listOf(track)
            else list.subList(start, minOf(list.size, start + 220))
        val newIndex = if (list.isEmpty()) 0 else index - start
        // ExoPlayer debe tocarse en el hilo principal.
        android.os.Handler(mainLooper).post {
            PlayerController.playQueue(this, window, newIndex)
            updateState()
        }
    }

    private fun updateState() {
        runCatching {
            session.setQueueTitle("Cola de Tu Music Flow")
            session.setQueue(PlayerController.queue.take(100).mapIndexed { i, t ->
                MediaSessionCompat.QueueItem(
                    MediaDescriptionCompat.Builder().setMediaId(i.toString())
                        .setTitle(t.title).setSubtitle(t.artist).build(), i.toLong())
            })
        }
        val track = PlayerController.current
        if (track != null) {
            session.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, track.uri)
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.artist)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, track.album)
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, track.durationMs)
                    .apply {
                        if (track.albumId > 0) putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI,
                            "content://media/external/audio/albumart/${track.albumId}")
                    }
                    .build()
            )
        }
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH or
                        PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM or PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (PlayerController.isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    PlayerController.positionMs.toLong(),
                    if (PlayerController.isPlaying) PlayerController.speed else 0f,
                    SystemClock.elapsedRealtime()
                ).build()
        )
    }

    private fun browsable(id: String, title: String, subtitle: String, cover: Track? = null): MediaBrowserCompat.MediaItem {
        val builder = MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(subtitle)
        if (cover != null && cover.albumId > 0)
            builder.setIconUri(Uri.parse("content://media/external/audio/albumart/${cover.albumId}"))
        return MediaBrowserCompat.MediaItem(builder.build(), MediaBrowserCompat.MediaItem.FLAG_BROWSABLE)
    }

    private fun playable(id: String, track: Track): MediaBrowserCompat.MediaItem {
        val desc = MediaDescriptionCompat.Builder()
            .setMediaId(id).setTitle(track.title)
            .setSubtitle(track.subtitle)
            .setMediaUri(Uri.parse(track.uri))
            .apply {
                if (track.albumId > 0)
                    setIconUri(Uri.parse("content://media/external/audio/albumart/${track.albumId}"))
            }
            .build()
        return MediaBrowserCompat.MediaItem(desc, MediaBrowserCompat.MediaItem.FLAG_PLAYABLE)
    }

    companion object {
        private const val ROOT = "root"
        private const val RECENT = "recent"
        private const val FAVORITES = "favorites"
        private const val SONGS = "songs"
        private const val RADIOS = "radios"
        private const val ALBUMS = "albums"
        private const val ARTISTS = "artists"
        private const val GENRES = "genres"
        private const val FOLDERS = "folders"
    }
}
