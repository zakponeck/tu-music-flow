package com.zakponeck.tumusicflow.cast

import android.content.Context
import android.net.wifi.WifiManager
import com.zakponeck.tumusicflow.data.Track
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import kotlin.concurrent.thread

/**
 * DLNA / UPnP AVTransport escrito desde cero (sin librerías nuevas):
 * - Descubre televisores/receptores en el Wi-Fi con SSDP (M-SEARCH).
 * - Lee su descripción XML y localiza AVTransport (y RenderingControl).
 * - Envía la pista actual con SetAVTransportURI + Play; el archivo local se
 *   sirve con el mismo mini servidor HTTP local con token (LocalMediaServer).
 * - Controles: play/pausa, stop, buscar ±10 s y volumen si el equipo lo expone.
 *
 * Las peticiones HTTP van por socket crudo a propósito: la política
 * cleartext de la app sigue cerrada para internet y no se debilita por DLNA.
 * Solo se habla con equipos de la red local que respondieron al SSDP.
 */
object DlnaManager {

    data class Device(
        val name: String,
        val udn: String,
        val location: String,
        val avTransportUrl: String,
        val avTransportType: String,
        val renderingUrl: String = "",
        val renderingType: String = "",
        val model: String = ""
    )

    @Volatile var currentDevice: Device? = null
        private set
    @Volatile var currentTitle: String = ""
        private set

    // ---------- descubrimiento SSDP ----------

