package com.zakponeck.tumusicflow.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.media.audiofx.BassBoost
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.PresetReverb
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import com.zakponeck.tumusicflow.core.PlaybackMath
import com.zakponeck.tumusicflow.data.Track
import com.zakponeck.tumusicflow.cloud.CloudStore
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlin.math.cos
import kotlin.math.sin

/**
 * Reproductor Media3 ExoPlayer (Apache-2.0) con ajustes tipo reproductor avanzado:
 * - Gapless: propio de ExoPlayer entre pistas consecutivas (mejor mismo códec/muestreo).
 * - Crossfade real con segundo ExoPlayer en espera (solo audio, no radio/video).
 * - Fundido play/pausa, velocidad, temporizador de sueño y normalización aproximada
 *   con LoudnessEnhancer del sistema (no es ReplayGain por pista).
 */
object PlayerController {
    enum class Repeat { OFF, ALL, ONE }


    // ---------- USB DAC bit-perfect (Android 14+, mejor esfuerzo) ----------
    /** Info del DAC USB conectado o null. No garantiza bit-perfect: depende del teléfono/DAC. */
    fun usbDacInfo(context: Context): String? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val dev = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE
        } ?: return null
        val rates = dev.sampleRates.joinToString(", ").ifBlank { "auto" }
        var bitPerfect = "sin datos"
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            bitPerfect = runCatching {
                val supported = am.getSupportedMixerAttributes(dev)
                if (supported.any { it.mixerBehavior == android.media.AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT })
                    "bit-perfect soportado" else "bit-perfect NO anunciado por el sistema"
            }.getOrDefault("bit-perfect sin datos")
        } else bitPerfect = "bit-perfect exige Android 14+"
        return "${dev.productName} · muestreos: $rates Hz · $bitPerfect"
    }

    /**
     * Pide al sistema el mezclador BIT_PERFECT para el DAC USB (API 34+).
     * Solo surte efecto si el formato que entrega ExoPlayer coincide con el
     * atributo preferido y el fabricante lo soporta; si no, Android mezcla
     * normal. Por eso la UI lo presenta como mejor esfuerzo, no garantía.
     */
    fun applyUsbBitPerfect(context: Context, enabled: Boolean): String {
        if (android.os.Build.VERSION.SDK_INT < 34)
            return "Bit-perfect USB exige Android 14 o más nuevo en este teléfono"
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "Sin servicio de audio"
        val dev = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE
        } ?: return "Conecta primero tu DAC USB"
        val attrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        if (!enabled) {
            runCatching { am.clearPreferredMixerAttributes(attrs, dev) }
            return "Bit-perfect USB apagado: mezcla normal de Android"
        }
        val supported = runCatching { am.getSupportedMixerAttributes(dev) }.getOrDefault(emptyList())
        val bp = supported.firstOrNull {
            it.mixerBehavior == android.media.AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
        } ?: return "Este teléfono/DAC no anuncia bit-perfect; seguirá la mezcla normal"
        val ok = runCatching { am.setPreferredMixerAttributes(attrs, dev, bp) }.getOrDefault(false)
        return if (ok) "Bit-perfect USB pedido al sistema (volumen en el DAC; apaga EQ/crossfade)"
        else "Android rechazó el modo bit-perfect para este DAC"
    }

    var queue: List<Track> = emptyList(); private set
    var index: Int = -1; private set
    var shuffle: Boolean = false
        set(value) { field = value; player?.shuffleModeEnabled = value; standby?.shuffleModeEnabled = value }
    var repeat: Repeat = Repeat.OFF
        set(value) {
            field = value
            val mode = when (value) {
                Repeat.OFF -> Player.REPEAT_MODE_OFF
                Repeat.ALL -> Player.REPEAT_MODE_ALL
                Repeat.ONE -> Player.REPEAT_MODE_ONE
            }
            player?.repeatMode = mode; standby?.repeatMode = mode
            programarTicker()
        }

    // Ajustes de reproducción (los guarda MainActivity en preferencias)
    var crossfadeSec: Int = 0
    var fadePlayPause: Boolean = true
    var speed: Float = 1f
        set(value) { field = PlaybackMath.finiteFloat(value, 1f, 0.5f, 2f); applyPlaybackParameters() }
    /** Tono (pitch) independiente de la velocidad, 0.5x–1.5x vía PlaybackParameters. */
    var pitch: Float = 1f
        set(value) { field = PlaybackMath.finiteFloat(value, 1f, 0.5f, 1.5f); applyPlaybackParameters() }
    /** Ganancia LoudnessEnhancer en milibeles (-1500..1500); 0 = sin efecto. */
    var loudnessGainMb: Int = 0
        set(value) { field = value.coerceIn(-1500, 1500); applyNormalize() }
    /** Preset de reverberación del sistema: 0 ninguno, 1 cuarto chico … 6 plate. */
    // Respaldo separado: applyAudioFx() escribe aquí directo. Si escribiera en
    // reverbPreset, su setter llamaría applyAudioFx() otra vez y la app se
    // cerraba al abrir por recursión infinita (StackOverflow en onCreate).
    private var reverbPresetValue: Int = 0
    var reverbPreset: Int
        get() = reverbPresetValue
        set(value) {
            reverbPresetValue = value.coerceIn(0, 6)
            applyAudioFx(bassStrength.toInt(), virtualizerStrength.toInt(), reverbPresetValue)
        }
    /** Cantidad de reverberación 0..100 (mezcla), independiente del ambiente. */
    private var reverbAmountValue: Int = 50
    var reverbAmount: Int
        get() = reverbAmountValue
        set(value) {
            reverbAmountValue = value.coerceIn(0, 100)
            applyAudioFx(bassStrength.toInt(), virtualizerStrength.toInt(), reverbPresetValue, reverbAmountValue)
        }
    var normalize: Boolean = false
        set(value) { field = value; applyNormalize() }
    /** ReplayGain leído de la etiqueta de la pista actual, en dB. */
    var replayGainDb: Float? = null; private set
    var replayGainPeak: Float? = null; private set
    // ReplayGain de la pista que entra en crossfade (llega antes de promoverla).
    private var pendingReplayGainDb: Float? = null
    private var pendingReplayGainPeak: Float? = null
    var sleepEndsAtMs: Long = 0L; private set
    /** Segundos de fundido bajando volumen antes de pausar por sueño. */
    var sleepFadeSec: Int = 10
    val sleepRemainingMs: Long get() = (sleepEndsAtMs - System.currentTimeMillis()).coerceAtLeast(0L)

    val current: Track? get() = queue.getOrNull(index)
    /** Canción que anuncia la radio por metadatos ICY (artista - título), si la manda. */
    var radioNowPlaying: String? = null; private set
    var radioNowPlayingStation: String? = null; private set
    /** Últimas canciones anunciadas por radio en esta sesión. */
    var radioHistory: List<Pair<String, String>> = emptyList(); private set
    val exoPlayer: ExoPlayer? get() = player
    val isPlaying: Boolean get() = player?.isPlaying == true
    val positionMs: Int get() = (player?.currentPosition ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    /** Hasta dónde ya cargó (buffer visible en la barra como progreso secundario). */
    val bufferedMs: Int get() = (player?.bufferedPosition ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    val durationMs: Int get() {
        val d = player?.duration ?: C.TIME_UNSET
        return if (d == C.TIME_UNSET || d < 0) 0 else d.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    var onChanged: (() -> Unit)? = null
    var onError: ((Track?) -> Unit)? = null
    var onSleepEnd: (() -> Unit)? = null
    /** Se acabó toda la cola (con repetir apagado): la app puede seguir con canciones parecidas. */
    var onQueueEnded: (() -> Unit)? = null
    private var skipSilenceOn = false

    fun setSkipSilence(on: Boolean) {
        skipSilenceOn = on
        runCatching { player?.skipSilenceEnabled = on; standby?.skipSilenceEnabled = on }
    }

    private var player: ExoPlayer? = null
    private var playerRadioBuffer = false
    private var rebuildingForBuffer = false
    private var standby: ExoPlayer? = null
    private var crossfading = false
    private var crossfadeForIndex = -1
    private var equalizer: Equalizer? = null
    private var eqSession: Int = 0
    private var loudness: LoudnessEnhancer? = null
    private var loudSession: Int = 0
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var presetReverb: PresetReverb? = null
    private var envReverb: EnvironmentalReverb? = null
    private var fxSession: Int = 0
    var bassStrength: Short = 0
    var virtualizerStrength: Short = 0
    val audioSessionId: Int get() = player?.audioSessionId ?: 0
    private var appContext: Context? = null
    private var lastErrorUri: String? = null
    private var lastErrorAt: Long = 0L
    private var rampGeneration = 0
    private var radioRetries = 0
    private var noisyReceiver: BroadcastReceiver? = null
    private val handler = Handler(Looper.getMainLooper())

    // Repetición A–B: vive aquí para seguir en segundo plano/pantalla apagada.
    private var abUri: String? = null
    private var abA = -1
    private var abB = -1
    fun setAB(uri: String?, a: Int, b: Int) { abUri = uri; abA = a; abB = b; programarTicker() }

    private val ticker = object : Runnable {
        override fun run() {
            checkSleep()
            checkCrossfade()
            val t = current
            if (t != null && t.uri == abUri && abA >= 0 && abB > abA && isPlaying && positionMs >= abB) seekTo(abA)
            programarTicker()
        }
    }

    /**
     * Batería: el temporizador solo vive si hay algo que vigilar (sueño,
     * crossfade local o A–B sonando). En pausa sin sueño se apaga del todo;
     * antes despertaba cada 2 s para siempre.
     */
    private fun programarTicker() {
        handler.removeCallbacks(ticker)
        val t = current
        val necesario = PlaybackMath.tickerNecesario(
            sleepActivo = sleepEndsAtMs > 0L, isPlaying = isPlaying,
            crossfadeSec = crossfadeSec, esRadio = t?.isRadio == true,
            esVideo = t?.isVideo == true, esStreamHttp = t?.isStreamHttp == true,
            repetirUna = repeat == Repeat.ONE,
            abActivo = t != null && t.uri == abUri && abA >= 0 && abB > abA
        )
        if (necesario) handler.postDelayed(ticker, siguienteEsperaTicker())
    }

    /**
     * Batería: precisión de 250 ms solo cerca del crossfade, del punto B
     * o del fundido de sueño. Lejos de esos momentos basta despertar cada
     * pocos segundos; antes crossfade/A-B despertaban 4 veces por segundo
     * durante toda la canción.
     */
    private fun siguienteEsperaTicker(): Long {
        var espera = 2_000L
        if (sleepEndsAtMs > 0L) {
            val restante = sleepEndsAtMs - System.currentTimeMillis()
            val fundidoMs = sleepFadeSec * 1_000L
            espera = when {
                restante <= fundidoMs -> 250L
                else -> minOf(5_000L, (restante - fundidoMs).coerceAtLeast(250L))
            }
        }
        if (isPlaying && crossfadeSec > 0 && current?.isRadio != true &&
            current?.isVideo != true && current?.isStreamHttp != true && repeat != Repeat.ONE) {
            val dur = durationMs
            if (dur > 0) {
                val hastaFundido = dur - positionMs - crossfadeSec * 1_000L
                // A 2× la posición avanza el doble: esperar en tiempo real.
                val hastaReal = (hastaFundido / speed.coerceAtLeast(0.5f)).toLong()
                val esperaCrossfade = when {
                    hastaFundido <= 0L -> 250L
                    else -> minOf(5_000L, hastaReal.coerceAtLeast(250L))
                }
                espera = minOf(espera, esperaCrossfade)
            }
        }
        val t = current
        if (isPlaying && t != null && t.uri == abUri && abA >= 0 && abB > abA) {
            val hastaB = abB - positionMs
            val hastaRealB = ((hastaB - 1_000L) / speed.coerceAtLeast(0.5f)).toLong()
            val esperaAb = when {
                hastaB <= 1_000L -> 250L
                else -> minOf(5_000L, hastaRealB.coerceAtLeast(250L))
            }
            espera = minOf(espera, esperaAb)
        }
        return espera.coerceIn(250L, 5_000L)
    }

    fun configure(crossfade: Int, fade: Boolean, speedValue: Float, normalizeValue: Boolean,
                  pitchValue: Float = 1f, loudnessMb: Int = 0, reverb: Int = 0, reverbAmt: Int = 50) {
        crossfadeSec = crossfade.coerceIn(0, 12)
        fadePlayPause = fade
        speed = speedValue
        pitch = pitchValue
        loudnessGainMb = loudnessMb
        reverbAmountValue = reverbAmt.coerceIn(0, 100)
        reverbPreset = reverb
        normalize = normalizeValue
        if (crossfadeSec == 0) cancelCrossfade(restoreVolume = true)
        programarTicker()
    }

    private var sleepAtEndFlag = false
    val sleepAtEnd: Boolean get() = sleepAtEndFlag

    /** Pausa justo cuando termina la canción actual. */
    fun sleepAtTrackEnd(on: Boolean) {
        sleepAtEndFlag = on
        if (on) cancelCrossfade(restoreVolume = true)
        runCatching { player?.pauseAtEndOfMediaItems = on }
        onChanged?.invoke()
    }

    fun setSleepTimer(minutes: Int) {
        sleepEndsAtMs = if (minutes <= 0) 0L else System.currentTimeMillis() + minutes * 60_000L
        // Si se cancela durante el fundido final, devolver el volumen (antes se quedaba bajo).
        if (minutes <= 0 && !crossfading) player?.volume = 1f
        programarTicker()
        onChanged?.invoke()
    }

    private fun checkSleep() {
        if (sleepEndsAtMs == 0L) return
        val remaining = sleepEndsAtMs - System.currentTimeMillis()
        when {
            remaining <= 0 -> {
                sleepEndsAtMs = 0L
                rampGeneration++
                cancelCrossfade(restoreVolume = true)
                player?.pause()
                player?.volume = 1f
                onSleepEnd?.invoke()
                programarTicker()
                onChanged?.invoke()
            }
            remaining < sleepFadeSec * 1000L && player?.isPlaying == true && !crossfading -> {
                // Fundido suave bajando el volumen en los últimos segundos.
                player?.volume = (remaining / (sleepFadeSec * 1000f)).coerceIn(0.03f, 1f)
            }
        }
    }

    fun equalizer(): Equalizer? {
        val session = player?.audioSessionId ?: return null
        if (session == 0) return null
        if (equalizer != null && eqSession == session) return equalizer
        runCatching { equalizer?.release() }
        equalizer = runCatching { Equalizer(0, session) }.getOrNull()
        eqSession = session
        return equalizer
    }

    private fun applyPlaybackParameters() {
        val params = PlaybackParameters(speed, pitch)
        runCatching { player?.playbackParameters = params }
        runCatching { standby?.playbackParameters = params }
    }

    /** Graves, espacial y reverberación ajustable: ambiente 0..6 + cantidad 0..100. */
    fun applyAudioFx(bass: Int, espacial: Int, reverb: Int = reverbPreset, amount: Int = reverbAmountValue) {
        bassStrength = bass.coerceIn(0, 1000).toShort()
        virtualizerStrength = espacial.coerceIn(0, 1000).toShort()
        reverbPresetValue = reverb.coerceIn(0, 6)
        reverbAmountValue = amount.coerceIn(0, 100)
        val session = player?.audioSessionId ?: return
        if (session == 0) return
        if (fxSession != session) {
            runCatching { bassBoost?.release() }; runCatching { virtualizer?.release() }
            runCatching { presetReverb?.release() }; runCatching { envReverb?.release() }
            bassBoost = runCatching { BassBoost(0, session) }.getOrNull()
            virtualizer = runCatching { Virtualizer(0, session) }.getOrNull()
            presetReverb = runCatching { PresetReverb(0, session) }.getOrNull()
            envReverb = runCatching { EnvironmentalReverb(0, session) }.getOrNull()
            fxSession = session
        }
        runCatching {
            bassBoost?.setStrength(bassStrength); bassBoost?.enabled = bassStrength > 0
            virtualizer?.setStrength(virtualizerStrength); virtualizer?.enabled = virtualizerStrength > 0
        }
        runCatching {
            val amt = reverbAmountValue
            if (reverbPreset == 0 || amt == 0) {
                presetReverb?.enabled = false; envReverb?.enabled = false
            } else if (envReverb != null) {
                // Reverberación ajustable de verdad: el ambiente fija el tamaño
                // (tiempo de caída) y la cantidad fija la mezcla (niveles).
                presetReverb?.enabled = false
                val decay = intArrayOf(0, 400, 800, 1500, 2500, 4000, 1200)[reverbPreset]
                envReverb?.apply {
                    decayTime = decay
                    roomLevel = (-3000 + amt * 30).toShort()          // -3000..0 mB
                    roomHFLevel = (-2500 + amt * 20).toShort()
                    reverbLevel = (-5000 + amt * 60).toShort()        // -5000..1000 mB
                    reflectionsLevel = (-4000 + amt * 40).toShort()   // -4000..0 mB
                    reflectionsDelay = (10 + reverbPreset * 8)
                    reverbDelay = (20 + reverbPreset * 10)
                    density = (400 + amt * 6).toShort()               // 400..1000
                    diffusion = (500 + amt * 5).toShort()             // 500..1000
                    decayHFRatio = 700
                    enabled = true
                }
            } else {
                // Respaldo si el teléfono no expone EnvironmentalReverb.
                presetReverb?.preset = reverbPreset.toShort()
                presetReverb?.enabled = true
            }
        }
    }

    private fun applyNormalize() {
        val session = player?.audioSessionId ?: return
        if (session == 0) return
        if (loudness == null || loudSession != session) {
            runCatching { loudness?.release() }
            loudness = runCatching { LoudnessEnhancer(session) }.getOrNull()
            loudSession = session
        }
        runCatching {
            // ReplayGain por pista: se aplica la ganancia de la etiqueta,
            // limitada para no saturar usando también el pico si viene.
            var rgMb = 0
            if (normalize) {
                val db = replayGainDb
                if (db != null) {
                    var safeDb = db.coerceIn(-12f, 6f)
                    val peak = replayGainPeak
                    if (peak != null && peak > 0f) {
                        val maxDb = (-20f * kotlin.math.log10(peak)).coerceAtMost(6f)
                        safeDb = safeDb.coerceAtMost(maxDb)
                    }
                    rgMb = (safeDb * 100).toInt()
                }
            }
            val gain = (loudnessGainMb + rgMb).coerceIn(-1500, 1500)
            loudness?.setTargetGain(gain)
            loudness?.enabled = gain != 0
        }
    }

    private fun listenerFor(owner: ExoPlayer): Player.Listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val exo = owner
            if (exo !== player) return
            index = exo.currentMediaItemIndex
            replayGainDb = null; replayGainPeak = null
            crossfadeForIndex = -1
            if (sleepAtEndFlag) { sleepAtEndFlag = false; runCatching { exo.pauseAtEndOfMediaItems = false } }
            radioRetries = 0
            if (!rebuildingForBuffer && (current?.isRadio == true) != playerRadioBuffer) {
                handler.post { rebuildForBufferType() }
            }
            applyWakeMode()
            current?.let { appContext?.let { ctx -> PlaybackService.start(ctx, it) } }
            applyNormalize(); applyAudioFx(bassStrength.toInt(), virtualizerStrength.toInt())
            programarTicker()
            onChanged?.invoke()
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (owner !== player) return
            appContext?.let { PlaybackService.refresh(it) }
            programarTicker()
            onChanged?.invoke()
        }
        override fun onPlaybackStateChanged(state: Int) {
            if (owner === player) {
                appContext?.let { PlaybackService.refresh(it) }
                onChanged?.invoke()
                if (state == Player.STATE_ENDED && repeat == Repeat.OFF) onQueueEnded?.invoke()
            }
        }
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (owner === player) appContext?.let { PlaybackService.refresh(it) }
        }
        override fun onMetadata(metadata: Metadata) {
            if (owner !== player && owner !== standby) return
            val track = current ?: return
            if (!track.isRadio || owner === standby) {
                var foundGain: Float? = null
                var foundPeak: Float? = null
                for (i in 0 until metadata.length()) {
                    val entry = metadata[i]
                    val text = entry.toString()
                    val lower = text.lowercase()
                    fun numberAfter(key: String): Float? {
                        val at = lower.indexOf(key)
                        if (at < 0) return null
                        return Regex("[-+]?[0-9]+(?:[.,][0-9]+)?")
                            .find(text.substring(at + key.length))?.value
                            ?.replace(',', '.')?.toFloatOrNull()
                    }
                    foundGain = foundGain ?: numberAfter("replaygain_track_gain")
                        ?: numberAfter("replaygain_album_gain")
                    foundPeak = foundPeak ?: numberAfter("replaygain_track_peak")
                        ?: numberAfter("replaygain_album_peak")
                }
                if (foundGain != null || foundPeak != null) {
                    if (owner === standby) {
                        // La que entra en crossfade: guardar para al promoverla,
                        // no aplicar la ganancia de la pista saliente a la nueva.
                        pendingReplayGainDb = foundGain; pendingReplayGainPeak = foundPeak
                    } else {
                        replayGainDb = foundGain; replayGainPeak = foundPeak; applyNormalize()
                    }
                }
                return
            }
            // ICY: la estación manda "artista - canción" en vivo.
            for (i in 0 until metadata.length()) {
                val title = (metadata[i] as? IcyInfo)?.title?.trim().orEmpty()
                if (title.isNotBlank() && title != radioNowPlaying) {
                    radioNowPlaying = title
                    radioNowPlayingStation = track.title
                    radioHistory = (listOf(track.title to title) + radioHistory)
                        .distinctBy { it.first + "|" + it.second }.take(30)
                    // Historial guardado en el teléfono (sobrevive cerrar la app).
                    appContext?.let { ctx ->
                        runCatching {
                            val prefs = ctx.getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
                            val old = prefs.getString("radio_historial", "").orEmpty()
                                .split("\n").filter { it.isNotBlank() }
                            val line = listOf(track.title, title, System.currentTimeMillis().toString())
                                .joinToString("\t") { it.replace("\t", " ").replace("\n", " ") }
                            val merged = (listOf(line) + old)
                                .distinctBy { it.substringBeforeLast("\t") }.take(100)
                            prefs.edit().putString("radio_historial", merged.joinToString("\n")).apply()
                        }
                    }
                    if (title != track.artist) {
                        queue = queue.mapIndexed { idx, t ->
                            if (idx == index) t.copy(artist = title) else t
                        }
                    }
                    appContext?.let { PlaybackService.refresh(it) }
                    onChanged?.invoke()
                }
            }
        }
        override fun onPlayerError(error: PlaybackException) {
            if (owner !== player) { cancelCrossfade(restoreVolume = true); return }
            val track = current
            // Radio y audio en línea (podcast/nube): reintenta solo hasta
            // 3 veces con espera creciente ante un corte de red.
            if ((track?.isRadio == true || track?.isStreamHttp == true) && radioRetries < 3) {
                radioRetries++
                val attempt = radioRetries
                handler.postDelayed({
                    if (current?.uri == track.uri && player === owner) {
                        runCatching { owner.prepare(); owner.play() }
                    }
                }, 2000L * attempt)
                onChanged?.invoke()
                return
            }
            val now = System.currentTimeMillis()
            if (track != null && !(track.uri == lastErrorUri && now - lastErrorAt < 4000)) {
                lastErrorUri = track.uri; lastErrorAt = now
                onError?.invoke(track)
            }
            onChanged?.invoke()
        }
    }

    private fun applyWakeMode() {
        // Wake lock según fuente: red para radio/podcast/nube, local para archivos.
        runCatching {
            player?.setWakeMode(
                if (current?.isRadio == true || current?.isStreamHttp == true)
                    C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL
            )
        }
    }

    private fun registerNoisyReceiver(context: Context) {
        if (noisyReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                // Auriculares desconectados: pausa, no suena por bocina de golpe.
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isPlaying) {
                    rampGeneration++
                    cancelCrossfade(restoreVolume = true)
                    player?.pause(); player?.volume = 1f
                    onChanged?.invoke()
                }
            }
        }
        runCatching {
            context.applicationContext.registerReceiver(
                receiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            )
            noisyReceiver = receiver
        }
    }

    /**
     * Búfer grande SOLO para radio. Video, local, nube y podcast usan el
     * LoadControl normal de Media3. Además hay tope duro de bytes y no se
     * prioriza tiempo sobre tamaño: en el realme no puede comer RAM sin límite
     * (Grande ≤16 MB, Máximo ≤24 MB por reproductor; la radio a 320 kbps
     * llena 300 s con ~12 MB, así que el tope no recorta la radio real).
     */
    private fun buildLoadControl(ctx: Context, radio: Boolean): androidx.media3.exoplayer.DefaultLoadControl {
        if (!radio) return androidx.media3.exoplayer.DefaultLoadControl.Builder().build()
        val modo = ctx.getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
            .getInt("radio_buffer", 0).coerceIn(0, 2)
        if (modo == 0) return androidx.media3.exoplayer.DefaultLoadControl.Builder().build()
        // min, max, para empezar, tras un corte (ms) y tope de bytes
        val (min, max, start, rebuf, bytes) = when (modo) {
            1 -> listOf(30_000, 120_000, 2_000, 8_000, 16 * 1024 * 1024)
            else -> listOf(60_000, 300_000, 3_000, 15_000, 24 * 1024 * 1024)
        }
        return androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(min, max, start, rebuf)
            .setTargetBufferBytes(bytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
    }

    private fun newPlayer(context: Context, radioBuffer: Boolean = false): ExoPlayer {
        // Foco de audio: ExoPlayer pide foco, baja volumen con avisos y
        // pausa con llamadas/otras apps de música.
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val app = context.applicationContext
        // Fábrica con el ecualizador propio de 10 bandas dentro de la cadena de audio.
        val factory = object : androidx.media3.exoplayer.DefaultRenderersFactory(app) {
            override fun buildAudioSink(
                context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
            ): androidx.media3.exoplayer.audio.AudioSink =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(EqProcessor()))
                    .build()
        }
        // Nubes: la cabecera OAuth/Basic se agrega solo si la URL es del
        // proveedor dueño; radio y archivos locales nunca reciben tokens.
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("TuMusicFlow/1.5.0 (Android)")
            .setAllowCrossProtocolRedirects(true)
        val dataSourceFactory = ResolvingDataSource.Factory(DefaultDataSource.Factory(app, httpFactory)) { spec: DataSpec ->
            val header = CloudStore.headerForUri(app, spec.uri.toString()) ?: com.zakponeck.tumusicflow.cloud.MediaServers.headerForUri(app, spec.uri.toString())
            if (header == null) spec else spec.buildUpon()
                .setHttpRequestHeaders(spec.httpRequestHeaders + header).build()
        }
        val exo = ExoPlayer.Builder(app, factory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(app).setDataSourceFactory(dataSourceFactory))
            .setLoadControl(buildLoadControl(app, radioBuffer))
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        exo.shuffleModeEnabled = shuffle
        exo.repeatMode = when (repeat) {
            Repeat.OFF -> Player.REPEAT_MODE_OFF
            Repeat.ALL -> Player.REPEAT_MODE_ALL
            Repeat.ONE -> Player.REPEAT_MODE_ONE
        }
        exo.playbackParameters = PlaybackParameters(speed, pitch)
        exo.skipSilenceEnabled = skipSilenceOn
        // Si "pausar al terminar" estaba activo y se crea otro reproductor, conservarlo.
        runCatching { exo.pauseAtEndOfMediaItems = sleepAtEndFlag }
        return exo
    }

    private fun ensurePlayer(context: Context, radioBuffer: Boolean): ExoPlayer {
        appContext = context.applicationContext
        registerNoisyReceiver(context)
        player?.let { existing ->
            if (playerRadioBuffer == radioBuffer) return existing
            // Cambió el tipo de fuente: el búfer grande es solo de radio,
            // así que se recrea el reproductor con el LoadControl correcto.
            runCatching { existing.stop(); existing.release() }
            player = null
        }
        val exo = newPlayer(context, radioBuffer)
        exo.addListener(listenerFor(exo))
        player = exo
        playerRadioBuffer = radioBuffer
        programarTicker()
        return exo
    }

    /** Cola mixta: al pasar de radio a local/video (o al revés) recrea con el búfer correcto. */
    private fun rebuildForBufferType() {
        if (rebuildingForBuffer) return
        val ctx = appContext ?: return
        val track = current ?: return
        if ((track.isRadio) == playerRadioBuffer) return
        rebuildingForBuffer = true
        val savedQueue = queue; val savedIndex = index
        val savedPos = if (track.isRadio) 0L else positionMs.toLong()
        val wasPlaying = isPlaying
        val exo = ensurePlayer(ctx, track.isRadio)
        exo.volume = 1f
        exo.setMediaItems(savedQueue.map { mediaItemFor(it) }, savedIndex, savedPos)
        exo.prepare()
        if (wasPlaying) exo.play() else exo.pause()
        applyWakeMode(); applyNormalize()
        applyAudioFx(bassStrength.toInt(), virtualizerStrength.toInt())
        PlaybackService.start(ctx, track)
        rebuildingForBuffer = false
        onChanged?.invoke()
    }

    /** Subtítulos externos elegidos/importados por URI de video: uri -> (subUri, mime). */
    private val externalSubtitles = mutableMapOf<String, Pair<String, String>>()

    fun setExternalSubtitle(videoUri: String, subtitleUri: String, mime: String) {
        externalSubtitles[videoUri] = subtitleUri to mime
    }

    /** MediaItem con mime de contenedor (MKV/WebM/MOV/AVI/WMV) y subtítulo SRT/VTT si hay. */
    fun mediaItemFor(track: Track): MediaItem {
        val builder = MediaItem.Builder().setUri(track.uri).setMediaId(track.uri)
        if (track.isVideo) {
            val ext = track.fileName.substringAfterLast('.', "").lowercase()
            val mime = when (ext) {
                "mkv" -> MimeTypes.VIDEO_MATROSKA
                "webm" -> MimeTypes.VIDEO_WEBM
                "mov" -> "video/quicktime"
                "avi" -> MimeTypes.VIDEO_AVI
                "mp4", "m4v" -> MimeTypes.VIDEO_MP4
                "wmv" -> "video/x-ms-wmv" // ASF/WMV: Media3 no trae extractor; puede fallar según códec
                else -> track.mimeType.takeIf { it.startsWith("video/") }
            }
            if (!mime.isNullOrBlank()) builder.setMimeType(mime)
            externalSubtitles[track.uri]?.let { (subUri, subMime) ->
                builder.setSubtitleConfigurations(listOf(
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUri))
                        .setMimeType(subMime)
                        .setLanguage("es")
                        .setLabel("Subtítulos externos")
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build()
                ))
            }
        }
        return builder.build()
    }

    /** Adjunta subtítulo al video actual sin perder posición ni estado. */
    fun attachSubtitleToCurrent(subtitleUri: String, mime: String): Boolean {
        val exo = player ?: return false
        val track = current ?: return false
        setExternalSubtitle(track.uri, subtitleUri, mime)
        val pos = exo.currentPosition
        val wasPlaying = exo.isPlaying
        exo.replaceMediaItem(index, mediaItemFor(track))
        exo.seekTo(index, pos)
        exo.prepare()
        if (wasPlaying) exo.play() else exo.pause()
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        onChanged?.invoke()
        return true
    }

    fun playQueue(context: Context, tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        cancelCrossfade(restoreVolume = true)
        queue = tracks
        index = startIndex.coerceIn(0, tracks.lastIndex)
        val exo = ensurePlayer(context, tracks[index].isRadio)
        if (current?.isRadio != true || radioNowPlayingStation != current?.title) {
            radioNowPlaying = null; radioNowPlayingStation = current?.title
        }
        replayGainDb = null; replayGainPeak = null
        pendingReplayGainDb = null; pendingReplayGainPeak = null
        crossfadeForIndex = -1
        lastErrorUri = null
        radioRetries = 0
        rampGeneration++
        exo.volume = 1f
        applyWakeMode()
        exo.setMediaItems(tracks.map { mediaItemFor(it) }, index, 0L)
        exo.prepare()
        exo.play()
        applyNormalize()
        current?.let { PlaybackService.start(context, it) }
        onChanged?.invoke()
    }

    /** Restaura última cola/posición en pausa, sin reproducir sola. */
    fun restoreQueue(context: Context, tracks: List<Track>, startIndex: Int, positionMs: Long) {
        if (tracks.isEmpty() || player != null) return
        queue = tracks
        index = startIndex.coerceIn(0, tracks.lastIndex)
        val exo = ensurePlayer(context, tracks[index].isRadio)
        exo.volume = 1f
        applyWakeMode()
        exo.setMediaItems(tracks.map { mediaItemFor(it) }, index, positionMs.coerceAtLeast(0L))
        exo.prepare()
        exo.pause()
        onChanged?.invoke()
    }

    private fun rampVolume(exo: ExoPlayer, from: Float, to: Float, durationMs: Long, done: () -> Unit = {}) {
        // Generación: un fundido viejo no pisa al nuevo ni pausa tras reanudar.
        val generation = ++rampGeneration
        val steps = 12
        for (i in 1..steps) {
            handler.postDelayed({
                if (generation != rampGeneration || exo !== player) return@postDelayed
                exo.volume = from + (to - from) * i / steps
                if (i == steps) done()
            }, durationMs * i / steps)
        }
    }

    fun toggle() {
        val exo = player ?: return
        if (exo.isPlaying) {
            if (crossfading) cancelCrossfade(restoreVolume = true)
            if (fadePlayPause) rampVolume(exo, exo.volume, 0f, 300) { exo.pause(); exo.volume = 1f }
            else { rampGeneration++; exo.pause(); exo.volume = 1f }
        } else {
            if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0L)
            if (fadePlayPause) { exo.volume = 0f; exo.play(); rampVolume(exo, 0f, 1f, 300) }
            else { rampGeneration++; exo.volume = 1f; exo.play() }
        }
        onChanged?.invoke()
    }

    private fun checkCrossfade() {
        if (sleepAtEndFlag) return
        val exo = player ?: return
        val track = current ?: return
        if (crossfadeSec <= 0 || crossfading || !exo.isPlaying) return
        // Sin crossfade en streams: precargar otro episodio/canción de nube
        // gastaba datos y podía cortar la que suena.
        if (track.isRadio || track.isVideo || track.isStreamHttp || repeat == Repeat.ONE) return
        val duration = durationMs
        if (duration <= 0) return
        val remaining = duration - positionMs
        val fadeMs = crossfadeSec * 1000
        if (remaining > fadeMs || remaining <= 0) return
        if (crossfadeForIndex == index) return
        val nextIndex = exo.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex !in queue.indices) return
        val nextTrack = queue[nextIndex]
        if (nextTrack.isRadio || nextTrack.isVideo || nextTrack.isStreamHttp) return
        val ctx = appContext ?: return
        crossfadeForIndex = index
        crossfading = true
        val next = newPlayer(ctx)
        standby = next
        next.addListener(listenerFor(next))
        next.volume = 0f
        next.setMediaItems(queue.map { mediaItemFor(it) }, nextIndex, 0L)
        // Con aleatorio, el segundo reproductor sortearía otro orden: copiar el del actual.
        if (shuffle) {
            runCatching {
                val timeline = exo.currentTimeline
                val order = mutableListOf<Int>()
                var w = timeline.getFirstWindowIndex(true)
                while (w != C.INDEX_UNSET && order.size <= timeline.windowCount) {
                    order += w
                    w = timeline.getNextWindowIndex(w, Player.REPEAT_MODE_OFF, true)
                }
                if (order.size == queue.size) {
                    next.setShuffleOrder(
                        androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(
                            order.toIntArray(), System.nanoTime()
                        )
                    )
                }
            }
        }
        next.prepare()
        next.play()
        val totalMs = remaining.coerceAtLeast(400).toLong()
        val steps = 20
        for (i in 1..steps) {
            handler.postDelayed({
                if (!crossfading || standby !== next) return@postDelayed
                val t = i.toFloat() / steps
                // Curva suave tipo seno/coseno para que no baje el volumen total.
                exo.volume = cos(t * Math.PI / 2).toFloat()
                next.volume = sin(t * Math.PI / 2).toFloat()
                if (i == steps) finishCrossfade(next, nextIndex)
            }, totalMs * i / steps)
        }
    }

    private fun finishCrossfade(next: ExoPlayer, nextIndex: Int) {
        val old = player
        player = next
        standby = null
        crossfading = false
        index = nextIndex
        crossfadeForIndex = -1
        next.volume = 1f
        runCatching { old?.stop(); old?.release() }
        // ReplayGain de la pista entrante (o ninguno), nunca el de la saliente.
        replayGainDb = pendingReplayGainDb; replayGainPeak = pendingReplayGainPeak
        pendingReplayGainDb = null; pendingReplayGainPeak = null
        radioRetries = 0
        // La sesión de audio cambió: ecualizador/normalización se recrean.
        runCatching { equalizer?.release() }; equalizer = null
        eqSession = 0; loudSession = 0; fxSession = 0
        applyWakeMode()
        applyNormalize(); applyAudioFx(bassStrength.toInt(), virtualizerStrength.toInt())
        programarTicker()
        current?.let { appContext?.let { ctx -> PlaybackService.start(ctx, it) } }
        onChanged?.invoke()
    }

    private fun cancelCrossfade(restoreVolume: Boolean) {
        rampGeneration++
        pendingReplayGainDb = null; pendingReplayGainPeak = null
        if (standby != null) {
            runCatching { standby?.stop(); standby?.release() }
            standby = null
        }
        crossfading = false
        if (restoreVolume) player?.volume = 1f
    }

    fun next() {
        cancelCrossfade(restoreVolume = true)
        player?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() else it.seekTo(0, 0L); it.volume = 1f; it.play() }
    }
    /** Anterior de verdad (gesto en portada): no reinicia la actual aunque lleve >3 s. */
    fun previousTrack() {
        cancelCrossfade(restoreVolume = true)
        val exo = player ?: return
        if (exo.hasPreviousMediaItem()) exo.seekToPreviousMediaItem()
        else exo.seekTo(queue.lastIndex.coerceAtLeast(0), 0L)
        exo.volume = 1f; exo.play()
    }
    fun previous() {
        cancelCrossfade(restoreVolume = true)
        val exo = player ?: return
        if (positionMs > 3000) exo.seekTo(0L)
        else if (exo.hasPreviousMediaItem()) exo.seekToPreviousMediaItem()
        else exo.seekTo(queue.lastIndex.coerceAtLeast(0), 0L)
        exo.volume = 1f
        exo.play()
    }
    fun seekTo(ms: Int) = seekTo(ms.toLong())

    fun seekTo(ms: Long) {
        if (current?.isRadio == true) return
        cancelCrossfade(restoreVolume = true)
        crossfadeForIndex = -1
        player?.seekTo(PlaybackMath.seekTarget(ms, durationMs).toLong())
    }
    /** Salto relativo para doble toque en video (-10 s / +10 s). */
    fun seekBy(deltaMs: Int) {
        if (current?.isRadio == true) return
        seekTo(positionMs.toLong() + deltaMs.toLong())
    }

    /** Detiene y vacía la cola (p. ej. al borrar el archivo que sonaba). */
    fun stopAndClear() {
        cancelCrossfade(restoreVolume = true)
        runCatching { player?.stop(); player?.clearMediaItems() }
        queue = emptyList(); index = -1
        onChanged?.invoke()
    }

    /** Refresca datos de una pista de la cola tras renombrar/mover. */
    fun replaceTrack(track: Track) {
        queue = queue.map { if (it.uri == track.uri) track else it }
        onChanged?.invoke()
    }


    /** Cola editable: las operaciones se aplican también a ExoPlayer. */
    fun playAt(position: Int) {
        val exo = player ?: return
        if (position !in queue.indices) return
        cancelCrossfade(restoreVolume = true)
        crossfadeForIndex = -1
        index = position
        exo.seekTo(position, 0L)
        exo.volume = 1f
        exo.play()
        onChanged?.invoke()
    }

    fun addNext(track: Track): Boolean {
        val exo = player ?: return false
        if (queue.isEmpty()) return false
        cancelCrossfade(restoreVolume = true)
        val at = (index + 1).coerceIn(0, queue.size)
        queue = queue.toMutableList().apply { add(at, track) }
        exo.addMediaItem(at, mediaItemFor(track))
        onChanged?.invoke()
        return true
    }

    fun addToQueue(track: Track): Boolean {
        val exo = player ?: return false
        if (queue.isEmpty()) return false
        cancelCrossfade(restoreVolume = true)
        queue = queue + track
        exo.addMediaItem(mediaItemFor(track))
        onChanged?.invoke()
        return true
    }

    fun moveQueue(from: Int, to: Int): Boolean {
        val exo = player ?: return false
        if (from !in queue.indices || to !in queue.indices || from == to) return false
        // La actual no se mueve: evita saltos y confusión con crossfade/aleatorio.
        if (from == index || to == index) return false
        cancelCrossfade(restoreVolume = true)
        queue = queue.toMutableList().apply { add(to, removeAt(from)) }
        exo.moveMediaItem(from, to)
        onChanged?.invoke()
        return true
    }

    fun removeQueueAt(position: Int): Boolean {
        val exo = player ?: return false
        if (position !in queue.indices || position == index || queue.size <= 1) return false
        cancelCrossfade(restoreVolume = true)
        queue = queue.toMutableList().apply { removeAt(position) }
        exo.removeMediaItem(position)
        if (position < index) index--
        onChanged?.invoke()
        return true
    }

    /** Quita todo lo que sigue; conserva actual y anteriores. */
    fun clearUpcoming(): Int {
        val exo = player ?: return 0
        if (index < 0 || index >= queue.lastIndex) return 0
        cancelCrossfade(restoreVolume = true)
        val removed = queue.size - index - 1
        queue = queue.take(index + 1)
        exo.removeMediaItems(index + 1, exo.mediaItemCount)
        onChanged?.invoke()
        return removed
    }

    /** Mezcla solo las siguientes, sin tocar la que suena. */
    fun shuffleUpcoming(): Boolean {
        val exo = player ?: return false
        if (index < 0 || queue.size - index < 3) return false
        cancelCrossfade(restoreVolume = true)
        val upcoming = queue.drop(index + 1).shuffled()
        queue = queue.take(index + 1) + upcoming
        exo.removeMediaItems(index + 1, exo.mediaItemCount)
        exo.addMediaItems(upcoming.map { mediaItemFor(it) })
        onChanged?.invoke()
        return true
    }

    fun cycleRepeat(): Repeat {
        repeat = when (repeat) { Repeat.OFF -> Repeat.ALL; Repeat.ALL -> Repeat.ONE; Repeat.ONE -> Repeat.OFF }
        return repeat
    }
}
