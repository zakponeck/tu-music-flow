package com.zakponeck.tumusicflow.cloud

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.zakponeck.tumusicflow.data.TextoLimitado
import com.zakponeck.tumusicflow.data.Track
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * APIs oficiales de solo lectura. OAuth se hace en el navegador oficial de
 * cada proveedor (PKCE donde el proveedor lo permite); la app nunca pide ni
 * guarda la contraseña de la cuenta.
 */
object CloudApi {
    private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "wma", "aiff", "aif", "mp4a", "3gp", "amr", "mid", "midi")
    private const val UA = "TuMusicFlow/1.5.0 (Android)"

    fun isAudio(name: String, mime: String = ""): Boolean =
        mime.startsWith("audio/") || name.substringAfterLast('.', "").lowercase() in AUDIO_EXT

    private fun titleOf(name: String) = name.substringBeforeLast('.', name).ifBlank { name }

    private fun track(p: CloudProvider, id: String, name: String, uri: String, mime: String = "",
                      size: Long = 0, durationMs: Long = 0, folder: String = "") = Track(
        id = "${p.id}:$id", title = titleOf(name), artist = p.label, album = folder,
        durationMs = durationMs, uri = uri, mimeType = mime, sizeBytes = size,
        folder = folder, fileName = name, cloudProvider = p.id
    )

    // ---------- HTTP ----------
    data class Resp(val code: Int, val body: String)

    fun request(url: String, method: String = "GET", token: String? = null,
                jsonBody: String? = null, formBody: Map<String, String>? = null,
                basic: Pair<String, String>? = null, headers: Map<String, String> = emptyMap()): Resp {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 20000; conn.readTimeout = 60000
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "application/json")
        if (!token.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
        if (basic != null) {
            val b = Base64.encodeToString("${basic.first}:${basic.second}".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            conn.setRequestProperty("Authorization", "Basic $b")
        }
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        val payload: ByteArray? = when {
            jsonBody != null -> { conn.setRequestProperty("Content-Type", "application/json"); jsonBody.toByteArray(Charsets.UTF_8) }
            formBody != null -> {
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                formBody.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }.toByteArray(Charsets.UTF_8)
            }
            else -> null
        }
        if (payload != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(payload) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.use { input ->
            TextoLimitado.leer(input, 16 * 1024 * 1024)
                ?: throw IllegalStateException("Respuesta de nube demasiado grande")
        }.orEmpty()
        conn.disconnect()
        return Resp(code, body)
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun json(resp: Resp, what: String): JSONObject {
        if (resp.code !in 200..299) {
            val msg = runCatching { JSONObject(resp.body).optJSONObject("error")?.optString("message") }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: resp.body.take(180)
            throw IllegalStateException("$what: HTTP ${resp.code} $msg")
        }
        return JSONObject(resp.body.ifBlank { "{}" })
    }

    // ---------- OAuth PKCE ----------
    fun newVerifier(): String {
        val bytes = ByteArray(48); SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun newState(): String {
        val bytes = ByteArray(18); SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun redirectUri(p: CloudProvider): String = when (p) {
        // Microsoft exige este formato para apps Android registradas.
        CloudProvider.ONEDRIVE -> "msauth://com.zakponeck.tumusicflow/t7ROoRSEteLHCu5DqqMVjHJaDSQ%3D"
        else -> "tumusicflow://oauth/${p.id}"
    }

    fun authorizeUrl(ctx: Context, p: CloudProvider, verifier: String, state: String): String {
        val clientId = CloudStore.clientId(ctx, p)
        val redirect = redirectUri(p)
        return when (p) {
            CloudProvider.DROPBOX -> "https://www.dropbox.com/oauth2/authorize?client_id=${enc(clientId)}" +
                "&response_type=code&redirect_uri=${enc(redirect)}&code_challenge=${challenge(verifier)}" +
                "&code_challenge_method=S256&token_access_type=offline" +
                "&scope=${enc("files.metadata.read files.content.read files.content.write")}&state=${enc(state)}"
            CloudProvider.ONEDRIVE -> "https://login.microsoftonline.com/common/oauth2/v2.0/authorize?client_id=${enc(clientId)}" +
                "&response_type=code&redirect_uri=${enc(redirect)}&response_mode=query" +
                "&scope=${enc("offline_access https://graph.microsoft.com/Files.ReadWrite")}" +
                "&code_challenge=${challenge(verifier)}&code_challenge_method=S256&state=${enc(state)}"
            CloudProvider.BOX -> "https://account.box.com/api/oauth2/authorize?response_type=code" +
                "&client_id=${enc(clientId)}&redirect_uri=${enc(redirect)}&state=${enc(state)}"
            CloudProvider.PCLOUD -> "https://my.pcloud.com/oauth2/authorize?client_id=${enc(clientId)}" +
                "&response_type=token&redirect_uri=${enc(redirect)}&state=${enc(state)}"
            else -> ""
        }
    }

    /** Intercambia código por tokens y los guarda cifrados. Corre en hilo de fondo. */
    fun exchangeCode(ctx: Context, p: CloudProvider, code: String, verifier: String) {
        val clientId = CloudStore.clientId(ctx, p)
        val form = mutableMapOf(
            "grant_type" to "authorization_code", "code" to code,
            "client_id" to clientId, "redirect_uri" to redirectUri(p)
        )
        val url = when (p) {
            CloudProvider.DROPBOX -> { form["code_verifier"] = verifier; "https://api.dropboxapi.com/oauth2/token" }
            CloudProvider.ONEDRIVE -> { form["code_verifier"] = verifier; form["scope"] = "offline_access https://graph.microsoft.com/Files.ReadWrite"; "https://login.microsoftonline.com/common/oauth2/v2.0/token" }
            CloudProvider.BOX -> {
                CloudStore.secret(ctx, "box_secret")?.takeIf { it.isNotBlank() }?.let { form["client_secret"] = it }
                "https://api.box.com/oauth2/token"
            }
            else -> throw IllegalStateException("Proveedor sin intercambio de código")
        }
        val obj = json(request(url, "POST", formBody = form), p.label)
        val access = obj.optString("access_token")
        if (access.isBlank()) throw IllegalStateException("${p.label} no devolvió token")
        CloudStore.saveTokens(ctx, p, access, obj.optString("refresh_token").ifBlank { null }, obj.optLong("expires_in", 3600))
    }

    /** Renueva si caducó o está por caducar. Devuelve token válido o null. */
    fun freshToken(ctx: Context, p: CloudProvider): String? {
        val access = CloudStore.accessToken(ctx, p)
        val exp = CloudStore.expiresAt(ctx, p)
        if (!access.isNullOrBlank() && (exp == 0L || exp > System.currentTimeMillis() + 60_000)) return access
        val refresh = CloudStore.refreshToken(ctx, p) ?: return access
        val clientId = CloudStore.clientId(ctx, p)
        if (clientId.isBlank() && p != CloudProvider.DRIVE) return access
        val form = mutableMapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId)
        val url = when (p) {
            CloudProvider.DROPBOX -> "https://api.dropboxapi.com/oauth2/token"
            CloudProvider.ONEDRIVE -> { form["scope"] = "offline_access https://graph.microsoft.com/Files.ReadWrite"; "https://login.microsoftonline.com/common/oauth2/v2.0/token" }
            CloudProvider.BOX -> {
                CloudStore.secret(ctx, "box_secret")?.takeIf { it.isNotBlank() }?.let { form["client_secret"] = it }
                "https://api.box.com/oauth2/token"
            }
            else -> return access
        }
        val resp = request(url, "POST", formBody = form)
        if (resp.code !in 200..299) return null
        val obj = JSONObject(resp.body)
        val newAccess = obj.optString("access_token")
        if (newAccess.isBlank()) return null
        CloudStore.saveTokens(ctx, p, newAccess, obj.optString("refresh_token").ifBlank { refresh }, obj.optLong("expires_in", 3600))
        return newAccess
    }

    // ---------- Listados ----------
    fun list(ctx: Context, p: CloudProvider): List<Track> = when (p) {
        CloudProvider.DRIVE -> listDrive(ctx)
        CloudProvider.DROPBOX -> listDropbox(ctx)
        CloudProvider.ONEDRIVE -> listOneDrive(ctx)
        CloudProvider.BOX -> listBox(ctx)
        CloudProvider.PCLOUD -> listPCloud(ctx)
        CloudProvider.WEBDAV -> listWebDav(ctx)
    }.sortedBy { it.title.lowercase() }

    private fun tokenOrThrow(ctx: Context, p: CloudProvider): String =
        freshToken(ctx, p)?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Conecta ${p.label} primero")

    private fun listDrive(ctx: Context): List<Track> {
        val token = tokenOrThrow(ctx, CloudProvider.DRIVE)
        val out = mutableListOf<Track>()
        var pageToken: String? = null
        var pages = 0
        do {
            val q = enc("mimeType contains 'audio/' and trashed = false")
            val fields = enc("nextPageToken,files(id,name,mimeType,size,modifiedTime)")
            var url = "https://www.googleapis.com/drive/v3/files?q=$q&pageSize=1000&fields=$fields" +
                "&supportsAllDrives=true&includeItemsFromAllDrives=true&orderBy=name"
            if (!pageToken.isNullOrBlank()) url += "&pageToken=${enc(pageToken)}"
            val obj = json(request(url, token = token), "Google Drive")
            val files = obj.optJSONArray("files") ?: JSONArray()
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                val id = f.optString("id"); val name = f.optString("name")
                if (id.isBlank() || name.isBlank()) continue
                out += track(CloudProvider.DRIVE, id, name,
                    "https://www.googleapis.com/drive/v3/files/${enc(id)}?alt=media",
                    f.optString("mimeType"), f.optString("size").toLongOrNull() ?: 0L)
            }
            pageToken = obj.optString("nextPageToken").ifBlank { null }
        } while (pageToken != null && out.size < 10000 && ++pages < 50)
        return out
    }

    private fun listDropbox(ctx: Context): List<Track> {
        val token = tokenOrThrow(ctx, CloudProvider.DROPBOX)
        val out = mutableListOf<Track>()
        var obj = json(request("https://api.dropboxapi.com/2/files/list_folder", "POST", token = token,
            jsonBody = JSONObject().put("path", "").put("recursive", true).put("limit", 2000)
                .put("include_deleted", false).toString()), "Dropbox")
        var pages = 0
        while (true) {
            val entries = obj.optJSONArray("entries") ?: JSONArray()
            for (i in 0 until entries.length()) {
                val e = entries.getJSONObject(i)
                if (e.optString(".tag") != "file") continue
                val name = e.optString("name"); val path = e.optString("path_lower")
                if (name.isBlank() || path.isBlank() || !isAudio(name)) continue
                val folder = path.substringBeforeLast('/', "").trim('/')
                out += track(CloudProvider.DROPBOX, e.optString("id").ifBlank { path }, name,
                    "tmf-dropbox://" + Uri.encode(path), size = e.optLong("size"), folder = folder)
            }
            if (!obj.optBoolean("has_more") || out.size >= 10000 || ++pages >= 50) break
            obj = json(request("https://api.dropboxapi.com/2/files/list_folder/continue", "POST", token = token,
                jsonBody = JSONObject().put("cursor", obj.optString("cursor")).toString()), "Dropbox")
        }
        return out
    }

    private fun listOneDrive(ctx: Context): List<Track> {
        val token = tokenOrThrow(ctx, CloudProvider.ONEDRIVE)
        val out = mutableListOf<Track>()
        val queue = ArrayDeque<Pair<String, String>>() // id o root, carpeta
        queue.add("root" to "")
        var folders = 0
        while (queue.isNotEmpty() && folders < 300 && out.size < 10000) {
            val (id, folder) = queue.removeFirst(); folders++
            var url: String? = if (id == "root")
                "https://graph.microsoft.com/v1.0/me/drive/root/children?\$top=200&\$select=id,name,size,file,folder,audio"
            else "https://graph.microsoft.com/v1.0/me/drive/items/${enc(id)}/children?\$top=200&\$select=id,name,size,file,folder,audio"
            var pages = 0
            while (url != null && pages++ < 50) {
                val obj = json(request(url, token = token), "OneDrive")
                val items = obj.optJSONArray("value") ?: JSONArray()
                for (i in 0 until items.length()) {
                    val item = items.getJSONObject(i)
                    val name = item.optString("name"); val itemId = item.optString("id")
                    if (name.isBlank() || itemId.isBlank()) continue
                    if (item.has("folder")) {
                        queue.add(itemId to if (folder.isBlank()) name else "$folder/$name")
                    } else {
                        val mime = item.optJSONObject("file")?.optString("mimeType").orEmpty()
                        if (!isAudio(name, mime)) continue
                        val dur = item.optJSONObject("audio")?.optLong("duration") ?: 0L
                        out += track(CloudProvider.ONEDRIVE, itemId, name,
                            "https://graph.microsoft.com/v1.0/me/drive/items/${enc(itemId)}/content",
                            mime, item.optLong("size"), dur, folder)
                    }
                }
                url = obj.optString("@odata.nextLink").ifBlank { null }
                    ?.takeIf { it.startsWith("https://graph.microsoft.com/") }
            }
        }
        return out
    }

    private fun listBox(ctx: Context): List<Track> {
        val token = tokenOrThrow(ctx, CloudProvider.BOX)
        val out = mutableListOf<Track>()
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add("0" to "")
        var folders = 0
        while (queue.isNotEmpty() && folders < 300 && out.size < 10000) {
            val (id, folder) = queue.removeFirst(); folders++
            var offset = 0
            while (true) {
                val url = "https://api.box.com/2.0/folders/${enc(id)}/items?limit=1000&offset=$offset&fields=id,name,type,size"
                val obj = json(request(url, token = token), "Box")
                val entries = obj.optJSONArray("entries") ?: JSONArray()
                for (i in 0 until entries.length()) {
                    val e = entries.getJSONObject(i)
                    val name = e.optString("name"); val eid = e.optString("id")
                    if (name.isBlank() || eid.isBlank()) continue
                    when (e.optString("type")) {
                        "folder" -> queue.add(eid to if (folder.isBlank()) name else "$folder/$name")
                        "file" -> if (isAudio(name)) out += track(CloudProvider.BOX, eid, name,
                            "https://api.box.com/2.0/files/${enc(eid)}/content",
                            size = e.optLong("size"), folder = folder)
                    }
                }
                offset += entries.length()
                if (entries.length() == 0 || offset >= obj.optInt("total_count", offset)) break
            }
        }
        return out
    }

    private fun pcloudHost(ctx: Context): String =
        CloudStore.plain(ctx, "pcloud_host")?.takeIf { it == "api.pcloud.com" || it == "eapi.pcloud.com" }
            ?: "api.pcloud.com"

    private fun listPCloud(ctx: Context): List<Track> {
        val token = tokenOrThrow(ctx, CloudProvider.PCLOUD)
        val host = pcloudHost(ctx)
        val obj = json(request("https://$host/listfolder?folderid=0&recursive=1&auth=${enc(token)}"), "pCloud")
        if (obj.optInt("result", -1) != 0) throw IllegalStateException("pCloud: ${obj.optString("error").ifBlank { "error al listar" }}")
        val out = mutableListOf<Track>()
        fun walk(meta: JSONObject, folder: String) {
            val contents = meta.optJSONArray("contents") ?: return
            for (i in 0 until contents.length()) {
                val e = contents.getJSONObject(i)
                val name = e.optString("name")
                if (e.optBoolean("isfolder")) {
                    walk(e, if (folder.isBlank()) name else "$folder/$name")
                } else {
                    val fileId = e.optLong("fileid")
                    val mime = e.optString("contenttype")
                    if (fileId != 0L && isAudio(name, mime)) {
                        out += track(CloudProvider.PCLOUD, fileId.toString(), name,
                            "tmf-pcloud://$fileId", mime, e.optLong("size"), folder = folder)
                    }
                }
                if (out.size >= 10000) return
            }
        }
        obj.optJSONObject("metadata")?.let { walk(it, "") }
        return out
    }

    private fun listWebDav(ctx: Context): List<Track> {
        val base = CloudStore.plain(ctx, "webdav_base")?.trimEnd('/')
            ?: throw IllegalStateException("Conecta WebDAV / Nextcloud primero")
        val user = CloudStore.plain(ctx, "webdav_user").orEmpty()
        val pass = CloudStore.secret(ctx, "webdav_pass").orEmpty()
        if (user.isBlank() || pass.isBlank()) throw IllegalStateException("Conecta WebDAV / Nextcloud primero")
        val out = mutableListOf<Track>()
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add("$base/" to "")
        var folders = 0
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:displayname/><d:getcontentlength/><d:getcontenttype/><d:resourcetype/></d:prop></d:propfind>"""
        while (queue.isNotEmpty() && folders < 300 && out.size < 10000) {
            val (url, folder) = queue.removeFirst(); folders++
            val resp = request(url, "PROPFIND", basic = user to pass, jsonBody = null,
                headers = mapOf("Depth" to "1", "Content-Type" to "application/xml; charset=utf-8"))
            // PROPFIND con cuerpo: request() no manda cuerpo si no hay json/form; se reintenta abajo si hace falta.
            val xml = if (resp.code in 200..299 || resp.code == 207) resp.body else {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.requestMethod = "PROPFIND"; conn.connectTimeout = 20000; conn.readTimeout = 60000
                conn.setRequestProperty("User-Agent", UA); conn.setRequestProperty("Depth", "1")
                conn.setRequestProperty("Content-Type", "application/xml; charset=utf-8")
                val b = Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                conn.setRequestProperty("Authorization", "Basic $b")
                conn.doOutput = true
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
                val code = conn.responseCode
                val text = TextoLimitado.leerOEmpty(
                    if (code in 200..299 || code == 207) conn.inputStream else conn.errorStream,
                    16 * 1024 * 1024)
                conn.disconnect()
                if (code !in 200..299 && code != 207) throw IllegalStateException("WebDAV: HTTP $code")
                text
            }
            val responses = Regex("<[^>]*:?response[ >].*?</[^>]*:?response>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
            for (m in responses) {
                val block = m.value
                val href = Regex("<[^>]*:?href[^>]*>(.*?)</[^>]*:?href>", RegexOption.DOT_MATCHES_ALL)
                    .find(block)?.groupValues?.get(1)?.trim().orEmpty()
                if (href.isBlank()) continue
                val abs = when {
                    href.startsWith("http://") || href.startsWith("https://") -> href
                    href.startsWith("/") -> {
                        val u = URL(base); "${u.protocol}://${u.host}${if (u.port > 0) ":${u.port}" else ""}$href"
                    }
                    else -> "$base/$href"
                }
                // Nunca mandar la contraseña Basic a otro origen que el servidor conectado.
                val baseUrl = URL(base); val absUrl = runCatching { URL(abs) }.getOrNull() ?: continue
                if (absUrl.protocol != baseUrl.protocol || absUrl.host != baseUrl.host ||
                    absUrl.port != baseUrl.port) continue
                if (abs.trimEnd('/') == url.trimEnd('/')) continue
                val isCollection = block.contains("collection")
                val rawName = Regex("<[^>]*:?displayname[^>]*>(.*?)</[^>]*:?displayname>", RegexOption.DOT_MATCHES_ALL)
                    .find(block)?.groupValues?.get(1)?.trim().orEmpty()
                val name = Uri.decode(rawName.ifBlank { abs.trimEnd('/').substringAfterLast('/') })
                val mime = Regex("<[^>]*:?getcontenttype[^>]*>(.*?)</[^>]*:?getcontenttype>", RegexOption.DOT_MATCHES_ALL)
                    .find(block)?.groupValues?.get(1)?.trim().orEmpty()
                val size = Regex("<[^>]*:?getcontentlength[^>]*>(.*?)</[^>]*:?getcontentlength>", RegexOption.DOT_MATCHES_ALL)
                    .find(block)?.groupValues?.get(1)?.trim()?.toLongOrNull() ?: 0L
                if (isCollection) {
                    queue.add((if (abs.endsWith("/")) abs else "$abs/") to if (folder.isBlank()) name else "$folder/$name")
                } else if (isAudio(name, mime)) {
                    out += track(CloudProvider.WEBDAV, abs, name, abs, mime, size, folder = folder)
                }
            }
        }
        return out
    }

    // ---------- Enlaces temporales al reproducir ----------
    /** Dropbox/pCloud: convierte la pista guardada en enlace temporal https. */
    fun resolvePlayable(ctx: Context, track: Track): Track {
        return when {
            track.uri.startsWith("tmf-dropbox://") -> {
                val path = Uri.decode(track.uri.removePrefix("tmf-dropbox://"))
                val token = tokenOrThrow(ctx, CloudProvider.DROPBOX)
                val obj = json(request("https://api.dropboxapi.com/2/files/get_temporary_link", "POST", token = token,
                    jsonBody = JSONObject().put("path", path).toString()), "Dropbox")
                val link = obj.optString("link")
                if (link.isBlank()) throw IllegalStateException("Dropbox no dio enlace temporal")
                track.copy(uri = link)
            }
            track.uri.startsWith("tmf-pcloud://") -> {
                val fileId = track.uri.removePrefix("tmf-pcloud://")
                val token = tokenOrThrow(ctx, CloudProvider.PCLOUD)
                val host = pcloudHost(ctx)
                val obj = json(request("https://$host/getfilelink?fileid=${enc(fileId)}&auth=${enc(token)}"), "pCloud")
                if (obj.optInt("result", -1) != 0) throw IllegalStateException("pCloud: ${obj.optString("error").ifBlank { "sin enlace" }}")
                val hosts = obj.optJSONArray("hosts")
                val firstHost = hosts?.optString(0).orEmpty()
                val path = obj.optString("path")
                if (firstHost.isBlank() || path.isBlank()) throw IllegalStateException("pCloud no dio enlace")
                track.copy(uri = "https://$firstHost$path")
            }
            else -> track
        }
    }

    fun needsResolve(track: Track): Boolean =
        track.uri.startsWith("tmf-dropbox://") || track.uri.startsWith("tmf-pcloud://")

    fun providerOf(track: Track): CloudProvider? = when {
        track.cloudProvider.isNotBlank() -> CloudProvider.values().firstOrNull { it.id == track.cloudProvider }
        track.uri.startsWith("tmf-dropbox://") -> CloudProvider.DROPBOX
        track.uri.startsWith("tmf-pcloud://") -> CloudProvider.PCLOUD
        track.uri.contains("googleapis.com/drive/") -> CloudProvider.DRIVE
        track.uri.contains("graph.microsoft.com/") -> CloudProvider.ONEDRIVE
        track.uri.contains("api.box.com/") -> CloudProvider.BOX
        else -> null
    }

    // ---------- v1.13: offline + sincronizar listas ----------
    /** Descarga una pista de nube a archivo local (offline). Solo proveedor dueño recibe token. */
    fun downloadTrack(ctx: Context, track: Track, dest: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        val resolved = resolvePlayable(ctx, track)
        val conn = URL(resolved.uri).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000; conn.readTimeout = 120000
        conn.setRequestProperty("User-Agent", UA)
        (CloudStore.headerForUri(ctx, resolved.uri) ?: MediaServers.headerForUri(ctx, resolved.uri))?.let { conn.setRequestProperty(it.first, it.second) }
        val code = conn.responseCode
        if (code !in 200..299) { conn.disconnect(); throw IllegalStateException("Descarga HTTP $code") }
        val total = conn.contentLengthLong
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, dest.name + ".part")
        var done = 0L
        try {
            conn.inputStream.use { input -> tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); done += n; onProgress(done, total) }
            } }
        } finally { conn.disconnect() }
        if (done == 0L || (total > 0L && done != total)) {
            tmp.delete(); throw IllegalStateException("Descarga incompleta de la nube ($done/$total)")
        }
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
        return dest
    }

    private fun rawRequest(url: String, method: String, token: String? = null,
                           body: ByteArray? = null, contentType: String = "application/json",
                           basic: Pair<String,String>? = null, headers: Map<String,String> = emptyMap()): Resp {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method; conn.connectTimeout = 20000; conn.readTimeout = 90000
        conn.setRequestProperty("User-Agent", UA)
        if (!token.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
        if (basic != null) conn.setRequestProperty("Authorization", "Basic " +
            Base64.encodeToString("${basic.first}:${basic.second}".toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
        headers.forEach { (k,v) -> conn.setRequestProperty(k,v) }
        if (body != null) { conn.doOutput = true; conn.setRequestProperty("Content-Type", contentType); conn.outputStream.use { it.write(body) } }
        val code = conn.responseCode
        // Tope alineado con la importación de copia (20 MB): una sync
        // corrupta o gigante no debe tumbar la app por memoria.
        val leido = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.use { TextoLimitado.leer(it, 20_000_000) }
        conn.disconnect()
        if (leido == null && code in 200..299)
            throw IllegalStateException("Copia de nube demasiado grande")
        return Resp(code, leido.orEmpty())
    }

    private const val SYNC_NAME = "tu-music-flow-sync.json"

    /** Sube la copia JSON de listas a la nube elegida. Requiere permiso escritura OAuth. */
    fun uploadSync(ctx: Context, p: CloudProvider, jsonText: String): String {
        val bytes = jsonText.toByteArray(Charsets.UTF_8)
        return when (p) {
            CloudProvider.WEBDAV -> {
                val base = CloudStore.plain(ctx,"webdav_base")?.trimEnd('/') ?: error("Conecta WebDAV primero")
                val user = CloudStore.plain(ctx,"webdav_user").orEmpty(); val pass = CloudStore.secret(ctx,"webdav_pass").orEmpty()
                val r = rawRequest("$base/$SYNC_NAME", "PUT", body = bytes, basic = user to pass)
                if (r.code !in 200..299) error("WebDAV HTTP ${r.code}"); "WebDAV/$SYNC_NAME"
            }
            CloudProvider.DROPBOX -> {
                val token = tokenOrThrow(ctx,p)
                val arg = JSONObject().put("path","/$SYNC_NAME").put("mode","overwrite").put("mute",true).toString()
                val r = rawRequest("https://content.dropboxapi.com/2/files/upload","POST",token,bytes,
                    "application/octet-stream", headers = mapOf("Dropbox-API-Arg" to arg))
                if (r.code !in 200..299) error("Dropbox HTTP ${r.code}: reconecta para dar permiso de escritura"); "Dropbox/$SYNC_NAME"
            }
            CloudProvider.ONEDRIVE -> {
                val token = tokenOrThrow(ctx,p)
                val r = rawRequest("https://graph.microsoft.com/v1.0/me/drive/root:/$SYNC_NAME:/content","PUT",token,bytes)
                if (r.code !in 200..299) error("OneDrive HTTP ${r.code}: reconecta para dar permiso de escritura"); "OneDrive/$SYNC_NAME"
            }
            CloudProvider.DRIVE -> {
                val token = tokenOrThrow(ctx,p)
                val q = enc("name = '$SYNC_NAME' and trashed = false")
                val found = json(request("https://www.googleapis.com/drive/v3/files?q=$q&fields=files(id)&spaces=drive", token=token),"Drive")
                val id = found.optJSONArray("files")?.optJSONObject(0)?.optString("id").orEmpty()
                if (id.isNotBlank()) {
                    val r = rawRequest("https://www.googleapis.com/upload/drive/v3/files/${enc(id)}?uploadType=media","PATCH",token,bytes)
                    if (r.code !in 200..299) error("Drive HTTP ${r.code}")
                } else {
                    val boundary = "tmf" + System.currentTimeMillis()
                    val meta = JSONObject().put("name",SYNC_NAME).put("mimeType","application/json").toString()
                    val body = ("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
                        "--$boundary\r\nContent-Type: application/json\r\n\r\n").toByteArray() + bytes +
                        "\r\n--$boundary--".toByteArray()
                    val r = rawRequest("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart","POST",token,body,
                        "multipart/related; boundary=$boundary")
                    if (r.code !in 200..299) error("Drive HTTP ${r.code}: reconecta para dar permiso drive.file")
                }
                "Drive/$SYNC_NAME"
            }
            CloudProvider.BOX -> {
                val token = tokenOrThrow(ctx,p)
                val boundary = "tmf" + System.currentTimeMillis()
                val attrs = JSONObject().put("name",SYNC_NAME).put("parent",JSONObject().put("id","0")).toString()
                val body = ("--$boundary\r\nContent-Disposition: form-data; name=\"attributes\"\r\n\r\n$attrs\r\n" +
                    "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$SYNC_NAME\"\r\nContent-Type: application/json\r\n\r\n").toByteArray() +
                    bytes + "\r\n--$boundary--".toByteArray()
                var r = rawRequest("https://upload.box.com/api/2.0/files/content","POST",token,body,"multipart/form-data; boundary=$boundary")
                if (r.code == 409) {
                    val id = runCatching { JSONObject(r.body).optJSONObject("context_info")?.optJSONArray("conflicts")
                        ?.optJSONObject(0)?.optString("id") }.getOrNull().orEmpty()
                    if (id.isBlank()) error("Box: ya existe y no dio id para actualizar")
                    val b2 = "tmf" + System.currentTimeMillis()
                    val body2 = ("--$b2\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$SYNC_NAME\"\r\nContent-Type: application/json\r\n\r\n").toByteArray() +
                        bytes + "\r\n--$b2--".toByteArray()
                    r = rawRequest("https://upload.box.com/api/2.0/files/${enc(id)}/content","POST",token,body2,"multipart/form-data; boundary=$b2")
                }
                if (r.code !in 200..299) error("Box HTTP ${r.code}: revisa permiso Read and write"); "Box/$SYNC_NAME"
            }
            CloudProvider.PCLOUD -> {
                val token = tokenOrThrow(ctx,p)
                val host = pcloudHost(ctx)
                val boundary = "tmf" + System.currentTimeMillis()
                val body = ("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$SYNC_NAME\"\r\nContent-Type: application/json\r\n\r\n").toByteArray() +
                    bytes + "\r\n--$boundary--".toByteArray()
                val r = rawRequest("https://$host/uploadfile?folderid=0&filename=$SYNC_NAME&auth=${enc(token)}","POST",body=body,
                    contentType="multipart/form-data; boundary=$boundary")
                if (r.code !in 200..299 || JSONObject(r.body).optInt("result",-1)!=0) error("pCloud no aceptó la subida")
                "pCloud/$SYNC_NAME"
            }
        }
    }

    /** Baja la copia JSON de listas desde la nube elegida. */
    fun downloadSync(ctx: Context, p: CloudProvider): String {
        return when (p) {
            CloudProvider.WEBDAV -> {
                val base = CloudStore.plain(ctx,"webdav_base")?.trimEnd('/') ?: error("Conecta WebDAV primero")
                val r = rawRequest("$base/$SYNC_NAME","GET",basic=CloudStore.plain(ctx,"webdav_user").orEmpty() to CloudStore.secret(ctx,"webdav_pass").orEmpty())
                if (r.code !in 200..299) error("WebDAV HTTP ${r.code}: ¿ya subiste una copia?"); r.body
            }
            CloudProvider.DROPBOX -> {
                val token = tokenOrThrow(ctx,p)
                val arg = JSONObject().put("path","/$SYNC_NAME").toString()
                val r = rawRequest("https://content.dropboxapi.com/2/files/download","POST",token,ByteArray(0),
                    headers=mapOf("Dropbox-API-Arg" to arg))
                if (r.code !in 200..299) error("Dropbox HTTP ${r.code}: ¿ya subiste una copia?"); r.body
            }
            CloudProvider.ONEDRIVE -> {
                val r = rawRequest("https://graph.microsoft.com/v1.0/me/drive/root:/$SYNC_NAME:/content","GET",tokenOrThrow(ctx,p))
                if (r.code !in 200..299) error("OneDrive HTTP ${r.code}: ¿ya subiste una copia?"); r.body
            }
            CloudProvider.DRIVE -> {
                val token = tokenOrThrow(ctx,p); val q = enc("name = '$SYNC_NAME' and trashed = false")
                val found = json(request("https://www.googleapis.com/drive/v3/files?q=$q&fields=files(id)&spaces=drive",token=token),"Drive")
                val id = found.optJSONArray("files")?.optJSONObject(0)?.optString("id").orEmpty()
                if (id.isBlank()) error("Drive: no hay copia $SYNC_NAME todavía")
                val r = rawRequest("https://www.googleapis.com/drive/v3/files/${enc(id)}?alt=media","GET",token)
                if (r.code !in 200..299) error("Drive HTTP ${r.code}"); r.body
            }
            CloudProvider.BOX -> {
                val token = tokenOrThrow(ctx,p)
                val obj = json(request("https://api.box.com/2.0/search?query=${enc(SYNC_NAME)}&type=file&fields=id,name",token=token),"Box")
                val entries = obj.optJSONArray("entries") ?: JSONArray(); var id = ""
                for (i in 0 until entries.length()) if (entries.getJSONObject(i).optString("name")==SYNC_NAME) id=entries.getJSONObject(i).optString("id")
                if (id.isBlank()) error("Box: no hay copia $SYNC_NAME todavía")
                val r = rawRequest("https://api.box.com/2.0/files/${enc(id)}/content","GET",token)
                if (r.code !in 200..299) error("Box HTTP ${r.code}"); r.body
            }
            CloudProvider.PCLOUD -> {
                val token = tokenOrThrow(ctx,p)
                val host = pcloudHost(ctx)
                val list = json(request("https://$host/listfolder?folderid=0&auth=${enc(token)}"),"pCloud")
                val contents = list.optJSONObject("metadata")?.optJSONArray("contents") ?: JSONArray(); var fileId = 0L
                for (i in 0 until contents.length()) { val e=contents.getJSONObject(i); if (e.optString("name")==SYNC_NAME) fileId=e.optLong("fileid") }
                if (fileId==0L) error("pCloud: no hay copia $SYNC_NAME todavía")
                val linkObj = json(request("https://$host/getfilelink?fileid=$fileId&auth=${enc(token)}"),"pCloud")
                val h = linkObj.optJSONArray("hosts")?.optString(0).orEmpty(); val path = linkObj.optString("path")
                if (h.isBlank() || path.isBlank()) error("pCloud no dio enlace")
                val r = rawRequest("https://$h$path","GET")
                if (r.code !in 200..299) error("pCloud HTTP ${r.code}"); r.body
            }
        }
    }
}
