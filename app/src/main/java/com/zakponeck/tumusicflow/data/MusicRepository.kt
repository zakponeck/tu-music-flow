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
            MediaStore.Audio.Media.BUCKET_DISPLAY_NAME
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
        context.contentResolver.query(collection, projection.toTypedArray(), selection, null, sort)?.use { c ->
            fun col(name: String) = c.getColumnIndex(name)
            val idCol = col(MediaStore.Audio.Media._ID)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                fun str(name: String): String { val i = col(name); return if (i >= 0) c.getString(i).orEmpty() else "" }
                fun lng(name: String): Long { val i = col(name); return if (i >= 0 && !c.isNull(i)) c.getLong(i) else 0L }
                fun int(name: String): Int { val i = col(name); return if (i >= 0 && !c.isNull(i)) c.getInt(i) else 0 }
                val artist = str(MediaStore.Audio.Media.ARTIST).takeUnless { it == "<unknown>" }.orEmpty()
                val album = str(MediaStore.Audio.Media.ALBUM).takeUnless { it == "<unknown>" }.orEmpty()
                result += Track(
                    id = id.toString(),
                    title = str(MediaStore.Audio.Media.TITLE).ifBlank { "Sin título" },
                    artist = artist, album = album,
                    durationMs = lng(MediaStore.Audio.Media.DURATION),
                    uri = ContentUris.withAppendedId(collection, id).toString(),
                    isRadio = false,
                    albumId = lng(MediaStore.Audio.Media.ALBUM_ID),
                    mimeType = str(MediaStore.Audio.Media.MIME_TYPE),
                    sizeBytes = lng(MediaStore.Audio.Media.SIZE),
                    year = int(MediaStore.Audio.Media.YEAR),
                    trackNumber = int(MediaStore.Audio.Media.TRACK),
                    genre = if (Build.VERSION.SDK_INT >= 30) str(MediaStore.Audio.Media.GENRE) else "",
                    bitrate = if (Build.VERSION.SDK_INT >= 30) lng(MediaStore.Audio.Media.BITRATE) else 0L,
                    folder = (if (Build.VERSION.SDK_INT >= 29) str(MediaStore.Audio.Media.RELATIVE_PATH) else "")
                        .trim().trim('/').ifBlank { str(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME) }
                )
            }
        }
        return result
    }

    fun loadBundledRadio(context: Context): List<Track> =
        context.assets.open("radios-puebla.m3u").bufferedReader().use { M3uParser.parse(it.readText()) }
}
