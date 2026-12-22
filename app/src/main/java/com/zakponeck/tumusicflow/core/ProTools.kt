package com.zakponeck.tumusicflow.core

/** Lógica pura del Paquete Pro v1.39: probada en CI, sin Android ni internet. */
object ProTools {
    fun csvCell(value: String): String =
        "\"" + value.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ") + "\""

    fun decade(year: Int): String = if (year in 1900..2100) "${year / 10 * 10}s" else "Sin año"

    fun validRange(startSec: Int, endSec: Int, durationSec: Int): Pair<Int, Int>? {
        if (durationSec <= 0) return null
        val start = startSec.coerceIn(0, durationSec - 1)
        val end = endSec.coerceIn(start + 1, durationSec)
        return if (end - start in 1..600) start to end else null
    }

    fun normalizeGain(peak: Int): Double =
        if (peak <= 0) 1.0 else (30000.0 / peak).coerceIn(0.25, 4.0)

    /** Camelot desde tono español estimado (Do mayor, La menor...). */
    fun camelot(key: String): String? {
        val roots = listOf("Do#", "Re#", "Fa#", "Sol#", "La#", "Do", "Re", "Mi", "Fa", "Sol", "La", "Si")
        val root = roots.firstOrNull { key.startsWith(it) } ?: return null
        val idx = listOf("Do", "Do#", "Re", "Re#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si").indexOf(root)
        val minor = key.contains("menor", true)
        val majorNums = listOf(8, 3, 10, 5, 12, 7, 2, 9, 4, 11, 6, 1)
        val minorNums = listOf(5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10)
        return "${if (minor) minorNums[idx] else majorNums[idx]}${if (minor) "A" else "B"}"
    }

    fun keyDistance(a: String, b: String): Int {
        val ca = camelot(a) ?: return 3; val cb = camelot(b) ?: return 3
        if (ca == cb) return 0
        val na = ca.dropLast(1).toInt(); val nb = cb.dropLast(1).toInt()
        val ring = minOf(kotlin.math.abs(na - nb), 12 - kotlin.math.abs(na - nb))
        return if (ca.last() == cb.last()) ring else ring + 1
    }

    fun djScore(bpmA: Int, bpmB: Int, keyA: String, keyB: String,
                energyA: Int, energyB: Int, targetEnergy: Int, sameGenre: Boolean): Int =
        kotlin.math.abs(bpmA - bpmB) * 2 + keyDistance(keyA, keyB) * 9 +
            kotlin.math.abs(energyB - targetEnergy) / 2 + kotlin.math.abs(energyA - energyB) / 4 +
            if (sameGenre) 0 else 6

    /** Capítulos Podcasting 2.0 JSON sin depender de org.json en pruebas. */
    fun parseChaptersJson(json: String): List<Pair<Long, String>> =
        json.split("\"startTime\"").drop(1).mapNotNull { seg ->
            val sec = seg.substringAfter(':', "").trimStart()
                .takeWhile { it.isDigit() || it == '.' }.toDoubleOrNull() ?: return@mapNotNull null
            val title = seg.substringAfter("\"title\"", "").substringAfter(':', "")
                .trimStart().removePrefix("\"").substringBefore("\"").trim()
            if (sec < 0 || sec > 86400) null
            else (sec * 1000).toLong() to title.ifBlank { "Capítulo" }
        }.distinctBy { it.first }.sortedBy { it.first }.take(200)

    fun senderEntries(m3u: String): List<Pair<String, String>> =
        m3u.lineSequence().mapNotNull { line ->
            if (!line.startsWith("#EXTINF:")) null else {
                val label = line.substringAfter(',', "").trim()
                if (label.isBlank()) null else {
                    val artist = label.substringBefore(" - ", "").trim()
                    val title = label.substringAfter(" - ", label).trim()
                    artist to title
                }
            }
        }.filter { it.second.isNotBlank() }.take(1000).toList()

    fun healthScore(total: Int, missingFields: Int, fieldsPerTrack: Int = 5): Int =
        if (total <= 0) 100 else (100 - missingFields * 100 / (total * fieldsPerTrack)).coerceIn(0, 100)

    fun crossfadeSugerido(bpmA: Int, bpmB: Int, energiaA: Int, energiaB: Int): Int =
        (12 - kotlin.math.abs(bpmA - bpmB) / 4 - kotlin.math.abs(energiaA - energiaB) / 20).coerceIn(3, 12)

    fun capituloActual(capitulos: List<Pair<Long,String>>, posMs: Long): Int =
        capitulos.indexOfLast { it.first <= posMs }

    fun mb(bytes: Long): String = if (bytes < 1024*1024) "${bytes/1024} KB" else "%.1f MB".format(bytes/1048576.0)

    fun safeZipEntry(name: String): Boolean =
        name == "backup.json" || name == "listas.m3u" || name == "estadisticas.csv" ||
            (name.startsWith("letras/") && name.endsWith(".lrc") && !name.contains("..") &&
                name.count { it == '/' } == 1)
}
