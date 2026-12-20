package com.zakponeck.tumusicflow.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import com.zakponeck.tumusicflow.R
import java.util.concurrent.Executors

/**
 * Portadas SOLO locales: elegida por el usuario, incrustada en el archivo,
 * del álbum, o imagen cover/folder/front junto a la canción. Nunca internet.
 * Caché en memoria + caché negativa para no reintentar fallos al hacer scroll.
 */
object ArtworkLoader {
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).coerceIn(8L * 1024 * 1024, 24L * 1024 * 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val misses = object : LruCache<String, Boolean>(512) {}
    private val folderCover = mutableMapOf<String, Uri?>()
    private val pool = Executors.newFixedThreadPool(3)
    private val waiters = mutableMapOf<String, MutableList<java.lang.ref.WeakReference<ImageView>>>()

    /** Borra solo portadas en memoria; no toca listas ni ajustes. */
    fun clearCache() {
        cache.evictAll(); misses.evictAll()
        synchronized(folderCover) { folderCover.clear() }
    }

    fun overrideFile(context: Context, track: Track): java.io.File {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(track.uri.toByteArray()).joinToString("") { "%02x".format(it) }
        return java.io.File(java.io.File(context.filesDir, "artwork").apply { mkdirs() }, "$hash.jpg")
    }

    fun clearFor(track: Track) {
        cache.snapshot().keys.filter { it.startsWith(track.uri + "@") }.forEach { cache.remove(it) }
        misses.snapshot().keys.filter { it.startsWith(track.uri + "@") }.forEach { misses.remove(it) }
    }

    fun load(context: Context, track: Track?, view: ImageView, sizePx: Int = 192) {
        if (track == null || track.isRadio || track.isCloud) {
            view.tag = null; view.setImageResource(R.drawable.ic_portada); return
        }
        // Clave por URI de pista: artworkUri puede venir vacío y compartir
        // clave entre canciones mostraba portada ajena o placeholder atorado.
        // Bucket de tamano: lista y reproductor comparten decodificacion cercana.
        val bucket = when { sizePx <= 160 -> 160; sizePx <= 320 -> 320; else -> 640 }
        val key = track.uri + "@" + bucket
        if (view.tag == key && cache.get(key) != null) return
        view.tag = key
        cache.get(key)?.let { view.setImageBitmap(it); return }
        view.setImageResource(R.drawable.ic_portada)
        if (misses.get(key) == true) return
        synchronized(waiters) {
            val existing = waiters[key]
            if (existing != null) {
                if (existing.none { it.get() === view }) existing += java.lang.ref.WeakReference(view)
                return
            }
            waiters[key] = mutableListOf(java.lang.ref.WeakReference(view))
        }
        val app = context.applicationContext
        pool.execute {
            val bmp = runCatching { decode(app, track, bucket) }.getOrNull()
            if (bmp != null) cache.put(key, bmp) else misses.put(key, true)
            val views = synchronized(waiters) { waiters.remove(key).orEmpty() }
            if (bmp != null) views.forEach { ref ->
                val v = ref.get() ?: return@forEach
                v.post { if (v.tag == key) v.setImageBitmap(bmp) }
            }
        }
    }

    private fun decodeSampled(open: () -> java.io.InputStream?, sizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx || bounds.outHeight / (sample * 2) >= sizePx) {
            sample *= 2
            if (sample > 64) break
        }
        return open()?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
                inSampleSize = sample
                if (sizePx <= 320) inPreferredConfig = Bitmap.Config.RGB_565
            })
        }
    }

    /** cover.jpg / folder.png / front / album en la misma carpeta (local). */
    private fun folderCoverUri(context: Context, track: Track): Uri? {
        val folder = track.folder.trim('/')
        if (folder.isBlank() || Build.VERSION.SDK_INT < 29) return null
        synchronized(folderCover) {
            if (folderCover.containsKey(folder)) return folderCover[folder]
        }
        val names = listOf(
            "cover.jpg", "cover.png", "cover.webp", "folder.jpg", "folder.png",
            "front.jpg", "front.png", "album.jpg", "album.png", "albumart.jpg"
        )
        val collection = MediaStore.Files.getContentUri("external")
        var found: Uri? = null
        runCatching {
            val placeholders = names.joinToString(",") { "?" }
            context.contentResolver.query(
                collection,
                arrayOf(
                    MediaStore.Files.FileColumns._ID,
                    MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.RELATIVE_PATH
                ),
                "LOWER(${MediaStore.Files.FileColumns.DISPLAY_NAME}) IN ($placeholders)",
                names.toTypedArray(), null
            )?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val pathCol = c.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
                while (c.moveToNext()) {
                    val path = if (pathCol >= 0) c.getString(pathCol).orEmpty().trim('/') else ""
                    if (path.equals(folder, ignoreCase = true)) {
                        found = Uri.withAppendedPath(collection, c.getLong(idCol).toString())
                        break
                    }
                }
            }
        }
        synchronized(folderCover) { folderCover[folder] = found }
        return found
    }

    private fun decode(context: Context, track: Track, sizePx: Int): Bitmap? {
        val override = overrideFile(context, track)
        if (override.exists()) {
            decodeSampled({ runCatching { override.inputStream() }.getOrNull() }, sizePx)?.let { return it }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            runCatching {
                context.contentResolver.loadThumbnail(Uri.parse(track.uri), Size(sizePx, sizePx), null)
            }.getOrNull()?.let { return it }
        }
        val artwork = track.artworkUri.takeIf { it.isNotBlank() }
        if (artwork != null) {
            decodeSampled({ runCatching { context.contentResolver.openInputStream(Uri.parse(artwork)) }.getOrNull() }, sizePx)
                ?.let { return it }
        }
        val folderUri = folderCoverUri(context, track) ?: return null
        return decodeSampled(
            { runCatching { context.contentResolver.openInputStream(folderUri) }.getOrNull() }, sizePx
        )
    }
}
