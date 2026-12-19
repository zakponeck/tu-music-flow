@file:androidx.annotation.OptIn(UnstableApi::class)

package com.zakponeck.tumusicflow.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Ajustes compartidos del ecualizador de 10 bandas (los leen todos los procesadores). */
object Eq10 {
    val FREQS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    const val RANGE_DB = 12f
    const val Q = 1.41

    @Volatile var enabled = false
    @Volatile var preampDb = 0f
    @Volatile var protect = true
    val gains = FloatArray(10)
    @Volatile var version = 0

    fun set(on: Boolean, pre: Float, g: FloatArray) {
        enabled = on; preampDb = pre
        for (i in 0 until 10) gains[i] = g.getOrElse(i) { 0f }.coerceIn(-RANGE_DB, RANGE_DB)
        version++
    }

    /** Preamp efectivo: con protección baja el nivel según el mayor realce, para evitar saturación. */
    fun effectivePreDb(): Float {
        val maxBoost = gains.maxOrNull()?.coerceAtLeast(0f) ?: 0f
        return preampDb - if (protect) maxBoost * 0.5f else 0f
    }

    /** Respuesta en dB de la cadena completa a [hz] (para dibujar la curva real). */
    fun responseDb(hz: Double, g: FloatArray = gains): Double {
        var total = 0.0
        val fs = 48000.0
        for (i in 0 until 10) {
            if (g[i] == 0f) continue
            val a = 10.0.pow(g[i] / 40.0)
            val w0 = 2 * PI * FREQS[i] / fs
            val alpha = sin(w0) / (2 * Q)
            val b0 = 1 + alpha * a; val b1 = -2 * cos(w0); val b2 = 1 - alpha * a
            val a0 = 1 + alpha / a; val a1 = b1; val a2 = 1 - alpha / a
            val w = 2 * PI * hz / fs
            val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
            val nr = b0 + b1 * c1 + b2 * c2; val ni = -(b1 * s1 + b2 * s2)
            val dr = a0 + a1 * c1 + a2 * c2; val di = -(a1 * s1 + a2 * s2)
            total += 10 * kotlin.math.log10((nr * nr + ni * ni) / (dr * dr + di * di))
        }
        return total
    }
}

/** Procesador de audio propio: 10 filtros "peaking" (biquad) + preamp, en PCM 16 bits o float. */
class EqProcessor : BaseAudioProcessor() {
    private var channels = 2
    private var float = false
    private var seenVersion = -1
    private var preGain = 1.0
    // coef[banda] = b0,b1,b2,a1,a2 normalizados; estado z1,z2 por canal y banda
    private val coef = Array(10) { DoubleArray(5) }
    private var active = BooleanArray(10)
    private var z1 = Array(8) { DoubleArray(10) }
    private var z2 = Array(8) { DoubleArray(10) }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT)
            return AudioFormat.NOT_SET
        if (inputAudioFormat.channelCount > 8) return AudioFormat.NOT_SET
        float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        channels = inputAudioFormat.channelCount
        seenVersion = -1
        return inputAudioFormat
    }

    override fun onFlush() {
        for (c in z1.indices) { z1[c].fill(0.0); z2[c].fill(0.0) }
        seenVersion = -1
    }

    private fun rebuild() {
        val fs = inputAudioFormat.sampleRate.toDouble()
        for (i in 0 until 10) {
            val g = Eq10.gains[i]
            active[i] = g != 0f && Eq10.FREQS[i] < fs / 2.2
            if (!active[i]) continue
            val a = 10.0.pow(g / 40.0)
            val w0 = 2 * PI * Eq10.FREQS[i] / fs
            val alpha = sin(w0) / (2 * Eq10.Q)
            val a0 = 1 + alpha / a
            coef[i][0] = (1 + alpha * a) / a0
            coef[i][1] = (-2 * cos(w0)) / a0
            coef[i][2] = (1 - alpha * a) / a0
            coef[i][3] = (-2 * cos(w0)) / a0
            coef[i][4] = (1 - alpha / a) / a0
        }
        preGain = 10.0.pow(Eq10.effectivePreDb() / 20.0)
        seenVersion = Eq10.version
    }

    private fun filter(x: Double, ch: Int): Double {
        var v = x * preGain
        for (i in 0 until 10) {
            if (!active[i]) continue
            val c = coef[i]
            val y = c[0] * v + z1[ch][i]
            z1[ch][i] = c[1] * v - c[3] * y + z2[ch][i]
            z2[ch][i] = c[2] * v - c[4] * y
            v = y
        }
        return v
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size).order(ByteOrder.nativeOrder())
        if (!Eq10.enabled) {
            out.put(inputBuffer); out.flip(); return
        }
        if (seenVersion != Eq10.version) rebuild()
        val src = inputBuffer.order(ByteOrder.nativeOrder())
        var pos = src.position()
        val end = src.limit()
        var ch = 0
        if (float) {
            while (pos + 4 <= end) {
                out.putFloat(filter(src.getFloat(pos).toDouble(), ch).toFloat())
                pos += 4; ch = (ch + 1) % channels
            }
        } else {
            while (pos + 2 <= end) {
                val y = filter(src.getShort(pos).toDouble(), ch)
                out.putShort(y.coerceIn(-32768.0, 32767.0).toInt().toShort())
                pos += 2; ch = (ch + 1) % channels
            }
        }
        src.position(end)
        out.flip()
    }
}
