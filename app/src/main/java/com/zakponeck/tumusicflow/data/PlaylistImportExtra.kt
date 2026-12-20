package com.zakponeck.tumusicflow.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

/**
 * Importadores de listas de iTunes/Apple Music (Library XML), Rekordbox
 * (colección XML) y Musicolet (M3U ya soportado; aquí CSV/JSON exportados).
 * Solo texto local elegido por el usuario: nada se descarga ni se ejecuta.
 * Las rutas se conservan para emparejarlas con la biblioteca del teléfono.
 */
object PlaylistImportExtra {

    fun parse(textIn: String, fallbackName: String): List<M3uParser.Imported>? {
        val text = textIn.removePrefix("\uFEFF").take(5_000_000)
        val lower = text.lowercase()
        return when {
            lower.contains("<plist") && lower.contains("playlist") -> parseItunes(text, fallbackName)
            lower.contains("dj_playlists") || (lower.contains("<collection") && lower.contains("location=")) ->
                parseRekordbox(text, fallbackName)
            text.trimStart().startsWith("{") || text.trimStart().startsWith("[") ->
                parseJson(text, fallbackName)
            looksCsv(text) -> parseCsv(text, fallbackName)
            else -> null
        }
    }

    private fun unescape(s: String): String = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&").trim()

    private fun decodeLocation(raw: String): String {
        var s = unescape(raw).trim()
        if (s.startsWith("file://localhost", true)) s = s.removePrefix("file://localhost")
        else if (s.startsWith("file://", true)) s = s.removePrefix("file://")
        s = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
        return s.replace('\\', '/').take(4000)
    }

