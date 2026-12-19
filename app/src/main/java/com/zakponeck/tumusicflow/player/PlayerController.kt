package com.zakponeck.tumusicflow.player

import android.content.Context
import android.media.audiofx.Equalizer
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.zakponeck.tumusicflow.data.Track

/**
 * Reproductor con Media3 ExoPlayer (Apache-2.0).
 * Mejora FLAC local y radio HLS frente a MediaPlayer, y evita avisos
 * de error viejos: cada error se reporta solo para la pista actual.
 */
object PlayerController {
    enum class Repeat { OFF, ALL, ONE }

    var queue: List<Track> = emptyList(); private set
    var index: Int = -1; private set
    var shuffle: Boolean = false
        set(value) { field = value; player?.shuffleModeEnabled = value }
    var repeat: Repeat = Repeat.OFF
        set(value) { field = value; player?.repeatMode = when (value) {
            Repeat.OFF -> Player.REPEAT_MODE_OFF
            Repeat.ALL -> Player.REPEAT_MODE_ALL
            Repeat.ONE -> Player.REPEAT_MODE_ONE
        } }

    val current: Track? get() = queue.getOrNull(index)
    /** Para conectar la vista de video (Media3 PlayerView) al mismo reproductor. */
    val exoPlayer: ExoPlayer? get() = player
    val isPlaying: Boolean get() = player?.isPlaying == true
    val positionMs: Int get() = (player?.currentPosition ?: 0L).coerceAtLeast(0L).toInt()
    val durationMs: Int get() {
        val d = player?.duration ?: C.TIME_UNSET
        return if (d == C.TIME_UNSET || d < 0) 0 else d.toInt()
    }

    var onChanged: (() -> Unit)? = null
    /** track + esRadio: el mensaje local nunca menciona conexión. */
    var onError: ((Track?) -> Unit)? = null

    private var player: ExoPlayer? = null
    private var equalizer: Equalizer? = null
    private var eqSession: Int = 0

    /**
     * Ecualizador del sistema Android sobre la sesión de audio de ExoPlayer.
     * Devuelve null si aún no hay reproducción o el equipo no lo permite.
     * Bandas/presets dependen del fabricante (realme puede dar 5 bandas).
     */
    fun equalizer(): Equalizer? {
        val session = player?.audioSessionId ?: return null
        if (session == 0) return null
        if (equalizer != null && eqSession == session) return equalizer
        runCatching { equalizer?.release() }
        equalizer = runCatching { Equalizer(0, session) }.getOrNull()
        eqSession = session
        return equalizer
    }
    private var appContext: Context? = null
    private var lastErrorUri: String? = null
    private var lastErrorAt: Long = 0L

    private fun ensurePlayer(context: Context): ExoPlayer {
        appContext = context.applicationContext
        player?.let { return it }
        val exo = ExoPlayer.Builder(context.applicationContext).build()
        exo.shuffleModeEnabled = shuffle
        exo.repeatMode = when (repeat) {
            Repeat.OFF -> Player.REPEAT_MODE_OFF
            Repeat.ALL -> Player.REPEAT_MODE_ALL
            Repeat.ONE -> Player.REPEAT_MODE_ONE
        }
        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                index = exo.currentMediaItemIndex
                current?.let { appContext?.let { ctx -> PlaybackService.start(ctx, it) } }
                onChanged?.invoke()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { appContext?.let { PlaybackService.refresh(it) }; onChanged?.invoke() }
            override fun onPlaybackStateChanged(state: Int) { onChanged?.invoke() }
            override fun onPlayerError(error: PlaybackException) {
                val track = current
                val now = System.currentTimeMillis()
                // Evita repetir el mismo aviso y avisos de una pista ya cambiada.
                if (track != null && !(track.uri == lastErrorUri && now - lastErrorAt < 4000)) {
                    lastErrorUri = track.uri; lastErrorAt = now
                    onError?.invoke(track)
                }
                onChanged?.invoke()
            }
        })
        player = exo
        return exo
    }

    fun playQueue(context: Context, tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val exo = ensurePlayer(context)
        queue = tracks
        index = startIndex.coerceIn(0, tracks.lastIndex)
        lastErrorUri = null
        exo.setMediaItems(tracks.map { MediaItem.fromUri(it.uri) }, index, 0L)
        exo.prepare()
        exo.play()
        current?.let { PlaybackService.start(context, it) }
        onChanged?.invoke()
    }

    fun toggle() {
        val exo = player ?: return
        if (exo.isPlaying) exo.pause() else {
            if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0L)
            exo.play()
        }
        onChanged?.invoke()
    }

    fun next() { player?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() else it.seekTo(0, 0L); it.play() } }
    fun previous() {
        val exo = player ?: return
        if (positionMs > 3000) exo.seekTo(0L)
        else if (exo.hasPreviousMediaItem()) exo.seekToPreviousMediaItem()
        else exo.seekTo(queue.lastIndex.coerceAtLeast(0), 0L)
        exo.play()
    }
    fun seekTo(ms: Int) { if (current?.isRadio != true) player?.seekTo(ms.toLong()) }
    fun cycleRepeat(): Repeat {
        repeat = when (repeat) { Repeat.OFF -> Repeat.ALL; Repeat.ALL -> Repeat.ONE; Repeat.ONE -> Repeat.OFF }
        return repeat
    }
}
