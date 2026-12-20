package com.zakponeck.tumusicflow.data

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Datos y carátulas (MusicBrainz / Cover Art Archive), solo cuando el usuario
 * toca "Buscar datos y carátula en internet". Se envía únicamente título y
 * artista de la canción elegida. Las letras NO se buscan en internet:
 * siguen siendo solo offline/manuales (.lrc local).
 */
object OnlineApi {
    private const val UA = "TuMusicFlow/1.16 (https://github.com/zakponeck/tu-music-flow)"
    private const val MAX_JSON = 2 * 1024 * 1024
    private const val MAX_COVER = 8 * 1024 * 1024

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String, maxBytes: Int): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = 15000
        c.setRequestProperty("User-Agent", UA); c.setRequestProperty("Accept", "application/json,image/*")
        c.instanceFollowRedirects = true
        try {
            if (c.responseCode != 200) return@runCatching null
            if (c.contentLengthLong > maxBytes) return@runCatching null
            c.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > maxBytes) return@runCatching null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } finally { c.disconnect() }
    }.getOrNull()

    data class Mb(val title: String, val artist: String, val album: String, val year: Int, val releaseId: String)

    fun musicBrainz(title: String, artist: String): List<Mb> {
        // Sin comillas ni operadores Lucene del título/artista: la consulta la arma la app.
        fun limpio(s: String) = s.replace(Regex("[\"\\\\+\\-!(){}\\[\\]^~*?:|/]"), " ").trim()
        val t = limpio(title); val a = limpio(artist)
        if (t.isBlank()) return emptyList()
        val q = buildString {
            append("recording:\"").append(t).append("\"")
            if (a.isNotBlank()) append(" AND artist:\"").append(a).append("\"")
        }
        val txt = get("https://musicbrainz.org/ws/2/recording/?query=${enc(q)}&fmt=json&limit=6", MAX_JSON)
            ?.toString(Charsets.UTF_8) ?: return emptyList()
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

    fun cover(releaseId: String): ByteArray? {
        if (!releaseId.matches(Regex("[0-9a-fA-F-]{36}"))) return null
        val bytes = get("https://coverartarchive.org/release/$releaseId/front-500", MAX_COVER) ?: return null
        // Solo imágenes de verdad (JPEG/PNG/WebP), no cualquier respuesta.
        val esImagen = bytes.size > 12 && (
            (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) ||
            (bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()) ||
            (bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
                bytes.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WEBP"))
        return if (esImagen) bytes else null
    }
}