    private fun attr(block: String, name: String): String =
        Regex("""(?i)\b$name\s*=\s*"([^"]*)"""").find(block)?.groupValues?.get(1)?.let { unescape(it) }.orEmpty()

    // ---------- iTunes / Apple Music Library.xml ----------
    private fun parseItunes(text: String, fallbackName: String): List<M3uParser.Imported> {
        // Pistas: <key>123</key><dict>...<key>Name</key><string>..</string>...
        data class T(val name: String, val artist: String, val location: String, val durationSec: Long)
        val tracks = mutableMapOf<String, T>()
        val trackRe = Regex(
            """<key>(\d+)</key>\s*<dict>(.*?)</dict>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        fun field(block: String, key: String): String =
            Regex("""<key>${Regex.escape(key)}</key>\s*<(?:string|integer)>(.*?)</(?:string|integer)>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(block)?.groupValues?.get(1)?.let { unescape(it) }.orEmpty()
        trackRe.findAll(text).take(20000).forEach { m ->
            val block = m.groupValues[2]
            if (!block.contains("<key>Location</key>", true) && !block.contains("<key>Name</key>", true)) return@forEach
            val loc = decodeLocation(field(block, "Location"))
            val name = field(block, "Name")
            if (loc.isBlank() && name.isBlank()) return@forEach
            val durMs = field(block, "Total Time").toLongOrNull() ?: -1L
            tracks[m.groupValues[1]] = T(name, field(block, "Artist"), loc,
                if (durMs > 0) durMs / 1000 else -1L)
        }
        if (tracks.isEmpty()) return emptyList()
        val out = mutableListOf<M3uParser.Imported>()
        val playlistsAt = text.indexOf("<key>Playlists</key>", ignoreCase = true)
        if (playlistsAt >= 0) {
            val section = text.substring(playlistsAt)
            // Cada lista: dict con Name y Playlist Items (Track ID).
            val dictRe = Regex("""<dict>(.*?)</dict>\s*(?=<dict>|</array>)""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            // El regex anterior no anida bien; se corta por "<key>Name</key>" dentro de Playlists.
            val chunks = section.split(Regex("""(?=<key>Name</key>)""", RegexOption.IGNORE_CASE))
            for (chunk in chunks.drop(1).take(500)) {
                val name = field(chunk, "Name")
                if (name.isBlank()) continue
                if (chunk.contains("<key>Master</key>", true) && name.equals("Library", true)) continue
                val ids = Regex("""<key>Track ID</key>\s*<integer>(\d+)</integer>""", RegexOption.IGNORE_CASE)
                    .findAll(chunk).map { it.groupValues[1] }.take(10000).toList()
                if (ids.isEmpty()) continue
                val entries = ids.mapNotNull { id ->
                    tracks[id]?.let { t ->
                        M3uParser.Entry(t.location.ifBlank { t.name },
                            listOf(t.artist, t.name).filter { it.isNotBlank() }.joinToString(" - ").take(300),
                            t.durationSec)
                    }
                }
                if (entries.isNotEmpty()) out += M3uParser.Imported(name.take(120), "iTunes / Apple Music", entries)
            }
        }
        if (out.isEmpty()) {
            val entries = tracks.values.take(10000).map { t ->
                M3uParser.Entry(t.location.ifBlank { t.name },
                    listOf(t.artist, t.name).filter { it.isNotBlank() }.joinToString(" - ").take(300), t.durationSec)
            }
            out += M3uParser.Imported(fallbackName.take(120), "Biblioteca iTunes / Apple Music", entries)
        }
        return out
    }

    // ---------- Rekordbox colección XML ----------
    private fun parseRekordbox(text: String, fallbackName: String): List<M3uParser.Imported> {
        data class T(val name: String, val artist: String, val location: String, val durationSec: Long)
        val tracks = mutableMapOf<String, T>()
        Regex("""<TRACK\b([^>]*?)/?>""", RegexOption.IGNORE_CASE).findAll(text).take(30000).forEach { m ->
            val a = m.groupValues[1]
            val id = attr(a, "TrackID").ifBlank { attr(a, "ID") }
            val loc = decodeLocation(attr(a, "Location"))
            val name = attr(a, "Name")
            if (id.isBlank() || (loc.isBlank() && name.isBlank())) return@forEach
            tracks[id] = T(name, attr(a, "Artist"), loc, attr(a, "TotalTime").toLongOrNull() ?: -1L)
        }
        if (tracks.isEmpty()) return emptyList()
        val out = mutableListOf<M3uParser.Imported>()
        val playlistsAt = text.indexOf("<PLAYLISTS", ignoreCase = true)
        if (playlistsAt >= 0) {
            val section = text.substring(playlistsAt)
            // Nodos hoja: <NODE Name="X" Type="1" ...><TRACK Key="123"/>...</NODE>
            Regex("""<NODE\b([^>]*)>(.*?)</NODE>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .findAll(section).take(1000).forEach { m ->
                    val attrs = m.groupValues[1]; val body = m.groupValues[2]
                    if (attr(attrs, "Type") != "1") return@forEach
                    val name = attr(attrs, "Name").ifBlank { return@forEach }
                    val keys = Regex("""<TRACK\b[^>]*\bKey\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
                        .findAll(body).map { it.groupValues[1] }.take(10000).toList()
                    val entries = keys.mapNotNull { k ->
                        tracks[k]?.let { t ->
                            M3uParser.Entry(t.location.ifBlank { t.name },
                                listOf(t.artist, t.name).filter { it.isNotBlank() }.joinToString(" - ").take(300),
                                t.durationSec)
                        }
                    }
                    if (entries.isNotEmpty()) out += M3uParser.Imported(name.take(120), "Rekordbox", entries)
                }
        }
        if (out.isEmpty()) {
            val entries = tracks.values.take(10000).map { t ->
                M3uParser.Entry(t.location.ifBlank { t.name },
                    listOf(t.artist, t.name).filter { it.isNotBlank() }.joinToString(" - ").take(300), t.durationSec)
            }
            out += M3uParser.Imported(fallbackName.take(120), "Colección Rekordbox", entries)
        }
        return out
    }

    // ---------- Musicolet / genérico JSON ----------
    private fun parseJson(text: String, fallbackName: String): List<M3uParser.Imported>? {
        fun entryOf(o: JSONObject): M3uParser.Entry? {
            val loc = listOf("path", "location", "file", "uri", "url", "filePath", "data")
                .firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotBlank() } }.orEmpty()
            val title = listOf("title", "name", "song", "track")
                .firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotBlank() } }.orEmpty()
            val artist = o.optString("artist").ifBlank { o.optString("creator") }
            if (loc.isBlank() && title.isBlank()) return null
            val dur = when {
                o.optLong("durationSec", -1) > 0 -> o.optLong("durationSec")
                o.optLong("durationMs", -1) > 0 -> o.optLong("durationMs") / 1000
                o.optLong("duration", -1) > 10000 -> o.optLong("duration") / 1000
                o.optLong("duration", -1) > 0 -> o.optLong("duration")
                else -> -1L
            }
            return M3uParser.Entry(decodeLocation(loc.ifBlank { title }),
                listOf(artist, title).filter { it.isNotBlank() }.joinToString(" - ").take(300), dur)
        }
        fun entriesOf(arr: JSONArray): List<M3uParser.Entry> =
            (0 until minOf(arr.length(), 10000)).mapNotNull { i ->
                when (val v = arr.opt(i)) {
                    is JSONObject -> entryOf(v)
                    is String -> v.takeIf { it.isNotBlank() }?.let { M3uParser.Entry(decodeLocation(it)) }
                    else -> null
                }
            }
        return runCatching {
            val t = text.trim()
            if (t.startsWith("[")) {
                val entries = entriesOf(JSONArray(t))
                if (entries.isEmpty()) null
                else listOf(M3uParser.Imported(fallbackName.take(120), "Musicolet / JSON", entries))
            } else {
                val root = JSONObject(t)
                val out = mutableListOf<M3uParser.Imported>()
                val lists = root.optJSONArray("playlists") ?: root.optJSONArray("lists")
                if (lists != null) {
                    for (i in 0 until minOf(lists.length(), 500)) {
                        val o = lists.optJSONObject(i) ?: continue
                        val arr = o.optJSONArray("tracks") ?: o.optJSONArray("songs") ?: o.optJSONArray("items")
                            ?: continue
                        val entries = entriesOf(arr)
                        if (entries.isNotEmpty()) out += M3uParser.Imported(
                            o.optString("name").ifBlank { fallbackName }.take(120), "Musicolet / JSON", entries)
                    }
                }
                if (out.isEmpty()) {
                    val arr = root.optJSONArray("tracks") ?: root.optJSONArray("songs") ?: root.optJSONArray("items")
                    if (arr != null) {
                        val entries = entriesOf(arr)
                        if (entries.isNotEmpty()) out += M3uParser.Imported(
                            root.optString("name").ifBlank { fallbackName }.take(120), "Musicolet / JSON", entries)
                    }
                }
                out.ifEmpty { null }
            }
        }.getOrNull()
    }

    // ---------- Musicolet / genérico CSV ----------
    private fun looksCsv(text: String): Boolean {
        val first = text.lineSequence().firstOrNull { it.isNotBlank() }?.lowercase() ?: return false
        return (first.contains("title") || first.contains("name") || first.contains("song")) &&
            (first.contains("artist") || first.contains("path") || first.contains("file")) &&
            (first.contains(',') || first.contains(';') || first.contains('\t'))
    }

    private fun splitCsvLine(line: String, sep: Char): List<String> {
        val out = mutableListOf<String>(); val sb = StringBuilder(); var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == sep && !quoted -> { out += sb.toString().trim(); sb.clear() }
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString().trim()
        return out
    }

    private fun parseCsv(text: String, fallbackName: String): List<M3uParser.Imported>? {
        val lines = text.lineSequence().filter { it.isNotBlank() }.take(10001).toList()
        if (lines.size < 2) return null
        val sep = listOf(',', ';', '\t').maxByOrNull { s -> lines[0].count { it == s } } ?: ','
        val head = splitCsvLine(lines[0], sep).map { it.lowercase().trim('"') }
        fun col(vararg names: String) = head.indexOfFirst { it in names }
        val cTitle = col("title", "name", "song", "track", "titulo", "título")
        val cArtist = col("artist", "artista", "creator")
        val cPath = col("path", "file", "location", "uri", "url", "filepath", "ruta")
        val cDur = col("duration", "duracion", "duración", "length", "time")
        if (cTitle < 0 && cPath < 0) return null
        val entries = lines.drop(1).mapNotNull { line ->
            val cells = splitCsvLine(line, sep)
            fun cell(i: Int) = if (i in cells.indices) cells[i].trim('"') else ""
            val title = cell(cTitle); val path = cell(cPath)
            if (title.isBlank() && path.isBlank()) return@mapNotNull null
            val durRaw = cell(cDur)
            val dur = when {
                durRaw.contains(':') -> durRaw.split(':').mapNotNull { it.toLongOrNull() }
                    .fold(0L) { acc, v -> acc * 60 + v }.takeIf { it > 0 } ?: -1L
                else -> durRaw.toLongOrNull()?.let { if (it > 10000) it / 1000 else it } ?: -1L
            }
            M3uParser.Entry(decodeLocation(path.ifBlank { title }),
                listOf(cell(cArtist), title).filter { it.isNotBlank() }.joinToString(" - ").take(300), dur)
        }
        return if (entries.isEmpty()) null
        else listOf(M3uParser.Imported(fallbackName.take(120), "Musicolet / CSV", entries))
    }
}
