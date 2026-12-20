package com.zakponeck.tumusicflow.cast

import android.content.Context
import android.net.Uri
import com.zakponeck.tumusicflow.data.Track
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Mini servidor HTTP local con token y rangos: sirve el archivo local a
 * Chromecast (flavor normal) y a televisores DLNA/UPnP (ambos flavors,
 * también el libre de F-Droid sin Google Play Services). Solo escucha
 * mientras se usa; el token rota en cada envío.
 */
object LocalMediaServer {
    private var serverSocket: ServerSocket? = null
    private var servedTrack: Track? = null
    private var appContext: Context? = null
    private var castToken: String = ""

    /** URL local con token para DLNA (mismo servidor que Chromecast). */
    fun urlPara(context: Context, track: Track): String? = startServer(context, track)

    fun detener() = stopServer()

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
