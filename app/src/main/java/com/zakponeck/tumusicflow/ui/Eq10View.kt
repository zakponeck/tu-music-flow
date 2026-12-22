package com.zakponeck.tumusicflow.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.LinearGradient
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.zakponeck.tumusicflow.player.Eq10
import kotlin.math.abs

/** Ecualizador gráfico de 10 bandas: arrastra cada punto; la curva es la respuesta real del filtro. */
class Eq10View(context: Context, private var cAccent: Int, private var cText: Int, private var cSoft: Int) : View(context) {
    val gains = FloatArray(10)
    var onChange: ((FloatArray) -> Unit)? = null
    private var anim: ValueAnimator? = null
    private var dragging = -1
    private val pathReuse = Path()
    private val areaReuse = Path()
    private val d = resources.displayMetrics.density

    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = d; color = (cSoft and 0x00FFFFFF) or 0x40000000 }
    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d; color = cAccent; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cAccent }
    private val dotIn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color_white }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cSoft; textSize = 10.5f * d; textAlign = Paint.Align.CENTER }
    private val value = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cText; textSize = 11f * d; textAlign = Paint.Align.CENTER }

    private val padT = 18 * d; private val padB = 22 * d; private val padX = 14 * d
    // Degradado cacheado: antes se creaba uno nuevo en cada redibujo (arrastre).
    private var fillShader: LinearGradient? = null
    private var fillShaderKey: Long = 0L
    init { contentDescription = "Ecualizador de 10 bandas, arrastra cada punto para ajustar" }
    private fun colX(i: Int) = padX + (width - 2 * padX) * (i + 0.5f) / 10f
    private fun gainY(g: Float): Float {
        val h = height - padT - padB
        return padT + h * (1f - (g + Eq10.RANGE_DB) / (2 * Eq10.RANGE_DB))
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (210 * d).toInt())
    }

    fun setColors(accent: Int, text: Int, soft: Int) {
        cAccent = accent; cText = text; cSoft = soft
        grid.color = (soft and 0x00FFFFFF) or 0x40000000
        curve.color = accent; dot.color = accent; label.color = soft; value.color = text
        invalidate()
    }

    /** Lleva las bandas a [target] con una animación suave (como los presets de Poweramp). */
    fun animateTo(target: FloatArray) {
        anim?.cancel()
        val from = gains.copyOf()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450; interpolator = DecelerateInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                for (i in 0 until 10) gains[i] = from[i] + (target.getOrElse(i) { 0f } - from[i]) * t
                invalidate(); onChange?.invoke(gains)
            }
            start()
        }
    }

    fun isDragging() = dragging >= 0

    fun setNow(g: FloatArray) {
        anim?.cancel()
        for (i in 0 until 10) gains[i] = g.getOrElse(i) { 0f }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val left = padX; val right = width - padX
        for (db in intArrayOf(-12, -6, 0, 6, 12)) {
            val y = gainY(db.toFloat())
            grid.strokeWidth = if (db == 0) 1.6f * d else d
            c.drawLine(left, y, right, y, grid)
        }
        // curva: respuesta real a 120 puntos logarítmicos
        val path = pathReuse.apply { reset() }; val area = areaReuse.apply { reset() }
        val n = 120
        for (k in 0..n) {
            val x = left + (right - left) * k / n
            val pos = ((x - padX) / (width - 2 * padX) * 10f - 0.5f).coerceIn(-0.5f, 9.5f)
            // las columnas están a una octava de distancia: 31 Hz · 2^posición
            val hz = 31.0 * Math.pow(2.0, pos.toDouble())
            val db = Eq10.responseDb(hz, gains).toFloat().coerceIn(-Eq10.RANGE_DB, Eq10.RANGE_DB)
            val y = gainY(db)
            if (k == 0) { path.moveTo(x, y); area.moveTo(x, gainY(0f)); area.lineTo(x, y) } else { path.lineTo(x, y); area.lineTo(x, y) }
        }
        area.lineTo(right, gainY(0f)); area.close()
        val key = (height.toLong() shl 32) or (cAccent.toLong() and 0xFFFFFFFFL)
        if (fillShader == null || key != fillShaderKey) {
            fillShaderKey = key
            fillShader = LinearGradient(0f, padT, 0f, height - padB, (cAccent and 0x00FFFFFF) or 0x55000000, (cAccent and 0x00FFFFFF) or 0x08000000, Shader.TileMode.CLAMP)
        }
        fill.shader = fillShader
        c.drawPath(area, fill)
        c.drawPath(path, curve)
        for (i in 0 until 10) {
            val x = colX(i); val y = gainY(gains[i])
            val r = (if (i == dragging) 11f else 8f) * d
            c.drawCircle(x, y, r, dot); c.drawCircle(x, y, r * 0.45f, dotIn)
            val f = Eq10.FREQS[i].toInt()
            c.drawText(if (f >= 1000) "${f / 1000}k" else "$f", x, height - 6 * d, label)
        }
        if (dragging >= 0) {
            val g = gains[dragging]
            c.drawText(String.format("%+.1f dB", g), colX(dragging), (gainY(g) - 16 * d).coerceAtLeast(12 * d), value)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                anim?.cancel()
                dragging = (0 until 10).minByOrNull { abs(colX(it) - e.x) } ?: -1
                move(e.y)
            }
            MotionEvent.ACTION_MOVE -> move(e.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = -1; invalidate(); parent?.requestDisallowInterceptTouchEvent(false)
                if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onDetachedFromWindow() { anim?.cancel(); anim = null; super.onDetachedFromWindow() }

    private fun move(y: Float) {
        if (dragging < 0) return
        val h = height - padT - padB
        val g = ((1f - (y - padT) / h) * 2 * Eq10.RANGE_DB - Eq10.RANGE_DB).coerceIn(-Eq10.RANGE_DB, Eq10.RANGE_DB)
        gains[dragging] = Math.round(g * 2f) / 2f
        invalidate(); onChange?.invoke(gains)
    }

    private companion object { const val Color_white = 0xFFFFFFFF.toInt() }
}
