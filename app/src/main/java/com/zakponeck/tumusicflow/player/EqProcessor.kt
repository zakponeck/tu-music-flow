@file:androidx.annotation.OptIn(UnstableApi::class)

package com.zakponeck.tumusicflow.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/** Ajustes compartidos del ecualizador de 10 bandas. Publicación atómica: el hilo de audio
 * siempre lee una foto completa e inmutable, nunca ganancias a medio escribir. */
object Eq10 {
    val FREQS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    const val RANGE_DB = 12f
    const val Q = 1.41

    data class ParametricBand(val freq: Float, val q: Float, val gainDb: Float, val type: Int = 0)
    // type: 0 peaking, 1 low-shelf, 2 high-shelf
    class Snapshot(val enabled: Boolean, val preampDb: Float, val protect: Boolean,
                   gainsIn: FloatArray, val version: Long,
                   parametricIn: List<ParametricBand> = emptyList(),
                   balanceIn: Float = 0f) {
        /** Balance estéreo: -1 = solo izquierda, 0 = centro, +1 = solo derecha. */
        val balance: Float = if (balanceIn.isFinite()) balanceIn.coerceIn(-1f, 1f) else 0f
        val parametric: List<ParametricBand> = parametricIn.take(5).map {
            ParametricBand(
                if (it.freq.isFinite()) it.freq.coerceIn(20f, 18000f) else 1000f,
                if (it.q.isFinite()) it.q.coerceIn(0.3f, 10f) else 1.41f,
                if (it.gainDb.isFinite()) it.gainDb.coerceIn(-RANGE_DB, RANGE_DB) else 0f,
                it.type.coerceIn(0, 2)
            )
        }
        val gains: FloatArray = FloatArray(10) { i ->
            val v = gainsIn.getOrElse(i) { 0f }
            if (v.isFinite()) v.coerceIn(-RANGE_DB, RANGE_DB) else 0f
        }
        /** Mayor respuesta real de la cadena (las bandas se solapan: no basta la banda mayor). */
        val maxResponseDb: Float by lazy {
            var m = 0.0
            for (k in 0..240) {
                val hz = 20.0 * (1000.0).pow(k / 240.0) // 20 Hz .. 20 kHz logarítmico
                val r = responseDb(hz, gains) + parametricResponseDb(hz, parametric)
                if (r > m) m = r
            }
            m.toFloat()
        }
        /** Con protección se resta la respuesta máxima completa: el neto nunca pasa del preamp. */
        fun effectivePreDb(): Float = preampDb - if (protect) maxResponseDb else 0f
    }

    private val ref = AtomicReference(Snapshot(false, 0f, true, FloatArray(10), 0L))
    val snapshot: Snapshot get() = ref.get()
    val enabled: Boolean get() = snapshot.enabled
    val protect: Boolean get() = snapshot.protect

    @Synchronized fun set(on: Boolean, pre: Float, g: FloatArray) {
        val cur = ref.get()
        val cleanPre = if (pre.isFinite()) pre.coerceIn(-24f, 24f) else 0f
        ref.set(Snapshot(on, cleanPre, cur.protect, g, cur.version + 1, cur.parametric, cur.balance))
    }
    @Synchronized fun setParametric(bands: List<ParametricBand>, enable: Boolean? = null) {
        val cur = ref.get()
        ref.set(Snapshot(enable ?: cur.enabled, cur.preampDb, cur.protect, cur.gains, cur.version + 1, bands, cur.balance))
    }
    @Synchronized fun setProtect(on: Boolean) {
        val cur = ref.get()
        ref.set(Snapshot(cur.enabled, cur.preampDb, on, cur.gains, cur.version + 1, cur.parametric, cur.balance))
    }

    @Synchronized fun setBalance(balance: Float) {
        val cur = ref.get()
        val clean = if (balance.isFinite()) balance.coerceIn(-1f, 1f) else 0f
        if (clean == cur.balance) return
        ref.set(Snapshot(cur.enabled, cur.preampDb, cur.protect, cur.gains, cur.version + 1, cur.parametric, clean))
    }
    val balance: Float get() = snapshot.balance

