package com.zakponeck.tumusicflow.data

/**
 * Parser M3U/M3U8 mínimo, escrito desde cero.
 * Soporta #EXTINF:-1,Nombre  seguido de la URL en la línea siguiente.
 */
object M3uParser {

    fun parse(text: String): List<Track> {
        val tracks = mutableListOf<Track>()
        var pendingTitle: String? = null

        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingTitle = line.substringAfter(',', "").trim()
                        .ifBlank { null }
                }
                line.startsWith("#") -> Unit // otros metadatos: ignorar
                else -> {
                    val title = pendingTitle ?: line.substringAfterLast('/').ifBlank { line }
                    tracks += Track(
                        id = line,
                        title = title,
                        artist = "Radio",
                        uri = line,
                        isRadio = true
                    )
                    pendingTitle = null
                }
            }
        }
        return tracks
    }
}
