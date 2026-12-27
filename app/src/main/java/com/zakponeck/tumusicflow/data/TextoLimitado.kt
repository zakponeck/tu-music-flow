package com.zakponeck.tumusicflow.data

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Lectura de texto con tope real durante la lectura.
 *
 * Antes varias rutas hacían readText() entero y luego take(n): el recorte
 * llegaba tarde, porque una respuesta enorme ya había entrado completa a
 * memoria y podía cerrar la app. Aquí se corta en cuanto se supera el tope.
 */
object TextoLimitado {
    /** Devuelve el texto UTF-8 o null si supera [maxBytes] (no lee de más). */
    fun leer(input: InputStream, maxBytes: Int): String? {
        if (maxBytes < 0) return null
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /**
     * Bytes con tope real durante la lectura: null si supera [maxBytes],
     * sin haber leído la entrada entera. Para entradas ZIP de respaldo:
     * antes zip.readBytes() metía la entrada completa en memoria y el
     * tope de 30 MB se comprobaba DESPUÉS, así que una entrada gigante
     * (bomba ZIP) tumbaba la app antes de llegar a la comprobación.
     */
    fun leerBytes(input: InputStream, maxBytes: Int): ByteArray? {
        if (maxBytes < 0) return null
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Igual que [leer] pero con cadena vacía en vez de null. */
    fun leerOEmpty(input: InputStream?, maxBytes: Int): String =
        input?.use { leer(it, maxBytes) }.orEmpty()
}
