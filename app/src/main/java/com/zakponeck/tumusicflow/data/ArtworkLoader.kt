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
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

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
    private val folderScanLock = Any()
    @Volatile private var folderCoverLoaded = false
    // Cola acotada: en scroll rápido no acumular cientos de decodificaciones
    // viejas. Si se llena, se descarta la tarea más antigua y se limpia su
    // espera para que esa fila pueda volver a pedirla al reaparecer.
    private val pool = ThreadPoolExecutor(
        3, 3, 30L, TimeUnit.SECONDS, ArrayBlockingQueue(48)
    ) { runnable, executor ->
        val oldest = executor.queue.poll()
        if (oldest is ArtworkTask) synchronized(waiters) { waiters.remove(oldest.key) }
        if (!executor.isShutdown) executor.execute(runnable)
    }.apply { allowCoreThreadTimeOut(true) }
    private class ArtworkTask(val key: String, private val block: () -> Unit) : Runnable {
        override fun run() = block()
    }
    private val waiters = mutableMapOf<String, MutableList<java.lang.ref.WeakReference<ImageView>>>()

    // Cache secundaria por album: 5k canciones de pocos albumes no
    // decodifican el mismo bitmap cientos de veces al hacer scroll.
    private val albumCache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16).coerceIn(4L * 1024 * 1024, 12L * 1024 * 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Solo negativas y carpetas: portada nueva se ve sin reiniciar. */
    fun clearMisses() {
        misses.evictAll()
        synchronized(folderCover) { folderCover.clear(); folderCoverLoaded = false }
    }

    /**
     * Presion de memoria del sistema: nivel moderado suelta la mitad de la
     * cache (las menos usadas), nivel critico la vacia. Sin esto, en
     * telefonos/TV con poca RAM Android mata el proceso y corta la musica.
     */
    fun trim(level: Int) {
        // Ojo: los niveles no son una escala unica (RUNNING_* 5-15,
        // UI_HIDDEN 20, BACKGROUND/MODERATE/COMPLETE 40/60/80).
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ->
                clearCache()
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> {
                cache.trimToSize(cache.maxSize() / 2)
                albumCache.trimToSize(albumCache.maxSize() / 2)
                misses.trimToSize(misses.maxSize() / 2)
            }
        }
    }

    /** Borra solo portadas en memoria; no toca listas ni ajustes. */
    fun clearCache() {
        cache.evictAll(); albumCache.evictAll(); misses.evictAll()
        synchronized(folderCover) { folderCover.clear(); folderCoverLoaded = false }
    }

    fun overrideFile(context: Context, track: Track): java.io.File {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(track.uri.toByteArray()).joinToString("") { "%02x".format(it) }
        return java.io.File(java.io.File(context.filesDir, "artwork").apply { mkdirs() }, "$hash.jpg")
    }

    fun clearFor(track: Track) {
        cache.snapshot().keys.filter { it.startsWith(track.uri + "@") }.forEach { cache.remove(it) }
        misses.snapshot().keys.filter { it.startsWith(track.uri + "@") }.forEach { misses.remove(it) }
        if (track.albumId > 0) albumCache.snapshot().keys
            .filter { it.startsWith(track.albumId.toString() + "@") }.forEach { albumCache.remove(it) }
        synchronized(waiters) { waiters.keys.filter { it.startsWith(track.uri + "@") }.forEach { waiters.remove(it) } }
    }

    fun load(context: Context, track: Track?, view: ImageView, sizePx: Int = 192) {
        if (track == null || track.isRadio || track.isCloud) {
            view.tag = null; view.setImageResource(R.drawable.ic_portada); return
        }
        // Podcast/stream sin portada elegida por el usuario: no intentar
        // abrir la URL del audio como imagen ni escanear carpetas.
        if (track.isStreamHttp && !overrideFile(context, track).exists()) {
            view.tag = null; view.setImageResource(R.drawable.ic_portada); return
        }
        // Clave por URI de pista: artworkUri puede venir vacío y compartir
        // clave entre canciones mostraba portada ajena o placeholder atorado.
        // Bucket de tamano: lista y reproductor comparten decodificacion cercana.
        val bucket = when { sizePx <= 160 -> 160; sizePx <= 320 -> 320; else -> 640 }
        val key = track.uri + "@" + bucket
        if (view.tag == key && (cache.get(key) != null || misses.get(key) == true)) return
        val mismaVista = view.tag == key
        view.tag = key
        cache.get(key)?.let { view.setImageBitmap(it); return }
        if (misses.get(key) == true) {
            if (!mismaVista) view.setImageResource(R.drawable.ic_portada)
            return
        }
        if (!mismaVista) view.setImageResource(R.drawable.ic_portada)
        synchronized(waiters) {
            val existing = waiters[key]
            if (existing != null) {
                if (existing.none { it.get() === view }) existing += java.lang.ref.WeakReference(view)
                return
            }
            waiters[key] = mutableListOf(java.lang.ref.WeakReference(view))
        }
        val app = context.applicationContext
        pool.execute(ArtworkTask(key) {
            // Scroll rapido: si ya nadie espera esta portada, no decodificar.
            val sigueEsperando = synchronized(waiters) {
                waiters[key]?.any { it.get()?.tag == key } == true
            }
            if (!sigueEsperando) {
                synchronized(waiters) { waiters.remove(key) }
                return@ArtworkTask
            }
            val albumKey = if (track.albumId > 0) track.albumId.toString() + "@" + bucket else null
            // Con carátula personalizada no manda la del álbum cacheada.
            val bmp = (if (overrideFile(app, track).exists()) null else albumKey?.let { albumCache.get(it) })
                ?: runCatching { decode(app, track, bucket) }.getOrNull()?.also { decoded ->
                    // No poblar album con portada personalizada de una pista.
                    if (albumKey != null && !overrideFile(app, track).exists())
                        albumCache.put(albumKey, decoded)
                }
            if (bmp != null) cache.put(key, bmp) else misses.put(key, true)
            val views = synchronized(waiters) { waiters.remove(key).orEmpty() }
            if (bmp != null) views.forEach { ref ->
                val v = ref.get() ?: return@forEach
                v.post { if (v.tag == key) v.setImageBitmap(bmp) }
            }
        })
    }

    private fun decodeSampled(open: () -> java.io.InputStream?, sizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        // Antes el OR aplastaba portadas anchas/altas: una de 4000x200 para
        // 160 px quedaba en 250x12, franja borrosa. Ahora se reduce mientras
        // el lado mayor siga grande sin dejar el menor por debajo de size/4.
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx &&
            minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx / 4) {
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

    /**
     * cover.jpg / folder.png / front / album en la misma carpeta (local).
     * Una sola consulta a MediaStore construye el mapa carpeta->portada;
     * antes cada carpeta nueva re-escaneaba todas las portadas del teléfono.
     */
    private fun folderCoverUri(context: Context, track: Track): Uri? {
        val folder = track.folder.trim('/')
        if (folder.isBlank() || Build.VERSION.SDK_INT < 29) return null
        // Un solo escaneo aunque varias portadas lo pidan a la vez al hacer
        // scroll: antes cada hilo re-escaneaba MediaStore por su cuenta.
        // Candado de escaneo separado: limpiar caché desde la UI no espera
        // a que termine la consulta a MediaStore.
        synchronized(folderScanLock) {
            synchronized(folderCover) {
                if (folderCoverLoaded) return folderCover[folder.lowercase()]
            }
            return escanearPortadasCarpeta(context, folder)
        }
    }

    /** Debe llamarse con folderScanLock tomado (un solo escaneo a la vez). */
    private fun escanearPortadasCarpeta(context: Context, folder: String): Uri? {
        val names = listOf(
            "cover.jpg", "cover.png", "cover.webp", "folder.jpg", "folder.png",
            "front.jpg", "front.png", "album.jpg", "album.png", "albumart.jpg"
        )
        val collection = MediaStore.Files.getContentUri("external")
        val found = mutableMapOf<String, Uri>()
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
                    if (path.isNotBlank()) found.putIfAbsent(
                        path.lowercase(),
                        Uri.withAppendedPath(collection, c.getLong(idCol).toString()))
                }
            }
        }
        synchronized(folderCover) {
            folderCover.clear(); folderCover.putAll(found); folderCoverLoaded = true
            return folderCover[folder.lowercase()]
        }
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
