package com.zakponeck.tumusicflow.core

import com.zakponeck.tumusicflow.data.Track
import java.text.Normalizer

/** Lógica pura (sin Android) para poder probarla en CI. */
object ReglasYEstadisticas {
    data class Regla(
        val genero: String = "", val etiquetaUris: Set<String>? = null,
        val minEstrellas: Int = 0, val nuncaEscuchadas: Boolean = false,
        val anioDesde: Int = 0
    )

    private fun normalizar(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")

    fun aplicarRegla(tracks: List<Track>, regla: Regla, estrellas: Map<String, Int>,
                     conteos: Map<String, Int>): List<Track> {
        val genero = normalizar(regla.genero.trim())
        return tracks.filter { t ->
            (genero.isBlank() || normalizar(t.genre).contains(genero)) &&
                (regla.minEstrellas <= 0 || (estrellas[t.uri] ?: 0) >= regla.minEstrellas) &&
                (regla.etiquetaUris == null || t.uri in regla.etiquetaUris) &&
                (!regla.nuncaEscuchadas || (conteos[t.uri] ?: 0) == 0) &&
                (regla.anioDesde <= 0 || t.year >= regla.anioDesde)
        }
    }

    fun masEscuchadas(tracks: List<Track>, conteos: Map<String, Int>, limite: Int = 50): List<Track> {
        val porUri = tracks.associateBy { it.uri }
        return conteos.entries.filter { it.value > 0 }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .mapNotNull { porUri[it.key] }.take(limite.coerceAtLeast(0))
    }

    fun topPor(tracks: List<Track>, conteos: Map<String, Int>, limite: Int = 5,
               clave: (Track) -> String): List<Pair<String, Int>> {
        val totales = mutableMapOf<String, Int>()
        tracks.forEach { t ->
            val n = conteos[t.uri] ?: 0
            if (n > 0) {
                val nombre = clave(t).trim().ifBlank { "Sin dato" }
                totales[nombre] = (totales[nombre] ?: 0) + n
            }
        }
        return totales.entries.sortedWith(
            compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
            .take(limite.coerceAtLeast(0)).map { it.key to it.value }
    }
}
