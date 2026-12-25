package com.zakponeck.tumusicflow.data

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore

/** Lee la biblioteca local con MediaStore, incluidos FLAC aunque no estén marcados IS_MUSIC. */
object MusicRepository {

    fun loadLocalMusic(context: Context): List<Track> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = mutableListOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE, MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.YEAR, MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.BUCKET_DISPLAY_NAME, MediaStore.Audio.Media.COMPOSER,
            MediaStore.Audio.Media.DISPLAY_NAME
        )
        if (Build.VERSION.SDK_INT >= 29) projection += MediaStore.Audio.Media.RELATIVE_PATH
        if (Build.VERSION.SDK_INT >= 30) {
            projection += MediaStore.Audio.Media.GENRE
            projection += MediaStore.Audio.Media.BITRATE
        }
        val selection = "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR " +
            "${MediaStore.Audio.Media.MIME_TYPE} IN ('audio/flac','audio/x-flac'))"
        val sort = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        val result = mutableListOf<Track>()
        // Indices de columna una sola vez: antes getColumnIndex por campo y fila
        // frenaba bibliotecas grandes (miles de canciones).
        val seenUris = HashSet<String>()
        runCatching {
            context.contentResolver.query(collection, projection.toTypedArray(), selection, null, sort)?.use { c ->
                fun col(name: String) = c.getColumnIndex(name)
                val idCol = col(MediaStore.Audio.Media._ID)
                val titleCol = col(MediaStore.Audio.Media.TITLE)
                val artistCol = col(MediaStore.Audio.Media.ARTIST)
                val albumCol = col(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = col(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = col(MediaStore.Audio.Media.DURATION)
                val mimeCol = col(MediaStore.Audio.Media.MIME_TYPE)
                val sizeCol = col(MediaStore.Audio.Media.SIZE)
                val yearCol = col(MediaStore.Audio.Media.YEAR)
                val trackCol = col(MediaStore.Audio.Media.TRACK)
                val bucketCol = col(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
                val composerCol = col(MediaStore.Audio.Media.COMPOSER)
                val nameCol = col(MediaStore.Audio.Media.DISPLAY_NAME)
                val pathCol = if (Build.VERSION.SDK_INT >= 29) col(MediaStore.Audio.Media.RELATIVE_PATH) else -1
                val genreCol = if (Build.VERSION.SDK_INT >= 30) col(MediaStore.Audio.Media.GENRE) else -1
                val bitrateCol = if (Build.VERSION.SDK_INT >= 30) col(MediaStore.Audio.Media.BITRATE) else -1
                fun str(i: Int): String = if (i >= 0) c.getString(i).orEmpty() else ""
                fun lng(i: Int): Long = if (i >= 0 && !c.isNull(i)) c.getLong(i) else 0L
                fun int(i: Int): Int = if (i >= 0 && !c.isNull(i)) c.getInt(i) else 0
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id).toString()
                    if (!seenUris.add(uri)) continue
                    val artist = str(artistCol).takeUnless { it == "<unknown>" }.orEmpty()
                    val album = str(albumCol).takeUnless { it == "<unknown>" }.orEmpty()
                    result += Track(
                        id = id.toString(),
                        title = str(titleCol).ifBlank { "Sin título" },
                        artist = artist, album = album,
                        durationMs = lng(durationCol),
                        uri = uri,
                        isRadio = false,
                        albumId = lng(albumIdCol),
                        mimeType = str(mimeCol),
                        sizeBytes = lng(sizeCol),
                        year = int(yearCol),
                        trackNumber = int(trackCol),
                        genre = str(genreCol),
                        bitrate = lng(bitrateCol),
                        folder = str(pathCol).trim().trim('/').ifBlank { str(bucketCol) },
                        composer = str(composerCol).takeUnless { it == "<unknown>" }.orEmpty(),
                        fileName = str(nameCol)
                    )
                }
            }
        }
        return result
    }

    /** Videos locales del teléfono (MP4/MKV/WebM/MOV según códecs del equipo). */
    fun loadLocalVideos(context: Context): List<Track> {
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = mutableListOf(
            MediaStore.Video.Media._ID, MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DURATION, MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.SIZE, MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT
        )
        if (Build.VERSION.SDK_INT >= 29) projection += MediaStore.Video.Media.RELATIVE_PATH
        val result = mutableListOf<Track>()
        runCatching {
            context.contentResolver.query(
                collection, projection.toTypedArray(), null, null,
                "${MediaStore.Video.Media.TITLE} COLLATE NOCASE ASC"
            )?.use { c ->
                // Indices una sola vez, no por campo y fila.
                val cols = projection.associateWith { c.getColumnIndex(it) }
                fun str(name: String): String { val i = cols[name] ?: -1; return if (i >= 0) c.getString(i).orEmpty() else "" }
                fun lng(name: String): Long { val i = cols[name] ?: -1; return if (i >= 0 && !c.isNull(i)) c.getLong(i) else 0L }
                fun int(name: String): Int { val i = cols[name] ?: -1; return if (i >= 0 && !c.isNull(i)) c.getInt(i) else 0 }
                while (c.moveToNext()) {
                    val id = lng(MediaStore.Video.Media._ID)
                    result += Track(
                        id = "video-$id",
                        title = str(MediaStore.Video.Media.TITLE).ifBlank { "Video sin título" },
                        durationMs = lng(MediaStore.Video.Media.DURATION),
                        uri = ContentUris.withAppendedId(collection, id).toString(),
                        mimeType = str(MediaStore.Video.Media.MIME_TYPE),
                        sizeBytes = lng(MediaStore.Video.Media.SIZE),
                        folder = (if (Build.VERSION.SDK_INT >= 29) str(MediaStore.Video.Media.RELATIVE_PATH) else "")
                            .trim().trim('/').ifBlank { str(MediaStore.Video.Media.BUCKET_DISPLAY_NAME) },
                        isVideo = true,
                        fileName = str(MediaStore.Video.Media.DISPLAY_NAME),
                        width = int(MediaStore.Video.Media.WIDTH),
                        height = int(MediaStore.Video.Media.HEIGHT)
                    )
                }
            }
        }
        // AVI/WMV/MKV a veces no se indexan como video: buscarlos en Archivos.
        runCatching {
            val files = MediaStore.Files.getContentUri("external")
            val proj = mutableListOf(
                MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.MIME_TYPE, MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DURATION
            )
            if (Build.VERSION.SDK_INT >= 29) proj += MediaStore.Files.FileColumns.RELATIVE_PATH
            val exts = listOf("avi","wmv","mkv","webm","mov","m4v","flv","ogv","ts","m2ts")
            val sel = exts.joinToString(" OR ") { "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?" }
            val args = exts.map { "%.$it" }.toTypedArray()
            // Mismo nombre en otra carpeta es otro video: clave con tamaño y carpeta.
            val known = result.map {
                it.fileName.lowercase() + "|" + it.sizeBytes + "|" + it.folder.lowercase()
            }.toMutableSet()
            context.contentResolver.query(files, proj.toTypedArray(), sel, args, null)?.use { c ->
                val cols = proj.associateWith { c.getColumnIndex(it) }
                fun str(name: String): String { val i = cols[name] ?: -1; return if (i >= 0) c.getString(i).orEmpty() else "" }
                fun lng(name: String): Long { val i = cols[name] ?: -1; return if (i >= 0 && !c.isNull(i)) c.getLong(i) else 0L }
                while (c.moveToNext()) {
                    val name = str(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val carpeta = if (Build.VERSION.SDK_INT >= 29)
                        str(MediaStore.Files.FileColumns.RELATIVE_PATH).trim().trim('/') else ""
                    val clave = name.lowercase() + "|" +
                        lng(MediaStore.Files.FileColumns.SIZE) + "|" + carpeta.lowercase()
                    if (name.isBlank() || !known.add(clave)) continue
                    val id = lng(MediaStore.Files.FileColumns._ID)
                    result += Track(
                        id = "video-file-$id",
                        title = name.substringBeforeLast('.').ifBlank { name },
                        durationMs = lng(MediaStore.Files.FileColumns.DURATION),
                        uri = ContentUris.withAppendedId(files, id).toString(),
                        mimeType = str(MediaStore.Files.FileColumns.MIME_TYPE),
                        sizeBytes = lng(MediaStore.Files.FileColumns.SIZE),
                        folder = carpeta,
                        isVideo = true, fileName = name
                    )
                }
            }
        }
        return result.sortedBy { it.title.lowercase() }
    }

    /** Subtítulo .srt/.vtt junto al video (mismo nombre) en MediaStore Archivos. */
    fun findSidecarSubtitle(context: Context, track: Track): Pair<String, String>? {
        val base = track.fileName.substringBeforeLast('.').ifBlank { track.title }
        if (base.isBlank()) return null
        return runCatching {
            val files = MediaStore.Files.getContentUri("external")
            val proj = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sel = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
                "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("$base%.srt", "$base%.vtt")
            context.contentResolver.query(files, proj, sel, args, null)?.use { c ->
                var best: Pair<String, String>? = null
                while (c.moveToNext()) {
                    val name = c.getString(1).orEmpty()
                    val id = c.getLong(0)
                    val mime = if (name.endsWith(".vtt", true)) "text/vtt" else "application/x-subrip"
                    val uri = ContentUris.withAppendedId(files, id).toString()
                    // Preferir el nombre exacto pelicula.srt sobre pelicula.es.srt
                    if (name.equals("$base.srt", true) || name.equals("$base.vtt", true)) return@use uri to mime
                    if (best == null) best = uri to mime
                }
                best
            }
        }.getOrNull()
    }

    fun loadBundledRadio(context: Context): List<Track> =
        context.assets.open("radios-puebla.m3u").bufferedReader().use { M3uParser.parse(it.readText()) }
}
