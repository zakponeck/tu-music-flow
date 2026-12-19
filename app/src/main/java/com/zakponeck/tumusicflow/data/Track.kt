package com.zakponeck.tumusicflow.data

/** Canción local o estación de radio, con datos para portada y ficha. */
data class Track(
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val uri: String,
    val isRadio: Boolean = false,
    val albumId: Long = 0L,
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val year: Int = 0,
    val trackNumber: Int = 0,
    val genre: String = "",
    val bitrate: Long = 0L,
    val folder: String = "",
    val isVideo: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val composer: String = ""
) {
    val isFlac: Boolean get() = mimeType.contains("flac", true) || uri.endsWith(".flac", true)
    val formatLabel: String get() = when {
        isRadio -> "Radio"
        isVideo && mimeType.isNotBlank() -> mimeType.substringAfter('/').uppercase().replace("X-MATROSKA", "MKV").replace("QUICKTIME", "MOV")
        isFlac -> "FLAC"
        mimeType.isNotBlank() -> mimeType.substringAfter('/').uppercase().replace("X-", "").replace("MPEG", "MP3").replace("MP4", "M4A")
        else -> "Audio"
    }
    val subtitle: String get() = when {
        isRadio -> "📻 Radio en vivo"
        isVideo -> listOf("🎬 Video", formatLabel,
            if (width > 0 && height > 0) "${width}x${height}" else "",
            folder).filter { it.isNotBlank() }.joinToString(" · ")
        artist.isNotBlank() && album.isNotBlank() -> "$artist · $album" + if (isFlac) " · FLAC" else ""
        artist.isNotBlank() -> artist + if (isFlac) " · FLAC" else ""
        else -> "Artista desconocido" + if (isFlac) " · FLAC" else ""
    }
    val artworkUri: String get() = if (!isRadio && albumId > 0)
        "content://media/external/audio/albumart/$albumId" else uri
}