    fun responseDb(hz: Double, g: FloatArray): Double {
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
            total += 10 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
        }
        return total
    }

    fun parametricResponseDb(hz: Double, bands: List<ParametricBand>): Double {
        var total = 0.0; val fs = 48000.0
        for (band in bands) {
            if (band.gainDb == 0f) continue
            val c = coefficients(band.freq.toDouble(), band.q.toDouble(), band.gainDb.toDouble(), band.type, fs)
            val w = 2 * PI * hz / fs
            val c1 = cos(w); val s1 = sin(w); val c2 = cos(2*w); val s2 = sin(2*w)
            val nr = c[0] + c[1]*c1 + c[2]*c2; val ni = -(c[1]*s1 + c[2]*s2)
            val dr = 1.0 + c[3]*c1 + c[4]*c2; val di = -(c[3]*s1 + c[4]*s2)
            total += 10 * log10((nr*nr+ni*ni)/(dr*dr+di*di))
        }
        return total
    }

    /** RBJ biquad normalizado: peaking / low-shelf / high-shelf. */
    fun coefficients(freq: Double, q: Double, gainDb: Double, type: Int, fs: Double): DoubleArray {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2 * PI * freq.coerceIn(10.0, (fs/2.2).coerceAtLeast(10.0)) / fs.coerceAtLeast(1.0)
        val alpha = sin(w0) / (2 * q.coerceIn(0.3, 10.0))
        val cw = cos(w0); val sq = 2 * kotlin.math.sqrt(a) * alpha
        val b: DoubleArray; val aa: DoubleArray
        when (type) {
            1 -> { b = doubleArrayOf(a*((a+1)-(a-1)*cw+sq), 2*a*((a-1)-(a+1)*cw), a*((a+1)-(a-1)*cw-sq))
                   aa = doubleArrayOf((a+1)+(a-1)*cw+sq, -2*((a-1)+(a+1)*cw), (a+1)+(a-1)*cw-sq) }
            2 -> { b = doubleArrayOf(a*((a+1)+(a-1)*cw+sq), -2*a*((a-1)+(a+1)*cw), a*((a+1)+(a-1)*cw-sq))
                   aa = doubleArrayOf((a+1)-(a-1)*cw+sq, 2*((a-1)-(a+1)*cw), (a+1)-(a-1)*cw-sq) }
            else -> { b = doubleArrayOf(1+alpha*a, -2*cw, 1-alpha*a); aa = doubleArrayOf(1+alpha/a, -2*cw, 1-alpha/a) }
        }
        return doubleArrayOf(b[0]/aa[0], b[1]/aa[0], b[2]/aa[0], aa[1]/aa[0], aa[2]/aa[0])
    }
}

/** Procesador propio: 10 peaking biquad + preamp + limitador suave.
 * Soporta PCM 16/24/32 bits y float (FLAC hi-res incluido). */
