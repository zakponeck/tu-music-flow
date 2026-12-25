package com.zakponeck.tumusicflow.core

import java.math.BigInteger

/** Cálculos puros de reproducción, seguros ante valores externos extremos. */
object PlaybackMath {
    fun seekTarget(requestedMs: Long, durationMs: Int): Int {
        val max = if (durationMs > 0) durationMs.toLong() else Int.MAX_VALUE.toLong()
        return requestedMs.coerceIn(0L, max).toInt()
    }

    fun queueIndex(id: Long, queueSize: Int): Int? =
        if (queueSize > 0 && id in 0 until queueSize.toLong()) id.toInt() else null

    /** Progreso 0..1000 para notificación, sin desbordar con archivos muy largos. */
    fun notificationProgress(positionMs: Long, durationMs: Long): Int? {
        if (durationMs <= 0L) return null
        val safePosition = positionMs.coerceIn(0L, durationMs)
        return (BigInteger.valueOf(safePosition) * BigInteger.valueOf(1000L) /
            BigInteger.valueOf(durationMs)).toInt().coerceIn(0, 1000)
    }

    /**
     * ¿Hace falta despertar el temporizador del reproductor? Solo con
     * temporizador de sueño activo o, sonando, con crossfade local o
     * repetición A–B. En pausa sin sueño no hay nada que vigilar: antes
     * despertaba cada 2 s para siempre y gastaba batería.
     */
    fun tickerNecesario(
        sleepActivo: Boolean, isPlaying: Boolean, crossfadeSec: Int,
        esRadio: Boolean, esVideo: Boolean, esStreamHttp: Boolean,
        repetirUna: Boolean, abActivo: Boolean
    ): Boolean {
        if (sleepActivo) return true
        if (!isPlaying) return false
        if (abActivo) return true
        return crossfadeSec > 0 && !esRadio && !esVideo && !esStreamHttp && !repetirUna
    }

    fun finiteFloat(value: Float, fallback: Float, min: Float, max: Float): Float = when {
        value.isNaN() -> fallback.coerceIn(min, max)
        value == Float.POSITIVE_INFINITY -> max
        value == Float.NEGATIVE_INFINITY -> min
        else -> value.coerceIn(min, max)
    }
}
