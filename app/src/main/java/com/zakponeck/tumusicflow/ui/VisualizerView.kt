package com.zakponeck.tumusicflow.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.audiofx.Visualizer
import android.util.AttributeSet
import android.view.View
import kotlin.math.hypot
import kotlin.math.log10

/**
 * Visualizador propio de barras (ideas de reproductores clásicos, código original).
 * Usa android.media.audiofx.Visualizer sobre la sesión de audio de la app;
 * requiere permiso RECORD_AUDIO. Sin permiso o sin sesión, dibuja barras suaves
 * de reposo para no dejar un hueco tosco.
 */
class VisualizerView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private var visualizer: Visualizer? = null
    private var sessionId: Int = 0
    private val bars = FloatArray(BARS)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4FC3F7") }
    private val rect = RectF()
    var accentColor: Int
        get() = paint.color
        set(value) { paint.color = value; invalidate() }

    fun attach(session: Int) {
        if (session == 0 || session == sessionId && visualizer != null) return
        release()
        sessionId = session
        visualizer = runCatching {
            Visualizer(session).apply {
                captureSize = Visualizer.getCaptureSizeRange()[0]
                setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}
                    override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                        if (fft == null) return
                        // Magnitudes FFT agrupadas en barras logarítmicas.
                        val usable = fft.size / 2
                        for (b in 0 until BARS) {
                            val start = (Math.pow(usable.toDouble(), b.toDouble() / BARS)).toInt().coerceIn(1, usable - 1)
                            val end = (Math.pow(usable.toDouble(), (b + 1).toDouble() / BARS)).toInt().coerceIn(start + 1, usable)
                            var peak = 0.0
                            for (i in start until end) {
                                val re = fft[2 * i].toDouble(); val im = fft[2 * i + 1].toDouble()
                                peak = maxOf(peak, hypot(re, im))
                            }
                            val level = (log10(1.0 + peak) / 2.2).toFloat().coerceIn(0f, 1f)
                            bars[b] = maxOf(level, bars[b] * 0.82f) // caída suave
                        }
                        postInvalidateOnAnimation()
                    }
                }, Visualizer.getMaxCaptureRate() / 2, false, true)
                enabled = true
            }
        }.getOrNull()
    }

    fun release() {
        runCatching { visualizer?.enabled = false; visualizer?.release() }
        visualizer = null; sessionId = 0
        bars.fill(0f); invalidate()
    }

    override fun onDetachedFromWindow() { release(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val slot = w / BARS
        val barW = slot * 0.62f
        for (b in 0 until BARS) {
            val level = if (visualizer != null) bars[b] else 0.08f + 0.04f * kotlin.math.sin(b * 0.9f)
            val barH = (h * level).coerceAtLeast(4f)
            val x = b * slot + (slot - barW) / 2
            rect.set(x, h - barH, x + barW, h)
            canvas.drawRoundRect(rect, barW / 2, barW / 2, paint)
        }
    }

    companion object { private const val BARS = 28 }
}
