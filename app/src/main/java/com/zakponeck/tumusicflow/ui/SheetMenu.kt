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
    private val style: String = "hoja"
) {
    private val compact = style == "compacto"
    private val rounded = style == "flotante" || style == "centro"
    private val dialog = Dialog(context, R.style.Theme_TuMusicFlow_Sheet)
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val animated = mutableListOf<View>()

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()
    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    /** Cierra la hoja (para encadenar otra hoja o un diálogo). */
    fun dismiss() = dialog.dismiss()

    fun title(title: String, subtitle: String? = null): SheetMenu {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(2), dp(20), dp(8))
        }
        col.addView(TextView(context).apply {
            text = title; setTextColor(cText); textSize = 20f
            setTypeface(null, Typeface.BOLD)
        })
        if (!subtitle.isNullOrBlank()) col.addView(TextView(context).apply {
            text = subtitle; setTextColor(cSoft); textSize = 13f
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
                    outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                }
            }
            clipToOutline = true
        }
        ArtworkLoader.load(context, track, art, 168)
        row.addView(art)
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14) }
        }
        col.addView(TextView(context).apply {
            text = track.title; setTextColor(cText); textSize = 17f
            setTypeface(null, Typeface.BOLD); maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        col.addView(TextView(context).apply {
            text = track.subtitle; setTextColor(cSoft); textSize = 13f; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        row.addView(col)
        body.addView(row); animated += row
        return this
    }

    fun section(label: String): SheetMenu {
        body.addView(TextView(context).apply {
            text = label.uppercase(); setTextColor(cAccent); textSize = 11f
            letterSpacing = 0.08f
            setTypeface(null, Typeface.BOLD)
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
            setPadding(dp(20), if (compact) dp(5) else dp(10), dp(20), if (compact) dp(5) else dp(10))
            val tv = TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                setBackgroundResource(tv.resourceId)
            }
            isClickable = true
            isFocusable = true
            contentDescription = listOf(title, subtitle).filter { !it.isNullOrBlank() }.joinToString(". ")
            minimumHeight = if (compact) dp(44) else dp(56)
        }
        val tint = if (danger) Color.parseColor("#EF5350") else cAccent
        row.addView(TextView(context).apply {
            text = icon; textSize = if (compact) 15f else 18f; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(if (compact) dp(32) else dp(40), if (compact) dp(32) else dp(40)).apply { marginEnd = dp(14) }
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(withAlpha(tint, 0x26)) }
        })
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(context).apply {
            text = title; textSize = 16f
            setTextColor(if (danger) Color.parseColor("#EF5350") else cText)
        })
        if (!subtitle.isNullOrBlank() && !compact) col.addView(TextView(context).apply {
            text = subtitle; setTextColor(cSoft); textSize = 12f
        })
        row.addView(col)
        return row
    }

    /** Fila tocable. [trailing] es un texto corto a la derecha (valor o ›). */
    fun item(
        icon: String, title: String, subtitle: String? = null, danger: Boolean = false,
        trailing: String? = null, onClick: () -> Unit
    ): SheetMenu {
        val row = rowBase(icon, title, subtitle, danger)
        if (trailing != null) row.addView(TextView(context).apply {
            text = trailing; setTextColor(cSoft); textSize = 14f
        })
        row.setOnClickListener { dialog.dismiss(); row.post { onClick() } }
        body.addView(row); animated += row
        return this
    }

    /** Fila con interruptor: la hoja sigue abierta al cambiarlo. */
    fun toggle(
        icon: String, title: String, subtitle: String? = null, checked: Boolean,
        onChange: (Boolean) -> Unit
    ): SheetMenu {
        val row = rowBase(icon, title, subtitle, false)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val sw = SwitchCompat(context).apply {
            contentDescription = title
            isChecked = checked
            thumbTintList = ColorStateList(states, intArrayOf(cAccent, cSoft))
            trackTintList = ColorStateList(states, intArrayOf(withAlpha(cAccent, 0x66), withAlpha(cSoft, 0x44)))
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        body.addView(row); animated += row
        return this
    }

    private class MaxHeightScroll(context: Context, private val maxPx: Int) : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.AT_MOST))
        }
    }

    fun show(): Dialog {
        val activity = context as? Activity
        if (activity != null && (activity.isFinishing || activity.isDestroyed)) return dialog
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val r = dp(26).toFloat()
            background = GradientDrawable().apply {
                setColor(cSurface)
                if (rounded) cornerRadius = r else cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(0, dp(10), 0, dp(16))
            // Que las teclas de navegación de 3 botones no tapen la última fila.
            if (!rounded) setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(0, dp(10), 0, dp(16) + insets.systemWindowInsetBottom)
                insets
            }
        }
        val outer = android.widget.FrameLayout(context).apply {
            if (style == "flotante") {
                setPadding(dp(12), 0, dp(12), dp(12))
                setOnApplyWindowInsetsListener { v, insets ->
                    v.setPadding(dp(12), 0, dp(12), dp(12) + insets.systemWindowInsetBottom); insets
                }
            } else if (style == "centro") setPadding(dp(24), dp(24), dp(24), dp(24))
            addView(root, android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(View(context).apply {
            contentDescription = "Cerrar menú"
            isClickable = true
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(10)
            }
            background = GradientDrawable().apply {
                setColor(withAlpha(cSoft, 0x66)); cornerRadius = dp(2).toFloat()
            }
        })
        val scroll = MaxHeightScroll(context, (context.resources.displayMetrics.heightPixels * 0.78f).toInt()).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        root.addView(scroll)
        dialog.setContentView(outer)
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(if (style == "centro") Gravity.CENTER else Gravity.BOTTOM)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.55f)
        }
        dialog.setCanceledOnTouchOutside(true)
        runCatching { dialog.show() }.getOrElse { return dialog }
        // Entrada escalonada de las filas (máximo 10 para no alargar la animación).
        animated.forEachIndexed { i, v ->
            v.alpha = 0f; v.translationY = dp(14).toFloat()
            v.animate().alpha(1f).translationY(0f)
                .setStartDelay(60L + minOf(i, 10) * 28L).setDuration(200).start()
        }
        return dialog
    }
}
