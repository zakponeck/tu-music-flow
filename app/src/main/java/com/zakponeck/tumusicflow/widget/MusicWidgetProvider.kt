package com.zakponeck.tumusicflow.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.zakponeck.tumusicflow.MainActivity
import com.zakponeck.tumusicflow.R
import com.zakponeck.tumusicflow.data.PlaylistStore
import com.zakponeck.tumusicflow.data.Track
import com.zakponeck.tumusicflow.player.PlayerController

/** Widget de inicio: canción actual y controles sin abrir la app. */
class MusicWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id -> manager.updateAppWidget(id, buildViews(context)) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE -> if (PlayerController.current != null) PlayerController.toggle()
                else openApp(context)
            ACTION_NEXT -> if (PlayerController.current != null) PlayerController.next()
                else openApp(context)
            ACTION_PREVIOUS -> if (PlayerController.current != null) PlayerController.previous()
                else openApp(context)
            ACTION_FAVORITE -> {
                val cur = PlayerController.current
                if (cur == null) openApp(context) else runCatching {
                    val store = PlaylistStore(context)
                    if (store.isFavorite(cur)) store.removeFrom(PlaylistStore.FAVORITES, cur.uri)
                    else store.addFavorite(cur)
                }
            }
            else -> return
        }
        updateAll(context, PlayerController.current, PlayerController.isPlaying)
    }

    private fun openApp(context: Context) {
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
        }
    }

    companion object {
        const val ACTION_TOGGLE = "com.zakponeck.tumusicflow.widget.TOGGLE"
        const val ACTION_NEXT = "com.zakponeck.tumusicflow.widget.NEXT"
        const val ACTION_PREVIOUS = "com.zakponeck.tumusicflow.widget.PREVIOUS"
        const val ACTION_FAVORITE = "com.zakponeck.tumusicflow.widget.FAVORITE"
        private const val PREFS = "tu_music_flow_widget"

        fun updateAll(context: Context, track: Track?, playing: Boolean) {
            val app = context.applicationContext
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("title", track?.title ?: "Tu Music Flow")
                .putString("artist", track?.subtitle ?: "Toca para abrir tu música")
                .putBoolean("playing", playing)
                .putString("artwork", track?.artworkUri.orEmpty())
                .putBoolean("fav", track?.let {
                    runCatching { PlaylistStore(app).isFavorite(it) }.getOrDefault(false)
                } ?: false)
                .apply()
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, MusicWidgetProvider::class.java))
            ids.forEach { id -> manager.updateAppWidget(id, buildViews(app)) }
        }

        private fun buildViews(context: Context): RemoteViews {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val views = RemoteViews(context.packageName, R.layout.widget_music)
            views.setTextViewText(R.id.widgetTitulo, prefs.getString("title", "Tu Music Flow"))
            views.setTextViewText(
                R.id.widgetArtista,
                prefs.getString("artist", "Toca para abrir tu música")
            )
            views.setTextViewText(
                R.id.widgetPlay,
                if (prefs.getBoolean("playing", false)) "⏸" else "▶"
            )
            val open = PendingIntent.getActivity(
                context, 10,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetRaiz, open)
            views.setOnClickPendingIntent(R.id.widgetAnterior, broadcast(context, ACTION_PREVIOUS, 11))
            views.setOnClickPendingIntent(R.id.widgetPlay, broadcast(context, ACTION_TOGGLE, 12))
            views.setOnClickPendingIntent(R.id.widgetSiguiente, broadcast(context, ACTION_NEXT, 13))
            views.setTextViewText(R.id.widgetFavorito,
                if (prefs.getBoolean("fav", false)) "❤" else "🤍")
            views.setOnClickPendingIntent(R.id.widgetFavorito, broadcast(context, ACTION_FAVORITE, 14))
            // Portada pequeña decodificada; si falla queda el logo.
            val art = prefs.getString("artwork", "").orEmpty()
            if (art.isNotBlank()) runCatching {
                val bmp = context.contentResolver.openInputStream(android.net.Uri.parse(art))?.use { input ->
                    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
                    android.graphics.BitmapFactory.decodeStream(input, null, opts)
                }
                if (bmp != null) views.setImageViewBitmap(R.id.widgetPortada, bmp)
            }
            return views
        }

        private fun broadcast(context: Context, action: String, requestCode: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context, requestCode,
                Intent(context, MusicWidgetActions::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }
}

/** Acciones del widget en receptor NO exportado: otra app no puede pausar/saltar. */
class MusicWidgetActions : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MusicWidgetProvider().onReceive(context, intent)
    }
}
