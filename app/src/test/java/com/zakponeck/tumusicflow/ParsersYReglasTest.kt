package com.zakponeck.tumusicflow

import com.zakponeck.tumusicflow.core.ReglasYEstadisticas
import com.zakponeck.tumusicflow.core.Busqueda
import com.zakponeck.tumusicflow.core.PlaybackMath
import com.zakponeck.tumusicflow.core.ProTools
import com.zakponeck.tumusicflow.core.VideoLayout
import com.zakponeck.tumusicflow.data.EpgParser
import com.zakponeck.tumusicflow.data.Lyrics
import com.zakponeck.tumusicflow.data.M3uParser
import com.zakponeck.tumusicflow.data.BackupUrl
import com.zakponeck.tumusicflow.data.TextoLimitado
import com.zakponeck.tumusicflow.data.Track
import com.zakponeck.tumusicflow.data.normalizado
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsersYReglasTest {
    private fun track(uri: String, genre: String = "", year: Int = 0) =
        Track(id = uri, title = uri, artist = "A", uri = uri, genre = genre, year = year)

    @Test fun radioSoloHttpYTitulo() {
        val out = M3uParser.parse("#EXTM3U\n#EXTINF:-1,Radio Uno\nhttps://example.com/uno.mp3\n#EXTINF:-1,Local\nfile:///etc/passwd\n")
        assertEquals(1, out.size); assertEquals("Radio Uno", out[0].title)
    }

    @Test fun plsNoInyectaEntradas() {
        val out = M3uParser.parsePlaylists("[playlist]\nFile1=https://example.com/a.mp3\nTitle1=Uno\nFile2=https://example.com/b.mp3\nTitle2=Dos", "x")
        assertEquals(2, out.single().entries.size)
    }

    @Test fun iptvAtributosYDuplicados() {
        val txt = "#EXTM3U\n#EXTINF:-1 tvg-id=\"canal1\" group-title=\"Noticias, mundo\",Canal Uno\nhttps://example.com/1.m3u8\n#EXTINF:-1,Copia\nhttps://EXAMPLE.com/1.m3u8\n"
        val out = M3uParser.parseIptv(txt, "Mi lista")
        assertEquals(1, out.size); assertEquals("Canal Uno", out[0].title)
        assertEquals("Noticias, mundo", out[0].artist); assertEquals("canal1", out[0].genre)
    }

    @Test fun iptvListaGrandeTopeYAtributos() {
        // Lista tipo iptv-org: miles de canales con atributos en cada línea.
        val txt = buildString {
            append("#EXTM3U\n")
            for (i in 1..6000) {
                append("#EXTINF:-1 tvg-id=\"c$i\" tvg-logo=\"https://example.com/$i.png\" group-title=\"Grupo ${i % 50}\",Canal $i\n")
                append("https://example.com/$i.m3u8\n")
            }
        }
        val out = M3uParser.parseIptv(txt, "Grande")
        assertEquals(5000, out.size)
        assertEquals("Canal 1", out[0].title); assertEquals("c1", out[0].genre)
        assertEquals("Grupo 1", out[0].artist); assertEquals("Grande", out[0].folder)
        assertTrue(out.all { it.isIptv })
    }

    @Test fun epgAtributosEnOtroOrdenYEntidades() {
        val xml = """<tv><programme channel="Canal1" stop="20261221120000 +0000" start="20261221110000 +0000"><title>Noticias &amp; deporte</title></programme></tv>"""
        val map = EpgParser.parse(xml)
        assertEquals("Noticias & deporte", map["canal1"]!!.single().title)
        val dentro = map["canal1"]!!.single().startMs + 60_000
        assertTrue(EpgParser.nowNext(map, "canal1", "", dentro).contains("Noticias"))
    }

    @Test fun radioBomComaEnAtributosYDuplicados() {
        val txt = "\uFEFF#EXTM3U\n#EXTINF:-1 group-title=\"Rock, pop\",Radio Uno\nhttps://example.com/uno.mp3\n#EXTINF:-1,Copia\nhttps://EXAMPLE.com/uno.mp3\n"
        val out = M3uParser.parse(txt)
        assertEquals(1, out.size); assertEquals("Radio Uno", out[0].title)
    }

    @Test fun iptvTokenDistintoNoEsDuplicado() {
        val txt = "#EXTM3U\n#EXTINF:-1,Uno\nhttps://example.com/1.m3u8?token=AbC\n#EXTINF:-1,Dos\nhttps://example.com/1.m3u8?token=aBc\n"
        assertEquals(2, M3uParser.parseIptv(txt, "x").size)
    }

    @Test fun playlistDuracionDecimalYTituloConComa() {
        val out = M3uParser.parsePlaylists("#EXTM3U\n#EXTINF:123.9,Artista, Tema\nMusic/tema.mp3\n", "x")
        assertEquals(123L, out.single().entries.single().durationSec)
        assertEquals("Artista, Tema", out.single().entries.single().title)
    }

    @Test fun epgFechaInvalidaCdataYEntidadNumerica() {
        val xml = """<tv>
          <programme start="20261340110000 +0000" stop="20261340120000 +0000" channel="mal"><title>Mal</title></programme>
          <programme start="20261221120000 +0000" stop="20261221110000 +0000" channel="mal2"><title>Mal2</title></programme>
          <programme start="20261221110000 +0000" stop="20261221120000 +0000" channel="ok"><title><![CDATA[Cine &#38; series]]></title></programme>
        </tv>"""
        val map = EpgParser.parse(xml)
        assertEquals(setOf("ok"), map.keys)
        assertEquals("Cine & series", map["ok"]!!.single().title)
    }

    @Test fun reglasGeneroSinAcentosEstrellasYNunca() {
        val tracks = listOf(track("1", "Clásica", 2024), track("2", "Rock", 2020), track("3", "Clasica", 2025))
        val out = ReglasYEstadisticas.aplicarRegla(tracks,
            ReglasYEstadisticas.Regla(genero = "clásica", minEstrellas = 4, nuncaEscuchadas = true, anioDesde = 2024),
            mapOf("1" to 5, "3" to 5), mapOf("3" to 2))
        assertEquals(listOf("1"), out.map { it.uri })
    }

    @Test fun videoHorizontalSinRangoVacio() {
        // Crash real: máximo 432 < mínimo 450 al cerrar pantalla completa.
        assertEquals(450, VideoLayout.height(2400, 16f / 9f, 450, 432))
        assertEquals(450, VideoLayout.height(800, 16f / 9f, 450, 432))
        assertTrue(VideoLayout.height(1080, 16f / 9f, 450, 960) in 450..960)
        assertTrue(VideoLayout.height(0, Float.NaN, 450, 0) >= 450)
    }

    @Test fun fullscreenModosCiclo() {
        assertEquals("LLENAR", VideoLayout.nextMode("AJUSTAR"))
        assertEquals("ESTIRAR", VideoLayout.nextMode("LLENAR"))
        assertEquals("AJUSTAR", VideoLayout.nextMode("ESTIRAR"))
        assertEquals("AJUSTAR", VideoLayout.nextMode(null))
    }

    @Test fun estadisticasTopEstable() {
        val tracks = listOf(track("1"), track("2"), track("3"))
        assertEquals(listOf("2", "1"), ReglasYEstadisticas.masEscuchadas(tracks, mapOf("1" to 3, "2" to 9, "3" to 0)).map { it.uri })
        val top = ReglasYEstadisticas.topPor(tracks, mapOf("1" to 2, "2" to 3)) { "Artista" }
        assertEquals(listOf("Artista" to 5), top)
    }

    @Test fun pulidoDuracionesYAtributosInvalidos() {
        val out = M3uParser.parsePlaylists("#EXTM3U\n#EXTINF:Infinity,Mal\na.mp3\n#EXTINF:NaN,Mal2\nb.mp3\n", "x")
        assertEquals(listOf(-1L, -1L), out.single().entries.map { it.durationSec })
        val iptv = M3uParser.parseIptv("#EXTM3U\n#EXTINF:-1 xgroup-title=\"Mal\" group-title='Bien',Canal\nhttps://example.com/1.m3u8\n", "x")
        assertEquals("Bien", iptv.single().artist)
    }

    @Test fun pulidoEpgCdataLiteralYLetras() {
        val xml = """<tv><programme start="20261221110000 +0000" stop="20261221120000 +0000" xchannel="mal" channel="ok"><title><![CDATA[A <b> &amp; B]]></title></programme></tv>"""
        assertEquals("A <b> & B", EpgParser.parse(xml)["ok"]!!.single().title)
        val lines = Lyrics.parse("[offset:+999999999]\n[00:75.00]Mal\n[00:10.00]Bien")
        assertEquals(listOf("Bien"), lines.map { it.text })
        assertTrue(lines.single().timeMs <= 3_610_000L)
    }

    @Test fun pulidoControlesExternosSinDesbordar() {
        assertEquals(0, PlaybackMath.seekTarget(-5L, 60_000))
        assertEquals(60_000, PlaybackMath.seekTarget(Long.MAX_VALUE, 60_000))
        assertEquals(Int.MAX_VALUE, PlaybackMath.seekTarget(Long.MAX_VALUE, 0))
        assertEquals(null, PlaybackMath.queueIndex(Long.MAX_VALUE, 3))
        assertEquals(2, PlaybackMath.queueIndex(2L, 3))
        assertEquals(499, PlaybackMath.notificationProgress(Long.MAX_VALUE / 2, Long.MAX_VALUE))
        assertEquals(500, PlaybackMath.notificationProgress(30_000L, 60_000L))
        assertEquals(null, PlaybackMath.notificationProgress(10L, 0L))
        assertEquals(1f, PlaybackMath.finiteFloat(Float.NaN, 1f, 0.5f, 2f))
        assertEquals(2f, PlaybackMath.finiteFloat(5f, 1f, 2f, 0.5f))
        assertEquals(0.5f, PlaybackMath.finiteFloat(Float.NaN, Float.NaN, 0.5f, 2f))
        assertEquals(2f, PlaybackMath.finiteFloat(Float.POSITIVE_INFINITY, 1f, 0.5f, 2f))
    }

    @Test fun pulidoExtinfComillasSimplesYLetraPlanaConCoro() {
        val iptv = M3uParser.parseIptv(
            "#EXTM3U\n#EXTINF:-1 group-title='Noticias, mundo',Canal Uno\nhttps://example.com/1.m3u8\n", "x")
        assertEquals("Canal Uno", iptv.single().title)
        assertEquals("Noticias, mundo", iptv.single().artist)
        val radio = M3uParser.parse(
            "#EXTM3U\n#EXTINF:-1 group-title='Rock, pop',Radio Uno\nhttps://example.com/uno.mp3\n")
        assertEquals("Radio Uno", radio.single().title)
        val letra = Lyrics.parse("[ti:Título]\n[ar:Artista]\n[Verso 1]\nPrimera línea\n[Coro]\nEstribillo")
        assertEquals(listOf("[Verso 1]", "Primera línea", "[Coro]", "Estribillo"),
            letra.map { it.text })
    }

    @Test fun busquedaPalabrasEnCualquierOrdenSinAcentos() {
        val texto = Busqueda.normalizar("Canción del Niño · Artista Ejemplo · Álbum Azul")
        assertTrue(Busqueda.coincide(texto, Busqueda.normalizar("artista cancion")))
        assertTrue(Busqueda.coincide(texto, Busqueda.normalizar("azul nino")))
        assertTrue(!Busqueda.coincide(texto, Busqueda.normalizar("cancion inexistente")))
        assertTrue(!Busqueda.coincide(texto, ""))
    }
    @Test fun paqueteProLogica() {
        assertEquals("1990s", ProTools.decade(1998))
        assertEquals(5 to 35, ProTools.validRange(5, 35, 200))
        assertEquals(null, ProTools.validRange(0, 700, 900))
        assertTrue(ProTools.safeZipEntry("letras/abc.lrc"))
        assertTrue(!ProTools.safeZipEntry("../evil"))
        assertTrue(ProTools.normalizeGain(15000) in 1.9..2.1)
        assertTrue(ProTools.csvCell("A,B").startsWith("\""))
    }
    @Test fun paqueteTotalMejorasLogica() {
        assertEquals("8B", ProTools.camelot("Do mayor"))
        assertEquals("8A", ProTools.camelot("La menor"))
        assertEquals(1, ProTools.keyDistance("Do mayor", "La menor"))
        assertTrue(ProTools.djScore(120, 122, "Do mayor", "Sol mayor", 120, 122, 125, true) <
            ProTools.djScore(120, 150, "Do mayor", "Fa# mayor", 120, 180, 125, false))
        val caps = ProTools.parseChaptersJson("{\"chapters\":[{\"startTime\":65,\"title\":\"Tema\"},{\"startTime\":0,\"title\":\"Intro\"}]}")
        assertEquals(listOf(0L to "Intro", 65000L to "Tema"), caps)
        assertEquals(listOf("Artista" to "Canción"), ProTools.senderEntries("#EXTM3U\n#EXTINF:10,Artista - Canción\nuri"))
        assertEquals(90, ProTools.healthScore(10, 5))
    }


    @Test fun paqueteNuevoV142() {
        assertEquals(12, ProTools.crossfadeSugerido(120,120,50,50))
        assertTrue(ProTools.crossfadeSugerido(80,180,0,100) in 3..12)
        assertEquals(1, ProTools.capituloActual(listOf(0L to "A",60000L to "B"),70000))
        assertEquals("1.0 MB", ProTools.mb(1048576))
    }

    @Test fun copiaSinCredencialesNiTokensEnUrl() {
        assertEquals("https://example.com/feed.xml?lang=es",
            BackupUrl.sanitizar("https://usuario:clave@example.com/feed.xml?lang=es&token=abc123#frag"))
        assertEquals("https://example.com/live/canal.m3u8",
            BackupUrl.sanitizar("https://example.com/live/canal.m3u8?username=u&password=p&expires=99"))
        assertEquals("https://example.com/a.mp3?x=1",
            BackupUrl.sanitizar("https://example.com/a.mp3?x=1&access_token=zzz&sig=qq"))
        // Texto con varias URLs (lista importada / feeds): todas saneadas.
        val texto = BackupUrl.sanitizarTexto(
            "#EXTINF:-1,Radio\nhttps://u:p@example.com/r.mp3?auth=secreto\nhttps://example.com/ok.mp3")
        assertTrue(!texto.contains("secreto") && !texto.contains("u:p@"))
        assertTrue(texto.contains("https://example.com/r.mp3"))
        assertTrue(BackupUrl.esCanalIptv(isRadio = true, isVideo = true))
        assertTrue(!BackupUrl.esCanalIptv(isRadio = true, isVideo = false))
        // Lo que no es URL de red no se toca.
        assertEquals("content://media/external/audio/123",
            BackupUrl.sanitizar("content://media/external/audio/123"))
    }

    @Test fun lecturaConTopeRealNoEntraEntera() {
        val ok = TextoLimitado.leer("hola".byteInputStream(), 10)
        assertEquals("hola", ok)
        val grande = ByteArray(100_000) { 'a'.code.toByte() }
        assertEquals(null, TextoLimitado.leer(grande.inputStream(), 1_000))
        assertEquals("", TextoLimitado.leerOEmpty(grande.inputStream(), 10))
        assertEquals("", TextoLimitado.leerOEmpty(null, 10))
        // leerBytes: tope durante la lectura (entradas ZIP de respaldo).
        assertEquals("hola", String(TextoLimitado.leerBytes("hola".byteInputStream(), 10)!!))
        assertEquals(null, TextoLimitado.leerBytes(grande.inputStream(), 1_000))
        assertEquals(null, TextoLimitado.leerBytes("hola".byteInputStream(), -1))
        assertEquals(0, TextoLimitado.leerBytes("".byteInputStream(), 0)!!.size)
    }

    @Test fun podcastRssBuscableNoRadioEnVivo() {
        val viejo = Track(id = "https://example.com/ep1.mp3", title = "Ep 1",
            artist = "Pod", album = "Podcast RSS", uri = "https://example.com/ep1.mp3",
            isRadio = true, folder = "Podcast RSS")
        val corregido = viejo.normalizado()
        assertTrue(!corregido.isRadio)
        assertEquals("Podcast", corregido.genre)
        assertTrue(corregido.isPodcastStream)
        assertTrue(corregido.isStreamHttp)
        assertEquals("", corregido.artworkUri)
        // Una radio de verdad no se toca.
        val radio = Track(id = "r", title = "Radio", uri = "https://example.com/r.mp3",
            isRadio = true)
        assertTrue(radio.normalizado().isRadio)
        // Un canal IPTV tampoco.
        val iptv = Track(id = "c", title = "Canal", uri = "https://example.com/c.m3u8",
            isRadio = true, isVideo = true, folder = "Podcast RSS")
        assertTrue(iptv.normalizado().isIptv)
    }

    @Test fun tickerSoloCuandoHaceFalta() {
        // Pausa sin sueño: apagado aunque haya crossfade configurado.
        assertTrue(!PlaybackMath.tickerNecesario(
            sleepActivo = false, isPlaying = false, crossfadeSec = 5,
            esRadio = false, esVideo = false, esStreamHttp = false,
            repetirUna = false, abActivo = false))
        // Sueño activo: encendido aunque esté en pausa.
        assertTrue(PlaybackMath.tickerNecesario(
            sleepActivo = true, isPlaying = false, crossfadeSec = 0,
            esRadio = false, esVideo = false, esStreamHttp = false,
            repetirUna = false, abActivo = false))
        // Sonando local con crossfade: encendido; stream/podcast: apagado.
        assertTrue(PlaybackMath.tickerNecesario(
            sleepActivo = false, isPlaying = true, crossfadeSec = 5,
            esRadio = false, esVideo = false, esStreamHttp = false,
            repetirUna = false, abActivo = false))
        assertTrue(!PlaybackMath.tickerNecesario(
            sleepActivo = false, isPlaying = true, crossfadeSec = 5,
            esRadio = false, esVideo = false, esStreamHttp = true,
            repetirUna = false, abActivo = false))
        // A–B sonando: encendido aunque no haya crossfade.
        assertTrue(PlaybackMath.tickerNecesario(
            sleepActivo = false, isPlaying = true, crossfadeSec = 0,
            esRadio = false, esVideo = false, esStreamHttp = false,
            repetirUna = false, abActivo = true))
    }

    @Test fun tituloM3uSinTokenVisible() {
        val radio = M3uParser.parse("https://example.com/estacion.mp3?token=secreto123\n")
        assertEquals("estacion.mp3", radio.single().title)
        val iptv = M3uParser.parseIptv(
            "https://example.com/canal.m3u8?password=secreto123\n", "x")
        assertEquals("canal.m3u8", iptv.single().title)
    }

    @Test fun karaokeEstribilloRepetidoDesplazaPalabras() {
        val lines = Lyrics.parse("[00:10.00][01:10.00]<00:10.50>hola <00:11.00>mundo")
        assertEquals(2, lines.size)
        assertEquals(10_500L, lines[0].words[0].timeMs)
        assertEquals(70_500L, lines[1].words[0].timeMs)
        assertEquals(71_000L, lines[1].words[1].timeMs)
    }

    @Test fun selloInvalidoNoSeMuestraComoLetra() {
        val lines = Lyrics.parse("[00:99.00]Texto sin tiempo válido")
        assertEquals(1, lines.size)
        assertEquals("Texto sin tiempo válido", lines[0].text)
    }
}
