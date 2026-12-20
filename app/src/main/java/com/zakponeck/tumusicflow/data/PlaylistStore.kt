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
    private var cachedRecents: List<Track>? = null
    private var cachedCounts: Map<String, Int>? = null

    companion object {
        const val FAVORITES = "⭐ Favoritos"
        private const val KEY = "playlists_json"
        private const val RECENTS_KEY = "recents_json"
        private const val COUNTS_KEY = "play_counts_json"
        private const val DESCRIPTIONS_KEY = "playlist_descriptions_json"
    }

    // nombre -> lista de Track serializados
    private fun loadAll(): MutableMap<String, MutableList<Track>> {
        cachedAll?.let { return it }
        val raw = prefs.getString(KEY, null) ?: run {
            val empty: MutableMap<String, MutableList<Track>> =
                mutableMapOf(FAVORITES to mutableListOf())
            cachedAll = empty
            return empty
        }
        val map = mutableMapOf<String, MutableList<Track>>()
        runCatching {
            val root = JSONObject(raw)
            root.keys().forEach { name ->
                val arr = root.getJSONArray(name)
                val list = mutableListOf<Track>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list += Track(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        album = o.optString("album"),
                        durationMs = o.optLong("durationMs"),
                        uri = o.optString("uri"),
                        isRadio = o.optBoolean("isRadio"),
                        albumId = o.optLong("albumId"), mimeType = o.optString("mimeType"),
                        sizeBytes = o.optLong("sizeBytes"), year = o.optInt("year"),
                        trackNumber = o.optInt("trackNumber"), genre = o.optString("genre"),
                        bitrate = o.optLong("bitrate"), folder = o.optString("folder"),
                        isVideo = o.optBoolean("isVideo"), width = o.optInt("width"), height = o.optInt("height"), composer = o.optString("composer")
                    )
                }
                map[name] = list
            }
        }
        if (FAVORITES !in map) map[FAVORITES] = mutableListOf()
        cachedAll = map
        return map
    }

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
                )
            }
            root.put(name, arr)
        }
        prefs.edit().putString(KEY, root.toString()).apply()
        cachedAll = map.mapValues { it.value.toMutableList() }.toMutableMap()
    }

    fun names(): List<String> = loadAll().keys.sortedWith(
        compareByDescending<String> { it == FAVORITES }.thenBy { it.lowercase() }
    )

    fun tracks(name: String): List<Track> = loadAll()[name]?.toList().orEmpty()

    /** Descripciones propias de cada lista, guardadas solo en el teléfono. */
    fun description(name: String): String = runCatching {
        JSONObject(prefs.getString(DESCRIPTIONS_KEY, "{}") ?: "{}").optString(name)
    }.getOrDefault("")

    fun setDescription(name: String, description: String) {
        val obj = runCatching { JSONObject(prefs.getString(DESCRIPTIONS_KEY, "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        val clean = description.trim().take(500)
        if (clean.isBlank()) obj.remove(name) else obj.put(name, clean)
        prefs.edit().putString(DESCRIPTIONS_KEY, obj.toString()).apply()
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

    private fun trackJson(t: Track): JSONObject = JSONObject()
        .put("id", t.id).put("title", t.title).put("artist", t.artist)
        .put("album", t.album).put("durationMs", t.durationMs).put("uri", t.uri)
        .put("isRadio", t.isRadio).put("albumId", t.albumId).put("mimeType", t.mimeType)
        .put("sizeBytes", t.sizeBytes).put("year", t.year).put("trackNumber", t.trackNumber)
        .put("genre", t.genre).put("bitrate", t.bitrate).put("folder", t.folder)
        .put("isVideo", t.isVideo).put("width", t.width).put("height", t.height)
        .put("composer", t.composer)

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
                    .put("isVideo", t.isVideo).put("width", t.width).put("height", t.height).put("composer", t.composer))
            }
            prefs.edit().putString(RECENTS_KEY, arr.toString()).apply()
            cachedRecents = rec
        }
        val counts = playCounts().toMutableMap()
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
            .put("isVideo", t.isVideo).put("width", t.width).put("height", t.height).put("composer", t.composer))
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
            out += Track(o.optString("id"), o.optString("title"), o.optString("artist"),
                o.optString("album"), o.optLong("durationMs"), o.optString("uri"),
                o.optBoolean("isRadio"), o.optLong("albumId"), o.optString("mimeType"),
                o.optLong("sizeBytes"), o.optInt("year"), o.optInt("trackNumber"),
                o.optString("genre"), o.optLong("bitrate"), o.optString("folder"),
                o.optBoolean("isVideo"), o.optInt("width"), o.optInt("height"), o.optString("composer"))
        }
    }
    cachedRecents = out
    return out
}

    /**
     * Copia v2: listas, recientes, conteos y ajustes de la app.
     * Los ajustes van con tipo para restaurarlos tal cual (tema, efectos…).
     */
    fun exportJson(): String {
        val settings = JSONObject()
        val sp = appContext.getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
        for ((k, v) in sp.all) {
            if (k == "lb_token" || k.startsWith("oauth_") || k.contains("token") || k.contains("secret") || k.contains("password")) continue
            val entry = when (v) {
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                is String -> JSONObject().put("t", "s").put("v", v)
                else -> null
            }
            if (entry != null) settings.put(k, entry)
        }
        return JSONObject()
            .put("app", "Tu Music Flow").put("version", 2)
            .put("playlists", prefs.getString(KEY, "{}"))
            .put("recents", prefs.getString(RECENTS_KEY, "[]"))
            .put("counts", prefs.getString(COUNTS_KEY, "{}"))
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
        val playlists = JSONObject(playlistsRaw)
        playlists.keys().forEach { name ->
            val arr = playlists.getJSONArray(name)
            for (i in 0 until arr.length()) {
                val t = arr.getJSONObject(i)
                require(t.optString("uri").isNotBlank() && t.has("title"))
            }
        }
        val recents = JSONArray(recentsRaw)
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
                if (k == "lb_token" || k.startsWith("oauth_") || k.contains("token") || k.contains("secret") || k.contains("password")) return@forEach
                val e = settings.optJSONObject(k) ?: return@forEach
                if (e.optString("t") == "f" && !e.optDouble("v").isFinite()) return@forEach
                if (e.optString("t") == "s" && e.optString("v").length > 200000) return@forEach
                when (e.optString("t")) {
                    "b" -> editor.putBoolean(k, e.optBoolean("v"))
                    "i" -> editor.putInt(k, e.optInt("v"))
                    "l" -> editor.putLong(k, e.optLong("v"))
                    "f" -> editor.putFloat(k, e.optDouble("v").toFloat())
                    "s" -> editor.putString(k, e.optString("v"))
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
