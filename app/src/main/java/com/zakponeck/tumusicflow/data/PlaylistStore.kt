package com.zakponeck.tumusicflow.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Listas y favoritos guardados solo en el teléfono (SharedPreferences + JSON).
 * Formato propio y simple; sin nube, sin cuenta.
 */
class PlaylistStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("tu_music_flow", Context.MODE_PRIVATE)
    // Caché en memoria: antes cada tracks()/names() reparseaba todo el JSON.
    private var cachedAll: MutableMap<String, MutableList<Track>>? = null
    private var cachedRaw: String? = null
    private var cachedRecents: List<Track>? = null
    private var cachedCounts: Map<String, Int>? = null

    companion object {
        const val FAVORITES = "⭐ Favoritos"
        private const val KEY = "playlists_json"
        private const val RECENTS_KEY = "recents_json"
        private const val COUNTS_KEY = "play_counts_json"
        private const val DESCRIPTIONS_KEY = "playlist_descriptions_json"
        private val TIPOS_AJUSTE: Map<String, String> = mapOf("abrir_reproductor_auto" to "b", "agitar" to "b", "ahorro_bateria" to "b", "alarma_ms" to "l", "audifonos_perfil" to "s", "balance_lr" to "f", "backup_auto" to "b", "backup_auto_fecha" to "l", "barras_siempre_visibles" to "b", "bold_titles" to "b", "botones_forma" to "s", "busquedas_recientes" to "s", "calificaciones" to "s", "cola_inteligente" to "b", "crossfade_sec" to "i", "duracion_min_s" to "i", "eq10_gains" to "s", "eq_cancion_on" to "b", "eq_por_cancion" to "s", "eq10_on" to "b", "eq10_pre" to "f", "eq10_preset" to "s", "eq10_protect" to "b", "eq_bands" to "s", "eq_bass" to "i", "eq_enabled" to "b", "eq_gen_" to "s", "eq_genero_on" to "b", "eq_loudness_mb" to "i", "eq_own_preset" to "s", "eq_param" to "s", "eq_preset" to "i", "eq_reverb" to "i", "eq_reverb_cantidad" to "i", "eq_virt" to "i", "estilo_biblioteca" to "i", "estilo_menu" to "i", "etiquetas_propias" to "s", "fade_play_pause" to "b", "font_name" to "s", "gestos_pantalla_apagada" to "b", "gestos_reproductor" to "b", "icon_pack" to "s", "icon_shape" to "s", "icon_size" to "i", "idioma" to "s", "inicio_estilo" to "i", "inicio_albumes" to "b", "inicio_continuar" to "b", "inicio_mas" to "b", "inicio_mezclas" to "b", "inicio_recientes" to "b", "label_mode" to "s", "lastfm_on" to "b", "lastfm_pendientes" to "s", "lastfm_user" to "s", "lb_on" to "b", "lb_pendientes" to "s", "letra_grande" to "b", "letras_modo" to "s", "lyrics_align" to "s", "lyrics_bg" to "s", "lyrics_bold" to "b", "lyrics_color" to "s", "lyrics_marker" to "s", "lyrics_size" to "f", "lyrics_spacing" to "f", "menu_principal" to "s", "nombre" to "s", "normalize" to "b", "notif_aviso_mostrado" to "b", "notif_permiso_pedido" to "b", "omitir_silencios" to "b", "orden" to "s", "paleta_accent" to "i", "paleta_bg" to "i", "paleta_nombre" to "s", "paleta_soft" to "i", "paleta_surface" to "i", "paleta_text" to "i", "paletas_guardadas" to "s", "pantalla_encendida" to "b", "pantalla_inicial" to "s", "perfil_auto" to "b", "perfil_dispositivo" to "s", "pitch" to "f", "podcast_rss" to "s", "portada_overlay" to "s", "portada_overlay_intensidad" to "i", "portada_tamano" to "s", "portadas" to "b", "pos_" to "i", "radio_buffer" to "i", "radio_historial" to "s", "radio_importada_m3u" to "s", "reanudar_audifonos" to "b", "relink_pendiente" to "b", "reproductor_acento" to "s", "reproductor_animacion" to "s", "reproductor_fondo" to "s", "saltar_final_s" to "i", "saltar_inicio_s" to "i", "sleep_fade_sec" to "i", "speed" to "f", "sub_" to "s", "tema" to "s", "text_scale" to "f", "titulos_izquierda" to "b", "ultima_cola_aleatorio" to "b", "ultima_cola_indice" to "i", "ultima_cola_posicion" to "i", "ultima_cola_repetir" to "s", "ultima_cola_uris" to "s", "usb_bitperfect" to "b", "video_modo" to "s", "video_ratio" to "s", "video_zoom" to "f", "vis_modo" to "i", "vis_permiso_pedido" to "b", "perfil_uso" to "s", "vol_limite" to "i", "vol_limite_solo_aud" to "b", "alarma_fundido_s" to "i", "listas_reglas" to "s", "nav_orden" to "s", "nav_ocultas" to "s", "sync_solo_wifi" to "b", "sync_auto" to "b", "backup_auto_intervalo" to "s")
    }

    // nombre -> lista de Track serializados
    @Synchronized
    private fun loadAll(): MutableMap<String, MutableList<Track>> {
        // Otra instancia (servicio/Auto) pudo guardar: si el JSON cambio,
        // reparsear; si no, cache. Evita favoritos viejos en Wear/Auto.
        val rawNow = prefs.getString(KEY, null)
        val cache = cachedAll
        if (cache != null && rawNow == cachedRaw) return cache
        val raw = rawNow ?: run {
            val empty: MutableMap<String, MutableList<Track>> =
                mutableMapOf(FAVORITES to mutableListOf())
            cachedAll = empty
            return empty
        }
        val map = mutableMapOf<String, MutableList<Track>>()
        runCatching {
            val root = JSONObject(raw)
            root.keys().forEach { name ->
              runCatching {
                val arr = root.getJSONArray(name)
                val list = mutableListOf<Track>()
                for (i in 0 until arr.length()) {
                    list += trackFromJson(arr.getJSONObject(i))
                }
                map[name] = list
              }
            }
        }
        if (FAVORITES !in map) map[FAVORITES] = mutableListOf()
        cachedAll = map; cachedRaw = raw
        return map
    }

    @Synchronized
    private fun saveAll(map: Map<String, List<Track>>) {
        val root = JSONObject()
        for ((name, tracks) in map) {
            val arr = JSONArray()
            for (t in tracks) {
                arr.put(
                    JSONObject()
                        .put("id", t.id).put("title", t.title)
                        .put("artist", t.artist).put("album", t.album)
                        .put("durationMs", t.durationMs).put("uri", t.uri)
                        .put("isRadio", t.isRadio).put("albumId", t.albumId)
                        .put("mimeType", t.mimeType).put("sizeBytes", t.sizeBytes)
                        .put("year", t.year).put("trackNumber", t.trackNumber)
                        .put("genre", t.genre).put("bitrate", t.bitrate).put("folder", t.folder)
                    .put("isVideo", t.isVideo).put("width", t.width).put("height", t.height).put("composer", t.composer)
                        .put("fileName", t.fileName).put("cloudProvider", t.cloudProvider)
                )
            }
            root.put(name, arr)
        }
        val raw = root.toString()
        prefs.edit().putString(KEY, raw).apply()
        cachedRaw = raw
        cachedAll = map.mapValues { it.value.toMutableList() }.toMutableMap()
    }

    fun names(): List<String> = loadAll().keys.sortedWith(
        compareByDescending<String> { it == FAVORITES }.thenBy { it.lowercase() }
    )

    fun tracks(name: String): List<Track> = loadAll()[name]?.toList().orEmpty()

    private var cachedDescriptions: Map<String, String>? = null
    private var cachedDescriptionsRaw: String? = null

    /** Descripciones propias de cada lista, guardadas solo en el teléfono. */
    @Synchronized
    fun description(name: String): String {
        val raw = prefs.getString(DESCRIPTIONS_KEY, "{}") ?: "{}"
        if (cachedDescriptions == null || raw != cachedDescriptionsRaw) {
            cachedDescriptionsRaw = raw
            cachedDescriptions = runCatching {
                val obj = JSONObject(raw)
                obj.keys().asSequence().associateWith { obj.optString(it) }
            }.getOrDefault(emptyMap())
        }
        return cachedDescriptions?.get(name).orEmpty()
    }

    fun setDescription(name: String, description: String) {
        val obj = runCatching { JSONObject(prefs.getString(DESCRIPTIONS_KEY, "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        val clean = description.trim().take(500)
        if (clean.isBlank()) obj.remove(name) else obj.put(name, clean)
        prefs.edit().putString(DESCRIPTIONS_KEY, obj.toString()).apply()
        cachedDescriptions = null; cachedDescriptionsRaw = null
    }

    fun create(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        val map = loadAll()
        if (clean in map) return false
        map[clean] = mutableListOf()
        saveAll(map)
        return true
    }

    /** Agrega sin duplicar por uri. Devuelve true si sí se agregó. */
    fun add(playlist: String, track: Track): Boolean {
        val map = loadAll()
        val list = map.getOrPut(playlist) { mutableListOf() }
        if (list.any { it.uri == track.uri }) return false
        list += track
        saveAll(map)
        return true
    }

    /**
     * Crea una lista importada sin pisar una existente: si el nombre ya está,
     * usa "Nombre (importada)", "Nombre (importada 2)"… Devuelve el nombre
     * final o null si no traía canciones. Sin duplicados por uri.
     */
    fun createImported(name: String, tracks: List<Track>, description: String = ""): String? {
        val limpias = tracks.distinctBy { it.uri }.take(10000)
        if (limpias.isEmpty()) return null
        val base = name.trim().take(120).ifBlank { "Lista importada" }
        val map = loadAll()
        var final = base
        if (final in map) {
            final = "$base (importada)"
            var n = 2
            while (final in map) { final = "$base (importada $n)"; n++ }
        }
        map[final] = limpias.toMutableList()
        saveAll(map)
        if (description.isNotBlank()) setDescription(final, description)
        return final
    }

    fun addFavorite(track: Track): Boolean = add(FAVORITES, track)
    fun isFavorite(track: Track): Boolean = loadAll()[FAVORITES]?.any { it.uri == track.uri } == true

    /** Quita una canción de una lista (o de Favoritos). */
    fun removeFrom(playlist: String, uri: String): Boolean {
        val map = loadAll()
        val removed = map[playlist]?.removeAll { it.uri == uri } == true
        if (removed) saveAll(map)
        return removed
    }

    /** Renombra una lista propia (Favoritos no). Falla si el nombre ya existe. */
    fun renamePlaylist(old: String, new: String): Boolean {
        val clean = new.trim()
        if (clean.isEmpty() || old == FAVORITES) return false
        val map = loadAll()
        if (old !in map || (clean != old && clean in map)) return false
        if (clean == old) return true
        val rebuilt = mutableMapOf<String, MutableList<Track>>()
        for ((name, tracks) in map) rebuilt[if (name == old) clean else name] = tracks
        saveAll(rebuilt)
        val desc = description(old)
        if (desc.isNotBlank()) { setDescription(old, ""); setDescription(clean, desc) }
        return true
    }

    /** Borra una lista propia completa (Favoritos no; las canciones no se borran). */
    fun deletePlaylist(name: String): Boolean {
        if (name == FAVORITES) return false
        val map = loadAll()
        if (map.remove(name) == null) return false
        saveAll(map); setDescription(name, "")
        return true
    }

    private fun trackFromJson(o: JSONObject): Track = Track(
        id = o.optString("id"), title = o.optString("title"),
        artist = o.optString("artist"), album = o.optString("album"),
        durationMs = o.optLong("durationMs"), uri = o.optString("uri"),
        isRadio = o.optBoolean("isRadio"), albumId = o.optLong("albumId"),
        mimeType = o.optString("mimeType"), sizeBytes = o.optLong("sizeBytes"),
        year = o.optInt("year"), trackNumber = o.optInt("trackNumber"),
        genre = o.optString("genre"), bitrate = o.optLong("bitrate"),
        folder = o.optString("folder"), isVideo = o.optBoolean("isVideo"),
        width = o.optInt("width"), height = o.optInt("height"),
        composer = o.optString("composer"), fileName = o.optString("fileName"),
        cloudProvider = o.optString("cloudProvider")
    ).normalizado()

    private fun trackJson(t: Track): JSONObject = JSONObject()
        .put("id", t.id).put("title", t.title).put("artist", t.artist)
        .put("album", t.album).put("durationMs", t.durationMs).put("uri", t.uri)
        .put("isRadio", t.isRadio).put("albumId", t.albumId).put("mimeType", t.mimeType)
        .put("sizeBytes", t.sizeBytes).put("year", t.year).put("trackNumber", t.trackNumber)
        .put("genre", t.genre).put("bitrate", t.bitrate).put("folder", t.folder)
        .put("isVideo", t.isVideo).put("width", t.width).put("height", t.height)
        .put("composer", t.composer).put("fileName", t.fileName).put("cloudProvider", t.cloudProvider)

    /** Misma canción aunque cambie su id de MediaStore: título, duración (±1.5 s) y tamaño. */
    private fun sameFile(a: Track, b: Track): Boolean {
        if (a.isVideo != b.isVideo) return false
        if (a.title.trim().lowercase() != b.title.trim().lowercase()) return false
        if (a.durationMs > 0 && b.durationMs > 0 && kotlin.math.abs(a.durationMs - b.durationMs) > 1500) return false
        if (a.sizeBytes > 0 && b.sizeBytes > 0 && a.sizeBytes != b.sizeBytes) return false
        return true
    }

    /**
     * Tras restaurar una copia (o reinstalar / cambiar de teléfono) los ids de MediaStore
     * guardados pueden apuntar a otro archivo o a ninguno. Re-vincula listas, recientes y
     * conteos con los archivos reales del teléfono. Devuelve cuántas canciones se corrigieron.
     */
    fun relink(files: List<Track>): Int {
        if (files.isEmpty()) return 0
        val byUri = files.associateBy { it.uri }
        val remap = HashMap<String, String>()
        fun resolve(t: Track): Track? {
            if (t.isRadio) return null
            val same = byUri[t.uri]
            if (same != null && sameFile(same, t)) return null
            val match = files.firstOrNull { sameFile(it, t) } ?: return null
            if (match.uri == t.uri) return null
            remap[t.uri] = match.uri
            return match
        }
        val map = loadAll()
        var fixed = 0
        val rebuilt = mutableMapOf<String, MutableList<Track>>()
        for ((name, list) in map) {
            val out = mutableListOf<Track>()
            for (t in list) {
                val m = resolve(t)
                if (m != null) fixed++
                val chosen = m ?: t
                if (out.none { it.uri == chosen.uri }) out += chosen
            }
            rebuilt[name] = out
        }
        val newRecents = recents().map { resolve(it) ?: it }.distinctBy { it.uri }
        if (remap.isEmpty()) return 0
        saveAll(rebuilt)
        val arr = JSONArray()
        newRecents.forEach { arr.put(trackJson(it)) }
        prefs.edit().putString(RECENTS_KEY, arr.toString()).apply()
        cachedRecents = newRecents
        val counts = HashMap<String, Int>()
        for ((uri, n) in playCounts()) {
            val key = remap[uri] ?: uri
            counts[key] = (counts[key] ?: 0) + n
        }
        val obj = JSONObject()
        counts.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(COUNTS_KEY, obj.toString()).apply()
        cachedCounts = counts
        return fixed
    }

    /** Quita un archivo borrado de todas las listas, favoritos y recientes. */
    fun removeTrack(uri: String) {
        val map = loadAll()
        var changed = false
        for ((_, list) in map) if (list.removeAll { it.uri == uri }) changed = true
        if (changed) saveAll(map)
        val rec = recents().filter { it.uri != uri }
        if (rec.size != recents().size) {
            val arr = JSONArray()
            rec.forEach { t ->
                arr.put(JSONObject().put("id", t.id).put("title", t.title).put("artist", t.artist)
                    .put("album", t.album).put("durationMs", t.durationMs).put("uri", t.uri)
                    .put("isRadio", t.isRadio).put("albumId", t.albumId).put("mimeType", t.mimeType)
                    .put("sizeBytes", t.sizeBytes).put("year", t.year).put("trackNumber", t.trackNumber)
                    .put("genre", t.genre).put("bitrate", t.bitrate).put("folder", t.folder)
                    .put("isVideo", t.isVideo).put("width", t.width).put("height", t.height).put("composer", t.composer)
                        .put("fileName", t.fileName).put("cloudProvider", t.cloudProvider))
            }
            prefs.edit().putString(RECENTS_KEY, arr.toString()).apply()
            cachedRecents = rec
        }
        val counts = playCounts().toMutableMap()
        cachedCounts = null
        if (counts.remove(uri) != null) {
            val obj = JSONObject(); counts.forEach { (k, v) -> obj.put(k, v) }
            prefs.edit().putString(COUNTS_KEY, obj.toString()).apply()
        }
    }

    /** Refresca título/carpeta guardados tras renombrar o mover el archivo. */
    fun updateTrack(track: Track) {
        val map = loadAll(); var changed = false
        for ((name, list) in map) {
            for (i in list.indices) if (list[i].uri == track.uri) { list[i] = track; changed = true }
            map[name] = list
        }
        if (changed) saveAll(map)
        if (recents().any { it.uri == track.uri }) addRecent(track)
    }

    // Recientes para la pantalla de inicio (máx. 12, sin duplicar).
fun addRecent(track: Track) {
    val list = recents().toMutableList()
    cachedRecents = null
    list.removeAll { it.uri == track.uri }
    list.add(0, track)
    val arr = JSONArray()
    list.take(12).forEach { t ->
        arr.put(JSONObject().put("id", t.id).put("title", t.title).put("artist", t.artist)
            .put("album", t.album).put("durationMs", t.durationMs).put("uri", t.uri)
            .put("isRadio", t.isRadio).put("albumId", t.albumId).put("mimeType", t.mimeType)
            .put("sizeBytes", t.sizeBytes).put("year", t.year).put("trackNumber", t.trackNumber)
            .put("genre", t.genre).put("bitrate", t.bitrate).put("folder", t.folder)
            .put("isVideo", t.isVideo).put("width", t.width).put("height", t.height).put("composer", t.composer)
                        .put("fileName", t.fileName).put("cloudProvider", t.cloudProvider))
    }
    prefs.edit().putString(RECENTS_KEY, arr.toString()).apply()
    cachedRecents = list.take(12)
}

fun recents(): List<Track> {
    cachedRecents?.let { return it }
    val raw = prefs.getString(RECENTS_KEY, null) ?: return emptyList()
    val out = mutableListOf<Track>()
    runCatching {
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out += trackFromJson(o)
        }
    }
    cachedRecents = out
    return out
}

    /**
     * Copia v2: listas, recientes, conteos y ajustes de la app.
     * Los ajustes van con tipo para restaurarlos tal cual (tema, efectos…).
     */
    /** Claves que nunca salen en copia/sync ni entran al importar (PIN incluido). */
    private fun esSecreto(k: String): Boolean {
        val l = k.lowercase()
        return l == "lb_token" || l == "iptv_url_fuentes" || l == "ultimo_crash" || l == "errores_historial" || l.startsWith("oauth_") || l.startsWith("pin_") ||
            l.contains("token") || l.contains("secret") || l.contains("password") ||
            l.startsWith("lastfm_api") || l.startsWith("lastfm_shared") || l.startsWith("lastfm_session") || l.startsWith("lastfm_auth") || l.contains("_hash") || l.startsWith("auth_") || l.contains("api_key")
    }

    /** Tipo esperado por clave de ajuste: una copia mala no puede cambiar tipos ni rangos. */
    private fun tipoAjuste(k: String): String? = when {
        k.startsWith("eq_gen_") -> "s"
        k.startsWith("pos_") -> "i"
        k.startsWith("nube_sync_") -> "s"
        else -> TIPOS_AJUSTE[k]
    }

    /**
     * Pista lista para salir en copia/sync: sin credenciales ni tokens en
     * URI/id/logo. Los canales IPTV no viajan (su URL suele llevar usuario
     * y contraseña): al restaurar se reimporta la lista propia.
     */
    private fun trackJsonExportable(o: JSONObject): JSONObject? {
        if (BackupUrl.esCanalIptv(o.optBoolean("isRadio"), o.optBoolean("isVideo"))) return null
        val copia = JSONObject(o.toString())
        for (campo in listOf("id", "uri", "album", "title", "artist", "folder", "fileName")) {
            val valor = copia.optString(campo)
            if (valor.contains("://")) copia.put(campo, BackupUrl.sanitizarTexto(valor))
        }
        return copia
    }

    private fun playlistsExportables(raw: String?): String = runCatching {
        val root = JSONObject(raw ?: "{}")
        val out = JSONObject()
        root.keys().forEach { name ->
            val arr = root.optJSONArray(name) ?: return@forEach
            val limpias = JSONArray()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { trackJsonExportable(it) }?.let { limpias.put(it) }
            }
            out.put(name, limpias)
        }
        out.toString()
    }.getOrDefault("{}")

    private fun recentsExportables(raw: String?): String = runCatching {
        val arr = JSONArray(raw ?: "[]")
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { trackJsonExportable(it) }?.let { out.put(it) }
        }
        out.toString()
    }.getOrDefault("[]")

    private fun countsExportables(raw: String?): String = runCatching {
        val obj = JSONObject(raw ?: "{}")
        val out = JSONObject()
        obj.keys().forEach { uri ->
            val limpia = BackupUrl.sanitizar(uri)
            out.put(limpia, out.optInt(limpia) + obj.optInt(uri))
        }
        out.toString()
    }.getOrDefault("{}")

    fun exportJson(): String {
        val settings = JSONObject()
        val sp = appContext.getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
        for ((k, v) in sp.all) {
            if (esSecreto(k) || tipoAjuste(k) == null) continue
            // La última cola es estado del teléfono y puede llevar URLs IPTV
            // o de nube con token: no viaja en copia/sync.
            if (k.startsWith("ultima_cola_")) continue
            val entry = when (v) {
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                // Feeds RSS y radios importadas: URLs sin credenciales/token.
                is String -> JSONObject().put("t", "s")
                    .put("v", if (v.contains("://")) BackupUrl.sanitizarTexto(v) else v)
                else -> null
            }
            if (entry != null) settings.put(k, entry)
        }
        return JSONObject()
            .put("app", "Tu Music Flow").put("version", 2)
            .put("playlists", playlistsExportables(prefs.getString(KEY, "{}")))
            .put("recents", recentsExportables(prefs.getString(RECENTS_KEY, "[]")))
            .put("counts", countsExportables(prefs.getString(COUNTS_KEY, "{}")))
            .put("descriptions", prefs.getString(DESCRIPTIONS_KEY, "{}"))
            .put("listenByMonth", prefs.getString("listen_by_month_json", "{}"))
            .put("playsByYear", prefs.getString("plays_by_year_json", "{}"))
            .put("settings", settings.toString()).toString()
    }

    /** Valida estructura antes de tocar nada: una copia mala no borra lo bueno. */
    fun importJson(raw: String): Boolean = runCatching {
        val o = JSONObject(raw); require(o.optString("app") == "Tu Music Flow")
        val playlistsRaw = o.optString("playlists", "{}")
        val recentsRaw = o.optString("recents", "[]")
        val countsRaw = o.optString("counts", "{}")
        val descriptionsRaw = o.optString("descriptions", "{}")
        require(raw.length <= 20_000_000)
        val playlists = JSONObject(playlistsRaw)
        require(playlists.length() <= 200)
        playlists.keys().forEach { name ->
            val arr = playlists.getJSONArray(name)
            require(arr.length() <= 10000)
            for (i in 0 until arr.length()) {
                val t = arr.getJSONObject(i)
                require(t.optString("uri").isNotBlank() && t.has("title"))
            }
        }
        val recents = JSONArray(recentsRaw)
        require(recents.length() <= 1000)
        for (i in 0 until recents.length()) require(recents.getJSONObject(i).optString("uri").isNotBlank())
        val counts = JSONObject(countsRaw)
        counts.keys().forEach { require(counts.opt(it) is Number) }
        val descriptions = JSONObject(descriptionsRaw)
        descriptions.keys().forEach { require(descriptions.opt(it) is String) }
        val settingsRaw = o.optString("settings", "")
        val settings = if (settingsRaw.isBlank()) null else JSONObject(settingsRaw)
        val listenByMonthRaw = o.optString("listenByMonth", "{}")
        val playsByYearRaw = o.optString("playsByYear", "{}")
        JSONObject(listenByMonthRaw); JSONObject(playsByYearRaw)
        prefs.edit().putString("listen_by_month_json", listenByMonthRaw)
            .putString("plays_by_year_json", playsByYearRaw)
            .putString(KEY, playlistsRaw)
            .putString(RECENTS_KEY, recentsRaw)
            .putString(COUNTS_KEY, countsRaw)
            .putString(DESCRIPTIONS_KEY, descriptionsRaw).apply()
        cachedAll = null; cachedRecents = null; cachedCounts = null
        if (settings != null) {
            val sp = appContext.getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
            val editor = sp.edit()
            settings.keys().forEach { k ->
                if (esSecreto(k)) return@forEach
                val e = settings.optJSONObject(k) ?: return@forEach
                val tipo = tipoAjuste(k) ?: return@forEach
                if (e.optString("t") != tipo) return@forEach
                if (tipo == "f" && !e.optDouble("v").isFinite()) return@forEach
                if (tipo == "s" && e.optString("v").length > 200000) return@forEach
                when (tipo) {
                    "b" -> editor.putBoolean(k, e.optBoolean("v"))
                    "i" -> editor.putInt(k, e.optInt("v").let { v -> when (k) {
                        "estilo_menu" -> v.coerceIn(0, 6)
                        "estilo_biblioteca", "inicio_estilo" -> v.coerceIn(0, 3)
                        "vol_limite" -> v.coerceIn(0, 100)
                        "alarma_fundido_s" -> v.coerceIn(0, 120)
                        "vis_modo" -> v.coerceIn(0, 8)
                        "portada_overlay_intensidad" -> v.coerceIn(0, 2)
                        "icon_size" -> v.coerceIn(24, 96)
                        "crossfade_sec", "sleep_fade_sec" -> v.coerceIn(0, 120)
                        "radio_buffer" -> v.coerceIn(0, 2)
                        "paleta_bg", "paleta_surface", "paleta_text", "paleta_soft", "paleta_accent" -> v
                        else -> v.coerceIn(-100000, 100000)
                    } })
                    "l" -> editor.putLong(k, e.optLong("v"))
                    "f" -> editor.putFloat(k, e.optDouble("v").toFloat().let { v -> when (k) {
                        "text_scale" -> v.coerceIn(0.7f, 1.6f)
                        "speed", "pitch" -> v.coerceIn(0.5f, 2f)
                        "video_zoom" -> v.coerceIn(1f, 4f)
                        "eq10_pre" -> v.coerceIn(-12f, 12f)
                        "balance_lr" -> v.coerceIn(-1f, 1f)
                        else -> v.coerceIn(-100f, 100f)
                    } })
                    "s" -> editor.putString(k, if (k == "menu_principal" && e.optString("v") !in listOf("grupos", "lista")) "grupos" else e.optString("v"))
                }
            }
            editor.apply()
        }
        true
    }.getOrDefault(false)

    // Conteo local para "Más reproducidas" (solo en el teléfono).
    fun incrementPlay(track: Track) {
        if (track.isRadio || track.isVideo) return
        val counts = playCounts().toMutableMap()
        counts[track.uri] = (counts[track.uri] ?: 0) + 1
        val obj = JSONObject()
        counts.entries.sortedByDescending { it.value }.take(500).forEach { obj.put(it.key, it.value) }
        prefs.edit().putString(COUNTS_KEY, obj.toString()).apply()
        cachedCounts = null; notePlayYear()
    }

    /** Tiempo real escuchado desde v1.1.0, solo en el teléfono. */
    fun addListenMs(ms: Long) {
        if (ms <= 0L) return
        val total = prefs.getLong("listen_ms_total", 0L) + ms
        prefs.edit().putLong("listen_ms_total", total)
            .putLong("listen_last_ms", System.currentTimeMillis()).apply()
        val ym = java.time.YearMonth.now().toString()
        val yearObj = runCatching { JSONObject(prefs.getString("listen_by_month_json", "{}") ?: "{}") }.getOrDefault(JSONObject())
        yearObj.put(ym, yearObj.optLong(ym) + ms)
        prefs.edit().putString("listen_by_month_json", yearObj.toString()).apply()
        markListenDay()
    }

    private fun markListenDay() {
        val today = java.time.LocalDate.now().toString()
        val days = (prefs.getString("dias_escucha", "") ?: "").split(",").filter { it.isNotBlank() }
        if (days.lastOrNull() == today) return
        prefs.edit().putString("dias_escucha", (days + today).takeLast(400).joinToString(",")).apply()
    }

    /** Días seguidos escuchando: (racha actual, mejor racha). Solo en el teléfono. */
    fun listenStreak(): Pair<Int, Int> {
        val set = (prefs.getString("dias_escucha", "") ?: "").split(",").filter { it.isNotBlank() }
            .mapNotNull { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }.toSortedSet()
        if (set.isEmpty()) return 0 to 0
        var d = java.time.LocalDate.now()
        if (d !in set) d = d.minusDays(1)
        var current = 0
        while (d in set) { current++; d = d.minusDays(1) }
        var best = 0; var run = 0; var prev: java.time.LocalDate? = null
        for (x in set) { run = if (prev != null && prev.plusDays(1) == x) run + 1 else 1; best = maxOf(best, run); prev = x }
        return current to best
    }

    fun listenMsTotal(): Long = prefs.getLong("listen_ms_total", 0L)

    fun playCounts(): Map<String, Int> {
        cachedCounts?.let { return it }
        val raw = prefs.getString(COUNTS_KEY, null) ?: return emptyMap()
        val out = mutableMapOf<String, Int>()
        runCatching {
            val obj = JSONObject(raw)
            obj.keys().forEach { out[it] = obj.optInt(it) }
        }
        cachedCounts = out
        return out
    }

    /** Minutos escuchados por mes "2026-12" -> ms. Empieza en v1.13.0. */
    fun listenByMonth(): Map<String, Long> {
        val obj = runCatching { JSONObject(prefs.getString("listen_by_month_json", "{}") ?: "{}") }.getOrDefault(JSONObject())
        val out = sortedMapOf<String, Long>()
        obj.keys().forEach { out[it] = obj.optLong(it) }
        return out
    }
    /** Reproducciones por año "2026" -> conteo. Empieza en v1.13.0. */
    fun playsByYear(): Map<String, Int> {
        val obj = runCatching { JSONObject(prefs.getString("plays_by_year_json", "{}") ?: "{}") }.getOrDefault(JSONObject())
        val out = sortedMapOf<String, Int>()
        obj.keys().forEach { out[it] = obj.optInt(it) }
        return out
    }
    fun notePlayYear() {
        val y = java.time.LocalDate.now().year.toString()
        val obj = runCatching { JSONObject(prefs.getString("plays_by_year_json", "{}") ?: "{}") }.getOrDefault(JSONObject())
        obj.put(y, obj.optInt(y) + 1)
        prefs.edit().putString("plays_by_year_json", obj.toString()).apply()
    }
}
