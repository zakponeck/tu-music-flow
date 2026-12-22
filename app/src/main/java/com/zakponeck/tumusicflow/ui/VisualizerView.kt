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
    private val path = android.graphics.Path()
    /** 0 barras, 1 espejo, 2 círculo, 3 onda, 4 puntos, 5 apagado, 6 degradado, 7 anillos, 8 neón. */
    var mode: Int = 0
        set(value) { val v = value.coerceIn(0, 8); if (field != v) { field = v; invalidate() } }
    /** Animación suave mientras suena, aunque no haya permiso de visualizador. */
    var playing: Boolean = false
        set(value) { if (field != value) { field = value; invalidate() } }
    private var phase: Float = 0f
    // Color guardado aparte: el modo degradado pinta cada barra con su propio
    // color y antes el acento se perdía (quedaba el último color del degradado).
    private var accent: Int = paint.color
    var accentColor: Int
        get() = accent
        set(value) { if (accent != value) { accent = value; paint.color = value; invalidate() } }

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
                        if (usable < 2) return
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
        if (mode == 5) return
        paint.color = accent
        // Batería: con visualizador real el redibujo lo marca el FFT; el
        // temporizador de 50 ms solo hace falta en la animación de respaldo.
        if (playing && visualizer == null) { phase += 0.18f; postInvalidateDelayed(50) }
        fun level(b: Int) = if (visualizer != null) bars[b]
            else if (playing) 0.35f + 0.30f * kotlin.math.sin(phase + b * 0.55f)
            else 0.10f + 0.05f * kotlin.math.sin(b * 0.9f)
        when (mode) {
            1 -> { // espejo desde el centro
                val slot = w / BARS; val barW = slot * 0.62f
                for (b in 0 until BARS) {
                    val barH = (h * level(b)).coerceAtLeast(4f)
                    val x = b * slot + (slot - barW) / 2
                    rect.set(x, h / 2 - barH / 2, x + barW, h / 2 + barH / 2)
                    canvas.drawRoundRect(rect, barW / 2, barW / 2, paint)
                }
            }
            2 -> { // círculo de barras
                val cx = w / 2; val cy = h / 2
                val base = minOf(w, h) * 0.28f
                paint.strokeWidth = 5f; paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND
                for (b in 0 until BARS) {
                    val ang = (b.toFloat() / BARS) * 2f * Math.PI.toFloat() - Math.PI.toFloat() / 2
                    val len = base * (0.25f + level(b))
                    canvas.drawLine(cx + kotlin.math.cos(ang) * base, cy + kotlin.math.sin(ang) * base,
                        cx + kotlin.math.cos(ang) * (base + len), cy + kotlin.math.sin(ang) * (base + len), paint)
                }
                paint.style = Paint.Style.FILL
            }
            3 -> { // onda continua
                paint.strokeWidth = 5f; paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND
                path.reset()
                for (b in 0 until BARS) {
                    val x = w * b / (BARS - 1)
                    val y = h / 2 - (level(b) - 0.35f) * h * 0.9f
                    if (b == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                canvas.drawPath(path, paint)
                paint.style = Paint.Style.FILL
            }
            4 -> { // puntos que laten
                val slot = w / BARS
                for (b in 0 until BARS) {
                    val r = (3f + level(b) * h * 0.22f).coerceAtMost(slot * 0.45f)
                    canvas.drawCircle(b * slot + slot / 2, h / 2, r, paint)
                }
            }
            6 -> { // espectro degradado con picos
                val slot=w/BARS; val barW=slot*0.66f
                for(b in 0 until BARS){ val lv=level(b); val barH=(h*lv).coerceAtLeast(4f); val x=b*slot+(slot-barW)/2
                    paint.color=android.graphics.Color.HSVToColor(floatArrayOf(190f+130f*b/BARS,0.75f,0.55f+0.45f*lv))
                    rect.set(x,h-barH,x+barW,h); canvas.drawRoundRect(rect,barW/2,barW/2,paint)
                    canvas.drawCircle(x+barW/2,(h-barH-5f).coerceAtLeast(3f),3f,paint) }
                paint.color=accent
            }
            7 -> { // anillos que laten por bandas
                val cx=w/2; val cy=h/2; paint.style=Paint.Style.STROKE; paint.strokeCap=Paint.Cap.ROUND
                for(ring in 0 until 5){ val from=ring*BARS/5; val to=(ring+1)*BARS/5
                    val avg=(from until to).map{level(it)}.average().toFloat()
                    paint.strokeWidth=4f+avg*8f; paint.alpha=90+ring*35
                    val radius=minOf(w,h)*(0.10f+ring*0.085f+avg*0.035f)
                    canvas.drawCircle(cx,cy,radius,paint) }
                paint.alpha=255; paint.style=Paint.Style.FILL
            }
            8 -> { // onda neón doble
                paint.style=Paint.Style.STROKE; paint.strokeCap=Paint.Cap.ROUND
                for(pass in 0..1){ paint.strokeWidth=if(pass==0)11f else 4f; paint.alpha=if(pass==0)55 else 255
                    path.reset(); for(b in 0 until BARS){ val x=w*b/(BARS-1); val y=h/2-(level(b)-0.35f)*h*0.95f
                        if(b==0)path.moveTo(x,y)else path.lineTo(x,y) }; canvas.drawPath(path,paint) }
                paint.alpha=255; paint.style=Paint.Style.FILL
            }
            else -> {
                val slot = w / BARS; val barW = slot * 0.62f
                for (b in 0 until BARS) {
                    val barH = (h * level(b)).coerceAtLeast(4f)
                    val x = b * slot + (slot - barW) / 2
                    rect.set(x, h - barH, x + barW, h)
                    canvas.drawRoundRect(rect, barW / 2, barW / 2, paint)
                }
            }
        }
    }

    companion object { private const val BARS = 28 }
}
