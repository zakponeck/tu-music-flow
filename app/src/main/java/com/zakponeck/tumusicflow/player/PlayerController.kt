package com.zakponeck.tumusicflow.player

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.PowerManager
import com.zakponeck.tumusicflow.data.Track
import kotlin.random.Random

/**
 * Reproductor propio sobre MediaPlayer del sistema.
 * Cola + aleatorio + repetir (off / todo / una). Sin librerías de terceros.
 *
 * Nota de licencias: no se copió código de Auxio/Retro/Vinyl (GPL-3.0).
 * Si en el futuro se migra a Media3 ExoPlayer, esa librería es Apache-2.0,
 * compatible con este proyecto MIT (ver docs/FUENTES-Y-LICENCIAS.md).
 */
object PlayerController {

    enum class Repeat { OFF, ALL, ONE }

    var queue: List<Track> = emptyList()
        private set
    var index: Int = -1
        private set
    var shuffle: Boolean = false
    var repeat: Repeat = Repeat.OFF

    val current: Track? get() = queue.getOrNull(index)
    val isPlaying: Boolean get() = player?.isPlaying == true
    val positionMs: Int get() = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
    val durationMs: Int get() = runCatching { player?.duration ?: 0 }.getOrDefault(0)

    var onChanged: (() -> Unit)? = null
    var onError: ((Track?) -> Unit)? = null

    private var player: MediaPlayer? = null
    private var appContext: Context? = null

    fun playQueue(context: Context, tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        appContext = context.applicationContext
        queue = tracks
        index = startIndex.coerceIn(0, tracks.lastIndex)
        startCurrent()
    }

    fun toggle() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.start()
        onChanged?.invoke()
    }

    fun next(auto: Boolean = false) {
        if (queue.isEmpty()) return
        if (auto && repeat == Repeat.ONE) { startCurrent(); return }
        index = when {
            shuffle && queue.size > 1 -> {
                var n = index
                while (n == index) n = Random.nextInt(queue.size)
                n
            }
            index < queue.lastIndex -> index + 1
            repeat == Repeat.ALL || !auto -> 0
            else -> { onChanged?.invoke(); return }
        }
        startCurrent()
    }

    fun previous() {
        if (queue.isEmpty()) return
        // Como en la mayoría de reproductores: si ya avanzó, reinicia la canción.
        if (positionMs > 3_000) { player?.seekTo(0); onChanged?.invoke(); return }
        index = if (index > 0) index - 1 else queue.lastIndex
        startCurrent()
    }

    fun seekTo(ms: Int) {
        if (current?.isRadio == true) return // radio en vivo no se adelanta
        runCatching { player?.seekTo(ms) }
    }

    fun cycleRepeat(): Repeat {
        repeat = when (repeat) {
            Repeat.OFF -> Repeat.ALL
            Repeat.ALL -> Repeat.ONE
            Repeat.ONE -> Repeat.OFF
        }
        return repeat
    }

    private fun startCurrent() {
        val ctx = appContext ?: return
        val track = current ?: return
        releasePlayer()
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setDataSource(ctx, Uri.parse(track.uri))
            mp.setOnPreparedListener { it.start(); onChanged?.invoke() }
            mp.setOnCompletionListener { if (!track.isRadio) next(auto = true) }
            mp.setOnErrorListener { _, _, _ ->
                onError?.invoke(track)
                onChanged?.invoke()
                true
            }
            mp.prepareAsync()
            PlaybackService.start(ctx, track)
            onChanged?.invoke()
        } catch (e: Exception) {
            onError?.invoke(track)
            onChanged?.invoke()
        }
    }

    private fun releasePlayer() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }
}
