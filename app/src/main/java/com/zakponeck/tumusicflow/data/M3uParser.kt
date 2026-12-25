package com.zakponeck.tumusicflow.data

/**
 * Parser M3U/M3U8 mínimo, escrito desde cero.
 * Soporta #EXTINF:-1,Nombre  seguido de la URL en la línea siguiente.
 */
object M3uParser {
    // Regex de atributos IPTV compiladas una vez: antes se compilaban 3 por
    // cada línea #EXTINF y una lista de miles de canales trababa al importar.
    private val reGroupTitle = Regex("(?<![-\\w])group-title\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)
    private val reTvgLogo = Regex("(?<![-\\w])tvg-logo\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)
    private val reTvgId = Regex("(?<![-\\w])tvg-id\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)

    /** Clave de duplicado: esquema/host sin mayúsculas, ruta y token exactos. */
    private fun claveUri(uri: String): String {
        val i = uri.indexOf("://"); if (i < 0) return uri
        val resto = uri.substring(i + 3); val corte = resto.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val host = if (corte < 0) resto else resto.substring(0, corte)
        val cola = if (corte < 0) "" else resto.substring(corte)
        return uri.substring(0, i).lowercase() + "://" + host.lowercase() + cola
    }

    /** Título tras la primera coma fuera de comillas: group-title="a, b" y
     *  group-title='a, b' no lo cortan (antes solo se respetaban las dobles). */
    private fun extinfTitle(line: String): String {
        var comilla: Char? = null
        for (i in line.indices) {
            val c = line[i]
            when {
                comilla == null && (c == '"' || c == '\'') -> comilla = c
                comilla == c -> comilla = null
                c == ',' && comilla == null -> return line.substring(i + 1).trim()
            }
        }
        return ""
    }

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

        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingTitle = extinfTitle(line).ifBlank { null }
                }
                line.startsWith("#") -> Unit // otros metadatos: ignorar
                else -> {
                    // Solo streams http(s): un .m3u importado no debe apuntar a archivos locales.
                    if (!(line.startsWith("http://", true) || line.startsWith("https://", true)) ||
                        line.length > 2000 || tracks.size >= 2000) { pendingTitle = null; continue }
                    val title = (pendingTitle ?: line.substringBefore('?').substringBefore('#')
                        .substringAfterLast('/').ifBlank { "Radio" }).take(200)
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
        return tracks.distinctBy { claveUri(it.uri) }
    }

    /**
     * IPTV del usuario: #EXTINF con group-title/tvg-logo y URL http(s)/rtsp.
     * La app no incluye ninguna fuente: solo reproduce la lista que el
     * usuario importa. Tope 5000 canales; nada se ejecuta ni se descarga.
     */
    fun parseIptv(text: String, lista: String): List<Track> {
        val out = mutableListOf<Track>()
        var title = ""; var group = ""; var logo = ""; var tvgId = ""
        fun attr(line: String, re: Regex): String =
            re.find(line)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }?.trim().orEmpty()
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            if (out.size >= 5000) break
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF", true) -> {
                    group = attr(line, reGroupTitle).take(80)
                    logo = attr(line, reTvgLogo).take(500)
                    tvgId = attr(line, reTvgId).take(120)
                    title = extinfTitle(line).take(200)
                }
                line.startsWith("#") || line.isEmpty() -> Unit
                else -> {
                    val ok = line.startsWith("http://", true) || line.startsWith("https://", true) ||
                        line.startsWith("rtsp://", true)
                    if (ok && line.length <= 4000) {
                        out += Track(
                            id = line, title = title.ifBlank {
                                line.substringBefore('?').substringBefore('#')
                                    .substringAfterLast('/').ifBlank { "Canal" }
                            },
                            artist = group, album = logo, genre = tvgId, uri = line,
                            isRadio = true, isVideo = true,
                            mimeType = if (line.contains(".m3u8", true)) "application/x-mpegURL" else "video/*",
                            folder = lista.take(80), fileName = line.substringAfterLast('/').substringBefore('?')
                        )
                    }
                    title = ""; group = ""; logo = ""; tvgId = ""
                }
            }
        }
        return out.distinctBy { claveUri(it.uri) }
    }

    /** Una entrada de lista importada: ruta/URL tal cual + título/duración si el archivo los trae. */
    data class Entry(val location: String, val title: String = "", val durationSec: Long = -1L)
    data class Imported(val name: String, val description: String, val entries: List<Entry>)

    /**
     * Listas de otros reproductores: M3U/M3U8 (con #PLAYLIST/#DESCRIPTION de
     * nuestro propio exportador), PLS (vía fromPls) y XSPF. A diferencia de
     * parse() (solo radio http), aquí se conservan rutas locales para poder
     * emparejarlas con la biblioteca del teléfono. Nada se ejecuta ni se
     * descarga: solo texto, con topes de tamaño.
     */
    fun parsePlaylists(textIn: String, fallbackName: String): List<Imported> {
        val text = textIn.removePrefix("\uFEFF").take(5_000_000)
        // iTunes Library XML, Rekordbox XML y Musicolet CSV/JSON (su M3U entra abajo).
        PlaylistImportExtra.parse(text, fallbackName)?.let { if (it.isNotEmpty()) return it }
        if (text.contains("<playlist", true) && text.contains("<trackList", true)) {
            return parseXspf(text, fallbackName)
        }
        val normalized = if (text.contains("[playlist]", true)) fromPls(text) else text
        val out = mutableListOf<Imported>()
        var name: String? = null
        var description = ""
        var entries = mutableListOf<Entry>()
        var pendingTitle = ""
        var pendingDuration = -1L
        var total = 0
        fun flush() {
            if (entries.isNotEmpty()) {
                out += Imported((name?.takeIf { it.isNotBlank() } ?: fallbackName).take(120),
                    description.take(500), entries.toList())
            }
            entries = mutableListOf(); description = ""; pendingTitle = ""; pendingDuration = -1L
        }
        for (raw in normalized.lineSequence()) {
            if (total >= 10000) break
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#PLAYLIST:", true) -> {
                    flush()
                    name = line.substringAfter(':').trim().take(120).ifBlank { null }
                }
                line.startsWith("#DESCRIPTION:", true) ->
                    description = line.substringAfter(':').trim().take(500)
                line.startsWith("#EXTINF", true) -> {
                    val resto = line.substringAfter(':', "")
                    pendingDuration = resto.substringBefore(',').trim().toDoubleOrNull()
                        ?.takeIf { it.isFinite() && it >= 0.0 }?.toLong()?.coerceAtMost(86_400L) ?: -1L
                    pendingTitle = extinfTitle(line).take(300)
                }
                line.startsWith("#") -> Unit
                line.length > 4000 -> { pendingTitle = ""; pendingDuration = -1L }
                else -> {
                    entries += Entry(line, pendingTitle, pendingDuration); total++
                    pendingTitle = ""; pendingDuration = -1L
                }
            }
        }
        flush()
        return out
    }

    private fun xmlUnescape(s0: String): String {
        val cdata = mutableListOf<String>()
        var s = Regex("<!\\[CDATA\\[(.*?)\\]\\]>", RegexOption.DOT_MATCHES_ALL).replace(s0) {
            cdata += it.groupValues[1]; "\u0000${cdata.lastIndex}\u0000"
        }
        s = Regex("&#(x[0-9a-fA-F]+|\\d+);").replace(s) { m ->
            val v = m.groupValues[1]
            val code = if (v.startsWith("x", true)) v.drop(1).toIntOrNull(16) else v.toIntOrNull()
            code?.takeIf { it in 1..0x10FFFF && it !in 0xD800..0xDFFF }
                ?.let { String(Character.toChars(it)) } ?: m.value
        }
        s = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&amp;", "&")
        cdata.forEachIndexed { i, v -> s = s.replace("\u0000$i\u0000", v.replace("&#38;", "&").replace("&amp;", "&")) }
        return s.trim()
    }

    /** XSPF mínimo sin parser XML del sistema: título de lista y location/title/creator/duration por pista. */
    private fun parseXspf(text: String, fallbackName: String): List<Imported> {
        fun tag(block: String, name: String): String =
            Regex("<$name(?:\\s[^>]*)?>(.*?)</$name>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(block)?.groupValues?.get(1)?.let { xmlUnescape(it) }.orEmpty()
        val antesDePistas = text.substringBefore("<trackList", text)
        val nombre = tag(antesDePistas, "title").ifBlank { fallbackName }.take(120)
        val entries = Regex("<track(?:\\s[^>]*)?>(.*?)</track>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(text).take(10000).mapNotNull { m ->
                val block = m.groupValues[1]
                val loc = tag(block, "location")
                if (loc.isBlank() || loc.length > 4000) return@mapNotNull null
                val titulo = tag(block, "title")
                val creador = tag(block, "creator")
                val durMs = tag(block, "duration").toLongOrNull() ?: -1L
                Entry(loc, listOf(creador, titulo).filter { it.isNotBlank() }.joinToString(" - ").take(300),
                    if (durMs > 0) durMs / 1000 else -1L)
            }.toList()
        return if (entries.isEmpty()) emptyList() else listOf(Imported(nombre, "", entries))
    }
}
