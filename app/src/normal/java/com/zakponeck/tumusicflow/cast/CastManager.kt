package com.zakponeck.tumusicflow.cast

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.mediarouter.app.MediaRouteChooserDialog
import androidx.mediarouter.media.MediaRouteSelector
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.zakponeck.tumusicflow.data.Track

/**
 * Enviar a Chromecast (Cast SDK, receptor por defecto gratis):
 * - Radio: la URL del stream va directo al Chromecast.
 * - Música/video local: el Chromecast no puede leer content://, así que se
 *   sirve el archivo por un mini servidor HTTP en la red local (con rangos
 *   para poder adelantar). Solo escucha mientras se usa Cast.
 */
object CastManager {
    /** true solo en el flavor normal (con Cast SDK); en libre, DLNA cubre TV. */
    val disponible: Boolean = true

    private var appContext: Context? = null
    private var listenerRegistered = false
    private var activityRef: java.lang.ref.WeakReference<Activity>? = null

    fun setupRouteButton(activity: Activity, button: androidx.mediarouter.app.MediaRouteButton) {
        activityRef = java.lang.ref.WeakReference(activity)
        runCatching {
            val ctx = CastContext.getSharedInstance(activity)
            appContext = activity.applicationContext
            registerListener(activity, ctx)
            CastButtonFactory.setUpMediaRouteButton(activity, button)
        }
    }

    fun showPicker(activity: Activity, track: Track?) {
        activityRef = java.lang.ref.WeakReference(activity)
        val castContext = runCatching { CastContext.getSharedInstance(activity) }.getOrNull()
        if (castContext == null) {
            Toast.makeText(activity, "Cast no está disponible en este teléfono", Toast.LENGTH_LONG).show()
            return
        }
        appContext = activity.applicationContext
        registerListener(activity, castContext)
        val session = castContext.sessionManager.currentCastSession
        if (session != null && session.isConnected) {
            if (track == null) {
                Toast.makeText(activity, "Reproduce algo primero y luego envíalo 📺", Toast.LENGTH_LONG).show()
            } else loadOnCast(activity, session, track)
            return
        }
        // Selector de dispositivos Chromecast en la red.
        val selector = MediaRouteSelector.Builder()
            .addControlCategory(
                com.google.android.gms.cast.CastMediaControlIntent.categoryForCast(
                    com.google.android.gms.cast.CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
                )
            ).build()
        runCatching {
            MediaRouteChooserDialog(activity).apply {
                routeSelector = selector
                show()
            }
            Toast.makeText(activity, "Elige tu Chromecast; al conectar se enviará lo que suena 📺",
                Toast.LENGTH_LONG).show()
            pendingTrack = track
        }.onFailure {
            AlertDialog.Builder(activity)
                .setTitle("📺 Chromecast")
                .setMessage("No se pudo abrir el selector. Revisa que el Chromecast y tu teléfono estén en el mismo Wi-Fi.")
                .setPositiveButton("Cerrar", null).show()
        }
    }

    private var pendingTrack: Track? = null

    private fun registerListener(activity: Activity, castContext: CastContext) {
        if (listenerRegistered) return
        listenerRegistered = true
        castContext.sessionManager.addSessionManagerListener(object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(session: CastSession, sessionId: String) {
                val track = pendingTrack ?: com.zakponeck.tumusicflow.player.PlayerController.current
                pendingTrack = null
                val act = activityRef?.get()
                if (track != null && act != null && !act.isFinishing && !act.isDestroyed) loadOnCast(act, session, track)
            }
            override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {}
            override fun onSessionEnded(session: CastSession, error: Int) { LocalMediaServer.detener() }
            override fun onSessionStarting(session: CastSession) {}
            override fun onSessionStartFailed(session: CastSession, error: Int) {
                activityRef?.get()?.let { Toast.makeText(it, "No se pudo conectar al Chromecast", Toast.LENGTH_LONG).show() }
            }
            override fun onSessionEnding(session: CastSession) {}
            override fun onSessionResuming(session: CastSession, sessionId: String) {}
            override fun onSessionResumeFailed(session: CastSession, error: Int) {}
            override fun onSessionSuspended(session: CastSession, reason: Int) {}
        }, CastSession::class.java)
    }

    private fun loadOnCast(activity: Activity, session: CastSession, track: Track) {
        val client = session.remoteMediaClient ?: run {
            Toast.makeText(activity, "Chromecast conectado, pero sin reproductor remoto", Toast.LENGTH_LONG).show()
            return
        }
        val url: String
        val contentType: String
        if (track.isRadio) {
            url = track.uri
            contentType = "audio/mpeg"
        } else {
            val local = LocalMediaServer.urlPara(activity, track)
            if (local == null) {
                Toast.makeText(activity,
                    "No se pudo servir el archivo local: revisa que estés en Wi-Fi (no datos móviles)",
                    Toast.LENGTH_LONG).show()
                return
            }
            url = local
            contentType = track.mimeType.ifBlank { if (track.isVideo) "video/mp4" else "audio/mpeg" }
        }
        val metadata = MediaMetadata(
            if (track.isVideo) MediaMetadata.MEDIA_TYPE_MOVIE else MediaMetadata.MEDIA_TYPE_MUSIC_TRACK
        ).apply {
            putString(MediaMetadata.KEY_TITLE, track.title)
            putString(MediaMetadata.KEY_ARTIST, track.artist.ifBlank { track.subtitle })
            putString(MediaMetadata.KEY_ALBUM_TITLE, track.album)
        }
        val mediaInfo = MediaInfo.Builder(url)
            .setStreamType(if (track.isRadio) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(contentType)
            .setMetadata(metadata)
            .apply { if (track.durationMs > 0) setStreamDuration(track.durationMs) }
            .build()
        val request = MediaLoadRequestData.Builder()
            .setMediaInfo(mediaInfo)
            .setAutoplay(true)
            .build()
        client.load(request).setResultCallback { result ->
            val ok = result.status.isSuccess
            activity.runOnUiThread {
                Toast.makeText(activity,
                    if (ok) "Enviado a Chromecast 📺 ${track.title}"
                    else "El Chromecast no aceptó este formato (códec no compatible)",
                    Toast.LENGTH_LONG).show()
            }
        }
    }
}
