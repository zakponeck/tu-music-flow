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

    fun safeZipEntry(name: String): Boolean =
        name == "backup.json" || name == "listas.m3u" || name == "estadisticas.csv" ||
            (name.startsWith("letras/") && name.endsWith(".lrc") && !name.contains("..") &&
                name.count { it == '/' } == 1)
}
