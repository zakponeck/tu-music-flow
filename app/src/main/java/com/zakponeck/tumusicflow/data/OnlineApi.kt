package com.zakponeck.tumusicflow.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Consultas a internet que solo se hacen cuando el usuario toca un botón explícito:
 * letras (LRCLIB), datos y carátulas (MusicBrainz / Cover Art Archive) y traducción (MyMemory).
 * No se envía nada más que artista, título, álbum y duración de la canción elegida.
 */
object OnlineApi {
    private const val UA = "TuMusicFlow/1.16 (https://github.com/zakponeck/tu-music-flow)"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = 15000
        c.setRequestProperty("User-Agent", UA); c.setRequestProperty("Accept", "application/json,image/*")
        c.instanceFollowRedirects = true
        try { if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null } finally { c.disconnect() }
    }.getOrNull()

    private fun getText(url: String) = get(url)?.toString(Charsets.UTF_8)

    /** Letra sincronizada (si hay) o simple. */
    fun lrclib(artist: String, title: String, album: String, durationSec: Int): String? {
        fun pick(o: JSONObject): String? =
            o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                ?: o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        val exact = "https://lrclib.net/api/get?artist_name=${enc(artist)}&track_name=${enc(title)}" +
            (if (album.isNotBlank()) "&album_name=${enc(album)}" else "") +
            (if (durationSec > 0) "&duration=$durationSec" else "")
        getText(exact)?.let { runCatching { pick(JSONObject(it)) }.getOrNull()?.let { l -> return l } }
        val q = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        val arr = getText("https://lrclib.net/api/search?q=${enc(q)}")?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return null
        for (i in 0 until minOf(arr.length(), 5)) pick(arr.getJSONObject(i))?.let { return it }
        return null
    }

    data class Mb(val title: String, val artist: String, val album: String, val year: Int, val releaseId: String)

    fun musicBrainz(title: String, artist: String): List<Mb> {
        val q = buildString {
            append("recording:\"").append(title.replace("\"", "")).append("\"")
            if (artist.isNotBlank()) append(" AND artist:\"").append(artist.replace("\"", "")).append("\"")
        }
        val txt = getText("https://musicbrainz.org/ws/2/recording/?query=${enc(q)}&fmt=json&limit=6") ?: return emptyList()
        return runCatching {
            val recs = JSONObject(txt).optJSONArray("recordings") ?: return emptyList()
            (0 until recs.length()).mapNotNull { i ->
                val r = recs.getJSONObject(i)
                val ac = r.optJSONArray("artist-credit")?.optJSONObject(0)?.optString("name").orEmpty()
                val rel = r.optJSONArray("releases")?.optJSONObject(0)
                Mb(r.optString("title"), ac, rel?.optString("title").orEmpty(),
                    rel?.optString("date").orEmpty().take(4).toIntOrNull() ?: 0, rel?.optString("id").orEmpty())
            }.filter { it.title.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun cover(releaseId: String): ByteArray? =
        if (releaseId.isBlank()) null else get("https://coverartarchive.org/release/$releaseId/front-500")

    /** Traduce líneas con MyMemory (límite ~500 caracteres por consulta). Devuelve null si falla todo. */
    fun translate(lines: List<String>, target: String): List<String>? {
        val out = MutableList(lines.size) { "" }
        var okAny = false
        var i = 0
        while (i < lines.size) {
            val idx = mutableListOf<Int>(); var len = 0
            while (i < lines.size && (idx.isEmpty() || len + lines[i].length + 1 <= 420)) { idx += i; len += lines[i].length + 1; i++ }
            val joined = idx.joinToString("\n") { lines[it].replace("\n", " ") }
            val res = getText("https://api.mymemory.translated.net/get?q=${enc(joined)}&langpair=${enc("Autodetect|$target")}")
                ?.let { runCatching { JSONObject(it).getJSONObject("responseData").getString("translatedText") }.getOrNull() }
            val parts = res?.split("\n")
            if (parts != null && parts.size == idx.size) { idx.forEachIndexed { k, li -> out[li] = parts[k].trim() }; okAny = true }
        }
        return if (okAny) out else null
    }
}
