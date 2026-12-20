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

    fun overrideFile(context: Context, track: Track): java.io.File {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(track.uri.toByteArray()).joinToString("") { "%02x".format(it) }
        return java.io.File(java.io.File(context.filesDir, "artwork").apply { mkdirs() }, "$hash.jpg")
    }

    fun clearFor(track: Track) {
        cache.snapshot().keys.filter { it.startsWith(track.uri + "@") }.forEach { cache.remove(it) }
    }

    fun load(context: Context, track: Track?, view: ImageView, sizePx: Int = 192) {
        view.setImageResource(R.drawable.ic_portada)
        if (track == null || track.isRadio || track.isCloud) { view.tag = null; return }
        // Clave por URI de pista: artworkUri puede venir vacío y compartir
        // clave entre canciones mostraba portada ajena o placeholder atorado.
        val key = track.uri + "@" + sizePx
        view.tag = key
        cache.get(key)?.let { view.setImageBitmap(it); return }
        synchronized(waiters) {
            val existing = waiters[key]
            if (existing != null) {
                if (view !in existing) existing += view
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
                v.post { if (v.tag == key) v.setImageBitmap(bmp) }
            }
        }
    }

    private fun decode(context: Context, track: Track, sizePx: Int): Bitmap? {
        val override = overrideFile(context, track)
        if (override.exists()) {
            runCatching { BitmapFactory.decodeFile(override.absolutePath) }.getOrNull()?.let { return it }
        }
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
