package com.zakponeck.tumusicflow.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Música en la nube (Google Drive, OneDrive, etc.) a través del selector de archivos de Android (SAF).
 * No usa cuentas ni claves propias: el usuario elige una carpeta y Android da el acceso.
 */
object CloudRepository {
    private const val PREFS = "tu_music_flow_settings"
    private const val KEY = "nube_arboles"
    private val EXT = setOf("mp3", "m4a", "flac", "ogg", "opus", "wav", "aac", "wma", "mka")

    fun trees(ctx: Context): List<String> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching { JSONArray(raw).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
    }

    private fun saveTrees(ctx: Context, list: List<String>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, JSONArray(list).toString()).apply()
    }

    fun addTree(ctx: Context, uri: Uri) {
        val l = trees(ctx).toMutableList()
        if (uri.toString() !in l) { l += uri.toString(); saveTrees(ctx, l) }
    }

    fun removeTree(ctx: Context, uri: String) {
        saveTrees(ctx, trees(ctx).filter { it != uri })
        runCatching {
            ctx.contentResolver.releasePersistableUriPermission(Uri.parse(uri), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val keep = cached(ctx).filter { !it.id.startsWith("nube:" + uri.hashCode() + ":") }
        writeCache(ctx, keep)
    }

    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "nube_cache.json")

    fun cached(ctx: Context): List<Track> {
        val f = cacheFile(ctx)
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Track(id = o.getString("id"), title = o.getString("title"), artist = o.optString("artist"),
                    uri = o.getString("uri"), mimeType = o.optString("mime"), sizeBytes = o.optLong("size"),
                    folder = o.optString("folder"), fileName = o.optString("file"))
            }
        }.getOrDefault(emptyList())
    }

    private fun writeCache(ctx: Context, list: List<Track>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().put("id", t.id).put("title", t.title).put("artist", t.artist).put("uri", t.uri)
                .put("mime", t.mimeType).put("size", t.sizeBytes).put("folder", t.folder).put("file", t.fileName))
        }
        runCatching { cacheFile(ctx).writeText(arr.toString()) }
    }

    /** Recorre todas las carpetas guardadas y actualiza el caché. Devuelve cuántas canciones encontró. */
    fun rescan(ctx: Context): Int {
        val out = mutableListOf<Track>()
        for (t in trees(ctx)) {
            val tree = Uri.parse(t)
            val root = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: continue
            walk(ctx, tree, t.hashCode(), root, "☁ " + root.substringAfterLast(':').ifBlank { "Nube" }, 0, out)
        }
        writeCache(ctx, out)
        return out.size
    }

    private fun walk(ctx: Context, tree: Uri, treeKey: Int, parentId: String, folder: String, depth: Int, out: MutableList<Track>) {
        if (depth > 8 || out.size >= 8000) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE)
        val dirs = mutableListOf<Pair<String, String>>()
        runCatching {
            ctx.contentResolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2).orEmpty()
                    val size = if (c.isNull(3)) 0L else c.getLong(3)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { dirs += id to name; continue }
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (!mime.startsWith("audio/") && ext !in EXT) continue
                    val base = name.substringBeforeLast('.')
                    val (artist, title) = if (" - " in base) base.substringBefore(" - ").trim() to base.substringAfter(" - ").trim()
                        else "" to base
                    out += Track(id = "nube:$treeKey:$id", title = title.ifBlank { base }, artist = artist,
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                        mimeType = mime, sizeBytes = size, folder = folder, fileName = name)
                }
            }
        }
        for ((id, name) in dirs) walk(ctx, tree, treeKey, id, "$folder/$name", depth + 1, out)
    }
}
