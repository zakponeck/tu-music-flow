package com.zakponeck.tumusicflow.cloud

import android.content.Context
import android.util.Base64
import com.zakponeck.tumusicflow.data.Track
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Servidores personales de música: Subsonic/Navidrome, Jellyfin y Plex.
 * Solo se conecta al servidor que el usuario escribe; credenciales cifradas
 * con CloudStore (Keystore) y nunca en copia/sync. Sin Spotify ni cuentas
 * de streaming: es tu biblioteca en tu servidor.
 */
object MediaServers {
    enum class Kind(val id: String, val label: String, val icon: String) {
        SUBSONIC("subsonic", "Subsonic / Navidrome", "🎛"),
        JELLYFIN("jellyfin", "Jellyfin", "🪼"),
        PLEX("plex", "Plex", "▶")
    }

    private const val UA = "TuMusicFlow/1.22.0 (Android)"
    private const val MAX_TRACKS = 500

    fun server(ctx: Context, k: Kind): String = CloudStore.plain(ctx, "srv_${k.id}_url").orEmpty()
    fun user(ctx: Context, k: Kind): String = CloudStore.plain(ctx, "srv_${k.id}_user").orEmpty()
    fun isConfigured(ctx: Context, k: Kind): Boolean =
        server(ctx, k).isNotBlank() && !CloudStore.secret(ctx, "srv_${k.id}_secret").isNullOrBlank()

    fun save(ctx: Context, k: Kind, url: String, user: String, secret: String) {
        CloudStore.putPlain(ctx, "srv_${k.id}_url", normalizeUrl(url))
        CloudStore.putPlain(ctx, "srv_${k.id}_user", user.trim())
        if (secret.isNotBlank()) CloudStore.putSecret(ctx, "srv_${k.id}_secret", secret.trim())
        if (k != Kind.JELLYFIN) CloudStore.putSecret(ctx, "srv_${k.id}_token", null)
    }

    fun disconnect(ctx: Context, k: Kind) {
        CloudStore.putPlain(ctx, "srv_${k.id}_url", null)
        CloudStore.putPlain(ctx, "srv_${k.id}_user", null)
        CloudStore.putSecret(ctx, "srv_${k.id}_secret", null)
        CloudStore.putSecret(ctx, "srv_${k.id}_token", null)
        CloudStore.putPlain(ctx, "srv_${k.id}_userid", null)
    }

