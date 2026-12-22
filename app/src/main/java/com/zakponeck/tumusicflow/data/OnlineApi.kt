package com.zakponeck.tumusicflow.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Datos opcionales solo por toque explícito: MusicBrainz/Cover Art, letras
 * comunitarias LRCLIB (desactivadas por defecto en la app y guardadas offline
 * tras elegirlas) y reconocimiento AudD de una muestra grabada por el usuario.
 * Nunca se busca letra automáticamente ni se pide metadata de Spotify.
 */
object OnlineApi {
    private const val UA = "TuMusicFlow/1.44 (https://github.com/zakponeck/tu-music-flow)"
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

    data class CommunityLyrics(val title: String, val artist: String, val album: String,
        val durationSec: Int, val synced: String, val plain: String, val instrumental: Boolean)
    /** LRCLIB: solo llamada manual desde la UI; devuelve candidatos, no guarda nada. */
    fun communityLyrics(title: String, artist: String, durationMs: Long): List<CommunityLyrics> {
        if (title.isBlank() || artist.isBlank()) return emptyList()
        val url = "https://lrclib.net/api/search?track_name=${enc(title)}&artist_name=${enc(artist)}"
        val txt = get(url, MAX_JSON)?.toString(Charsets.UTF_8) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(txt); val target = (durationMs / 1000L).toInt()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val synced = o.optString("syncedLyrics").take(200_000)
                val plain = o.optString("plainLyrics").take(200_000)
                val inst = o.optBoolean("instrumental")
                if (synced.isBlank() && plain.isBlank() && !inst) null else CommunityLyrics(
                    o.optString("trackName"), o.optString("artistName"), o.optString("albumName"),
                    o.optInt("duration"), synced, plain, inst)
            }.sortedWith(compareBy<CommunityLyrics> { if (it.synced.isBlank()) 1 else 0 }
                .thenBy { if (target > 0 && it.durationSec > 0) kotlin.math.abs(it.durationSec - target) else 9999 })
                .take(10)
        }.getOrDefault(emptyList())
    }

    data class Recognized(val title: String, val artist: String, val album: String,
        val releaseDate: String, val link: String, val timecode: String)
    /** AudD: sube solo la muestra elegida/grabada. Sin metadata Spotify. */
    fun recognize(file: File, token: String): Result<Recognized?> = runCatching {
        require(file.isFile && file.length() in 1..10_000_000L) { "Muestra vacía o mayor de 10 MB" }
        val boundary = "TuMusicFlow" + System.currentTimeMillis()
        val c = URL("https://api.audd.io/").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        try {
            c.outputStream.use { out ->
                fun field(name: String, value: String) {
                    out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
                }
                field("api_token", token.ifBlank { "test" }); field("return", "musicbrainz")
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"muestra.m4a\"\r\nContent-Type: audio/mp4\r\n\r\n".toByteArray())
                file.inputStream().use { it.copyTo(out) }
                out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
            val txt = stream?.bufferedReader()?.use { it.readText().take(MAX_JSON) }.orEmpty()
            val obj = JSONObject(txt)
            if (obj.optString("status") != "success") {
                val err = obj.optJSONObject("error")
                error(err?.optString("error_message")?.ifBlank { null } ?: "AudD respondió HTTP ${c.responseCode}")
            }
            val r = obj.optJSONObject("result") ?: return@runCatching null
            Recognized(r.optString("title"), r.optString("artist"), r.optString("album"),
                r.optString("release_date"), r.optString("song_link"), r.optString("timecode"))
        } finally { c.disconnect() }
    }
}
