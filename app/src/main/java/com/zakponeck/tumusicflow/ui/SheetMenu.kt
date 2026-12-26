package com.zakponeck.tumusicflow.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.zakponeck.tumusicflow.R
import com.zakponeck.tumusicflow.data.ArtworkLoader
import com.zakponeck.tumusicflow.data.Track

/**
 * Hoja inferior propia de Tu Music Flow para menús y ajustes: sube desde abajo con
 * esquinas redondeadas, filas con ícono, secciones, interruptores y entrada escalonada.
 * Sin librerías extra (solo AppCompat); código y diseño originales.
 */
class SheetMenu(
    private val context: Context,
    private val cSurface: Int,
    private val cText: Int,
    private val cSoft: Int,
    private val cAccent: Int,
    /** 0 hoja, 1 compacto, 2 tarjetas, 3 minimalista, 4 angular oscuro, 5 cristal, 6 tonal suave. */
    private val style: Int = 0,
    private val iconPack: String = "clasico",
    private val iconShape: String = "circulo",
    private val iconSizeDp: Int = 40,
    private val labelMode: String = "ambos",
    private val textScale: Float = 1f,
    private val fontName: String = "normal",
    private val boldTitles: Boolean = false
) {
    private val dialog = Dialog(context, R.style.Theme_TuMusicFlow_Sheet)
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val animated = mutableListOf<View>()
    /** Una sola acción por hoja: doble toque o dos filas a la vez no disparan dos. */
    private var accionDisparada = false
    /** Ya se avisó a la compuerta que esta hoja empezó a cerrarse. */
    private var cierreNotificado = false
    /** dismiss() antes de que la apertura encolada ocurra: ya no debe abrirse. */
    private var aperturaCancelada = false
    /** Aviso extra al cerrar, sin pisar el listener de la compuerta. */
    private var alCerrarExtra: (() -> Unit)? = null

    /** Registra un aviso al cerrar la hoja (no reemplaza la compuerta). */
    fun onClose(accion: () -> Unit): SheetMenu { alCerrarExtra = accion; return this }
    private val handler = Handler(Looper.getMainLooper())

    /**
     * Cierra la hoja y encadena [accion] a que el cierre TERMINE (animación
     * de salida acabada), no al siguiente frame. Abrir la siguiente hoja o
     * diálogo mientras la actual aún salía era la causa de los cierres al
     * tocar menús en cadena.
     */
    private fun cerrarYDespues(accion: () -> Unit) {
        if (accionDisparada) return
        accionDisparada = true
        if (!cierreNotificado) {
            cierreNotificado = true
            CompuertaHojas.gate.empiezaCierre {
                val a = context as? Activity
                if (a == null || (!a.isFinishing && !a.isDestroyed)) accion()
            }
            programarFinCierre()
        }
        dialog.dismiss()
    }

    /** Cuando la animación de salida acaba, la compuerta suelta lo encolado. */
    private fun programarFinCierre() {
        handler.postDelayed({
            CompuertaHojas.gate.alTerminarCierre().forEach { it() }
        }, CompuertaHojas.CIERRE_MS)
    }

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()
    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    /** Respuesta táctil visible (ripple) sin tapar el fondo de tarjeta. */
    private fun ripple(radiusDp: Int): RippleDrawable {
        val mask = GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat(); setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(withAlpha(cAccent, 0x40)), null, mask)
    }

    private fun typeface(bold: Boolean = false): Typeface {
        val base = when (fontName) {
            "serif" -> Typeface.SERIF; "mono" -> Typeface.MONOSPACE; else -> Typeface.DEFAULT
        }
        return Typeface.create(base, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    /** Packs propios básicos: símbolos dibujados con texto, sin recursos de otra app.
     *  Los mapas viven en el companion: antes se creaban tres mapas nuevos por
     *  cada fila de cada hoja, trabajo inútil al abrir menús largos. */
    private fun packedIcon(icon: String): String {
        if (iconPack == "clasico") return icon
        return when (iconPack) {
            "neon" -> NEON[icon] ?: icon; "retro" -> RETRO[icon] ?: NEON[icon] ?: icon
            "minimal" -> MINIMAL[icon] ?: icon; else -> icon
        }
    }

    /** Cierra la hoja (para encadenar otra hoja o un diálogo). Si su apertura
     *  aún estaba en cola esperando otro cierre, se cancela y no aparece. */
    fun dismiss() {
        aperturaCancelada = true
        if (dialog.isShowing) dialog.dismiss()
    }

    fun title(title: String, subtitle: String? = null): SheetMenu {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(2), dp(20), dp(8))
        }
        col.addView(TextView(context).apply {
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            text = Idioma.t(title); setTextColor(cText); textSize = Diseno.TEXTO_TITULO * textScale
            typeface = typeface(true); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.08f)
        })
        if (!subtitle.isNullOrBlank()) col.addView(TextView(context).apply {
            text = Idioma.t(subtitle); setTextColor(cSoft); textSize = Diseno.TEXTO_CUERPO * textScale; typeface = typeface(); maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.12f)
        })
        body.addView(col); animated += col
        return this
    }

    /** Cabecera con portada, título y datos de la canción. */
    fun trackHeader(track: Track): SheetMenu {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(10))
        }
        val art = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(Diseno.RADIO_PORTADA).toFloat())
                }
            }
            clipToOutline = true
        }
        art.contentDescription = null
        art.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        ArtworkLoader.load(context, track, art, 168)
        row.addView(art)
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14) }
        }
        col.addView(TextView(context).apply {
            text = track.title; setTextColor(cText); textSize = Diseno.TEXTO_SECCION * textScale
            typeface = typeface(true); maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        col.addView(TextView(context).apply {
            text = track.subtitle; setTextColor(cSoft); textSize = Diseno.TEXTO_CUERPO * textScale
            typeface = typeface(); maxLines = 2; setLineSpacing(0f, 1.08f)
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        row.addView(col)
        body.addView(row); animated += row
        return this
    }

    fun section(label: String): SheetMenu {
        body.addView(TextView(context).apply {
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            text = Idioma.t(label).uppercase(); setTextColor(cAccent)
            textSize = Diseno.TEXTO_MINI * textScale
            letterSpacing = 0.08f
            typeface = typeface(true)
            setPadding(dp(20), dp(14), dp(20), dp(4))
        })
        return this
    }

    fun divider(): SheetMenu {
        body.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                .apply { setMargins(dp(20), dp(6), dp(20), dp(6)) }
            setBackgroundColor(withAlpha(cSoft, 0x33))
        })
        return this
    }

    private fun rowBase(icon: String, title: String, subtitle: String?, danger: Boolean): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val tarjeta = style == 2 || style >= 4
            setPadding(dp(if (tarjeta) 12 else 20), dp(if (style == 1) 5 else 10),
                dp(if (tarjeta) 12 else 20), dp(if (style == 1) 5 else 10))
            if (tarjeta) {
                background = GradientDrawable().apply {
                    when (style) {
                        // Angular: caja rectangular fina, sin relleno (estilo reproductor de audio clásico).
                        4 -> { cornerRadius = dp(3).toFloat(); setColor(Color.TRANSPARENT)
                               setStroke(dp(1), withAlpha(cSoft, 0x55)) }
                        // Cristal: tarjeta grande translúcida con borde de acento.
                        5 -> { cornerRadius = dp(20).toFloat(); setColor(withAlpha(cText, 0x12))
                               setStroke(dp(1), withAlpha(cAccent, 0x44)) }
                        // Tonal suave: píldora alargada con tinte del acento.
                        6 -> { cornerRadius = dp(32).toFloat(); setColor(withAlpha(cAccent, 0x1C)) }
                        else -> { cornerRadius = dp(Diseno.RADIO_CHIP).toFloat(); setColor(withAlpha(cAccent, 0x14)) }
                    }
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (style == 4) setMargins(dp(10), dp(2), dp(10), dp(2))
                    else setMargins(dp(12), dp(if (style == 6) 3 else 4), dp(12), dp(if (style == 6) 3 else 4))
                }
            }
            if (tarjeta) foreground = ripple(if (style == 6) 32 else Diseno.RADIO_CHIP)
            if (!tarjeta) {
                val tv = TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                    setBackgroundResource(tv.resourceId)
                }
            }
            isClickable = true
            isFocusable = true
            contentDescription = listOf(title, subtitle).filter { !it.isNullOrBlank() }.joinToString(". ")
            minimumHeight = dp(when (style) { 1 -> 48; 4 -> 50; 5 -> 64; 6 -> 60; else -> 56 })
        }
        val tint = if (danger) Color.parseColor("#EF5350") else cAccent
        if (labelMode != "texto") row.addView(TextView(context).apply {
            text = packedIcon(icon)
            textSize = (if (style == 1) 15f else (iconSizeDp.coerceIn(30, 54) * 0.45f)) * textScale
            gravity = Gravity.CENTER; typeface = typeface(boldTitles)
            val side = if (style == 3) 30 else iconSizeDp.coerceIn(30, 54)
            layoutParams = LinearLayout.LayoutParams(dp(side), dp(side))
                .apply { marginEnd = dp(if (style == 3) 8 else 14) }
            if (style == 4) {
                // Angular: icono plano de acento, cuadrado fino.
                setTextColor(tint)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE; cornerRadius = dp(2).toFloat()
                    setColor(Color.TRANSPARENT); setStroke(dp(1), withAlpha(tint, 0x99))
                }
            } else if (style == 5) {
                // Cristal: solo el símbolo con color de acento, sin fondo.
                setTextColor(tint)
            } else if (style == 6) {
                // Tonal: círculo relleno suave sin borde.
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(withAlpha(tint, 0x33))
                }
            } else if (style != 3 && iconShape != "sin_fondo") background = GradientDrawable().apply {
                shape = if (iconShape == "circulo") GradientDrawable.OVAL else GradientDrawable.RECTANGLE
                cornerRadius = when (iconShape) { "cuadrado" -> dp(4).toFloat(); "redondeado" -> dp(14).toFloat(); else -> 0f }
                setColor(withAlpha(tint, 0x26)); setStroke(dp(1), withAlpha(tint, 0x55))
            }
        })
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(context).apply {
            text = Idioma.t(title); textSize = (if (style == 1) 14f else 16f) * textScale
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            typeface = typeface(boldTitles)
            setTextColor(if (danger) Color.parseColor("#EF5350") else cText)
        })
        if (!subtitle.isNullOrBlank()) col.addView(TextView(context).apply {
            text = Idioma.t(subtitle); setTextColor(cSoft); textSize = 12.5f * textScale; typeface = typeface()
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.12f)
        })
        if (labelMode != "icono") row.addView(col)
        return row
    }

    /** Fila tocable. [trailing] es un texto corto a la derecha (valor o ›). */
    fun item(
        icon: String, title: String, subtitle: String? = null, danger: Boolean = false,
        trailing: String? = null, selected: Boolean = false, onClick: () -> Unit
    ): SheetMenu {
        val row = rowBase(icon, title, subtitle, danger)
        row.isSelected = selected
        if (selected) {
            row.contentDescription = listOf(title, subtitle, "seleccionado")
                .filter { !it.isNullOrBlank() }.joinToString(". ")
            if (android.os.Build.VERSION.SDK_INT >= 30) row.stateDescription = "Seleccionado"
        }
        if (selected) {
            row.foreground = ripple(Diseno.RADIO_CHIP)
            row.background = GradientDrawable().apply {
                cornerRadius = dp(Diseno.RADIO_CHIP).toFloat()
                setColor(withAlpha(cAccent, 0x2B)); setStroke(dp(1), withAlpha(cAccent, 0x88))
            }
            (row.layoutParams as? LinearLayout.LayoutParams)?.setMargins(dp(12), dp(3), dp(12), dp(3))
                ?: run { row.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(3), dp(12), dp(3)) } }
        }
        if (trailing != null) row.addView(TextView(context).apply {
            text = trailing; setTextColor(cSoft); textSize = Diseno.TEXTO_CUERPO * textScale
            typeface = typeface(); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.END; setPadding(dp(10), 0, 0, 0)
        })
        row.setOnClickListener {
            row.animate().cancel()
            // La acción espera a que la hoja termine de cerrarse; la guardia
            // de hoja impide que un segundo toque (esta u otra fila) la repita.
            cerrarYDespues(onClick)
        }
        body.addView(row); animated += row
        return this
    }


    /** Cuadrícula de acceso directo: dos tarjetas grandes por fila, sin esconder opciones tras grupos. */
    fun grid(entries: List<Triple<String, String, () -> Unit>>): SheetMenu {
        entries.chunked(2).forEach { pair ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(16), dp(4), dp(16), dp(4))
            }
            pair.forEach { (icon, label, action) ->
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    minimumHeight = dp(76); isClickable = true; isFocusable = true
                    contentDescription = label
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(Diseno.RADIO_CHIP).toFloat()
                        setColor(withAlpha(cAccent, 0x16)); setStroke(dp(1), withAlpha(cAccent, 0x45))
                    }
                    foreground = ripple(Diseno.RADIO_CHIP)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                        marginStart = dp(4); marginEnd = dp(4)
                    }
                    setOnClickListener { cerrarYDespues(action) }
                }
                card.addView(TextView(context).apply {
                    text = packedIcon(icon); textSize = 22f * textScale; gravity = Gravity.CENTER
                    typeface = typeface(true)
                })
                card.addView(TextView(context).apply {
                    text = Idioma.t(label); textSize = 13f * textScale; gravity = Gravity.CENTER
                    setTextColor(cText); typeface = typeface(boldTitles); maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                row.addView(card)
            }
            if (pair.size == 1) row.addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            })
            body.addView(row); animated += row
        }
        return this
    }

    /** Fila con interruptor: la hoja sigue abierta al cambiarlo. */
    fun toggle(
        icon: String, title: String, subtitle: String? = null, checked: Boolean,
        onChange: (Boolean) -> Unit
    ): SheetMenu {
        val row = rowBase(icon, title, subtitle, false)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        fun describir(on: Boolean) {
            row.contentDescription = listOf(title, subtitle,
                if (on) "activado" else "desactivado")
                .filter { !it.isNullOrBlank() }.joinToString(". ")
            row.isSelected = on
        }
        describir(checked)
        val sw = SwitchCompat(context).apply {
            // La fila ya anuncia título y estado; el interruptor no se duplica.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            minimumHeight = dp(48); minimumWidth = dp(48)
            isChecked = checked
            thumbTintList = ColorStateList(states, intArrayOf(cAccent, cSoft))
            trackTintList = ColorStateList(states, intArrayOf(withAlpha(cAccent, 0x66), withAlpha(cSoft, 0x44)))
            setOnCheckedChangeListener { _, on -> describir(on); onChange(on) }
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        body.addView(row); animated += row
        return this
    }

    private class MaxHeightScroll(context: Context) : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            // Alto máximo según orientación actual: si Brandon gira con la
            // hoja abierta, no conserva el alto de vertical ni se sale.
            val metrics = context.resources.displayMetrics
            val fraccion = if (metrics.widthPixels > metrics.heightPixels) 0.92f else 0.78f
            val maxPx = (metrics.heightPixels * fraccion).toInt()
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.AT_MOST))
        }
    }

    fun show(): Dialog {
        // Si otra hoja/diálogo se está cerrando, esta apertura espera en cola
        // a que el cierre termine en vez de abrir encima de la salida.
        if (!CompuertaHojas.gate.pedir { if (!aperturaCancelada) mostrarAhora() }) return dialog
        mostrarAhora()
        return dialog
    }

    private fun mostrarAhora() {
        if (aperturaCancelada || dialog.isShowing) return
        val activity = context as? Activity
        if (activity != null && (activity.isFinishing || activity.isDestroyed)) return
        dialog.setOnDismissListener {
            // Cierre por fuera, asa o Atrás: también pasa por la compuerta,
            // para que lo siguiente no abra durante la animación de salida.
            if (!cierreNotificado) {
                cierreNotificado = true
                CompuertaHojas.gate.empiezaCierre()
                programarFinCierre()
            }
            alCerrarExtra?.invoke()
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val r = dp(Diseno.RADIO_HOJA).toFloat()
            background = GradientDrawable().apply {
                setColor(cSurface); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(0, dp(2), 0, dp(16))
            // Navegación de 3 botones/gestos y cutout lateral en horizontal:
            // que no tapen la última fila ni los bordes de la hoja.
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout())
                v.setPadding(bars.left, dp(2), bars.right, dp(16) + bars.bottom)
                insets
            }
        }
        // Asa visual fina, pero zona tocable de 48 dp: antes eran 4 dp de alto
        // y casi imposible de tocar para cerrar la hoja.
        val asaZona = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            contentDescription = "Cerrar menú"
            isClickable = true; isFocusable = true
            foreground = ripple(24)
            setOnClickListener { dialog.dismiss() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
        }
        asaZona.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4))
            background = GradientDrawable().apply {
                setColor(withAlpha(cSoft, 0x66)); cornerRadius = dp(2).toFloat()
            }
        })
        root.addView(asaZona)
        val scroll = MaxHeightScroll(context).apply {
            isVerticalScrollBarEnabled = false
            isScrollbarFadingEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(body)
        }
        root.addView(scroll)
        dialog.setContentView(root)
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.55f)
        }
        dialog.setCanceledOnTouchOutside(true)
        root.post { ViewCompat.requestApplyInsets(root) }
        runCatching { dialog.show() }.getOrElse { return }
        // Entrada escalonada de las filas (máximo 10 para no alargar la animación).
        animated.forEachIndexed { i, v ->
            v.alpha = 0f; v.translationY = dp(14).toFloat()
            v.animate().alpha(1f).translationY(0f)
                .setStartDelay(60L + minOf(i, 10) * 28L).setDuration(200).start()
        }
    }

    private companion object {
        val NEON: Map<String, String> = mapOf("🏠" to "⌂", "🎵" to "♪", "🗂" to "▦", "⭐" to "★", "📻" to "◉",
            "🎬" to "▶", "⏭" to "≫", "🎸" to "♫", "🎤" to "●", "💿" to "◎", "📁" to "▣",
            "🔥" to "▲", "➕" to "+", "📥" to "↓", "🎚" to "≋", "🌙" to "☾", "📊" to "▥",
            "🎙" to "◍", "🚗" to "▭", "📺" to "▢", "🎨" to "◆", "🧹" to "◇", "ℹ" to "i",
            "⚙" to "⚙", "🔍" to "⌕", "🖼" to "▧", "☰" to "☰", "↕" to "↕", "🔠" to "A",
            "👋" to "☺", "🔄" to "↻", "🏷" to "◇", "✏" to "✎", "🗑" to "×", "💔" to "♡",
            "➖" to "−", "⬆" to "↑", "⬇" to "↓", "▶" to "▶", "⏮" to "≪", "🔀" to "⇄",
            "🔁" to "↺", "🔂" to "①", "⏸" to "Ⅱ", "✓" to "✓", "○" to "○")
        val RETRO: Map<String, String> = mapOf("🏠" to "⌂", "🎵" to "♫", "⭐" to "★", "📻" to "☼", "🎬" to "✦",
            "🎸" to "♬", "🎤" to "♥", "💿" to "◉", "📁" to "✿", "🔥" to "☀", "🎨" to "✿",
            "⚙" to "✧", "🔍" to "⌕", "🌙" to "☾", "📊" to "✦", "🚗" to "♞", "📺" to "▣")
        val MINIMAL: Map<String, String> = mapOf("🏠" to "⌂", "🎵" to "♪", "🗂" to "≡", "⭐" to "★", "📻" to "○",
            "🎬" to "▷", "⏭" to "››", "🎸" to "♩", "🎤" to "○", "💿" to "◎", "📁" to "□",
            "🔥" to "↑", "➕" to "+", "📥" to "↓", "🎚" to "≡", "🌙" to "☾", "📊" to "▥",
            "🎨" to "◐", "🧹" to "◇", "ℹ" to "i", "⚙" to "⚙", "🔍" to "⌕")
    }
}
