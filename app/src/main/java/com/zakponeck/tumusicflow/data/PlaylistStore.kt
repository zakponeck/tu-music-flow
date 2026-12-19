package com.zakponeck.tumusicflow.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Listas y favoritos guardados solo en el teléfono (SharedPreferences + JSON).
 * Formato propio y simple; sin nube, sin cuenta.
 */
class PlaylistStore(context: Context) {

    private val prefs = context.getSharedPreferences("tu_music_flow", Context.MODE_PRIVATE)

    companion object {
        const val FAVORITES = "⭐ Favoritos"
        private const val KEY = "playlists_json"
        private const val RECENTS_KEY = "recents_json"
        private const val COUNTS_KEY = "play_counts_json"
    }

    // nombre -> lista de Track serializados
    private fun loadAll(): MutableMap<String, MutableList<Track>> {
        val raw = prefs.getString(KEY, null) ?: return mutableMapOf(FAVORITES to mutableListOf())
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
    }

    fun names(): List<String> = loadAll().keys.sortedWith(
        compareByDescending<String> { it == FAVORITES }.thenBy { it.lowercase() }
    )

    fun tracks(name: String): List<Track> = loadAll()[name].orEmpty()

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
}

fun recents(): List<Track> {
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
    return out
}

    fun exportJson(): String = JSONObject()
        .put("app", "Tu Music Flow").put("version", 1)
        .put("playlists", prefs.getString(KEY, "{}"))
        .put("recents", prefs.getString(RECENTS_KEY, "[]"))
        .put("counts", prefs.getString(COUNTS_KEY, "{}")).toString()
    fun importJson(raw: String): Boolean = runCatching {
        val o = JSONObject(raw); require(o.optString("app") == "Tu Music Flow")
        prefs.edit().putString(KEY, o.optString("playlists", "{}"))
            .putString(RECENTS_KEY, o.optString("recents", "[]"))
            .putString(COUNTS_KEY, o.optString("counts", "{}")).apply(); true
    }.getOrDefault(false)

    // Conteo local para "Más reproducidas" (solo en el teléfono).
    fun incrementPlay(track: Track) {
        if (track.isRadio || track.isVideo) return
        val counts = playCounts().toMutableMap()
        counts[track.uri] = (counts[track.uri] ?: 0) + 1
        val obj = JSONObject()
        counts.entries.sortedByDescending { it.value }.take(500).forEach { obj.put(it.key, it.value) }
        prefs.edit().putString(COUNTS_KEY, obj.toString()).apply()
    }

    fun playCounts(): Map<String, Int> {
        val raw = prefs.getString(COUNTS_KEY, null) ?: return emptyMap()
        val out = mutableMapOf<String, Int>()
        runCatching {
            val obj = JSONObject(raw)
            obj.keys().forEach { out[it] = obj.optInt(it) }
        }
        return out
    }
}