class EqProcessor : BaseAudioProcessor() {
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT
    private var bytesPerSample = 2
    private var seenVersion = -1L
    private var wasEnabled = false
    private var eqEnabled = false
    private var preGain = 1.0
    private var targetPreGain = 1.0
    private var protect = true
    private val coef = Array(15) { DoubleArray(5) }        // coeficientes en uso (con rampa)
    private val targetCoef = Array(15) { DoubleArray(5) }  // destino
    private var active = BooleanArray(15)
    private var targetActive = BooleanArray(15)
    private var ramping = false
    private var z1 = Array(8) { DoubleArray(15) }
    private var z2 = Array(8) { DoubleArray(15) }
    private var balanceLeft = 1.0
    private var balanceRight = 1.0
    private var targetBalanceLeft = 1.0
    private var targetBalanceRight = 1.0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        bytesPerSample = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return AudioFormat.NOT_SET
        }
        if (inputAudioFormat.channelCount !in 1..8 || inputAudioFormat.sampleRate <= 0)
            return AudioFormat.NOT_SET
        encoding = inputAudioFormat.encoding
        channels = inputAudioFormat.channelCount
        seenVersion = -1L; wasEnabled = false; clearState()
        balanceLeft = 1.0; balanceRight = 1.0; targetBalanceLeft = 1.0; targetBalanceRight = 1.0
        return inputAudioFormat
    }

    override fun onFlush() {
        clearState(); seenVersion = -1L; wasEnabled = false
        balanceLeft = 1.0; balanceRight = 1.0; targetBalanceLeft = 1.0; targetBalanceRight = 1.0
    }
    private fun clearState() { for (c in z1.indices) { z1[c].fill(0.0); z2[c].fill(0.0) } }

    private fun rebuild(snap: Eq10.Snapshot, snapToTarget: Boolean) {
        val fs = inputAudioFormat.sampleRate.toDouble()
        for (i in 0 until 10) {
            val g = snap.gains[i]
            targetActive[i] = g != 0f && Eq10.FREQS[i] < fs / 2.2
            if (targetActive[i]) {
                val a = 10.0.pow(g / 40.0)
                val w0 = 2 * PI * Eq10.FREQS[i] / fs
                val alpha = sin(w0) / (2 * Eq10.Q)
                val a0 = 1 + alpha / a
                targetCoef[i][0] = (1 + alpha * a) / a0
                targetCoef[i][1] = (-2 * cos(w0)) / a0
                targetCoef[i][2] = (1 - alpha * a) / a0
                targetCoef[i][3] = (-2 * cos(w0)) / a0
                targetCoef[i][4] = (1 - alpha / a) / a0
            } else {
                // Identidad: permite rampa suave al apagar una banda sin click.
                targetCoef[i][0] = 1.0; targetCoef[i][1] = 0.0; targetCoef[i][2] = 0.0
                targetCoef[i][3] = 0.0; targetCoef[i][4] = 0.0
            }
        }
        for (j in 0 until 5) {
            val i = 10 + j; val band = snap.parametric.getOrNull(j)
            targetActive[i] = band != null && band.gainDb != 0f && band.freq < fs / 2.2
            if (targetActive[i] && band != null) {
                Eq10.coefficients(band.freq.toDouble(), band.q.toDouble(), band.gainDb.toDouble(), band.type, fs)
                    .copyInto(targetCoef[i])
            } else {
                targetCoef[i][0]=1.0; targetCoef[i][1]=0.0; targetCoef[i][2]=0.0; targetCoef[i][3]=0.0; targetCoef[i][4]=0.0
            }
        }
        targetPreGain = 10.0.pow(snap.effectivePreDb() / 20.0)
        protect = snap.protect
        // Ley simple sin subir volumen: se atenúa el lado contrario.
        targetBalanceLeft = if (snap.balance > 0f) 1.0 - snap.balance else 1.0
        targetBalanceRight = if (snap.balance < 0f) 1.0 + snap.balance else 1.0
        if (snapToTarget) {
            for (i in 0 until 15) { targetCoef[i].copyInto(coef[i]); active[i] = targetActive[i] }
            preGain = targetPreGain; ramping = false
            balanceLeft = targetBalanceLeft; balanceRight = targetBalanceRight
        } else {
            for (i in 0 until 15) if (targetActive[i]) active[i] = true
            ramping = true
        }
        seenVersion = snap.version
    }

    /** Un paso de rampa por frame (~5 ms): coeficientes y preamp sin saltos audibles. */
    private fun rampStep() {
        if (!ramping) return
        val k = 0.004
        var done = true
        for (i in 0 until 15) for (j in 0 until 5) {
            val d = targetCoef[i][j] - coef[i][j]
            if (kotlin.math.abs(d) > 1e-9) { coef[i][j] += d * k; done = false }
            else coef[i][j] = targetCoef[i][j]
        }
        val dp = targetPreGain - preGain
        if (kotlin.math.abs(dp) > 1e-9) { preGain += dp * k; done = false } else preGain = targetPreGain
        val dl = targetBalanceLeft - balanceLeft
        if (kotlin.math.abs(dl) > 1e-9) { balanceLeft += dl * k; done = false } else balanceLeft = targetBalanceLeft
        val dr = targetBalanceRight - balanceRight
        if (kotlin.math.abs(dr) > 1e-9) { balanceRight += dr * k; done = false } else balanceRight = targetBalanceRight
        if (done) {
            ramping = false
            for (i in 0 until 15) active[i] = targetActive[i]
            clearStateIfIdle()
        }
    }
    private fun clearStateIfIdle() { if (active.none { it }) clearState() }

    private fun filter(x: Double, ch: Int): Double {
        // Balance también funciona con el EQ apagado; en mono no cambia nada.
        val balanceGain = when {
            channels < 2 -> 1.0
            ch == 0 -> balanceLeft
            ch == 1 -> balanceRight
            else -> 1.0
        }
        if (!eqEnabled) return x * balanceGain
        var v = x * preGain
        for (i in 0 until 15) {
            if (!active[i]) continue
            val c = coef[i]
            val y = c[0] * v + z1[ch][i]
            z1[ch][i] = c[1] * v - c[3] * y + z2[ch][i]
            z2[ch][i] = c[2] * v - c[4] * y
            v = y
        }
        return softLimit(v) * balanceGain
    }

    /** Limitador suave: por encima de -1 dBFS comprime con tanh, nunca recorta duro. */
    private fun softLimit(v: Double): Double {
        if (!v.isFinite()) return 0.0
        if (!protect) return v.coerceIn(-1.0, 1.0)
        val t = 0.89
        val a = kotlin.math.abs(v)
        if (a <= t) return v
        val over = (a - t) / (1.0 - t)
        val limited = t + (1.0 - t) * tanh(over)
        return if (v < 0) -limited else limited
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size).order(ByteOrder.nativeOrder())
        val snap = Eq10.snapshot
        val procesar = snap.enabled || snap.balance != 0f || balanceLeft < 0.999 || balanceRight < 0.999
        if (!procesar) {
            if (wasEnabled) { clearState(); wasEnabled = false; seenVersion = -1L }
            out.put(inputBuffer); out.flip(); return
        }
        eqEnabled = snap.enabled
        if (!wasEnabled) { // reactivación limpia: sin estado de pista/momento anterior
            clearState(); rebuild(snap, snapToTarget = true); wasEnabled = true
        } else if (seenVersion != snap.version) rebuild(snap, snapToTarget = false)

        val src = inputBuffer.order(ByteOrder.nativeOrder())
        val frameBytes = bytesPerSample * channels
        val frames = size / frameBytes
        var pos = src.position()
        val start = pos
        for (f in 0 until frames) {
            rampStep()
            for (ch in 0 until channels) {
                val x = when (encoding) {
                    C.ENCODING_PCM_FLOAT -> src.getFloat(pos).toDouble()
                    C.ENCODING_PCM_16BIT -> src.getShort(pos) / 32768.0
                    C.ENCODING_PCM_24BIT -> {
                        var v = (src.get(pos).toInt() and 0xFF) or
                            ((src.get(pos + 1).toInt() and 0xFF) shl 8) or
                            (src.get(pos + 2).toInt() shl 16)
                        v / 8388608.0
                    }
                    else -> src.getInt(pos) / 2147483648.0 // PCM 32
                }
                val y = filter(x, ch)
                when (encoding) {
                    C.ENCODING_PCM_FLOAT -> out.putFloat(y.toFloat())
                    C.ENCODING_PCM_16BIT -> out.putShort((y * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                    C.ENCODING_PCM_24BIT -> {
                        val v = (y * 8388607.0).toInt().coerceIn(-8388608, 8388607)
                        out.put((v and 0xFF).toByte()); out.put(((v shr 8) and 0xFF).toByte()); out.put(((v shr 16) and 0xFF).toByte())
                    }
                    else -> out.putInt((y * 2147483647.0).toLong().coerceIn(-2147483648L, 2147483647L).toInt())
                }
                pos += bytesPerSample
            }
        }
        // Bytes de frame incompleto: se copian tal cual, no se pierden muestras.
        val tail = size - frames * frameBytes
        for (i in 0 until tail) out.put(src.get(start + frames * frameBytes + i))
        src.position(src.limit())
        out.flip()
    }
}
