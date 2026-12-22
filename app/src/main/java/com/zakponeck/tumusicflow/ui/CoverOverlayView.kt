package com.zakponeck.tumusicflow.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Animación superpuesta sobre la portada, a elegir: partículas, anillos,
 * ondas, estrellas o brillo. Código propio, ligero: solo se redibuja
 * mientras suena música y la vista está visible. No intercepta toques
 * (los gestos de la portada siguen funcionando debajo).
 */
class CoverOverlayView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    /** ninguna, particulas, anillos, ondas, estrellas, brillo */
    var mode: String = "ninguna"
        set(value) { if (field != value) { field = value; visibility = if (value == "ninguna") GONE else VISIBLE; invalidate() } }
    /** 0 suave, 1 media, 2 fuerte */
    var intensity: Int = 1
        set(value) { val v = value.coerceIn(0, 2); if (field != v) { field = v; invalidate() } }
    var playing: Boolean = false
        set(value) { if (field != value) { field = value; if (value) postInvalidateOnAnimation() else invalidate() } }
    var accentColor: Int = Color.parseColor("#4FC3F7")
        set(value) { if (field != value) { field = value; invalidate() } }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init { isClickable = false; isFocusable = false; visibility = GONE }

    // Pseudo-aleatorio estable por índice (sin guardar estado entre frames).
    private fun rand(i: Int, salt: Int): Float {
        var x = (i * 1103515245 + salt * 12345 + 67890)
        x = x xor (x shr 13); x *= 1274126177; x = x xor (x shr 16)
        return (x and 0xFFFF) / 65535f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (mode == "ninguna" || width == 0 || height == 0) return
        val w = width.toFloat(); val h = height.toFloat()
        val t = System.currentTimeMillis() / 1000.0
        val fuerza = when (intensity) { 0 -> 0.55f; 2 -> 1.5f; else -> 1f }
        when (mode) {
            "particulas" -> {
                val n = (26 * fuerza).toInt().coerceIn(10, 44)
                for (i in 0 until n) {
                    val speed = 0.03f + rand(i, 1) * 0.05f
                    val prog = ((rand(i, 2) + t * speed) % 1.0).toFloat()
                    val x = (rand(i, 3) + 0.03f * sin(t * 1.3 + i).toFloat()) * w
                    val y = h * (1f - prog)
                    val r = (2f + rand(i, 4) * 5f) * fuerza
                    val alpha = (sin(prog * Math.PI).toFloat() * 190).toInt().coerceIn(0, 255)
                    paint.style = Paint.Style.FILL
                    paint.color = accentColor; paint.alpha = alpha
                    canvas.drawCircle(x, y, r, paint)
                }
            }
            "anillos" -> {
                val cx = w / 2f; val cy = h / 2f
                val maxR = minOf(w, h) * 0.52f
                paint.style = Paint.Style.STROKE
                for (i in 0 until 4) {
                    val prog = ((t * 0.22 + i * 0.25) % 1.0).toFloat()
                    paint.strokeWidth = (2f + 5f * (1f - prog)) * fuerza
                    paint.color = accentColor
                    paint.alpha = ((1f - prog) * 170).toInt().coerceIn(0, 255)
                    canvas.drawCircle(cx, cy, maxR * prog, paint)
                }
            }
            "ondas" -> {
                paint.style = Paint.Style.STROKE
                for (k in 0 until 3) {
                    val baseY = h * (0.72f + k * 0.09f)
                    val amp = h * 0.035f * fuerza * (1f - k * 0.22f)
                    paint.strokeWidth = 3f * fuerza
                    paint.color = accentColor
                    paint.alpha = (200 - k * 55).coerceIn(0, 255)
                    path.reset()
                    var x = 0f
                    while (x <= w) {
                        val y = baseY + amp * sin(x / w * 9.4 + t * (2.2 + k * 0.7) + k * 1.7).toFloat()
                        if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                        x += w / 40f
                    }
                    canvas.drawPath(path, paint)
                }
            }
            "estrellas" -> {
                val n = (30 * fuerza).toInt().coerceIn(12, 50)
                paint.style = Paint.Style.FILL
                for (i in 0 until n) {
                    val x = rand(i, 5) * w; val y = rand(i, 6) * h
                    val tw = 0.5f + 0.5f * sin(t * (1.5 + rand(i, 7) * 2.5) + i * 2.1).toFloat()
                    val r = (1.5f + rand(i, 8) * 3.5f) * fuerza * (0.5f + tw)
                    paint.color = Color.WHITE
                    paint.alpha = (60 + tw * 195).toInt().coerceIn(0, 255)
                    canvas.drawCircle(x, y, r, paint)
                    if (tw > 0.82f) { // destello en cruz de las más brillantes
                        paint.strokeWidth = 1.6f; paint.style = Paint.Style.STROKE
                        val d = r * 3.2f
                        canvas.drawLine(x - d, y, x + d, y, paint)
                        canvas.drawLine(x, y - d, x, y + d, paint)
                        paint.style = Paint.Style.FILL
                    }
                }
            }
            "brillo" -> {
                val cx = w / 2f; val cy = h / 2f
                val pulso = 0.5f + 0.5f * sin(t * 2.4).toFloat()
                val r = minOf(w, h) * (0.42f + 0.10f * pulso * fuerza)
                val base = accentColor and 0x00FFFFFF
                paint.style = Paint.Style.FILL
                paint.shader = RadialGradient(cx, cy, r,
                    intArrayOf(base or (((90 + pulso * 90) * fuerza).toInt().coerceIn(0, 255) shl 24),
                        base or 0x00000000),
                    null, Shader.TileMode.CLAMP)
                paint.alpha = 255
                canvas.drawCircle(cx, cy, r, paint)
                paint.shader = null
                // barrido de luz diagonal suave
                val sx = ((t * 0.14) % 1.4 - 0.2).toFloat() * w
                paint.color = Color.WHITE; paint.alpha = (46 * fuerza).toInt().coerceIn(0, 255)
                path.reset()
                path.moveTo(sx, h); path.lineTo(sx + w * 0.16f, 0f)
                path.lineTo(sx + w * 0.30f, 0f); path.lineTo(sx + w * 0.14f, h)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
        paint.alpha = 255
        // ~30 fps basta para partículas/ondas y gasta menos batería que
        // redibujar a cada vsync (60/90/120 Hz según el teléfono).
        if (playing && visibility == VISIBLE) postInvalidateDelayed(33)
    }
}