    fun discover(context: Context, onResult: (List<Device>) -> Unit) {
        val app = context.applicationContext
        thread(isDaemon = true, name = "tmf-dlna-ssdp") {
            val devices = runCatching { discoverBlocking(app) }.getOrDefault(emptyList())
            android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(devices) }
        }
    }

    private fun discoverBlocking(context: Context): List<Device> {
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching {
            wifi?.createMulticastLock("tu-music-flow-dlna")?.apply {
                setReferenceCounted(false); acquire()
            }
        }.getOrNull()
        val locations = linkedSetOf<String>()
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 700
                val group = InetAddress.getByName("239.255.255.250")
                val targets = listOf(
                    "urn:schemas-upnp-org:service:AVTransport:1",
                    "urn:schemas-upnp-org:device:MediaRenderer:1",
                    "urn:schemas-upnp-org:service:AVTransport:2"
                )
                for (st in targets) {
                    val msg = "M-SEARCH * HTTP/1.1\r\n" +
                        "HOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\n" +
                        "ST: $st\r\n" +
                        "USER-AGENT: Android TuMusicFlow/1.20 UPnP/1.0\r\n\r\n"
                    val bytes = msg.toByteArray(Charsets.UTF_8)
                    runCatching { socket.send(DatagramPacket(bytes, bytes.size, group, 1900)) }
                }
                val deadline = System.currentTimeMillis() + 3500
                val buffer = ByteArray(8192)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    val ok = runCatching { socket.receive(packet); true }.getOrDefault(false)
                    if (!ok) continue
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val location = text.lineSequence()
                        .firstOrNull { it.startsWith("LOCATION:", true) }
                        ?.substringAfter(':')?.trim().orEmpty()
                    if (location.startsWith("http://", true) && location.length <= 2000) {
                        locations += location
                    }
                }
            }
        } finally {
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
        val devices = mutableListOf<Device>()
        for (location in locations.take(24)) {
            val device = runCatching { describe(location) }.getOrNull() ?: continue
            if (devices.none { it.udn == device.udn || it.location == device.location }) {
                devices += device
            }
        }
        return devices.sortedBy { it.name.lowercase() }
    }

    private fun tag(block: String, name: String): String =
        Regex("<$name(?:\\s[^>]*)?>(.*?)</$name>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(block)?.groupValues?.get(1)?.let { xmlUnescape(it) }.orEmpty()

    private fun describe(location: String): Device? {
        val (code, xml) = httpRequest(location, "GET", null, emptyMap()) ?: return null
        if (code !in 200..299 || xml.isBlank()) return null
        val base = tag(xml, "URLBase").ifBlank { location }
        var avUrl = ""; var avType = ""; var rcUrl = ""; var rcType = ""
        Regex("<service(?:\\s[^>]*)?>(.*?)</service>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(xml).forEach { m ->
                val block = m.groupValues[1]
                val type = tag(block, "serviceType")
                val control = tag(block, "controlURL")
                if (control.isBlank()) return@forEach
                val resolved = runCatching { URI(base).resolve(control).toString() }.getOrNull() ?: return@forEach
                when {
                    type.contains(":AVTransport:", true) && avUrl.isBlank() -> { avUrl = resolved; avType = type }
                    type.contains(":RenderingControl:", true) && rcUrl.isBlank() -> { rcUrl = resolved; rcType = type }
                }
            }
        if (avUrl.isBlank()) return null
        // Solo red local: el control debe ser http y no salir a internet.
        if (!avUrl.startsWith("http://", true)) return null
        val name = tag(xml, "friendlyName").ifBlank { "Equipo DLNA" }.take(80)
        val model = listOf(tag(xml, "manufacturer"), tag(xml, "modelName"))
            .filter { it.isNotBlank() }.joinToString(" ").take(80)
        return Device(name, tag(xml, "UDN").ifBlank { location }, location,
            avUrl, avType, rcUrl, rcType, model)
    }

    // ---------- envío y controles ----------

    /** Envía la pista al equipo. onResult(ok, mensaje) en el hilo principal. */
    fun send(context: Context, device: Device, track: Track, onResult: (Boolean, String) -> Unit) {
        val app = context.applicationContext
        thread(isDaemon = true, name = "tmf-dlna-send") {
            val result = runCatching {
                if (track.isCloud) error("Las canciones de nube no se pueden enviar por DLNA (necesitan tu sesión). Descárgala offline primero.")
                val url: String
                val mime: String
                if (track.uri.startsWith("http://", true) || track.uri.startsWith("https://", true)) {
                    url = track.uri
                    mime = track.mimeType.ifBlank { if (track.isVideo) "video/mp4" else "audio/mpeg" }
                } else {
                    url = LocalMediaServer.urlPara(app, track)
                        ?: error("No se pudo servir el archivo local: revisa que estés en Wi-Fi (no datos móviles)")
                    mime = track.mimeType.ifBlank { if (track.isVideo) "video/mp4" else "audio/mpeg" }
                }
                soap(device.avTransportUrl, device.avTransportType, "SetAVTransportURI",
                    "<InstanceID>0</InstanceID><CurrentURI>${xmlEscape(url)}</CurrentURI>" +
                        "<CurrentURIMetaData>${xmlEscape(didl(track, url, mime))}</CurrentURIMetaData>")
                Thread.sleep(300)
                soap(device.avTransportUrl, device.avTransportType, "Play",
                    "<InstanceID>0</InstanceID><Speed>1</Speed>")
                currentDevice = device
                currentTitle = track.title
                true to "Enviado por DLNA 📺 ${track.title} → ${device.name}"
            }.getOrElse { false to (it.message ?: "El equipo DLNA no aceptó la pista") }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(result.first, result.second) }
        }
    }

    fun playPause(onResult: (Boolean, String) -> Unit) {
        val device = currentDevice ?: run { onResult(false, "Primero envía algo por DLNA"); return }
        thread(isDaemon = true, name = "tmf-dlna-ctl") {
            val result = runCatching {
                val info = soap(device.avTransportUrl, device.avTransportType, "GetTransportInfo",
                    "<InstanceID>0</InstanceID>")
                val state = tag(info, "CurrentTransportState").uppercase()
                if (state.contains("PLAYING")) {
                    soap(device.avTransportUrl, device.avTransportType, "Pause", "<InstanceID>0</InstanceID>")
                    true to "DLNA en pausa ⏸"
                } else {
                    soap(device.avTransportUrl, device.avTransportType, "Play",
                        "<InstanceID>0</InstanceID><Speed>1</Speed>")
                    true to "DLNA reproduciendo ▶"
                }
            }.getOrElse { false to (it.message ?: "No respondió el equipo DLNA") }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(result.first, result.second) }
        }
    }

    fun stop(onResult: (Boolean, String) -> Unit) {
        val device = currentDevice ?: run { onResult(false, "Primero envía algo por DLNA"); return }
        thread(isDaemon = true, name = "tmf-dlna-stop") {
            val result = runCatching {
                soap(device.avTransportUrl, device.avTransportType, "Stop", "<InstanceID>0</InstanceID>")
                currentDevice = null; currentTitle = ""
                LocalMediaServer.detener()
                true to "DLNA detenido ⏹"
            }.getOrElse { false to (it.message ?: "No respondió el equipo DLNA") }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(result.first, result.second) }
        }
    }

    /** Busca ±segundos desde la posición que reporta el equipo. */
    fun seekBy(deltaSec: Long, onResult: (Boolean, String) -> Unit) {
        val device = currentDevice ?: run { onResult(false, "Primero envía algo por DLNA"); return }
        thread(isDaemon = true, name = "tmf-dlna-seek") {
            val result = runCatching {
                val info = soap(device.avTransportUrl, device.avTransportType, "GetPositionInfo",
                    "<InstanceID>0</InstanceID>")
                val actual = parseRelTime(tag(info, "RelTime"))
                val destino = (actual + deltaSec).coerceAtLeast(0)
                soap(device.avTransportUrl, device.avTransportType, "Seek",
                    "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>${formatRelTime(destino)}</Target>")
                true to "DLNA en ${formatRelTime(destino)}"
            }.getOrElse { false to (it.message ?: "Este equipo no deja buscar por DLNA") }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(result.first, result.second) }
        }
    }

    fun volumeBy(delta: Int, onResult: (Boolean, String) -> Unit) {
        val device = currentDevice ?: run { onResult(false, "Primero envía algo por DLNA"); return }
        if (device.renderingUrl.isBlank()) { onResult(false, "Este equipo no expone volumen DLNA"); return }
        thread(isDaemon = true, name = "tmf-dlna-vol") {
            val result = runCatching {
                val info = soap(device.renderingUrl, device.renderingType, "GetVolume",
                    "<InstanceID>0</InstanceID><Channel>Master</Channel>")
                val actual = tag(info, "CurrentVolume").toIntOrNull() ?: 20
                val destino = (actual + delta).coerceIn(0, 100)
                soap(device.renderingUrl, device.renderingType, "SetVolume",
                    "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>$destino</DesiredVolume>")
                true to "Volumen DLNA: $destino"
            }.getOrElse { false to (it.message ?: "No se pudo cambiar el volumen DLNA") }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(result.first, result.second) }
        }
    }

    // ---------- SOAP / HTTP crudo (solo LAN) ----------

    private fun soap(controlUrl: String, serviceType: String, action: String, args: String): String {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:$action xmlns:u=\"$serviceType\">$args</u:$action></s:Body></s:Envelope>"
        val (code, response) = httpRequest(controlUrl, "POST", body, mapOf(
            "Content-Type" to "text/xml; charset=\"utf-8\"",
            "SOAPACTION" to "\"$serviceType#$action\""
        )) ?: error("Sin respuesta del equipo DLNA")
        if (code !in 200..299) {
            val detalle = tag(response, "errorDescription").ifBlank { tag(response, "faultstring") }
            error(if (detalle.isNotBlank()) "DLNA: $detalle" else "DLNA rechazó $action (HTTP $code)")
        }
        return response
    }

    private fun didl(track: Track, url: String, mime: String): String {
        val clase = if (track.isVideo) "object.item.videoItem" else "object.item.audioItem.musicTrack"
        val dur = if (track.durationMs > 0) " duration=\"${formatRelTime(track.durationMs / 1000)}\"" else ""
        val size = if (track.sizeBytes > 0) " size=\"${track.sizeBytes}\"" else ""
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>${xmlEscape(track.title)}</dc:title>" +
            (if (track.artist.isNotBlank()) "<upnp:artist>${xmlEscape(track.artist)}</upnp:artist>" else "") +
            (if (track.album.isNotBlank()) "<upnp:album>${xmlEscape(track.album)}</upnp:album>" else "") +
            "<upnp:class>$clase</upnp:class>" +
            "<res protocolInfo=\"http-get:*:$mime:*\"$dur$size>${xmlEscape(url)}</res>" +
            "</item></DIDL-Lite>"
    }

    private fun formatRelTime(sec: Long): String {
        val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
        return "%d:%02d:%02d".format(h, m, s)
    }

    private fun parseRelTime(text: String): Long {
        val parts = text.trim().split(":").mapNotNull { it.substringBefore('.').toLongOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            1 -> parts[0]
            else -> 0L
        }
    }

    private fun xmlEscape(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    private fun xmlUnescape(s: String): String = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&").trim()

    /** HTTP/1.1 mínimo por socket: GET descripción y POST SOAP, con topes. */
    private fun httpRequest(
        url: String, method: String, body: String?, headers: Map<String, String>
    ): Pair<Int, String>? = runCatching {
        val uri = URI(url)
        require(uri.scheme.equals("http", true)) { "solo http LAN" }
        val host = uri.host ?: return@runCatching null
        val port = if (uri.port > 0) uri.port else 80
        val path = (uri.rawPath?.ifBlank { "/" } ?: "/") +
            (if (uri.rawQuery.isNullOrBlank()) "" else "?${uri.rawQuery}")
        Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(host, port), 3000)
            socket.soTimeout = 6000
            val out = socket.getOutputStream()
            val bodyBytes = body?.toByteArray(Charsets.UTF_8)
            val head = buildString {
                append("$method $path HTTP/1.1\r\n")
                append("Host: $host:$port\r\n")
                append("User-Agent: TuMusicFlow/1.20 UPnP/1.0\r\n")
                append("Connection: close\r\n")
                headers.forEach { (k, v) -> append("$k: $v\r\n") }
                if (bodyBytes != null) append("Content-Length: ${bodyBytes.size}\r\n")
                append("\r\n")
            }
            out.write(head.toByteArray(Charsets.UTF_8))
            if (bodyBytes != null) out.write(bodyBytes)
            out.flush()

            val input = socket.getInputStream()
            val headerBytes = ByteArrayOutputStream()
            var state = 0 // busca \r\n\r\n
            while (headerBytes.size() < 65536) {
                val b = input.read()
                if (b < 0) break
                headerBytes.write(b)
                state = when {
                    state == 0 && b == '\r'.code -> 1
                    state == 1 && b == '\n'.code -> 2
                    state == 2 && b == '\r'.code -> 3
                    state == 3 && b == '\n'.code -> 4
                    else -> if (b == '\r'.code) 1 else 0
                }
                if (state == 4) break
            }
            val headerText = headerBytes.toString(Charsets.UTF_8.name())
            val code = headerText.lineSequence().firstOrNull()
                ?.split(" ")?.getOrNull(1)?.toIntOrNull() ?: return@runCatching null
            val lower = headerText.lowercase()
            val chunked = lower.contains("transfer-encoding:") && lower.contains("chunked")
            val contentLength = Regex("content-length:\\s*(\\d+)", RegexOption.IGNORE_CASE)
                .find(headerText)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
            val bodyOut = ByteArrayOutputStream()
            if (chunked) {
                while (bodyOut.size() < 1_048_576) {
                    var line = ""
                    while (!line.endsWith("\r\n") && line.length < 128) {
                        val b = input.read(); if (b < 0) break
                        line += b.toChar()
                    }
                    val size = line.trim().substringBefore(';').toIntOrNull(16) ?: break
                    if (size <= 0) break
                    var left = size
                    val buf = ByteArray(8192)
                    while (left > 0) {
                        val read = input.read(buf, 0, minOf(buf.size, left))
                        if (read <= 0) break
                        bodyOut.write(buf, 0, read); left -= read
                    }
                    input.read(); input.read() // CRLF del chunk
                }
            } else {
                val buf = ByteArray(8192)
                var left = if (contentLength >= 0) minOf(contentLength, 1_048_576L) else 1_048_576L
                while (left > 0) {
                    val read = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (read <= 0) break
                    bodyOut.write(buf, 0, read); left -= read
                }
            }
            code to bodyOut.toString(Charsets.UTF_8.name())
        }
    }.getOrNull()
}
