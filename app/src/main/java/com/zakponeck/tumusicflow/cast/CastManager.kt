package com.zakponeck.tumusicflow.cast

import android.app.Activity
import android.content.Context
import android.net.Uri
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
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Enviar a Chromecast (Cast SDK, receptor por defecto gratis):
 * - Radio: la URL del stream va directo al Chromecast.
 * - Música/video local: el Chromecast no puede leer content://, así que se
 *   sirve el archivo por un mini servidor HTTP en la red local (con rangos
 *   para poder adelantar). Solo escucha mientras se usa Cast.
 */
object CastManager {
    private var serverSocket: ServerSocket? = null
    private var servedTrack: Track? = null
    private var appContext: Context? = null
    private var listenerRegistered = false
    private var activityRef: java.lang.ref.WeakReference<Activity>? = null
    private var castToken: String = ""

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
            override fun onSessionEnded(session: CastSession, error: Int) { stopServer() }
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
            val local = startServer(activity, track)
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

    /** URL local con token para DLNA (mismo servidor que Chromecast). */
    fun localUrlFor(context: Context, track: Track): String? = startServer(context, track)

    fun stopLocalServer() = stopServer()

    private fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()

    /** Mini servidor HTTP local con soporte de rangos (seek en Chromecast). */
    private fun startServer(context: Context, track: Track): String? {
        val ip = localIp() ?: return null
        servedTrack = track
        appContext = context.applicationContext
        if (serverSocket == null || serverSocket?.isClosed == true) {
            val socket = runCatching { ServerSocket(0) }.getOrNull() ?: return null
            serverSocket = socket
            thread(isDaemon = true, name = "tmf-cast-http") {
                while (!socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { handle(client) }
                }
            }
        }
        val port = serverSocket?.localPort ?: return null
        val ext = track.fileName.substringAfterLast('.', if (track.isVideo) "mp4" else "mp3")
            .lowercase().filter { it.isLetterOrDigit() }.take(5).ifBlank { "mp3" }
        castToken = java.util.UUID.randomUUID().toString().replace("-", "")
        return "http://$ip:$port/$castToken/media.$ext"
    }

    private fun stopServer() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        servedTrack = null
        castToken = ""
    }

    private fun handle(client: Socket) {
        runCatching {
            client.use { socket ->
                socket.soTimeout = 30_000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val requestLine = reader.readLine() ?: return
                // Solo el Chromecast con el token de esta sesión; nadie más en el Wi-Fi.
                val path = requestLine.split(" ").getOrNull(1).orEmpty()
                if (castToken.isBlank() || !path.startsWith("/$castToken/")) {
                    socket.getOutputStream().write("HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n".toByteArray())
                    return
                }
                var rangeStart = 0L
                var rangeEnd = -1L
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) break
                    if (line.startsWith("Range:", true)) {
                        val m = Regex("bytes=(\\d+)-(\\d*)").find(line)
                        if (m != null) {
                            rangeStart = m.groupValues[1].toLongOrNull() ?: 0L
                            rangeEnd = m.groupValues[2].toLongOrNull() ?: -1L
                        }
                    }
                }
                val track = servedTrack ?: return
                val ctx = appContext ?: return
                val uri = Uri.parse(track.uri)
                val total = track.sizeBytes.takeIf { it > 0 }
                    ?: ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                val out = socket.getOutputStream()
                val mime = track.mimeType.ifBlank { if (track.isVideo) "video/mp4" else "audio/mpeg" }
                if (total > 0 && rangeStart >= total) {
                    out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush(); return
                }
                val end = if (rangeEnd >= 0 && total > 0) minOf(rangeEnd, total - 1)
                          else if (total > 0) total - 1 else -1L
                val length = if (total > 0) end - rangeStart + 1 else -1L
                val headOnly = requestLine.startsWith("HEAD")
                val header = buildString {
                    if (rangeStart > 0 && total > 0) {
                        append("HTTP/1.1 206 Partial Content\r\n")
                        append("Content-Range: bytes $rangeStart-$end/$total\r\n")
                    } else append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: $mime\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    if (length > 0) append("Content-Length: $length\r\n")
                    append("Access-Control-Allow-Origin: *\r\n")
                    append("transferMode.dlna.org: Streaming\r\n")
                    append("contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray())
                if (!headOnly) {
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        var porSaltar = rangeStart
                        while (porSaltar > 0) {
                            val saltado = input.skip(porSaltar)
                            if (saltado <= 0) { if (input.read() < 0) break; porSaltar-- } else porSaltar -= saltado
                        }
                        val buffer = ByteArray(64 * 1024)
                        var remaining = length
                        while (true) {
                            val toRead = if (remaining > 0) minOf(buffer.size.toLong(), remaining).toInt()
                                         else buffer.size
                            val read = input.read(buffer, 0, toRead)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            if (remaining > 0) {
                                remaining -= read
                                if (remaining <= 0) break
                            }
                        }
                    }
                }
                out.flush()
            }
        }
    }
}