    private fun normalizeUrl(raw: String): String {
        var u = raw.trim().trimEnd('/')
        if (u.isNotBlank() && !u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "http://$u"
        return u
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private data class Resp(val code: Int, val text: String)

    private fun request(url: String, method: String = "GET", body: String? = null,
                        headers: Map<String, String> = emptyMap()): Resp {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method; conn.connectTimeout = 15000; conn.readTimeout = 60000
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "application/json")
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { r ->
            val sb = StringBuilder(); val buf = CharArray(16384)
            while (sb.length < 8_000_000) {
                val n = r.read(buf); if (n < 0) break; sb.append(buf, 0, n)
            }
            sb.toString()
        }.orEmpty()
        conn.disconnect()
        return Resp(code, text)
    }

    /** Cabecera de autorización solo para el servidor dueño de la URL. */
    fun headerForUri(ctx: Context, uri: String): Pair<String, String>? {
        for (k in Kind.values()) {
            val base = server(ctx, k)
            if (base.isBlank() || !(uri == base || uri.startsWith("$base/"))) continue
            return when (k) {
                Kind.JELLYFIN -> CloudStore.secret(ctx, "srv_jellyfin_token")
                    ?.takeIf { it.isNotBlank() }?.let { "X-Emby-Token" to it }
                Kind.PLEX -> CloudStore.secret(ctx, "srv_plex_secret")
                    ?.takeIf { it.isNotBlank() }?.let { "X-Plex-Token" to it }
                Kind.SUBSONIC -> null // Subsonic firma en la URL (t/s), no por cabecera
            }
        }
        return null
    }

    fun list(ctx: Context, k: Kind, query: String = ""): List<Track> = when (k) {
        Kind.SUBSONIC -> listSubsonic(ctx, query)
        Kind.JELLYFIN -> listJellyfin(ctx, query)
        Kind.PLEX -> listPlex(ctx, query)
    }

    // ---------- Subsonic / Navidrome / OpenSubsonic ----------
    private fun subsonicAuth(ctx: Context): String {
        val user = user(ctx, Kind.SUBSONIC)
        val pass = CloudStore.secret(ctx, "srv_subsonic_secret").orEmpty()
        val salt = (1..12).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")
        val token = MessageDigest.getInstance("MD5").digest((pass + salt).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "u=${enc(user)}&t=$token&s=$salt&v=1.16.1&c=TuMusicFlow&f=json"
    }

    private fun listSubsonic(ctx: Context, query: String): List<Track> {
        val base = server(ctx, Kind.SUBSONIC)
        if (base.isBlank()) error("Escribe la dirección de tu servidor Subsonic")
        val auth = subsonicAuth(ctx)
        val url = if (query.isBlank())
            "$base/rest/getRandomSongs.view?size=$MAX_TRACKS&$auth"
        else "$base/rest/search3.view?query=${enc(query)}&songCount=$MAX_TRACKS&albumCount=0&artistCount=0&$auth"
        val r = request(url)
        if (r.code !in 200..299) error("Subsonic HTTP ${r.code}: revisa servidor, usuario y contraseña")
        val root = JSONObject(r.text).optJSONObject("subsonic-response")
            ?: error("Subsonic no devolvió datos válidos")
        if (root.optString("status") != "ok") {
            val msg = root.optJSONObject("error")?.optString("message").orEmpty()
            error("Subsonic: ${msg.ifBlank { "usuario o contraseña rechazados" }}")
        }
        val songs = root.optJSONObject("randomSongs")?.optJSONArray("song")
            ?: root.optJSONObject("searchResult3")?.optJSONArray("song")
            ?: return emptyList()
        val out = mutableListOf<Track>()
        for (i in 0 until minOf(songs.length(), MAX_TRACKS)) {
            val o = songs.optJSONObject(i) ?: continue
            val id = o.optString("id"); if (id.isBlank()) continue
            val suffix = o.optString("suffix").ifBlank { "mp3" }
            out += Track(
                id = "subsonic:$id",
                title = o.optString("title").ifBlank { "Sin título" },
                artist = o.optString("artist"),
                album = o.optString("album"),
                durationMs = o.optLong("duration", 0) * 1000,
                uri = "$base/rest/stream.view?id=${enc(id)}&format=raw&$auth",
                mimeType = o.optString("contentType"),
                sizeBytes = o.optLong("size", 0),
                year = o.optInt("year", 0),
                genre = o.optString("genre"),
                bitrate = o.optLong("bitRate", 0) * 1000,
                folder = "Subsonic",
                fileName = o.optString("path").substringAfterLast('/').ifBlank { "cancion.$suffix" },
                cloudProvider = "subsonic"
            )
        }
        return out
    }

    // ---------- Jellyfin ----------
    private fun jellyfinToken(ctx: Context): String {
        CloudStore.secret(ctx, "srv_jellyfin_token")?.takeIf { it.isNotBlank() }?.let { return it }
        val base = server(ctx, Kind.JELLYFIN)
        val body = JSONObject()
            .put("Username", user(ctx, Kind.JELLYFIN))
            .put("Pw", CloudStore.secret(ctx, "srv_jellyfin_secret").orEmpty())
            .toString()
        val r = request("$base/Users/AuthenticateByName", "POST", body, mapOf(
            "X-Emby-Authorization" to "MediaBrowser Client=\"TuMusicFlow\", Device=\"Android\", DeviceId=\"tumusicflow\", Version=\"1.22.0\""
        ))
        if (r.code !in 200..299) error("Jellyfin HTTP ${r.code}: revisa servidor, usuario y contraseña")
        val obj = JSONObject(r.text)
        val token = obj.optString("AccessToken")
        if (token.isBlank()) error("Jellyfin no devolvió token de acceso")
        CloudStore.putSecret(ctx, "srv_jellyfin_token", token)
        CloudStore.putPlain(ctx, "srv_jellyfin_userid", obj.optJSONObject("User")?.optString("Id").orEmpty())
        return token
    }

    private fun listJellyfin(ctx: Context, query: String): List<Track> {
        val base = server(ctx, Kind.JELLYFIN)
        if (base.isBlank()) error("Escribe la dirección de tu servidor Jellyfin")
        var token = jellyfinToken(ctx)
        fun fetch(tok: String): Resp {
            val q = StringBuilder("$base/Items?IncludeItemTypes=Audio&Recursive=true&Limit=$MAX_TRACKS")
                .append("&Fields=MediaSources,Genres,ProductionYear&SortBy=SortName")
            if (query.isNotBlank()) q.append("&SearchTerm=").append(enc(query))
            return request(q.toString(), headers = mapOf("X-Emby-Token" to tok))
        }
        var r = fetch(token)
        if (r.code == 401) { // token vencido: reautenticar una vez
            CloudStore.putSecret(ctx, "srv_jellyfin_token", null)
            token = jellyfinToken(ctx); r = fetch(token)
        }
        if (r.code !in 200..299) error("Jellyfin HTTP ${r.code}")
        val items = JSONObject(r.text).optJSONArray("Items") ?: return emptyList()
        val out = mutableListOf<Track>()
        for (i in 0 until minOf(items.length(), MAX_TRACKS)) {
            val o = items.optJSONObject(i) ?: continue
            val id = o.optString("Id"); if (id.isBlank()) continue
            val artists = o.optJSONArray("Artists")
            val artist = o.optString("AlbumArtist").ifBlank {
                if (artists != null && artists.length() > 0) artists.optString(0) else ""
            }
            val container = o.optJSONArray("MediaSources")?.optJSONObject(0)
                ?.optString("Container").orEmpty().ifBlank { "mp3" }
            val genres = o.optJSONArray("Genres")
            out += Track(
                id = "jellyfin:$id",
                title = o.optString("Name").ifBlank { "Sin título" },
                artist = artist,
                album = o.optString("Album"),
                durationMs = o.optLong("RunTimeTicks", 0) / 10000,
                uri = "$base/Audio/${enc(id)}/stream?static=true",
                year = o.optInt("ProductionYear", 0),
                genre = if (genres != null && genres.length() > 0) genres.optString(0) else "",
                folder = "Jellyfin",
                fileName = "cancion.$container",
                cloudProvider = "jellyfin"
            )
        }
        return out
    }

    // ---------- Plex ----------
    private fun listPlex(ctx: Context, query: String): List<Track> {
        val base = server(ctx, Kind.PLEX)
        if (base.isBlank()) error("Escribe la dirección de tu servidor Plex")
        val token = CloudStore.secret(ctx, "srv_plex_secret").orEmpty()
        val headers = mapOf("X-Plex-Token" to token, "X-Plex-Client-Identifier" to "tumusicflow")
        val sectionsResp = request("$base/library/sections", headers = headers)
        if (sectionsResp.code !in 200..299)
            error("Plex HTTP ${sectionsResp.code}: revisa servidor y X-Plex-Token")
        val dirs = JSONObject(sectionsResp.text).optJSONObject("MediaContainer")
            ?.optJSONArray("Directory") ?: error("Plex no devolvió bibliotecas")
        val musicSections = mutableListOf<String>()
        for (i in 0 until dirs.length()) {
            val d = dirs.optJSONObject(i) ?: continue
            if (d.optString("type") == "artist") musicSections += d.optString("key")
        }
        if (musicSections.isEmpty()) error("Plex: no encontré biblioteca de música en ese servidor")
        val out = mutableListOf<Track>()
        for (section in musicSections) {
            if (out.size >= MAX_TRACKS) break
            val url = StringBuilder("$base/library/sections/${enc(section)}/all?type=10")
                .append("&X-Plex-Container-Start=0&X-Plex-Container-Size=$MAX_TRACKS")
            if (query.isNotBlank()) url.append("&title=").append(enc(query))
            val r = request(url.toString(), headers = headers)
            if (r.code !in 200..299) continue
            val meta = JSONObject(r.text).optJSONObject("MediaContainer")
                ?.optJSONArray("Metadata") ?: continue
            for (i in 0 until meta.length()) {
                if (out.size >= MAX_TRACKS) break
                val o = meta.optJSONObject(i) ?: continue
                val part = o.optJSONArray("Media")?.optJSONObject(0)
                    ?.optJSONArray("Part")?.optJSONObject(0) ?: continue
                val key = part.optString("key"); if (key.isBlank()) continue
                val file = part.optString("file")
                out += Track(
                    id = "plex:${o.optString("ratingKey")}",
                    title = o.optString("title").ifBlank { "Sin título" },
                    artist = o.optString("grandparentTitle"),
                    album = o.optString("parentTitle"),
                    durationMs = o.optLong("duration", 0),
                    uri = base + key,
                    mimeType = part.optString("container").let { if (it.isBlank()) "" else "audio/$it" },
                    sizeBytes = part.optLong("size", 0),
                    year = o.optInt("year", 0),
                    bitrate = o.optJSONArray("Media")?.optJSONObject(0)?.optLong("bitrate", 0)?.times(1000) ?: 0,
                    folder = "Plex",
                    fileName = file.substringAfterLast('/').ifBlank { "cancion.mp3" },
                    cloudProvider = "plex"
                )
            }
        }
        return out
    }

    /** Basic para servidores tras proxy con autenticación básica (no usado por defecto). */
    fun basicHeader(user: String, pass: String): String =
        "Basic " + Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
}
