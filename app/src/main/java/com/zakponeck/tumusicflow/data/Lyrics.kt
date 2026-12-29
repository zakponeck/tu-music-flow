package com.zakponeck.tumusicflow.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** Letra local sincronizada (.lrc) o texto plano importado por el usuario. */
data class LyricWord(val timeMs: Long, val text: String)
data class LyricLine(val timeMs: Long, val text: String, val words: List<LyricWord> = emptyList())

object Lyrics {
    private val stamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetTag = Regex("""(?i)\[offset:\s*([+-]?\d+)]""")
    // Enhanced LRC karaoke: <mm:ss.xx>palabra, solo archivo local importado.
    private val wordStamp = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")

    fun parse(raw: String): List<LyricLine> {
        val clean = raw.removePrefix("\uFEFF")
        val offset = (offsetTag.find(clean)?.groupValues?.get(1)?.toLongOrNull() ?: 0L).coerceIn(-3_600_000L, 3_600_000L)
        val out = mutableListOf<LyricLine>()
        clean.lineSequence().forEach { line ->
            val matches = stamp.findAll(line).toList()
            if (matches.isEmpty()) return@forEach
            val rawText = line.replace(stamp, "").trim()
            val text = rawText.replace(wordStamp, "").replace(Regex("\\s+"), " ").trim()
            if (text.isBlank()) return@forEach
            val words = mutableListOf<LyricWord>()
            val wm = wordStamp.findAll(rawText).toList()
            wm.forEachIndexed { wi, w ->
                val start = w.range.last + 1
                val end = wm.getOrNull(wi + 1)?.range?.first ?: rawText.length
                val word = rawText.substring(start, end).trim()
                if (word.isNotBlank() && w.groupValues[2].toLong() < 60L) {
                    val fracRaw = w.groupValues[3]
                    val frac = when (fracRaw.length) { 0 -> 0L; 1 -> fracRaw.toLong()*100L; 2 -> fracRaw.toLong()*10L; else -> fracRaw.take(3).toLong() }
                    words += LyricWord(((w.groupValues[1].toLong()*60L + w.groupValues[2].toLong())*1000L + frac + offset).coerceAtLeast(0L), word)
                }
            }
            val valid = matches.filter { it.groupValues[2].toLong() < 60L }
            fun stampMs(m: MatchResult): Long {
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val fracRaw = m.groupValues[3]
                val frac = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 100L
                    2 -> fracRaw.toLong() * 10L
                    else -> fracRaw.take(3).toLong()
                }
                return ((min * 60L + sec) * 1000L + frac + offset).coerceAtLeast(0L)
            }
            val firstMs = valid.firstOrNull()?.let { stampMs(it) } ?: 0L
            valid.forEach { m ->
                val lineMs = stampMs(m)
                // Estribillo repetido [00:10][01:10]<00:10.5>palabra: las
                // palabras karaoke se desplazan con cada repetición, antes
                // la segunda vuelta resaltaba con los tiempos de la primera.
                val shifted = if (lineMs == firstMs || words.isEmpty()) words
                    else words.map { it.copy(timeMs = (it.timeMs + (lineMs - firstMs)).coerceAtLeast(0L)) }
                out += LyricLine(lineMs, text, shifted)
            }
        }
        if (out.isNotEmpty()) return out.sortedBy { it.timeMs }
        // .txt/.lrc sin tiempos: letra completa, sin sincronía. Se quitan las
        // etiquetas de metadatos ([ti:], [ar:], [offset:]…) pero se conservan
        // marcadores de sección como [Coro] o [Verso 1], que antes se perdían.
        val meta = Regex("""^\[(ti|ar|al|au|by|offset|length|re|ve|id|hash|sign):.*]$""", RegexOption.IGNORE_CASE)
        return clean.lineSequence()
            // Sellos inválidos tipo [00:99] no se muestran como texto de la letra.
            .map { it.replace(stamp, "").replace(wordStamp, "").trim() }
            .filter { it.isNotBlank() && !meta.matches(it) }
            .mapIndexed { i, text -> LyricLine(i.toLong(), text) }
            .toList()
    }

    fun isSynchronized(lines: List<LyricLine>): Boolean =
        lines.size > 1 && lines.last().timeMs > 1000L

    /**
     * Busca un .lrc local con el mismo título (y variantes artista-título)
     * preferentemente en la misma carpeta de la canción. No usa internet.
     */
    fun findLocal(context: Context, track: Track): String? {
        // Solo biblioteca local: un episodio RSS no tiene .lrc junto al archivo.
        if (track.isRadio || track.isVideo || track.isStreamHttp) return null
        val candidates = listOf(
            "${track.title}.lrc",
            "${track.artist} - ${track.title}.lrc",
            "${track.title} - ${track.artist}.lrc"
        ).map { it.lowercase() }.toSet()
        val collection = MediaStore.Files.getContentUri("external")
        val projection = mutableListOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME
        )
        if (Build.VERSION.SDK_INT >= 29) {
            projection += MediaStore.Files.FileColumns.RELATIVE_PATH
        }
        var best: Pair<Int, Uri>? = null
        runCatching {
            context.contentResolver.query(
                collection, projection.toTypedArray(),
                "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?",
                arrayOf("%.lrc"), null
            )?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val nameCol = c.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val pathCol = if (Build.VERSION.SDK_INT >= 29) {
                    c.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
                } else -1
                while (c.moveToNext()) {
                    val name = if (nameCol >= 0) c.getString(nameCol).orEmpty() else ""
                    if (name.lowercase() !in candidates) continue
                    val path = if (pathCol >= 0) c.getString(pathCol).orEmpty().trim('/') else ""
                    val score = when {
                        path.equals(track.folder.trim('/'), ignoreCase = true) -> 0
                        path.isBlank() -> 2
                        else -> 1
                    }
                    val uri = Uri.withAppendedPath(collection, c.getLong(idCol).toString())
                    if (best == null || score < best!!.first) best = score to uri
                    if (score == 0) break
                }
            }
        }
        val uri = best?.second ?: return null
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                // Tope real: un .lrc gigante no se lee entero ni se recorta
                // a medias (antes, lleno el tope, seguía leyendo y tirando
                // hasta el final del archivo).
                TextoLimitado.leer(input, 512 * 1024)
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
