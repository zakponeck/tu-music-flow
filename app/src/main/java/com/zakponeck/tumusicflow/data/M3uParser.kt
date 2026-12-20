package com.zakponeck.tumusicflow.data

/**
 * Parser M3U/M3U8 mínimo, escrito desde cero.
 * Soporta #EXTINF:-1,Nombre  seguido de la URL en la línea siguiente.
 */
object M3uParser {

    /** Convierte una lista .pls ([playlist] File1=… Title1=…) a texto M3U para reutilizar el mismo importador. */
    fun fromPls(text: String): String {
        val files = sortedMapOf<Int, String>(); val titles = mutableMapOf<Int, String>()
        for (raw in text.lineSequence()) {
            val l = raw.trim(); val eq = l.indexOf('=')
            if (eq <= 0) continue
            val k = l.substring(0, eq).trim().lowercase(); val v = l.substring(eq + 1).trim()
            when {
                k.startsWith("file") -> k.removePrefix("file").toIntOrNull()?.let { files[it] = v }
                k.startsWith("title") -> k.removePrefix("title").toIntOrNull()?.let { titles[it] = v }
            }
        }
        return buildString {
            append("#EXTM3U\n")
            // Sin saltos de linea en titulo/URL: un .pls no debe inyectar entradas M3U extra.
            files.forEach { (i, f) ->
                val titulo = (titles[i] ?: f.substringAfterLast('/')).replace('\n', ' ').replace('\r', ' ')
                val url = f.filterNot { it == '\n' || it == '\r' }
                if (url.isNotBlank()) append("#EXTINF:-1,").append(titulo).append('\n').append(url).append('\n')
            }
        }
    }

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
                    // Solo streams http(s): un .m3u importado no debe apuntar a archivos locales.
                    if (!(line.startsWith("http://", true) || line.startsWith("https://", true)) ||
                        line.length > 2000 || tracks.size >= 2000) { pendingTitle = null; continue }
                    val title = (pendingTitle ?: line.substringAfterLast('/').ifBlank { line }).take(200)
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
