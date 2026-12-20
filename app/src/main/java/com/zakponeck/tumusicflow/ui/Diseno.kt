package com.zakponeck.tumusicflow.ui

import android.graphics.drawable.GradientDrawable

/**
 * Sistema de diseño único de Tu Music Flow (v1.30, prioridad de Brandon:
 * "diseño consistente"). Una sola escala para pantallas, menús, ajustes,
 * hojas y reproductor; los estilos elegibles (inicio/menú, temas,
 * personalización tipo Poweramp) siguen mandando sobre esta base.
 *
 * Espaciado: 4 / 8 / 12 / 16 / 20 dp.
 * Radios: chip 16, tarjeta/panel 20, hoja/diálogo 24, portada 12.
 * Tipografía (sp, antes de la escala de texto del usuario):
 * 11 mini, 12 chip, 13 cuerpo, 15 fila, 17 sección, 20 título, 22 app.
 */
object Diseno {
    const val ESPACIO_XS = 4
    const val ESPACIO_S = 8
    const val ESPACIO_M = 12
    const val ESPACIO_L = 16
    const val ESPACIO_XL = 20

    const val RADIO_CHIP = 16
    const val RADIO_TARJETA = 20
    const val RADIO_HOJA = 24
    const val RADIO_PORTADA = 12

    const val TEXTO_MINI = 11f
    const val TEXTO_CHIP = 12f
    const val TEXTO_CUERPO = 13f
    const val TEXTO_FILA = 15f
    const val TEXTO_SECCION = 17f
    const val TEXTO_TITULO = 20f
    const val TEXTO_APP = 22f

    /** Color con alfa (0-255) sin tocar el tono del tema. */
    fun conAlfa(color: Int, alfa: Int): Int = (color and 0x00FFFFFF) or (alfa shl 24)

    /**
     * Fondo de chip/botón consistente: tinte suave del acento con borde del
     * mismo acento. Se distingue igual sobre el fondo que sobre una tarjeta
     * (antes el botón era del color de la superficie y desaparecía encima).
     */
    fun fondoChip(acento: Int, radioPx: Float, bordePx: Int): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radioPx
            setColor(conAlfa(acento, 0x1F))
            setStroke(bordePx, conAlfa(acento, 0x3D))
        }

    /** Fondo de tarjeta/panel con radio de tarjeta y borde sutil opcional. */
    fun fondoTarjeta(superficie: Int, radioPx: Float): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radioPx
            setColor(superficie)
        }
}
