package com.zakponeck.tumusicflow.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import com.zakponeck.tumusicflow.R
import java.util.concurrent.Executors

/** Portadas locales con caché en memoria. Sin librerías de imágenes. */
object ArtworkLoader {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val pool = Executors.newFixedThreadPool(3)
    private val waiters = mutableMapOf<String, MutableList<ImageView>>()

    /** Borra solo portadas en memoria; no toca listas ni ajustes. */
    fun clearCache() { cache.evictAll() }

    fun load(context: Context, track: Track?, view: ImageView, sizePx: Int = 192, onBitmap: ((Bitmap?) -> Unit)? = null) {
        view.setImageResource(R.drawable.ic_portada)
        if (track == null || track.isRadio) { view.tag = null; onBitmap?.invoke(null); return }
        // Clave por URI de pista: artworkUri puede venir vacío y compartir
        // clave entre canciones mostraba portada ajena o placeholder atorado.
        val key = track.uri + "@" + sizePx
        view.tag = key
        cache.get(key)?.let { view.setImageBitmap(it); onBitmap?.invoke(it); return }
        synchronized(waiters) {
            val existing = waiters[key]
            if (existing != null) {
                if (view !in existing) existing += view
                if (onBitmap != null) pool.execute { /* el color se calcula al llegar la portada */ }
                return
            }
            waiters[key] = mutableListOf(view)
        }
        val app = context.applicationContext
        pool.execute {
            val bmp = runCatching { decode(app, track, sizePx) }.getOrNull()
            if (bmp != null) cache.put(key, bmp)
            val views = synchronized(waiters) { waiters.remove(key).orEmpty() }
            if (bmp != null) views.forEach { v ->
                v.post { if (v.tag == key) { v.setImageBitmap(bmp); onBitmap?.invoke(bmp) } }
            }
        }
    }

    /** Color dominante vivo de una portada (promedio ponderado por saturación en 12x12). */
    fun dominantColor(bmp: Bitmap): Int {
        val small = Bitmap.createScaledBitmap(bmp, 12, 12, true)
        var r = 0.0; var g = 0.0; var b = 0.0; var w = 0.0
        val hsv = FloatArray(3)
        for (y in 0 until 12) for (x in 0 until 12) {
            val c = small.getPixel(x, y)
            android.graphics.Color.colorToHSV(c, hsv)
            val wt = 0.05 + hsv[1] * hsv[2]
            r += android.graphics.Color.red(c) * wt; g += android.graphics.Color.green(c) * wt
            b += android.graphics.Color.blue(c) * wt; w += wt
        }
        if (small !== bmp) small.recycle()
        return android.graphics.Color.rgb((r / w).toInt(), (g / w).toInt(), (b / w).toInt())
    }

    private fun decode(context: Context, track: Track, sizePx: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 29) {
            runCatching {
                return context.contentResolver.loadThumbnail(Uri.parse(track.uri), Size(sizePx, sizePx), null)
            }
        }
        val artwork = track.artworkUri.takeIf { it.isNotBlank() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(Uri.parse(artwork))?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
        var sample = 1
        // Reducir si CUALQUIER dimensión supera el destino: una panorámica
        // enorme no debe decodificarse casi completa en memoria.
        while (bounds.outWidth / (sample * 2) >= sizePx || bounds.outHeight / (sample * 2) >= sizePx) {
            sample *= 2
            if (sample > 64) break
        }
        return context.contentResolver.openInputStream(Uri.parse(artwork))?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}
