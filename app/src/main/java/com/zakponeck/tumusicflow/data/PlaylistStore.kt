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
                        isRadio = o.optBoolean("isRadio")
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
                        .put("isRadio", t.isRadio)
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
}
