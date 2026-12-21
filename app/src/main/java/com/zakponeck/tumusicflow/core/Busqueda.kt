package com.zakponeck.tumusicflow.core

import java.text.Normalizer

/** Búsqueda local tolerante: acentos, mayúsculas y orden de palabras. */
object Busqueda {
    private val marcas = Regex("\\p{Mn}+")
    private val separadores = Regex("[^\\p{L}\\p{N}]+")

    fun normalizar(texto: String): String =
        Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD).replace(marcas, "")

    fun tokens(consultaNormalizada: String): List<String> =
        consultaNormalizada.split(separadores).filter { it.isNotBlank() }

    /**
     * Todas las palabras deben aparecer, aunque estén en otro orden o
     * separadas por artista/álbum/carpeta. Así "cancion artista" encuentra
     * igual que "artista cancion" (antes exigía la frase exacta).
     */
    fun coincide(textoNormalizado: String, consultaNormalizada: String): Boolean {
        val partes = tokens(consultaNormalizada)
        return partes.isNotEmpty() && partes.all { textoNormalizado.contains(it) }
    }
}
