package com.zakponeck.tumusicflow.data

/** Canción local o estación de radio. Código propio, desde cero. */
data class Track(
    val id: String,              // MediaStore id o URL de radio
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val uri: String,             // content:// local o https:// stream
    val isRadio: Boolean = false
) {
    val subtitle: String
        get() = when {
            isRadio -> "📻 Radio en vivo"
            artist.isNotBlank() && album.isNotBlank() -> "$artist · $album"
            artist.isNotBlank() -> artist
            else -> "Artista desconocido"
        }
}
