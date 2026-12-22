package com.zakponeck.tumusicflow.core

/** Alto del marco de video sin rango vacío en horizontal/pantallas bajas. */
object VideoLayout {
    fun height(widthPx: Int, ratio: Float, minPx: Int, maxPx: Int): Int {
        val safeRatio = if (ratio.isFinite() && ratio > 0f) ratio else 16f / 9f
        val safeMin = minPx.coerceAtLeast(1)
        val safeMax = maxPx.coerceAtLeast(safeMin)
        return (widthPx.coerceAtLeast(1) / safeRatio).toInt().coerceIn(safeMin, safeMax)
    }

    /** Ciclo del botón en pantalla completa: ajustar → recortar → estirar. */
    fun nextMode(current: String?): String = when (current) {
        "AJUSTAR" -> "LLENAR"
        "LLENAR" -> "ESTIRAR"
        else -> "AJUSTAR"
    }
}
