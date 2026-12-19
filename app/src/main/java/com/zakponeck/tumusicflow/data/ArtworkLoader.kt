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
    private val inFlight = mutableSetOf<String>()

    /** Borra solo portadas en memoria; no toca listas ni ajustes. */
    fun clearCache() { cache.evictAll() }

    fun load(context: Context, track: Track?, view: ImageView, sizePx: Int = 192) {
        view.setImageResource(R.drawable.ic_portada)
        if (track == null || track.isRadio) { view.tag = null; return }
        val key = track.artworkUri + "@" + sizePx
        view.tag = key
        cache.get(key)?.let { view.setImageBitmap(it); return }
        // Sin duplicar decodificaciones de la misma portada al pasar entre menús.
        synchronized(inFlight) { if (!inFlight.add(key)) return }
        val app = context.applicationContext
        pool.execute {
            try {
                val bmp = runCatching { decode(app, track, sizePx) }.getOrNull()
                if (bmp != null) {
                    cache.put(key, bmp)
                    view.post { if (view.tag == key) view.setImageBitmap(bmp) }
                }
            } finally {
                synchronized(inFlight) { inFlight.remove(key) }
            }
        }
    }

    private fun decode(context: Context, track: Track, sizePx: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 29) {
            runCatching {
                return context.contentResolver.loadThumbnail(Uri.parse(track.uri), Size(sizePx, sizePx), null)
            }
        }
        context.contentResolver.openInputStream(Uri.parse(track.artworkUri))?.use { input ->
            val bytes = input.readBytes()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample })
        }
        return null
    }
}
