package com.zakponeck.tumusicflow

import com.zakponeck.tumusicflow.core.VideoLayout
import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ListView
import android.widget.HorizontalScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.zakponeck.tumusicflow.data.ArtworkLoader
import com.zakponeck.tumusicflow.data.OnlineApi
import com.zakponeck.tumusicflow.data.LyricLine
import com.zakponeck.tumusicflow.data.Lyrics
import com.zakponeck.tumusicflow.data.M3uParser
import com.zakponeck.tumusicflow.data.MusicRepository
import com.zakponeck.tumusicflow.data.PlaylistStore
import com.zakponeck.tumusicflow.data.Track
import com.zakponeck.tumusicflow.cloud.CloudApi
import com.zakponeck.tumusicflow.cloud.CloudProvider
import com.zakponeck.tumusicflow.cloud.CloudStore
import com.zakponeck.tumusicflow.cloud.DriveAuth
import com.zakponeck.tumusicflow.ui.Diseno
import com.zakponeck.tumusicflow.player.PlaybackService
import com.zakponeck.tumusicflow.player.Eq10
import com.zakponeck.tumusicflow.player.PlayerController
import com.zakponeck.tumusicflow.ui.CompuertaHojas
import com.zakponeck.tumusicflow.ui.SheetMenu
import com.zakponeck.tumusicflow.ui.VisualizerView
import com.zakponeck.tumusicflow.widget.MusicWidgetProvider
import android.view.animation.DecelerateInterpolator
import java.util.Calendar
import kotlin.random.Random

class MainActivity : AppCompatActivity() {
    private companion object { @Volatile var crashHandlerInstalado = false }
    private enum class Tab { INICIO, BIBLIOTECA, CATEGORIAS, LISTAS, RADIO, VIDEOS, IPTV, BUSCAR, AJUSTES, COLA, NUBES }
    private enum class Category(val label: String, val icon: String, val grouped: Boolean) {
        TODAS("Todas las canciones", "🎵", false),
        GENEROS("Géneros", "🎸", true),
        ARTISTAS("Artistas", "🎤", true),
        ALBUMES("Álbumes", "💿", true),
        CARPETAS("Carpetas", "📁", true),
        ANOS("Años", "📅", true),
        FORMATOS("Formatos", "🎧", true),
        FAVORITOS("Favoritos", "⭐", false),
        RECIENTES("Recientes", "🕘", false),
        MAS("Más reproducidas", "🔥", false),
        COMPOSITORES("Compositores", "✍", true),
        NUEVAS("Recién agregadas", "🆕", false)
    }
    private data class Row(val title: String, val subtitle: String, val track: Track? = null, val key: String? = null) {
        // Texto de búsqueda normalizado una sola vez por fila (fluidez al filtrar).
        val searchText: String by lazy {
            val t = track
            listOf(title, subtitle, t?.artist.orEmpty(), t?.album.orEmpty(), t?.genre.orEmpty(),
                t?.folder.orEmpty(), t?.formatLabel.orEmpty(), t?.year?.toString().orEmpty())
                .joinToString(" ")
                .let { com.zakponeck.tumusicflow.core.Busqueda.normalizar(it) }
        }
        // Duración/formato una sola vez por fila: getView no asigna listas al scroll.
        val datoText: String by lazy {
            val t = track ?: return@lazy ""
            val dur = if (t.durationMs > 0) {
                val total = t.durationMs / 1000; val h = total / 3600
                val m = (total % 3600) / 60; val seg = total % 60
                if (h > 0) "%d:%02d:%02d".format(h, m, seg) else "%d:%02d".format(m, seg)
            } else ""
            listOf(dur, t.formatLabel).filter { it.isNotBlank() && it != "Audio" }.joinToString("\n")
        }
    }
    private data class RowState(
        val tab: Tab, val category: Category?, val categoryValue: String?,
        val openPlaylist: String?, val visible: List<Track>
    )
    private data class Palette(val bg: Int, val surface: Int, val text: Int, val soft: Int, val accent: Int)
    private data class SettingEntry(val title: String, val category: String, val keywords: String, val action: () -> Unit)

    private lateinit var store: PlaylistStore
    private val prefs by lazy { getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE) }
    private var tab = Tab.INICIO
    private var library: List<Track> = emptyList()
    private var radio: List<Track> = emptyList()
    private var videos: List<Track> = emptyList()
    private var iptv: List<Track> = emptyList()
    private var cloudTracks: List<Track> = emptyList()
    private var cloudLabel: String = ""
    private var cloudProviderActual: CloudProvider? = null
    // Cache de listado por nube (10 min): volver a la nube no re-descarga todo.
    private val cloudCache = mutableMapOf<CloudProvider, Pair<Long, List<Track>>>()
    private var pantallaCompleta = false
    private var visible: List<Track> = emptyList()
    private var openPlaylist: String? = null
    private var category: Category? = null
    private var categoryValue: String? = null
    private var rows: List<Row> = emptyList()
    private var lastRecentUri: String? = null
    private var lastLibraryLoadMs = 0L
    private var searchFilter = "Todo"
    private val regexAcentos = Regex("\\p{Mn}+")
    private var refreshing = false
    private var refreshPendiente = false
    private var homeCardsSignature: String? = null
    private var searchChipsSignature: String? = null
    private var rowAdapter: RowAdapter? = null
    private var mostPlayedCacheKey: String? = null
    private var mostPlayedCache: List<Track> = emptyList()
    private var libraryVersion = 0
    private var searchNormVersion = -1
    private var searchNormCache: Map<String, String> = emptyMap()
    private var sortedCacheKey: String? = null
    private var sortedCache: List<Track> = emptyList()
    // Filas de biblioteca reutilizadas: con ~5k canciones, recrear Row y su
    // texto de busqueda normalizado en cada refresh frenaba menus y busqueda.
    private var libraryRowsKey: String? = null
    private var libraryRowsCache: List<Row> = emptyList()
    // Filas IPTV reutilizadas: con miles de canales, reordenar y recrear Row
    // (subtítulo + EPG + texto de búsqueda) en cada refresh trababa la lista.
    private var iptvRowsKey: String? = null
    private var iptvRowsCache: List<Row> = emptyList()
    // Estado visible de carga IPTV: sin esto, entrar antes de que terminara
    // el parseo en segundo plano se veía como lista en blanco / «sin canales».
    private var iptvCargando = false
    private var iptvCargaSeq = 0
    private var iptvCargaTerminada = false
    private var bibliotecaCargada = false
    private val categoryTracksCache = mutableMapOf<String, List<Track>>()
    private val categorySummaryCache = mutableMapOf<Category, List<Triple<String, Int, Track?>>>()
    private var resumenCacheKey: String? = null
    private var resumenCache: String = ""
    private var paletteCacheKey: String? = null
    private var paletteCache: Palette? = null
    private val typefaceCache = mutableMapOf<String, Typeface>()

    private lateinit var root: View
    private lateinit var panelInicio: View
    private lateinit var panelBiblioteca: View
    private lateinit var panelBuscar: View
    private lateinit var panelAjustes: View
    private lateinit var filaAcciones: View
    private var refreshCounts: Map<String, Int> = emptyMap()
    private var refreshIptvFavs: Set<String> = emptySet()
    private val scrollGuardado = mutableMapOf<String, Pair<Int, Int>>()
    private var scrollKeyActual: String? = null
    private var ultimaQueryScroll: String = ""
    private var focoRunnable: Runnable? = null
    private var focoPrev: Pair<Int, Int>? = null
    private lateinit var panelReproductor: View
    /** Último swipe del mini reproductor, para no abrir el grande tras deslizar. */
    private var miniSwipeAt = 0L
    private lateinit var saludo: TextView
    private lateinit var resumen: TextView
    private lateinit var seccionInicio: TextView
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private lateinit var searchBox: EditText
    private lateinit var nowTitle: TextView
    private lateinit var nowArtist: TextView
    private lateinit var nowData: TextView
    private lateinit var nowArt: ImageView
    private lateinit var seek: SeekBar
    private lateinit var btnPlay: Button
    private lateinit var panelGrande: View
    private lateinit var filaRuta: View
    private lateinit var ruta: TextView
    private lateinit var btnAccion1: Button
    private lateinit var btnAccion2: Button
    private lateinit var grandeTitulo: TextView
    private lateinit var grandeArtista: TextView
    private lateinit var grandeDatos: TextView
    private lateinit var grandePortada: ImageView
    private lateinit var grandeSeek: SeekBar
    private lateinit var grandeTiempoActual: TextView
    private lateinit var grandeTiempoTotal: TextView
    private lateinit var btnPlayGrande: Button
    private lateinit var btnShuffleGrande: Button
    private lateinit var btnRepeatGrande: Button
    private lateinit var btnFavoritoGrande: Button
    private lateinit var grandeVideo: PlayerView
    private lateinit var marcoVideo: View
    private lateinit var indicadorVideo: TextView
    private lateinit var filaVideoOpciones: View
    private lateinit var ayudaVideo: View
    private lateinit var controlesFullscreen: View
    private lateinit var tituloFullscreen: TextView
    private lateinit var btnPlayFullscreen: Button
    private lateinit var btnModoFullscreen: Button
    private var marcoPadrePrevio: ViewGroup? = null
    private var marcoIndicePrevio = -1
    private var marcoParamsPrevios: ViewGroup.LayoutParams? = null
    private val ocultarControlesFullscreen = Runnable {
        if (pantallaCompleta && ::controlesFullscreen.isInitialized) {
            controlesFullscreen.animate().alpha(0f).setDuration(220)
                .withEndAction { if (pantallaCompleta) controlesFullscreen.visibility = View.GONE }.start()
        }
    }
    private lateinit var visualizador: VisualizerView
    private lateinit var marcoPortada: View
    private lateinit var portadaOverlay: com.zakponeck.tumusicflow.ui.CoverOverlayView
    private lateinit var letrasOverlay: TextView
    private var overlayUri: String? = null
    private var overlayLines: List<LyricLine> = emptyList()
    private var overlayLoadingUri: String? = null
    private var overlayLastText: String = ""
    // Gestos de video y operaciones de archivo pendientes de permiso del sistema
    private var gestoX = 0f; private var gestoY = 0f; private var gestoModo = 0
    private var gestoVolumenInicial = 0; private var gestoBrilloInicial = 0.5f
    private var gestoPosInicial = 0; private var gestoObjetivo = 0
    private var ultimoToqueVideo = 0L; private var ultimoToqueX = 0f
    private var brilloOriginal: Float? = null
    private var pendienteArchivo: Track? = null
    private var pendienteAccion: String = ""
    private var pendienteValor: String = ""
    private var ultimoUriPortada: String? = null
    private var ultimaUiReproductor: String? = null
    private var pendienteLetra: Track? = null
    private var pendientePortada: Track? = null
    private var escuchaPendienteMs = 0L
    private var ultimaPosPodcastMs = 0L
    private var ultimaEscuchaGuardadaMs = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var seeking = false
    private var ultimoTickerMs = 0L
    private val ticker = object : Runnable {
        override fun run() {
            val ahoraTicker = System.currentTimeMillis()
            val deltaTicker = if (ultimoTickerMs == 0L) 500L
                else (ahoraTicker - ultimoTickerMs).coerceIn(250L, 2_000L)
            ultimoTickerMs = ahoraTicker
            if (PlayerController.isPlaying) ultimoSonandoMs = ahoraTicker
            if (PlayerController.isPlaying && PlayerController.current?.isVideo != true) {
                escuchaPendienteMs += deltaTicker
                scrobbleTick(deltaTicker)
                saltarTick()
                val ahora = System.currentTimeMillis()
                if (ahora - ultimaEscuchaGuardadaMs >= 30_000L && ::store.isInitialized) {
                    store.addListenMs(escuchaPendienteMs)
                    escuchaPendienteMs = 0L
                    ultimaEscuchaGuardadaMs = ahora
                }
            }
            abTick()
            val ahorro = ahorroActivo()
            val animando = PlayerController.isPlaying && !ahorro
            if (::visualizador.isInitialized) {
                if (visualizador.playing != animando) visualizador.playing = animando
                if (ahorro) visualizador.release()
            }
            if (::portadaOverlay.isInitialized && portadaOverlay.playing != animando) {
                portadaOverlay.playing = animando
            }
            if (!ahorro) animatePlayerPulse()
            updateLyricsOverlay()
            val curPod = PlayerController.current
            if (curPod != null && PlayerController.isPlaying && isPodcastLike(curPod) &&
                System.currentTimeMillis() - ultimaPosPodcastMs >= 5_000L) {
                // Antes escribia en prefs cada 500 ms: gasto de bateria/disco.
                ultimaPosPodcastMs = System.currentTimeMillis()
                prefs.edit().putInt("pos_" + Integer.toHexString(curPod.uri.hashCode()),
                    PlayerController.positionMs).apply()
            }
            if (!seeking) {
                val dur = PlayerController.durationMs
                if (dur > 0) {
                    val pos = PlayerController.positionMs.coerceIn(0, dur)
                    val buf = PlayerController.bufferedMs.coerceIn(0, dur)
                    if (seek.max != dur) seek.max = dur
                    if (seek.progress != pos) seek.progress = pos
                    if (seek.secondaryProgress != buf) seek.secondaryProgress = buf
                    if (::grandeSeek.isInitialized && ::panelGrande.isInitialized &&
                        panelGrande.visibility == View.VISIBLE) {
                        if (grandeSeek.max != dur) grandeSeek.max = dur
                        if (grandeSeek.progress != pos) grandeSeek.progress = pos
                        if (grandeSeek.secondaryProgress != buf) grandeSeek.secondaryProgress = buf
                    }
                }
                // En pausa no reescribir cola: onPause(force) ya cubre la salida.
                if (PlayerController.isPlaying) saveLastQueue()
                if (::grandeTiempoActual.isInitialized && ::panelGrande.isInitialized &&
                    panelGrande.visibility == View.VISIBLE) {
                    val tActual = formatTime(PlayerController.positionMs.toLong())
                    if (grandeTiempoActual.text.toString() != tActual) grandeTiempoActual.text = tActual
                    val tTotal = if (PlayerController.current?.isRadio == true) "EN VIVO" else formatTime(dur.toLong())
                    if (grandeTiempoTotal.text.toString() != tTotal) grandeTiempoTotal.text = tTotal
                }
            }
            // Batería: 500 ms solo con reproductor grande visible (letras/
            // progreso fino); mini sonando 1 s y pausa 2 s.
            val grandeVisible = ::panelGrande.isInitialized &&
                panelGrande.visibility == View.VISIBLE
            mainHandler.postDelayed(this, when {
                PlayerController.isPlaying && grandeVisible -> 500L
                PlayerController.isPlaying -> 1_000L
                else -> 2_000L
            })
        }
    }

    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) loadLibrary()
        else { toast(getString(R.string.permiso_denegado)); refresh() }
    }
    private val importM3u = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        Thread {
            val text0 = leerTextoLimitado(uri, 2_000_000)
            val parsed = text0?.let {
                M3uParser.parse(if (it.contains("[playlist]", true)) M3uParser.fromPls(it) else it)
            }.orEmpty()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (text0 == null) { toast("No se pudo leer el archivo (máx. 2 MB)"); return@runOnUiThread }
                if (parsed.isEmpty()) { toast("Ese archivo no traía estaciones válidas"); return@runOnUiThread }
                // Solo estaciones parseadas y deduplicadas: reimportar no infla las prefs.
                val previas = M3uParser.parse(prefs.getString("radio_importada_m3u", "").orEmpty())
                val todas = (previas + parsed).distinctBy { it.uri }.take(2000)
                val guardado = buildString {
                    append("#EXTM3U\n")
                    todas.forEach { append("#EXTINF:-1,").append(it.title.replace('\n', ' ')).append('\n').append(it.uri).append('\n') }
                }
                prefs.edit().putString("radio_importada_m3u", guardado).apply()
                radio = mergedRadio()
                tab = Tab.RADIO; openPlaylist = null; refresh()
                toast("Radio importada y guardada: ${parsed.size} estaciones, ${radio.size} en total 📻")
            }
        }.start()
    }

    /** IPTV: listas M3U del usuario guardadas en archivos propios; sin fuentes incluidas. */
    private val importIptv = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        Thread {
            val nombre = runCatching {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()?.substringBeforeLast('.')?.take(60)?.ifBlank { null } ?: "Mi lista IPTV"
            val texto = leerTextoLimitado(uri, 10_000_000)
            val canales = texto?.let { M3uParser.parseIptv(it, nombre) }.orEmpty()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (texto == null) { toast("No se pudo leer la lista IPTV (máx. 10 MB)"); return@runOnUiThread }
                if (canales.isEmpty()) { toast("Ese archivo no traía canales IPTV válidos"); return@runOnUiThread }
                val dir = java.io.File(filesDir, "iptv").apply { mkdirs() }
                val seguro = nombre.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().ifBlank { "Mi lista IPTV" }
                runCatching { java.io.File(dir, "$seguro.m3u").writeText(texto) }
                    .onSuccess {
                        tab = Tab.IPTV; openPlaylist = null
                        loadIptvAsync { refresh(); toast("IPTV guardada: ${canales.size} canales de «$nombre» 📺") }
                    }.onFailure { toast("No se pudo guardar la lista IPTV") }
            }
        }.start()
    }

    private fun iptvFiles(): List<java.io.File> =
        java.io.File(filesDir, "iptv").listFiles { f ->
            f.isFile && (f.extension.equals("m3u", true) || f.extension.equals("m3u8", true))
        }?.sortedBy { it.name.lowercase() }.orEmpty()

    private fun loadIptv(): List<Track> = iptvFiles().flatMap { f ->
        runCatching {
            val texto = f.inputStream().use {
                com.zakponeck.tumusicflow.data.TextoLimitado.leer(it, 10_000_000)
            } ?: return@runCatching emptyList()
            M3uParser.parseIptv(texto, f.nameWithoutExtension)
        }.getOrDefault(emptyList())
    }

    /**
     * Recarga canales fuera del hilo principal: re-parsear miles en UI trababa.
     * Marca «cargando» de inmediato y refresca la pestaña IPTV al terminar,
     * para que nunca se vea en blanco sin explicación ni parezca que tocar
     * el nombre de la lista no hizo nada. Una carga vieja no pisa a la nueva.
     */
    private fun loadIptvAsync(despues: (() -> Unit)? = null) {
        val seq = ++iptvCargaSeq
        iptvCargando = true
        if (tab == Tab.IPTV) refresh()
        Thread {
            val canales = runCatching { loadIptv() }.getOrDefault(emptyList())
            runOnUiThread {
                if (isFinishing || isDestroyed || seq != iptvCargaSeq) return@runOnUiThread
                iptv = canales; iptvCargando = false; iptvCargaTerminada = true
                iptvRowsKey = null
                // Si la última cola traía canales IPTV, ahora sí se puede
                // restaurar completa (antes se perdían o se corría el índice).
                if (bibliotecaCargada) restoreLastQueue()
                if (tab == Tab.IPTV) refresh()
                despues?.invoke()
            }
        }.start()
    }

    /** Abre IPTV al instante y dispara la carga si aún no hay canales en memoria. */
    private fun abrirIptv(nombreLista: String? = null) {
        // Abrir una lista concreta debe mostrar sus canales: fuera el filtro
        // «solo favoritos» y cualquier búsqueda anterior que la dejaba en blanco.
        if (nombreLista != null) {
            prefs.edit().putBoolean("iptv_solo_favs", false).apply()
            if (::searchBox.isInitialized && !searchBox.text.isNullOrEmpty()) searchBox.setText("")
            toast("Abriendo «$nombreLista»… 📺")
        }
        go(Tab.IPTV)
        if (iptv.isEmpty() && !iptvCargando && iptvFiles().isNotEmpty()) loadIptvAsync()
        else if (nombreLista != null && !iptvCargando) loadIptvAsync()
    }
    private var epg: Map<String, List<com.zakponeck.tumusicflow.data.EpgParser.Prog>> = emptyMap()
    private fun loadEpg() {
        val f = java.io.File(filesDir, "iptv/epg.xml")
        epg = if (f.exists()) runCatching {
            val texto = f.inputStream().use {
                com.zakponeck.tumusicflow.data.TextoLimitado.leer(it, 20_000_000)
            } ?: return@runCatching emptyMap()
            com.zakponeck.tumusicflow.data.EpgParser.parse(texto)
        }.getOrDefault(emptyMap()) else emptyMap()
    }
    private val importEpg = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        Thread {
            val texto = leerTextoLimitado(uri, 20_000_000)
            val valido = !texto.isNullOrBlank() && texto.contains("<programme", true)
            // Guardar y parsear la guía fuera del hilo principal.
            val parsed = if (!valido) null else runCatching {
                val dir = java.io.File(filesDir, "iptv").apply { mkdirs() }
                java.io.File(dir, "epg.xml").writeText(texto!!)
                com.zakponeck.tumusicflow.data.EpgParser.parse(texto)
            }.getOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (!valido) { toast("Ese archivo no es EPG XMLTV válido (máx. 20 MB)"); return@runOnUiThread }
                if (parsed == null) { toast("No se pudo guardar la EPG"); return@runOnUiThread }
                epg = parsed; refresh()
                toast("EPG guardada: ${epg.values.sumOf { it.size }} programas 📺")
            }
        }.start()
    }
    private fun iptvFavs(): Set<String> = prefs.getStringSet("iptv_favs", emptySet()) ?: emptySet()

    /** Lee con tope real durante la lectura: un archivo enorme no entra entero a memoria. */
    private fun leerBytesLimitado(uri: Uri, maxBytes: Int): ByteArray? = runCatching {
        contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024); var total = 0
            while (true) {
                val n = input.read(buf); if (n < 0) break
                total += n; if (total > maxBytes) return@use null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }.getOrNull()
    private fun leerTextoLimitado(uri: Uri, maxBytes: Int): String? =
        leerBytesLimitado(uri, maxBytes)?.toString(Charsets.UTF_8)


    private fun iptvUrlSources(): MutableMap<String, String> {
        val raw = prefs.getString("iptv_url_fuentes", "").orEmpty()
        return raw.lineSequence().mapNotNull {
            val i = it.indexOf('\t'); if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
        }.toMap().toMutableMap()
    }
    private fun saveIptvUrlSource(nombre: String, url: String?) {
        val map = iptvUrlSources()
        if (url.isNullOrBlank()) map.remove(nombre) else map[nombre] = url
        prefs.edit().putString("iptv_url_fuentes", map.entries.joinToString("\n") { "${it.key}\t${it.value}" }).apply()
    }
    private fun descargarIptvUrl(nombre0: String, url0: String) {
        val url = url0.trim()
        if (!(url.startsWith("https://", true) || url.startsWith("http://", true)) || url.length > 4000) {
            toast("Pega una URL IPTV válida http:// o https://"); return
        }
        val nombre = nombre0.trim().take(60).ifBlank { "Mi lista IPTV" }
        toast("Descargando tu lista IPTV… 📺")
        Thread {
            val resultado = runCatching {
                var actual = url; var texto: String? = null
                repeat(5) {
                    if (texto != null) return@repeat
                    val c = java.net.URL(actual).openConnection() as java.net.HttpURLConnection
                    c.connectTimeout = 15000; c.readTimeout = 30000; c.instanceFollowRedirects = false
                    c.setRequestProperty("User-Agent", "TuMusicFlow/1.32")
                    val code = c.responseCode
                    if (code in 300..399) {
                        val loc = c.getHeaderField("Location") ?: error("redirección sin destino")
                        actual = java.net.URL(java.net.URL(actual), loc).toString()
                        if (!(actual.startsWith("https://", true) || actual.startsWith("http://", true))) error("redirección no válida")
                    } else if (code in 200..299) {
                        val bytes = c.inputStream.use { input ->
                            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384)
                            while (true) { val n = input.read(buf); if (n < 0) break
                                if (out.size() + n > 10_000_000) error("lista mayor de 10 MB")
                                out.write(buf, 0, n) }
                            out.toByteArray()
                        }
                        texto = String(bytes, Charsets.UTF_8)
                    } else error("servidor respondió $code")
                    c.disconnect()
                }
                val t = texto ?: error("demasiadas redirecciones")
                val canales = M3uParser.parseIptv(t, nombre)
                if (canales.isEmpty()) error("la URL no traía canales IPTV válidos")
                val dir = java.io.File(filesDir, "iptv").apply { mkdirs() }
                val seguro = nombre.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().ifBlank { "Mi lista IPTV" }
                java.io.File(dir, "$seguro.m3u").writeText(t)
                canales.size
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                resultado.onSuccess { n ->
                    saveIptvUrlSource(nombre, url); tab = Tab.IPTV; openPlaylist = null
                    loadIptvAsync { refresh(); toast("IPTV por URL guardada: $n canales de «$nombre» 📺") }
                }.onFailure { toast("No se pudo cargar la URL IPTV: ${it.message ?: "revisa el enlace"}") }
            }
        }.start()
    }
    private fun showIptvUrlDialog(nombrePrevio: String = "", urlPrevia: String = "") {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0)
        }
        val nombre = EditText(this).apply {
            hint = "Nombre (opcional), ej. Mi proveedor"; setText(nombrePrevio); isSingleLine = true
        }
        val url = EditText(this).apply {
            hint = "Pega aquí la URL M3U/M3U8"; setText(urlPrevia)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSelection(text.length)
        }
        box.addView(nombre); box.addView(url)
        dlg().setTitle("📺 IPTV por URL")
            .setMessage("Pega el enlace de tu lista legal .m3u/.m3u8. Se descarga y queda guardada para reproducir y actualizar.")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar y ver canales") { _, _ ->
                descargarIptvUrl(nombre.text.toString(), url.text.toString())
            }.show()
    }

    private fun showIptvLists() {
        val files = iptvFiles()
        val sh = sheet().title("📺 Listas IPTV", "Solo tus listas importadas · la app no incluye fuentes")
        sh.item("🔗", "Agregar IPTV por URL", "Pega el enlace M3U/M3U8: más fácil, sin buscar archivo") { showIptvUrlDialog() }
        sh.item("📥", "Importar lista M3U IPTV", "Archivo .m3u/.m3u8 de tu proveedor o lista legal") {
            importIptv.launch(arrayOf("*/*"))
        }
        sh.item("🗓", "Importar EPG XMLTV", if (epg.isEmpty()) "Guía de programas .xml de tu proveedor"
            else "${epg.values.sumOf { it.size }} programas · toca para reemplazar") {
            importEpg.launch(arrayOf("*/*"))
        }
        sh.toggle("⭐", "Solo favoritos IPTV", "Muestra solo tus canales marcados",
            checked = prefs.getBoolean("iptv_solo_favs", false)) { on ->
            prefs.edit().putBoolean("iptv_solo_favs", on).apply(); go(Tab.IPTV)
        }
        if (files.isEmpty()) {
            sh.item("ℹ", "Aún no importas ninguna lista", "Importa tu M3U y aquí verás tus canales") {}
        }
        val conteoPorLista = iptv.groupingBy { it.folder }.eachCount()
        files.forEach { f ->
            // Conteo desde los canales ya cargados: no re-parsear cada archivo en UI.
            val n = conteoPorLista[f.nameWithoutExtension.take(80)] ?: 0
            val fuenteUrl = iptvUrlSources()[f.nameWithoutExtension]
            sh.item("▶", f.nameWithoutExtension,
                if (n > 0) "$n canales · toca para abrirla ahora"
                else "Toca para abrirla ahora y cargar sus canales") {
                abrirIptv(f.nameWithoutExtension)
            }
            if (!fuenteUrl.isNullOrBlank()) sh.item("🔄", "Actualizar «${f.nameWithoutExtension}»", "Vuelve a descargar su URL guardada") {
                descargarIptvUrl(f.nameWithoutExtension, fuenteUrl)
            }
            sh.item("🗑", "Borrar «${f.nameWithoutExtension}»", "Quita esta lista de la app", danger = true) {
                dlg().setTitle("Borrar lista IPTV")
                    .setMessage("¿Borrar «${f.nameWithoutExtension}» de Tu Music Flow? El archivo original no se toca.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Borrar") { _, _ ->
                        f.delete(); saveIptvUrlSource(f.nameWithoutExtension, null)
                        loadIptvAsync { toast("Lista IPTV borrada"); refresh() }
                    }.show()
            }
        }
        sh.show()
    }

    private val importPlaylists = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) importPlaylistFiles(uris.take(20))
    }

    // Carpeta offline elegida por el usuario (SAF): permiso persistente de lectura/escritura.
    private val pickOfflineFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        prefs.edit().putString("carpeta_offline_uri", uri.toString()).apply()
        toast("Carpeta offline guardada 📁")
        showOfflineFolder()
    }

    private val importLyrics = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val track = pendienteLetra; pendienteLetra = null
        if (uri == null || track == null) return@registerForActivityResult
        Thread {
            val text = leerTextoLimitado(uri, 200_000)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (text.isNullOrBlank() || Lyrics.parse(text).isEmpty()) {
                    toast("Ese archivo no traía letra válida (máx. 200 KB)")
                } else {
                    prefs.edit().putString(lyricsKey(track), text).apply()
                    if (overlayUri == track.uri) { overlayUri = null; overlayLines = emptyList(); overlayLastText = "" }
                    toast("Letra guardada offline para esta canción 🎤")
                    showLyrics(track)
                }
            }
        }.start()
    }

    private val pickArtwork = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val track = pendientePortada; pendientePortada = null
        if (uri == null || track == null) return@registerForActivityResult
        Thread {
            val ok = runCatching {
                val dest = ArtworkLoader.overrideFile(this, track)
                val bytes = leerBytesLimitado(uri, 20_000_000) ?: error("grande")
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("no es imagen")
                // Temporal + renombrar: si falla, la carátula anterior se conserva.
                val tmp = java.io.File(dest.parentFile, dest.name + ".tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
                true
            }.getOrDefault(false)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (ok) {
                    ArtworkLoader.clearFor(track); ultimoUriPortada = null
                    toast("Carátula actualizada 🖼"); refresh(); updatePlayerUi()
                } else toast("No se pudo usar esa imagen (máx. 20 MB)")
            }
        }.start()
    }

    private val importSubtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val track = PlayerController.current
        if (uri == null || track == null || !track.isVideo) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val name = uri.toString().lowercase()
        val mime = if (name.contains(".vtt")) "text/vtt" else "application/x-subrip"
        prefs.edit().putString("sub_" + Integer.toHexString(track.uri.hashCode()), uri.toString())
            .putString("submime_" + Integer.toHexString(track.uri.hashCode()), mime).apply()
        if (PlayerController.attachSubtitleToCurrent(uri.toString(), mime)) {
            toast("Subtítulos externos activados 💬")
        } else toast("No se pudieron adjuntar los subtítulos")
    }
    private val exportM3u = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val text = buildString {
            append("#EXTM3U\n")
            store.names().forEach { name ->
                append("#PLAYLIST:$name\n")
                val desc = store.description(name).replace("\n", " ")
                if (desc.isNotBlank()) append("#DESCRIPTION:$desc\n")
                store.tracks(name).forEach { t ->
                    append("#EXTINF:${t.durationMs / 1000},${t.artist} - ${t.title}\n${t.uri}\n")
                }
            }
        }
        runCatching { contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
            .onSuccess { toast("Listas exportadas en M3U 📋") }
            .onFailure { toast("No se pudo exportar el M3U") }
    }
    private val exportBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching { contentResolver.openOutputStream(uri)?.use { it.write(store.exportJson().toByteArray()) } }
            .onSuccess { toast("Copia de seguridad guardada ☁") }.onFailure { toast("No se pudo guardar la copia") }
    }
    private val importBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        Thread {
            val text = leerTextoLimitado(uri, 10_000_000)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
        if (text != null && store.importJson(text)) {
            // Los ids de MediaStore pueden no coincidir (otro teléfono / reinstalación):
            // se re-vinculan con tus archivos al recargar la biblioteca, y se descarta la
            // última cola de la copia porque apunta a esos ids.
            prefs.edit().putBoolean("relink_pendiente", true)
                .remove("ultima_cola_uris").remove("ultima_cola_indice").remove("ultima_cola_posicion").apply()
            toast("Copia restaurada: listas, favoritos y ajustes ☁"); applyTheme(); refresh(); loadLibrary()
        }
        else toast("Esa copia no es válida de Tu Music Flow (máx. 10 MB)")
            }
        }.start()
    }


    private val exportZip = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) Thread {
            val r = runCatching { escribirRespaldoZip(uri) }
            runOnUiThread { toast(if (r.isSuccess) "Respaldo ZIP guardado 📦" else "No se pudo guardar el ZIP") }
        }.start()
    }
    private val importZip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) Thread {
            val ok = runCatching { leerRespaldoZip(uri) }.getOrDefault(false)
            runOnUiThread {
                toast(if (ok) "Respaldo ZIP restaurado 📦" else "Ese ZIP no es válido de Tu Music Flow")
                if (ok) { applyTheme(); refresh(); loadLibrary() }
            }
        }.start()
    }
    private val exportStats = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri != null) runCatching {
            contentResolver.openOutputStream(uri)?.use { it.write(estadisticasCsv().toByteArray()) }
        }.onSuccess { toast("Estadísticas CSV guardadas 📊") }
            .onFailure { toast("No se pudo guardar el CSV") }
    }

    // Borrar con permiso del sistema (Android 11+): el usuario confirma en el diálogo de Android.
    private val deleteRequest = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val track = pendienteArchivo; pendienteArchivo = null
        if (result.resultCode == RESULT_OK && track != null) onArchivoBorrado(track)
        else if (track != null) toast("No se borró el archivo")
    }
    // Renombrar/mover con permiso de escritura del sistema (Android 11+).
    private val writeRequest = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val track = pendienteArchivo; val accion = pendienteAccion; val valor = pendienteValor
        pendienteArchivo = null; pendienteAccion = ""; pendienteValor = ""
        if (result.resultCode == RESULT_OK && track != null) aplicarRenombrarOMover(track, accion, valor)
        else if (track != null) toast("Android no dio permiso para modificar el archivo")
    }

    private val driveAuth = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val data = result.data
        if (result.resultCode != RESULT_OK || data == null) { toast("Google Drive no se conectó"); return@registerForActivityResult }
        runCatching {
            val token = DriveAuth.tokenDeResultado(this, data)
            if (token.isNullOrBlank()) error("Google no devolvió token")
            CloudStore.saveTokens(this, CloudProvider.DRIVE, token, null, 3600)
            toast("Google Drive conectado ☁")
            loadCloud(CloudProvider.DRIVE)
        }.onFailure { toast("Google Drive: ${it.message ?: "no se pudo conectar"}") }
    }

    override fun attachBaseContext(newBase: Context) {
        val p = newBase.getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
        val config = android.content.res.Configuration(newBase.resources.configuration)
        if (p.getBoolean("letra_grande", false)) config.fontScale = 1.18f
        val idioma = p.getString("idioma", "es") ?: "es"
        config.setLocale(java.util.Locale(idioma))
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.zakponeck.tumusicflow.ui.Idioma.codigo =
            getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE).getString("idioma", "es") ?: "es"
        com.zakponeck.tumusicflow.ui.Idioma.en = com.zakponeck.tumusicflow.ui.Idioma.codigo == "en"
        // Si algo tumba la app, guardar el error para mostrarlo al volver (diagnóstico real).
        // Una sola vez por proceso y con applicationContext: no apilar handlers ni fugar Activities.
        if (!crashHandlerInstalado) {
            crashHandlerInstalado = true
            val appCtx = applicationContext
            val previo = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { hilo, error ->
            runCatching {
                val sp = appCtx.getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
                val texto = error.stackTraceToString().take(3000)
                val hist = (sp.getString("errores_historial", "") ?: "")
                sp.edit().putString("ultimo_crash", texto)
                    .putString("errores_historial", (java.util.Date().toString() + "\n" + texto + "\n---\n" + hist).take(12000))
                    .commit()
            }
            previo?.uncaughtException(hilo, error)
            }
        }
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = PlaylistStore(this)
        loadEq10()
        respaldoCarpetaSiToca()
        tab = when (prefs.getString("pantalla_inicial", "INICIO")) {
            "BIBLIOTECA" -> Tab.BIBLIOTECA; "CATEGORIAS" -> Tab.CATEGORIAS
            "LISTAS" -> Tab.LISTAS; "RADIO" -> Tab.RADIO; "VIDEOS" -> Tab.VIDEOS; "BUSCAR" -> Tab.BUSCAR; "AJUSTES" -> Tab.AJUSTES; else -> Tab.INICIO
        }
        root = findViewById(R.id.raiz); panelInicio = findViewById(R.id.panelInicio)
        panelBiblioteca = findViewById(R.id.panelBiblioteca); panelBuscar = findViewById(R.id.panelBuscar)
        panelAjustes = findViewById(R.id.panelAjustes); filaAcciones = findViewById(R.id.filaAcciones)
        listView = findViewById(R.id.lista)
        listView.isFastScrollEnabled = true; listView.isScrollbarFadingEnabled = true
        listView.isSmoothScrollbarEnabled = true
        panelReproductor = findViewById(R.id.panelReproductor)
        saludo = findViewById(R.id.saludo); resumen = findViewById(R.id.resumen)
        seccionInicio = findViewById(R.id.seccionInicio)
        listView = findViewById(R.id.lista); emptyView = findViewById(R.id.vacio)
        searchBox = findViewById(R.id.buscar); nowTitle = findViewById(R.id.ahoraTitulo)
        nowArtist = findViewById(R.id.ahoraArtista); nowData = findViewById(R.id.ahoraDatos)
        nowArt = findViewById(R.id.ahoraPortada); seek = findViewById(R.id.progreso)
        nowArt.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, dp(Diseno.RADIO_PORTADA).toFloat())
            }
        }
        nowArt.clipToOutline = true
        btnPlay = findViewById(R.id.btnPlay)
        panelGrande = findViewById(R.id.panelGrande); filaRuta = findViewById(R.id.filaRuta)
        ruta = findViewById(R.id.ruta)
        btnAccion1 = findViewById(R.id.btnNuevaLista); btnAccion2 = findViewById(R.id.btnImportar)
        grandeTitulo = findViewById(R.id.grandeTitulo); grandeArtista = findViewById(R.id.grandeArtista)
        grandeDatos = findViewById(R.id.grandeDatos); grandePortada = findViewById(R.id.grandePortada)
        marcoPortada = findViewById(R.id.marcoPortada)
        portadaOverlay = findViewById(R.id.portadaOverlay)
        letrasOverlay = findViewById(R.id.letrasOverlay)
        letrasOverlay.setOnClickListener {
            PlayerController.current?.let { showLyrics(it) }
        }
        grandeSeek = findViewById(R.id.grandeProgreso)
        // Buffer visible: tramo ya cargado en gris claro tras el progreso.
        val bufferTint = ColorStateList.valueOf(0xFF8FA3B8.toInt())
        seek.secondaryProgressTintList = bufferTint; grandeSeek.secondaryProgressTintList = bufferTint
        grandeTiempoActual = findViewById(R.id.grandeTiempoActual); grandeTiempoTotal = findViewById(R.id.grandeTiempoTotal)
        btnPlayGrande = findViewById(R.id.btnPlayGrande); btnShuffleGrande = findViewById(R.id.btnAleatorioGrande)
        btnRepeatGrande = findViewById(R.id.btnRepetirGrande); btnFavoritoGrande = findViewById(R.id.btnFavoritoGrande); grandeVideo = findViewById(R.id.grandeVideo)
        marcoVideo = findViewById(R.id.marcoVideo); indicadorVideo = findViewById(R.id.indicadorVideo)
        filaVideoOpciones = findViewById(R.id.filaVideoOpciones); visualizador = findViewById(R.id.visualizador)
        ayudaVideo = findViewById(R.id.ayudaVideo)
        setupFullscreenControls()
        setupVideoGestures()
        setupPlayerGestures()
        radio = mergedRadio()

        findViewById<Button>(R.id.navInicio).setOnClickListener { go(Tab.INICIO) }
        aplicarOrdenNav()
        findViewById<Button>(R.id.navBiblioteca).setOnClickListener { go(Tab.CATEGORIAS) }
        findViewById<Button>(R.id.navBuscar).setOnClickListener { go(Tab.BUSCAR) }
        findViewById<Button>(R.id.navAjustes).setOnClickListener { go(Tab.AJUSTES) }
        findViewById<Button>(R.id.bibAlbumes).setOnClickListener { goCategory(Category.ALBUMES) }
        findViewById<Button>(R.id.bibArtistas).setOnClickListener { goCategory(Category.ARTISTAS) }
        findViewById<Button>(R.id.bibGeneros).setOnClickListener { goCategory(Category.GENEROS) }
        findViewById<Button>(R.id.bibPistas).setOnClickListener { go(Tab.BIBLIOTECA) }
        findViewById<Button>(R.id.bibListas).setOnClickListener { go(Tab.LISTAS) }
        findViewById<Button>(R.id.bibArchivos).setOnClickListener { goCategory(Category.CARPETAS) }
        findViewById<Button>(R.id.bibRadios).setOnClickListener { go(Tab.RADIO) }
        findViewById<Button>(R.id.bibCompositores).setOnClickListener { goCategory(Category.COMPOSITORES) }
        findViewById<Button>(R.id.bibAnos).setOnClickListener { goCategory(Category.ANOS) }
        findViewById<Button>(R.id.bibVideos).setOnClickListener { go(Tab.VIDEOS) }
        findViewById<Button>(R.id.bibIptv)?.setOnClickListener { go(Tab.IPTV) }
        findViewById<Button>(R.id.bibDlna)?.setOnClickListener { showDlna() }
        findViewById<Button>(R.id.bibCompartir)?.setOnClickListener {
            val t = PlayerController.current ?: store.recents().firstOrNull() ?: library.firstOrNull()
            if (t == null) toast("Elige una canción primero") else showShareTrack(t)
        }
        findViewById<Button>(R.id.bibFormatos).setOnClickListener { goCategory(Category.FORMATOS) }
        findViewById<Button>(R.id.bibFavoritos).setOnClickListener { goCategory(Category.FAVORITOS) }
        findViewById<Button>(R.id.ajBuscarAjustes)?.setOnClickListener { showSettingsSearch() }
        findViewById<Button>(R.id.ajInterfaz).setOnClickListener { showSettings() }
        findViewById<Button>(R.id.ajReproduccion).setOnClickListener { showPlaybackSettings() }
        findViewById<Button>(R.id.ajIptv)?.setOnClickListener { showIptvLists() }
        findViewById<Button>(R.id.ajCache).setOnClickListener { askClearCache() }
        findViewById<Button>(R.id.ajAlmacenamiento).setOnClickListener { showStorage() }
        findViewById<Button>(R.id.ajCopia).setOnClickListener { showBackup() }
        findViewById<Button>(R.id.ajAcerca).setOnClickListener { showAbout() }
        // Creditos visibles al pie de Ajustes (zakponeck); tocar abre Acerca de.
        findViewById<View>(R.id.ajCreditos)?.setOnClickListener { showAbout() }
        findViewById<Button>(R.id.btnPersonalizarInicio).setOnClickListener { showHomeCustomize() }
        findViewById<Button>(R.id.btnAjustes).setOnClickListener { showMainMenu() }
        findViewById<androidx.mediarouter.app.MediaRouteButton>(R.id.btnCast)?.let { btn ->
            com.zakponeck.tumusicflow.cast.CastManager.setupRouteButton(this, btn)
        }
        btnAccion1.setOnClickListener { onAction1() }
        btnAccion2.setOnClickListener { onAction2() }
        findViewById<Button>(R.id.btnAtras).setOnClickListener { goBack() }
        findViewById<Button>(R.id.btnGenerosInicio).setOnClickListener { goCategory(Category.GENEROS) }
        findViewById<Button>(R.id.btnArtistasInicio).setOnClickListener { goCategory(Category.ARTISTAS) }
        findViewById<Button>(R.id.btnAlbumesInicio).setOnClickListener { goCategory(Category.ALBUMES) }
        findViewById<Button>(R.id.btnAleatorioInicio).setOnClickListener {
            if (library.isEmpty()) toast("Todavía no cargó tu biblioteca") else {
                PlayerController.shuffle = true
                playAndOpen( library, Random.nextInt(library.size))
            }
        }
        findViewById<Button>(R.id.btnFavoritosInicio).setOnClickListener {
            val favs = store.tracks(PlaylistStore.FAVORITES)
            if (favs.isEmpty()) toast("Aún no tienes favoritos ⭐") else playAndOpen( favs, 0)
        }
        findViewById<Button>(R.id.btnRadioInicio).setOnClickListener { go(Tab.RADIO) }
        findViewById<Button>(R.id.btnDlnaInicio).setOnClickListener { showDlna() }
        findViewById<Button>(R.id.btnCompartirInicio).setOnClickListener {
            val t = PlayerController.current ?: store.recents().firstOrNull() ?: library.firstOrNull()
            if (t == null) toast("Elige una canción primero") else showShareTrack(t)
        }
        findViewById<Button>(R.id.btnEstilosInicio).setOnClickListener { showHomeCustomize() }
        findViewById<Button>(R.id.btnDlnaGrande).setOnClickListener { showDlna() }
        findViewById<Button>(R.id.btnCompartirGrande).setOnClickListener {
            PlayerController.current?.let { showShareTrack(it) } ?: toast("Elige una canción primero")
        }
        panelReproductor.setOnClickListener {
            // Tras un swipe no abrir también el reproductor grande.
            if (System.currentTimeMillis() - miniSwipeAt > 400) openFullPlayer()
        }
        findViewById<Button>(R.id.btnCerrarGrande).setOnClickListener { closeFullPlayer() }
        // ⛶ directo a pantalla completa (video o música); opciones en btnVideoPantalla.
        findViewById<Button>(R.id.btnPantallaCompleta).setOnClickListener { toggleFullscreen() }
        findViewById<Button>(R.id.btnVideoPantalla).setOnClickListener { showVideoScreenOptions() }
        findViewById<Button>(R.id.btnVideoPistas).setOnClickListener { showVideoTracksMenu() }
        findViewById<Button>(R.id.btnEcualizadorGrande).setOnClickListener { showEqualizer() }
        findViewById<Button>(R.id.btnTresPuntosGrande).setOnClickListener {
            val t = PlayerController.current
            if (t == null) toast("Elige una canción primero")
            else onRowLongClicked(Row(t.title, t.subtitle, t),
                RowState(Tab.BIBLIOTECA, null, null, null, PlayerController.queue))
        }
        findViewById<Button>(R.id.btnDatosGrande).setOnClickListener {
            PlayerController.current?.let { showTrackData(it) } ?: toast("Elige una canción primero")
        }
        btnPlayGrande.setOnClickListener { btnPlay.performClick() }
        findViewById<Button>(R.id.btnSiguienteGrande).setOnClickListener { PlayerController.next() }
        findViewById<Button>(R.id.btnAnteriorGrande).setOnClickListener { PlayerController.previous() }
        btnShuffleGrande.setOnClickListener {
            PlayerController.shuffle = !PlayerController.shuffle; updatePlayerUi()
            toast(if (PlayerController.shuffle) "Aleatorio activado 🔀" else "Aleatorio apagado")
        }
        btnRepeatGrande.setOnClickListener {
            val mode = PlayerController.cycleRepeat(); updatePlayerUi()
            toast(when (mode) {
                PlayerController.Repeat.OFF -> "Repetir apagado"
                PlayerController.Repeat.ALL -> "Repetir todo 🔁"
                PlayerController.Repeat.ONE -> "Repetir esta canción 🔂"
            })
        }
        btnFavoritoGrande.setOnClickListener {
            val t = PlayerController.current ?: return@setOnClickListener
            if (store.isFavorite(t)) {
                store.removeFrom(PlaylistStore.FAVORITES, t.uri)
                toast("Quitada de Favoritos")
            } else toast(getString(R.string.agregada_favoritos)).also { store.addFavorite(t) }
            updatePlayerUi(); refresh()
        }
        findViewById<Button>(R.id.btnAgregarGrande).setOnClickListener {
            PlayerController.current?.let { askAddToPlaylist(it) } ?: toast("Elige una canción primero")
        }
        findViewById<Button>(R.id.btnLetrasGrande).setOnClickListener {
            if (PlayerController.current == null) { toast("Elige una canción primero"); return@setOnClickListener }
            val siguiente = when (prefs.getString("letras_modo", "portada")) {
                "portada" -> "pantalla"; "pantalla" -> "apagada"; else -> "portada"
            }
            prefs.edit().putString("letras_modo", siguiente).apply()
            overlayLastText = ""; updateLyricsOverlay()
            toast(when (siguiente) {
                "portada" -> "🎤 Letra sobre la portada"
                "pantalla" -> "🎤 Letra en pantalla completa de la portada"
                else -> "🎤 Letra oculta (mantén presionado Letras para la completa)"
            })
        }
        findViewById<Button>(R.id.btnLetrasGrande).setOnLongClickListener {
            PlayerController.current?.let { showLyrics(it) } ?: toast("Elige una canción primero")
            true
        }
        findViewById<Button>(R.id.btnColaGrande).setOnClickListener {
            closeFullPlayer(); go(Tab.COLA)
        }
        findViewById<Button>(R.id.btnEstadisticasGrande).setOnClickListener { showStats() }
        findViewById<Button>(R.id.btnRadioCancionGrande).setOnClickListener { showRadioSong() }
        grandeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) grandeTiempoActual.text = formatTime(progress.toLong())
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) { seeking = false; PlayerController.seekTo(grandeSeek.progress) }
        })

        btnPlay.setOnClickListener {
            if (PlayerController.current == null && visible.isNotEmpty()) playAndOpen( visible, 0)
            else { ensureNotificationPermission(); PlayerController.toggle() }
        }
        findViewById<Button>(R.id.btnSiguiente).setOnClickListener { PlayerController.next() }
        seek.isEnabled = false
        searchBox.addTextChangedListener(object : TextWatcher {
            private val pending = Runnable { refresh() }
            override fun afterTextChanged(s: Editable?) {
                // Debounce: no refiltrar miles de canciones en cada tecla.
                mainHandler.removeCallbacks(pending); mainHandler.postDelayed(pending, 180)
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        searchBox.setOnEditorActionListener { _, _, _ -> saveRecentSearch(); false }
        searchBox.setOnLongClickListener {
            if (searchBox.text.isNullOrEmpty()) false else { searchBox.setText(""); true }
        }
        listView.setOnItemClickListener { parent, _, position, _ ->
            val adapter = parent.adapter as? RowAdapter
            val row = adapter?.rowAt(position)
            if (adapter != null && row != null) onRowClicked(row, adapter.state)
        }
        listView.setOnItemLongClickListener { parent, _, position, _ ->
            val adapter = parent.adapter as? RowAdapter
            val row = adapter?.rowAt(position)
            adapter != null && row != null && onRowLongClicked(row, adapter.state)
        }

        PlayerController.onChanged = { runOnUiThread {
            val cur = PlayerController.current
            if (cur != null && cur.uri != lastRecentUri) {
                lastRecentUri = cur.uri; if (!cur.isVideo) { store.addRecent(cur); store.incrementPlay(cur) }
                if (tab == Tab.INICIO) refresh()
            }
            applyTrackEq(cur)
            maybeAttachSavedSubtitle(cur)
            applyEqualizerSettings()
            saveLastQueue()
            updatePlayerUi()
        } }
        PlayerController.configure(
            prefs.getInt("crossfade_sec", 0),
            prefs.getBoolean("fade_play_pause", true),
            prefs.getFloat("speed", 1f),
            prefs.getBoolean("normalize", false),
            prefs.getFloat("pitch", 1f),
            prefs.getInt("eq_loudness_mb", 0),
            prefs.getInt("eq_reverb", 0), prefs.getInt("eq_reverb_cantidad", 50)
        )
        PlayerController.sleepFadeSec = prefs.getInt("sleep_fade_sec", 10)
        PlayerController.onQueueEnded = { runOnUiThread { colaInteligente() } }
        PlayerController.setSkipSilence(prefs.getBoolean("omitir_silencios", false))
        leerAccion(intent)
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            am.registerAudioDeviceCallback(audioReanuda, mainHandler)
            am.registerAudioDeviceCallback(audioCb, mainHandler)
            audifonoActual = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.isSink && it.type in tiposAudifono }?.let { nombreDispositivo(it) }
        }
        PlayerController.onSleepEnd = { runOnUiThread { toast("Temporizador de sueño: reproducción pausada 🌙") } }
        PlayerController.onError = { track -> runOnUiThread {
            toast(getString(when {
                track?.isRadio == true -> R.string.error_radio
                track?.isStreamHttp == true -> R.string.error_stream
                else -> R.string.error_local
            }))
        } }

        applyTheme()
        // IPTV/EPG fuera del hilo principal: arranque y scroll sin tirones.
        // loadIptvAsync marca «cargando» y refresca IPTV al terminar.
        loadIptvAsync()
        // EPG: si no abres en IPTV, espera a que la primera pantalla respire;
        // la guía llega igual antes de que entres a tus canales.
        mainHandler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            Thread {
                loadEpg()
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && tab == Tab.IPTV) refresh()
                }
            }.start()
        }, if (tab == Tab.IPTV) 0L else 1_500L)
        setupAccessibility()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!goBack()) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
        applyWindowInsets()
        setupSwipeTabs()
        setupMiniSwipe()
        runCatching {
            ContextCompat.registerReceiver(this, volumenReceiver,
                android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        mainHandler.postDelayed({ sincronizarAlAbrir() }, 10_000)
        requestAudioIfNeeded()
        refresh(); updatePlayerUi()
        handleOAuthIntent(intent)
        if (!prefs.getBoolean("bienvenida_hecha", false)) {
            mainHandler.postDelayed({ if (!isFinishing && !isDestroyed) showWelcome() }, 600)
        }
        prefs.getString("ultimo_crash", null)?.let { crash ->
            prefs.edit().remove("ultimo_crash").apply()
            dlg().setTitle("La app se cerró la vez pasada")
                .setMessage("Guardé el error para corregirlo (Ajustes → Errores de la app):\n\n" + crash.take(1200))
                .setNeutralButton("Copiar reporte") { _, _ -> copiarTexto("Error Tu Music Flow", crash) }
                .setPositiveButton("Cerrar", null).show()
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::root.isInitialized) {
            ViewCompat.requestApplyInsets(root)
            root.post {
                if (pantallaCompleta) {
                    root.setPadding(0, 0, 0, 0)
                    marcoVideo.layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    applyImmersive(force = true)
                }
                fitFullPlayer()
                if (::panelGrande.isInitialized && panelGrande.visibility == View.VISIBLE) {
                    updatePlayerUi()
                }
            }
        }
        if (prefs.getString("tema", "oscuro") == "sistema" && ::root.isInitialized) {
            applyTheme(); refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!mediaObserverRegistrado && (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) ==
                PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED)) {
            mediaObserverRegistrado = runCatching {
                contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
                contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
                true
            }.getOrDefault(false)
        }
        mainHandler.removeCallbacks(ticker); mainHandler.post(ticker); updatePlayerUi()
        if (prefs.getBoolean("agitar", false)) registrarAgitar()
        // Refresca biblioteca si lleva más de 5 min (canciones nuevas/borradas).
        if (lastLibraryLoadMs > 0 && System.currentTimeMillis() - lastLibraryLoadMs > 300_000 &&
            (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) ==
                PackageManager.PERMISSION_GRANTED ||
             ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED)) loadLibrary()
    }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Presion de memoria (multitarea, foldable, TV con poca RAM): soltar
        // portadas cacheadas en vez de que Android mate la app y la musica.
        ArtworkLoader.trim(level)
    }
    override fun onLowMemory() {
        super.onLowMemory()
        ArtworkLoader.clearCache()
    }
    override fun onPause() {
        mainHandler.removeCallbacks(recargaRunnable)
        if (mediaObserverRegistrado) {
            runCatching { contentResolver.unregisterContentObserver(mediaObserver) }
            mediaObserverRegistrado = false
        }
        // La alarma puede abrir sobre la pantalla de bloqueo; no dejarlo activo siempre.
        runCatching { setShowWhenLocked(false); setTurnScreenOn(false) }
        sensores?.unregisterListener(agitarListener)
        if (::store.isInitialized && escuchaPendienteMs > 0L) {
            store.addListenMs(escuchaPendienteMs); escuchaPendienteMs = 0L
        }
        saveLastQueue(force = true); mainHandler.removeCallbacks(ticker)
        if (::visualizador.isInitialized) visualizador.release()
        if (::store.isInitialized && prefs.getBoolean("backup_auto", false) && !copiaAutoEnCurso) {
            val intervaloMs = when (prefs.getString("backup_auto_intervalo", "salir")) {
                "diario" -> 86_400_000L; "semanal" -> 604_800_000L; else -> 0L
            }
            if (System.currentTimeMillis() - prefs.getLong("backup_auto_fecha", 0L) >= intervaloMs) {
                // Exportar (listas de miles) y escribir el JSON en el hilo
                // principal al pausar/salir se notaba como tirón y arriesgaba
                // ANR con bibliotecas grandes: va en segundo plano, una sola
                // vez a la vez, y la fecha solo avanza si la escritura sale.
                copiaAutoEnCurso = true
                val storeRef = store; val dirRef = filesDir; val prefsRef = prefs
                Thread {
                    val ok = runCatching {
                        val destino = java.io.File(dirRef, "copia-automatica.json")
                        val tmp = java.io.File(dirRef, "copia-automatica.json.tmp")
                        tmp.writeText(storeRef.exportJson())
                        if (!tmp.renameTo(destino)) { tmp.copyTo(destino, overwrite = true); tmp.delete() }
                    }.isSuccess
                    if (ok) prefsRef.edit().putLong("backup_auto_fecha", System.currentTimeMillis()).apply()
                    copiaAutoEnCurso = false
                }.start()
            }
        }
        super.onPause()
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (handleOAuthIntent(intent)) return
        leerAccion(intent)
        if (accionPendiente != null) { procesarAccion(); return }
        if (PlayerController.current != null) openFullPlayer()
    }
    override fun onDestroy() {
        focoRunnable?.let { mainHandler.removeCallbacks(it) }
        restaurarFoco()
        fundidoAlarma?.let { mainHandler.removeCallbacks(it) }
        runCatching { PlayerController.exoPlayer?.volume = 1f }
        runCatching { unregisterReceiver(volumenReceiver) }
        saveLastQueue(force = true)
        // Ningún delayed (ticker, recarga, fundidos) debe retener la Activity muerta.
        mainHandler.removeCallbacksAndMessages(null)
        // La compuerta de hojas es global: si una hoja/diálogo se estaba
        // cerrando justo al destruirse la pantalla, su delayed de soltar
        // la cola acaba de borrarse arriba y la compuerta quedaría
        // «cerrando» para siempre: en la siguiente apertura ningún menú
        // volvería a abrir. Se olvida la cola de la pantalla muerta.
        CompuertaHojas.gate.limpiar()
        if (::visualizador.isInitialized) visualizador.release()
        // No fugar la Activity: el controlador es objeto global.
        PlayerController.onChanged = null
        PlayerController.onError = null
        PlayerController.sleepFadeSec = prefs.getInt("sleep_fade_sec", 10)
        PlayerController.onSleepEnd = null
        PlayerController.onQueueEnded = null
        runCatching { (getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).unregisterAudioDeviceCallback(audioCb) }
        runCatching { (getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).unregisterAudioDeviceCallback(audioReanuda) }
        showSystemBars()
        super.onDestroy()
    }

    /** Transición ligera de lista: desvanecer + deslizar suave, sin librerías. */
    private fun animateList(direction: Int = 1) {
        if (!::listView.isInitialized) return
        listView.animate().cancel(); panelInicio.animate().cancel()
        listView.alpha = 0.35f
        listView.translationX = 36f * direction
        listView.animate().alpha(1f).translationX(0f).setDuration(200).start()
        if (::panelInicio.isInitialized && panelInicio.visibility == View.VISIBLE) {
            panelInicio.alpha = 0.5f
            panelInicio.animate().alpha(1f).setDuration(200).start()
        }
    }
    private fun go(newTab: Tab) {
        if (newTab == Tab.IPTV && iptv.isEmpty() && !iptvCargando && iptvFiles().isNotEmpty()) {
            // Entrar a IPTV con lista guardada pero sin canales en memoria
            // (arranque aún cargando o carga fallida): cargar ya, no en blanco.
            tab = Tab.IPTV; openPlaylist = null; category = null; categoryValue = null
            refresh(); loadIptvAsync(); return
        }
        if (newTab == tab && openPlaylist == null && category == null) { refresh(); return }
        val direction = if (newTab.ordinal >= tab.ordinal) 1 else -1
        tab = newTab; openPlaylist = null
        // Sin estado residual de categoría al salir de Biblioteca/Categorías.
        category = null; categoryValue = null
        refresh(); animateList(direction)
    }
    private fun goCategory(cat: Category) {
        tab = Tab.CATEGORIAS; openPlaylist = null; category = cat; categoryValue = null
        refresh(); animateList(1)
    }
    /** Al reproducir se abre el reproductor grande (ajustable); el mini solo queda al salir. */

    /** Radios incluidas + importadas guardadas, sin duplicar por URL. */
    private fun mergedRadio(): List<Track> {
        val bundled = runCatching { MusicRepository.loadBundledRadio(this) }.getOrDefault(emptyList())
        val importedText = prefs.getString("radio_importada_m3u", "").orEmpty()
        val imported = if (importedText.isBlank()) emptyList()
            else runCatching { M3uParser.parse(importedText) }.getOrDefault(emptyList())
        return (bundled + imported).distinctBy { it.uri }
    }

    /** Búsqueda sin acentos: "cancion" encuentra "Canción", "nino" encuentra "niño". */
    private fun sinAcentos(text: String): String =
        com.zakponeck.tumusicflow.core.Busqueda.normalizar(text)

    @Volatile private var copiaAutoEnCurso = false
    private var lastQueueSaveMs = 0L
    private var lastQueueSaveKey: String? = null
    /**
     * Recuerda última cola, índice y posición. Con cola de miles, unir todos
     * los URIs cada 5 s inflaba las prefs: solo si cambió pista/índice o
     * cada 30 s sonando; onPause(force) cubre la salida.
     */
    private fun saveLastQueue(force: Boolean = false) {
        val queue = PlayerController.queue
        if (queue.isEmpty()) return
        val now = System.currentTimeMillis()
        // Identidad de la lista: editar el centro de la cola (mover, quitar,
        // agregar siguiente) crea otra lista aunque tamaño/índice/actual no
        // cambien; antes ese cambio podía no guardarse si la app moría.
        val key = System.identityHashCode(queue).toString() + "|" + queue.size + "|" +
            PlayerController.index + "|" + (PlayerController.current?.uri ?: "")
        if (!force && key == lastQueueSaveKey &&
            (!PlayerController.isPlaying || now - lastQueueSaveMs < 30_000L)) return
        if (!force && key != lastQueueSaveKey && now - lastQueueSaveMs < 2_000L) return
        lastQueueSaveMs = now; lastQueueSaveKey = key
        prefs.edit()
            .putString("ultima_cola_uris", queue.joinToString("\n") { it.uri })
            .putInt("ultima_cola_indice", PlayerController.index)
            .putInt("ultima_cola_posicion", PlayerController.positionMs)
            .putBoolean("ultima_cola_aleatorio", PlayerController.shuffle)
            .putString("ultima_cola_repetir", PlayerController.repeat.name)
            .apply()
    }
    private var queueRestored = false
    private fun restoreLastQueue() {
        if (queueRestored || PlayerController.current != null) return
        val uris = prefs.getString("ultima_cola_uris", "").orEmpty()
            .split("\n").filter { it.isNotBlank() }
        if (uris.isEmpty()) return
        val byUri = (library + videos + radio + iptv + store.recents() +
            store.names().flatMap { store.tracks(it) }).associateBy { it.uri }
        val tracks = uris.mapNotNull { byUri[it] }
        // Cola con canales aún cargando: esperar a loadIptvAsync en vez de
        // restaurar a medias y dar la cola por restaurada.
        if (!iptvCargaTerminada && iptvFiles().isNotEmpty() && tracks.size < uris.size) return
        if (tracks.isEmpty()) return
        queueRestored = true
        PlayerController.shuffle = prefs.getBoolean("ultima_cola_aleatorio", false)
        PlayerController.repeat = runCatching {
            PlayerController.Repeat.valueOf(prefs.getString("ultima_cola_repetir", "OFF") ?: "OFF")
        }.getOrDefault(PlayerController.Repeat.OFF)
        val savedIndex = prefs.getInt("ultima_cola_indice", 0)
        val savedUri = uris.getOrNull(savedIndex)
        val index = tracks.indexOfFirst { it.uri == savedUri }.coerceAtLeast(0)
        PlayerController.restoreQueue(this, tracks, index,
            prefs.getInt("ultima_cola_posicion", 0).toLong())
    }

    /** Textos de accesibilidad para botones de solo icono. */
    private fun setupAccessibility() {
        val labels = mapOf(
            R.id.btnPlay to "Reproducir o pausar", R.id.btnSiguiente to "Siguiente canción",
            R.id.btnPlayGrande to "Reproducir o pausar", R.id.btnSiguienteGrande to "Siguiente canción",
            R.id.btnAnteriorGrande to "Canción anterior", R.id.btnAleatorioGrande to "Aleatorio",
            R.id.btnRepetirGrande to "Repetir", R.id.btnCerrarGrande to "Cerrar reproductor grande",
            R.id.btnDatosGrande to "Datos de la canción", R.id.btnAtras to "Atrás",
            R.id.navInicio to "Inicio", R.id.navBiblioteca to "Biblioteca",
            R.id.navBuscar to "Buscar", R.id.navAjustes to "Ajustes",
            R.id.grandeProgreso to "Progreso de la canción",
            R.id.progreso to "Progreso de la canción",
            R.id.visualizador to "Visualizador de audio",
            R.id.buscar to "Buscar música",
            R.id.btnPantallaCompleta to "Pantalla completa",
            R.id.btnVideoPantalla to "Pantalla y zoom del video",
            R.id.btnVideoPistas to "Audio y subtítulos del video",
            R.id.btnEcualizadorGrande to "Efectos y ecualizador",
            R.id.btnFavoritoGrande to "Favorito",
            R.id.btnAgregarGrande to "Agregar a una lista",
            R.id.btnLetrasGrande to "Letras offline: toca para cambiar, mantén para ver completa",
            R.id.btnColaGrande to "Cola de reproducción",
            R.id.btnEstadisticasGrande to "Estadísticas de escucha",
            R.id.btnRadioCancionGrande to "Radio de esta canción",
            R.id.btnDlnaGrande to "Enviar por DLNA o UPnP",
            R.id.btnCompartirGrande to "Compartir canción",
            R.id.btnDlnaInicio to "Enviar por DLNA o UPnP",
            R.id.btnCompartirInicio to "Compartir canción",
            R.id.btnPersonalizarInicio to "Personalizar inicio",
            R.id.btnAjustes to "Abrir menú principal",
            R.id.btnCast to "Enviar a Chromecast"
        )
        for ((id, label) in labels) findViewById<View>(id)?.contentDescription = label
        panelReproductor.contentDescription = "Reproductor actual, toca para abrir en grande"
    }
    private fun playAndOpen(tracks: List<Track>, index: Int) {
        ensureNotificationPermission()
        val needsCloud = tracks.any { it.isCloud }
        if (!needsCloud) {
            PlayerController.playQueue(this, tracks, index)
            if (prefs.getBoolean("abrir_reproductor_auto", true)) openFullPlayer()
            return
        }
        // Nube: renovar token y resolver enlaces temporales (Dropbox/pCloud)
        // fuera del hilo principal; cola acotada alrededor de la elegida.
        toast("Preparando desde la nube ☁")
        Thread {
            val result = runCatching {
                val start = (index - 5).coerceAtLeast(0)
                val slice = tracks.subList(start, minOf(tracks.size, start + 12))
                val newIndex = index - start
                val providers = slice.mapNotNull { CloudApi.providerOf(it) }.distinct()
                providers.forEach { prov ->
                    if (prov != CloudProvider.WEBDAV && prov != CloudProvider.PCLOUD) {
                        CloudApi.freshToken(this, prov)
                    }
                }
                // Resolver solo la elegida y las 3 siguientes: cada enlace
                // temporal es una llamada HTTP y esperar 60 frenaba el play.
                val resolved = slice.mapIndexed { i, tr ->
                    if (i in newIndex..newIndex + 3 && CloudApi.needsResolve(tr))
                        CloudApi.resolvePlayable(this, tr) else tr
                }
                resolved to newIndex
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { (resolved, newIndex) ->
                    PlayerController.playQueue(this, resolved, newIndex)
                    if (prefs.getBoolean("abrir_reproductor_auto", true)) openFullPlayer()
                }.onFailure { toast("Nube: ${it.message ?: "no se pudo reproducir"}") }
            }
        }.start()
    }
    private fun openFullPlayer() {
        if (PlayerController.current == null) { toast("Elige una canción y luego toca el reproductor para abrirlo en grande 🎵"); return }
        if (panelGrande.visibility == View.VISIBLE) { updatePlayerUi(); return }
        panelGrande.visibility = View.VISIBLE; fitFullPlayer(); updatePlayerUi(); applyPlayerStyle()
        applyImmersive(); aplicarPantallaEncendida(true)
        panelGrande.alpha = 0f; panelGrande.translationY = 90f; panelGrande.scaleX = 0.97f; panelGrande.scaleY = 0.97f
        panelGrande.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(300).setInterpolator(DecelerateInterpolator()).start()
        attachVisualizer()
    }

    /**
     * Inmersivo en reproductor grande/video: oculta teclas de navegación y
     * barra de estado; deslizar desde el borde las muestra temporalmente.
     * Ajuste "mantener barras visibles" lo apaga.
     */
    private fun applyImmersive(force: Boolean = false) {
        if (!force && prefs.getBoolean("barras_siempre_visibles", false)) { showSystemBars(); return }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (force) { window.statusBarColor = Color.BLACK; window.navigationBarColor = Color.BLACK }
        val controller = WindowInsetsControllerCompat(window, root)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        ViewCompat.requestApplyInsets(root)
    }
    private fun showSystemBars() {
        val controller = WindowInsetsControllerCompat(window, root)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        controller.show(WindowInsetsCompat.Type.systemBars())
        if (!pantallaCompleta) {
            if (Build.VERSION.SDK_INT >= 28) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                }
            }
            if (::root.isInitialized) {
                val p = palette(); window.statusBarColor = p.bg; window.navigationBarColor = p.bg
            }
        }
        ViewCompat.requestApplyInsets(root)
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Al volver (notificación, diálogo de permiso) reaplica inmersivo sin
        // tapar controles: los insets de root dejan el espacio de las barras.
        if (hasFocus && ::panelGrande.isInitialized && panelGrande.visibility == View.VISIBLE) {
            fitFullPlayer(); applyImmersive(pantallaCompleta)
        }
    }
    /** Portada adaptable: aprovecha el alto libre para que no quede hueco abajo. */
    private fun fitFullPlayer() {
        if (!::grandePortada.isInitialized) return
        val metrics = resources.displayMetrics
        val landscape = metrics.widthPixels > metrics.heightPixels
        val panelH = if (::panelGrande.isInitialized && panelGrande.height > 0) panelGrande.height else metrics.heightPixels
        // Ancho real ya sin insets/cutout: en horizontal la portada no se
        // sale por el lado de la cámara ni queda cortada al girar.
        val panelW = if (::panelGrande.isInitialized && panelGrande.width > 0) panelGrande.width else metrics.widthPixels
        val byWidth = (panelW - dp(32)).coerceAtLeast(dp(140))
        // Alto fijo aprox: cabecera, visualizador, títulos, progreso, controles y acciones.
        val fixed = dp(if (landscape) 332 else 374)
        val byHeight = panelH - fixed
        val factor = when (prefs.getString("portada_tamano", "grande")) {
            "chica" -> 0.62f; "mediana" -> 0.82f; "completa" -> 1.12f; else -> 1f
        }
        val size = (minOf(byWidth, byHeight) * factor).toInt()
            .coerceIn(dp(140), byWidth.coerceAtLeast(dp(140)))
        if (::marcoPortada.isInitialized && marcoPortada.layoutParams.width != size) {
            marcoPortada.layoutParams = marcoPortada.layoutParams.apply {
                width = size; height = size
            }
            marcoPortada.requestLayout()
        }
    }
    private fun attachVisualizer() {
        if (ahorroActivo()) { visualizador.release(); visualizador.visibility = View.GONE; return }
        if (PlayerController.current?.isVideo == true) { visualizador.visibility = View.GONE; return }
        visualizador.mode = prefs.getInt("vis_modo", 0)
        visualizador.visibility = if (visualizador.mode == 5) View.GONE else View.VISIBLE
        visualizador.accentColor = playerAccent()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            visualizador.attach(PlayerController.audioSessionId)
        } else {
            // Sin permiso el visualizador queda en reposo; se pide una vez al abrir en grande.
            if (!prefs.getBoolean("vis_permiso_pedido", false)) {
                prefs.edit().putBoolean("vis_permiso_pedido", true).apply()
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 77)
            }
        }
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 77 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED &&
            panelGrande.visibility == View.VISIBLE) attachVisualizer()
        if (requestCode == 78) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                PlaybackService.refresh(this)
                toast("Notificación del reproductor activada 🔔")
            } else toast("Sin permiso no aparece el reproductor en la barra de notificaciones")
        }
    }
    /** Atrás por niveles: reproductor grande → grupo → categorías → lista. */
    private fun closeFullPlayer() {
        aplicarPantallaEncendida(false)
        if (pantallaCompleta) toggleFullscreen()
        showSystemBars()
        brilloOriginal?.let { window.attributes = window.attributes.apply { screenBrightness = it } }
        brilloOriginal = null
        if (::grandeVideo.isInitialized) grandeVideo.player = null
        visualizador.release()
        panelGrande.animate().alpha(0f).translationY(70f).scaleX(0.98f).scaleY(0.98f)
            .setDuration(240).setInterpolator(DecelerateInterpolator()).withEndAction {
                panelGrande.visibility = View.GONE; panelGrande.alpha = 1f; panelGrande.translationY = 0f
                panelGrande.scaleX = 1f; panelGrande.scaleY = 1f
            }.start()
    }
    private fun botonFullscreen(texto: String, descripcion: String, accion: () -> Unit): Button =
        Button(this).apply {
            text = texto; contentDescription = descripcion
            setTextColor(Color.WHITE); textSize = 15f; minWidth = dp(56); minHeight = dp(56)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat(); setColor(0x99000000.toInt())
            }
            setOnClickListener { accion(); mostrarControlesFullscreen() }
        }

    private fun setupFullscreenControls() {
        val marco = marcoVideo as FrameLayout
        tituloFullscreen = TextView(this).apply {
            tag = "fullscreen"; setTextColor(Color.WHITE); textSize = 17f; maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
        }
        btnPlayFullscreen = botonFullscreen("⏸", "Pausar") {
            PlayerController.toggle(); actualizarControlesFullscreen()
        }
        btnModoFullscreen = botonFullscreen("Ajustar", "Cambiar ajuste de pantalla") {
            val siguiente = VideoLayout.nextMode(prefs.getString("video_modo", "AJUSTAR"))
            prefs.edit().putString("video_modo", siguiente).apply()
            applyVideoScreenMode(); actualizarControlesFullscreen()
            showVideoIndicator(when (siguiente) {
                "LLENAR" -> "Llenar / recortar"; "ESTIRAR" -> "Estirar"; else -> "Ajustar"
            })
        }
        val arriba = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(botonFullscreen("⌄", "Salir de pantalla completa") { toggleFullscreen() })
            addView(tituloFullscreen, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12); marginEnd = dp(12)
            })
            addView(botonFullscreen("🪟 PiP", "Ventana flotante") { enterVideoPip() })
        }
        val abajo = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            addView(botonFullscreen("⏮", "Canal o video anterior") { PlayerController.previous() })
            addView(btnPlayFullscreen, LinearLayout.LayoutParams(dp(72), dp(64)).apply {
                marginStart = dp(14); marginEnd = dp(14)
            })
            addView(botonFullscreen("⏭", "Canal o video siguiente") { PlayerController.next() })
            addView(btnModoFullscreen, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56)).apply { marginStart = dp(14) })
        }
        controlesFullscreen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            isClickable = false; isFocusable = false
            setPadding(dp(16), dp(12), dp(16), dp(16))
            addView(arriba, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(1, 0, 1f))
            addView(abajo, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        ViewCompat.setOnApplyWindowInsetsListener(controlesFullscreen) { v, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout())
            v.setPadding(dp(16) + safe.left, dp(12) + safe.top,
                dp(16) + safe.right, dp(16) + safe.bottom)
            insets
        }
        marco.addView(controlesFullscreen, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun actualizarControlesFullscreen() {
        if (!::controlesFullscreen.isInitialized) return
        tituloFullscreen.text = PlayerController.current?.title.orEmpty()
        btnPlayFullscreen.text = if (PlayerController.isPlaying) "⏸" else "▶"
        btnPlayFullscreen.contentDescription = if (PlayerController.isPlaying) "Pausar" else "Reproducir"
        btnModoFullscreen.text = when (prefs.getString("video_modo", "AJUSTAR")) {
            "LLENAR" -> "Recortar"; "ESTIRAR" -> "Estirar"; else -> "Ajustar"
        }
    }

    private fun mostrarControlesFullscreen() {
        if (!pantallaCompleta || !::controlesFullscreen.isInitialized) return
        actualizarControlesFullscreen()
        mainHandler.removeCallbacks(ocultarControlesFullscreen)
        controlesFullscreen.animate().cancel()
        controlesFullscreen.visibility = View.VISIBLE; controlesFullscreen.alpha = 1f
        mainHandler.postDelayed(ocultarControlesFullscreen, 3_000L)
    }

    private fun alternarControlesFullscreen() {
        if (::controlesFullscreen.isInitialized &&
            controlesFullscreen.visibility == View.VISIBLE && controlesFullscreen.alpha > 0.5f) {
            mainHandler.removeCallbacks(ocultarControlesFullscreen)
            controlesFullscreen.visibility = View.GONE
        } else mostrarControlesFullscreen()
    }

    private fun enterVideoPip() {
        if (Build.VERSION.SDK_INT < 26 || PlayerController.current?.isVideo != true) {
            toast("Reproduce un video primero 🎬"); return
        }
        if (::controlesFullscreen.isInitialized) controlesFullscreen.visibility = View.GONE
        val exo = PlayerController.exoPlayer
        val track = PlayerController.current
        val w = exo?.videoSize?.width?.takeIf { it > 0 } ?: track?.width?.takeIf { it > 0 } ?: 16
        val h = exo?.videoSize?.height?.takeIf { it > 0 } ?: track?.height?.takeIf { it > 0 } ?: 9
        val ratio = (w.toFloat() / h.toFloat()).coerceIn(0.42f, 2.39f)
        runCatching {
            enterPictureInPictureMode(android.app.PictureInPictureParams.Builder()
                .setAspectRatio(android.util.Rational((ratio * 1000).toInt(), 1000)).build())
        }.onFailure { toast("PiP no disponible en este teléfono") }
    }

    private fun toggleFullscreen() {
        if (!pantallaCompleta && PlayerController.current?.isVideo != true) {
            // Música: inmersivo horizontal sin mover el marco de video oculto.
            pantallaCompleta = true
            applyImmersive(force = true)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            ViewCompat.requestApplyInsets(root)
            return
        }
        pantallaCompleta = !pantallaCompleta
        if (pantallaCompleta) {
            if (panelGrande.visibility != View.VISIBLE) openFullPlayer()
            val padre = marcoVideo.parent as? ViewGroup
            if (padre != null && padre !== root) {
                marcoPadrePrevio = padre
                marcoIndicePrevio = padre.indexOfChild(marcoVideo)
                marcoParamsPrevios = marcoVideo.layoutParams
                padre.removeView(marcoVideo)
                (root as ViewGroup).addView(marcoVideo, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            } else {
                marcoVideo.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            marcoVideo.visibility = View.VISIBLE
            marcoVideo.setBackgroundColor(Color.BLACK)
            if (::ayudaVideo.isInitialized) ayudaVideo.visibility = View.GONE
            root.setPadding(0, 0, 0, 0)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            applyImmersive(force = true)
            mostrarControlesFullscreen()
        } else {
            mainHandler.removeCallbacks(ocultarControlesFullscreen)
            if (::controlesFullscreen.isInitialized) controlesFullscreen.visibility = View.GONE
            if (::ayudaVideo.isInitialized) ayudaVideo.visibility = View.VISIBLE
            val padreActual = marcoVideo.parent as? ViewGroup
            val destino = marcoPadrePrevio ?: ((panelGrande as? ViewGroup)?.getChildAt(0) as? ViewGroup)
            if (padreActual != null && destino != null && padreActual !== destino) {
                padreActual.removeView(marcoVideo)
                val indice = marcoIndicePrevio.coerceIn(0, destino.childCount)
                destino.addView(marcoVideo, indice)
            }
            marcoVideo.layoutParams = (marcoParamsPrevios as? LinearLayout.LayoutParams)?.apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT; height = videoHeightForRatio(); topMargin = dp(14)
            } ?: LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, videoHeightForRatio()).apply { topMargin = dp(14) }
            marcoPadrePrevio = null; marcoIndicePrevio = -1; marcoParamsPrevios = null
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            if (::panelGrande.isInitialized && panelGrande.visibility == View.VISIBLE) applyImmersive()
            else showSystemBars()
            ViewCompat.requestApplyInsets(root)
        }
        marcoVideo.requestLayout(); applyVideoScreenMode()
    }

    // ---------- Video suave: gestos, pantalla/zoom y pistas ----------
    private fun showVideoIndicator(text: String) {
        indicadorVideo.text = text
        indicadorVideo.visibility = View.VISIBLE
        indicadorVideo.alpha = 1f
        indicadorVideo.animate().cancel()
        indicadorVideo.animate().alpha(0f).setStartDelay(650).setDuration(350)
            .withEndAction { indicadorVideo.visibility = View.GONE; indicadorVideo.alpha = 1f }.start()
    }

    @Suppress("ClickableViewAccessibility")
    private fun setupVideoGestures() {
        val listener = View.OnTouchListener { view, event ->
            if (PlayerController.current?.isVideo != true) return@OnTouchListener false
            view.parent?.requestDisallowInterceptTouchEvent(true)
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gestoX = event.x; gestoY = event.y; gestoModo = 0
                    gestoVolumenInicial = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (brilloOriginal == null) brilloOriginal = window.attributes.screenBrightness
                    gestoBrilloInicial = window.attributes.screenBrightness.takeIf { it >= 0f } ?: 0.5f
                    gestoPosInicial = PlayerController.positionMs; gestoObjetivo = gestoPosInicial
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - gestoX; val dy = event.y - gestoY
                    if (gestoModo == 0 && (kotlin.math.abs(dx) > 24 || kotlin.math.abs(dy) > 24)) {
                        gestoModo = if (kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.4f) 3
                                    else if (gestoX < view.width / 2f) 1 else 2
                    }
                    when (gestoModo) {
                        1 -> { // izquierda: brillo de esta ventana
                            val b = (gestoBrilloInicial - dy / view.height.coerceAtLeast(1)).coerceIn(0.01f, 1f)
                            window.attributes = window.attributes.apply { screenBrightness = b }
                            showVideoIndicator("☀ ${(b * 100).toInt()}%")
                        }
                        2 -> { // derecha: volumen multimedia
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val v = (gestoVolumenInicial - dy / view.height.coerceAtLeast(1) * max)
                                .toInt().coerceIn(0, max)
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                            showVideoIndicator("🔊 ${v * 100 / max}%")
                        }
                        3 -> { // horizontal: buscar con vista previa, salta al soltar
                            val dur = PlayerController.durationMs
                            if (dur > 0) {
                                val delta = (dx / view.width.coerceAtLeast(1) * dur * 0.5f).toInt()
                                gestoObjetivo = (gestoPosInicial + delta).coerceIn(0, dur)
                                showVideoIndicator("${if (delta >= 0) "⏩" else "⏪"} ${formatTime(gestoObjetivo.toLong())} / ${formatTime(dur.toLong())}")
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    when (gestoModo) {
                        3 -> PlayerController.seekTo(gestoObjetivo)
                        0 -> {
                            val now = System.currentTimeMillis()
                            if (now - ultimoToqueVideo < 320) {
                                ultimoToqueVideo = 0L
                                if (event.x < view.width * 0.4f) {
                                    PlayerController.seekBy(-10_000); showVideoIndicator("⏪ -10 s")
                                } else if (event.x > view.width * 0.6f) {
                                    PlayerController.seekBy(10_000); showVideoIndicator("⏩ +10 s")
                                } else {
                                    PlayerController.toggle()
                                    showVideoIndicator(if (PlayerController.isPlaying) "▶" else "⏸")
                                }
                            } else {
                                ultimoToqueVideo = now; ultimoToqueX = event.x
                                // Toque simple: espera por si viene el segundo; si no, play/pausa.
                                mainHandler.postDelayed({
                                    if (ultimoToqueVideo == now && PlayerController.current?.isVideo == true &&
                                        panelGrande.visibility == View.VISIBLE) {
                                        if (pantallaCompleta) alternarControlesFullscreen()
                                        else {
                                            PlayerController.toggle()
                                            showVideoIndicator(if (PlayerController.isPlaying) "▶" else "⏸")
                                        }
                                    }
                                }, 330)
                            }
                        }
                    }
                    if (pantallaCompleta && gestoModo != 0) mostrarControlesFullscreen()
                    gestoModo = 0
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false); gestoModo = 0; true
                }
                else -> false
            }
        }
        marcoVideo.setOnTouchListener(listener)
        grandeVideo.setOnTouchListener(listener)
    }

    private fun videoHeightForRatio(): Int {
        val panelW = if (::panelGrande.isInitialized && panelGrande.width > 0) panelGrande.width
            else resources.displayMetrics.widthPixels
        val width = (panelW - dp(32)).coerceAtLeast(dp(160))
        val track = PlayerController.current
        val ratio = when (prefs.getString("video_ratio", "ORIGINAL")) {
            "16:9" -> 16f / 9f
            "4:3" -> 4f / 3f
            "21:9" -> 21f / 9f
            "1:1" -> 1f
            else -> if (track != null && track.width > 0 && track.height > 0)
                track.width.toFloat() / track.height else 16f / 9f
        }
        // En horizontal el 40% del alto puede quedar bajo el mínimo: VideoLayout
        // sube el máximo al mínimo en vez de crear un rango vacío (crash 432<450).
        return VideoLayout.height(width, ratio, dp(150), (resources.displayMetrics.heightPixels * 0.40f).toInt())
    }

    /** Ajustar / llenar-recortar / estirar + zoom + relación de aspecto guardados. */
    private fun applyVideoScreenMode() {
        if (!::grandeVideo.isInitialized) return
        grandeVideo.resizeMode = when (prefs.getString("video_modo", "AJUSTAR")) {
            "LLENAR" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            "ESTIRAR" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        val zoom = prefs.getFloat("video_zoom", 1f).coerceIn(1f, 2.5f)
        grandeVideo.scaleX = zoom; grandeVideo.scaleY = zoom
        if (!pantallaCompleta && ::marcoVideo.isInitialized) {
            marcoVideo.layoutParams = marcoVideo.layoutParams.apply { height = videoHeightForRatio() }
            marcoVideo.requestLayout()
        }
    }

    private fun showVideoScreenOptions() {
        if (PlayerController.current?.isVideo != true) { toggleFullscreen(); return }
        val modo = prefs.getString("video_modo", "AJUSTAR")
        val ratio = prefs.getString("video_ratio", "ORIGINAL")
        val zoom = prefs.getFloat("video_zoom", 1f)
        fun pick(key: String, value: String, label: String) {
            prefs.edit().putString(key, value).apply(); applyVideoScreenMode(); toast("Pantalla: $label"); showVideoScreenOptions()
        }
        fun zoomTo(value: Float) {
            prefs.edit().putFloat("video_zoom", value.coerceIn(1f, 2.5f)).apply(); applyVideoScreenMode(); showVideoScreenOptions()
        }
        sheet().title("Pantalla del video", "Modo ${modo?.lowercase()} · zoom ${"%.2f".format(zoom)}x · relación $ratio")
            .item("⛶", if (pantallaCompleta) "Salir de pantalla completa" else "Pantalla completa") { toggleFullscreen() }
            .section("Modo")
            .item(if (modo == "AJUSTAR") "✓" else "○", "Ajustar", "Se ve todo, con franjas") { pick("video_modo", "AJUSTAR", "Ajustar") }
            .item(if (modo == "LLENAR") "✓" else "○", "Llenar / recortar", "Sin franjas") { pick("video_modo", "LLENAR", "Llenar / recortar") }
            .item(if (modo == "ESTIRAR") "✓" else "○", "Estirar", "Deforma la imagen") { pick("video_modo", "ESTIRAR", "Estirar") }
            .section("Zoom")
            .item("＋", "Acercar", null, trailing = "${"%.2f".format(zoom)}x") { zoomTo(zoom + 0.25f) }
            .item("−", "Alejar") { zoomTo(zoom - 0.25f) }
            .item("1×", "Quitar zoom") { zoomTo(1f) }
            .section("Relación de aspecto")
            .item(if (ratio == "ORIGINAL") "✓" else "○", "Original del video") { pick("video_ratio", "ORIGINAL", "Original") }
            .item(if (ratio == "16:9") "✓" else "○", "16:9") { pick("video_ratio", "16:9", "16:9") }
            .item(if (ratio == "4:3") "✓" else "○", "4:3") { pick("video_ratio", "4:3", "4:3") }
            .item(if (ratio == "21:9") "✓" else "○", "21:9 cine") { pick("video_ratio", "21:9", "21:9") }
            .item(if (ratio == "1:1") "✓" else "○", "1:1 cuadrado") { pick("video_ratio", "1:1", "1:1") }
            .show()
    }

    private fun showVideoTracksMenu() {
        val player = PlayerController.exoPlayer
        if (player == null || PlayerController.current?.isVideo != true) {
            toast("Reproduce un video primero 🎬"); return
        }
        sheet().title("Pistas del video")
            .item("🎧", "Pista de audio", "Idioma o comentario") { showTrackPicker(C.TRACK_TYPE_AUDIO) }
            .item("💬", "Subtítulos", "Incrustados o archivo .srt/.vtt junto al video") { showTrackPicker(C.TRACK_TYPE_TEXT) }
            .item("📄", "Cargar subtítulos .srt / .vtt", "Archivo externo para este video") {
                importSubtitle.launch(arrayOf("*/*"))
            }
            .item("🔎", "Buscar subtítulo junto al video", "Mismo nombre .srt o .vtt") {
                val t = PlayerController.current
                if (t != null) Thread {
                    val found = MusicRepository.findSidecarSubtitle(this, t)
                    runOnUiThread {
                        if (found != null && PlayerController.attachSubtitleToCurrent(found.first, found.second)) {
                            toast("Subtítulo junto al video activado 💬")
                        } else toast("No encontré .srt/.vtt con el mismo nombre")
                    }
                }.start()
            }
            .show()
    }

    private fun showTrackPicker(type: Int) {
        val player = PlayerController.exoPlayer ?: return
        data class Choice(val label: String, val groupIndex: Int, val trackIndex: Int, val selected: Boolean = false)
        val choices = mutableListOf<Choice>()
        val groups = player.currentTracks.groups
        for (gi in groups.indices) {
            val group = groups[gi]
            if (group.type != type) continue
            for (ti in 0 until group.length) {
                val f = group.getTrackFormat(ti)
                val name = listOf(
                    f.label.orEmpty(),
                    f.language?.let { java.util.Locale(it).getDisplayLanguage(java.util.Locale("es")) }.orEmpty(),
                    f.codecs.orEmpty(),
                    if (type == C.TRACK_TYPE_AUDIO && f.channelCount > 0) "${f.channelCount} canales" else "",
                    if (type == C.TRACK_TYPE_AUDIO && f.sampleRate > 0) "${f.sampleRate / 1000} kHz" else ""
                ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Pista ${choices.size + 1}" }
                val selected = group.isTrackSelected(ti)
                val supported = group.isTrackSupported(ti)
                choices += Choice(name + if (supported) "" else " (no compatible)", gi, ti, selected)
            }
        }
        val title = if (type == C.TRACK_TYPE_AUDIO) "🎧 Pista de audio" else "💬 Subtítulos"
        if (choices.isEmpty()) {
            toast(if (type == C.TRACK_TYPE_AUDIO) "Este video no trae pistas de audio elegibles"
                  else "Este video no trae subtítulos incrustados")
            return
        }
        val sh = sheet().title(title)
        if (type == C.TRACK_TYPE_TEXT) {
            val off = choices.none { it.selected }
            sh.item(if (off) "✓" else "○", "Sin subtítulos") {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                toast("Subtítulos apagados")
            }
        }
        choices.forEach { choice ->
            sh.item(if (choice.selected) "✓" else "○", choice.label) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false)
                    .setOverrideForType(
                        TrackSelectionOverride(groups[choice.groupIndex].mediaTrackGroup, choice.trackIndex)
                    ).build()
                toast("Pista elegida: ${choice.label}")
            }
        }
        sh.show()
    }

    private fun goBack(): Boolean {
        return when {
            pantallaCompleta -> { toggleFullscreen(); true }
            ::panelGrande.isInitialized && panelGrande.visibility == View.VISIBLE -> {
                closeFullPlayer(); true
            }
            categoryValue != null -> { categoryValue = null; refresh(); animateList(-1); true }
            category != null -> { category = null; refresh(); animateList(-1); true }
            openPlaylist != null -> { openPlaylist = null; refresh(); animateList(-1); true }
            else -> false
        }
    }


    /** Acciones de cola: guardar como lista o mezclar siguientes. */
    private fun showQueueActions() {
        val q = PlayerController.queue
        if (q.isEmpty()) { toast("La cola está vacía"); return }
        sheet().title("⏭ Cola · ${q.size} canciones", "Guárdala como lista o mezcla lo que sigue")
            .item("💾", "Guardar cola como lista", "Crea una lista nueva con estas ${q.size} canciones") {
                val input = EditText(this).apply {
                    hint = "Nombre de la lista"
                    setText("Cola " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("es", "MX"))
                        .format(java.util.Date()))
                    setSelectAllOnFocus(true)
                }
                dlg().setTitle("💾 Guardar cola").setView(input)
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Guardar") { _, _ ->
                        val nombre = input.text.toString().trim().take(80).ifBlank { "Cola guardada" }
                        val creada = store.createImported(nombre, q.toList())
                        toast(if (creada != null) "Lista guardada: $creada 💾" else "No pude guardar la cola")
                    }.show()
            }
            .item("↕", "Reordenar arrastrando", "Mantén presionada una canción y muévela") { showQueueDrag() }
            .item("🔀", "Mezclar siguientes", "La canción actual no se mueve") {
                toast(if (PlayerController.shuffleUpcoming()) "Siguientes mezcladas 🔀" else "Necesitas al menos 2 siguientes")
                refresh(); updatePlayerUi()
            }
            .item("🧹", "Quitar siguientes", "Deja solo la canción actual", danger = true) {
                val n = PlayerController.clearUpcoming()
                toast(if (n > 0) "Se quitaron $n siguientes de la cola" else "No hay siguientes que quitar")
                refresh(); updatePlayerUi()
            }
            .show()
    }

    private fun onAction1() {
        when (tab) {
            Tab.BIBLIOTECA -> {
                val ordenes = listOf("TITULO", "ARTISTA", "ALBUM", "ANO", "DURACION", "GENERO", "CARPETA", "RECIENTE", "TAMANO")
                val actual = prefs.getString("orden", "TITULO") ?: "TITULO"
                val siguiente = ordenes[(ordenes.indexOf(actual) + 1).mod(ordenes.size)]
                prefs.edit().putString("orden", siguiente).apply()
                toast("Orden: ${siguiente.lowercase()}"); refresh()
            }
            Tab.CATEGORIAS -> if (!goBack()) toast("Ya estás en Categorías 🗂")
            Tab.LISTAS -> askNewPlaylist()
            Tab.RADIO -> importM3u.launch(arrayOf("*/*"))
            Tab.VIDEOS -> importIptv.launch(arrayOf("*/*"))
            Tab.IPTV -> showIptvUrlDialog()
            Tab.COLA -> {
                val n = PlayerController.clearUpcoming()
                toast(if (n > 0) "Se quitaron $n siguientes de la cola" else "No hay siguientes que quitar")
                refresh(); updatePlayerUi()
            }
            Tab.NUBES -> showClouds()
            Tab.INICIO, Tab.BUSCAR, Tab.AJUSTES -> {}
        }
    }
    private fun onAction2() {
        when (tab) {
            Tab.BIBLIOTECA -> go(Tab.CATEGORIAS)
            Tab.CATEGORIAS -> {
                if (visible.isEmpty()) toast("Abre una categoría primero 🗂") else {
                    PlayerController.shuffle = true
                    playAndOpen( visible, Random.nextInt(visible.size))
                }
            }
            Tab.LISTAS -> importPlaylists.launch(arrayOf("*/*"))
            Tab.RADIO -> {
                // Quita solo las importadas guardadas; las incluidas quedan.
                prefs.edit().remove("radio_importada_m3u").apply()
                radio = mergedRadio()
                toast("Importadas borradas; quedan las incluidas: ${radio.size} 📻"); refresh()
            }
            Tab.VIDEOS -> go(Tab.IPTV)
            Tab.IPTV -> showIptvLists()
            Tab.COLA -> showQueueActions()
            Tab.NUBES -> cloudProviderActual?.let { loadCloud(it, force = true) } ?: showClouds()
            Tab.INICIO, Tab.BUSCAR, Tab.AJUSTES -> {}
        }
    }

    private fun requestAudioIfNeeded() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (permissions.any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED })
            loadLibrary()
        else audioPermission.launch(permissions)
    }
    private var cargaBibliotecaGen = 0
    private fun loadLibrary() {
        val gen = ++cargaBibliotecaGen
        Thread {
            // Musica y videos en paralelo: arranque mas rapido con biblioteca grande.
            var loadedVideos: List<Track> = emptyList()
            val hiloVideos = Thread {
                loadedVideos = runCatching { MusicRepository.loadLocalVideos(this) }.getOrDefault(emptyList())
            }.apply { start() }
            val loaded = runCatching { MusicRepository.loadLocalMusic(this) }.getOrDefault(emptyList())
            runCatching { hiloVideos.join(10_000) }
            var relinked = 0
            if (prefs.getBoolean("relink_pendiente", false) && (loaded.isNotEmpty() || loadedVideos.isNotEmpty())) {
                relinked = runCatching { store.relink(loaded + loadedVideos) }.getOrDefault(0)
                prefs.edit().putBoolean("relink_pendiente", false).apply()
            }
            carpetasConocidas = loaded.map { it.folder }.filter { it.isNotBlank() }.distinct().sorted()
            val ocultas = prefs.getStringSet("carpetas_ocultas", emptySet()) ?: emptySet()
            val minMs = prefs.getInt("duracion_min_s", 0) * 1000L
            val filtradas = loaded.filter { it.folder !in ocultas && (minMs == 0L || it.durationMs == 0L || it.durationMs >= minMs) }.map { aplicarCorreccionPro(it) }
            runOnUiThread {
                if (gen != cargaBibliotecaGen || isFinishing || isDestroyed) return@runOnUiThread
                if (relinked > 0) toast("Se re-vincularon $relinked canciones de la copia con tus archivos 🔗")
                library = filtradas; videos = loadedVideos; bibliotecaCargada = true; libraryVersion++; categorySummaryCache.clear(); categoryTracksCache.clear(); sortedCacheKey = null; libraryRowsKey = null; resumenCacheKey = null
                lastLibraryLoadMs = System.currentTimeMillis()
                ArtworkLoader.clearMisses()
                restoreLastQueue()
                refresh()
                procesarAccion()
            }
        }.start()
    }


    // ---------- mezclas automáticas (solo biblioteca local, offline) ----------
    private fun mixPool(): List<Track> = library.filter {
        !it.isRadio && !it.isVideo && !it.isCloud && it.durationMs in 1..(20 * 60_000L)
    }.distinctBy { it.uri }

    /** Mezcla automática local: diaria, descubrir, favoritas o por género. Sin internet. */
    private fun smartMix(kind: String): List<Track> {
        val pool = mixPool()
        if (pool.isEmpty()) return emptyList()
        val counts = store.playCounts()
        val favUris = store.tracks(PlaylistStore.FAVORITES).map { it.uri }.toSet()
        val recentUris = store.recents().map { it.uri }.toSet()
        val daySeed = java.time.LocalDate.now().toEpochDay()
        return when (kind) {
            "descubrir" -> {
                // Aleatorio precalculado una vez por pista, no por comparacion.
                val azar = HashMap<String, Int>(pool.size)
                pool.forEach { azar[it.uri] = kotlin.random.Random(daySeed + it.uri.hashCode()).nextInt() }
                pool.sortedWith(
                    compareBy<Track> { counts[it.uri] ?: 0 }.thenBy { azar[it.uri] ?: 0 }
                ).take(50)
            }
            "favoritas" -> {
                val weighted = pool.filter { it.uri in favUris || it.uri in recentUris || (counts[it.uri] ?: 0) > 0 }
                    .ifEmpty { pool }
                weighted.shuffled(kotlin.random.Random(daySeed + 7)).take(50)
            }
            "genero" -> {
                val topGenre = pool.filter { it.genre.isNotBlank() }
                    .groupingBy { it.genre }.eachCount().maxByOrNull { it.value }?.key
                val base = if (topGenre == null) pool else pool.filter { it.genre == topGenre }.ifEmpty { pool }
                base.shuffled(kotlin.random.Random(daySeed + 13)).take(50)
            }
            "album" -> {
                val albums = pool.filter { it.album.isNotBlank() }.groupBy { it.album.lowercase() }
                val chosen = albums.values.shuffled(kotlin.random.Random(daySeed + 29)).firstOrNull().orEmpty()
                chosen.sortedWith(compareBy({ it.trackNumber % 1000 }, { it.title.lowercase() }))
                    .ifEmpty { pool.shuffled(kotlin.random.Random(daySeed)).take(50) }
            }
            else -> pool.shuffled(kotlin.random.Random(daySeed)).take(50) // diaria: cambia cada día
        }
    }

    private fun playSmartMix(kind: String, label: String) {
        val mix = smartMix(kind)
        if (mix.isEmpty()) { toast("Tu biblioteca todavía no carga para la mezcla"); return }
        toast("$label · ${mix.size} canciones 🎲")
        playAndOpen(mix, 0)
    }

    private fun showSmartMixes() {
        sheet().title("🎲 Mezclas automáticas", "Solo tu biblioteca local · offline · sin Spotify")
            .item("📅", "Mezcla diaria", "50 canciones, cambia cada día") { playSmartMix("diaria", "Mezcla diaria") }
            .item("🔎", "Descubrir", "Las que menos has reproducido") { playSmartMix("descubrir", "Descubrir") }
            .item("⭐", "Favoritas y recientes", "Favoritos, recientes y más escuchadas") { playSmartMix("favoritas", "Favoritas y recientes") }
            .item("🎸", "Por tu género fuerte", "Mezcla del género con más canciones") { playSmartMix("genero", "Por género") }
            .item("💿", "Álbum al azar", "Un álbum completo en orden") { playSmartMix("album", "Álbum al azar") }
            .show()
    }


    /** Idea tipo OuterTune/ViMusic con código propio: radio local de esta canción. */
    private fun relatedMix(seed: Track): List<Track> {
        val pool = mixPool().filter { it.uri != seed.uri }
        fun score(t: Track): Int =
            (if (t.artist.isNotBlank() && t.artist.equals(seed.artist, true)) 4 else 0) +
            (if (t.genre.isNotBlank() && t.genre.equals(seed.genre, true)) 3 else 0) +
            (if (t.album.isNotBlank() && t.album.equals(seed.album, true)) 2 else 0) +
            (if (seed.year > 0 && kotlin.math.abs(t.year - seed.year) <= 3) 1 else 0)
        val related = pool.map { it to score(it) }.filter { it.second > 0 }
            .sortedByDescending { it.second }.map { it.first }
        return (listOf(seed) + related.shuffled().take(49))
            .ifEmpty { listOf(seed) }
    }

    private fun playRelated(seed: Track) {
        val mix = relatedMix(seed)
        toast("Radio local de “${seed.title}” · ${mix.size} canciones 📻")
        playAndOpen(mix, 0)
    }

    /** Idea tipo Auxio con código propio: saltar por letra en biblioteca ordenada. */
    private fun showLetterJump() {
        if (library.isEmpty()) { toast("Tu biblioteca todavía no carga"); return }
        val letters = ('A'..'Z').map { it.toString() } + listOf("0-9", "#")
        showChoiceSheet("🔤 Saltar a letra", "En tu biblioteca por título", letters, -1) { i ->
            val letter = letters[i]
            val ordered = library.sortedBy { sinAcentos(it.title).lowercase() }
            val pos = ordered.indexOfFirst { t ->
                val first = sinAcentos(t.title).trim().firstOrNull()?.uppercaseChar()
                when (letter) {
                    "0-9" -> first?.isDigit() == true
                    "#" -> first != null && !first.isLetterOrDigit()
                    else -> first?.toString() == letter
                }
            }
            if (pos < 0) toast("No hay canciones con $letter")
            else {
                tab = Tab.BIBLIOTECA; openPlaylist = null
                prefs.edit().putString("orden", "TITULO").apply(); sortedCacheKey = null
                refresh()
                listView.post { listView.setSelection(pos) }
            }
        }
    }

    /**
     * Canción anunciada por la radio (metadatos ICY). Copiar o buscar en web
     * solo si Brandon toca; no es reconocimiento de audio tipo Shazam.
     */
    private fun showRadioSong() {
        val track = PlayerController.current
        if (track == null || !track.isRadio) {
            toast("Pon una estación de radio y aquí verás la canción que anuncia 📻"); return
        }
        val song = PlayerController.radioNowPlaying?.takeIf { it.isNotBlank() }
            ?: track.artist.takeIf { it.isNotBlank() && it != track.title }
        val sh = sheet().title("📻 Canción de la radio", track.title)
        if (song.isNullOrBlank()) {
            sh.item("⏳", "La estación aún no anuncia canción",
                "Algunas radios no mandan metadatos ICY; espera unos segundos") {}
        } else {
            sh.item("🎵", song, "Anunciada por metadatos ICY") {}
                .item("📋", "Copiar nombre") {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("canción radio", song))
                    toast("Copiado 📋")
                }
                .item("🔎", "Buscar en la web") {
                    val q = android.net.Uri.encode(song)
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://www.google.com/search?q=$q")))
                    }.onFailure { toast("No se pudo abrir el navegador") }
                }
                .item("▶", "Buscar en YouTube") {
                    val q = android.net.Uri.encode(song)
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://www.youtube.com/results?search_query=$q")))
                    }.onFailure { toast("No se pudo abrir YouTube") }
                }
                .item("↗", "Compartir") {
                    runCatching {
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "$song — en ${track.title}")
                        }, "Compartir canción"))
                    }
                }
        }
        val savedHistory = prefs.getString("radio_historial", "").orEmpty()
            .split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
                val parts = line.split("\t")
                if (parts.size >= 2) parts[0] to parts[1] else null
            }
        val history = (PlayerController.radioHistory + savedHistory)
            .distinctBy { it.first + "|" + it.second }
        if (history.isNotEmpty()) {
            sh.section("Historial guardado (${history.size}) · toca para copiar")
            history.take(20).forEach { (station, title) ->
                sh.item("🕘", title, station) {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("canción radio", title))
                    toast("Copiado 📋")
                }
            }
            sh.item("🗑", "Borrar historial de radio", null, danger = true) {
                prefs.edit().remove("radio_historial").apply()
                toast("Historial de radio borrado")
            }
        }
        sh.show()
    }

    /**
     * Inicio deslizable hacia abajo por secciones:
     * Recientes → 🔥 Más escuchado → ⭐ Favoritos hasta abajo.
     * Respeta los interruptores de Personalizar inicio / 🎨 Estilos.
     */
    private fun homeRows(): List<Row> {
        seccionInicio.text = "⬇ Desliza: Más escuchado · Favoritos abajo"
        val rows = mutableListOf<Row>()
        fun seccion(icono: String, titulo: String, tracks: List<Track>) {
            if (tracks.isEmpty()) return
            rows += Row("$icono $titulo", "${tracks.size} canciones", key = "seccion:$titulo")
            tracks.forEach { rows += trackRow(it) }
        }
        if (prefs.getBoolean("inicio_recientes", true)) seccion("🕘", "Recientes", store.recents().take(15))
        if (prefs.getBoolean("inicio_mas", true)) seccion("🔥", "Más escuchado", mostPlayed().take(25))
        // Favoritos siempre hasta abajo del inicio.
        seccion("⭐", "Favoritos", store.tracks(PlaylistStore.FAVORITES).take(40))
        if (rows.isEmpty()) seccion("🎵", "Tu biblioteca", library.take(30))
        return rows
    }

    private fun sortedTracks(list: List<Track>): List<Track> {
        if (list !== library) return sortedTracksUncached(list)
        val key = libraryVersion.toString() + "|" + (prefs.getString("orden", "TITULO") ?: "TITULO")
        if (key == sortedCacheKey) return sortedCache
        sortedCache = sortedTracksUncached(list); sortedCacheKey = key
        return sortedCache
    }

    private fun sortedTracksUncached(list: List<Track>): List<Track> = when (prefs.getString("orden", "TITULO")) {
        "ARTISTA" -> list.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.trackNumber % 1000 }, { it.title.lowercase() }))
        "ALBUM" -> list.sortedWith(compareBy({ it.album.lowercase() }, { it.trackNumber % 1000 }, { it.title.lowercase() }))
        "ANO" -> list.sortedWith(compareByDescending<Track> { it.year }.thenBy { it.title.lowercase() })
        "DURACION" -> list.sortedByDescending { it.durationMs }
        "GENERO" -> list.sortedWith(compareBy({ it.genre.lowercase() }, { it.artist.lowercase() }, { it.title.lowercase() }))
        "CARPETA" -> list.sortedWith(compareBy({ it.folder.lowercase() }, { it.title.lowercase() }))
        "RECIENTE" -> list.sortedByDescending { it.id.filter { c -> c.isDigit() }.toLongOrNull() ?: 0L }
        "TAMANO" -> list.sortedByDescending { it.sizeBytes }
        else -> list.sortedBy { it.title.lowercase() }
    }

    private fun mostPlayed(): List<Track> {
        val counts = store.playCounts()
        if (counts.isEmpty()) return emptyList()
        val key = counts.hashCode().toString() + "|" + library.size + "|" + store.recents().size
        if (key == mostPlayedCacheKey) return mostPlayedCache
        val byUri = HashMap<String, Track>(library.size + 32)
        library.forEach { byUri[it.uri] = it }
        store.recents().forEach { byUri.putIfAbsent(it.uri, it) }
        store.tracks(PlaylistStore.FAVORITES).forEach { byUri.putIfAbsent(it.uri, it) }
        mostPlayedCache = counts.entries.sortedByDescending { it.value }
            .mapNotNull { byUri[it.key] }
        mostPlayedCacheKey = key
        return mostPlayedCache
    }

    private fun groupKey(cat: Category, t: Track): String = when (cat) {
        Category.GENEROS -> t.genre.ifBlank { "Sin género" }
        Category.ARTISTAS -> t.artist.ifBlank { "Artista desconocido" }
        Category.ALBUMES -> t.album.ifBlank { "Sin álbum" }
        Category.CARPETAS -> t.folder.ifBlank { "Sin carpeta" }
        Category.ANOS -> if (t.year > 0) t.year.toString() else "Sin año"
        Category.FORMATOS -> t.formatLabel
        Category.COMPOSITORES -> t.composer.ifBlank { "Sin compositor" }
        else -> ""
    }

    private fun categoryGroups(cat: Category): List<Pair<String, List<Track>>> =
        library.groupBy { groupKey(cat, it) }.entries
            .map { it.key to it.value }
            .sortedWith(
                if (cat == Category.ANOS) compareByDescending { it.first.toIntOrNull() ?: 0 }
                else compareBy { it.first.lowercase() }
            )

    /** Solo nombre, conteo y una portada: sin ordenar todas las canciones de cada grupo. */
    private fun categorySummaries(cat: Category): List<Triple<String, Int, Track?>> {
        categorySummaryCache[cat]?.let { return it }
        val counts = LinkedHashMap<String, Pair<Int, Track?>>()
        for (t in library) {
            val k = groupKey(cat, t)
            val old = counts[k]
            counts[k] = (old?.first ?: 0) + 1 to (old?.second ?: t)
        }
        val result = counts.entries.map { Triple(it.key, it.value.first, it.value.second) }
            .sortedWith(
                if (cat == Category.ANOS) compareByDescending { it.first.toIntOrNull() ?: 0 }
                else compareBy { it.first.lowercase() }
            )
        categorySummaryCache[cat] = result
        return result
    }

    private fun categoryTracks(cat: Category, value: String?): List<Track> = when (cat) {
        Category.TODAS -> sortedTracks(library)
        Category.FAVORITOS -> store.tracks(PlaylistStore.FAVORITES)
        Category.RECIENTES -> store.recents()
        Category.MAS -> mostPlayed()
        Category.NUEVAS -> library.sortedByDescending { it.id.filter { c -> c.isDigit() }.toLongOrNull() ?: 0L }
        else -> {
            val key = "$libraryVersion|${cat.name}|$value|${prefs.getString("orden", "TITULO")}"
            categoryTracksCache.getOrPut(key) {
                sortedTracks(library.filter { groupKey(cat, it) == value })
            }
        }
    }

    private fun categoryCount(cat: Category): Int = when {
        cat.grouped -> categorySummaries(cat).size
        else -> categoryTracks(cat, null).size
    }

    private fun libraryRows(): List<Row> {
        val key = libraryVersion.toString() + "|" + (prefs.getString("orden", "TITULO") ?: "TITULO")
        if (key == libraryRowsKey) return libraryRowsCache
        libraryRowsCache = sortedTracks(library).map { Row(it.title, it.subtitle, it) }
        libraryRowsKey = key
        return libraryRowsCache
    }

    /** Canales IPTV con favoritos primero, filas cacheadas entre refrescos. */
    private fun iptvRows(): List<Row> {
        val soloFavs = prefs.getBoolean("iptv_solo_favs", false)
        val favs = refreshIptvFavs
        // Con EPG, la guía actual/siguiente se renueva al cambiar el minuto.
        val minuto = if (epg.isEmpty()) 0L else System.currentTimeMillis() / 60_000L
        val key = System.identityHashCode(iptv).toString() + "|" + iptv.size + "|" +
            favs.hashCode() + "|" + soloFavs + "|" + System.identityHashCode(epg) + "|" + minuto
        if (key == iptvRowsKey) return iptvRowsCache
        val canales = when {
            soloFavs -> iptv.filter { it.uri in favs }
            favs.isEmpty() -> iptv
            else -> {
                // Partición estable O(n): favoritos primero sin ordenar miles.
                val (fav, resto) = iptv.partition { it.uri in favs }
                fav + resto
            }
        }
        iptvRowsCache = canales.map { trackRow(it) }
        iptvRowsKey = key
        return iptvRowsCache
    }

    private fun trackRow(t: Track): Row {
        val extra = when {
            tab == Tab.CATEGORIAS && category == Category.MAS ->
                " · 🔥 ${refreshCounts[t.uri] ?: 0} veces"
            tab == Tab.CATEGORIAS && category == Category.CARPETAS && t.folder.isNotBlank() ->
                " · 📁 ${t.folder}"
            t.isIptv -> {
                val fav = if (t.uri in refreshIptvFavs) " · ⭐" else ""
                val guia = if (epg.isEmpty()) "" else
                    com.zakponeck.tumusicflow.data.EpgParser.nowNext(epg, t.genre, t.title)
                fav + if (guia.isNotBlank()) " · $guia" else ""
            }
            else -> ""
        }
        return Row(t.title, t.subtitle + extra, t)
    }

    /** Refresh protegido: sin reentradas ni cierres por un dato raro al pasar entre menús. */
    private fun refresh() {
        if (refreshing) { refreshPendiente = true; return }
        refreshing = true
        try { refreshInternal() } catch (e: Throwable) {
            runCatching {
                val texto = e.stackTraceToString().take(3000)
                val hist = prefs.getString("errores_historial", "") ?: ""
                prefs.edit().putString("ultimo_crash", texto)
                    .putString("errores_historial", (java.util.Date().toString() + "\n" + texto + "\n---\n" + hist).take(12000)).apply()
            }
            toast("Algo falló al cambiar de menú; la app sigue abierta")
        } finally {
            refreshing = false
            if (refreshPendiente) { refreshPendiente = false; mainHandler.post { refresh() } }
        }
    }

    private fun refreshInternal() {
        if (!::listView.isInitialized) return
        // Una sola lectura por refresco: trackRow ya no consulta conteos/favoritos por fila.
        refreshCounts = if (::store.isInitialized) store.playCounts() else emptyMap()
        refreshIptvFavs = iptvFavs()
        // Guardar dónde ibas en la pantalla anterior para volver ahí (como Musicolet).
        scrollKeyActual?.let { k ->
            val pos = listView.firstVisiblePosition
            val top = listView.getChildAt(0)?.top ?: 0
            if (pos > 0 || top < 0) scrollGuardado[k] = pos to top
        }
        updateTabUi()
        panelInicio.visibility = if (tab == Tab.INICIO && openPlaylist == null) View.VISIBLE else View.GONE
        panelBiblioteca.visibility =
            if (tab == Tab.CATEGORIAS && category == null && openPlaylist == null) View.VISIBLE else View.GONE
        panelBuscar.visibility = if (tab == Tab.BUSCAR) View.VISIBLE else View.GONE
        panelAjustes.visibility = if (tab == Tab.AJUSTES) View.VISIBLE else View.GONE
        filaAcciones.visibility =
            if (tab == Tab.INICIO || tab == Tab.BUSCAR || tab == Tab.AJUSTES ||
                (tab == Tab.CATEGORIAS && category == null)) View.GONE else View.VISIBLE
        searchBox.visibility = if (tab == Tab.AJUSTES) View.GONE else View.VISIBLE
        if (tab == Tab.INICIO) buildHomeCards()
        if (tab == Tab.BUSCAR) buildSearchChips()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greet = when (hour) { in 5..11 -> "Buenos días"; in 12..19 -> "Buenas tardes"; else -> "Buenas noches" }
        val name = prefs.getString("nombre", "Brandon").orEmpty().ifBlank { "Brandon" }
        saludo.text = "$greet, $name 👋"
        val favCount = store.tracks(PlaylistStore.FAVORITES).size
        val resumenKey = "$libraryVersion|${videos.size}|$favCount|${radio.size}"
        if (resumenKey != resumenCacheKey) {
            val flac = library.count { it.isFlac }
            resumenCache = "${library.size} canciones · $flac FLAC · ${videos.size} videos · $favCount favoritos · ${radio.size} radios"
            resumenCacheKey = resumenKey
        }
        if (resumen.text.toString() != resumenCache) resumen.text = resumenCache
        searchBox.hint = when (tab) {
            Tab.CATEGORIAS -> "Buscar género, artista, álbum, carpeta…"
            Tab.RADIO -> "Buscar estación…"
            Tab.VIDEOS -> "Buscar video o carpeta…"
            Tab.IPTV -> "Buscar canal o grupo…"
            Tab.LISTAS -> "Buscar lista o canción…"
            Tab.BUSCAR -> "Buscar en todo: pistas, álbumes, artistas…"
            Tab.COLA -> "Buscar en la cola…"
            Tab.NUBES -> "Buscar en la nube…"
            else -> "Buscar canción, artista o álbum…"
        }
        when (tab) {
            Tab.BIBLIOTECA -> {
                btnAccion1.text = "↕ Orden: ${(prefs.getString("orden", "TITULO") ?: "TITULO").lowercase()}"
                btnAccion2.text = "🗂 Categorías"
            }
            Tab.CATEGORIAS -> { btnAccion1.text = "← Atrás"; btnAccion2.text = "🔀 Reproducir todo" }
            Tab.LISTAS -> { btnAccion1.text = "➕ Nueva lista"; btnAccion2.text = "📥 Importar listas" }
            Tab.RADIO -> { btnAccion1.text = "📥 Importar M3U"; btnAccion2.text = "📻 Quitar importadas" }
            Tab.VIDEOS -> { btnAccion1.text = "📥 Importar IPTV"; btnAccion2.text = "📺 Canales IPTV (${iptv.size})" }
            Tab.IPTV -> { btnAccion1.text = "🔗 Agregar por URL"; btnAccion2.text = "📺 Mis listas IPTV" }
            Tab.COLA -> { btnAccion1.text = "🧹 Quitar siguientes"; btnAccion2.text = "💾 Cola: guardar / mezclar" }
            Tab.NUBES -> { btnAccion1.text = "☁ Cambiar nube"; btnAccion2.text = "🔄 Actualizar" }
            Tab.INICIO, Tab.BUSCAR, Tab.AJUSTES -> {}
        }

        var rutaText: String? = null
        var emptyText = getString(R.string.sin_canciones)
        val allRows: List<Row> = when {
            openPlaylist != null -> {
                val descLista = store.description(openPlaylist!!)
                rutaText = "⭐ Listas › $openPlaylist" + if (descLista.isNotBlank()) " · $descLista" else ""
                emptyText = "Esta lista está vacía.\nMantén presionada una canción para agregarla."
                store.tracks(openPlaylist!!).map { trackRow(it) }
            }
            tab == Tab.INICIO -> homeRows()
            tab == Tab.BIBLIOTECA -> libraryRows()
            tab == Tab.RADIO -> {
                emptyText = "Sin estaciones. Importa un archivo .m3u"
                radio.map { trackRow(it) }
            }
            tab == Tab.VIDEOS -> {
                emptyText = "Sin videos o falta el permiso de video.\nFormatos según códecs de tu teléfono: MP4, MKV, WebM, MOV…"
                videos.map { trackRow(it) }
            }
            tab == Tab.IPTV -> {
                val filas = iptvRows()
                val soloFavs = prefs.getBoolean("iptv_solo_favs", false)
                rutaText = when {
                    iptvCargando && iptv.isEmpty() -> "📺 IPTV · cargando tu lista…"
                    else -> "📺 IPTV · ${filas.size} canales" +
                        if (soloFavs) " ⭐ favoritos" else " de tus listas"
                }
                emptyText = when {
                    iptvCargando -> "Cargando los canales de tu lista IPTV… 📺\nEspera unos segundos; no tienes que tocar nada."
                    soloFavs && iptv.isNotEmpty() ->
                        "No tienes canales favoritos IPTV todavía.\nEn 📺 Mis listas IPTV apaga «Solo favoritos IPTV» para ver toda tu lista."
                    iptvCargaTerminada && iptvFiles().isNotEmpty() ->
                        "Tu lista IPTV está guardada, pero no se encontraron canales válidos en el archivo.\nEn 📺 Mis listas IPTV toca 🔄 Actualizar si vino por URL, o vuelve a importarla."
                    else -> "Sin canales IPTV todavía.\nToca 🔗 Agregar por URL y pega tu enlace M3U/M3U8, o importa el archivo desde Mis listas.\nLa app no incluye fuentes: solo reproduce tu lista."
                }
                filas
            }
            tab == Tab.LISTAS -> {
                emptyText = getString(R.string.sin_listas)
                store.names().map { name ->
                    val desc = store.description(name)
                    Row(name, listOf(desc, "${store.tracks(name).size} canciones · toca para abrir")
                        .filter { it.isNotBlank() }.joinToString(" · "), key = name)
                }
            }
            tab == Tab.NUBES -> {
                rutaText = "☁ Nubes" + if (cloudLabel.isNotBlank()) " › $cloudLabel · ${cloudTracks.size} canciones" else ""
                emptyText = "Conecta una nube con OAuth oficial.\nSin contraseña en la app: inicias sesión en la página del proveedor."
                cloudTracks.map { trackRow(it) }
            }
            tab == Tab.AJUSTES -> { emptyText = ""; emptyList() }
            tab == Tab.COLA -> {
                rutaText = "⏭ Cola · ${PlayerController.queue.size} canciones"
                emptyText = "La cola está vacía.\nReproduce una canción y aquí podrás editar lo que sigue."
                PlayerController.queue.mapIndexed { i, t ->
                    val marca = when {
                        i == PlayerController.index -> "▶ Sonando ahora"
                        i == PlayerController.index + 1 -> "⏭ Siguiente"
                        i < PlayerController.index -> "Ya sonó"
                        else -> "En cola"
                    }
                    Row(t.title, "$marca · ${t.subtitle}", t, key = i.toString())
                }
            }
            tab == Tab.BUSCAR -> {
                emptyText = "Escribe para buscar o toca una búsqueda reciente 🔍"
                searchRows()
            }
            tab == Tab.CATEGORIAS && category == null -> {
                rutaText = null
                emptyText = if (library.isEmpty()) "Tu biblioteca todavía no carga." else ""
                // La cuadrícula de Biblioteca ya muestra las categorías; abajo van recientes.
                store.recents().take(8).map { trackRow(it) }
            }
            tab == Tab.CATEGORIAS && category!!.grouped && categoryValue == null -> {
                val cat = category!!
                rutaText = "🗂 Categorías › ${cat.icon} ${cat.label}"
                emptyText = "Sin datos en esta categoría todavía.\nSi falta género/año, es que tus archivos no traen ese dato."
                categorySummaries(cat).map { (value, count, cover) ->
                    Row(value, "$count canciones · toca para ver", cover, key = value)
                }
            }
            else -> {
                val cat = category!!
                rutaText = if (categoryValue != null)
                    "🗂 ${cat.label} › $categoryValue" else "🗂 Categorías › ${cat.icon} ${cat.label}"
                emptyText = when (cat) {
                    Category.MAS -> "Aún no hay conteo.\nReproduce canciones y aquí saldrán las más escuchadas 🔥"
                    Category.RECIENTES -> "Aún no reproduces nada."
                    Category.FAVORITOS -> "Aún no tienes favoritos ⭐\nMantén presionada una canción para agregarla."
                    else -> getString(R.string.sin_canciones)
                }
                categoryTracks(cat, categoryValue).map { trackRow(it) }
            }
        }
        ruta.text = rutaText.orEmpty()
        filaRuta.visibility = if (rutaText != null) View.VISIBLE else View.GONE

        val query = sinAcentos(searchBox.text?.toString()?.trim().orEmpty())
        rows = if (query.isEmpty()) allRows else allRows.filter { com.zakponeck.tumusicflow.core.Busqueda.coincide(it.searchText, query) }
        visible = rows.mapNotNull { it.track }
            .filter { row -> tab != Tab.CATEGORIAS || categoryValue != null || category?.grouped != true }
        // En la lista de grupos la portada es solo ilustrativa: no es cola de reproducción.
        if (tab == Tab.CATEGORIAS && category?.grouped == true && categoryValue == null) visible = emptyList()
        val state = RowState(tab, category, categoryValue, openPlaylist, visible)
        val existing = rowAdapter
        if (existing == null || listView.adapter !== existing) {
            rowAdapter = RowAdapter(rows, state)
            listView.adapter = rowAdapter
        } else {
            existing.update(rows, state)
        }
        val nuevaKey = listOf(tab.name, category?.name.orEmpty(), categoryValue.orEmpty(),
            openPlaylist.orEmpty()).joinToString("|")
        if (query != ultimaQueryScroll) {
            ultimaQueryScroll = query
            if (rows.isNotEmpty()) listView.setSelection(0)
        } else if (nuevaKey != scrollKeyActual) {
            val guardado = scrollGuardado[nuevaKey]
            if (guardado != null && rows.isNotEmpty()) {
                listView.setSelectionFromTop(guardado.first.coerceAtMost(rows.size - 1), guardado.second)
            } else if (rows.isNotEmpty()) {
                listView.setSelection(0)
            }
        }
        scrollKeyActual = nuevaKey
        val textoBuscado = searchBox.text?.toString()?.trim().orEmpty()
        if (rows.isEmpty() && textoBuscado.isNotEmpty() && allRows.isNotEmpty()) {
            // Antes se veía el vacío de la sección («sin canciones») o nada,
            // aunque el problema era solo el filtro de búsqueda activo.
            emptyText = "Sin resultados para «$textoBuscado» 🔍\n" +
                "Prueba con otra palabra o mantén presionado el buscador para borrarlo."
        }
        emptyView.text = emptyText
        emptyView.visibility = if (rows.isEmpty() && tab != Tab.AJUSTES &&
            !(tab == Tab.CATEGORIAS && category == null && textoBuscado.isEmpty()))
            View.VISIBLE else View.GONE
    }

    private fun onRowClicked(row: Row, state: RowState) {
        if (state.tab == Tab.BUSCAR) saveRecentSearch()
        when {
            state.tab == Tab.COLA -> row.key?.toIntOrNull()?.let { pos ->
                PlayerController.playAt(pos); refresh(); updatePlayerUi()
            }
            state.openPlaylist != null -> playRow(row, state.visible)
            state.tab == Tab.LISTAS -> { tab = Tab.LISTAS; openPlaylist = row.key; refresh(); animateList(1) }
            state.tab == Tab.CATEGORIAS && state.category == null -> {
                tab = Tab.CATEGORIAS
                category = Category.values().firstOrNull { it.name == row.key }
                categoryValue = null; refresh(); animateList(1)
            }
            state.tab == Tab.CATEGORIAS && state.category?.grouped == true && state.categoryValue == null -> {
                tab = Tab.CATEGORIAS; category = state.category
                categoryValue = row.key; refresh(); animateList(1)
            }
            state.tab == Tab.BUSCAR && row.key?.contains(":") == true -> {
                val catName = row.key!!.substringBefore(":"); val value = row.key!!.substringAfter(":")
                category = Category.values().firstOrNull { it.name == catName }; categoryValue = value
                tab = Tab.CATEGORIAS; refresh(); animateList(1)
            }
            else -> playRow(row, state.visible)
        }
    }

    private fun playRow(row: Row, queueVisible: List<Track>) {
        val track = row.track ?: return
        val index = queueVisible.indexOfFirst { it.uri == track.uri }
        if (index < 0) { playAndOpen(listOf(track), 0); return }
        if (track.isIptv && queueVisible.size > 301) {
            // Lista IPTV enorme: cola en ventana ±150 canales. Meter miles de
            // MediaItems a ExoPlayer al tocar un canal trababa el reproductor;
            // siguiente/anterior (zapping) sigue funcionando en la ventana.
            val desde = (index - 150).coerceAtLeast(0)
            val hasta = minOf(queueVisible.size, desde + 301)
            val inicio = (hasta - 301).coerceAtLeast(0)
            playAndOpen(queueVisible.subList(inicio, hasta), index - inicio)
        } else playAndOpen(queueVisible, index)
    }

    private fun onRowLongClicked(row: Row, state: RowState): Boolean {
        if (state.tab == Tab.COLA) {
            val pos = row.key?.toIntOrNull() ?: return false
            val track = row.track ?: return false
            val actual = pos == PlayerController.index
            val sh = sheet().trackHeader(track)
                .item("▶", "Reproducir desde aquí") {
                    PlayerController.playAt(pos); refresh(); updatePlayerUi()
                }
            if (!actual) {
                sh.item("⬆", "Subir en la cola") {
                    toast(if (PlayerController.moveQueue(pos, pos - 1)) "Subió en la cola" else "No se puede subir más")
                    refresh(); updatePlayerUi()
                }.item("⬇", "Bajar en la cola") {
                    toast(if (PlayerController.moveQueue(pos, pos + 1)) "Bajó en la cola" else "No se puede bajar más")
                    refresh(); updatePlayerUi()
                }.item("⏭", "Poner como siguiente") {
                    val destino = PlayerController.index + 1
                    toast(if (PlayerController.moveQueue(pos, destino)) "Quedó como siguiente" else "Ya es la siguiente")
                    refresh(); updatePlayerUi()
                }.item("➖", "Quitar de la cola", danger = true) {
                    toast(if (PlayerController.removeQueueAt(pos)) "Quitada de la cola" else "No se pudo quitar")
                    refresh(); updatePlayerUi()
                }
            }
            sh.show()
            return true
        }
        // Lista propia: renombrar o borrar la lista (Favoritos no).
        if (state.openPlaylist == null && state.tab == Tab.LISTAS) {
            val name = row.key ?: return false
            val shLista = sheet().title(name, listOf(store.description(name),
                    "${store.tracks(name).size} canciones").filter { it.isNotBlank() }.joinToString(" · "))
                .item("📝", "Descripción de la lista…", store.description(name).ifBlank { "Sin descripción" }) {
                    askPlaylistDescription(name)
                }
            if (name != PlaylistStore.FAVORITES) {
                shLista.item("✏", "Renombrar lista…") { askRenamePlaylist(name) }
                    .item("🗑", "Borrar lista…", "Las canciones no se borran", danger = true) { askDeletePlaylist(name) }
            }
            shLista.show()
            return true
        }
        if (state.openPlaylist == null && state.tab == Tab.CATEGORIAS &&
            (state.category == null || (state.category.grouped && state.categoryValue == null))) return false
        val track = row.track ?: return false
        val sh = sheet().trackHeader(track)
        if (store.isFavorite(track)) {
            sh.item("💔", "Quitar de Favoritos") {
                store.removeFrom(PlaylistStore.FAVORITES, track.uri); toast("Quitada de Favoritos"); refresh(); updatePlayerUi()
            }
        } else {
            sh.item("⭐", "Agregar a Favoritos") {
                store.addFavorite(track); toast(getString(R.string.agregada_favoritos)); refresh(); updatePlayerUi()
            }
        }
        sh.item("➕", "Agregar a una lista…") { askAddToPlaylist(track) }
        if (!track.isCloud) sh.item("📺", "Enviar por DLNA/UPnP", "Televisor o receptor en tu Wi-Fi") { showDlna(track) }
        sh.item("↗", "Compartir canción", "Bluetooth · Wi-Fi Direct/Nearby · otras apps") { showShareTrack(track) }
        // Funciones visibles en el ⋮ según tipo: radio, video/IPTV o canción.
        if (track.isRadio && !track.isIptv) {
            sh.item("⏺", "Grabar radio", "Solo con permiso de la estación") { showRadioRecord() }
            sh.item("📻", "Canción que suena", "Nombre anunciado por la estación") { showRadioSong() }
        }
        if (track.isVideo) {
            sh.item("📺", "IPTV: listas y canales", "Importa tu M3U y reproduce canales") { showIptvLists() }
            sh.item("⛶", "Pantalla y zoom", "Ajustar, llenar, estirar, PiP…") { showVideoScreenOptions() }
            sh.item("🎧", "Audio y subtítulos", "Pistas del video/IPTV · .srt/.vtt externo") { showVideoTracksMenu() }
            sh.item("🌙", "Dormir video/IPTV", "Pausa automática con fundido") { showSleepTimer() }
            if (track.isIptv) {
                val esFav = track.uri in iptvFavs()
                sh.item(if (esFav) "💔" else "⭐", if (esFav) "Quitar de favoritos IPTV" else "Favorito IPTV",
                    "Sale primero en tus canales") {
                    val set = iptvFavs().toMutableSet()
                    if (esFav) set -= track.uri else set += track.uri
                    prefs.edit().putStringSet("iptv_favs", set).apply(); refresh()
                    toast(if (esFav) "Quitado de favoritos IPTV" else "Favorito IPTV ⭐")
                }
                val guia = com.zakponeck.tumusicflow.data.EpgParser.nowNext(epg, track.genre, track.title)
                sh.item("🗓", "Guía EPG", guia.ifBlank { "Importa tu XMLTV en Listas IPTV" }) { showIptvLists() }
            }
        }
        sh.item("🎚", "Ecualizador y efectos", "EQ 10 bandas, paramétrico, balance…") { showEqualizer() }
        if (!track.isRadio && !track.isVideo && !track.isCloud) {
            sh.item("🖼", "Editar carátula…", "Imagen de tu teléfono") {
                pendientePortada = track; pickArtwork.launch(arrayOf("image/*"))
            }
            sh.item("🎤", "Letra offline (.lrc)", "Solo tu archivo local") { showLyrics(track) }
        }
        if (!track.isRadio && !track.isVideo) {
            val nota = calificaciones().optInt(track.uri, 0)
            sh.item("★", "Calificar", if (nota == 0) "Sin calificar" else "★".repeat(nota)) { showRateSheet(track) }
            sh.item("🏷", "Etiquetas…", etiquetasDe(track).joinToString(", ").ifBlank { "Gym, Coche, Dormir…" }) { showTagSheet(track) }
            sh.item("🎚", "EQ para esta canción", eqCancionLabel(track)) { showSongEq(track) }
            if (track.folder.isNotBlank()) sh.item("🙈", "Ocultar la carpeta «${track.folder}»", "Deja de salir en tu biblioteca") {
                val set = (prefs.getStringSet("carpetas_ocultas", emptySet()) ?: emptySet()).toMutableSet(); set += track.folder
                prefs.edit().putStringSet("carpetas_ocultas", set).apply(); loadLibrary(); toast("Carpeta oculta. Se quita en Ajustes → Carpetas ocultas")
            }
        }
        if (PlayerController.queue.isNotEmpty() && !track.isVideo) {
            sh.item("⏭", "Reproducir siguiente") {
                toast(if (PlayerController.addNext(track)) "Quedó como siguiente ⏭" else "Primero reproduce algo")
                refresh(); updatePlayerUi()
            }
            sh.item("🎵", "Agregar al final de la cola") {
                toast(if (PlayerController.addToQueue(track)) "Agregada a la cola 🎵" else "Primero reproduce algo")
                refresh(); updatePlayerUi()
            }
        }
        if (!track.isRadio && !track.isVideo && !track.isCloud) {
            sh.item("📻", "Radio local de esta canción", "Parecidas de tu biblioteca") { playRelated(track) }
            sh.item("🎤", "Letra local (.lrc) offline") { showLyrics(track) }
        }
        val currentList = state.openPlaylist
        if (currentList != null && currentList != PlaylistStore.FAVORITES) {
            sh.item("➖", "Quitar de esta lista") {
                store.removeFrom(currentList, track.uri); toast("Quitada de $currentList"); refresh()
            }
        }
        sh.item("ℹ", if (track.isRadio) "Ver datos de la canción" else "Ver datos del archivo") { showTrackData(track) }
        if (!track.isRadio && !track.isCloud) sh.item("🏷", "Visor de etiquetas", "Etiquetas incrustadas y valores múltiples") { showTagViewer(track) }
        if (!track.isRadio && !track.isVideo && !track.isCloud) {
            sh.item("🏷", "Editar etiquetas…", "Título, artista, álbum, año y género") { askEditTags(track) }
            sh.item("🌐", "Buscar datos y carátula en internet", "MusicBrainz · solo al tocar") { buscarDatosOnline(track) }
            sh.item("🖼", "Cambiar carátula…", "Imagen de tu teléfono") {
                pendientePortada = track; pickArtwork.launch(arrayOf("image/*"))
            }
            if (ArtworkLoader.overrideFile(this, track).exists()) {
                sh.item("↩", "Quitar carátula personalizada") {
                    ArtworkLoader.overrideFile(this, track).delete(); ArtworkLoader.clearFor(track)
                    ultimoUriPortada = null; toast("Carátula original restaurada"); refresh(); updatePlayerUi()
                }
            }
        }
        if (!track.isRadio && !track.isCloud) {
            sh.divider()
            sh.item("✏", "Renombrar archivo…") { askRenameFile(track) }
            sh.item("📁", "Mover a carpeta…") { askMoveFile(track) }
            sh.item("🗑", "Borrar archivo…", "Android te pedirá confirmar", danger = true) { askDeleteFile(track) }
        }
        sh.show()
        return true
    }

    private fun askRenamePlaylist(name: String) {
        val input = EditText(this).apply { setText(name); setSelection(text.length); hint = "Nuevo nombre" }
        dlg().setTitle("✏ Renombrar lista").setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Renombrar") { _, _ ->
                val newName = input.text.toString().trim()
                if (store.renamePlaylist(name, newName)) { toast("Lista renombrada a $newName"); refresh() }
                else toast("Ese nombre ya existe o está vacío")
            }.show()
    }
    private fun askDeletePlaylist(name: String) {
        dlg().setTitle("🗑 Borrar lista")
            .setMessage("¿Borrar la lista “$name”?\n\nSolo se borra la lista; tus canciones no se tocan.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Borrar lista") { _, _ ->
                if (store.deletePlaylist(name)) { toast("Lista borrada"); refresh() }
            }.show()
    }


    // ---------- Archivos: borrar / renombrar / mover con MediaStore ----------
    // Sin accesibilidad ni "acceso a todos los archivos": Android muestra su propio
    // diálogo de permiso para borrar o modificar archivos que la app no creó.
    private fun askDeleteFile(track: Track) {
        val sizeMb = track.sizeBytes / 1048576.0
        dlg().setTitle("🗑 Borrar archivo")
            .setMessage("¿Borrar “${track.title}” de tu teléfono?\n\n" +
                "📁 ${track.folder.ifBlank { "Sin carpeta" }} · ${"%.1f".format(sizeMb)} MB · ${track.formatLabel}\n\n" +
                "Se quitará también de listas, favoritos y recientes de Tu Music Flow. " +
                "Android te pedirá confirmarlo en su propio diálogo; según tu teléfono puede ir a la papelera del sistema o borrarse definitivo.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Borrar") { _, _ -> deleteFile(track) }
            .show()
    }

    private fun deleteFile(track: Track) {
        if (necesitaPin()) { pedirPin { deleteFile(track) }; return }
        val uri = Uri.parse(track.uri)
        if (Build.VERSION.SDK_INT >= 30) {
            pendienteArchivo = track
            runCatching {
                val sender = MediaStore.createDeleteRequest(contentResolver, listOf(uri)).intentSender
                deleteRequest.launch(IntentSenderRequest.Builder(sender).build())
            }.onFailure { pendienteArchivo = null; toast("Android no permitió pedir el borrado") }
            return
        }
        // Android 10 y anteriores: borrado directo o permiso recuperable del sistema.
        runCatching { contentResolver.delete(uri, null, null) }
            .onSuccess { if (it > 0) onArchivoBorrado(track) else toast("No se encontró el archivo") }
            .onFailure { e ->
                if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) {
                    pendienteArchivo = track
                    runCatching {
                        deleteRequest.launch(IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build())
                    }.onFailure { pendienteArchivo = null; toast("Android no permitió pedir el borrado") }
                } else toast("No se pudo borrar: Android lo bloqueó")
            }
    }

    private fun onArchivoBorrado(track: Track) {
        store.removeTrack(track.uri)
        library = library.filter { it.uri != track.uri }; libraryVersion++; categorySummaryCache.clear(); sortedCacheKey = null; resumenCacheKey = null
        videos = videos.filter { it.uri != track.uri }
        visible = visible.filter { it.uri != track.uri }
        if (PlayerController.current?.uri == track.uri) {
            PlayerController.stopAndClear()
            if (panelGrande.visibility == View.VISIBLE) closeFullPlayer()
        }
        toast("Archivo borrado 🗑")
        loadLibrary(); refresh(); updatePlayerUi()
    }

    private fun extensionOf(track: Track): String {
        val fromMime = when (track.mimeType.lowercase()) {
            "audio/mpeg" -> "mp3"; "audio/flac", "audio/x-flac" -> "flac"; "audio/mp4" -> "m4a"
            "audio/ogg" -> "ogg"; "audio/wav", "audio/x-wav" -> "wav"; "audio/opus" -> "opus"
            "video/mp4" -> "mp4"; "video/x-matroska" -> "mkv"; "video/webm" -> "webm"
            "video/quicktime" -> "mov"; "video/3gpp" -> "3gp"; else -> ""
        }
        return fromMime
    }

    private fun askRenameFile(track: Track) {
        if (necesitaPin()) { pedirPin { askRenameFile(track) }; return }
        val ext = extensionOf(track)
        val input = EditText(this).apply {
            setText(track.title); setSelection(text.length); hint = "Nuevo nombre"
        }
        dlg().setTitle("✏ Renombrar archivo").setView(input)
            .setMessage(if (ext.isNotBlank()) "La extensión .$ext se conserva sola." else null)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Renombrar") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) toast("Escribe un nombre primero")
                else requestWrite(track, "renombrar", name)
            }.show()
    }

    private fun askEditTags(track: Track) {
        if (necesitaPin()) { pedirPin { askEditTags(track) }; return }
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(Diseno.ESPACIO_XL), dp(Diseno.ESPACIO_S), dp(Diseno.ESPACIO_XL), 0)
        }
        fun field(label: String, value: String): EditText {
            box.addView(TextView(this).apply { text = label })
            return EditText(this).apply { setText(value); setSelection(text.length) }.also { box.addView(it) }
        }
        val title = field("Título", track.title)
        val artist = field("Artista", track.artist)
        val album = field("Álbum", track.album)
        val year = field("Año", if (track.year > 0) track.year.toString() else "")
        val genre = field("Género", track.genre)
        val scroll = ScrollView(this).apply { addView(box) }
        dlg().setTitle("🏷 Editar etiquetas").setView(scroll)
            .setMessage("Android te pedirá permiso para modificar el archivo.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                val sep = "\u001f"
                val valor = listOf(
                    title.text.toString().trim(), artist.text.toString().trim(),
                    album.text.toString().trim(), year.text.toString().trim(),
                    genre.text.toString().trim()
                ).joinToString(sep)
                if (title.text.isBlank()) toast("El título no puede quedar vacío")
                else requestWrite(track, "etiquetas", valor)
            }.show()
    }

    private fun askMoveFile(track: Track) {
        if (necesitaPin()) { pedirPin { askMoveFile(track) }; return }
        val base = if (track.isVideo) listOf("Movies", "Movies/TuMusicFlow", "DCIM", "Download")
                   else listOf("Music", "Music/TuMusicFlow", "Download", "Podcasts", "Audiobooks")
        val existing = (library + videos).map { it.folder }.filter { it.isNotBlank() }.distinct().sorted()
        val folders = (base + existing).distinct().filter { it != track.folder }
        val sh = sheet().trackHeader(track).section("Mover a carpeta")
        folders.forEach { folder ->
            sh.item("📁", folder) { requestWrite(track, "mover", folder) }
        }
        sh.show()
    }

    private fun requestWrite(track: Track, accion: String, valor: String) {
        val uri = Uri.parse(track.uri)
        if (Build.VERSION.SDK_INT >= 30) {
            pendienteArchivo = track; pendienteAccion = accion; pendienteValor = valor
            runCatching {
                val sender = MediaStore.createWriteRequest(contentResolver, listOf(uri)).intentSender
                writeRequest.launch(IntentSenderRequest.Builder(sender).build())
            }.onFailure {
                pendienteArchivo = null; pendienteAccion = ""; pendienteValor = ""
                toast("Android no permitió pedir permiso de escritura")
            }
            return
        }
        aplicarRenombrarOMover(track, accion, valor)
    }

    private fun aplicarRenombrarOMover(track: Track, accion: String, valor: String) {
        val uri = Uri.parse(track.uri)
        val values = ContentValues()
        var updated = track
        when (accion) {
            "renombrar" -> {
                val ext = extensionOf(track)
                val display = if (ext.isNotBlank() && !valor.lowercase().endsWith(".$ext")) "$valor.$ext" else valor
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, display)
                values.put(MediaStore.MediaColumns.TITLE, valor.removeSuffix(".$ext"))
                updated = track.copy(title = valor.removeSuffix(".$ext"))
            }
            "etiquetas" -> {
                val parts = valor.split("\u001f")
                val newTitle = parts.getOrElse(0) { track.title }.ifBlank { track.title }
                val newArtist = parts.getOrElse(1) { track.artist }
                val newAlbum = parts.getOrElse(2) { track.album }
                val newYear = parts.getOrElse(3) { "" }.toIntOrNull() ?: 0
                val newGenre = parts.getOrElse(4) { track.genre }
                values.put(MediaStore.MediaColumns.TITLE, newTitle)
                values.put(MediaStore.Audio.Media.ARTIST, newArtist)
                values.put(MediaStore.Audio.Media.ALBUM, newAlbum)
                values.put(MediaStore.Audio.Media.YEAR, newYear)
                if (Build.VERSION.SDK_INT >= 30) values.put(MediaStore.Audio.Media.GENRE, newGenre)
                updated = track.copy(title = newTitle, artist = newArtist, album = newAlbum,
                    year = newYear, genre = newGenre)
            }
            "mover" -> {
                if (Build.VERSION.SDK_INT < 29) { toast("Mover carpetas necesita Android 10 o más nuevo"); return }
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, valor.trim('/') + "/")
                updated = track.copy(folder = valor.trim('/'))
            }
            else -> return
        }
        runCatching { contentResolver.update(uri, values, null, null) }
            .onSuccess { rows ->
                if (rows > 0) {
                    store.updateTrack(updated); PlayerController.replaceTrack(updated)
                    toast(when (accion) {
                        "renombrar" -> "Archivo renombrado ✏"
                        "etiquetas" -> "Etiquetas guardadas 🏷"
                        else -> "Archivo movido a ${updated.folder} 📁"
                    })
                    loadLibrary(); refresh(); updatePlayerUi()
                } else toast("Android no aplicó el cambio")
            }
            .onFailure { e ->
                if (Build.VERSION.SDK_INT >= 29 && Build.VERSION.SDK_INT < 30 && e is RecoverableSecurityException) {
                    pendienteArchivo = track; pendienteAccion = accion; pendienteValor = valor
                    runCatching {
                        writeRequest.launch(IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build())
                    }.onFailure { pendienteArchivo = null; toast("Android no permitió pedir permiso de escritura") }
                } else toast("No se pudo modificar: Android lo bloqueó")
            }
    }

    private fun askAddToPlaylist(track: Track) {
        val sh = sheet().trackHeader(track).section("Agregar a una lista")
        store.names().forEach { name ->
            sh.item(if (name == PlaylistStore.FAVORITES) "⭐" else "🎵", name,
                "${store.tracks(name).size} canciones") {
                toast(if (store.add(name, track)) "Agregada a $name" else "Ya estaba en $name")
                refresh(); updatePlayerUi()
            }
        }
        sh.item("➕", "Nueva lista…") { askNewPlaylist() }
        sh.show()
    }

    // ---------- Ecualizador propio Tu Music Flow ----------
    // Presets propios (curvas en dB a 31/62/125/250/500/1k/2k/4k/8k/16k Hz),
    // interpolados a las bandas reales del teléfono. Ideas de reproductores
    // clásicos (JetAudio/Poweramp), curvas y código originales.
    private val eqPresetsPropios: List<Pair<String, FloatArray>> = listOf(
        "Plano" to floatArrayOf(0f,0f,0f,0f,0f,0f,0f,0f,0f,0f),
        "Graves+" to floatArrayOf(6f,5f,4f,2f,0f,0f,0f,1f,2f,3f),
        "Rock" to floatArrayOf(5f,4f,2f,0f,-1f,1f,3f,4f,5f,5f),
        "Pop" to floatArrayOf(2f,3f,4f,3f,1f,0f,2f,3f,4f,3f),
        "Vocal" to floatArrayOf(-2f,-1f,0f,2f,4f,4f,3f,2f,1f,0f),
        "Electrónica" to floatArrayOf(6f,5f,3f,0f,-2f,1f,3f,4f,5f,6f),
        "Jazz" to floatArrayOf(3f,3f,2f,2f,1f,1f,2f,3f,3f,4f),
        "Clásica" to floatArrayOf(3f,2f,1f,0f,0f,0f,1f,2f,3f,4f),
        "Metal" to floatArrayOf(6f,5f,3f,1f,-2f,0f,3f,5f,6f,6f),
        "Suave" to floatArrayOf(2f,2f,1f,0f,0f,0f,0f,-1f,-2f,-3f)
    )
    private val eqFreqsRef = floatArrayOf(31f,62f,125f,250f,500f,1000f,2000f,4000f,8000f,16000f)

    private fun eqCurveDb(curve: FloatArray, freqHz: Float): Float {
        if (freqHz <= eqFreqsRef.first()) return curve.first()
        if (freqHz >= eqFreqsRef.last()) return curve.last()
        for (i in 0 until eqFreqsRef.lastIndex) {
            if (freqHz in eqFreqsRef[i]..eqFreqsRef[i+1]) {
                val f = (kotlin.math.ln(freqHz/eqFreqsRef[i]) / kotlin.math.ln(eqFreqsRef[i+1]/eqFreqsRef[i])).toFloat()
                return curve[i] + (curve[i+1]-curve[i]) * f
            }
        }
        return 0f
    }

    /** Aplica ecualizador propio guardado (preset o bandas) + graves/espacial. */
    private fun applyEqualizerSettings() {
        PlayerController.applyAudioFx(prefs.getInt("eq_bass", 0), prefs.getInt("eq_virt", 0), prefs.getInt("eq_reverb", 0), prefs.getInt("eq_reverb_cantidad", 50))
        val eq = PlayerController.equalizer() ?: return
        runCatching {
            val enabled = prefs.getBoolean("eq_enabled", false)
            eq.enabled = enabled
            if (!enabled) return
            val bands = prefs.getString("eq_bands", null)
            val own = prefs.getString("eq_own_preset", null)
            val legacy = prefs.getInt("eq_preset", -1)
            when {
                !bands.isNullOrBlank() -> {
                    val levels = bands.split(",").mapNotNull { it.toShortOrNull() }
                    for (i in 0 until minOf(levels.size, eq.numberOfBands.toInt())) {
                        eq.setBandLevel(i.toShort(), levels[i].coerceIn(eq.bandLevelRange[0], eq.bandLevelRange[1]))
                    }
                }
                own != null -> {
                    val curve = eqPresetsPropios.firstOrNull { it.first == own }?.second ?: return@runCatching
                    for (i in 0 until eq.numberOfBands) {
                        val db = eqCurveDb(curve, eq.getCenterFreq(i.toShort()) / 1000f)
                        eq.setBandLevel(i.toShort(), (db * 100).toInt().toShort()
                            .coerceIn(eq.bandLevelRange[0], eq.bandLevelRange[1]))
                    }
                }
                legacy in 0 until eq.numberOfPresets -> eq.usePreset(legacy.toShort())
            }
        }
    }

    private fun showEqualizer() {
        if (PlayerController.current == null) {
            toast("Reproduce una canción primero para activar el ecualizador 🎚"); return
        }
        openFullPlayer()
        val panel = findViewById<View>(R.id.panelEcualizador)
        if (panel.visibility == View.VISIBLE) {
            panel.animate().alpha(0f).setDuration(160).withEndAction {
                panel.visibility = View.GONE; panel.alpha = 1f
            }.start()
            return
        }
        buildEqualizerPanel()
        panel.visibility = View.VISIBLE
        panel.alpha = 0f; panel.translationY = 30f
        panel.animate().alpha(1f).translationY(0f).setDuration(260)
            .setInterpolator(DecelerateInterpolator()).start()
        (panel.parent?.parent as? ScrollView)?.post {
            (panel.parent?.parent as? ScrollView)?.smoothScrollTo(0, panel.top)
        }
    }

    // ---------- ecualizador propio de 10 bandas ----------
    private fun eq10Gains(): FloatArray {
        val g = FloatArray(10)
        prefs.getString("eq10_gains", null)?.split(",")?.forEachIndexed { i, v ->
            if (i < 10) { val f = v.toFloatOrNull() ?: 0f; g[i] = if (f.isFinite()) f.coerceIn(-12f, 12f) else 0f }
        }
        return g
    }

    private fun loadEq10() {
        if (prefs.getBoolean("eq_override_on", false)) restoreEqBase()
        Eq10.setProtect(prefs.getBoolean("eq10_protect", true))
        Eq10.set(prefs.getBoolean("eq10_on", false), prefs.getFloat("eq10_pre", 0f), eq10Gains())
        Eq10.setParametric(parametricBands())
        Eq10.setBalance(prefs.getFloat("balance_lr", 0f).let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f })
    }
    // Throttle: arrastrar/animar llama decenas de veces por segundo; se aplica y
    // guarda como máximo cada 90 ms, siempre con el último valor.
    private val eq10Handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var eq10Pending: Runnable? = null
    private fun saveEq10Throttled(on: Boolean, pre: Float, g: FloatArray, preset: String?) {
        eq10Pending?.let { eq10Handler.removeCallbacks(it) }
        val r = Runnable { saveEq10(on, pre, g, preset) }
        eq10Pending = r
        eq10Handler.postDelayed(r, 90)
    }

    private fun saveEq10(on: Boolean, pre: Float, g: FloatArray, preset: String?) {
        // Cambio manual (o perfil de audífonos): pasa a ser tu EQ base y ya no
        // se restaura el anterior al cambiar de canción.
        if (prefs.getBoolean("eq_override_on", false)) {
            prefs.edit().putBoolean("eq_override_on", false).remove("eq_override_uri").apply()
        }
        prefs.edit().putBoolean("eq10_on", on).putFloat("eq10_pre", pre)
            .putString("eq10_gains", g.joinToString(",") { "%.1f".format(java.util.Locale.US, it) })
            .apply {
                if (preset != null) putString("eq10_preset", preset) else remove("eq10_preset")
                if (preset == null || !preset.startsWith("🎧")) remove("audifonos_perfil")
            }
            .apply()
        Eq10.set(on, pre, g)
    }

    private fun buildEq10Section() {
        val box = findViewById<android.widget.LinearLayout>(R.id.eq10Box) ?: return
        box.removeAllViews()
        val p = palette()
        var on = prefs.getBoolean("eq10_on", false)
        var pre = prefs.getFloat("eq10_pre", 0f)
        var preset: String? = prefs.getString("eq10_preset", null)
        val titulo = TextView(this).apply {
            text = "🎛 Ecualizador de 10 bandas"; setTextColor(p.text); textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val btn = Button(this).apply {
            textSize = 12f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; minWidth = dp(48); setPadding(dp(12), dp(4), dp(12), dp(4))
            setBackgroundResource(R.drawable.bg_chip)
        }
        fun paintBtn() {
            btn.text = if (on) "Activado ✓" else "Apagado"
            btn.backgroundTintList = null
            btn.background = if (on) GradientDrawable().apply {
                cornerRadius = dp(Diseno.RADIO_CHIP).toFloat(); setColor(p.accent)
            } else Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
            btn.setTextColor(if (on) onAccent(p.accent) else p.text)
        }
        val head = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
            addView(titulo, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(btn, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        }
        box.addView(head)
        val vista = com.zakponeck.tumusicflow.ui.Eq10View(this, p.accent, p.text, p.soft)
        vista.setNow(eq10Gains())
        val chips = mutableListOf<Pair<String, Button>>()
        fun paintChips() {
            for ((n, b) in chips) {
                val a = n == preset
                b.backgroundTintList = null
                b.background = if (a) GradientDrawable().apply {
                    cornerRadius = dp(Diseno.RADIO_CHIP).toFloat(); setColor(p.accent)
                } else Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
                b.setTextColor(if (a) onAccent(p.accent) else p.text)
            }
        }
        vista.onChange = { g ->
            val copia = g.copyOf()
            val manual = vista.isDragging()
            if (manual && preset != null) { preset = null; paintChips() }
            saveEq10Throttled(on, pre, copia, preset)
        }
        btn.setOnClickListener {
            on = !on; paintBtn(); saveEq10(on, pre, vista.gains.copyOf(), preset)
        }
        paintBtn()
        box.addView(vista, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // presets
        val fila = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        for ((nombre, curva) in eqPresetsPropios) {
            val chip = Button(this).apply {
                text = nombre; textSize = 13f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; minWidth = dp(48); setPadding(dp(12), dp(4), dp(12), dp(4))
                layoutParams = android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply { marginEnd = dp(8) }
                setBackgroundResource(R.drawable.bg_chip)
                setOnClickListener {
                    preset = nombre; on = true; paintBtn(); paintChips()
                    vista.animateTo(curva)
                }
            }
            chips += nombre to chip; fila.addView(chip)
        }
        paintChips()
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(fila) },
            android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        // preamp
        val etiqueta = TextView(this).apply { setTextColor(p.text); textSize = 13f }
        fun paintPre() { etiqueta.text = "Preamp: %+.1f dB".format(java.util.Locale.US, pre) }
        paintPre()
        val barra = SeekBar(this).apply {
            minHeight = dp(48)
            max = 240; progress = ((pre + 12f) * 10).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    pre = v / 10f - 12f; paintPre(); saveEq10Throttled(on, pre, vista.gains.copyOf(), preset)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        box.addView(etiqueta, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        box.addView(barra)
        val prot = TextView(this).apply {
            setTextColor(p.soft); textSize = 12f
            fun t() { text = if (Eq10.protect) "🛡 Protección contra distorsión: activada (toca para cambiar)" else "🛡 Protección contra distorsión: apagada (toca para cambiar)" }
            t()
            minHeight = dp(48); gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
            setOnClickListener {
                Eq10.setProtect(!Eq10.protect); prefs.edit().putBoolean("eq10_protect", Eq10.protect).apply()
                t()
            }
        }
        box.addView(prot)
        // Balance izquierda/derecha: funciona aunque el EQ esté apagado.
        var balance = prefs.getFloat("balance_lr", 0f).let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
        val balanceEtiqueta = TextView(this).apply { setTextColor(p.text); textSize = 13f }
        fun paintBalance() {
            val pct = kotlin.math.round(kotlin.math.abs(balance) * 100).toInt()
            balanceEtiqueta.text = when {
                balance < -0.005f -> "🎧 Balance L/R: izquierda $pct%"
                balance > 0.005f -> "🎧 Balance L/R: derecha $pct%"
                else -> "🎧 Balance L/R: centro"
            }
        }
        paintBalance()
        val balanceBarra = SeekBar(this).apply {
            minHeight = dp(48)
            max = 200; progress = ((balance + 1f) * 100).toInt().coerceIn(0, 200)
            contentDescription = "Balance izquierda derecha"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    balance = (v - 100) / 100f
                    if (kotlin.math.abs(balance) < 0.03f) balance = 0f // imán al centro
                    paintBalance()
                    prefs.edit().putFloat("balance_lr", balance).apply()
                    Eq10.setBalance(balance)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { progress = ((balance + 1f) * 100).toInt() }
            })
        }
        val balanceCentro = Button(this).apply {
            text = "Centro"; textSize = 12f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; minWidth = dp(48); setPadding(dp(12), dp(4), dp(12), dp(4))
            setBackgroundResource(R.drawable.bg_chip)
            backgroundTintList = ColorStateList.valueOf(p.surface); setTextColor(p.text)
            setOnClickListener {
                balance = 0f; balanceBarra.progress = 100; paintBalance()
                prefs.edit().putFloat("balance_lr", 0f).apply(); Eq10.setBalance(0f)
            }
        }
        val balanceFila = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(TextView(this@MainActivity).apply { text = "L"; setTextColor(p.soft); textSize = 12f })
            addView(balanceBarra, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@MainActivity).apply { text = "R"; setTextColor(p.soft); textSize = 12f })
            addView(balanceCentro, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply { marginStart = dp(8) })
        }
        box.addView(balanceEtiqueta, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        box.addView(balanceFila)
        val perfilBtn = TextView(this).apply {
            val actual = prefs.getString("audifonos_perfil", null)
            text = "🎧 Perfil de audífonos: ${actual ?: "Ninguno"}  ›\n" +
                "Solo se aplica si tú eliges uno; nada se cambia solo."
            setTextColor(p.accent); textSize = 13f
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { showHeadphoneProfiles() }
        }
        box.addView(perfilBtn)
        box.addView(TextView(this).apply {
            text = "Abajo siguen los efectos del sistema (ecualizador del teléfono, graves, espacial). Si usas ambos, baja un poco el preamp."
            setTextColor(p.soft); textSize = 11f
        })
    }

    private fun buildEqualizerPanel() {
        buildEq10Section()
        val eq = PlayerController.equalizer()
        val estado = findViewById<TextView>(R.id.eqEstado)
        val btnOnOff = findViewById<Button>(R.id.btnEqOnOff)
        val presetsBox = findViewById<android.widget.LinearLayout>(R.id.eqPresets)
        val bandasBox = findViewById<android.widget.LinearLayout>(R.id.eqBandas)
        val graves = findViewById<SeekBar>(R.id.eqGraves)
        val espacial = findViewById<SeekBar>(R.id.eqEspacial)
        val p = palette()
        fun refreshEstado() {
            val on = prefs.getBoolean("eq_enabled", false)
            btnOnOff.text = if (on) "Activado ✓" else "Apagado"
            btnOnOff.setTextColor(if (on) onAccent(p.accent) else p.text)
            btnOnOff.backgroundTintList = null
            btnOnOff.background = if (on) GradientDrawable().apply {
                cornerRadius = dp(Diseno.RADIO_CHIP).toFloat(); setColor(p.accent)
            } else Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
            val nombre = prefs.getString("eq_own_preset", null)
                ?: if (!prefs.getString("eq_bands", null).isNullOrBlank()) "Manual" else "Plano"
            val actual = PlayerController.equalizer()
            estado.text = if (actual == null) "Tu teléfono no expuso ecualizador para esta sesión."
                else "Preset: $nombre · ${runCatching { actual.numberOfBands }.getOrDefault(0)} bandas · se escucha al mover y se guarda solo."
        }
        btnOnOff.setOnClickListener {
            prefs.edit().putBoolean("eq_enabled", !prefs.getBoolean("eq_enabled", false)).apply()
            applyEqualizerSettings(); refreshEstado()
        }
        presetsBox.removeAllViews()
        for ((nombre, _) in eqPresetsPropios) {
            val chip = Button(this).apply {
                text = nombre; textSize = 13f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; minWidth = dp(48); setPadding(dp(12), dp(4), dp(12), dp(4))
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)
                ).apply { marginEnd = dp(8) }
                setBackgroundResource(R.drawable.bg_chip)
                val activo = prefs.getString("eq_own_preset", null) == nombre &&
                    prefs.getString("eq_bands", null).isNullOrBlank()
                backgroundTintList = null
                background = if (activo) GradientDrawable().apply {
                    cornerRadius = dp(Diseno.RADIO_CHIP).toFloat(); setColor(p.accent)
                } else Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
                setTextColor(if (activo) onAccent(p.accent) else p.text)
                setOnClickListener {
                    prefs.edit().putBoolean("eq_enabled", true)
                        .putString("eq_own_preset", nombre).remove("eq_bands").remove("eq_preset").apply()
                    applyEqualizerSettings(); buildEqualizerPanel()
                    toast("Preset $nombre 🎚")
                }
            }
            presetsBox.addView(chip)
        }
        bandasBox.removeAllViews()
        if (eq != null) {
            val min = eq.bandLevelRange[0].toInt(); val max = eq.bandLevelRange[1].toInt()
            for (band in 0 until eq.numberOfBands) {
                val freqHz = eq.getCenterFreq(band.toShort()) / 1000
                val fila = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                val etiqueta = TextView(this).apply {
                    text = if (freqHz >= 1000) "${freqHz / 1000}k" else "$freqHz"
                    setTextColor(p.soft); textSize = 12f
                    layoutParams = android.widget.LinearLayout.LayoutParams(dp(48),
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                val valor = TextView(this).apply {
                    setTextColor(p.text); textSize = 12f; gravity = android.view.Gravity.END
                    layoutParams = android.widget.LinearLayout.LayoutParams(dp(64),
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
                    text = "%.1f dB".format(eq.getBandLevel(band.toShort()) / 100.0)
                }
                val seekBar = SeekBar(this).apply {
                    minHeight = dp(48)
                    this.max = max - min
                    progress = eq.getBandLevel(band.toShort()).toInt() - min
                    layoutParams = android.widget.LinearLayout.LayoutParams(0,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    progressTintList = ColorStateList.valueOf(p.accent)
                    thumbTintList = ColorStateList.valueOf(p.accent)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                            if (!fromUser) return
                            val level = (progress + min).toShort()
                            // Revalidar sesión: crossfade puede liberar el EQ capturado.
                            val actual = PlayerController.equalizer() ?: return
                            runCatching { actual.setBandLevel(band.toShort(), level); actual.enabled = true }
                            valor.text = "%.1f dB".format(level / 100.0)
                            val levels = runCatching {
                                (0 until actual.numberOfBands).map { actual.getBandLevel(it.toShort()).toString() }
                            }.getOrDefault(emptyList())
                            if (levels.isEmpty()) return
                            prefs.edit().putBoolean("eq_enabled", true)
                                .putString("eq_bands", levels.joinToString(","))
                                .remove("eq_own_preset").remove("eq_preset").apply()
                            refreshEstado()
                        }
                        override fun onStartTrackingTouch(sb: SeekBar?) {}
                        override fun onStopTrackingTouch(sb: SeekBar?) {}
                    })
                }
                fila.addView(etiqueta); fila.addView(seekBar); fila.addView(valor)
                bandasBox.addView(fila)
            }
        }
        graves.progress = prefs.getInt("eq_bass", 0)
        espacial.progress = prefs.getInt("eq_virt", 0)
        fun fxListener(key: String) = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                prefs.edit().putInt(key, progress).apply()
                PlayerController.applyAudioFx(prefs.getInt("eq_bass", 0), prefs.getInt("eq_virt", 0), prefs.getInt("eq_reverb", 0), prefs.getInt("eq_reverb_cantidad", 50))
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        }
        graves.setOnSeekBarChangeListener(fxListener("eq_bass"))
        espacial.setOnSeekBarChangeListener(fxListener("eq_virt"))

        // ---- Más efectos al reproducir: reverb, loudness, velocidad, tono, visualizador ----
        fun chip(texto: String, activo: Boolean, onClick: () -> Unit) = Button(this).apply {
            text = texto; textSize = 13f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; minWidth = dp(48); setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)
            ).apply { marginEnd = dp(8) }
            setBackgroundResource(R.drawable.bg_chip)
            backgroundTintList = null
            background = if (activo) GradientDrawable().apply {
                cornerRadius = dp(Diseno.RADIO_CHIP).toFloat(); setColor(p.accent)
            } else Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
            setTextColor(if (activo) onAccent(p.accent) else p.text)
            setOnClickListener { onClick() }
        }
        val reverbBox = findViewById<android.widget.LinearLayout>(R.id.eqReverb)
        reverbBox.removeAllViews()
        val reverbs = listOf("Sin reverb", "Cuarto chico", "Cuarto", "Cuarto grande", "Sala", "Sala grande", "Plate")
        reverbs.forEachIndexed { i, nombre ->
            reverbBox.addView(chip(nombre, prefs.getInt("eq_reverb", 0) == i) {
                prefs.edit().putInt("eq_reverb", i).apply()
                PlayerController.applyAudioFx(prefs.getInt("eq_bass", 0), prefs.getInt("eq_virt", 0), i, prefs.getInt("eq_reverb_cantidad", 50))
                buildEqualizerPanel()
                toast(if (i == 0) "Reverberación apagada" else "Reverb: $nombre 🏛")
            })
        }
        val reverbCantidad = findViewById<SeekBar>(R.id.eqReverbCantidad)
        val reverbEtiqueta = findViewById<TextView>(R.id.eqReverbEtiqueta)
        fun reverbTexto(v: Int) = "🏛 Cantidad de reverberación: $v%" +
            if (prefs.getInt("eq_reverb", 0) == 0) " (elige un ambiente arriba)" else ""
        reverbCantidad.progress = prefs.getInt("eq_reverb_cantidad", 50)
        reverbEtiqueta.text = reverbTexto(reverbCantidad.progress)
        reverbCantidad.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                prefs.edit().putInt("eq_reverb_cantidad", progress).apply()
                reverbEtiqueta.text = reverbTexto(progress)
                PlayerController.applyAudioFx(prefs.getInt("eq_bass", 0), prefs.getInt("eq_virt", 0),
                    prefs.getInt("eq_reverb", 0), progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        val volumen = findViewById<SeekBar>(R.id.eqVolumen)
        val volEtiqueta = findViewById<TextView>(R.id.eqVolumenEtiqueta)
        fun volTexto(mb: Int) = "🔊 Volumen extra (loudness): ${if (mb == 0) "apagado" else "%+.1f dB".format(mb / 100.0)}"
        volumen.progress = (prefs.getInt("eq_loudness_mb", 0) / 100) + 15
        volEtiqueta.text = volTexto(prefs.getInt("eq_loudness_mb", 0))
        volumen.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val mb = (progress - 15) * 100
                prefs.edit().putInt("eq_loudness_mb", mb).apply()
                PlayerController.loudnessGainMb = mb
                volEtiqueta.text = volTexto(mb)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        val velocidad = findViewById<SeekBar>(R.id.eqVelocidad)
        val velEtiqueta = findViewById<TextView>(R.id.eqVelocidadEtiqueta)
        velocidad.progress = ((prefs.getFloat("speed", 1f) - 0.5f) * 100).toInt()
        velEtiqueta.text = "⏩ Velocidad: ${"%.2f".format(prefs.getFloat("speed", 1f))}x"
        velocidad.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val v = 0.5f + progress / 100f
                prefs.edit().putFloat("speed", v).apply()
                PlayerController.speed = v
                velEtiqueta.text = "⏩ Velocidad: ${"%.2f".format(v)}x"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        val tono = findViewById<SeekBar>(R.id.eqTono)
        val tonoEtiqueta = findViewById<TextView>(R.id.eqTonoEtiqueta)
        tono.progress = ((prefs.getFloat("pitch", 1f) - 0.5f) * 100).toInt()
        tonoEtiqueta.text = "🎼 Tono (pitch): ${"%.2f".format(prefs.getFloat("pitch", 1f))}x"
        tono.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val v = 0.5f + progress / 100f
                prefs.edit().putFloat("pitch", v).apply()
                PlayerController.pitch = v
                tonoEtiqueta.text = "🎼 Tono (pitch): ${"%.2f".format(v)}x"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        val visBox = findViewById<android.widget.LinearLayout>(R.id.eqVisualizador)
        visBox.removeAllViews()
        listOf("Barras", "Espejo", "Círculo", "Degradado", "Anillos", "Neón").forEachIndexed { idx, nombre -> val i = if (idx < 3) idx else idx + 3
            visBox.addView(chip(nombre, prefs.getInt("vis_modo", 0) == i) {
                prefs.edit().putInt("vis_modo", i).apply()
                visualizador.mode = i
                buildEqualizerPanel()
            })
        }
        findViewById<Button>(R.id.btnEqRestablecer).setOnClickListener {
            prefs.edit().putBoolean("eq_enabled", false).remove("eq_bands").remove("eq_own_preset")
                .remove("eq_preset").putInt("eq_bass", 0).putInt("eq_virt", 0)
                .putInt("eq_reverb", 0).putInt("eq_reverb_cantidad", 50).putInt("eq_loudness_mb", 0)
                .remove("audifonos_perfil")
                .putFloat("speed", 1f).putFloat("pitch", 1f).apply()
            PlayerController.loudnessGainMb = 0
            PlayerController.speed = 1f; PlayerController.pitch = 1f
            applyEqualizerSettings(); buildEqualizerPanel()
            toast("Efectos restablecidos ↩")
        }
        refreshEstado()
    }

    /** Borra caché de portadas/temporales. NO borra listas, favoritos ni ajustes. */
    private fun askClearCache() {
        if (necesitaPin()) { pedirPin { askClearCache() }; return }
        dlg().setTitle("Borrar caché")
            .setMessage("Se borran portadas en memoria y archivos temporales de la app.\n\nTus listas, favoritos, recientes y ajustes NO se borran.")
            .setPositiveButton("Borrar caché") { _, _ ->
                ArtworkLoader.clearCache()
                var freed = 0L
                fun deleteRec(file: java.io.File) {
                    if (file.isDirectory) file.listFiles()?.forEach { deleteRec(it) }
                    freed += if (file.isFile) file.length() else 0L
                    file.delete()
                }
                runCatching { cacheDir.listFiles()?.forEach { deleteRec(it) } }
                runCatching { externalCacheDir?.listFiles()?.forEach { deleteRec(it) } }
                toast("Caché borrada: ${"%.2f".format(freed / 1048576.0)} MB liberados 🧹")
                refresh()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun applyPlaybackSettings() {
        PlayerController.configure(
            prefs.getInt("crossfade_sec", 0),
            prefs.getBoolean("fade_play_pause", true),
            prefs.getFloat("speed", 1f),
            prefs.getBoolean("normalize", false),
            prefs.getFloat("pitch", 1f),
            prefs.getInt("eq_loudness_mb", 0),
            prefs.getInt("eq_reverb", 0), prefs.getInt("eq_reverb_cantidad", 50)
        )
    }

    /** Ajustes de reproducción (ideas tipo Symfonium, código propio). */
    private fun showPlaybackSettings() {
        if (necesitaPin()) { pedirPin { showPlaybackSettings() }; return }
        val crossfade = prefs.getInt("crossfade_sec", 0)
        val speed = prefs.getFloat("speed", 1f)
        val sleepMin = (PlayerController.sleepRemainingMs / 60000).toInt()
        val notifOk = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        sheet().title("Reproducción", "Transiciones, sonido y sesión")
            .section("Perfiles y protección")
            .item("🎛", "Perfil de uso", "Gym, coche o dormir con un toque",
                trailing = (prefs.getString("perfil_uso", "normal") ?: "normal").replaceFirstChar { it.uppercase() }) { showPerfilesUso() }
            .item("🔉", "Límite de volumen", "Tope para proteger tu oído",
                trailing = prefs.getInt("vol_limite", 0).let { if (it == 0) "Sin límite" else "$it %" }) { showLimiteVolumen() }
            .toggle("🎧", "Límite solo con audífonos", "Con la bocina no se limita",
                checked = prefs.getBoolean("vol_limite_solo_aud", true)) { on ->
                prefs.edit().putBoolean("vol_limite_solo_aud", on).apply(); aplicarLimiteVolumen()
            }
            .section("Transición")
            .item("🔀", "Crossfade entre canciones",
                if (crossfade == 0) "Apagado: paso sin hueco (gapless)" else "Se mezclan $crossfade s al final de cada canción",
                trailing = if (crossfade == 0) "Apagado" else "$crossfade s") {
                val secs = listOf(0, 2, 3, 5, 8, 10, 12)
                showChoiceSheet("Crossfade", "Con Apagado queda gapless",
                    secs.map { if (it == 0) "Apagado (gapless)" else "$it segundos" }, secs.indexOf(crossfade)) { i ->
                    prefs.edit().putInt("crossfade_sec", secs[i]).apply(); applyPlaybackSettings(); showPlaybackSettings()
                }
            }
            .toggle("🎚", "Fundido al pausar y reproducir", null, checked = prefs.getBoolean("fade_play_pause", true)) { on ->
                prefs.edit().putBoolean("fade_play_pause", on).apply(); applyPlaybackSettings()
            }
            .item("👋", "Bienvenida y tu nombre", "Elegir nombre, estilo de menú y tema otra vez") { showWelcome() }
            .item("👑", "Créditos", "Brandon Alberto Mendoza Morales (zakponeck) · vargvikernes05@gmail.com") { showAbout() }
            .section("Sonido")
            .item("⏩", "Velocidad", null, trailing = "${speed}x") {
                val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                showChoiceSheet("Velocidad", null, speeds.map { "${it}x" },
                    speeds.indexOfFirst { kotlin.math.abs(it - speed) < 0.01f }) { i ->
                    prefs.edit().putFloat("speed", speeds[i]).apply(); applyPlaybackSettings(); showPlaybackSettings()
                }
            }
            .item("🎼", "Tono (pitch)", "Se ajusta en Ecualizador y efectos",
                trailing = "${"%.2f".format(prefs.getFloat("pitch", 1f))}x") { showEqualizer() }
            .toggle("🔊", "ReplayGain / normalizar volumen", "Usa la etiqueta ReplayGain de cada pista, con límite por pico",
                checked = prefs.getBoolean("normalize", false)) { on ->
                prefs.edit().putBoolean("normalize", on).apply(); applyPlaybackSettings()
            }
            .item("📻", "Búfer de radio", "Solo radio: guarda audio por adelantado, menos cortes al perder señal",
                trailing = listOf("Normal", "Grande", "Máximo")[prefs.getInt("radio_buffer", 0).coerceIn(0, 2)]) {
                showChoiceSheet("Búfer de radio", "Solo afecta a la radio, con tope de memoria. Video y música local quedan normal. Se aplica la próxima vez que reproduzcas radio.",
                    listOf("Normal", "Grande (30 s)", "Máximo (60 s)"), prefs.getInt("radio_buffer", 0).coerceIn(0, 2)) { i ->
                    prefs.edit().putInt("radio_buffer", i).apply(); toast("Listo. Se aplica la próxima vez que reproduzcas radio")
                }
            }
            .toggle("🤫", "Omitir silencios", "Salta los silencios largos dentro de las canciones",
                checked = prefs.getBoolean("omitir_silencios", false)) { on ->
                prefs.edit().putBoolean("omitir_silencios", on).apply(); PlayerController.setSkipSilence(on)
            }
            .toggle("🧠", "Cola inteligente", "Al terminar la lista sigue con canciones parecidas",
                checked = prefs.getBoolean("cola_inteligente", false)) { on ->
                prefs.edit().putBoolean("cola_inteligente", on).apply()
            }
            .section("Sesión")
            .item("🌙", "Temporizador de sueño", if (sleepMin > 0) "Quedan ~$sleepMin min" else "Apagado", trailing = "›") {
                showSleepTimer()
            }
            .toggle("🖥", "Abrir reproductor grande al reproducir", null,
                checked = prefs.getBoolean("abrir_reproductor_auto", true)) { on ->
                prefs.edit().putBoolean("abrir_reproductor_auto", on).apply()
            }
            .toggle("📱", "Inmersivo sin teclas de navegación", "Desliza desde el borde para verlas",
                checked = !prefs.getBoolean("barras_siempre_visibles", false)) { on ->
                prefs.edit().putBoolean("barras_siempre_visibles", !on).apply()
                if (::panelGrande.isInitialized && panelGrande.visibility == View.VISIBLE) applyImmersive()
            }
            .item("🔔", "Notificación del reproductor",
                if (notifOk) "Activada" else "Bloqueada: toca para activar", trailing = if (notifOk) "✓" else "!") {
                prefs.edit().putBoolean("notif_aviso_mostrado", false).apply(); ensureNotificationPermission()
            }
            .show()
    }

    private fun showSleepTimer() {
        val fade = prefs.getInt("sleep_fade_sec", 10)
        sheet().title("Temporizador de sueño 🌙", "Al terminar baja el volumen suave y pausa")
            .item("⏱", "Duración", null,
                trailing = if (PlayerController.sleepRemainingMs > 0)
                    "~${PlayerController.sleepRemainingMs / 60000} min" else "Apagado") {
                val mins = listOf(0, 5, 10, 15, 30, 45, 60, 90, 120)
                showChoiceSheet("Duración del sueño", null,
                    mins.map { if (it == 0) "Apagado" else "$it minutos" }, -1) { i ->
                    PlayerController.setSleepTimer(mins[i])
                    toast(if (mins[i] == 0) "Temporizador apagado" else "Se pausará en ${mins[i]} minutos 🌙")
                }
            }
            .item("🔉", "Bajar volumen al final", "Fundido suave antes de pausar", trailing = "$fade s") {
                val secs = listOf(5, 10, 30, 60, 120)
                showChoiceSheet("Bajar volumen al final", null,
                    secs.map { "$it segundos" }, secs.indexOf(fade)) { i ->
                    prefs.edit().putInt("sleep_fade_sec", secs[i]).apply()
                    PlayerController.sleepFadeSec = secs[i]
                    toast("El volumen bajará durante ${secs[i]} s 🌙")
                }
            }
            .item("🎵", "Al terminar esta canción", "Pausa justo al final de la que suena",
                trailing = if (PlayerController.sleepAtEnd) "Activo" else null) {
                if (PlayerController.current == null) toast("Primero reproduce algo")
                else { PlayerController.sleepAtTrackEnd(!PlayerController.sleepAtEnd)
                    toast(if (PlayerController.sleepAtEnd) "Se pausará al terminar esta canción 🌙" else "Apagado") }
            }
            .item("➕", "Extender 10 minutos") {
                val actual = PlayerController.sleepRemainingMs
                PlayerController.setSleepTimer(((actual / 60000).toInt() + 10).coerceAtLeast(10))
                toast("Sueño extendido 10 minutos 🌙")
            }
            .show()
    }

    private fun showTrackData(t: Track) {
        val bitrateKbps = when {
            t.bitrate > 0 -> t.bitrate / 1000
            t.sizeBytes > 0 && t.durationMs > 0 -> t.sizeBytes * 8 / t.durationMs
            else -> 0L
        }
        val lines = mutableListOf<String>()
        lines += "Título: ${t.title}"
        if (t.artist.isNotBlank()) lines += "Artista: ${t.artist}"
        if (t.album.isNotBlank()) lines += "Álbum: ${t.album}"
        if (t.year > 0) lines += "Año: ${t.year}"
        if (t.trackNumber > 0) lines += "Pista: ${t.trackNumber % 1000}"
        if (t.genre.isNotBlank()) lines += "Género: ${t.genre}"
        if (t.folder.isNotBlank()) lines += "Carpeta: ${t.folder}"
        lines += "Tipo: ${when { t.isRadio -> "Radio en vivo"; t.isVideo -> "Video local"; else -> "Archivo local" }}"
        if (t.isVideo && t.width > 0 && t.height > 0) lines += "Resolución: ${t.width}x${t.height}"
        lines += "Formato: ${t.formatLabel}" + if (t.mimeType.isNotBlank()) " (${t.mimeType})" else ""
        if (t.isFlac) lines += "FLAC: sí, sin pérdida. Lo reproduce Android/Media3 si el archivo es compatible."
        if (t.durationMs > 0) lines += "Duración: ${formatTime(t.durationMs)}"
        if (t.sizeBytes > 0) lines += "Tamaño: ${"%.2f".format(t.sizeBytes / 1048576.0)} MB"
        if (bitrateKbps > 0) lines += "Bitrate aprox.: $bitrateKbps kbps"
        lines += "URI: ${t.uri}"
        dlg().setTitle("Datos de la canción")
            .setMessage(lines.joinToString("\n")).setPositiveButton("Cerrar", null).show()
    }


    // ---------- importar listas de otros reproductores (M3U/PLS/XSPF) ----------
    private fun normalizeImport(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(regexAcentos, "").replace('_', ' ').replace('-', ' ')
            .replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun displayNameOf(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0).orEmpty() else "" }
    }.getOrNull().orEmpty().ifBlank { uri.lastPathSegment.orEmpty().substringAfterLast('/') }

    private fun readPlaylistText(uri: Uri): String? = runCatching {
        // Tope exacto durante la lectura: antes se recortaba en silencio
        // a ~5 MB y la lista importada quedaba a medias sin avisar.
        val bytes = contentResolver.openInputStream(uri)?.use { input ->
            com.zakponeck.tumusicflow.data.TextoLimitado.leerBytes(input, 5_000_000)
        } ?: return@runCatching null
        when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, Charsets.UTF_16BE)
            else -> {
                val utf8 = String(bytes, Charsets.UTF_8)
                if (utf8.count { it == '\uFFFD' } > 8) String(bytes, Charsets.ISO_8859_1) else utf8
            }
        }
    }.getOrNull()

    /**
     * Empareja una entrada importada con la biblioteca: uri exacta, nombre de
     * archivo + carpeta, o artista/título/duración del #EXTINF. Las URL http
     * que no estén en radio entran como estación. Lo local no encontrado no
     * se agrega roto: se cuenta y se reporta.
     */
    private fun matchImported(
        entry: M3uParser.Entry,
        byUri: Map<String, Track>,
        byFile: Map<String, List<Track>>,
        byTitle: Map<String, List<Track>>
    ): Track? {
        val loc = entry.location.trim()
        byUri[loc]?.let { return it }
        val decoded = runCatching { Uri.decode(loc) }.getOrDefault(loc).replace('\\', '/')
        if (decoded.startsWith("http://", true) || decoded.startsWith("https://", true)) {
            val titulo = entry.title.ifBlank {
                decoded.substringAfterLast('/').substringBefore('?').ifBlank { "Estación importada" }
            }.take(200)
            return Track(id = decoded, title = titulo, artist = "Radio", uri = decoded, isRadio = true)
        }
        val path = decoded.removePrefix("file://").substringBefore('?')
        val fileName = path.substringAfterLast('/')
        val stem = fileName.substringBeforeLast('.')
        val (artistaExt, tituloExt) = if (entry.title.contains(" - ")) {
            entry.title.substringBefore(" - ").trim() to entry.title.substringAfter(" - ").trim()
        } else "" to entry.title.trim()
        val candidatos = LinkedHashSet<Track>()
        byFile[normalizeImport(fileName)]?.let { candidatos += it }
        byTitle[normalizeImport(tituloExt)]?.let { candidatos += it }
        byTitle[normalizeImport(stem)]?.let { candidatos += it }
        if (candidatos.isEmpty()) return null
        val pathNorm = normalizeImport(path)
        fun score(t: Track): Int {
            var sc = 0
            if (t.fileName.isNotBlank() && normalizeImport(t.fileName) == normalizeImport(fileName)) sc += 50
            if (t.folder.isNotBlank() && pathNorm.contains(normalizeImport(t.folder))) sc += 20
            if (tituloExt.isNotBlank() && normalizeImport(t.title) == normalizeImport(tituloExt)) sc += 30
            if (stem.isNotBlank() && normalizeImport(t.title) == normalizeImport(stem)) sc += 20
            if (artistaExt.isNotBlank() && normalizeImport(t.artist) == normalizeImport(artistaExt)) sc += 20
            if (entry.durationSec > 0 && t.durationMs > 0) {
                val diff = kotlin.math.abs(entry.durationSec - t.durationMs / 1000)
                sc += when { diff <= 2 -> 15; diff <= 5 -> 8; diff > 15 -> -25; else -> 0 }
            }
            return sc
        }
        val mejor = candidatos.maxByOrNull { score(it) } ?: return null
        return if (score(mejor) >= 30) mejor else null
    }

    private fun importPlaylistFiles(uris: List<Uri>) {
        toast("Importando listas… 📥")
        val snapshotLibrary = library; val snapshotVideos = videos; val snapshotRadio = radio
        Thread {
            val all = snapshotLibrary + snapshotVideos + snapshotRadio
            val byUri = all.associateBy { it.uri }
            val byFile = all.filter { it.fileName.isNotBlank() }
                .groupBy { normalizeImport(it.fileName) }
            val byTitle = all.groupBy { normalizeImport(it.title) }
            val resultados = mutableListOf<Triple<M3uParser.Imported, List<Track>, Int>>()
            var archivosSinListas = 0
            for (uri in uris) {
                val nombreArchivo = displayNameOf(uri)
                val fallback = nombreArchivo.substringBeforeLast('.')
                    .ifBlank { "Lista importada" }.take(120)
                val text = readPlaylistText(uri)
                val listas = if (text.isNullOrBlank()) emptyList()
                    else runCatching { M3uParser.parsePlaylists(text, fallback) }.getOrDefault(emptyList())
                if (listas.isEmpty()) { archivosSinListas++; continue }
                for (lista in listas) {
                    val tracks = mutableListOf<Track>()
                    var noEncontradas = 0
                    for (entry in lista.entries) {
                        val match = matchImported(entry, byUri, byFile, byTitle)
                        if (match == null) noEncontradas++ else tracks += match
                    }
                    resultados += Triple(lista, tracks.distinctBy { it.uri }, noEncontradas)
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val lineas = mutableListOf<String>()
                var primera: String? = null
                for ((imported, tracks, noEncontradas) in resultados) {
                    val nombreFinal = store.createImported(imported.name, tracks, imported.description)
                    if (nombreFinal == null) {
                        lineas += "• ${imported.name}: 0 encontradas ($noEncontradas no están en tu biblioteca)"
                    } else {
                        if (primera == null) primera = nombreFinal
                        lineas += "• $nombreFinal: ${tracks.size} canciones" +
                            if (noEncontradas > 0) " ($noEncontradas no encontradas)" else ""
                    }
                }
                if (archivosSinListas > 0) lineas += "• $archivosSinListas archivo(s) sin listas válidas"
                if (lineas.isEmpty()) lineas += "No se encontró ninguna lista válida (M3U, PLS, XSPF, iTunes, Rekordbox o Musicolet)."
                if (snapshotLibrary.isEmpty()) lineas += "\nOjo: tu biblioteca aún no cargaba; las rutas locales no se pudieron emparejar."
                dlg().setTitle("📥 Importar listas")
                    .setMessage(lineas.joinToString("\n"))
                    .setPositiveButton(if (primera != null) "Abrir lista" else "Cerrar") { _, _ ->
                        if (primera != null) { tab = Tab.LISTAS; openPlaylist = primera; refresh() }
                    }
                    .setNegativeButton("Cerrar", null).show()
                refresh()
            }
        }.start()
    }

    private fun askNewPlaylist() {
        val input = EditText(this).apply { hint = getString(R.string.nombre_lista) }
        val desc = EditText(this).apply { hint = "Descripción (opcional)"; minLines = 2 }
        val col = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0)
            addView(input); addView(desc)
        }
        dlg().setTitle(getString(R.string.nueva_lista)).setView(col)
            .setPositiveButton(getString(R.string.crear)) { _, _ ->
                val name = input.text.toString().trim()
                if (store.create(name)) {
                    store.setDescription(name, desc.text.toString())
                    toast(getString(R.string.lista_creada)); go(Tab.LISTAS)
                } else toast("Ese nombre ya existe o está vacío")
            }.setNegativeButton(getString(R.string.cancelar), null).show()
    }

    private fun askPlaylistDescription(name: String) {
        val input = EditText(this).apply {
            setText(store.description(name)); setSelection(text.length)
            hint = "Descripción de esta lista"; minLines = 3; maxLines = 6
        }
        dlg().setTitle("📝 Descripción").setMessage(name).setView(input)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Quitar") { _, _ -> store.setDescription(name, ""); refresh() }
            .setPositiveButton("Guardar") { _, _ ->
                store.setDescription(name, input.text.toString()); toast("Descripción guardada 📝"); refresh()
            }.show()
    }

    // ---------- personalización ----------
    private fun palette(): Palette {
        val tema = prefs.getString("tema", "oscuro") ?: "oscuro"
        val clave = tema + "|" + (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) + "|" +
            prefs.getInt("paleta_bg", 0) + "," + prefs.getInt("paleta_surface", 0) + "," +
            prefs.getInt("paleta_text", 0) + "," + prefs.getInt("paleta_soft", 0) + "," +
            prefs.getInt("paleta_accent", 0)
        paletteCache?.let { if (paletteCacheKey == clave) return it }
        val calculada = paletteSinCache(tema)
        paletteCacheKey = clave; paletteCache = calculada
        return calculada
    }

    private fun paletteSinCache(temaGuardado: String): Palette {
        if (temaGuardado == "personalizado") {
            val base = Palette(Color.parseColor("#0E1220"), Color.parseColor("#1A2138"),
                Color.parseColor("#F2F5FA"), Color.parseColor("#9AA7BD"), Color.parseColor("#4FC3F7"))
            return Palette(
                prefs.getInt("paleta_bg", base.bg), prefs.getInt("paleta_surface", base.surface),
                prefs.getInt("paleta_text", base.text), prefs.getInt("paleta_soft", base.soft),
                prefs.getInt("paleta_accent", base.accent))
        }
        val temaEfectivo = temaGuardado.let { t ->
            if (t == "sistema") (if ((resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES) "oscuro" else "claro") else t
        }
        return when (temaEfectivo) {
        "claro" -> Palette(Color.parseColor("#F4F6FB"), Color.WHITE, Color.parseColor("#172033"), Color.parseColor("#5B6B82"), Color.parseColor("#1565C0"))
        "morado" -> Palette(Color.parseColor("#1B102E"), Color.parseColor("#2C1B4D"), Color.WHITE, Color.parseColor("#C9B8E8"), Color.parseColor("#BA68C8"))
        "verde" -> Palette(Color.parseColor("#0C1F18"), Color.parseColor("#173529"), Color.WHITE, Color.parseColor("#A9CBBB"), Color.parseColor("#2ECC71"))
        "naranja" -> Palette(Color.parseColor("#211408"), Color.parseColor("#38220F"), Color.WHITE, Color.parseColor("#E4C39A"), Color.parseColor("#FF9800"))
        "amoled" -> Palette(Color.BLACK, Color.parseColor("#0A0A0A"), Color.WHITE, Color.parseColor("#9E9E9E"), Color.parseColor("#00E5FF"))
        "rosa" -> Palette(Color.parseColor("#2A0E1E"), Color.parseColor("#43172F"), Color.WHITE, Color.parseColor("#F3B8D4"), Color.parseColor("#FF5CA8"))
        "rojo" -> Palette(Color.parseColor("#240B0B"), Color.parseColor("#3D1212"), Color.WHITE, Color.parseColor("#E8AAAA"), Color.parseColor("#FF5252"))
        "azul" -> Palette(Color.parseColor("#081426"), Color.parseColor("#12263F"), Color.WHITE, Color.parseColor("#A9C6E8"), Color.parseColor("#40A9FF"))
        "turquesa" -> Palette(Color.parseColor("#06201E"), Color.parseColor("#0E3633"), Color.WHITE, Color.parseColor("#A7DDD8"), Color.parseColor("#1DE9C3"))
        "dorado" -> Palette(Color.parseColor("#211A05"), Color.parseColor("#382D0E"), Color.WHITE, Color.parseColor("#E8D9A0"), Color.parseColor("#FFC400"))
        "gris" -> Palette(Color.parseColor("#161616"), Color.parseColor("#262626"), Color.parseColor("#F5F5F5"), Color.parseColor("#BDBDBD"), Color.parseColor("#E0E0E0"))
        "claro_rosa" -> Palette(Color.parseColor("#FFF3F8"), Color.WHITE, Color.parseColor("#3A1226"), Color.parseColor("#8A5A72"), Color.parseColor("#E91E63"))
        else -> Palette(Color.parseColor("#0E1220"), Color.parseColor("#1A2138"), Color.parseColor("#F2F5FA"), Color.parseColor("#9AA7BD"), Color.parseColor("#4FC3F7"))
        }
    }

    private fun isLightPalette(p: Palette): Boolean =
        (0.299 * Color.red(p.bg) + 0.587 * Color.green(p.bg) + 0.114 * Color.blue(p.bg)) > 170

    /** Texto legible sobre el acento: blanco o casi negro según luminancia. */
    private fun onAccent(accent: Int): Int =
        if ((0.299 * Color.red(accent) + 0.587 * Color.green(accent) +
                0.114 * Color.blue(accent)) > 170) Color.parseColor("#14181F") else Color.WHITE

    private fun applyTheme() {
        val p = palette()
        root.setBackgroundColor(p.bg)
        // Tint, no setBackgroundColor: conserva el radio de tarjeta (20dp)
        // de bg_panel/bg_mini/bg_nav en vez de volverlos cuadrados.
        panelInicio.backgroundTintList = ColorStateList.valueOf(p.surface)
        panelReproductor.backgroundTintList = ColorStateList.valueOf(p.surface)
        findViewById<View>(R.id.panelEcualizador)?.backgroundTintList = ColorStateList.valueOf(p.surface)
        findViewById<View>(R.id.navInferior)?.backgroundTintList = ColorStateList.valueOf(p.surface)
        WindowInsetsControllerCompat(window, root).isAppearanceLightStatusBars =
            isLightPalette(p)
        WindowInsetsControllerCompat(window, root).isAppearanceLightNavigationBars =
            isLightPalette(p)
        if (::panelGrande.isInitialized) panelGrande.setBackgroundColor(p.bg)
        window.statusBarColor = p.bg; window.navigationBarColor = p.bg
        // Divisor de lista y botón Cast siguen la paleta (antes fijos).
        if (::listView.isInitialized) listView.divider =
            android.graphics.drawable.ColorDrawable(Diseno.conAlfa(p.soft, 0x33))
        // Botones de icono/transporte: sin fondo chip, solo glifo.
        val sinChip = setOf(R.id.btnPlay, R.id.btnPlayGrande, R.id.btnSiguiente,
            R.id.btnAnteriorGrande, R.id.btnSiguienteGrande, R.id.btnAleatorioGrande,
            R.id.btnRepetirGrande, R.id.btnTresPuntosGrande,
            R.id.navInicio, R.id.navBiblioteca, R.id.navBuscar, R.id.navAjustes)
        val suaves = setOf(R.id.resumen, R.id.ahoraArtista, R.id.ahoraDatos,
            R.id.grandeArtista, R.id.grandeDatos, R.id.grandeTiempoActual,
            R.id.grandeTiempoTotal, R.id.eqEstado, R.id.eqReverbEtiqueta,
            R.id.eqVolumenEtiqueta, R.id.eqVelocidadEtiqueta, R.id.eqTonoEtiqueta, R.id.ajCreditos)
        fun walk(v: View) {
            when (v) {
                is Button -> if (v.id != View.NO_ID) {
                    v.stateListAnimator = null
                    if (v.id !in sinChip) {
                        // Mismo chip en toda la app: tinte de acento visible
                        // sobre fondo y sobre tarjeta (antes superficie sobre
                        // superficie = invisible en Inicio/EQ).
                        v.backgroundTintList = null
                        v.background = Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
                        v.setTextColor(p.text)
                    }
                }
                is EditText -> {
                    v.setTextColor(p.text); v.setHintTextColor(p.soft)
                    if (v.id == R.id.buscar) {
                        v.backgroundTintList = null
                        v.background = Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
                    }
                }
                is TextView -> if (v.tag != "fullscreen" && v.id != R.id.letrasOverlay && v.id != R.id.indicadorVideo) {
                    v.setTextColor(if (v.id in suaves) p.soft else p.text)
                }
                is SeekBar -> {
                    val c = if (v.id == R.id.grandeProgreso) playerAccent() else p.accent
                    v.progressTintList = ColorStateList.valueOf(c)
                    v.thumbTintList = ColorStateList.valueOf(c)
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        btnPlay.backgroundTintList = ColorStateList.valueOf(playerAccent())
        btnPlay.setTextColor(onAccent(playerAccent()))
        if (::btnPlayGrande.isInitialized) {
            btnPlayGrande.backgroundTintList = ColorStateList.valueOf(playerAccent())
            btnPlayGrande.setTextColor(onAccent(playerAccent()))
        }
        applyIconPackToNav()
        updateTabUi()
    }

    /** Pestaña activa resaltada, idea de navegación tipo Musicolet sin copiar código. */
    private fun updateTabUi() {
        if (!::root.isInitialized) return
        val p = palette()
        val tabs = listOf(R.id.navInicio to Tab.INICIO, R.id.navBiblioteca to Tab.CATEGORIAS,
            R.id.navBuscar to Tab.BUSCAR, R.id.navAjustes to Tab.AJUSTES)
        for ((id, t) in tabs) {
            val b = findViewById<Button>(id) ?: continue
            val active = when (t) {
                Tab.CATEGORIAS -> tab in listOf(Tab.BIBLIOTECA, Tab.CATEGORIAS, Tab.LISTAS, Tab.RADIO, Tab.VIDEOS)
                else -> t == tab
            }
            // Píldora suave en la pestaña activa (no un botón relleno) y un pequeño rebote.
            b.stateListAnimator = null
            b.backgroundTintList = null
            b.background = GradientDrawable().apply {
                cornerRadius = dp(Diseno.RADIO_CHIP).toFloat()
                setColor(if (active) Diseno.conAlfa(p.accent, 0x38) else Color.TRANSPARENT)
            }
            b.isSelected = active
            b.contentDescription = when (t) {
                Tab.INICIO -> "Inicio"; Tab.CATEGORIAS -> "Biblioteca"
                Tab.BUSCAR -> "Buscar"; else -> "Ajustes"
            } + if (active) ", seleccionado" else ""
            if (Build.VERSION.SDK_INT >= 30) {
                b.stateDescription = if (active) "Seleccionado" else null
            }
            b.setTextColor(if (active) p.accent else p.soft)
            b.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            b.alpha = 1f
            b.animate().cancel()
            b.animate().scaleX(if (active) 1.06f else 1f).scaleY(if (active) 1.06f else 1f)
                .setDuration(160).start()
        }
    }

    /** La barra de navegación Android (3 botones/gestos) no debe tapar el reproductor. */
    private fun applyWindowInsets() {
        val base = dp(Diseno.ESPACIO_L)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout())
            // Teclado abierto (Buscar): su alto manda sobre la barra de
            // navegación, si no tapa la lista y el mini reproductor.
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (pantallaCompleta) v.setPadding(0, 0, 0, 0)
            else v.setPadding(base + bars.left, base + bars.top,
                base + bars.right, base + maxOf(bars.bottom, ime))
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    /** Deslizar izquierda/derecha cambia de pestaña: Inicio ↔ Música ↔ Categorías ↔ Listas ↔ Radio. */
    private fun setupSwipeTabs() {
        var downX = 0f; var downY = 0f
        val listener = View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - downX; val dy = event.y - downY
                    val threshold = 90 * resources.displayMetrics.density
                    if (kotlin.math.abs(dx) > threshold && kotlin.math.abs(dy) < threshold * 0.7f) {
                        swipeTab(if (dx < 0) 1 else -1)
                        return@OnTouchListener true // consumir: que no se pulse también la fila
                    }
                }
            }
            false // no consumir: la lista sigue haciendo scroll y clics
        }
        listView.setOnTouchListener(listener)
        panelInicio.setOnTouchListener(listener)
    }

    /**
     * Swipe en toda la zona segura del mini reproductor (portada, título y
     * datos; los botones y el progreso conservan su toque porque son hijos
     * que consumen el suyo): izquierda = siguiente, derecha = anterior,
     * arriba = abrir el reproductor grande. La zona ya queda por encima de
     * la barra de navegación gracias a los insets de la raíz, con gestos o
     * con 3 botones, así el gesto no pelea con el del sistema.
     */
    private fun setupMiniSwipe() {
        var downX = 0f; var downY = 0f
        panelReproductor.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; false }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - downX; val dy = event.y - downY
                    val densidad = resources.displayMetrics.density
                    val umbralX = 56 * densidad; val umbralY = 48 * densidad
                    when {
                        kotlin.math.abs(dx) > umbralX && kotlin.math.abs(dy) < umbralX * 0.7f -> {
                            miniSwipeAt = System.currentTimeMillis()
                            if (dx < 0) PlayerController.next() else PlayerController.previous()
                            true
                        }
                        dy < -umbralY && kotlin.math.abs(dx) < umbralY -> {
                            miniSwipeAt = System.currentTimeMillis()
                            openFullPlayer()
                            true
                        }
                        else -> false // toque normal: el clic abre el grande
                    }
                }
                else -> false
            }
        }
    }

    private fun swipeTab(direction: Int) {
        if (direction < 0 && (openPlaylist != null || categoryValue != null || category != null)) {
            goBack(); return
        }
        val order = listOf(Tab.INICIO, Tab.CATEGORIAS, Tab.BUSCAR, Tab.AJUSTES)
        val current = order.indexOf(tab)
        if (current < 0) return
        val next = (current + direction).coerceIn(0, order.lastIndex)
        if (order[next] != tab) go(order[next])
    }

    /** Menú principal estilo reproductores clásicos: todo en un toque. */
    // ---------- menú principal por grupos (minimalista) ----------
    private class MenuEntry(val icon: String, val title: String, val sub: String? = null, val action: () -> Unit)

    private fun gruposMenu(): List<Triple<String, String, List<MenuEntry>>> = listOf(
        Triple("📚", "Biblioteca", listOf(
            MenuEntry("🏠", "Inicio") { go(Tab.INICIO) },
            MenuEntry("🎵", "Música", "Todas tus canciones") { go(Tab.BIBLIOTECA) },
            MenuEntry("🗂", "Categorías") { go(Tab.CATEGORIAS) },
            MenuEntry("⭐", "Listas", "Favoritos y tus listas") { go(Tab.LISTAS) },
            MenuEntry("🎬", "Videos") { go(Tab.VIDEOS) },
            MenuEntry("📺", "IPTV", "Tus listas M3U · sin fuentes incluidas") { go(Tab.IPTV) },
            MenuEntry("⏭", "Cola siguiente", "${PlayerController.queue.size} canciones") { go(Tab.COLA) },
            MenuEntry("🎸", "Géneros") { goCategory(Category.GENEROS) },
            MenuEntry("🎤", "Artistas") { goCategory(Category.ARTISTAS) },
            MenuEntry("💿", "Álbumes") { goCategory(Category.ALBUMES) },
            MenuEntry("📁", "Carpetas") { goCategory(Category.CARPETAS) },
            MenuEntry("🆕", "Recién agregadas") { goCategory(Category.NUEVAS) },
            MenuEntry("🔤", "Saltar a letra A–Z") { showLetterJump() })),
        Triple("🎲", "Descubrir", listOf(
            MenuEntry("🔥", "Más reproducidas") { goCategory(Category.MAS) },
            MenuEntry("🎲", "Mezclas automáticas", "Diaria, descubrir, favoritas, género, álbum") { showSmartMixes() },
            MenuEntry("🧠", "Listas inteligentes", "Largas, cortas, nunca escuchadas…") { showSmartLists() },
            MenuEntry("⭐", "Calificaciones y etiquetas") { showRatingsTags() },
            MenuEntry("🎁", "Tu resumen", "Para compartir") { showResumen() },
            MenuEntry("📊", "Estadísticas de escucha") { showStats() })),
        Triple("🎚", "Sonido y reproducción", listOf(
            MenuEntry("🎚", "Ecualizador y efectos") { showEqualizer() },
            MenuEntry("🎵", "EQ por canción", "Preset o curva propia por canción") { showSongEqList() },
            MenuEntry("📻", "Scrobble Last.fm", "Opcional, con tu cuenta") { showLastFm() },
            MenuEntry("▶", "Reproducción", "Crossfade, velocidad, fundidos") { showPlaybackSettings() },
            MenuEntry("🌙", "Temporizador de sueño") { showSleepTimer() },
            MenuEntry("🔁", "Repetir un tramo (A–B)") { showAB() },
            MenuEntry("🎤", "Letra de la canción actual") { PlayerController.current?.let { showLyrics(it) } ?: toast("Elige una canción primero") },
            MenuEntry("🚗", "Modo coche", "Botones grandes") { showCarMode() })),
        Triple("📻", "Radio, nubes y más", listOf(
            MenuEntry("📻", "Radio") { go(Tab.RADIO) },
            MenuEntry("📻", "Canción de la radio", "Metadatos ICY") { showRadioSong() },
            MenuEntry("📥", "Importar M3U", "Agrega estaciones") { importM3u.launch(arrayOf("*/*")) },
            MenuEntry("☁", "Nubes", "Drive, Dropbox, OneDrive…") { showClouds() },
            MenuEntry("🖥", "Servidores de música", "Subsonic, Jellyfin o Plex tuyos") { showMediaServers() },
            MenuEntry("📁", "Carpeta offline", "Descarga nube/servidor a tu carpeta") { showOfflineFolder() },
            *(if (com.zakponeck.tumusicflow.cast.CastManager.disponible)
                arrayOf(MenuEntry("📺", "Enviar a Chromecast") { showCast() }) else emptyArray()),
            MenuEntry("📺", "Enviar por DLNA", "Televisor o receptor en tu Wi-Fi") { showDlna() },
            MenuEntry("🎙", "Podcast y audiolibros") { showPodcasts() })),
        Triple("🧰", "Herramientas", listOf(
            MenuEntry("➕", "Nueva lista") { askNewPlaylist() },
            MenuEntry("📥", "Importar listas", "M3U, PLS, XSPF, iTunes, Rekordbox o Musicolet") { importPlaylists.launch(arrayOf("*/*")) },
            MenuEntry("⏰", "Alarma musical") { showAlarm() },
            MenuEntry("✨", "Paquete Pro", "Cola arrastrar, salud biblioteca, ZIP, audio") { showPaquetePro() },
            MenuEntry("🚀", "Paquete Total", "DJ energía, SMB, QR/Sender, capítulos, respaldo SD") { showPaqueteTotal() },
            MenuEntry("🆕", "Paquete Nuevo v1.42", "Transiciones DJ, capítulos, inventario offline, coche noche") { showPaqueteNuevo() },
            MenuEntry("🆕", "Paquete v1.44", "Reconocer, LRCLIB opcional, cloud, DJ voz, Auto") { showPaquete144() },
            MenuEntry("🧹", "Duplicados") { showDuplicates() },
            MenuEntry("🎤", "Editor karaoke", "Sincroniza tu .lrc línea y palabra") { showKaraokeEditor() },
            MenuEntry("⌚", "Wear OS y gestos", "Reloj, audífonos y pantalla apagada") { showWearGestures() },
            MenuEntry("🎧", "USB DAC bit-perfect", "Android 14+, mejor esfuerzo") { showUsbDac() },
            MenuEntry("ℹ", "Datos de la canción actual") { PlayerController.current?.let { showTrackData(it) } ?: toast("Elige una canción primero") })),
        Triple("⚙", "Ajustes y apariencia", listOf(
            MenuEntry("⚙", "Personalización", "Tema, inicio, caché") { showSettings() },
            MenuEntry("🎨", "Personalizar reproductor") { showPlayerCustomize() },
            MenuEntry("👁", "Vista previa de apariencia") { showAppearancePreview() },
            MenuEntry("🔍", "Buscar ajustes") { showSettingsSearch() },
            MenuEntry("✨", "Novedades", "Arreglos y pulido de cada versión") { showV113Menu() }))
    )

    private fun showMainMenu() {
        when (prefs.getString("menu_principal", "cuadricula")) {
            "lista" -> { showMainMenuLista(); return }
            "grupos" -> { showMainMenuGrupos(); return }
        }
        val sh = sheet().title("Menú", "Todo a la vista: toca una tarjeta")
        val cur = PlayerController.current
        if (cur != null) sh.item(if (PlayerController.isPlaying) "⏸" else "▶", cur.title.take(40), "Toca para ${if (PlayerController.isPlaying) "pausar" else "seguir"}") { PlayerController.toggle() }
        sh.grid(listOf(
            Triple("🏠", "Inicio") { go(Tab.INICIO) }, Triple("🎵", "Música") { go(Tab.BIBLIOTECA) },
            Triple("📺", "IPTV por URL") { showIptvUrlDialog() }, Triple("📻", "Radio") { go(Tab.RADIO) },
            Triple("🎬", "Videos") { go(Tab.VIDEOS) }, Triple("⭐", "Listas") { go(Tab.LISTAS) },
            Triple("🎚", "Ecualizador") { showEqualizer() }, Triple("⚙", "Ajustes") { go(Tab.AJUSTES) }
        ))
        gruposMenu().forEach { (_, nombre, entradas) ->
            sh.section(nombre)
            sh.grid(entradas.map { Triple(it.icon, it.title, it.action) })
        }
        sh.item("☰", "Ver todo en una lista", "Si prefieres filas en vez de tarjetas") { showMainMenuLista() }
        sh.show()
    }

    private fun showMainMenuGrupos() {
        val sh = sheet().title("Tu Music Flow", "${library.size} canciones · ${videos.size} videos · ${radio.size} radios")
        val cur = PlayerController.current
        if (cur != null) sh.item(if (PlayerController.isPlaying) "⏸" else "▶", cur.title.take(40), "Toca para ${if (PlayerController.isPlaying) "pausar" else "seguir"}") { PlayerController.toggle() }
        gruposMenu().forEach { (icon, nombre, entradas) ->
            sh.item(icon, nombre, "${entradas.size} opciones", trailing = "›") { showMenuGrupo(nombre, entradas) }
        }
        sh.item("☰", "Ver todo en una lista", null) { showMainMenuLista() }
        sh.show()
    }

    private fun showMenuGrupo(nombre: String, entradas: List<MenuEntry>) {
        val sh = sheet().title(nombre)
        sh.item("‹", "Menú", null) { showMainMenu() }
        entradas.forEach { e -> sh.item(e.icon, e.title, e.sub) { e.action() } }
        sh.show()
    }

    private fun showMainMenuLista() {
        sheet().title("Tu Music Flow", "${library.size} canciones · ${videos.size} videos · ${radio.size} radios")
            .section("Navegar")
            .item("🏠", "Inicio") { go(Tab.INICIO) }
            .item("🎵", "Música", "Todas tus canciones") { go(Tab.BIBLIOTECA) }
            .item("🗂", "Categorías") { go(Tab.CATEGORIAS) }
            .item("⭐", "Listas", "Favoritos y tus listas") { go(Tab.LISTAS) }
            .item("📻", "Radio") { go(Tab.RADIO) }
            .item("🎬", "Videos") { go(Tab.VIDEOS) }
            .item("📺", "IPTV", "Importa tu lista M3U y mira tus canales") { go(Tab.IPTV) }
            .item("☁", "Nubes", "Drive, Dropbox, OneDrive, Box, pCloud, WebDAV") { showClouds() }
            .item("🖥", "Servidores de música", "Subsonic/Navidrome, Jellyfin, Plex") { showMediaServers() }
            .item("📁", "Carpeta offline", "Tu carpeta para descargas sin internet") { showOfflineFolder() }
            .item("⏭", "Cola siguiente", "${PlayerController.queue.size} canciones") { go(Tab.COLA) }
            .section("Explorar")
            .item("🎸", "Géneros") { goCategory(Category.GENEROS) }
            .item("🎤", "Artistas") { goCategory(Category.ARTISTAS) }
            .item("💿", "Álbumes") { goCategory(Category.ALBUMES) }
            .item("📁", "Carpetas") { goCategory(Category.CARPETAS) }
            .item("🔥", "Más reproducidas") { goCategory(Category.MAS) }
            .item("🎲", "Mezclas automáticas", "Diaria, descubrir, favoritas, género, álbum") { showSmartMixes() }
            .item("🆕", "Recién agregadas") { goCategory(Category.NUEVAS) }
            .item("🔤", "Saltar a letra A–Z", "Biblioteca rápida") { showLetterJump() }
            .item("📻", "Canción de la radio", "Metadatos ICY: copiar o buscar") { showRadioSong() }
            .section("Herramientas")
            .item("➕", "Nueva lista") { askNewPlaylist() }
            .item("📥", "Importar M3U", "Agrega estaciones de radio") { importM3u.launch(arrayOf("*/*")) }
            .item("🎚", "Ecualizador y efectos") { showEqualizer() }
            .item("▶", "Reproducción", "Crossfade, velocidad, fundidos") { showPlaybackSettings() }
            .item("🌙", "Temporizador de sueño") { showSleepTimer() }
            .item("🎤", "Letra de la canción actual", "Solo .lrc offline, manual") {
                PlayerController.current?.let { showLyrics(it) } ?: toast("Elige una canción primero")
            }
            .item("🧠", "Listas inteligentes", "Más escuchadas, nunca escuchadas, largas, cortas…") { showSmartLists() }
            .item("⭐", "Calificaciones y etiquetas", "Tus estrellas y etiquetas propias (Gym, Coche…)") { showRatingsTags() }
            .item("⏰", "Alarma musical", "Despierta con tu música") { showAlarm() }
            .item("🎁", "Tu resumen", "Tus canciones y artistas top, para compartir") { showResumen() }
            .item("🖼", "Compartir lo que suena", "Tarjeta con carátula para redes") { compartirTarjetaActual() }
            .item("📊", "Estadísticas de escucha") { showStats() }
            .item("🎙", "Podcast y audiolibros", "Marcadores y velocidad") { showPodcasts() }
            .item("🚗", "Modo coche", "Botones grandes") { showCarMode() }
            .apply { if (com.zakponeck.tumusicflow.cast.CastManager.disponible)
                item("📺", "Enviar a Chromecast", "Música, video o radio") { showCast() } }
            .item("📺", "Enviar por DLNA", "Televisor o receptor en tu Wi-Fi") { showDlna() }
            .item("📥", "Importar listas", "M3U, PLS, XSPF, iTunes, Rekordbox o Musicolet") { importPlaylists.launch(arrayOf("*/*")) }
            .item("🎨", "Personalizar reproductor", "Visualizador, fondo, botones, animaciones") { showPlayerCustomize() }
            .item("🔁", "Repetir un tramo (A–B)", "Para practicar o aprender una parte") { showAB() }
            .item("✨", "Paquete Pro", "Cola arrastrar, salud biblioteca, ZIP, audio") { showPaquetePro() }
            .item("🚀", "Paquete Total", "DJ energía, SMB, QR/Sender, capítulos, respaldo SD") { showPaqueteTotal() }
            .item("🆕", "Paquete Nuevo v1.42", "Transiciones DJ, capítulos, inventario offline, coche noche") { showPaqueteNuevo() }
            .item("🆕", "Paquete v1.44", "Reconocer, LRCLIB opcional, cloud, DJ voz, Auto") { showPaquete144() }
            .item("🧹", "Duplicados", "Canciones repetidas en tu biblioteca") { showDuplicates() }
            .item("🎤", "Editor karaoke", "Sincroniza .lrc local, sin internet") { showKaraokeEditor() }
            .item("⌚", "Wear OS y gestos", "Reloj y pantalla apagada") { showWearGestures() }
            .item("🎧", "USB DAC bit-perfect", "Android 14+, según teléfono/DAC") { showUsbDac() }
            .item("ℹ", "Datos de la canción actual") {
                PlayerController.current?.let { showTrackData(it) } ?: toast("Elige una canción primero")
            }
            .section("App")
            .item("✨", "Novedades", "Arreglos y pulido de cada versión") { showV113Menu() }
            .item("🔍", "Buscar ajustes", "Escribe tema, letras, iconos, copia…") { showSettingsSearch() }
            .item("👁", "Vista previa de apariencia", "Inicio, biblioteca, álbum, artista…") { showAppearancePreview() }
            .item("⚙", "Personalización", "Tema, inicio, caché") { showSettings() }
            .show()
    }

    /** Hoja inferior propia con los colores del tema actual. */
    private fun sheet(): SheetMenu {
        val p = palette()
        return SheetMenu(this, p.surface, p.text, p.soft, p.accent, prefs.getInt("estilo_menu", 0),
            iconPack = prefs.getString("icon_pack", "clasico") ?: "clasico",
            iconShape = prefs.getString("icon_shape", "circulo") ?: "circulo",
            iconSizeDp = prefs.getInt("icon_size", 40),
            labelMode = prefs.getString("label_mode", "ambos") ?: "ambos",
            textScale = prefs.getFloat("text_scale", 1f),
            fontName = prefs.getString("font_name", "normal") ?: "normal",
            boldTitles = prefs.getBoolean("bold_titles", false))
    }

    /** Hoja con una lista de opciones; marca la elegida con ✓. */
    private fun showChoiceSheet(
        title: String, subtitle: String?, labels: List<String>, selected: Int, onPick: (Int) -> Unit
    ) {
        val sh = sheet().title(title, subtitle)
        labels.forEachIndexed { i, label ->
            sh.item(if (i == selected) "✓" else "○", label, selected = i == selected, trailing = if (i == selected) "✓" else null) { onPick(i) }
        }
        sh.show()
    }

    /**
     * Diálogo propio Tu Music Flow: redondeado y con la paleta del tema
     * actual (antes siempre azul oscuro aunque el tema fuera Claro/AMOLED/
     * Dorado/personalizado, mientras las hojas sí seguían el tema).
     */
    private inner class DlgBuilder(act: MainActivity) :
        AlertDialog.Builder(act, R.style.Theme_TuMusicFlow_Dialog) {
        /** Una sola acción por diálogo y encadenada al cierre, igual que las
         *  hojas: antes el botón abría la siguiente hoja/diálogo mientras
         *  este aún se estaba cerrando. */
        private var accionDisparada = false
        private var cierreNotificado = false
        private var extraDismiss: android.content.DialogInterface.OnDismissListener? = null

        /** No pisa el listener de la compuerta: se guarda y se llama junto a él. */
        override fun setOnDismissListener(
            listener: android.content.DialogInterface.OnDismissListener?
        ): DlgBuilder { extraDismiss = listener; return this }

        // La cadena conserva el tipo propio: si setTitle/setMessage/setView
        // devolvieran AlertDialog.Builder, el .show() final sería el del
        // sistema y se perdería la compuerta sin que se notara al compilar.
        override fun setTitle(title: CharSequence?): DlgBuilder {
            super.setTitle(title); return this
        }
        override fun setMessage(message: CharSequence?): DlgBuilder {
            super.setMessage(message); return this
        }
        override fun setView(view: View?): DlgBuilder {
            super.setView(view); return this
        }

        private fun envolver(
            listener: android.content.DialogInterface.OnClickListener?
        ): android.content.DialogInterface.OnClickListener =
            android.content.DialogInterface.OnClickListener { d, which ->
                if (accionDisparada) return@OnClickListener
                accionDisparada = true
                if (!cierreNotificado) {
                    cierreNotificado = true
                    CompuertaHojas.gate.empiezaCierre {
                        if (!isFinishing && !isDestroyed) listener?.onClick(d, which)
                    }
                    mainHandler.postDelayed({
                        CompuertaHojas.gate.alTerminarCierre().forEach { it() }
                    }, CompuertaHojas.CIERRE_DIALOGO_MS)
                }
            }

        override fun setPositiveButton(
            text: CharSequence?, listener: android.content.DialogInterface.OnClickListener?
        ): DlgBuilder { super.setPositiveButton(text, envolver(listener)); return this }

        override fun setNegativeButton(
            text: CharSequence?, listener: android.content.DialogInterface.OnClickListener?
        ): DlgBuilder { super.setNegativeButton(text, envolver(listener)); return this }

        override fun setNeutralButton(
            text: CharSequence?, listener: android.content.DialogInterface.OnClickListener?
        ): DlgBuilder { super.setNeutralButton(text, envolver(listener)); return this }

        override fun setItems(
            items: Array<out CharSequence>?,
            listener: android.content.DialogInterface.OnClickListener?
        ): DlgBuilder { super.setItems(items, envolver(listener)); return this }

        override fun setSingleChoiceItems(
            items: Array<out CharSequence>?, checkedItem: Int,
            listener: android.content.DialogInterface.OnClickListener?
        ): DlgBuilder { super.setSingleChoiceItems(items, checkedItem, envolver(listener)); return this }

        override fun create(): AlertDialog {
            val d = super.create()
            d.setOnShowListener { repintar(d) }
            d.setOnDismissListener {
                // Cierre por fuera/Atrás sin botón: también pasa por la
                // compuerta para no abrir lo siguiente durante la salida.
                if (!cierreNotificado) {
                    cierreNotificado = true
                    CompuertaHojas.gate.empiezaCierre()
                    mainHandler.postDelayed({
                        CompuertaHojas.gate.alTerminarCierre().forEach { it() }
                    }, CompuertaHojas.CIERRE_DIALOGO_MS)
                }
                extraDismiss?.onDismiss(it)
            }
            return d
        }
        override fun show(): AlertDialog {
            val d = create()
            mostrar(d)
            return d
        }
        /**
         * Muestra un diálogo ya creado con [create] por la misma compuerta
         * que [show]. Antes esos dos sitios llamaban dialog.show() directo:
         * abrían encima de una hoja aún cerrándose, y el de letras además
         * pisaba el OnShowListener de repintado temático (botones sin
         * 48 dp ni paleta del tema). [alMostrar] se suma al repintado,
         * no lo reemplaza.
         */
        fun mostrar(d: AlertDialog, alMostrar: (() -> Unit)? = null) {
            d.setOnShowListener { repintar(d); alMostrar?.invoke() }
            if (CompuertaHojas.gate.pedir {
                    if (!isFinishing && !isDestroyed) d.show()
                }) {
                if (!isFinishing && !isDestroyed) d.show()
            }
        }
        private fun repintar(d: AlertDialog) {
            val p = palette()
            d.window?.setBackgroundDrawable(GradientDrawable().apply {
                cornerRadius = dp(Diseno.RADIO_HOJA).toFloat()
                setColor(p.surface)
                setStroke(dp(1), Diseno.conAlfa(p.soft, 0x40))
            })
            listOf(android.content.DialogInterface.BUTTON_POSITIVE,
                android.content.DialogInterface.BUTTON_NEGATIVE,
                android.content.DialogInterface.BUTTON_NEUTRAL).forEach { cual ->
                d.getButton(cual)?.apply {
                    setTextColor(p.accent)
                    minHeight = dp(48); setPadding(dp(16), dp(8), dp(16), dp(8))
                    typeface = appTypeface(true)
                    backgroundTintList = null
                    background = Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
                }
            }
            fun walk(v: View) {
                when (v) {
                    is EditText -> { v.setTextColor(p.text); v.setHintTextColor(p.soft); v.minHeight = dp(52) }
                    is Button -> {
                        v.minHeight = dp(48); v.minWidth = dp(48)
                        if (!v.isSingleLine && v.maxLines < 2) {
                            v.maxLines = 2; v.ellipsize = android.text.TextUtils.TruncateAt.END
                        }
                    }
                    is SeekBar -> v.minHeight = dp(48)
                    is android.widget.CompoundButton -> v.minHeight = dp(48)
                    is TextView -> {
                        v.setTextColor(p.text); v.setLineSpacing(0f, 1.18f)
                        if (v.isClickable && v.minHeight < dp(48)) v.minHeight = dp(48)
                    }
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            d.window?.decorView?.let { walk(it) }
        }
    }

    private fun dlg(): DlgBuilder = DlgBuilder(this)

    /** Ejecuta [accion] cuando termine el cierre en curso de hoja/diálogo;
     *  si nada se está cerrando, corre de inmediato. Llamar DESPUÉS de
     *  dismiss() para que el cierre ya esté notificado a la compuerta. */
    private fun trasCerrar(accion: () -> Unit) {
        if (CompuertaHojas.gate.pedir(accion)) accion()
    }

    /**
     * Android 13+: sin POST_NOTIFICATIONS la notificación del reproductor no
     * aparece aunque el servicio corra. Se pide al reproducir; si ya se negó
     * para siempre, se ofrece abrir Ajustes de la app.
     */
    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) return
        val askedBefore = prefs.getBoolean("notif_permiso_pedido", false)
        if (!askedBefore || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            prefs.edit().putBoolean("notif_permiso_pedido", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 78)
        } else if (!prefs.getBoolean("notif_aviso_mostrado", false)) {
            prefs.edit().putBoolean("notif_aviso_mostrado", true).apply()
            dlg().setTitle("🔔 Notificación del reproductor")
                .setMessage("Android tiene bloqueadas las notificaciones de Tu Music Flow, por eso no aparece el reproductor en la barra ni en pantalla de bloqueo.\n\nActívalas en Ajustes → Apps → Tu Music Flow → Notificaciones.")
                .setPositiveButton("Abrir ajustes") { _, _ ->
                    runCatching {
                        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                    }.onFailure {
                        runCatching {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:$packageName")))
                        }
                    }
                }
                .setNegativeButton("Ahora no", null).show()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun buildHomeCards() {
        val box = findViewById<android.widget.LinearLayout>(R.id.tarjetasInicio) ?: return
        // No reconstruir tarjetas (ni recargar portadas) en cada paso entre menús:
        // eso saturaba memoria/hilo principal en el realme C75.
        val signature = listOf(
            prefs.getString("tema", "oscuro"), palette().let { "${it.bg}/${it.surface}/${it.accent}" },
            prefs.getBoolean("inicio_continuar", true),
            prefs.getBoolean("inicio_albumes", true), prefs.getBoolean("inicio_recientes", true),
            prefs.getBoolean("inicio_mas", true), prefs.getBoolean("inicio_mezclas", true),
            prefs.getInt("inicio_estilo", 0),
            java.time.LocalDate.now().toEpochDay(), library.size,
            PlayerController.current?.uri, store.recents().take(6).joinToString("|") { it.uri },
            store.playCounts().hashCode(),
            library.take(40).joinToString("|") { it.album }
        ).joinToString("#")
        if (signature == homeCardsSignature && box.childCount > 0) return
        homeCardsSignature = signature
        box.removeAllViews()
        val p = palette()
        val estiloInicio = prefs.getInt("inicio_estilo", 0).coerceIn(0, 3)
        fun card(title: String, sub: String, track: Track?, onClick: () -> Unit) {
            val (ancho, alto, imgAlto, pad, tituloSp) = when (estiloInicio) {
                1 -> listOf(88, 136, 64, 4, 11)      // Compacto
                2 -> listOf(140, 208, 128, 8, 13)    // Tarjetas grandes
                3 -> listOf(104, 140, 76, 2, 12)     // Minimalista
                else -> listOf(112, 172, 92, 6, 12)   // Hoja clásica
            }
            val col = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                layoutParams = android.widget.LinearLayout.LayoutParams(dp(ancho), dp(alto)).apply { marginEnd = dp(if (estiloInicio == 3) 4 else 8) }
                background = Diseno.fondoTarjeta(
                    if (estiloInicio == 3) p.bg else p.surface,
                    dp(Diseno.RADIO_TARJETA).toFloat())
                foreground = android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(Diseno.conAlfa(p.accent, 0x40)), null,
                    Diseno.fondoTarjeta(Color.WHITE, dp(Diseno.RADIO_TARJETA).toFloat()))
                setPadding(dp(pad), dp(pad), dp(pad), dp(pad)); isClickable = true; isFocusable = true
                setOnClickListener { onClick() }
            }
            val img = ImageView(this).apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(dp(ancho - pad * 2), dp(imgAlto))
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height,
                            dp(Diseno.RADIO_PORTADA).toFloat())
                    }
                }
                clipToOutline = true
            }
            ArtworkLoader.load(this, track, img, 288)
            col.addView(img)
            col.addView(TextView(this).apply { text = title; setTextColor(p.text); textSize = tituloSp.toFloat(); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.08f) })
            if (estiloInicio != 3) col.addView(TextView(this).apply { text = sub; setTextColor(p.soft); textSize = 11f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.08f) })
            box.addView(col)
        }
        if (prefs.getBoolean("inicio_continuar", true)) {
            val cont = PlayerController.current ?: store.recents().firstOrNull()
            if (cont != null) card("▶ Continuar", cont.title, cont) {
                if (PlayerController.current?.uri == cont.uri) openFullPlayer()
                else playAndOpen( listOf(cont), 0)
            }
        }
        if (prefs.getBoolean("inicio_albumes", true)) {
            library.distinctBy { it.album.lowercase() }.filter { it.album.isNotBlank() }.take(6).forEach { t ->
                card(t.album, t.artist.ifBlank { "Álbum" }, t) { goCategory(Category.ALBUMES); categoryValue = t.album; refresh() }
            }
        }
        if (prefs.getBoolean("inicio_recientes", true)) {
            val recientes = store.recents()
            recientes.take(6).forEach { t -> card(t.title, "🕘 Reciente", t) { playAndOpen(recientes, recientes.indexOf(t).coerceAtLeast(0)) } }
        }
        if (prefs.getBoolean("inicio_mas", true)) {
            val mas = mostPlayed()
            mas.take(6).forEach { t -> card(t.title, "🔥 Más reproducida", t) { playAndOpen(mas, mas.indexOf(t).coerceAtLeast(0)) } }
        }
        if (prefs.getBoolean("inicio_mezclas", true) && library.isNotEmpty()) {
            card("🎲 Mezcla diaria", "50 canciones · hoy", smartMix("diaria").firstOrNull()) { playSmartMix("diaria", "Mezcla diaria") }
            card("🔎 Descubrir", "Poco reproducidas", smartMix("descubrir").firstOrNull()) { playSmartMix("descubrir", "Descubrir") }
            card("⭐ Favoritas", "Mezcla para ti", smartMix("favoritas").firstOrNull()) { playSmartMix("favoritas", "Favoritas y recientes") }
            val seed = PlayerController.current?.takeIf { !it.isRadio && !it.isVideo }
                ?: store.recents().firstOrNull() ?: library.firstOrNull()
            if (seed != null) card("📻 Radio local", "Como ${seed.title}", seed) { playRelated(seed) }
            card("🆕 Recién agregadas", "Lo último en tu teléfono",
                library.maxByOrNull { it.id.filter { c -> c.isDigit() }.toLongOrNull() ?: 0L }) {
                goCategory(Category.NUEVAS)
            }
        }
        if (box.childCount == 0) card("🎵 Tu biblioteca", "${library.size} canciones", library.firstOrNull()) { go(Tab.BIBLIOTECA) }
    }
    private fun showHomeCustomize() {
        val keys = listOf(
            "inicio_continuar" to ("▶" to "Continuar escuchando"),
            "inicio_albumes" to ("💿" to "Álbumes recientes"),
            "inicio_recientes" to ("🕘" to "Recientes"),
            "inicio_mas" to ("🔥" to "Más reproducidas"),
            "inicio_mezclas" to ("🎲" to "Mezclas automáticas")
        )
        val estilosInicio = listOf("Hoja clásica", "Compacto", "Tarjetas grandes", "Minimalista")
        val sh = sheet().title("🎨 Estilos de inicio", "Usa los estilos ya hechos de los menús; se aplica al instante")
        sh.item("🎨", "Estilo de inicio y menús", estilosInicio[prefs.getInt("inicio_estilo", 0).coerceIn(0, 3)]) {
            showChoiceSheet("Estilo de inicio", "Hoja clásica · Compacto · Tarjetas grandes · Minimalista",
                estilosInicio, prefs.getInt("inicio_estilo", 0).coerceIn(0, 3)) { i ->
                prefs.edit().putInt("inicio_estilo", i).putInt("estilo_menu", i).apply()
                homeCardsSignature = null; refresh(); toast("Estilo ${estilosInicio[i]} aplicado 🎨")
            }
        }
        sh.item("☰", "Menú principal", "Cuadrícula, grupos o lista", trailing = when (prefs.getString("menu_principal", "cuadricula")) { "lista" -> "Lista"; "grupos" -> "Grupos"; else -> "Cuadrícula" }) {
            val ids = listOf("cuadricula", "grupos", "lista")
            showChoiceSheet("Menú principal", "Elige cómo se ven todas las opciones", listOf("Cuadrícula directa", "Por grupos", "Lista completa"), ids.indexOf(prefs.getString("menu_principal", "cuadricula")).coerceAtLeast(0)) { i ->
                prefs.edit().putString("menu_principal", ids[i]).apply(); toast("Menú ${listOf("en cuadrícula", "por grupos", "en lista")[i]} aplicado")
            }
        }
        sh.item("🔗", "IPTV por URL", "Pega tu enlace M3U/M3U8 sin buscar archivo") { showIptvUrlDialog() }
        sh.section("Secciones del inicio")
        keys.forEach { (key, iconLabel) ->
            sh.toggle(iconLabel.first, iconLabel.second, null, checked = prefs.getBoolean(key, true)) { on ->
                prefs.edit().putBoolean(key, on).apply(); refresh()
            }
        }
        sh.show()
    }
    private fun recentSearches(): List<String> =
        prefs.getString("busquedas_recientes", "").orEmpty().split("\n").filter { it.isNotBlank() }
    private fun saveRecentSearch() {
        val q = searchBox.text?.toString()?.trim().orEmpty()
        if (q.length < 2) return
        val list = (listOf(q) + recentSearches().filter { !it.equals(q, true) }).take(8)
        prefs.edit().putString("busquedas_recientes", list.joinToString("\n")).apply()
    }
    private fun buildSearchChips() {
        val p = palette()
        val filtros = findViewById<android.widget.LinearLayout>(R.id.filtrosBuscar) ?: return
        val signature = searchFilter + "#" + prefs.getString("tema", "oscuro") + "#" +
            recentSearches().joinToString("|")
        if (signature == searchChipsSignature && filtros.childCount > 0) return
        searchChipsSignature = signature
        filtros.removeAllViews()
        listOf("Todo", "Pistas", "Álbumes", "Artistas", "Géneros", "Radios", "Videos").forEach { f ->
            filtros.addView(Button(this).apply {
                text = f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; minWidth = dp(48); setPadding(dp(12), dp(4), dp(12), dp(4)); textSize = 12f
                layoutParams = android.widget.LinearLayout.LayoutParams(-2, dp(48)).apply { marginEnd = dp(Diseno.ESPACIO_S) }
                backgroundTintList = null
                background = if (f == searchFilter) GradientDrawable().apply {
                    cornerRadius = dp(Diseno.RADIO_CHIP).toFloat(); setColor(p.accent)
                } else Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
                setTextColor(if (f == searchFilter) onAccent(p.accent) else p.text)
                setOnClickListener { searchFilter = f; refresh() }
            })
        }
        val rec = findViewById<android.widget.LinearLayout>(R.id.recientesBuscar) ?: return
        rec.removeAllViews()
        recentSearches().forEach { q ->
            rec.addView(Button(this).apply {
                text = "🕘 $q"; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; minWidth = dp(48); setPadding(dp(12), dp(4), dp(12), dp(4)); textSize = 12f
                layoutParams = android.widget.LinearLayout.LayoutParams(-2, dp(48)).apply { marginEnd = dp(Diseno.ESPACIO_S) }
                backgroundTintList = ColorStateList.valueOf(p.surface); setTextColor(p.soft)
                setOnClickListener { searchBox.setText(q); searchBox.setSelection(q.length); refresh() }
            })
        }
    }
    private fun searchRows(): List<Row> {
        val q = sinAcentos(searchBox.text?.toString()?.trim().orEmpty())
        if (q.isEmpty()) return store.recents().take(10).map { trackRow(it) }
        // Texto normalizado cacheado por biblioteca: buscar no re-normaliza todo.
        if (searchNormVersion != libraryVersion) {
            searchNormVersion = libraryVersion
            searchNormCache = library.associate { t ->
                t.uri to sinAcentos(listOf(t.title, t.artist, t.album, t.genre, t.composer, t.folder, t.formatLabel)
                    .joinToString(" "))
            }
        }
        fun match(t: Track) = com.zakponeck.tumusicflow.core.Busqueda.coincide(
            searchNormCache[t.uri]
                ?: sinAcentos(listOf(t.title, t.artist, t.album, t.genre, t.composer, t.folder, t.formatLabel)
                    .joinToString(" ")), q)
        return when (searchFilter) {
            "Pistas" -> library.filter(::match).map { trackRow(it) }
            "Álbumes" -> categorySummaries(Category.ALBUMES).filter { com.zakponeck.tumusicflow.core.Busqueda.coincide(sinAcentos(it.first), q) }
                .map { Row("💿 ${it.first}", "${it.second} canciones", it.third, key = "ALBUMES:${it.first}") }
            "Artistas" -> categorySummaries(Category.ARTISTAS).filter { com.zakponeck.tumusicflow.core.Busqueda.coincide(sinAcentos(it.first), q) }
                .map { Row("🎤 ${it.first}", "${it.second} canciones", it.third, key = "ARTISTAS:${it.first}") }
            "Géneros" -> categorySummaries(Category.GENEROS).filter { com.zakponeck.tumusicflow.core.Busqueda.coincide(sinAcentos(it.first), q) }
                .map { Row("🎸 ${it.first}", "${it.second} canciones", it.third, key = "GENEROS:${it.first}") }
            "Radios" -> radio.filter(::match).map { trackRow(it) }
            "Videos" -> videos.filter(::match).map { trackRow(it) }
            else -> (library.filter(::match) + radio.filter(::match) + videos.filter(::match)).map { trackRow(it) }
        }
    }
    private fun showStorage() {
        if (necesitaPin()) { pedirPin { showStorage() }; return }
        val musicMb = library.sumOf { it.sizeBytes } / 1048576.0
        val videoMb = videos.sumOf { it.sizeBytes } / 1048576.0
        var cacheBytes = 0L
        fun walk(f: java.io.File) { if (f.isDirectory) f.listFiles()?.forEach(::walk) else cacheBytes += f.length() }
        runCatching { cacheDir.listFiles()?.forEach(::walk) }
        dlg().setTitle("Almacenamiento")
            .setMessage("🎵 ${library.size} canciones · ${"%.1f".format(musicMb)} MB\n🎬 ${videos.size} videos · ${"%.1f".format(videoMb)} MB\n📻 ${radio.size} radios\n🧹 Caché de la app: ${"%.2f".format(cacheBytes / 1048576.0)} MB\n\nTu música vive en tu teléfono; la app no la copia.")
            .setPositiveButton("Borrar caché") { _, _ -> askClearCache() }
            .setNegativeButton("Cerrar", null).show()
    }
    private fun copiarTexto(etiqueta: String, texto: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText(etiqueta, texto))
        toast("Reporte copiado 📋")
    }

    /** Pantalla de errores: historial local con copiar/compartir/borrar. Nada sale solo. */
    private fun showErrores() {
        val hist = prefs.getString("errores_historial", "") ?: ""
        val sh = sheet().title("🧯 Errores de la app",
            if (hist.isBlank()) "Sin errores guardados" else "Últimos errores guardados en este teléfono")
        if (hist.isNotBlank()) {
            sh.item("📋", "Copiar reporte") { copiarTexto("Errores Tu Music Flow", hist) }
            sh.item("↗", "Compartir reporte") {
                runCatching {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, hist.take(8000)), "Compartir errores"))
                }
            }
            sh.item("👁", "Ver último error") {
                dlg().setTitle("Último error").setMessage(hist.take(2500))
                    .setNeutralButton("Copiar") { _, _ -> copiarTexto("Error Tu Music Flow", hist) }
                    .setPositiveButton("Cerrar", null).show()
            }
            sh.item("🗑", "Borrar historial", danger = true) {
                prefs.edit().remove("errores_historial").remove("ultimo_crash").apply(); showErrores()
            }
        }
        sh.show()
    }

    private fun showBackup() {
        if (necesitaPin()) { pedirPin { showBackup() }; return }
        val auto = prefs.getBoolean("backup_auto", false)
        val fecha = prefs.getLong("backup_auto_fecha", 0L)
        sheet().title("Copia de seguridad", "Listas, favoritos, recientes, conteos y ajustes. No incluye tu música.")
            .item("📦", "Exportar respaldo ZIP", "Listas, favoritos, letras .lrc, ajustes y estadísticas") { exportZip.launch("tu-music-flow-respaldo.zip") }
            .item("📦", "Importar respaldo ZIP") { importZip.launch(arrayOf("application/zip", "*/*")) }
            .item("☁", "Exportar copia JSON") { exportBackup.launch("tu-music-flow-copia.json") }
            .item("📥", "Importar copia JSON") { importBackup.launch(arrayOf("application/json", "*/*")) }
            .item("📥", "Importar listas", "M3U, PLS o XSPF; se emparejan con tu biblioteca") {
                importPlaylists.launch(arrayOf("*/*"))
            }
            .item("📋", "Exportar listas en M3U", "Para otros reproductores") {
                exportM3u.launch("tu-music-flow-listas.m3u")
            }
            .item("🧯", "Errores de la app", "Historial local para copiar el reporte") { showErrores() }
            .toggle("🔁", "Copia automática al salir",
                if (fecha > 0) "Última: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(fecha))}"
                else "Se guarda dentro de la app cada vez que sales",
                checked = auto) { on -> prefs.edit().putBoolean("backup_auto", on).apply() }
            .item("🗓", "Respaldo automático: cada cuánto",
                when (prefs.getString("backup_auto_intervalo", "salir")) {
                    "diario" -> "Diario"; "semanal" -> "Semanal"; else -> "Al salir de la app"
                }) {
                showChoiceSheet("Respaldo automático", null,
                    listOf("Al salir de la app", "Diario", "Semanal"), -1) { i ->
                    prefs.edit().putString("backup_auto_intervalo",
                        listOf("salir", "diario", "semanal")[i]).putBoolean("backup_auto", true).apply()
                    toast("Respaldo automático activado ☁"); showBackup()
                }
            }
            .show()
    }

    /** Bienvenida primera vez: nombre, estilo de menú y tema, suave y sin obligar. */
    private fun showWelcome() {
        val nombreActual = prefs.getString("nombre", "Brandon").orEmpty().ifBlank { "Brandon" }
        val input = EditText(this).apply {
            setText(nombreActual); hint = "Tu nombre"; setSelectAllOnFocus(true)
        }
        val estilos = listOf("Hoja clásica", "Compacto", "Tarjetas", "Minimalista")
        val temas = listOf("oscuro", "amoled", "claro", "morado", "azul", "turquesa")
        var estiloSel = prefs.getInt("estilo_menu", 0).coerceIn(0, 3)  // en el primer inicio solo los 4 básicos
        var temaSel = temas.indexOf(prefs.getString("tema", "oscuro")).coerceAtLeast(0)
        val info = TextView(this).apply {
            text = "🎵 Bienvenido a Tu Music Flow\n\nElige tu nombre, cómo quieres los menús y el tema. " +
                "Todo se puede cambiar después en Ajustes, sin perder tu música ni tus listas."
            textSize = 16f
        }
        val btnEstilo = Button(this).apply { text = "☰ Menú: ${estilos[estiloSel]}" }
        btnEstilo.setOnClickListener {
            estiloSel = (estiloSel + 1) % estilos.size
            btnEstilo.text = "☰ Menú: ${estilos[estiloSel]}"
        }
        val btnTema = Button(this).apply { text = "🎨 Tema: ${temas[temaSel].replaceFirstChar { it.uppercase() }}" }
        btnTema.setOnClickListener {
            temaSel = (temaSel + 1) % temas.size
            btnTema.text = "🎨 Tema: ${temas[temaSel].replaceFirstChar { it.uppercase() }}"
        }
        val col = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0)
            addView(info); addView(input); addView(btnEstilo); addView(btnTema)
        }
        dlg().setTitle("👋 Tu Music Flow").setView(col)
            .setNegativeButton("Ahora no") { _, _ ->
                prefs.edit().putBoolean("bienvenida_hecha", true).apply()
            }
            .setPositiveButton("Empezar 🎵") { _, _ ->
                val nombre = input.text.toString().trim().take(40).ifBlank { "Brandon" }
                prefs.edit().putString("nombre", nombre)
                    .putInt("estilo_menu", estiloSel)
                    .putString("tema", temas[temaSel])
                    .putBoolean("bienvenida_hecha", true).apply()
                applyTheme(); refresh()
                toast("¡Hola, $nombre! 🎵")
            }.show()
    }

    private fun showAbout() {
        dlg().setTitle("Tu Music Flow v" + runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrDefault("1.37.0"))
            .setMessage("Reproductor tuyo, sin anuncios, para música local, radio M3U y video.\n\n👑 Creador: Brandon Alberto Mendoza Morales (zakponeck)\n✉ vargvikernes05@gmail.com\n\nIdeas de navegación inspiradas en reproductores clásicos; código y diseño propios, sin copiar Symfonium, Musicolet, VLC ni OfflineTune.\n\nRepo público: github.com/zakponeck/tu-music-flow\n\nPermisos: solo lectura de música/video para tu biblioteca. Borrar, renombrar o mover archivos usa el diálogo de permiso de Android (MediaStore), sin accesibilidad ni acceso a todos los archivos: la accesibilidad puede leer y tocar toda la pantalla, es un permiso muy amplio y riesgoso para una app de música, y no hace falta para esto.")
            .setPositiveButton("Cerrar", null).show()
    }

    private fun appTypeface(bold: Boolean): Typeface {
        val fuente = prefs.getString("font_name", "normal") ?: "normal"
        return typefaceCache.getOrPut(fuente + "|" + bold) {
            val base = when (fuente) {
                "serif" -> Typeface.SERIF; "mono" -> Typeface.MONOSPACE; else -> Typeface.DEFAULT
            }
            Typeface.create(base, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun packedNavIcon(icon: String): String {
        return when (prefs.getString("icon_pack", "clasico")) {
            "neon" -> mapOf("🏠" to "⌂", "🎵" to "♪", "🔍" to "⌕", "⚙" to "⚙")[icon] ?: icon
            "minimal" -> mapOf("🏠" to "⌂", "🎵" to "♪", "🔍" to "⌕", "⚙" to "≡")[icon] ?: icon
            "retro" -> mapOf("🏠" to "⌂", "🎵" to "♫", "🔍" to "☼", "⚙" to "✧")[icon] ?: icon
            else -> icon
        }
    }

    // ---------- orden y visibilidad de las pestañas de abajo ----------
    private val navIds = linkedMapOf("inicio" to R.id.navInicio, "biblioteca" to R.id.navBiblioteca,
        "buscar" to R.id.navBuscar, "ajustes" to R.id.navAjustes)
    private val navNombres = mapOf("inicio" to "🏠 Inicio", "biblioteca" to "🎵 Biblioteca",
        "buscar" to "🔍 Buscar", "ajustes" to "⚙ Ajustes")

    private fun navOrden(): List<String> {
        val guardado = (prefs.getString("nav_orden", "") ?: "").split(",").filter { it in navIds }
        return (guardado + navIds.keys.filter { it !in guardado }).distinct()
    }

    private fun navOcultas(): Set<String> =
        (prefs.getString("nav_ocultas", "") ?: "").split(",").filter { it in navIds && it != "ajustes" }.toSet()

    private fun aplicarOrdenNav() {
        val barra = findViewById<LinearLayout>(R.id.navInferior) ?: return
        val ocultas = navOcultas()
        navOrden().forEach { k ->
            val b = findViewById<View>(navIds[k]!!) ?: return@forEach
            barra.removeView(b); barra.addView(b)
            b.visibility = if (k in ocultas) View.GONE else View.VISIBLE
        }
    }

    private fun showOrdenPestanas() {
        val orden = navOrden(); val ocultas = navOcultas()
        val sh = sheet().title("Pestañas de abajo", "Cambia el orden u oculta las que no uses")
        orden.forEachIndexed { i, k ->
            val oculta = k in ocultas
            sh.item(if (oculta) "🚫" else "✓", navNombres[k] ?: k, if (oculta) "Oculta" else null,
                trailing = "${i + 1}") {
                val acciones = sheet().title(navNombres[k] ?: k)
                if (i > 0) acciones.item("⬆", "Subir (más a la izquierda)") {
                    val n = orden.toMutableList(); n.add(i - 1, n.removeAt(i))
                    prefs.edit().putString("nav_orden", n.joinToString(",")).apply(); aplicarOrdenNav(); showOrdenPestanas()
                }
                if (i < orden.size - 1) acciones.item("⬇", "Bajar (más a la derecha)") {
                    val n = orden.toMutableList(); n.add(i + 1, n.removeAt(i))
                    prefs.edit().putString("nav_orden", n.joinToString(",")).apply(); aplicarOrdenNav(); showOrdenPestanas()
                }
                if (k != "ajustes") acciones.item(if (oculta) "👁" else "🙈", if (oculta) "Mostrar" else "Ocultar") {
                    val n = if (oculta) ocultas - k else ocultas + k
                    prefs.edit().putString("nav_ocultas", n.joinToString(",")).apply(); aplicarOrdenNav(); showOrdenPestanas()
                }
                acciones.show()
            }
        }
        sh.item("↩", "Restablecer orden") {
            prefs.edit().remove("nav_orden").remove("nav_ocultas").apply(); aplicarOrdenNav(); showOrdenPestanas()
        }
        sh.show()
    }

    private fun applyIconPackToNav() {
        val mode = prefs.getString("label_mode", "ambos")
        val items = listOf(
            R.id.navInicio to ("🏠" to "Inicio"), R.id.navBiblioteca to ("🎵" to "Biblioteca"),
            R.id.navBuscar to ("🔍" to "Buscar"), R.id.navAjustes to ("⚙" to "Ajustes"))
        items.forEach { (id, pair) ->
            val b = findViewById<Button>(id) ?: return@forEach
            val icon = packedNavIcon(pair.first)
            val etiqueta = com.zakponeck.tumusicflow.ui.Idioma.t(pair.second)
            b.text = when (mode) { "icono" -> icon; "texto" -> etiqueta; else -> "$icon\n$etiqueta" }
            b.textSize = 11f * prefs.getFloat("text_scale", 1f)
            b.typeface = appTypeface(prefs.getBoolean("bold_titles", false))
            b.contentDescription = pair.second
        }
    }

    /** Buscar ajustes con filtro por categoría, resaltado y salto directo. */
    private fun showSettingsSearch() {
        val entries = listOf(
            SettingEntry("Tema", "Apariencia", "colores oscuro claro amoled") { showSettings() },
            SettingEntry("Paleta personalizada", "Apariencia", "guardar paleta colores tema") { showPaletteManager() },
            SettingEntry("Vista previa de apariencia", "Apariencia", "inicio biblioteca album artista genero listas") { showAppearancePreview() },
            SettingEntry("Pestañas de abajo", "Interfaz", "ordenar ocultar barra navegacion inicio buscar") { showOrdenPestanas() },
            SettingEntry("Packs de iconos", "Apariencia", "iconos clasico neon minimal retro") { showIconTextCustomize() },
            SettingEntry("Iconos y textos", "Apariencia", "forma tamaño etiquetas fuente negrita") { showIconTextCustomize() },
            SettingEntry("Estilo de letras", "Apariencia", "letra lrc tamaño color alineacion fondo") { showLyricsCustomize() },
            SettingEntry("Personalizar reproductor", "Reproductor", "visualizador fondo botones portada animaciones") { showPlayerCustomize() },
            SettingEntry("Estilo de menú", "Interfaz", "hoja compacto tarjetas minimalista") { showSettings() },
            SettingEntry("Organización de biblioteca", "Interfaz", "lista compacta portadas texto") { showSettings() },
            SettingEntry("Orden de canciones", "Biblioteca", "titulo artista album año genero carpeta") { showSettings() },
            SettingEntry("Personalizar inicio", "Interfaz", "secciones continuar albumes recientes") { showHomeCustomize() },
            SettingEntry("Reproducción", "Sonido", "crossfade velocidad fundidos replaygain") { showPlaybackSettings() },
            SettingEntry("Ecualizador y efectos", "Sonido", "bandas graves espacial reverb") { showEqualizer() },
            SettingEntry("Ecualizador por género", "Sonido", "preset genero automatico") { showGenreEq() },
            SettingEntry("Ecualizador por canción", "Sonido", "eq cancion preset curva propia") { showSongEqList() },
            SettingEntry("Scrobble Last.fm", "Datos", "lastfm scrobble cuenta api") { showLastFm() },
            SettingEntry("Scrobble ListenBrainz", "Datos", "listenbrainz scrobble token") { showListenBrainz() },
            SettingEntry("Temporizador de sueño", "Reproducción", "dormir pausa volumen") { showSleepTimer() },
            SettingEntry("Copia de seguridad", "Datos", "exportar importar json m3u listas descripciones") { showBackup() },
            SettingEntry("Almacenamiento", "Datos", "cache tamaño canciones videos") { showStorage() },
            SettingEntry("Borrar caché", "Datos", "limpiar temporales portadas") { askClearCache() },
            SettingEntry("Mezclas automáticas", "Biblioteca", "mezcla diaria descubrir favoritas genero album aleatorio") { showSmartMixes() },
            SettingEntry("Estadísticas de escucha", "Datos", "top artistas albumes generos") { showStats() },
            SettingEntry("Duplicados", "Biblioteca", "canciones repetidas copias") { showDuplicates() },
            SettingEntry("Podcast y audiolibros", "Reproducción", "marcadores velocidad pistas largas") { showPodcasts() },
            SettingEntry("Modo coche", "Reproducción", "botones grandes conducir") { showCarMode() },
            *(if (com.zakponeck.tumusicflow.cast.CastManager.disponible)
                arrayOf(SettingEntry("Chromecast", "Reproducción", "enviar television cast") { showCast() }) else emptyArray()),
            SettingEntry("DLNA", "Reproducción", "enviar television dlna upnp receptor wifi") { showDlna() },
            SettingEntry("IPTV", "Reproducción", "iptv canales m3u m3u8 television en vivo lista") { go(Tab.IPTV) },
            SettingEntry("Importar listas", "Datos", "importar listas m3u pls xspf itunes rekordbox musicolet otro reproductor") { importPlaylists.launch(arrayOf("*/*")) },
            SettingEntry("Balance izquierda/derecha", "Sonido", "balance lr izquierda derecha estereo audifonos") { showEqualizer() },
            SettingEntry("Perfil de audífonos", "Sonido", "sony jbl bose beats sennheiser airpods galaxy buds xiaomi realme in-ear diadema") { showHeadphoneProfiles() },
            SettingEntry("Reverberación ajustable", "Sonido", "reverb ambiente cantidad sala cuarto plate") { showEqualizer() },
            SettingEntry("Letra sobre la portada", "Reproductor", "letras lrc pantalla karaoke sincronizada") { showLyricsCustomize() },
            SettingEntry("Animación superpuesta en portada", "Reproductor", "particulas anillos ondas estrellas brillo") { showPlayerCustomize() },
            SettingEntry("Nubes", "Datos", "google drive dropbox onedrive box pcloud webdav nextcloud oauth") { showClouds() },
            SettingEntry("Servidores Subsonic Jellyfin Plex", "Datos", "subsonic navidrome jellyfin plex servidor musica") { showMediaServers() },
            SettingEntry("Carpeta offline", "Datos", "carpeta offline descargar nube servidor sin internet") { showOfflineFolder() },
            SettingEntry("Editor karaoke", "Reproductor", "karaoke editor lrc sincronizar letra palabra") { showKaraokeEditor() },
            SettingEntry("Wear OS y gestos pantalla apagada", "Reproducción", "wear reloj gestos pantalla apagada audifonos proximidad") { showWearGestures() },
            SettingEntry("USB DAC bit-perfect", "Sonido", "usb dac bit perfect audiophile muestreo") { showUsbDac() },
            SettingEntry("DJ BPM real", "Sonido", "bpm tono dj tap tempo analizar") { showDjBpm() },
            SettingEntry("Errores de la app", "App", "errores cierre crash reporte copiar diagnostico") { showErrores() },
            SettingEntry("Perfil de uso y límite de volumen", "Reproducción", "perfil gym coche dormir limite volumen oido") { showPlaybackSettings() },
            SettingEntry("Modo foco y listas con reglas", "Biblioteca", "foco concentracion reglas genero estrellas etiqueta") { showSmartLists() },
            SettingEntry("Compartir lo que suena", "Reproductor", "compartir tarjeta imagen caratula redes") { compartirTarjetaActual() },
            SettingEntry("Acerca de", "App", "version permisos licencia") { showAbout() }
        )
        val p = palette()
        val rootCol = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8)); setBackgroundColor(p.surface)
        }
        val input = EditText(this).apply {
            hint = "Buscar ajuste…"; setTextColor(p.text); setHintTextColor(p.soft); isSingleLine = true
        }
        val chips = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        val chipScroll = HorizontalScrollView(this).apply { addView(chips); isHorizontalScrollBarEnabled = false }
        val results = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            addView(results); layoutParams = android.widget.LinearLayout.LayoutParams(-1, dp(420))
        }
        rootCol.addView(input); rootCol.addView(chipScroll); rootCol.addView(scroll)
        var categoria = "Todo"
        lateinit var dialog: AlertDialog
        fun highlighted(text: String, query: String): CharSequence {
            if (query.isBlank()) return text
            val idx = sinAcentos(text).indexOf(sinAcentos(query))
            if (idx < 0) return text
            return SpannableString(text).apply {
                setSpan(BackgroundColorSpan((p.accent and 0x00FFFFFF) or 0x66000000),
                    idx, idx + query.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(p.accent), idx, idx + query.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD), idx, idx + query.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        fun render() {
            chips.removeAllViews()
            listOf("Todo", "Apariencia", "Interfaz", "Reproductor", "Sonido", "Biblioteca", "Datos", "App")
                .forEach { cat ->
                    chips.addView(Button(this).apply {
                        text = cat; textSize = 12f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; minWidth = dp(48); setPadding(dp(12), dp(4), dp(12), dp(4))
                        layoutParams = android.widget.LinearLayout.LayoutParams(-2, dp(48))
                            .apply { marginEnd = dp(Diseno.ESPACIO_S) }
                        backgroundTintList = null
                        background = if (cat == categoria) GradientDrawable().apply {
                            cornerRadius = dp(Diseno.RADIO_CHIP).toFloat(); setColor(p.accent)
                        } else Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
                        setTextColor(if (cat == categoria) onAccent(p.accent) else p.text)
                        setOnClickListener { categoria = cat; render() }
                    })
                }
            val q = input.text?.toString()?.trim().orEmpty()
            val qn = sinAcentos(q)
            val found = entries.filter { e ->
                (categoria == "Todo" || e.category == categoria) &&
                    (qn.isBlank() || sinAcentos("${e.title} ${e.category} ${e.keywords}").contains(qn))
            }
            results.removeAllViews()
            if (found.isEmpty()) results.addView(TextView(this).apply {
                text = "Sin ajustes para “$q”"; setTextColor(p.soft); setPadding(dp(8), dp(16), dp(8), dp(16))
            })
            found.forEach { e ->
                val row = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.VERTICAL; isClickable = true
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat(); setColor(p.bg)
                    }
                    layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2)
                        .apply { setMargins(0, dp(4), 0, dp(4)) }
                    setOnClickListener {
                        dialog.dismiss(); trasCerrar { e.action() }
                    }
                }
                row.addView(TextView(this).apply {
                    text = highlighted(e.title, q); setTextColor(p.text)
                    textSize = 16f * prefs.getFloat("text_scale", 1f)
                    typeface = appTypeface(prefs.getBoolean("bold_titles", false))
                })
                row.addView(TextView(this).apply {
                    text = highlighted("${e.category} · ${e.keywords}", q)
                    setTextColor(p.soft); textSize = 12f
                })
                results.addView(row)
            }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { render() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        val builderBuscar = dlg().setTitle("🔍 Buscar ajustes").setView(rootCol)
            .setNegativeButton("Cerrar", null)
        dialog = builderBuscar.create()
        render(); builderBuscar.mostrar(dialog)
    }

    /** Vista previa en vivo con la paleta, iconos y textos actuales. */
    private fun showAppearancePreview() {
        val pages = listOf("Inicio", "Biblioteca", "Buscar", "Álbum", "Artista", "Género", "Listas")
        var page = "Inicio"
        val col = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val chips = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        val chipScroll = HorizontalScrollView(this).apply { addView(chips); isHorizontalScrollBarEnabled = false }
        val preview = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }
        col.addView(chipScroll); col.addView(preview)
        fun render() {
            val p = palette()
            col.setBackgroundColor(p.surface)
            chips.removeAllViews()
            pages.forEach { name ->
                chips.addView(Button(this).apply {
                    text = name; textSize = 12f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; minWidth = dp(48); setPadding(dp(12), dp(4), dp(12), dp(4))
                    layoutParams = android.widget.LinearLayout.LayoutParams(-2, dp(48)).apply { marginEnd = dp(Diseno.ESPACIO_S) }
                    backgroundTintList = null
                    background = if (name == page) GradientDrawable().apply {
                        cornerRadius = dp(Diseno.RADIO_CHIP).toFloat(); setColor(p.accent)
                    } else Diseno.fondoChip(p.accent, dp(Diseno.RADIO_CHIP).toFloat(), dp(1))
                    setTextColor(if (name == page) onAccent(p.accent) else p.text)
                    setOnClickListener { page = name; render() }
                })
            }
            preview.removeAllViews()
            preview.background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat(); setColor(p.bg)
            }
            preview.setPadding(dp(16), dp(16), dp(16), dp(16))
            preview.addView(TextView(this).apply {
                text = "${packedNavIcon("🏠")} $page"; setTextColor(p.text)
                textSize = 22f * prefs.getFloat("text_scale", 1f); typeface = appTypeface(true)
            })
            preview.addView(TextView(this).apply {
                text = when (page) {
                    "Inicio" -> "Continuar · Álbumes · Recientes · Más reproducidas"
                    "Biblioteca" -> "Álbumes · Artistas · Géneros · Pistas · Listas"
                    "Buscar" -> "Todo · Pistas · Álbumes · Artistas · Radios"
                    "Álbum" -> "Portada, año, género y canciones del álbum"
                    "Artista" -> "Top canciones, álbumes y listas del artista"
                    "Género" -> "Álbumes y canciones de este género"
                    else -> "Favoritos y tus listas con descripción"
                }
                setTextColor(p.soft); textSize = 13f * prefs.getFloat("text_scale", 1f)
                typeface = appTypeface(false)
            })
            listOf("Canción de ejemplo" to "Artista · Álbum · FLAC",
                "Otra canción" to "Artista · 2026 · 3:45",
                "Radio Puebla" to "📻 Radio en vivo").forEach { (t, sub) ->
                val row = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat(); setColor(p.surface)
                    }
                    layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2)
                        .apply { setMargins(0, dp(6), 0, 0) }
                }
                row.addView(TextView(this).apply {
                    text = packedNavIcon("🎵"); gravity = android.view.Gravity.CENTER
                    textSize = 18f; setTextColor(p.accent)
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        dp(prefs.getInt("icon_size", 40)), dp(prefs.getInt("icon_size", 40)))
                    if (prefs.getString("icon_shape", "circulo") != "sin_fondo") {
                        background = GradientDrawable().apply {
                            shape = if (prefs.getString("icon_shape", "circulo") == "circulo")
                                GradientDrawable.OVAL else GradientDrawable.RECTANGLE
                            cornerRadius = dp(12).toFloat()
                            setColor((p.accent and 0x00FFFFFF) or 0x33000000)
                        }
                    }
                })
                val texts = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    layoutParams = android.widget.LinearLayout.LayoutParams(0, -2, 1f)
                        .apply { marginStart = dp(10) }
                }
                texts.addView(TextView(this).apply {
                    text = t; setTextColor(p.text); typeface = appTypeface(prefs.getBoolean("bold_titles", false))
                    textSize = 15f * prefs.getFloat("text_scale", 1f)
                })
                texts.addView(TextView(this).apply {
                    text = sub; setTextColor(p.soft); textSize = 12f; typeface = appTypeface(false)
                })
                if (prefs.getString("label_mode", "ambos") != "icono") row.addView(texts)
                preview.addView(row)
            }
            preview.addView(Button(this).apply {
                text = "▶  Reproduciendo ahora"; setTextColor(Color.WHITE); textSize = 15f
                background = GradientDrawable().apply {
                    cornerRadius = dp(28).toFloat(); setColor(p.accent)
                }
                layoutParams = android.widget.LinearLayout.LayoutParams(-1, dp(54))
                    .apply { setMargins(0, dp(14), 0, 0) }
            })
        }
        render()
        dlg().setTitle("👁 Vista previa de apariencia")
            .setMessage("Ejemplo en vivo; no cambia tu música ni tus listas.")
            .setView(col).setPositiveButton("Cerrar", null).show()
    }

    private fun savedPalettes(): List<List<String>> =
        prefs.getString("paletas_guardadas", "").orEmpty().lines()
            .map { it.split("|") }.filter { it.size == 6 }

    private fun applyPaletteValues(name: String, values: List<Int>) {
        prefs.edit().putString("tema", "personalizado").putString("paleta_nombre", name)
            .putInt("paleta_bg", values[0]).putInt("paleta_surface", values[1])
            .putInt("paleta_text", values[2]).putInt("paleta_soft", values[3])
            .putInt("paleta_accent", values[4]).apply()
        applyTheme(); refresh(); updatePlayerUi()
    }

    /** Guardar la paleta actual como tema propio y reaplicarla cuando quieras. */
    private fun showPaletteManager() {
        val sh = sheet().title("🎨 Paleta personalizada",
            "Tema actual: ${prefs.getString("tema", "oscuro")} · ${prefs.getString("paleta_nombre", "sin guardar")}")
            .item("💾", "Guardar paleta actual como tema…") {
                val input = EditText(this).apply { hint = "Nombre de mi paleta" }
                dlg().setTitle("Guardar paleta").setView(input)
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Guardar") { _, _ ->
                        val name = input.text.toString().trim().replace("|", " ").ifBlank { "Mi paleta" }
                        val p = palette()
                        val line = listOf(name, p.bg, p.surface, p.text, p.soft, p.accent).joinToString("|")
                        val old = savedPalettes().filter { it[0] != name }
                            .joinToString("\n") { it.joinToString("|") }
                        prefs.edit().putString("paletas_guardadas",
                            listOf(old, line).filter { it.isNotBlank() }.joinToString("\n")).apply()
                        applyPaletteValues(name, listOf(p.bg, p.surface, p.text, p.soft, p.accent))
                        toast("Paleta “$name” guardada 🎨")
                    }.show()
            }
            .item("👁", "Vista previa de apariencia") { showAppearancePreview() }
            .section("Cambiar acento de mi paleta")
        listOf("Cian" to "#00E5FF", "Rosa" to "#FF5CA8", "Verde" to "#2ECC71",
            "Naranja" to "#FF9800", "Morado" to "#BA68C8", "Dorado" to "#FFC400",
            "Rojo" to "#FF5252", "Azul" to "#40A9FF").forEach { (name, hex) ->
            sh.item("●", "Acento $name", hex) {
                val p = palette()
                applyPaletteValues(prefs.getString("paleta_nombre", "Mi paleta") ?: "Mi paleta",
                    listOf(p.bg, p.surface, p.text, p.soft, Color.parseColor(hex)))
                showPaletteManager()
            }
        }
        val saved = savedPalettes()
        if (saved.isNotEmpty()) {
            sh.section("Mis paletas guardadas")
            saved.forEach { parts ->
                sh.item("🎨", parts[0], "Toca para aplicar") {
                    val values = parts.drop(1).mapNotNull { it.toIntOrNull() }
                    if (values.size == 5) applyPaletteValues(parts[0], values)
                    toast("Paleta ${parts[0]} aplicada")
                }
            }
            sh.item("🗑", "Borrar una paleta guardada…", null, danger = true) {
                showChoiceSheet("Borrar paleta", null, saved.map { it[0] }, -1) { i ->
                    val rest = saved.filterIndexed { idx, _ -> idx != i }
                        .joinToString("\n") { it.joinToString("|") }
                    prefs.edit().putString("paletas_guardadas", rest).apply()
                    toast("Paleta borrada"); showPaletteManager()
                }
            }
        }
        sh.show()
    }

    private fun showIconTextCustomize() {
        fun choice(title: String, key: String, values: List<String>, labels: List<String>, def: String) {
            val actual = prefs.getString(key, def) ?: def
            showChoiceSheet(title, null, labels, values.indexOf(actual)) { i ->
                prefs.edit().putString(key, values[i]).apply()
                applyTheme(); refresh(); showIconTextCustomize()
            }
        }
        sheet().title("🧩 Iconos y textos", "Packs propios básicos, sin copiar otra app")
            .section("Pack de iconos")
            .item("🧩", "Pack", "Clásico emoji, neón, minimal o retro",
                trailing = prefs.getString("icon_pack", "clasico") ?: "clasico") {
                choice("Pack de iconos", "icon_pack",
                    listOf("clasico", "neon", "minimal", "retro"),
                    listOf("Clásico 🎵", "Neón ♪ ◆", "Minimal ♪ ≡", "Retro ♫ ★"), "clasico")
            }
            .item("⬢", "Forma del icono", null, trailing = prefs.getString("icon_shape", "circulo") ?: "circulo") {
                choice("Forma del icono", "icon_shape",
                    listOf("circulo", "redondeado", "cuadrado", "sin_fondo"),
                    listOf("Círculo", "Redondeado", "Cuadrado suave", "Sin fondo"), "circulo")
            }
            .item("↔", "Tamaño del icono", null, trailing = "${prefs.getInt("icon_size", 40)} dp") {
                val sizes = listOf(32, 36, 40, 46, 52)
                showChoiceSheet("Tamaño del icono", null, sizes.map { "$it dp" },
                    sizes.indexOf(prefs.getInt("icon_size", 40))) { i ->
                    prefs.edit().putInt("icon_size", sizes[i]).apply(); showIconTextCustomize()
                }
            }
            .item("🏷", "Etiquetas", "Icono y texto, solo icono o solo texto",
                trailing = prefs.getString("label_mode", "ambos") ?: "ambos") {
                choice("Etiquetas", "label_mode", listOf("ambos", "icono", "texto"),
                    listOf("Icono y texto", "Solo icono", "Solo texto"), "ambos")
            }
            .section("Textos")
            .item("🔠", "Tamaño de texto", null, trailing = "${(prefs.getFloat("text_scale", 1f) * 100).toInt()}%") {
                val scales = listOf(0.9f, 1f, 1.1f, 1.2f)
                showChoiceSheet("Tamaño de texto", null, scales.map { "${(it * 100).toInt()}%" },
                    scales.indexOfFirst { kotlin.math.abs(it - prefs.getFloat("text_scale", 1f)) < 0.01f }) { i ->
                    prefs.edit().putFloat("text_scale", scales[i]).apply()
                    applyTheme(); refresh(); showIconTextCustomize()
                }
            }
            .item("Aa", "Fuente", null, trailing = prefs.getString("font_name", "normal") ?: "normal") {
                choice("Fuente", "font_name", listOf("normal", "serif", "mono"),
                    listOf("Normal", "Serif", "Monoespaciada"), "normal")
            }
            .toggle("B", "Títulos en negrita", null,
                checked = prefs.getBoolean("bold_titles", false)) { on ->
                prefs.edit().putBoolean("bold_titles", on).apply(); applyTheme(); refresh()
            }
            .item("👁", "Vista previa de apariencia") { showAppearancePreview() }
            .show()
    }

    private fun showLyricsCustomize() {
        fun choice(title: String, key: String, values: List<String>, labels: List<String>, def: String) {
            val actual = prefs.getString(key, def) ?: def
            showChoiceSheet(title, null, labels, values.indexOf(actual)) { i ->
                prefs.edit().putString(key, values[i]).apply(); showLyricsCustomize()
            }
        }
        sheet().title("🎤 Estilo de letras", "Solo .lrc offline guardado/importado · nunca busca solo ni en internet")
            .item("🖼", "Mostrar sobre portada/pantalla", "O toca el botón Letras del reproductor",
                trailing = mapOf("portada" to "Sobre portada", "pantalla" to "Pantalla", "apagada" to "Apagada")[
                    prefs.getString("letras_modo", "portada")] ?: "Sobre portada") {
                choice("Letra sobre la portada", "letras_modo",
                    listOf("portada", "pantalla", "apagada"),
                    listOf("Sobre la portada (abajo)", "Pantalla completa de la portada", "Apagada"), "portada")
            }
            .item("🔠", "Tamaño", null, trailing = "${prefs.getFloat("lyrics_size", 17f).toInt()} sp") {
                val sizes = listOf(14f, 17f, 20f, 24f, 28f)
                showChoiceSheet("Tamaño de letra", null, sizes.map { "${it.toInt()} sp" },
                    sizes.indexOfFirst { kotlin.math.abs(it - prefs.getFloat("lyrics_size", 17f)) < 0.1f }) { i ->
                    prefs.edit().putFloat("lyrics_size", sizes[i]).apply(); showLyricsCustomize()
                }
            }
            .item("🎨", "Color", null, trailing = prefs.getString("lyrics_color", "texto") ?: "texto") {
                choice("Color de letras", "lyrics_color", listOf("texto", "acento", "suave"),
                    listOf("Texto del tema", "Acento", "Suave"), "texto")
            }
            .item("↔", "Alineación", null, trailing = prefs.getString("lyrics_align", "izquierda") ?: "izquierda") {
                choice("Alineación", "lyrics_align", listOf("izquierda", "centro", "derecha"),
                    listOf("Izquierda", "Centro", "Derecha"), "izquierda")
            }
            .item("🖼", "Fondo", null, trailing = prefs.getString("lyrics_bg", "superficie") ?: "superficie") {
                choice("Fondo de letras", "lyrics_bg", listOf("superficie", "fondo", "negro"),
                    listOf("Superficie del tema", "Fondo del tema", "Negro"), "superficie")
            }
            .item("↕", "Espacio entre líneas", null,
                trailing = "%.2f".format(prefs.getFloat("lyrics_spacing", 1.35f))) {
                val vals = listOf(1.1f, 1.35f, 1.6f, 1.9f)
                showChoiceSheet("Espacio entre líneas", null, vals.map { "%.2f".format(it) },
                    vals.indexOfFirst { kotlin.math.abs(it - prefs.getFloat("lyrics_spacing", 1.35f)) < 0.01f }) { i ->
                    prefs.edit().putFloat("lyrics_spacing", vals[i]).apply(); showLyricsCustomize()
                }
            }
            .item("▶", "Marcador de línea actual", null,
                trailing = prefs.getString("lyrics_marker", "▶") ?: "▶") {
                choice("Marcador", "lyrics_marker", listOf("▶", "★", "♪", "●", "›"),
                    listOf("▶ Flecha", "★ Estrella", "♪ Nota", "● Punto", "› Mayor"), "▶")
            }
            .toggle("B", "Letra en negrita", null,
                checked = prefs.getBoolean("lyrics_bold", false)) { on ->
                prefs.edit().putBoolean("lyrics_bold", on).apply()
            }
            .item("👁", "Probar con canción actual") {
                PlayerController.current?.let { showLyrics(it) } ?: toast("Elige una canción primero")
            }
            .show()
    }

    /** Visor de etiquetas incrustadas: lee el archivo, no inventa datos faltantes. */
    private fun showTagViewer(t: Track) {
        if (t.isRadio) { toast("La radio no trae etiquetas de archivo"); return }
        toast("Leyendo etiquetas…")
        Thread {
            val embedded = mutableListOf<Pair<String, String>>()
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(this, Uri.parse(t.uri))
                    val fields = listOf(
                        "Título" to MediaMetadataRetriever.METADATA_KEY_TITLE,
                        "Artista" to MediaMetadataRetriever.METADATA_KEY_ARTIST,
                        "Artista del álbum" to MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST,
                        "Álbum" to MediaMetadataRetriever.METADATA_KEY_ALBUM,
                        "Compositor" to MediaMetadataRetriever.METADATA_KEY_COMPOSER,
                        "Autor" to MediaMetadataRetriever.METADATA_KEY_WRITER,
                        "Género" to MediaMetadataRetriever.METADATA_KEY_GENRE,
                        "Año" to MediaMetadataRetriever.METADATA_KEY_YEAR,
                        "Fecha" to MediaMetadataRetriever.METADATA_KEY_DATE,
                        "Pista" to MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER,
                        "Disco" to MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER,
                        "Duración ms" to MediaMetadataRetriever.METADATA_KEY_DURATION,
                        "Bitrate" to MediaMetadataRetriever.METADATA_KEY_BITRATE,
                        "Mime" to MediaMetadataRetriever.METADATA_KEY_MIMETYPE,
                        "Ancho" to MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
                        "Alto" to MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
                        "Rotación" to MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
                        "Compilación" to MediaMetadataRetriever.METADATA_KEY_COMPILATION
                    )
                    fields.forEach { (label, key) ->
                        embedded += label to (retriever.extractMetadata(key)?.trim().orEmpty())
                    }
                } finally { retriever.release() }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val p = palette()
                val text = buildString {
                    append("Archivo: ${t.fileName.ifBlank { t.title }}\n")
                    append("Carpeta: ${t.folder.ifBlank { "sin dato" }}\n")
                    append("Formato: ${t.formatLabel} · ${t.mimeType.ifBlank { "sin mime" }}\n")
                    append("Tamaño: ${"%.2f".format(t.sizeBytes / 1048576.0)} MB\n\n")
                    append("Etiquetas incrustadas:\n")
                    if (embedded.isEmpty()) append("No se pudieron leer etiquetas de este archivo.\n")
                    embedded.forEach { (label, value) ->
                        append("• $label: ${value.ifBlank { "sin dato" }}\n")
                        val parts = value.split(";", "/").map { it.trim() }.filter { it.isNotBlank() }
                        if (parts.size > 1) append("  Valores separados: ${parts.joinToString(" | ")}\n")
                    }
                    append("\nDatos de biblioteca:\n")
                    append("• Título: ${t.title}\n• Artista: ${t.artist.ifBlank { "sin dato" }}\n")
                    append("• Álbum: ${t.album.ifBlank { "sin dato" }}\n")
                    append("• Compositor: ${t.composer.ifBlank { "sin dato" }}\n")
                    append("• Género: ${t.genre.ifBlank { "sin dato" }}\n")
                    append("• Año: ${if (t.year > 0) t.year else "sin dato"}\n")
                    append("• Pista: ${if (t.trackNumber > 0) t.trackNumber % 1000 else "sin dato"}\n")
                    append("\nURI: ${t.uri}")
                }
                val tv = TextView(this).apply {
                    this.text = text; setTextColor(p.text); textSize = 14f * prefs.getFloat("text_scale", 1f)
                    typeface = appTypeface(false); setPadding(dp(18), dp(12), dp(18), dp(18))
                    setTextIsSelectable(true)
                }
                dlg().setTitle("🏷 Etiquetas").setView(ScrollView(this).apply { addView(tv) })
                    .setPositiveButton("Cerrar", null).show()
            }
        }.start()
    }

    private fun showSettings() {
        if (necesitaPin()) { pedirPin { showSettings() }; return }
        val tema = prefs.getString("tema", "oscuro") ?: "oscuro"
        val inicial = prefs.getString("pantalla_inicial", "INICIO") ?: "INICIO"
        val nombre = prefs.getString("nombre", "Brandon").orEmpty()
        sheet().title("Personalización", "Tema, inicio y mantenimiento")
            .section("Apariencia")
            .item("🎨", "Tema", null, trailing = tema.replaceFirstChar { it.uppercase() }) {
                val temas = listOf("sistema", "oscuro", "amoled", "claro", "claro_rosa", "morado", "verde",
                    "naranja", "rosa", "rojo", "azul", "turquesa", "dorado", "gris", "personalizado")
                showChoiceSheet("Tema", null, temas.map { it.replaceFirstChar { c -> c.uppercase() } }, temas.indexOf(tema)) { i ->
                    prefs.edit().putString("tema", temas[i]).apply(); applyTheme(); refresh()
                }
            }
            .item("🔍", "Buscar ajustes", "Filtra por categoría y salta a la opción") { showSettingsSearch() }
            .item("👁", "Vista previa de apariencia", "Inicio, biblioteca, buscar, álbum, artista, género y listas") { showAppearancePreview() }
            .item("🎨", "Paleta personalizada", "Guardar, aplicar o borrar tu paleta", trailing = prefs.getString("paleta_nombre", "Sin guardar") ?: "Sin guardar") { showPaletteManager() }
            .item("🧩", "Packs de iconos", "Clásico, neón, minimal o retro", trailing = prefs.getString("icon_pack", "clasico") ?: "clasico") { showIconTextCustomize() }
            .item("🔠", "Iconos y textos", "Forma, tamaño, etiquetas, fuente y negrita") { showIconTextCustomize() }
            .item("🎤", "Estilo de letras", "Tamaño, color, alineación y fondo") { showLyricsCustomize() }
            .item("🗂", "Menú principal", "Cuadrícula directa, grupos o lista completa",
                trailing = when (prefs.getString("menu_principal", "cuadricula")) { "lista" -> "Lista"; "grupos" -> "Grupos"; else -> "Cuadrícula" }) {
                val ids = listOf("cuadricula", "grupos", "lista")
                showChoiceSheet("Menú principal", "Cuadrícula muestra todas las opciones en tarjetas grandes", listOf("Cuadrícula directa (recomendada)", "Por grupos", "Lista completa"),
                    ids.indexOf(prefs.getString("menu_principal", "cuadricula")).coerceAtLeast(0)) { i ->
                    prefs.edit().putString("menu_principal", ids[i]).apply(); showSettings()
                }
            }
            .item("🌐", "Idioma / Language", "Español · English · Português · Polski · Français",
                trailing = mapOf("es" to "Español", "en" to "English", "pt" to "Português",
                    "pl" to "Polski", "fr" to "Français")[com.zakponeck.tumusicflow.ui.Idioma.codigo] ?: "Español") {
                val codigos = listOf("es", "en", "pt", "pl", "fr")
                showChoiceSheet("Idioma / Language", "Menús principales en 5 idiomas; textos largos pueden seguir en español.",
                    listOf("Español", "English", "Português", "Polski", "Français"),
                    codigos.indexOf(com.zakponeck.tumusicflow.ui.Idioma.codigo).coerceAtLeast(0)) { i ->
                    prefs.edit().putString("idioma", codigos[i]).apply()
                    com.zakponeck.tumusicflow.ui.Idioma.codigo = codigos[i]
                    com.zakponeck.tumusicflow.ui.Idioma.en = codigos[i] == "en"
                    recreate()
                }
            }
            .item("📡", "Scrobble (ListenBrainz)", "Envía lo que escuchas a tu cuenta, si quieres",
                trailing = if (prefs.getBoolean("lb_on", false)) "Activo" else "Apagado") { showListenBrainz() }
            .item("📻", "Scrobble (Last.fm)", "Opcional · autorizas en last.fm, sin contraseña en la app",
                trailing = if (prefs.getBoolean("lastfm_on", false) &&
                    !prefs.getString("lastfm_session_secret", "").isNullOrBlank()) "Activo" else "Apagado") { showLastFm() }
            .item("🙈", "Carpetas ocultas", "Ignora notas de voz, WhatsApp, tonos…",
                trailing = (prefs.getStringSet("carpetas_ocultas", emptySet())?.size ?: 0).let { if (it == 0) "Ninguna" else "$it" }) { showHiddenFolders() }
            .item("⏱", "Ignorar audios cortos", "No mostrar audios de menos de cierta duración",
                trailing = prefs.getInt("duracion_min_s", 0).let { if (it == 0) "No" else "$it s" }) {
                val opts = listOf(0, 15, 30, 60, 120)
                showChoiceSheet("Ignorar audios cortos", "Útil contra notas de voz y tonos", opts.map { if (it == 0) "No ignorar" else "Menos de $it segundos" },
                    opts.indexOf(prefs.getInt("duracion_min_s", 0)).coerceAtLeast(0)) { i ->
                    prefs.edit().putInt("duracion_min_s", opts[i]).apply(); loadLibrary(); showSettings()
                }
            }
            .toggle("📳", "Agitar para siguiente", "Sacude el teléfono con la app abierta", checked = prefs.getBoolean("agitar", false)) { on ->
                prefs.edit().putBoolean("agitar", on).apply(); if (on) registrarAgitar() else sensores?.unregisterListener(agitarListener)
            }
            .toggle("💡", "Pantalla encendida en el reproductor grande", "Ideal para leer letras", checked = prefs.getBoolean("pantalla_encendida", false)) { on ->
                prefs.edit().putBoolean("pantalla_encendida", on).apply(); aplicarPantallaEncendida(panelGrande.visibility == View.VISIBLE)
            }
            .toggle("🎧", "Reanudar al reconectar audífonos", "Si se desconectaron hace menos de 2 minutos mientras sonaba", checked = prefs.getBoolean("reanudar_audifonos", false)) { on ->
                prefs.edit().putBoolean("reanudar_audifonos", on).apply()
            }
            .toggle("🔋", "Ahorro de batería", "Apaga visualizador y animaciones con batería baja (20% o menos)",
                checked = prefs.getBoolean("ahorro_bateria", false)) { on -> prefs.edit().putBoolean("ahorro_bateria", on).apply() }
            .item("🔒", "Bloqueo con PIN", "Pide PIN para ajustes y para borrar, renombrar o mover archivos",
                trailing = if (prefs.getString("pin_hash", null) != null) "Activo" else "Apagado") { configurarPin() }
            .toggle("🖼", "Portadas en la lista", null, checked = prefs.getBoolean("portadas", true)) { on ->
                prefs.edit().putBoolean("portadas", on).apply(); refresh()
            }
            .item("🎨", "Personalizar reproductor", "Visualizador, fondo, botones, portada, animaciones", trailing = "›") {
                showPlayerCustomize()
            }
            .item("🧭", "Pestañas de abajo", "Ordenar u ocultar", trailing = "›") { showOrdenPestanas() }
            .item("☰", "Estilo de menú", null,
                trailing = listOf("Hoja", "Compacto", "Tarjetas", "Minimalista", "Angular", "Cristal", "Tonal")[prefs.getInt("estilo_menu", 0).coerceIn(0, 6)]) {
                val estilos = listOf("Hoja clásica", "Compacto", "Tarjetas", "Minimalista",
                    "Angular oscuro (inspirado en Poweramp)", "Cristal (inspirado en Stellio)",
                    "Tonal suave (inspirado en Symfonium)")
                showChoiceSheet("Estilo de menú", null, estilos, prefs.getInt("estilo_menu", 0)) { i ->
                    prefs.edit().putInt("estilo_menu", i).apply(); showSettings()
                }
            }
            .item("🏠", "Estilo de inicio", "Hoja, compacto, tarjetas o minimalista",
                trailing = listOf("Hoja", "Compacto", "Tarjetas", "Minimalista")[prefs.getInt("inicio_estilo", 0).coerceIn(0, 3)]) {
                showHomeCustomize()
            }
            .item("🗂", "Organización de biblioteca", null,
                trailing = listOf("Lista", "Compacta", "Portadas grandes", "Solo texto")[prefs.getInt("estilo_biblioteca", 0).coerceIn(0, 3)]) {
                val estilos = listOf("Lista", "Compacta", "Portadas grandes", "Solo texto")
                showChoiceSheet("Organización de biblioteca", "Cómo se ven las canciones en las listas",
                    estilos, prefs.getInt("estilo_biblioteca", 0)) { i ->
                    prefs.edit().putInt("estilo_biblioteca", i).apply(); refresh(); showSettings()
                }
            }
            .item("↕", "Orden de canciones", null,
                trailing = (prefs.getString("orden", "TITULO") ?: "TITULO").lowercase()) {
                val ordenes = listOf("TITULO", "ARTISTA", "ALBUM", "ANO", "DURACION", "GENERO", "CARPETA", "RECIENTE", "TAMANO")
                val etiquetas = listOf("Título", "Artista", "Álbum", "Año", "Duración", "Género", "Carpeta", "Recientes", "Tamaño")
                showChoiceSheet("Orden de canciones", null, etiquetas,
                    ordenes.indexOf(prefs.getString("orden", "TITULO"))) { i ->
                    prefs.edit().putString("orden", ordenes[i]).apply(); refresh(); showSettings()
                }
            }
            .item("🔠", "Letra grande", "La pantalla se reinicia para aplicarla",
                trailing = if (prefs.getBoolean("letra_grande", false)) "Sí" else "No") {
                prefs.edit().putBoolean("letra_grande", !prefs.getBoolean("letra_grande", false)).apply(); recreate()
            }
            .section("Inicio")
            .item("🏠", "Pantalla inicial", "Queda para la próxima vez que abras la app", trailing = inicial.lowercase()) {
                val pantallas = listOf("INICIO", "CATEGORIAS", "BUSCAR", "AJUSTES")
                showChoiceSheet("Pantalla inicial", "Queda para la próxima vez que abras la app",
                    pantallas.map { it.lowercase().replaceFirstChar { c -> c.uppercase() } }, pantallas.indexOf(inicial)) { i ->
                    prefs.edit().putString("pantalla_inicial", pantallas[i]).apply()
                    toast("Queda para la próxima vez que abras la app")
                }
            }
            .item("👋", "Nombre del saludo", null, trailing = nombre) {
                val input = EditText(this).apply { setText(nombre); hint = "Tu nombre" }
                dlg().setTitle("Nombre del saludo").setView(input)
                    .setPositiveButton("Guardar") { _, _ ->
                        prefs.edit().putString("nombre", input.text.toString().trim()).apply(); refresh()
                    }.setNegativeButton("Cancelar", null).show()
            }
            .section("Sonido")
            .item("🎚", "Ecualizador y efectos", null,
                trailing = if (prefs.getBoolean("eq_enabled", false)) "Activado" else "Apagado") { showEqualizer() }
            .item("▶", "Reproducción", "Crossfade, velocidad, fundidos") { showPlaybackSettings() }
            .item("🎚", "Ecualizador por género", null,
                trailing = if (prefs.getBoolean("eq_genero_on", false)) "Activado" else "Apagado") { showGenreEq() }
            .item("🎵", "Ecualizador por canción", "Manten presionada una canción para asignarlo",
                trailing = if (prefs.getBoolean("eq_cancion_on", true)) "Activado" else "Apagado") { showSongEqList() }
            .section("Mantenimiento")
            .item("🔄", "Refrescar biblioteca") { loadLibrary(); toast("Refrescando biblioteca 🔄") }
            .item("🧹", "Borrar caché", "Tus listas, favoritos y ajustes no se borran") { askClearCache() }
            .show()
    }


    private fun lyricsKey(track: Track): String =
        "letra_" + Integer.toHexString(track.uri.hashCode())


    // ---------- perfiles de audífonos (solo si Brandon elige) ----------
    private data class HeadphoneProfile(val name: String, val desc: String,
                                        val curve: FloatArray, val bass: Int, val virt: Int)

    /** Curvas suaves propias por marca/estilo. No son mediciones de laboratorio:
     *  adaptan el EQ de 10 bandas + graves/espacial, y solo al elegirlas. */
    private val headphoneProfiles = listOf(
        HeadphoneProfile("Sony · graves suaves", "Calienta graves sin tapar voces",
            floatArrayOf(3f,3f,2f,1f,0f,0f,0f,1f,1f,0f), 350, 150),
        HeadphoneProfile("JBL · graves presentes", "Refuerza abajo y da brillo arriba",
            floatArrayOf(2f,2f,1f,0f,0f,1f,1f,2f,2f,1f), 300, 200),
        HeadphoneProfile("Bose · cálido equilibrado", "Suave, sin agudos que cansen",
            floatArrayOf(2f,2f,1f,1f,0f,0f,0f,0f,-1f,-1f), 250, 250),
        HeadphoneProfile("Beats · graves fuertes", "Para quien quiere pegada abajo",
            floatArrayOf(4f,4f,3f,1f,-1f,0f,1f,2f,2f,1f), 500, 100),
        HeadphoneProfile("Sennheiser · detalle", "Voces e instrumentos más claros",
            floatArrayOf(1f,1f,0f,0f,1f,2f,2f,2f,1f,1f), 100, 200),
        HeadphoneProfile("Audio-Technica · voces", "Medios al frente, agudos controlados",
            floatArrayOf(0f,0f,0f,1f,2f,2f,1f,1f,0f,-1f), 50, 150),
        HeadphoneProfile("Apple AirPods", "Equilibra graves y da aire arriba",
            floatArrayOf(2f,2f,1f,0f,0f,1f,1f,2f,2f,2f), 200, 300),
        HeadphoneProfile("Samsung Galaxy Buds", "Graves con cuerpo, voces claras",
            floatArrayOf(3f,2f,1f,0f,1f,1f,1f,1f,1f,0f), 300, 200),
        HeadphoneProfile("Xiaomi / Redmi Buds", "Quita exceso de graves, sube claridad",
            floatArrayOf(-1f,-1f,0f,0f,1f,2f,2f,1f,0f,-1f), 100, 150),
        HeadphoneProfile("realme Buds", "Menos boom, más voz y detalle",
            floatArrayOf(-1f,0f,0f,0f,1f,2f,1f,1f,1f,0f), 100, 150),
        HeadphoneProfile("In-ear genéricos", "Corrige graves flojos y agudos ásperos",
            floatArrayOf(3f,3f,2f,0f,0f,1f,1f,0f,-2f,-2f), 350, 100),
        HeadphoneProfile("Diadema genérica", "Escena amplia, graves con control",
            floatArrayOf(2f,2f,1f,0f,0f,0f,1f,1f,2f,1f), 200, 350),
        HeadphoneProfile("Estilo · Equilibrado", "Plano con un toque de graves",
            floatArrayOf(1f,1f,0f,0f,0f,0f,0f,0f,0f,0f), 100, 100),
        HeadphoneProfile("Estilo · Voces claras", "Para podcasts y canciones con letra",
            floatArrayOf(-2f,-1f,0f,1f,3f,3f,2f,1f,0f,-1f), 0, 100),
        HeadphoneProfile("Estilo · Graves potentes", "Electrónica, reguetón, metal pesado",
            floatArrayOf(5f,5f,4f,2f,0f,0f,1f,2f,3f,2f), 600, 100),
        HeadphoneProfile("Estilo · Agudos suaves", "Sin fatiga en escuchas largas",
            floatArrayOf(2f,2f,1f,0f,0f,0f,-1f,-2f,-3f,-4f), 200, 150),
        HeadphoneProfile("Estilo · Brillante", "Detalle y aire en platillos",
            floatArrayOf(1f,1f,0f,0f,0f,1f,2f,3f,4f,3f), 100, 250)
    )

    private fun showHeadphoneProfiles() {
        val actual = prefs.getString("audifonos_perfil", null)
        val menu = sheet().title("🎧 Perfil de audífonos",
            "Solo se aplica si eliges uno. Tu EQ no se toca solo.")
            .item("🚫", "Ninguno", "No aplicar perfil (tu EQ queda como está)",
                trailing = if (actual == null) "✓" else null) {
                prefs.edit().remove("audifonos_perfil").apply()
                toast("Sin perfil de audífonos; tu EQ no cambió")
                if (findViewById<View>(R.id.panelEcualizador).visibility == View.VISIBLE) buildEqualizerPanel()
            }
        for (perfil in headphoneProfiles) {
            menu.item("🎧", perfil.name, perfil.desc,
                trailing = if (actual == perfil.name) "✓" else null) {
                applyHeadphoneProfile(perfil)
            }
        }
        menu.section("Automático")
        menu.toggle("🔄", "Cambiar solo al conectar", "Aplica el perfil que asociaste a esos audífonos",
            checked = prefs.getBoolean("perfil_auto", true)) { on -> prefs.edit().putBoolean("perfil_auto", on).apply() }
        val disp = audifonoActual
        if (disp != null && actual != null) {
            menu.item("🔗", "Usar “$actual” con “$disp”", "Se aplicará cada vez que se conecten") {
                if (Build.VERSION.SDK_INT >= 31 && ContextCompat.checkSelfPermission(this, "android.permission.BLUETOOTH_CONNECT") != PackageManager.PERMISSION_GRANTED)
                    pedirBluetooth.launch("android.permission.BLUETOOTH_CONNECT")
                val m = perfilesPorDispositivo(); m.put(disp, actual)
                prefs.edit().putString("perfil_dispositivo", m.toString()).apply()
                toast("Listo: $disp usará $actual")
            }
        } else {
            menu.item("🔗", "Asociar perfil a unos audífonos", "Conéctalos, elige un perfil arriba y vuelve aquí") { }
        }
        if (perfilesPorDispositivo().length() > 0) menu.item("🧹", "Quitar asociaciones", "Olvida los audífonos guardados", danger = true) {
            prefs.edit().remove("perfil_dispositivo").apply(); toast("Asociaciones borradas")
        }
        menu.show()
    }

    // ---------- audífonos: perfil automático por dispositivo ----------
    private var audifonoActual: String? = null
    private val pedirBluetooth = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun perfilesPorDispositivo(): org.json.JSONObject =
        runCatching { org.json.JSONObject(prefs.getString("perfil_dispositivo", "{}") ?: "{}") }.getOrDefault(org.json.JSONObject())

    private fun nombreDispositivo(d: android.media.AudioDeviceInfo): String =
        d.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Audífonos"

    private val tiposAudifono = setOf(
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 26 /* BLE headset */,
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
        android.media.AudioDeviceInfo.TYPE_USB_HEADSET)

    private val audioCb = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) {
            val d = added.firstOrNull { it.isSink && it.type in tiposAudifono } ?: return
            val nombre = nombreDispositivo(d)
            audifonoActual = nombre
            if (!prefs.getBoolean("perfil_auto", true)) return
            val btKey = "total_eq_bt_" + Integer.toHexString(nombre.hashCode())
            if (aplicarEqGuardado(prefs.getString(btKey, null))) {
                toast("EQ Bluetooth de $nombre aplicado solo 🎧"); return
            }
            if (prefs.getBoolean("eq_salida_auto", false)) {
                val salida = if (d.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || d.type == 26)
                    "bluetooth" else "cable"
                if (aplicarEqGuardado(prefs.getString("pro_eq_$salida", null))) {
                    toast("EQ de salida aplicado solo 🔊"); return
                }
            }
            val perfil = perfilesPorDispositivo().optString(nombre, "").let { n -> headphoneProfiles.firstOrNull { it.name == n } } ?: return
            applyHeadphoneProfile(perfil)
        }
        override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>) {
            if (removed.any { it.isSink && nombreDispositivo(it) == audifonoActual }) audifonoActual = null
        }
    }

    // ---------- scrobble ListenBrainz + Last.fm (opcional, solo con tu cuenta) ----------
    private var scrobUri: String? = null
    private var scrobMs = 0L
    private var scrobSent = false
    private var scrobStart = 0L
    private var nowPlayingUri: String? = null

    private fun lastFmReady(): Boolean = prefs.getBoolean("lastfm_on", false) &&
        !prefs.getString("lastfm_api_key", "").isNullOrBlank() &&
        !prefs.getString("lastfm_shared_secret", "").isNullOrBlank() &&
        !prefs.getString("lastfm_session_secret", "").isNullOrBlank()

    private fun scrobbleTick(deltaMs: Long = 500L) {
        val lb = prefs.getBoolean("lb_on", false)
        val lfm = lastFmReady()
        if (!lb && !lfm) return
        val t = PlayerController.current ?: return
        if (t.isRadio || t.isVideo || t.artist.isBlank()) return
        if (t.uri != scrobUri) {
            scrobUri = t.uri; scrobMs = 0L; scrobSent = false
            scrobStart = System.currentTimeMillis() / 1000
            if (lfm && nowPlayingUri != t.uri) { nowPlayingUri = t.uri; enviarLastFmNowPlaying(t) }
        }
        scrobMs += deltaMs
        // Regla Last.fm/ListenBrainz: mitad de la canción o 4 minutos, mínimo 30 s.
        val need = if (t.durationMs > 0) minOf(t.durationMs / 2, 240_000L).coerceAtLeast(30_000L) else 60_000L
        if (!scrobSent && scrobMs >= need) {
            scrobSent = true
            if (lb) enviarListen(t, scrobStart)
            if (lfm) enviarLastFmScrobble(t, scrobStart)
        }
    }

    private fun enviarListen(t: Track, ts: Long) {
        val token = prefs.getString("lb_token", "")?.trim().orEmpty()
        if (token.isBlank()) return
        val meta = org.json.JSONObject().put("artist_name", t.artist).put("track_name", t.title)
        if (t.album.isNotBlank()) meta.put("release_name", t.album)
        val nuevo = org.json.JSONObject().put("listened_at", ts).put("track_metadata", meta)
        Thread {
            val lista = org.json.JSONArray()
            runCatching { org.json.JSONArray(prefs.getString("lb_pendientes", "[]")) }.getOrNull()?.let { a ->
                for (i in 0 until a.length()) lista.put(a.get(i))
            }
            lista.put(nuevo)
            val ok = runCatching {
                val c = java.net.URL("https://api.listenbrainz.org/1/submit-listens").openConnection() as java.net.HttpURLConnection
                c.requestMethod = "POST"; c.connectTimeout = 10000; c.readTimeout = 10000; c.doOutput = true
                c.setRequestProperty("Authorization", "Token $token"); c.setRequestProperty("Content-Type", "application/json")
                val body = org.json.JSONObject().put("listen_type", if (lista.length() > 1) "import" else "single").put("payload", lista)
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = c.responseCode; c.disconnect(); code in 200..299
            }.getOrDefault(false)
            val guardar = if (ok) org.json.JSONArray() else org.json.JSONArray().also { out ->
                val desde = maxOf(0, lista.length() - 200); for (i in desde until lista.length()) out.put(lista.get(i))
            }
            prefs.edit().putString("lb_pendientes", guardar.toString()).apply()
        }.start()
    }

    private fun showListenBrainz() {
        val campo = android.widget.EditText(this).apply {
            hint = "Token de usuario"; setSingleLine(); setText(prefs.getString("lb_token", ""))
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        dlg().setTitle("📡 Scrobble a ListenBrainz")
            .setMessage("Pega tu token de usuario (listenbrainz.org → Ajustes). Se guarda solo en este teléfono y solo se envía a api.listenbrainz.org: artista, título y álbum de lo que escuchas. Cuenta cuando oyes la mitad de la canción.")
            .setView(campo)
            .setPositiveButton("Guardar y activar") { _, _ ->
                val tk = campo.text.toString().trim()
                prefs.edit().putString("lb_token", tk).putBoolean("lb_on", tk.isNotBlank()).apply()
                toast(if (tk.isNotBlank()) "Scrobble activado" else "Pega un token para activarlo")
            }
            .setNeutralButton("Desactivar") { _, _ -> prefs.edit().putBoolean("lb_on", false).apply(); toast("Scrobble apagado") }
            .setNegativeButton("Cancelar", null).show()
    }

    // ----- Last.fm: API key/secret propios del usuario (last.fm/api/account/create),
    // autorización en el navegador de last.fm; la contraseña nunca entra a la app.
    // La clave de sesión y el secret quedan solo en el teléfono y fuera de copia/sync.
    private fun lastFmSign(params: Map<String, String>, secret: String): String {
        val base = params.toSortedMap().entries.joinToString("") { it.key + it.value } + secret
        val md = java.security.MessageDigest.getInstance("MD5")
        return md.digest(base.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    /** POST firmado a ws.audioscrobbler.com; devuelve JSON o null. Solo en hilo de fondo. */
    private fun lastFmPost(params: Map<String, String>): org.json.JSONObject? {
        val key = prefs.getString("lastfm_api_key", "")?.trim().orEmpty()
        val secret = prefs.getString("lastfm_shared_secret", "")?.trim().orEmpty()
        if (key.isBlank() || secret.isBlank()) return null
        val all = params.toMutableMap()
        all["api_key"] = key
        all["api_sig"] = lastFmSign(all, secret)
        all["format"] = "json"
        return runCatching {
            val c = java.net.URL("https://ws.audioscrobbler.com/2.0/").openConnection() as java.net.HttpURLConnection
            c.requestMethod = "POST"; c.connectTimeout = 10000; c.readTimeout = 10000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.setRequestProperty("User-Agent", "TuMusicFlow/1.21")
            val body = all.entries.joinToString("&") {
                java.net.URLEncoder.encode(it.key, "UTF-8") + "=" + java.net.URLEncoder.encode(it.value, "UTF-8")
            }
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
            val text = com.zakponeck.tumusicflow.data.TextoLimitado.leerOEmpty(stream, 200_000)
            c.disconnect()
            if (text.isBlank()) null else org.json.JSONObject(text)
        }.getOrNull()
    }

    private fun enviarLastFmNowPlaying(t: Track) {
        val sk = prefs.getString("lastfm_session_secret", "")?.trim().orEmpty()
        if (sk.isBlank()) return
        Thread {
            val p = mutableMapOf("method" to "track.updateNowPlaying", "sk" to sk,
                "artist" to t.artist, "track" to t.title)
            if (t.album.isNotBlank()) p["album"] = t.album
            if (t.durationMs > 0) p["duration"] = (t.durationMs / 1000).toString()
            lastFmPost(p)
        }.start()
    }

    private fun enviarLastFmScrobble(t: Track, ts: Long) {
        val nuevo = org.json.JSONObject().put("artist", t.artist).put("track", t.title)
            .put("album", t.album).put("ts", ts).put("duration", t.durationMs / 1000)
        Thread {
            val lista = mutableListOf<org.json.JSONObject>()
            runCatching { org.json.JSONArray(prefs.getString("lastfm_pendientes", "[]")) }.getOrNull()?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { lista += it }
            }
            lista += nuevo
            val sk = prefs.getString("lastfm_session_secret", "")?.trim().orEmpty()
            var enviados = 0
            if (sk.isNotBlank()) {
                // Last.fm acepta hasta 50 scrobbles por petición.
                for (lote in lista.chunked(50)) {
                    val p = mutableMapOf("method" to "track.scrobble", "sk" to sk)
                    lote.forEachIndexed { i, o ->
                        p["artist[$i]"] = o.optString("artist")
                        p["track[$i]"] = o.optString("track")
                        p["timestamp[$i]"] = o.optLong("ts").toString()
                        if (o.optString("album").isNotBlank()) p["album[$i]"] = o.optString("album")
                        if (o.optLong("duration") > 0) p["duration[$i]"] = o.optLong("duration").toString()
                    }
                    val r = lastFmPost(p)
                    if (r != null && !r.has("error")) enviados += lote.size else break
                }
            }
            val quedan = lista.drop(enviados).takeLast(200)
            val arr = org.json.JSONArray(); quedan.forEach { arr.put(it) }
            prefs.edit().putString("lastfm_pendientes", arr.toString()).apply()
        }.start()
    }

    private fun showLastFm() {
        val p = palette()
        val col = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        fun campo(hint: String, valor: String?, secreto: Boolean = false) = android.widget.EditText(this).apply {
            this.hint = hint; setSingleLine(); setText(valor ?: "")
            if (secreto) inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(p.text); setHintTextColor(p.soft)
        }
        val fKey = campo("API key de tu app en Last.fm", prefs.getString("lastfm_api_key", ""))
        val fSecret = campo("Shared secret de tu app", prefs.getString("lastfm_shared_secret", ""), secreto = true)
        val usuario = prefs.getString("lastfm_user", "").orEmpty()
        val pendientes = runCatching {
            org.json.JSONArray(prefs.getString("lastfm_pendientes", "[]")).length()
        }.getOrDefault(0)
        val estado = TextView(this).apply {
            text = when {
                lastFmReady() -> "Activo${if (usuario.isNotBlank()) " como $usuario" else ""}" +
                    if (pendientes > 0) " · $pendientes scrobble(s) en espera" else ""
                !prefs.getString("lastfm_session_secret", "").isNullOrBlank() -> "Sesión guardada, scrobble apagado"
                !prefs.getString("lastfm_auth_token", "").isNullOrBlank() ->
                    "Autorización empezada: aprueba en last.fm y toca «Ya autoricé»"
                else -> "Sin conectar"
            }
            setTextColor(p.soft); textSize = 13f; setPadding(0, dp(8), 0, dp(4))
        }
        col.addView(estado); col.addView(fKey); col.addView(fSecret)
        col.addView(TextView(this).apply {
            text = "Last.fm pide una API key propia (gratis, sin tarjeta): last.fm/api/account/create. " +
                "Pega aquí key y secret, toca «Autorizar en last.fm» y aprueba en tu navegador; " +
                "tu contraseña nunca entra a la app. Key, secret y sesión quedan solo en este " +
                "teléfono y fuera de la copia/sync. Solo se envía artista, título, álbum y hora."
            setTextColor(p.soft); textSize = 12f; setPadding(0, dp(8), 0, dp(4))
        })
        fun guardarCampos(): Boolean {
            val k = fKey.text.toString().trim(); val sec = fSecret.text.toString().trim()
            if (k.isBlank() || sec.isBlank()) { toast("Pega API key y shared secret primero"); return false }
            prefs.edit().putString("lastfm_api_key", k).putString("lastfm_shared_secret", sec).apply()
            return true
        }
        val dlgRef = arrayOfNulls<AlertDialog>(1)
        fun boton(texto: String, accion: () -> Unit) = Button(this).apply {
            text = texto; textSize = 13f; setBackgroundResource(R.drawable.bg_chip)
            backgroundTintList = android.content.res.ColorStateList.valueOf(p.surface); setTextColor(p.text)
            setOnClickListener { accion() }
            layoutParams = android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8) }
        }
        col.addView(boton("1 · Autorizar en last.fm") {
            if (!guardarCampos()) return@boton
            toast("Pidiendo autorización a Last.fm…")
            Thread {
                val r = lastFmPost(mapOf("method" to "auth.getToken"))
                val token = r?.optString("token").orEmpty()
                runOnUiThread {
                    if (token.isBlank()) {
                        toast("Last.fm no dio token: revisa key/secret" +
                            (r?.optString("message")?.let { " ($it)" } ?: ""))
                    } else {
                        prefs.edit().putString("lastfm_auth_token", token).apply()
                        val url = "https://www.last.fm/api/auth/?api_key=" +
                            java.net.URLEncoder.encode(prefs.getString("lastfm_api_key", ""), "UTF-8") +
                            "&token=" + java.net.URLEncoder.encode(token, "UTF-8")
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            .onFailure { toast("No pude abrir el navegador") }
                        toast("Aprueba en last.fm y vuelve: toca «2 · Ya autoricé»")
                    }
                }
            }.start()
        })
        col.addView(boton("2 · Ya autoricé, conectar") {
            if (!guardarCampos()) return@boton
            val token = prefs.getString("lastfm_auth_token", "")?.trim().orEmpty()
            if (token.isBlank()) { toast("Primero toca «1 · Autorizar en last.fm»"); return@boton }
            Thread {
                val r = lastFmPost(mapOf("method" to "auth.getSession", "token" to token))
                val sesion = r?.optJSONObject("session")
                val sk = sesion?.optString("key").orEmpty()
                val nombre = sesion?.optString("name").orEmpty()
                runOnUiThread {
                    if (sk.isBlank()) {
                        toast("Aún no hay sesión: aprueba en last.fm y reintenta" +
                            (r?.optString("message")?.let { " ($it)" } ?: ""))
                    } else {
                        prefs.edit().putString("lastfm_session_secret", sk)
                            .putString("lastfm_user", nombre)
                            .putBoolean("lastfm_on", true).remove("lastfm_auth_token").apply()
                        toast("Last.fm conectado${if (nombre.isNotBlank()) " como $nombre" else ""} 📻")
                        dlgRef[0]?.dismiss(); trasCerrar { showLastFm() }
                    }
                }
            }.start()
        })
        col.addView(boton(if (prefs.getBoolean("lastfm_on", false)) "Apagar scrobble" else "Encender scrobble") {
            val on = !prefs.getBoolean("lastfm_on", false)
            prefs.edit().putBoolean("lastfm_on", on).apply()
            toast(if (on) "Scrobble Last.fm encendido" else "Scrobble Last.fm apagado")
            dlgRef[0]?.dismiss(); trasCerrar { showLastFm() }
        })
        col.addView(boton("Borrar key, secret y sesión") {
            prefs.edit().remove("lastfm_api_key").remove("lastfm_shared_secret")
                .remove("lastfm_session_secret").remove("lastfm_auth_token")
                .remove("lastfm_user").putBoolean("lastfm_on", false).apply()
            toast("Last.fm desconectado y datos borrados")
            dlgRef[0]?.dismiss()
        })
        dlgRef[0] = dlg().setTitle("📻 Scrobble a Last.fm")
            .setView(ScrollView(this).apply { addView(col) })
            .setNegativeButton("Cerrar", null).show()
    }

    private fun applyHeadphoneProfile(perfil: HeadphoneProfile) {
        // Preamp -2 dB: la curva suma graves/agudos sin saturar (protección sigue activa).
        saveEq10(true, -2f, perfil.curve.copyOf(), "🎧 " + perfil.name)
        prefs.edit().putString("audifonos_perfil", perfil.name)
            .putInt("eq_bass", perfil.bass).putInt("eq_virt", perfil.virt).apply()
        PlayerController.applyAudioFx(perfil.bass, perfil.virt,
            prefs.getInt("eq_reverb", 0), prefs.getInt("eq_reverb_cantidad", 50))
        if (findViewById<View>(R.id.panelEcualizador).visibility == View.VISIBLE) buildEqualizerPanel()
        toast("🎧 Perfil ${perfil.name} aplicado a tu EQ")
    }

    // ---------- letra intuitiva sobre portada/pantalla ----------
    private fun updateLyricsOverlay() {
        if (!::letrasOverlay.isInitialized || !::panelGrande.isInitialized) return
        val modo = prefs.getString("letras_modo", "portada") ?: "portada"
        val track = PlayerController.current
        if (modo == "apagada" || panelGrande.visibility != View.VISIBLE ||
            track == null || track.isRadio || track.isVideo) {
            letrasOverlay.visibility = View.GONE; return
        }
        if (overlayUri != track.uri) {
            // OFFLINE Y MANUAL: solo letra ya importada/guardada en la app.
            // Nunca se busca .lrc automáticamente ni en internet al cambiar canción.
            overlayLines = emptyList(); overlayLastText = ""
            val saved = prefs.getString(lyricsKey(track), null)
            if (!saved.isNullOrBlank()) overlayLines = Lyrics.parse(saved)
            overlayUri = track.uri; overlayLoadingUri = null
        }
        if (overlayLines.isEmpty()) { letrasOverlay.visibility = View.GONE; return }
        val pantalla = modo == "pantalla"
        val lp = letrasOverlay.layoutParams as android.widget.FrameLayout.LayoutParams
        val wantH = if (pantalla) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
        val wantG = if (pantalla) android.view.Gravity.CENTER else android.view.Gravity.BOTTOM
        if (lp.height != wantH || lp.gravity != wantG) {
            lp.height = wantH; lp.gravity = wantG; letrasOverlay.layoutParams = lp
        }
        val fondoLetras = if (pantalla) 0xB3000000.toInt() else 0x99000000.toInt()
        if (letrasOverlay.background == null ||
            (letrasOverlay.background as? android.graphics.drawable.ColorDrawable)?.color != fondoLetras) {
            letrasOverlay.setBackgroundColor(fondoLetras)
        }
        if (letrasOverlay.gravity != android.view.Gravity.CENTER) {
            letrasOverlay.gravity = android.view.Gravity.CENTER
        }
        val baseSize = prefs.getFloat("lyrics_size", 17f).coerceIn(14f, 24f)
        val tamanoLetras = if (pantalla) baseSize + 5f else baseSize
        if (kotlin.math.abs(letrasOverlay.textSize - tamanoLetras * resources.displayMetrics.scaledDensity) > 0.01f) {
            letrasOverlay.textSize = tamanoLetras
        }
        val tipoLetras = appTypeface(prefs.getBoolean("lyrics_bold", false))
        if (letrasOverlay.typeface !== tipoLetras) letrasOverlay.typeface = tipoLetras
        val lines = overlayLines
        val pos = PlayerController.positionMs.toLong()
        val idx = if (Lyrics.isSynchronized(lines)) {
            lines.indexOfLast { it.timeMs <= pos }.coerceAtLeast(0)
        } else {
            val dur = PlayerController.durationMs.coerceAtLeast(1)
            ((pos.toFloat() / dur) * lines.size).toInt().coerceIn(0, lines.lastIndex)
        }
        val palabraIdx = lines[idx].words.indexOfLast { it.timeMs <= pos }
        val claveLetra = track.uri + "|" + modo + "|" + idx + "|" + palabraIdx + "|" + playerAccent()
        letrasOverlay.visibility = View.VISIBLE
        if (claveLetra == overlayLastText) return
        val texto: CharSequence = run {
                val prev = lines.getOrNull(idx - 1)?.text.orEmpty()
                val cur = lines[idx].text
                val next = lines.getOrNull(idx + 1)?.text.orEmpty()
                val full = listOf(prev, cur, next).filter { it.isNotBlank() }.joinToString("\n")
                val start = full.indexOf(cur)
                val line = lines[idx]
                val wordIdx = palabraIdx
                SpannableString(full).apply {
                    if (start >= 0 && wordIdx >= 0) {
                        // Karaoke offline: palabra actual del enhanced .lrc local.
                        var searchFrom = start
                        line.words.forEachIndexed { wi, w ->
                            val at = full.indexOf(w.text, searchFrom)
                            if (at >= 0) {
                                if (wi <= wordIdx) setSpan(ForegroundColorSpan(playerAccent()), at, at + w.text.length,
                                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                if (wi == wordIdx) {
                                    setSpan(StyleSpan(Typeface.BOLD), at, at + w.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    setSpan(android.text.style.RelativeSizeSpan(1.25f), at, at + w.text.length,
                                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    setSpan(android.text.style.BackgroundColorSpan(0x5533B5E5), at, at + w.text.length,
                                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                                searchFrom = at + w.text.length
                            }
                        }
                    } else if (start >= 0) {
                        setSpan(StyleSpan(Typeface.BOLD), start, start + cur.length,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(android.text.style.RelativeSizeSpan(1.18f), start, start + cur.length,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(ForegroundColorSpan(playerAccent()), start, start + cur.length,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
        }
        overlayLastText = claveLetra
        letrasOverlay.text = texto
    }

    /**
     * Letra SOLO offline y manual: guardada/importada, o buscar .lrc en el
     * teléfono únicamente cuando Brandon toca la opción. Nunca automático,
     * nunca internet.
     */
    private fun showLyrics(track: Track) {
        if (track.isRadio || track.isVideo) { toast("La letra local es para canciones del teléfono"); return }
        val saved = prefs.getString(lyricsKey(track), null)
        if (!saved.isNullOrBlank()) { showLyricsDialog(track, saved, "guardada offline en la app"); return }
        dlg().setTitle("🎤 Letra offline")
            .setMessage("Esta canción no tiene letra guardada.\n\n" +
                if (prefs.getBoolean("letras_comunidad_on", false))
                    "Comunidad LRCLIB está activada por ti: solo busca si tocas el botón y guarda offline. También puedes importar un .lrc local."
                else "Tu Music Flow no busca letras solo ni en internet. Puedes importar un .lrc o buscar manualmente un .lrc ya guardado en tu teléfono.")
            .setNegativeButton("Cerrar", null)
            .setNeutralButton(if (prefs.getBoolean("letras_comunidad_on", false)) "LRCLIB comunidad" else "Buscar .lrc en teléfono") { _, _ ->
                if (prefs.getBoolean("letras_comunidad_on", false)) buscarLetraComunidad(track) else buscarLrcManual(track)
            }
            .setPositiveButton("Importar .lrc") { _, _ ->
                pendienteLetra = track
                importLyrics.launch(arrayOf("*/*"))
            }.show()
    }

    private var buscandoDatosOnline = false
    private fun buscarDatosOnline(track: Track) {
        if (buscandoDatosOnline) { toast("Ya estoy buscando datos…"); return }
        buscandoDatosOnline = true
        toast("Buscando en MusicBrainz…")
        Thread {
            val res = OnlineApi.musicBrainz(track.title, track.artist)
            runOnUiThread {
                buscandoDatosOnline = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (res.isEmpty()) { toast("No encontré datos para esta canción"); return@runOnUiThread }
                val sh = sheet().title("🌐 Datos encontrados", "Elige el que coincide con tu canción")
                res.forEach { r ->
                    sh.item("🎵", r.title, listOf(r.artist, r.album, if (r.year > 0) r.year.toString() else "").filter { it.isNotBlank() }.joinToString(" · ")) { aplicarDatosOnline(track, r) }
                }
                sh.show()
            }
        }.start()
    }

    private fun aplicarDatosOnline(track: Track, r: OnlineApi.Mb) {
        val sh = sheet().title(r.title, listOf(r.artist, r.album).filter { it.isNotBlank() }.joinToString(" · "))
        if (!track.isCloud) sh.item("🏷", "Aplicar etiquetas", "Título, artista, álbum y año (Android pedirá permiso)") {
            if (necesitaPin()) { pedirPin { aplicarDatosOnline(track, r) }; return@item }
            val sep = "\u001f"
            requestWrite(track, "etiquetas", listOf(r.title, r.artist.ifBlank { track.artist }, r.album.ifBlank { track.album },
                if (r.year > 0) r.year.toString() else (if (track.year > 0) track.year.toString() else ""), track.genre).joinToString(sep))
        }
        if (r.releaseId.isNotBlank()) sh.item("🖼", "Descargar carátula", "Cover Art Archive; queda como carátula personalizada") {
            toast("Descargando carátula…")
            Thread {
                val bytes = OnlineApi.cover(r.releaseId)
                val ok = bytes != null && bytes.size >= 1000 &&
                    runCatching { ArtworkLoader.overrideFile(this, track).writeBytes(bytes) }.isSuccess
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (bytes == null || bytes.size < 1000) { toast("Ese disco no tiene carátula disponible"); return@runOnUiThread }
                    if (!ok) { toast("No pude guardar la carátula"); return@runOnUiThread }
                    ArtworkLoader.clearFor(track); ultimoUriPortada = null; refresh(); updatePlayerUi()
                    toast("Carátula guardada 🖼")
                }
            }.start()
        }
        sh.show()
    }

    /** Búsqueda local de .lrc: solo por toque explícito del usuario. */
    private fun buscarLrcManual(track: Track) {
        toast("Buscando .lrc en tu teléfono…")
        Thread {
            val found = Lyrics.findLocal(this, track)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (!found.isNullOrBlank()) {
                    prefs.edit().putString(lyricsKey(track), found.take(200_000)).apply()
                    if (overlayUri == track.uri) { overlayUri = null; overlayLines = emptyList(); overlayLastText = "" }
                    showLyricsDialog(track, found, "archivo .lrc local, guardada offline")
                } else {
                    dlg().setTitle("🎤 Letra offline")
                        .setMessage("No encontré un .lrc para “${track.title}” en tu teléfono.\n\n" +
                            "Puedes importarlo y queda guardado solo para esta canción, sin internet.")
                        .setNegativeButton("Cerrar", null)
                        .setPositiveButton("Importar .lrc") { _, _ ->
                            pendienteLetra = track
                            importLyrics.launch(arrayOf("*/*"))
                        }.show()
                }
            }
        }.start()
    }

    private fun showLyricsDialog(track: Track, raw: String, source: String) {
        val lines = Lyrics.parse(raw)
        if (lines.isEmpty()) { toast("Esa letra no traía líneas válidas"); return }
        val synced = Lyrics.isSynchronized(lines)
        val p = palette()
        val textView = TextView(this).apply {
            textSize = prefs.getFloat("lyrics_size", 17f)
            setTextColor(when (prefs.getString("lyrics_color", "texto")) {
                "acento" -> p.accent; "suave" -> p.soft; else -> p.text
            })
            gravity = when (prefs.getString("lyrics_align", "izquierda")) {
                "centro" -> android.view.Gravity.CENTER; "derecha" -> android.view.Gravity.END
                else -> android.view.Gravity.START
            }
            typeface = appTypeface(prefs.getBoolean("lyrics_bold", false))
            setBackgroundColor(when (prefs.getString("lyrics_bg", "superficie")) {
                "fondo" -> p.bg; "negro" -> Color.BLACK; else -> p.surface
            })
            setPadding(dp(18), dp(12), dp(18), dp(18))
            setLineSpacing(0f, prefs.getFloat("lyrics_spacing", 1.35f))
        }
        val scroll = ScrollView(this).apply { addView(textView) }
        fun render() {
            if (!synced) {
                textView.text = lines.joinToString("\n") { it.text }
                return
            }
            val pos = if (PlayerController.current?.uri == track.uri) {
                PlayerController.positionMs.toLong()
            } else 0L
            val current = lines.indexOfLast { it.timeMs <= pos }
            val marker = prefs.getString("lyrics_marker", "▶") ?: "▶"
            textView.text = lines.mapIndexed { i, line ->
                if (i == current) "$marker ${line.text}" else "   ${line.text}"
            }.joinToString("\n")
            if (current >= 0) {
                val y = (current * dp(28) - dp(120)).coerceAtLeast(0)
                scroll.post { scroll.smoothScrollTo(0, y) }
            }
        }
        render()
        lateinit var dialog: AlertDialog
        val updater = object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                render()
                mainHandler.postDelayed(this, 500)
            }
        }
        val builderLetra = dlg().setTitle("🎤 ${track.title}")
            .setMessage(if (synced) "Letra sincronizada · $source" else "Letra completa · $source")
            .setView(scroll)
            .setNegativeButton("Cerrar", null)
            .setNeutralButton("Cambiar .lrc") { _, _ ->
                pendienteLetra = track
                importLyrics.launch(arrayOf("*/*"))
            }
            .setOnDismissListener { mainHandler.removeCallbacks(updater) }
        dialog = builderLetra.create()
        builderLetra.mostrar(dialog) { if (synced) mainHandler.post(updater) }
    }

    /** Estadísticas locales: conteos existentes + tiempo escuchado desde v1.1.0. */
    // ---------- v1.15.0: repetir tramo A–B, ahorro de batería, PIN ----------
    private var abA = -1
    private var abB = -1
    private var abUri: String? = null
    private var bateriaMs = 0L
    private var bateriaBaja = false
    private var pinHasta = 0L

    private fun abTick() {
        val t = PlayerController.current ?: return
        if (t.uri != abUri) { abUri = t.uri; abA = -1; abB = -1; return }
        if (abA >= 0 && abB > abA && PlayerController.isPlaying && PlayerController.positionMs >= abB) PlayerController.seekTo(abA)
    }

    private fun showAB() {
        val t = PlayerController.current
        if (t == null || t.isRadio) { toast("Primero reproduce una canción"); return }
        if (t.uri != abUri) { abA = -1; abB = -1 }
        abUri = t.uri
        val pos = PlayerController.positionMs
        val sh = sheet().title("🔁 Repetir un tramo", when {
            abA >= 0 && abB > abA -> "Repitiendo ${formatTime(abA.toLong())} → ${formatTime(abB.toLong())}"
            abA >= 0 -> "A en ${formatTime(abA.toLong())}; falta marcar B"
            else -> "Marca el inicio (A) y el final (B)"
        })
        sh.item("🅰", "Marcar A aquí", "ahora va en ${formatTime(pos.toLong())}") {
            if (PlayerController.current?.uri != t.uri) { toast("La canción cambió; abre el tramo otra vez"); return@item }
            abA = PlayerController.positionMs; if (abB <= abA) abB = -1
            PlayerController.setAB(t.uri, abA, abB); toast("A marcado"); showAB()
        }
        sh.item("🅱", "Marcar B aquí", "ahora va en ${formatTime(pos.toLong())}") {
            val ahora = PlayerController.positionMs
            if (PlayerController.current?.uri != t.uri) toast("La canción cambió; abre el tramo otra vez")
            else if (abA < 0 || ahora <= abA + 500) toast("Marca A antes y deja pasar unos segundos")
            else { abB = ahora; PlayerController.setAB(t.uri, abA, abB); PlayerController.seekTo(abA); toast("Repitiendo el tramo 🔁") }
        }
        if (abA >= 0) sh.item("🧹", "Quitar tramo", danger = true) { abA = -1; abB = -1; PlayerController.setAB(null, -1, -1); toast("Tramo quitado") }
        sh.show()
    }

    private fun ahorroActivo(): Boolean {
        if (!prefs.getBoolean("ahorro_bateria", false)) return false
        val ahora = System.currentTimeMillis()
        if (ahora - bateriaMs > 30_000) {
            bateriaMs = ahora
            runCatching {
                val bm = getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
                val nivel = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                bateriaBaja = nivel in 1..20 && !bm.isCharging
            }
        }
        return bateriaBaja
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** PIN con sal y PBKDF2; el formato viejo (SHA-256 pelón de la rama) se acepta y se migra al entrar. */
    private fun hashPin(pin: String): String {
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val spec = javax.crypto.spec.PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)
        val hash = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return "pbkdf2:${hex(salt)}:${hex(hash)}"
    }

    private fun pinCorrecto(pin: String): Boolean {
        val guardado = prefs.getString("pin_hash", null) ?: return false
        if (!guardado.startsWith("pbkdf2:")) {
            val viejo = hex(java.security.MessageDigest.getInstance("SHA-256").digest(("tmf:$pin").toByteArray()))
            val ok = java.security.MessageDigest.isEqual(viejo.toByteArray(), guardado.toByteArray())
            if (ok) prefs.edit().putString("pin_hash", hashPin(pin)).apply()
            return ok
        }
        val partes = guardado.split(":")
        if (partes.size != 3) return false
        return runCatching {
            val spec = javax.crypto.spec.PBEKeySpec(pin.toCharArray(), unhex(partes[1]), 120_000, 256)
            val hash = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            java.security.MessageDigest.isEqual(hash, unhex(partes[2]))
        }.getOrDefault(false)
    }

    private fun necesitaPin() =
        prefs.getString("pin_hash", null) != null && System.currentTimeMillis() > pinHasta

    private fun campoPin(hint: String) = android.widget.EditText(this).apply {
        this.hint = hint; setSingleLine()
        inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        setPadding(dp(20), dp(12), dp(20), dp(12))
    }

    private fun pedirPin(luego: () -> Unit) {
        val campo = campoPin("PIN")
        dlg().setTitle("🔒 PIN").setMessage("Escribe tu PIN para continuar").setView(campo)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Entrar") { _, _ ->
                if (pinCorrecto(campo.text.toString())) {
                    pinHasta = System.currentTimeMillis() + 5 * 60_000L; luego()
                } else toast("PIN incorrecto")
            }.show()
    }

    private fun configurarPin() {
        if (prefs.getString("pin_hash", null) != null) {
            dlg().setTitle("🔒 Bloqueo con PIN").setMessage("El PIN está activo. Es una protección dentro de la app: no impide desinstalarla ni borrar archivos desde otras apps.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Quitar PIN") { _, _ -> pedirPin { prefs.edit().remove("pin_hash").apply(); pinHasta = 0L; toast("PIN quitado") } }.show()
            return
        }
        val campo = campoPin("Nuevo PIN (4 a 8 números)")
        dlg().setTitle("🔒 Crear PIN").setMessage("Se pedirá para abrir Ajustes y para borrar, renombrar o mover archivos. Si lo olvidas, solo se quita borrando los datos de la app.")
            .setView(campo).setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                val pin = campo.text.toString()
                if (pin.length in 4..8 && pin.all { it.isDigit() }) { prefs.edit().putString("pin_hash", hashPin(pin)).apply(); pinHasta = System.currentTimeMillis() + 5 * 60_000L; toast("PIN guardado 🔒") }
                else toast("Usa de 4 a 8 números")
            }.show()
    }

    private fun showStats() {
        if (escuchaPendienteMs > 0L) {
            store.addListenMs(escuchaPendienteMs); escuchaPendienteMs = 0L
        }
        val counts = store.playCounts()
        val byUri = (library + store.recents() + store.tracks(PlaylistStore.FAVORITES))
            .associateBy { it.uri }
        val played = counts.entries.mapNotNull { (uri, n) -> byUri[uri]?.let { it to n } }
        val totalPlays = counts.values.sum()
        fun top(label: String, key: (Track) -> String): String {
            val totals = mutableMapOf<String, Int>()
            played.forEach { (track, n) ->
                val name = key(track).ifBlank { "Sin dato" }
                totals[name] = (totals[name] ?: 0) + n
            }
            val best = totals.entries.sortedByDescending { it.value }.take(5)
            if (best.isEmpty()) return "$label: todavía sin datos"
            return label + ":\n" + best.joinToString("\n") { "• ${it.key} — ${it.value}" }
        }
        val topTracks = played.sortedByDescending { it.second }.take(5)
        val listenMs = store.listenMsTotal()
        val listenText = when {
            listenMs <= 0L -> "desde esta versión empezará a contar"
            listenMs < 3_600_000L -> "${listenMs / 60_000L} min"
            else -> "${listenMs / 3_600_000L} h ${(listenMs % 3_600_000L) / 60_000L} min"
        }
        val message = buildString {
            append("🎵 Biblioteca: ${library.size} canciones · ${videos.size} videos · ${radio.size} radios\n")
            append("⭐ Favoritos: ${store.tracks(PlaylistStore.FAVORITES).size} · Listas: ${store.names().size}\n")
            append("▶ Reproducciones registradas: $totalPlays\n")
            append("⏱ Tiempo escuchado: $listenText\n")
            val (racha, mejor) = store.listenStreak()
            append("🔥 Racha: $racha ${if (racha == 1) "día" else "días"} seguidos (mejor: $mejor)\n\n")
            if (topTracks.isNotEmpty()) {
                append("🔥 Canciones más escuchadas:\n")
                topTracks.forEach { (track, n) -> append("• ${track.title} — $n veces\n") }
                append("\n")
            }
            append(top("🎤 Artistas", { it.artist })).append("\n\n")
            append(top("💿 Álbumes", { it.album })).append("\n\n")
            append(top("🎸 Géneros", { it.genre }))
            val byMonth = store.listenByMonth()
            val byYearMs = byMonth.entries.groupBy { it.key.take(4) }
                .mapValues { e -> e.value.sumOf { it.value } }.toSortedMap()
            val playsYear = store.playsByYear()
            append("\n\n📅 Por años (desde v1.13.0):")
            if (byYearMs.isEmpty() && playsYear.isEmpty()) append("\n• Empezará a contar desde esta versión")
            (byYearMs.keys + playsYear.keys).toSortedSet().forEach { y ->
                val ms = byYearMs[y] ?: 0L
                append("\n• $y — ${playsYear[y] ?: 0} reproducciones · ${ms / 60000} min")
                byMonth.filterKeys { it.startsWith(y) }.forEach { (m, v) ->
                    append("\n   $m: ${v / 60000} min")
                }
            }
            val decades = played.groupBy { if (it.first.year > 0) "${it.first.year / 10 * 10}s" else "Sin año" }
                .mapValues { e -> e.value.sumOf { it.second } }.entries.sortedByDescending { it.value }.take(5)
            if (decades.isNotEmpty()) {
                append("\n\n💿 Décadas más escuchadas:")
                decades.forEach { append("\n• ${it.key} — ${it.value}") }
            }
            append("\n\nTodo se guarda solo en tu teléfono.")
        }
        dlg().setTitle("📊 Estadísticas de escucha")
            .setMessage(message)
            .setNeutralButton("Exportar CSV") { _, _ -> exportStats.launch("tu-music-flow-estadisticas.csv") }
            .setPositiveButton("Cerrar", null)
            .show()
    }

    // ---------- v1.3.0: personalización, podcast, coche, duplicados, gestos ----------
    private fun playerAccent(): Int = when (prefs.getString("reproductor_acento", "tema")) {
        "cian" -> Color.parseColor("#00E5FF"); "rosa" -> Color.parseColor("#FF5CA8")
        "verde" -> Color.parseColor("#2ECC71"); "naranja" -> Color.parseColor("#FF9800")
        "morado" -> Color.parseColor("#BA68C8"); "dorado" -> Color.parseColor("#FFC400")
        "rojo" -> Color.parseColor("#FF5252")
        "portada" -> acentoPortada ?: palette().accent
        else -> palette().accent
    }

    /** Color de acento sacado de la carátula actual (solo con el acento "Portada"). */
    private var acentoPortada: Int? = null

    private fun colorDeBitmap(bmp: android.graphics.Bitmap): Int? {
        val chico = android.graphics.Bitmap.createScaledBitmap(bmp, 24, 24, true)
        var r = 0f; var g = 0f; var b = 0f; var peso = 0f
        val hsv = FloatArray(3)
        for (y in 0 until 24) for (x in 0 until 24) {
            val c = chico.getPixel(x, y)
            Color.colorToHSV(c, hsv)
            if (hsv[1] < 0.25f || hsv[2] < 0.25f) continue
            val w = hsv[1] * hsv[2]
            r += Color.red(c) * w; g += Color.green(c) * w; b += Color.blue(c) * w; peso += w
        }
        if (chico !== bmp) chico.recycle()
        if (peso <= 0f) return null
        Color.colorToHSV(Color.rgb((r / peso).toInt(), (g / peso).toInt(), (b / peso).toInt()), hsv)
        hsv[1] = hsv[1].coerceIn(0.55f, 1f); hsv[2] = hsv[2].coerceIn(0.75f, 1f)
        return Color.HSVToColor(hsv)
    }

    private fun refrescarAcentoPortada() {
        if (prefs.getString("reproductor_acento", "tema") != "portada") { acentoPortada = null; return }
        if (!::grandePortada.isInitialized) return
        val bmp = (grandePortada.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return
        val nuevo = runCatching { colorDeBitmap(bmp) }.getOrNull()
        if (nuevo != null && nuevo != acentoPortada) {
            acentoPortada = nuevo
            if (panelGrande.visibility == View.VISIBLE) applyPlayerStyle()
        }
    }

    private fun applyPlayerStyle() {
        if (!::panelGrande.isInitialized) return
        val p = palette()
        val fondo = prefs.getString("reproductor_fondo", "tema")
        val fondoView = findViewById<ImageView>(R.id.fondoGrande)
        when (fondo) {
            "portada" -> {
                panelGrande.setBackgroundColor(Color.TRANSPARENT)
                fondoView?.visibility = if (panelGrande.visibility == View.VISIBLE) View.VISIBLE else View.GONE
                fondoView?.alpha = 0.38f
                ArtworkLoader.load(this, PlayerController.current, fondoView ?: grandePortada, 360)
            }
            "negro" -> { fondoView?.visibility = View.GONE; panelGrande.setBackgroundColor(Color.BLACK) }
            "acento" -> {
                fondoView?.visibility = View.GONE
                panelGrande.background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf((playerAccent() and 0x00FFFFFF) or 0x55000000, p.bg)
                )
            }
            else -> { fondoView?.visibility = View.GONE; panelGrande.setBackgroundColor(p.bg) }
        }
        // Forma de botones: redondo, cuadrado o píldora
        val radio = when (prefs.getString("botones_forma", "redondo")) {
            "cuadrado" -> dp(8).toFloat(); "pildora" -> dp(32).toFloat(); else -> dp(64).toFloat()
        }
        if (::btnPlayGrande.isInitialized) {
            btnPlayGrande.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = radio; setColor(playerAccent())
            }
            btnPlayGrande.setTextColor(Color.WHITE)
        }
        btnPlay.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = radio; setColor(playerAccent())
        }
        btnPlay.setTextColor(Color.WHITE)
        val izquierda = prefs.getBoolean("titulos_izquierda", false)
        if (::grandeTitulo.isInitialized) {
            val g = if (izquierda) android.view.Gravity.START else android.view.Gravity.CENTER
            grandeTitulo.gravity = g; grandeArtista.gravity = g; grandeDatos.gravity = g
        }
        if (::visualizador.isInitialized) {
            visualizador.mode = prefs.getInt("vis_modo", 0)
            visualizador.accentColor = playerAccent()
            visualizador.visibility =
                if (visualizador.mode == 5 || PlayerController.current?.isVideo == true) View.GONE else View.VISIBLE
        }
        if (::grandeTitulo.isInitialized) {
            val escala = prefs.getFloat("text_scale", 1f)
            grandeTitulo.textSize = 22f * escala; grandeArtista.textSize = 16f * escala
            grandeDatos.textSize = 13f * escala
            grandeTitulo.typeface = appTypeface(true)
            grandeArtista.typeface = appTypeface(prefs.getBoolean("bold_titles", false))
            grandeDatos.typeface = appTypeface(false)
        }
        if (::portadaOverlay.isInitialized) {
            portadaOverlay.mode = prefs.getString("portada_overlay", "ninguna") ?: "ninguna"
            portadaOverlay.intensity = prefs.getInt("portada_overlay_intensidad", 1)
            portadaOverlay.accentColor = playerAccent()
            portadaOverlay.playing = PlayerController.isPlaying
        }
        overlayLastText = ""; updateLyricsOverlay()
        fitFullPlayer()
    }

    private fun animatePlayerPulse() {
        if (!::marcoPortada.isInitialized || panelGrande.visibility != View.VISIBLE) return
        val modo = prefs.getString("reproductor_animacion", "suave")
        if (!PlayerController.isPlaying || modo == "ninguna") {
            if (marcoPortada.scaleX != 1f) { marcoPortada.scaleX = 1f; marcoPortada.scaleY = 1f }
            marcoPortada.translationY = 0f
            return
        }
        val t = System.currentTimeMillis() / 1000.0
        when (modo) {
            "latido" -> {
                val s = 1f + 0.022f * kotlin.math.sin(t * 4.4).toFloat()
                marcoPortada.scaleX = s; marcoPortada.scaleY = s
            }
            "flotante" -> marcoPortada.translationY = (kotlin.math.sin(t * 1.8) * dp(5)).toFloat()
            "brillo" -> marcoPortada.alpha = 0.88f + 0.12f * kotlin.math.sin(t * 2.6).toFloat()
            else -> { // suave
                val s = 1f + 0.008f * kotlin.math.sin(t * 2.0).toFloat()
                marcoPortada.scaleX = s; marcoPortada.scaleY = s
            }
        }
    }

    private fun showPlayerCustomize() {
        fun choice(titulo: String, key: String, valores: List<String>, etiquetas: List<String>, def: String) {
            val actual = prefs.getString(key, def) ?: def
            showChoiceSheet(titulo, null, etiquetas, valores.indexOf(actual)) { i ->
                prefs.edit().putString(key, valores[i]).apply(); applyPlayerStyle(); showPlayerCustomize()
            }
        }
        sheet().title("Personalizar reproductor", "A tu voluntad, estilo Poweramp")
            .section("Visualizador")
            .item("📊", "Estilo del visualizador", null,
                trailing = listOf("Barras", "Espejo", "Círculo", "Onda", "Puntos", "Apagado", "Degradado", "Anillos", "Neón")[prefs.getInt("vis_modo", 0).coerceIn(0, 8)]) {
                val modos = listOf("Barras", "Espejo", "Círculo", "Onda", "Puntos que laten", "Apagado", "Espectro degradado", "Anillos", "Onda neón")
                showChoiceSheet("Visualizador", null, modos, prefs.getInt("vis_modo", 0)) { i ->
                    prefs.edit().putInt("vis_modo", i).apply(); applyPlayerStyle(); attachVisualizer(); showPlayerCustomize()
                }
            }
            .section("Fondo y color")
            .item("🖼", "Fondo del reproductor", null,
                trailing = mapOf("tema" to "Tema", "portada" to "Portada borrosa", "negro" to "Negro", "acento" to "Degradado")[
                    prefs.getString("reproductor_fondo", "tema")] ?: "Tema") {
                choice("Fondo del reproductor", "reproductor_fondo",
                    listOf("tema", "portada", "negro", "acento"),
                    listOf("Color del tema", "Portada borrosa de fondo", "Negro AMOLED", "Degradado de acento"), "tema")
            }
            .item("🎨", "Color de acento", null,
                trailing = (prefs.getString("reproductor_acento", "tema") ?: "tema").replaceFirstChar { it.uppercase() }) {
                choice("Color de acento", "reproductor_acento",
                    listOf("tema", "portada", "cian", "rosa", "verde", "naranja", "morado", "dorado", "rojo"),
                    listOf("Del tema", "De la carátula (cambia con cada canción)", "Cian neón", "Rosa", "Verde", "Naranja", "Morado", "Dorado", "Rojo"), "tema")
            }
            .section("Botones y portada")
            .item("⏯", "Forma de botones", null,
                trailing = (prefs.getString("botones_forma", "redondo") ?: "redondo").replaceFirstChar { it.uppercase() }) {
                choice("Forma de botones", "botones_forma",
                    listOf("redondo", "pildora", "cuadrado"),
                    listOf("Redondo", "Píldora", "Cuadrado suave"), "redondo")
            }
            .item("💿", "Tamaño de portada", null,
                trailing = (prefs.getString("portada_tamano", "grande") ?: "grande").replaceFirstChar { it.uppercase() }) {
                choice("Tamaño de portada", "portada_tamano",
                    listOf("chica", "mediana", "grande", "completa"),
                    listOf("Chica", "Mediana", "Grande", "Completa"), "grande")
            }
            .toggle("⬅", "Títulos a la izquierda", null,
                checked = prefs.getBoolean("titulos_izquierda", false)) { on ->
                prefs.edit().putBoolean("titulos_izquierda", on).apply(); applyPlayerStyle()
            }
            .section("Animación al escuchar")
            .item("✨", "Animación de la portada", null,
                trailing = (prefs.getString("reproductor_animacion", "suave") ?: "suave").replaceFirstChar { it.uppercase() }) {
                choice("Animación al escuchar", "reproductor_animacion",
                    listOf("ninguna", "suave", "latido", "flotante", "brillo"),
                    listOf("Ninguna", "Suave", "Latido", "Flotante", "Brillo"), "suave")
            }
            .item("🌌", "Animación superpuesta en la portada", "Partículas, anillos, ondas… sobre la imagen",
                trailing = mapOf("ninguna" to "Ninguna", "particulas" to "Partículas", "anillos" to "Anillos",
                    "ondas" to "Ondas", "estrellas" to "Estrellas", "brillo" to "Brillo")[
                    prefs.getString("portada_overlay", "ninguna")] ?: "Ninguna") {
                choice("Animación superpuesta", "portada_overlay",
                    listOf("ninguna", "particulas", "anillos", "ondas", "estrellas", "brillo"),
                    listOf("Ninguna", "✨ Partículas que suben", "◎ Anillos que laten", "〰 Ondas",
                        "★ Estrellas que parpadean", "💡 Brillo y barrido de luz"), "ninguna")
            }
            .item("🔆", "Intensidad de la animación superpuesta", null,
                trailing = listOf("Suave", "Media", "Fuerte")[prefs.getInt("portada_overlay_intensidad", 1).coerceIn(0, 2)]) {
                showChoiceSheet("Intensidad", null, listOf("Suave", "Media", "Fuerte"),
                    prefs.getInt("portada_overlay_intensidad", 1)) { i ->
                    prefs.edit().putInt("portada_overlay_intensidad", i).apply()
                    applyPlayerStyle(); showPlayerCustomize()
                }
            }
            .section("Letra sobre la portada")
            .item("🎤", "Letra .lrc sobre portada/pantalla", "Toca Letras en el reproductor para cambiar al momento",
                trailing = mapOf("portada" to "Sobre portada", "pantalla" to "Pantalla", "apagada" to "Apagada")[
                    prefs.getString("letras_modo", "portada")] ?: "Sobre portada") {
                choice("Letra sobre la portada", "letras_modo",
                    listOf("portada", "pantalla", "apagada"),
                    listOf("Sobre la portada (abajo)", "Pantalla completa de la portada", "Apagada"), "portada")
            }
            .toggle("👆", "Gestos en la portada",
                "Izquierda siguiente · derecha anterior · doble toque pausa · arriba/abajo volumen",
                checked = prefs.getBoolean("gestos_reproductor", true)) { on ->
                prefs.edit().putBoolean("gestos_reproductor", on).apply()
            }
            .show()
    }

    @Suppress("ClickableViewAccessibility")
    private fun setupPlayerGestures() {
        var downX = 0f; var downY = 0f; var downAt = 0L; var lastTap = 0L
        fun resetCover() {
            marcoPortada.animate().translationX(0f).alpha(1f).setDuration(180).start()
        }
        val listener = View.OnTouchListener { view, event ->
            if (!prefs.getBoolean("gestos_reproductor", true)) return@OnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY; downAt = System.currentTimeMillis()
                    marcoPortada.animate().cancel()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX; val dy = event.rawY - downY
                    // La portada sigue el dedo: se entiende hacia dónde va el cambio.
                    if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                        marcoPortada.translationX = dx.coerceIn(-dp(140).toFloat(), dp(140).toFloat())
                        marcoPortada.alpha = 1f - (kotlin.math.abs(dx) / dp(320)).coerceIn(0f, 0.35f)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - downX; val dy = event.rawY - downY
                    val dt = (System.currentTimeMillis() - downAt).coerceAtLeast(1L)
                    val velocity = kotlin.math.abs(dx) / dt // px/ms
                    val umbral = dp(36).toFloat()
                    val horizontal = kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.2f
                    when {
                        // Deslizar a la izquierda = siguiente; a la derecha = anterior.
                        horizontal && (dx < -umbral || (dx < -dp(18) && velocity > 0.45f)) -> {
                            marcoPortada.animate().translationX(-dp(160).toFloat()).alpha(0.4f)
                                .setDuration(140).withEndAction { resetCover() }.start()
                            PlayerController.next(); toast("⏭ Siguiente")
                        }
                        horizontal && (dx > umbral || (dx > dp(18) && velocity > 0.45f)) -> {
                            marcoPortada.animate().translationX(dp(160).toFloat()).alpha(0.4f)
                                .setDuration(140).withEndAction { resetCover() }.start()
                            PlayerController.previousTrack(); toast("⏮ Anterior")
                        }
                        dy < -dp(56) && kotlin.math.abs(dy) > kotlin.math.abs(dx) -> { resetCover(); adjustVolume(1) }
                        dy > dp(56) && kotlin.math.abs(dy) > kotlin.math.abs(dx) -> { resetCover(); adjustVolume(-1) }
                        else -> {
                            resetCover()
                            val now = System.currentTimeMillis()
                            if (view === letrasOverlay) {
                                PlayerController.current?.let { showLyrics(it) }
                            } else if (now - lastTap < 320) {
                                PlayerController.toggle(); lastTap = 0L
                            } else lastTap = now
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> { resetCover(); true }
                else -> true
            }
        }
        // Todo el marco responde, no solo la imagen: overlay y letra no bloquean.
        marcoPortada.setOnTouchListener(listener)
        grandePortada.setOnTouchListener(listener)
        letrasOverlay.setOnTouchListener(listener)
    }

    private fun adjustVolume(delta: Int) {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (delta > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI
        )
        aplicarLimiteVolumen()
    }

    private fun hayAudifonos(audio: AudioManager): Boolean =
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            when (it.type) {
                android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
                android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_USB_HEADSET -> true
                else -> false
            }
        }

    /** Si el volumen pasa del tope elegido, lo baja. Con "solo audífonos" no toca la bocina. */
    private fun aplicarLimiteVolumen() {
        val pct = prefs.getInt("vol_limite", 0)
        if (pct <= 0 || pct >= 100) return
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (prefs.getBoolean("vol_limite_solo_aud", true) && !hayAudifonos(audio)) return
        val tope = (audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * pct / 100f).toInt().coerceAtLeast(1)
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) > tope) {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, tope, 0)
        }
    }

    private val volumenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { aplicarLimiteVolumen() }
    }

    private fun showLimiteVolumen() {
        val opciones = listOf(0, 50, 60, 70, 80, 90)
        val actual = prefs.getInt("vol_limite", 0)
        showChoiceSheet("Límite de volumen", "Protege tu oído: no deja subir más del tope",
            opciones.map { if (it == 0) "Sin límite" else "$it % del volumen máximo" },
            opciones.indexOf(actual).coerceAtLeast(0)) { i ->
            prefs.edit().putInt("vol_limite", opciones[i]).apply()
            aplicarLimiteVolumen(); showPlaybackSettings()
        }
    }

    // ---------- perfiles de uso ----------
    private fun aplicarPerfilUso(id: String) {
        val e = prefs.edit().putString("perfil_uso", id)
        when (id) {
            "gym" -> { e.putInt("crossfade_sec", 3).putFloat("speed", 1f).putInt("vol_limite", 0) }
            "coche" -> { e.putInt("crossfade_sec", 0).putFloat("speed", 1f).putInt("vol_limite", 0) }
            "dormir" -> { e.putInt("crossfade_sec", 8).putFloat("speed", 1f).putInt("vol_limite", 50) }
            else -> { e.putInt("crossfade_sec", 0).putFloat("speed", 1f).putInt("vol_limite", 0) }
        }
        e.apply()
        PlayerController.speed = 1f
        applyPlaybackSettings()
        PlayerController.setSleepTimer(if (id == "dormir") 45 else 0)
        aplicarLimiteVolumen()
        toast(when (id) {
            "gym" -> "🏋 Gym: crossfade 3 s"
            "coche" -> "🚗 Coche: sin crossfade"
            "dormir" -> "🌙 Dormir: sueño en 45 min, volumen máx. 50 %"
            else -> "Perfil normal"
        })
    }

    private fun showPerfilesUso() {
        val ids = listOf("normal", "gym", "coche", "dormir")
        val actual = prefs.getString("perfil_uso", "normal") ?: "normal"
        showChoiceSheet("Perfiles de uso", "Un toque cambia crossfade, límite de volumen y temporizador",
            listOf("Normal (sin ajustes extra)", "🏋 Gym (crossfade 3 s)", "🚗 Coche (sin crossfade)",
                "🌙 Dormir (45 min, volumen máx. 50 %)"),
            ids.indexOf(actual).coerceAtLeast(0)) { i -> aplicarPerfilUso(ids[i]); showPlaybackSettings() }
    }

    private fun isPodcastLike(t: Track): Boolean =
        !t.isRadio && !t.isVideo && (t.durationMs >= 20 * 60_000L ||
            t.genre.contains("podcast", true) || t.genre.contains("audiolibro", true) ||
            t.folder.contains("podcast", true) || t.folder.contains("audiolibro", true) ||
            t.folder.contains("audiobook", true))

    private fun showPodcasts() {
        val largos = library.filter { isPodcastLike(it) }.sortedByDescending { it.durationMs }
        val sh = sheet().title("🎙 Podcast y audiolibros",
            "Pistas largas de tu teléfono; se guarda dónde ibas")
        val cur = PlayerController.current
        if (cur != null && isPodcastLike(cur)) {
            sh.section("Ahora")
                .item("🔖", "Guardar marcador aquí", formatTime(PlayerController.positionMs.toLong())) {
                    addBookmark(cur, PlayerController.positionMs)
                }
                .item("📑", "Marcadores de esta pista") { showBookmarks(cur) }
                .item("⏩", "Velocidad", null, trailing = "${prefs.getFloat("speed", 1f)}x") {
                    val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
                    showChoiceSheet("Velocidad", null, speeds.map { "${it}x" },
                        speeds.indexOfFirst { kotlin.math.abs(it - prefs.getFloat("speed", 1f)) < 0.01f }) { i ->
                        prefs.edit().putFloat("speed", speeds[i]).apply(); applyPlaybackSettings()
                        toast("Velocidad ${speeds[i]}x")
                    }
                }
        }
        sh.item("⏭", "Saltar intro", "Al empezar un podcast o audiolibro", trailing = prefs.getInt("saltar_inicio_s", 0).let { if (it == 0) "No" else "$it s" }) {
            val o = listOf(0, 10, 20, 30, 60, 90)
            showChoiceSheet("Saltar intro", null, o.map { if (it == 0) "No saltar" else "$it segundos" }, o.indexOf(prefs.getInt("saltar_inicio_s", 0))) { i ->
                prefs.edit().putInt("saltar_inicio_s", o[i]).apply(); toast("Listo") }
        }
        sh.item("⏮", "Saltar final", "Pasa al siguiente antes de los créditos", trailing = prefs.getInt("saltar_final_s", 0).let { if (it == 0) "No" else "$it s" }) {
            val o = listOf(0, 10, 20, 30, 60, 90)
            showChoiceSheet("Saltar final", null, o.map { if (it == 0) "No saltar" else "$it segundos" }, o.indexOf(prefs.getInt("saltar_final_s", 0))) { i ->
                prefs.edit().putInt("saltar_final_s", o[i]).apply(); toast("Listo") }
        }
        sh.section("Tus pistas largas (${largos.size})")
        if (largos.isEmpty()) {
            sh.item("ℹ", "Sin podcast ni audiolibros",
                "Aparecen aquí las pistas de más de 20 minutos o en carpetas podcast/audiolibros") {}
        }
        largos.take(40).forEach { t ->
            val pos = prefs.getInt("pos_" + Integer.toHexString(t.uri.hashCode()), 0)
            sh.item("🎙", t.title,
                listOf(formatTime(t.durationMs), if (pos > 0) "ibas en ${formatTime(pos.toLong())}" else "")
                    .filter { it.isNotBlank() }.joinToString(" · ")) {
                playAndOpen(largos, largos.indexOf(t))
                if (pos > 5_000) { val u = PlayerController.current?.uri; mainHandler.postDelayed({ if (PlayerController.current?.uri == u) PlayerController.seekTo(pos) }, 700) }
            }
        }
        sh.show()
    }

    private fun bookmarksKey(t: Track) = "marc_" + Integer.toHexString(t.uri.hashCode())
    private fun addBookmark(t: Track, posMs: Int) {
        val actual = prefs.getString(bookmarksKey(t), "").orEmpty()
        val nuevo = (actual.split(";").filter { it.isNotBlank() } + posMs.toString())
            .distinct().joinToString(";")
        prefs.edit().putString(bookmarksKey(t), nuevo).apply()
        toast("Marcador guardado en ${formatTime(posMs.toLong())} 🔖")
    }
    private fun showBookmarks(t: Track) {
        val marcas = prefs.getString(bookmarksKey(t), "").orEmpty()
            .split(";").mapNotNull { it.toIntOrNull() }.sorted()
        val sh = sheet().title("📑 Marcadores", t.title)
        if (marcas.isEmpty()) sh.item("ℹ", "Sin marcadores todavía", "Guarda uno desde Podcast y audiolibros") {}
        marcas.forEach { pos ->
            sh.item("🔖", formatTime(pos.toLong()), "Toca para saltar ahí") {
                if (PlayerController.current?.uri != t.uri) playAndOpen(listOf(t), 0)
                val u = t.uri; mainHandler.postDelayed({ if (PlayerController.current?.uri == u) PlayerController.seekTo(pos) }, 500)
            }
        }
        if (marcas.isNotEmpty()) sh.item("🗑", "Borrar marcadores", null, danger = true) {
            prefs.edit().remove(bookmarksKey(t)).apply(); toast("Marcadores borrados")
        }
        sh.show()
    }

    private fun showCarMode() {
        val p = palette()
        val col = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20)); setBackgroundColor(Color.BLACK)
        }
        val titulo = TextView(this).apply {
            textSize = 30f; setTextColor(Color.WHITE); gravity = android.view.Gravity.CENTER
            setTypeface(null, Typeface.BOLD); maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val artista = TextView(this).apply {
            textSize = 18f; setTextColor(p.soft); gravity = android.view.Gravity.CENTER; maxLines = 1
        }
        fun bigBtn(texto: String, onClick: () -> Unit) = Button(this).apply {
            text = texto; textSize = 34f; minHeight = dp(110)
            layoutParams = android.widget.LinearLayout.LayoutParams(0, dp(110), 1f)
                .apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat(); setColor(p.surface)
            }
            setTextColor(Color.WHITE)
            setOnClickListener { onClick() }
        }
        lateinit var btnPlayCar: Button
        fun refreshCar() {
            titulo.text = PlayerController.current?.title ?: "Elige una canción"
            artista.text = PlayerController.current?.subtitle.orEmpty()
            btnPlayCar.text = if (PlayerController.isPlaying) "⏸" else "▶"
        }
        val fila = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        fila.addView(bigBtn("⏮") { PlayerController.previous(); mainHandler.postDelayed({ refreshCar() }, 350) })
        btnPlayCar = bigBtn("▶") {
            if (PlayerController.current == null && library.isNotEmpty()) {
                playAndOpen(library, Random.nextInt(library.size))
            } else PlayerController.toggle()
            mainHandler.postDelayed({ refreshCar() }, 350)
        }
        fila.addView(btnPlayCar)
        fila.addView(bigBtn("⏭") { PlayerController.next(); mainHandler.postDelayed({ refreshCar() }, 350) })
        val fila2 = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        fila2.addView(bigBtn("🔀") {
            PlayerController.shuffle = !PlayerController.shuffle
            toast(if (PlayerController.shuffle) "Aleatorio activado" else "Aleatorio apagado")
        })
        fila2.addView(bigBtn("⭐") {
            PlayerController.current?.let { t ->
                if (store.isFavorite(t)) store.removeFrom(PlaylistStore.FAVORITES, t.uri)
                else store.addFavorite(t)
                toast("Favorito actualizado ⭐")
            }
        })
        fila2.addView(bigBtn("📻") { go(Tab.RADIO) })
        val fila3 = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        fila3.addView(bigBtn("🎙") { startVoiceControl() })
        fila3.addView(bigBtn("⭐") {
            val favs = store.tracks(PlaylistStore.FAVORITES)
            if (favs.isNotEmpty()) playAndOpen(favs, 0) else toast("Sin favoritos todavía ⭐")
        })
        col.addView(titulo); col.addView(artista); col.addView(fila); col.addView(fila2); col.addView(fila3)
        refreshCar()
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        dlg().setTitle("🚗 Modo coche").setView(col)
            .setPositiveButton("Salir") { _, _ ->
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            .setOnDismissListener {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            .show()
    }

    // ---------- v1.10.0: listas inteligentes, cola inteligente y atajos ----------
    private var accionPendiente: String? = null

    private fun leerAccion(i: Intent?) {
        val a = i?.action ?: return
        if (a.startsWith("com.zakponeck.tumusicflow.ACCION_")) { accionPendiente = a; i.action = null }
    }

    private fun procesarAccion() {
        val a = accionPendiente ?: return
        if (library.isEmpty()) return
        accionPendiente = null
        when (a.substringAfter("ACCION_")) {
            "ALARMA" -> {
                runCatching { setShowWhenLocked(true); setTurnScreenOn(true) }
                prefs.edit().remove("alarma_ms").apply()
                val favs = store.tracks(PlaylistStore.FAVORITES)
                val l = (if (favs.size >= 5) favs else library.filter { !it.isVideo && !it.isRadio }).shuffled()
                if (l.isNotEmpty()) {
                    val fundido = prefs.getInt("alarma_fundido_s", 30)
                    if (fundido > 0) PlayerController.exoPlayer?.volume = 0.05f
                    playAndOpen(l, 0)
                    if (fundido > 0) subirVolumenGradual(fundido)
                }
            }
            "ALEATORIO" -> playAndOpen(library.filter { !it.isVideo }.shuffled(), 0)
            "FAVORITOS" -> store.tracks(PlaylistStore.FAVORITES).shuffled().let {
                if (it.isEmpty()) toast("Todavía no tienes favoritos") else playAndOpen(it, 0)
            }
            "ULTIMO_ALBUM" -> {
                val al = store.recents().firstOrNull { it.album.isNotBlank() }?.album
                val l = library.filter { it.album == al }.sortedBy { it.trackNumber % 1000 }
                if (al == null || l.isEmpty()) toast("Todavía no hay un álbum reciente") else playAndOpen(l, 0)
            }
        }
    }

    private fun musica() = library.filter { !it.isVideo && !it.isRadio }

    private var fundidoAlarma: Runnable? = null
    /** Sube el volumen poco a poco; un solo runnable, cancelable, nunca deja el volumen pegado bajo. */
    private fun subirVolumenGradual(segundos: Int) {
        fundidoAlarma?.let { mainHandler.removeCallbacks(it) }
        val pasos = segundos.coerceIn(1, 120) * 4
        var i = 0
        val r = object : Runnable {
            override fun run() {
                i++
                PlayerController.exoPlayer?.volume = (0.05f + 0.95f * i / pasos).coerceAtMost(1f)
                if (i < pasos && !isFinishing && !isDestroyed) mainHandler.postDelayed(this, 250L)
                else { PlayerController.exoPlayer?.volume = 1f; fundidoAlarma = null }
            }
        }
        fundidoAlarma = r
        mainHandler.postDelayed(r, 250L)
    }

    private fun listasInteligentes(): List<Triple<String, String, List<Track>>> {
        val counts = store.playCounts()
        val m = musica()
        val mas = com.zakponeck.tumusicflow.core.ReglasYEstadisticas.masEscuchadas(m, counts, 50)
        val nunca = m.filter { (counts[it.uri] ?: 0) == 0 }.shuffled().take(100)
        val recientes = m.sortedByDescending { it.id.filter { c -> c.isDigit() }.toLongOrNull() ?: 0L }.take(50)
        val largas = m.filter { it.durationMs >= 6 * 60_000L }.sortedByDescending { it.durationMs }.take(100)
        val cortas = m.filter { it.durationMs in 1..150_000L }.shuffled().take(100)
        val favs = store.tracks(PlaylistStore.FAVORITES).filter { (counts[it.uri] ?: 0) <= 1 }
        val anio = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val nuevas = m.filter { it.year >= anio - 1 }.shuffled().take(100)
        return listOf(
            Triple("🔥", "Más escuchadas", mas), Triple("🆕", "Agregadas recientemente", recientes),
            Triple("🌱", "Nunca escuchadas", nunca), Triple("⭐", "Favoritas olvidadas", favs),
            Triple("🛣", "Largas (6 min o más)", largas), Triple("⚡", "Cortas (menos de 2:30)", cortas),
            Triple("📅", "De este año y el pasado", nuevas)
        )
    }

    // ---------- modo foco: solo música larga, tranquila y sin letra de radio ----------
    private fun showModoFoco() {
        val m = musica()
        val calmas = m.filter { t ->
            val g = t.genre.lowercase()
            listOf("clasic", "classic", "ambient", "instrument", "jazz", "lofi", "lo-fi", "piano", "chill", "soundtrack", "score", "new age", "relax")
                .any { g.contains(it) || t.folder.lowercase().contains(it) }
        }
        val base = if (calmas.size >= 10) calmas else m.filter { it.durationMs >= 4 * 60_000L }
        if (base.isEmpty()) { toast("No encontré música para el modo foco"); return }
        dlg().setTitle("🎯 Modo foco")
            .setMessage("Reproduce ${minOf(base.size, 200)} canciones " +
                (if (calmas.size >= 10) "instrumentales o tranquilas (por género o carpeta)" else "largas (4 min o más)") +
                " en aleatorio, con volumen máximo al 50 %, sin crossfade brusco y temporizador de 60 min.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Empezar") { _, _ ->
                focoRunnable?.let { mainHandler.removeCallbacks(it) }
                if (focoPrev == null) focoPrev = prefs.getInt("vol_limite", 0) to prefs.getInt("crossfade_sec", 0)
                prefs.edit().putInt("vol_limite", 50).putInt("crossfade_sec", 8).apply()
                applyPlaybackSettings(); aplicarLimiteVolumen()
                PlayerController.setSleepTimer(60)
                playAndOpen(base.shuffled().take(200), 0)
                val r = Runnable { restaurarFoco() }
                focoRunnable = r
                mainHandler.postDelayed(r, 60 * 60_000L)
                toast("🎯 Modo foco: 60 min")
            }.show()
    }

    /** Restaura ajustes del modo foco solo si siguen siendo los que puso el foco. */
    private fun restaurarFoco() {
        val prev = focoPrev ?: return
        focoPrev = null; focoRunnable = null
        if (prefs.getInt("vol_limite", 0) == 50 && prefs.getInt("crossfade_sec", 0) == 8) {
            prefs.edit().putInt("vol_limite", prev.first).putInt("crossfade_sec", prev.second).apply()
            if (!isFinishing && !isDestroyed) applyPlaybackSettings()
        }
    }

    // ---------- listas con reglas (se arman al abrirlas) ----------
    private fun reglasGuardadas(): org.json.JSONArray =
        runCatching { org.json.JSONArray(prefs.getString("listas_reglas", "[]") ?: "[]") }.getOrDefault(org.json.JSONArray())

    private fun aplicarReglas(r: org.json.JSONObject): List<Track> {
        val califs = calificaciones(); val counts = store.playCounts()
        val genero = r.optString("genero").lowercase(); val etiqueta = r.optString("etiqueta")
        val minEstrellas = r.optInt("estrellas", 0); val sinEscuchar = r.optBoolean("nunca", false)
        val urisEtiqueta = if (etiqueta.isBlank()) null else {
            val a = etiquetasProp().optJSONArray(etiqueta); val set = mutableSetOf<String>()
            if (a != null) for (i in 0 until a.length()) set += a.optString(i); set
        }
        val desde = r.optInt("anio_desde", 0)
        val estrellas = mutableMapOf<String, Int>()
        califs.keys().forEach { k -> estrellas[k] = califs.optInt(k, 0) }
        return com.zakponeck.tumusicflow.core.ReglasYEstadisticas.aplicarRegla(musica(),
            com.zakponeck.tumusicflow.core.ReglasYEstadisticas.Regla(
                genero = genero, etiquetaUris = urisEtiqueta, minEstrellas = minEstrellas,
                nuncaEscuchadas = sinEscuchar, anioDesde = desde), estrellas, counts)
    }

    private fun showListasReglas() {
        val reglas = reglasGuardadas()
        val sh = sheet().title("🧩 Listas con reglas", "Se actualizan solas cada vez que las abres")
        for (i in 0 until reglas.length()) {
            val r = reglas.optJSONObject(i) ?: continue
            val l = aplicarReglas(r)
            sh.item("🧩", r.optString("nombre", "Lista"), "${l.size} canciones · toca para reproducir") {
                if (l.isEmpty()) toast("Ninguna canción cumple las reglas") else playAndOpen(l.shuffled(), 0)
            }
        }
        sh.item("➕", "Nueva lista con reglas") { crearListaReglas() }
        if (reglas.length() > 0) sh.item("✂", "Borrar una lista con reglas") {
            val del = sheet().title("Borrar una lista")
            for (i in 0 until reglas.length()) {
                val r = reglas.optJSONObject(i) ?: continue
                del.item("🗑", r.optString("nombre", "Lista"), danger = true) {
                    val arr = org.json.JSONArray()
                    for (j in 0 until reglas.length()) if (j != i) reglas.optJSONObject(j)?.let { arr.put(it) }
                    prefs.edit().putString("listas_reglas", arr.toString()).apply(); showListasReglas()
                }
            }
            del.show()
        }
        if (reglas.length() > 0) sh.item("🗑", "Borrar todas las reglas", danger = true) {
            prefs.edit().remove("listas_reglas").apply(); showListasReglas()
        }
        sh.show()
    }

    private fun crearListaReglas() {
        val ctx = this
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        fun campo(h: String, numero: Boolean = false) = EditText(ctx).apply {
            hint = h; if (numero) inputType = android.text.InputType.TYPE_CLASS_NUMBER
            col.addView(this)
        }
        val nombre = campo("Nombre (ej. Rock bueno)")
        val genero = campo("Género contiene (opcional)")
        val etiqueta = campo("Etiqueta propia (opcional, ej. Gym)")
        val estrellas = campo("Mínimo de estrellas 1-5 (opcional)", true)
        val anio = campo("Año desde (opcional)", true)
        val nunca = CheckBox(ctx).apply { text = "Solo las que nunca he escuchado"; col.addView(this) }
        dlg().setTitle("🧩 Nueva lista con reglas").setView(col)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                val n = nombre.text.toString().trim().ifBlank { "Mi lista" }
                val r = org.json.JSONObject().put("nombre", n)
                    .put("genero", genero.text.toString().trim()).put("etiqueta", etiqueta.text.toString().trim())
                    .put("estrellas", estrellas.text.toString().toIntOrNull()?.coerceIn(0, 5) ?: 0)
                    .put("anio_desde", anio.text.toString().toIntOrNull() ?: 0).put("nunca", nunca.isChecked)
                val arr = reglasGuardadas(); arr.put(r)
                prefs.edit().putString("listas_reglas", arr.toString()).apply()
                showListasReglas()
            }.show()
    }

    private fun showSmartLists() {
        if (library.isEmpty()) { toast("Tu biblioteca todavía está cargando"); return }
        val sh = sheet().title("🧠 Listas inteligentes", "Se arman solas con tu biblioteca y tus escuchas")
        sh.item("🧩", "Listas con reglas", "Género, estrellas, etiqueta, año… las haces tú") { showListasReglas() }
        sh.item("🎯", "Modo foco", "Música tranquila, volumen al 50 % y 60 min") { showModoFoco() }
        listasInteligentes().forEach { (icono, nombre, lista) ->
            sh.item(icono, nombre, if (lista.isEmpty()) "Sin canciones por ahora" else "${lista.size} canciones · toca para reproducir") {
                if (lista.isEmpty()) toast("Todavía no hay canciones para esta lista") else playAndOpen(lista, 0)
            }
        }
        sh.show()
    }

    // ---------- v1.12.0: calificaciones, etiquetas, carpetas ocultas, sensores ----------
    @Volatile private var carpetasConocidas: List<String> = emptyList()
    private var ultimoSonandoMs = 0L
    private var desconectadoMs = 0L
    private var sensores: android.hardware.SensorManager? = null
    private var agitarUltimo = 0L
    private var agitarPrimero = 0L

    private fun aplicarPantallaEncendida(abierto: Boolean) {
        if (abierto && prefs.getBoolean("pantalla_encendida", false))
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private val agitarListener = object : android.hardware.SensorEventListener {
        override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
        override fun onSensorChanged(e: android.hardware.SensorEvent) {
            val g = kotlin.math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / 9.81f
            if (g < 2.7f) return
            val ahora = System.currentTimeMillis()
            if (ahora - agitarUltimo < 1500) return
            if (ahora - agitarPrimero in 80..800) {
                agitarUltimo = ahora; agitarPrimero = 0
                if (PlayerController.current != null) { PlayerController.next(); toast("📳 Siguiente") }
            } else agitarPrimero = ahora
        }
    }

    private fun registrarAgitar() {
        val sm = sensores ?: (getSystemService(Context.SENSOR_SERVICE) as android.hardware.SensorManager).also { sensores = it }
        sm.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)?.let {
            sm.unregisterListener(agitarListener)
            sm.registerListener(agitarListener, it, android.hardware.SensorManager.SENSOR_DELAY_UI)
        }
    }

    private val audioReanuda = object : android.media.AudioDeviceCallback() {
        private fun esAudifono(d: android.media.AudioDeviceInfo) = d.isSink && d.type in setOf(
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 26, android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_USB_HEADSET)
        override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>) {
            if (removed.any { esAudifono(it) } && System.currentTimeMillis() - ultimoSonandoMs < 3000) desconectadoMs = System.currentTimeMillis()
        }
        override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) {
            if (!prefs.getBoolean("reanudar_audifonos", false) || desconectadoMs == 0L) return
            if (added.none { esAudifono(it) }) return
            val dentro = System.currentTimeMillis() - desconectadoMs < 120_000
            desconectadoMs = 0L
            if (dentro && PlayerController.current != null && !PlayerController.isPlaying) PlayerController.toggle()
        }
    }

    private fun showHiddenFolders() {
        if (carpetasConocidas.isEmpty()) { toast("Tu biblioteca todavía está cargando"); return }
        val ocultas = (prefs.getStringSet("carpetas_ocultas", emptySet()) ?: emptySet()).toMutableSet()
        val sh = sheet().title("🙈 Carpetas ocultas", "Las canciones de estas carpetas no salen en la biblioteca")
        carpetasConocidas.forEach { c ->
            sh.toggle("📁", c, null, checked = c in ocultas) { on ->
                if (on) ocultas += c else ocultas -= c
                prefs.edit().putStringSet("carpetas_ocultas", ocultas.toSet()).apply()
            }
        }
        // Al cerrar se recarga la biblioteca con el nuevo filtro.
        sh.onClose { loadLibrary() }.show()
    }

    private fun calificaciones(): org.json.JSONObject =
        runCatching { org.json.JSONObject(prefs.getString("calificaciones", "{}") ?: "{}") }.getOrDefault(org.json.JSONObject())

    private fun calificar(t: Track, n: Int) {
        val o = calificaciones(); if (n == 0) o.remove(t.uri) else o.put(t.uri, n)
        prefs.edit().putString("calificaciones", o.toString()).apply()
    }

    private fun etiquetasProp(): org.json.JSONObject =
        runCatching { org.json.JSONObject(prefs.getString("etiquetas_propias", "{}") ?: "{}") }.getOrDefault(org.json.JSONObject())

    private fun etiquetasDe(t: Track): List<String> {
        val o = etiquetasProp(); val out = mutableListOf<String>()
        o.keys().forEach { k -> val a = o.optJSONArray(k) ?: return@forEach
            for (i in 0 until a.length()) if (a.optString(i) == t.uri) { out += k; break } }
        return out
    }

    private fun alternarEtiqueta(t: Track, tag: String) {
        val o = etiquetasProp(); val a = o.optJSONArray(tag) ?: org.json.JSONArray()
        val n = org.json.JSONArray(); var estaba = false
        for (i in 0 until a.length()) if (a.optString(i) == t.uri) estaba = true else n.put(a.get(i))
        if (!estaba) n.put(t.uri)
        o.put(tag, n); prefs.edit().putString("etiquetas_propias", o.toString()).apply()
    }

    private fun showRateSheet(t: Track) {
        val actual = calificaciones().optInt(t.uri, 0)
        showChoiceSheet("Calificar «${t.title}»", null,
            listOf("Sin calificar") + (1..5).map { "★".repeat(it) + "☆".repeat(5 - it) }, actual) { i ->
            calificar(t, i); toast(if (i == 0) "Calificación quitada" else "Calificada con $i ★")
        }
    }

    private fun showTagSheet(t: Track) {
        val tags = etiquetasProp().keys().asSequence().toList().sorted()
        val propias = etiquetasDe(t).toSet()
        val sh = sheet().title("🏷 Etiquetas", t.title)
        tags.forEach { tag -> sh.toggle("🏷", tag, null, checked = tag in propias) { alternarEtiqueta(t, tag) } }
        sh.item("➕", "Nueva etiqueta…", "Por ejemplo: Gym, Coche, Dormir") {
            val campo = android.widget.EditText(this).apply { hint = "Nombre"; setSingleLine(); setPadding(dp(20), dp(12), dp(20), dp(12)) }
            dlg().setTitle("Nueva etiqueta").setView(campo).setNegativeButton("Cancelar", null)
                .setPositiveButton("Crear y poner") { _, _ ->
                    val n = campo.text.toString().trim().take(30)
                    if (n.isNotBlank()) { alternarEtiqueta(t, n); toast("Etiqueta «$n» puesta") }
                }.show()
        }
        sh.show()
    }

    private fun showRatingsTags() {
        val cal = calificaciones()
        val byUri = library.associateBy { it.uri }
        fun conNota(min: Int) = cal.keys().asSequence().filter { cal.optInt(it) >= min }.mapNotNull { byUri[it] }.toList()
        val sh = sheet().title("⭐ Calificaciones y etiquetas", "Mantén presionada una canción → Calificar o Etiquetas")
            .section("Por estrellas")
        listOf(5 to "Cinco estrellas", 4 to "Cuatro estrellas o más", 3 to "Tres estrellas o más").forEach { (n, nombre) ->
            val l = conNota(n)
            sh.item("★", nombre, "${l.size} canciones") { if (l.isEmpty()) toast("Todavía no hay canciones así") else playAndOpen(l.shuffled(), 0) }
        }
        val o = etiquetasProp()
        val tags = o.keys().asSequence().toList().sorted()
        if (tags.isNotEmpty()) sh.section("Mis etiquetas")
        tags.forEach { tag ->
            val a = o.optJSONArray(tag) ?: return@forEach
            val l = (0 until a.length()).mapNotNull { byUri[a.optString(it)] }
            sh.item("🏷", tag, "${l.size} canciones · toca para reproducir") {
                if (l.isEmpty()) toast("Esa etiqueta no tiene canciones") else playAndOpen(l.shuffled(), 0)
            }
        }
        sh.show()
    }

    private fun colaInteligente() {
        if (!prefs.getBoolean("cola_inteligente", false)) return
        val cur = PlayerController.current ?: return
        if (cur.isRadio || cur.isVideo || library.isEmpty()) return
        val recientes = store.recents().take(12).map { it.uri }.toSet()
        val lista = musica().filter { it.uri != cur.uri && it.uri !in recientes }.map { t ->
            val puntos = (if (cur.artist.isNotBlank() && t.artist == cur.artist) 3 else 0) +
                (if (cur.album.isNotBlank() && t.album == cur.album) 2 else 0) +
                (if (cur.genre.isNotBlank() && t.genre == cur.genre) 1 else 0)
            t to puntos + kotlin.random.Random.nextFloat()
        }.sortedByDescending { it.second }.take(25).map { it.first }.shuffled()
        if (lista.isEmpty()) return
        PlayerController.playQueue(this, lista, 0)
        toast("🧠 Cola inteligente: sigo con canciones parecidas")
    }

    // ---------- v1.14.0: PiP, saltar intro/final, alarma, resumen, vigilar carpetas ----------
    private var pipVis = mutableMapOf<View, Int>()
    private var pipMarcoAlto = -1
    private var pipMarcoMargen = -1
    private var pipPadding = intArrayOf()
    private var mediaObserverRegistrado = false
    private var saltoUri: String? = null
    private var saltoFinal = false

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= 26 && PlayerController.current?.isVideo == true && PlayerController.isPlaying &&
            ::panelGrande.isInitialized && panelGrande.visibility == View.VISIBLE) {
            enterVideoPip()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (!::panelGrande.isInitialized) return
        if (pantallaCompleta) {
            if (isInPictureInPictureMode) {
                mainHandler.removeCallbacks(ocultarControlesFullscreen)
                if (::controlesFullscreen.isInitialized) controlesFullscreen.visibility = View.GONE
                if (::ayudaVideo.isInitialized) ayudaVideo.visibility = View.GONE
            } else {
                marcoVideo.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                root.setPadding(0, 0, 0, 0)
                applyImmersive(force = true); mostrarControlesFullscreen()
            }
            marcoVideo.requestLayout(); applyVideoScreenMode(); return
        }
        val marco = findViewById<View>(R.id.marcoVideo) ?: return
        val inner = (panelGrande as? ViewGroup)?.getChildAt(0) as? ViewGroup ?: return
        if (isInPictureInPictureMode) {
            if (pipVis.isEmpty()) {
                pipMarcoAlto = marco.layoutParams.height
                pipMarcoMargen = (marco.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: 0
                pipPadding = intArrayOf(inner.paddingLeft, inner.paddingTop, inner.paddingRight, inner.paddingBottom)
                for (i in 0 until inner.childCount) {
                    val v = inner.getChildAt(i)
                    if (v !== marco) { pipVis[v] = v.visibility; v.visibility = View.GONE }
                }
            }
            marco.layoutParams = marco.layoutParams.apply {
                height = window.decorView.height.coerceAtLeast(1)
                (this as? ViewGroup.MarginLayoutParams)?.topMargin = 0
            }
            inner.setPadding(0, 0, 0, 0)
        } else {
            pipVis.forEach { (v, vis) -> v.visibility = vis }; pipVis.clear()
            marco.layoutParams = marco.layoutParams.apply {
                height = if (pipMarcoAlto > 0) pipMarcoAlto else dp(240)
                (this as? ViewGroup.MarginLayoutParams)?.topMargin =
                    if (pipMarcoMargen >= 0) pipMarcoMargen else dp(14)
            }
            if (pipPadding.size == 4) inner.setPadding(pipPadding[0], pipPadding[1], pipPadding[2], pipPadding[3])
            else inner.setPadding(dp(14), dp(6), dp(14), dp(8))
            pipMarcoAlto = -1; pipMarcoMargen = -1; pipPadding = intArrayOf()
            marco.requestLayout(); applyVideoScreenMode()
        }
    }

    private fun saltarTick() {
        val t = PlayerController.current ?: return
        if (!isPodcastLike(t)) return
        val ini = prefs.getInt("saltar_inicio_s", 0) * 1000
        val fin = prefs.getInt("saltar_final_s", 0) * 1000
        if (t.uri != saltoUri) {
            saltoUri = t.uri; saltoFinal = false
            if (ini > 0 && PlayerController.positionMs < ini) PlayerController.seekTo(ini)
        }
        val dur = PlayerController.durationMs
        if (fin > 0 && !saltoFinal && dur > fin * 3 && dur - PlayerController.positionMs in 1 until fin) {
            saltoFinal = true; PlayerController.next()
        }
    }

    private fun showAlarm() {
        var prog = prefs.getLong("alarma_ms", 0L)
        if (prog in 1..System.currentTimeMillis()) {
            prefs.edit().remove("alarma_ms").apply(); prog = 0L
        }
        val sh = sheet().title("⏰ Alarma musical", "Suena tu música a la hora que elijas")
        if (prog > System.currentTimeMillis()) {
            sh.item("🔔", "Programada", java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale.getDefault()).format(java.util.Date(prog))) {}
            sh.item("🛑", "Cancelar alarma", danger = true) { cancelarAlarma(); toast("Alarma cancelada") }
        }
        val fundido = prefs.getInt("alarma_fundido_s", 30)
        sh.item("🌅", "Despertar con fundido", "El volumen sube poco a poco",
            trailing = if (fundido == 0) "Apagado" else "$fundido s") {
            val v = listOf(0, 15, 30, 60, 120)
            showChoiceSheet("Fundido de la alarma", "Tiempo que tarda en llegar al volumen normal",
                v.map { if (it == 0) "Apagado (suena directo)" else "$it segundos" }, v.indexOf(fundido).coerceAtLeast(0)) { i ->
                prefs.edit().putInt("alarma_fundido_s", v[i]).apply(); showAlarm()
            }
        }
        sh.item("➕", "Elegir hora…", "Usa tus favoritos si tienes 5 o más; si no, todo en aleatorio") {
            // Selector propio en hojas Tu Music Flow, no el reloj del sistema.
            val ahora = java.util.Calendar.getInstance()
            val horaActual = ahora.get(java.util.Calendar.HOUR_OF_DAY)
            val minutoActual = ahora.get(java.util.Calendar.MINUTE)
            showChoiceSheet("⏰ Hora de la alarma", "Primero la hora, luego el minuto exacto",
                (0..23).map { "%02d:00".format(it) }, horaActual) { h ->
                showChoiceSheet("⏰ Minuto · %02d:…".format(h), "Minuto exacto en que suena",
                    (0..59).map { "%02d:%02d".format(h, it) }, minutoActual) { m ->
                    programarAlarma(h, m)
                }
            }
        }
        sh.show()
    }

    private fun alarmaPendingIntent(): android.app.PendingIntent {
        val i = Intent(this, MainActivity::class.java).setAction("com.zakponeck.tumusicflow.ACCION_ALARMA")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return android.app.PendingIntent.getActivity(this, 4242, i,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
    }

    private fun programarAlarma(h: Int, m: Int) {
        val c = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, m); set(java.util.Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        val am = getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val pi = alarmaPendingIntent()
        runCatching { am.setAlarmClock(android.app.AlarmManager.AlarmClockInfo(c.timeInMillis, pi), pi) }
            .onSuccess {
                prefs.edit().putLong("alarma_ms", c.timeInMillis).apply()
                toast("⏰ Alarma a las %02d:%02d. No sobrevive a reiniciar el teléfono.".format(h, m))
            }.onFailure { toast("Android no permitió programar la alarma") }
    }

    private fun cancelarAlarma() {
        runCatching { (getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager).cancel(alarmaPendingIntent()) }
        prefs.edit().remove("alarma_ms").apply()
    }

    /** Dibuja una tarjeta con la carátula, el título y los colores de tu tema, y la comparte como imagen. */
    private fun compartirTarjetaActual() {
        val t = PlayerController.current ?: run { toast("Pon una canción primero"); return }
        val grande = (if (::grandePortada.isInitialized)
            (grandePortada.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap else null)
            ?: (if (::nowArt.isInitialized)
            (nowArt.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap else null)
        val p = palette()
        val w = 1080; val h = 1350
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val acento = playerAccent()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf((acento and 0x00FFFFFF) or 0xFF000000.toInt(), p.bg), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint); paint.shader = null
        if (grande != null) {
            val lado = 760; val x = (w - lado) / 2f; val y = 120f
            val dst = android.graphics.RectF(x, y, x + lado, y + lado)
            val path = android.graphics.Path().apply { addRoundRect(dst, 48f, 48f, android.graphics.Path.Direction.CW) }
            c.save(); c.clipPath(path); c.drawBitmap(grande, null, dst, paint); c.restore()
        } else {
            paint.color = (acento and 0x00FFFFFF) or 0x55000000
            c.drawRoundRect(android.graphics.RectF(160f, 120f, 920f, 880f), 48f, 48f, paint)
            paint.color = Color.WHITE; paint.textSize = 300f; paint.textAlign = android.graphics.Paint.Align.CENTER
            c.drawText("♪", w / 2f, 600f, paint)
        }
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.color = Color.WHITE; paint.isFakeBoldText = true; paint.textSize = 64f
        c.drawText(t.title.take(34) + if (t.title.length > 34) "…" else "", w / 2f, 1030f, paint)
        paint.isFakeBoldText = false; paint.textSize = 46f; paint.color = Color.argb(210, 255, 255, 255)
        c.drawText(t.subtitle.take(40), w / 2f, 1100f, paint)
        paint.textSize = 34f; paint.color = Color.argb(150, 255, 255, 255)
        c.drawText("♪ Tu Music Flow", w / 2f, 1270f, paint)
        runCatching {
            val dir = java.io.File(cacheDir, "compartir").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val f = java.io.File(dir, "ahora-suena.png")
            f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.compartir", f)
            val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_TEXT, "🎵 ${t.title} — ${t.subtitle}").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "Compartir lo que suena"))
        }.onFailure { toast("No pude crear la imagen: ${it.message}") }
        bmp.recycle()
    }

    private fun showResumen() {
        val counts = store.playCounts()
        val byUri = (library + store.recents() + store.tracks(PlaylistStore.FAVORITES)).associateBy { it.uri }
        val played = counts.entries.mapNotNull { (u, n) -> byUri[u]?.let { it to n } }
        if (played.isEmpty()) { toast("Escucha un poco de música y vuelve aquí"); return }
        val canciones = played.sortedByDescending { it.second }.take(5)
        val artistas = played.filter { it.first.artist.isNotBlank() }.groupBy { it.first.artist }
            .mapValues { e -> e.value.sumOf { it.second } }.entries.sortedByDescending { it.value }.take(5)
        val (racha, mejor) = store.listenStreak()
        val horas = store.listenMsTotal() / 3_600_000.0
        val texto = buildString {
            append("🎁 Mi resumen en Tu Music Flow\n\n")
            append("⏱ %.1f horas escuchadas\n".format(java.util.Locale.US, horas))
            append("🔥 Racha: $racha días (mejor: $mejor)\n\n🎵 Canciones top\n")
            canciones.forEachIndexed { i, (t, n) -> append("${i + 1}. ${t.title}${if (t.artist.isNotBlank()) " — ${t.artist}" else ""} ($n)\n") }
            append("\n🎤 Artistas top\n")
            artistas.forEachIndexed { i, e -> append("${i + 1}. ${e.key} (${e.value})\n") }
        }
        dlg().setTitle("🎁 Tu resumen").setMessage(texto).setNegativeButton("Cerrar", null)
            .setPositiveButton("Compartir") { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, texto), "Compartir resumen"))
            }.show()
    }

    // Canciones nuevas: recarga la biblioteca sola (con la app abierta).
    private val recargaRunnable = Runnable { loadLibrary() }
    private val mediaObserver = object : android.database.ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!prefs.getBoolean("pro_vigilar", true)) return
            mainHandler.removeCallbacks(recargaRunnable); mainHandler.postDelayed(recargaRunnable, 4000)
        }
    }

    // ---------- duplicados: exactos y parecidos, con copia recomendada ----------
    private fun dupNorm(text: String): String {
        var t = sinAcentos(text)
        // Quita coletillas que no cambian la canción: (feat. X), [Remastered], etc.
        t = t.replace(Regex("\\((feat\\.?|ft\\.?|featuring|remaster(ed)?|deluxe|explicit|clean|bonus track)[^)]*\\)"), " ")
        t = t.replace(Regex("\\[(feat\\.?|ft\\.?|featuring|remaster(ed)?|deluxe|explicit|clean|bonus track)[^\\]]*\\]"), " ")
        t = t.replace(Regex("\\s+(feat\\.?|ft\\.?|featuring)\\s+.*$"), "")
        t = t.replace(Regex("^\\s*\\d{1,3}[.\\-\\s]+"), "")
        t = t.replace(Regex("[^a-z0-9]+"), " ").trim().replace(Regex("\\s+"), " ")
        return t
    }

    private fun dupCalidad(t: Track): Long =
        (if (t.isFlac) 10_000_000_000L else 0L) + t.bitrate * 1000L + t.sizeBytes

    private fun showDuplicates() {
        val canciones = library.filter { !it.isRadio && !it.isVideo && !it.isCloud }
        // Agrupa por título+artista normalizados y dentro junta duraciones cercanas (±3 s).
        val porClave = canciones.groupBy { dupNorm(it.title) + "|" + dupNorm(it.artist) }
        data class Grupo(val copias: List<Track>, val exacto: Boolean, val recuperable: Long)
        val grupos = mutableListOf<Grupo>()
        for ((_, lista) in porClave) {
            if (lista.size < 2) continue
            val ordenadas = lista.sortedBy { it.durationMs }
            var cluster = mutableListOf(ordenadas.first())
            fun cerrar() {
                if (cluster.size > 1) {
                    val exacta = cluster.all { it.sizeBytes > 0 } &&
                        cluster.map { it.sizeBytes }.distinct().size == 1 &&
                        (cluster.maxOf { it.durationMs } - cluster.minOf { it.durationMs }) <= 2000
                    val recomendada = cluster.maxByOrNull { dupCalidad(it) }!!
                    grupos += Grupo(cluster.toList(), exacta,
                        cluster.sumOf { it.sizeBytes } - recomendada.sizeBytes)
                }
            }
            for (t in ordenadas.drop(1)) {
                if (t.durationMs - cluster.first().durationMs <= 3000) cluster += t
                else { cerrar(); cluster = mutableListOf(t) }
            }
            cerrar()
        }
        grupos.sortWith(compareByDescending<Grupo> { it.exacto }
            .thenByDescending { it.recuperable }.thenByDescending { it.copias.size })
        val totalRecuperable = grupos.sumOf { it.recuperable }
        fun mb(bytes: Long) = "%.1f MB".format(bytes / 1048576.0)
        val sh = sheet().title("🧹 Duplicados",
            if (grupos.isEmpty()) "No encontré canciones repetidas"
            else "${grupos.size} grupos · podrías recuperar ${mb(totalRecuperable)}")
        if (grupos.isNotEmpty()) {
        sh.item("ℹ", "Cómo leerlo",
                "Exacto = mismo tamaño y duración. Parecido = mismo título/artista y duración cercana " +
                    "(feat./remaster no cuentan). Nada se borra solo: tú eliges copia por copia.") {}
        }
        grupos.take(60).forEach { grupo ->
            val t = grupo.copias.first()
            val recomendada = grupo.copias.maxByOrNull { dupCalidad(it) }!!
            sh.item(if (grupo.exacto) "🎵" else "🎶", t.title,
                "${if (grupo.exacto) "Exacto" else "Parecido"} · ${grupo.copias.size} copias · ${t.artist} · " +
                    "${formatTime(t.durationMs)} · recuperas ${mb(grupo.recuperable)}") {
                val inner = sheet().title(t.title,
                    "${grupo.copias.size} copias · conserva la recomendada y borra las demás si quieres")
                grupo.copias.sortedByDescending { dupCalidad(it) }.forEach { copia ->
                    val esRec = copia.uri == recomendada.uri
                    val kbps = if (copia.bitrate > 0) " · ${copia.bitrate / 1000} kbps" else ""
                    inner.item(if (esRec) "✅" else "📁",
                        (if (esRec) "Conservar (recomendada) · " else "Borrar copia · ") +
                            copia.folder.ifBlank { "Sin carpeta" },
                        "${copia.formatLabel}$kbps · ${mb(copia.sizeBytes)} · ${formatTime(copia.durationMs)}" +
                            if (copia.fileName.isNotBlank()) " · ${copia.fileName}" else "",
                        danger = !esRec) {
                        if (esRec) toast("Esta es la de mejor calidad; borra las otras copias")
                        else askDeleteFile(copia)
                    }
                }
                inner.show()
            }
        }
        if (grupos.size > 60) sh.item("ℹ", "Y ${grupos.size - 60} grupos más",
            "Borra algunos y vuelve a abrir Duplicados") {}
        sh.show()
    }

    // ---------- EQ por canción (prioridad: canción > género > tu EQ base) ----------
    private fun eqPorCancion(): org.json.JSONObject =
        runCatching { org.json.JSONObject(prefs.getString("eq_por_cancion", "{}")) }
            .getOrDefault(org.json.JSONObject())

    private fun eqCancionLabel(track: Track): String {
        val v = eqPorCancion().optString(track.uri, "")
        return when {
            v.isBlank() -> "Sin EQ propio (usa género o tu EQ)"
            v.startsWith("custom:") -> "Curva propia guardada"
            else -> "Preset: $v"
        }
    }

    private fun showSongEq(track: Track) {
        val actual = eqPorCancion().optString(track.uri, "")
        val opciones = listOf("Sin EQ propio", "Usar mi curva actual") + eqPresetsPropios.map { it.first }
        val indice = when {
            actual.isBlank() -> 0
            actual.startsWith("custom:") -> 1
            else -> opciones.indexOf(actual).coerceAtLeast(0)
        }
        showChoiceSheet("🎚 EQ para «${track.title}»",
            "Al sonar esta canción se aplica solo; al pasar a otra vuelve tu EQ base. " +
                "«Usar mi curva actual» guarda las bandas y el preamp de ahora.",
            opciones, indice) { i ->
            val mapa = eqPorCancion()
            when (i) {
                0 -> mapa.remove(track.uri)
                1 -> {
                    val gains = eq10Gains().joinToString(",") { "%.1f".format(java.util.Locale.US, it) }
                    mapa.put(track.uri, "custom:$gains;${"%.1f".format(java.util.Locale.US, prefs.getFloat("eq10_pre", 0f))}")
                }
                else -> mapa.put(track.uri, opciones[i])
            }
            // Tope sano: máximo 2000 canciones con EQ propio.
            while (mapa.length() > 2000) mapa.remove(mapa.keys().next())
            prefs.edit().putString("eq_por_cancion", mapa.toString())
                .putBoolean("eq_cancion_on", true).apply()
            toast(when (i) {
                0 -> "EQ propio quitado de «${track.title}»"
                1 -> "Curva actual guardada para «${track.title}» 🎚"
                else -> "Preset ${opciones[i]} para «${track.title}» 🎚"
            })
            // Si es la que suena, aplícalo ya.
            if (PlayerController.current?.uri == track.uri) {
                lastTrackEqUri = null; applyTrackEq(track, force = true)
            }
        }
    }

    private fun showSongEqList() {
        val mapa = eqPorCancion()
        val asignadas = library.filter { mapa.has(it.uri) }
        val sh = sheet().title("🎵 Ecualizador por canción",
            "Manten presionada una canción → «EQ para esta canción». Prioridad: canción, luego género, luego tu EQ base.")
            .toggle("🎵", "Activar EQ por canción", null,
                checked = prefs.getBoolean("eq_cancion_on", true)) { on ->
                prefs.edit().putBoolean("eq_cancion_on", on).apply()
                if (!on && prefs.getBoolean("eq_override_on", false)) restoreEqBase()
            }
        if (asignadas.isEmpty()) {
            sh.item("ℹ", "Ninguna canción con EQ propio todavía",
                "Manten presionada una canción y elige preset o tu curva actual") {}
        }
        asignadas.take(60).forEach { t ->
            sh.item("🎵", t.title, "${t.artist} · ${eqCancionLabel(t)}") { showSongEq(t) }
        }
        if (mapa.length() > asignadas.size) {
            sh.item("ℹ", "${mapa.length() - asignadas.size} asignaciones de canciones que ya no están",
                "Se quedan guardadas por si vuelven; no ocupan casi nada") {}
        }
        sh.show()
    }

    private fun snapshotEqBase() {
        prefs.edit()
            .putBoolean("eq_base_on", prefs.getBoolean("eq10_on", false))
            .putFloat("eq_base_pre", prefs.getFloat("eq10_pre", 0f))
            .putString("eq_base_gains", prefs.getString("eq10_gains", null))
            .putString("eq_base_preset", prefs.getString("eq10_preset", null))
            .apply()
    }

    private fun restoreEqBase() {
        val on = prefs.getBoolean("eq_base_on", false)
        val pre = prefs.getFloat("eq_base_pre", 0f)
        val gains = FloatArray(10)
        prefs.getString("eq_base_gains", null)?.split(",")?.forEachIndexed { i, v ->
            if (i < 10) { val f = v.toFloatOrNull() ?: 0f; gains[i] = if (f.isFinite()) f.coerceIn(-12f, 12f) else 0f }
        }
        val preset = prefs.getString("eq_base_preset", null)
        prefs.edit().putBoolean("eq_override_on", false).remove("eq_override_uri")
            .putBoolean("eq10_on", on).putFloat("eq10_pre", pre)
            .putString("eq10_gains", gains.joinToString(",") { "%.1f".format(java.util.Locale.US, it) })
            .apply { if (preset != null) putString("eq10_preset", preset) else remove("eq10_preset") }
            .apply()
        Eq10.set(on, pre, gains)
    }

    private var lastTrackEqUri: String? = null
    private fun applyTrackEq(track: Track?, force: Boolean = false) {
        if (track == null) return
        if (!force && track.uri == lastTrackEqUri) return
        lastTrackEqUri = track.uri
        // ¿Qué EQ toca? Canción > género > ninguno (volver a la base).
        var presetNombre: String? = null
        var curva: FloatArray? = null
        var pre = prefs.getFloat("eq10_pre", 0f)
        var origen = ""
        if (prefs.getBoolean("eq_cancion_on", true) && !track.isRadio) {
            val v = eqPorCancion().optString(track.uri, "")
            when {
                v.startsWith("custom:") -> {
                    val partes = v.removePrefix("custom:").split(";")
                    val g = FloatArray(10)
                    partes.getOrNull(0)?.split(",")?.forEachIndexed { i, x ->
                        if (i < 10) { val f = x.toFloatOrNull() ?: 0f; g[i] = if (f.isFinite()) f.coerceIn(-12f, 12f) else 0f }
                    }
                    curva = g; presetNombre = "🎵 ${track.title}"
                    pre = (partes.getOrNull(1)?.toFloatOrNull() ?: pre).let { if (it.isFinite()) it.coerceIn(-12f, 12f) else 0f }
                    origen = "canción"
                }
                v.isNotBlank() -> {
                    curva = eqPresetsPropios.firstOrNull { it.first == v }?.second
                    presetNombre = v; origen = "canción"
                }
            }
        }
        if (curva == null && prefs.getBoolean("eq_genero_on", false) && track.genre.isNotBlank()) {
            val preset = prefs.getString("eq_gen_" + track.genre.lowercase(), null)
            curva = preset?.let { name -> eqPresetsPropios.firstOrNull { it.first == name }?.second }
            if (curva != null) { presetNombre = preset; origen = "género ${track.genre}" }
        }
        if (curva == null) {
            if (prefs.getBoolean("eq_override_on", false)) restoreEqBase()
            return
        }
        if (!prefs.getBoolean("eq_override_on", false)) snapshotEqBase()
        prefs.edit().putBoolean("eq_override_on", true).putString("eq_override_uri", track.uri)
            .putBoolean("eq10_on", true).putFloat("eq10_pre", pre)
            .putString("eq10_gains", curva.joinToString(",") { "%.1f".format(java.util.Locale.US, it) })
            .apply { if (presetNombre != null) putString("eq10_preset", presetNombre) else remove("eq10_preset") }
            .apply()
        Eq10.set(true, pre, curva.copyOf())
        if (origen.isNotBlank()) toast("Ecualizador $presetNombre ($origen) 🎚")
    }

    private fun showGenreEq() {
        val generos = library.map { it.genre }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(30)
        val sh = sheet().title("🎚 Ecualizador por género",
            "Al sonar ese género se aplica su preset solo (el EQ por canción manda más)")
            .toggle("🎸", "Activar ecualizador por género", null,
                checked = prefs.getBoolean("eq_genero_on", false)) { on ->
                prefs.edit().putBoolean("eq_genero_on", on).apply()
            }
            .item("🎵", "Ecualizador por canción", "Preset o curva propia por canción") { showSongEqList() }
        if (generos.isEmpty()) sh.item("ℹ", "Sin géneros en tus archivos", null) {}
        generos.forEach { (genero, n) ->
            val actual = prefs.getString("eq_gen_" + genero.lowercase(), null)
            sh.item("🎸", genero, "$n canciones", trailing = actual ?: "Sin preset") {
                val opciones = listOf("Sin preset") + eqPresetsPropios.map { it.first }
                showChoiceSheet("Preset para $genero", null, opciones,
                    opciones.indexOf(actual ?: "Sin preset")) { i ->
                    if (i == 0) prefs.edit().remove("eq_gen_" + genero.lowercase()).apply()
                    else prefs.edit().putString("eq_gen_" + genero.lowercase(), opciones[i]).apply()
                    showGenreEq()
                }
            }
        }
        sh.show()
    }

    private var lastSubtitleUri: String? = null
    private fun maybeAttachSavedSubtitle(track: Track?) {
        if (track == null || !track.isVideo || track.uri == lastSubtitleUri) return
        lastSubtitleUri = track.uri
        val key = Integer.toHexString(track.uri.hashCode())
        val saved = prefs.getString("sub_$key", null)
        if (!saved.isNullOrBlank()) {
            PlayerController.setExternalSubtitle(track.uri, saved,
                prefs.getString("submime_$key", "application/x-subrip") ?: "application/x-subrip")
            // Re-adjuntar solo si ya está sonando este video sin subtítulo externo.
            mainHandler.postDelayed({
                if (PlayerController.current?.uri == track.uri) {
                    PlayerController.attachSubtitleToCurrent(saved,
                        prefs.getString("submime_$key", "application/x-subrip") ?: "application/x-subrip")
                }
            }, 600)
            return
        }
        Thread {
            val found = MusicRepository.findSidecarSubtitle(this, track)
            if (found != null) runOnUiThread {
                if (PlayerController.current?.uri == track.uri) {
                    PlayerController.attachSubtitleToCurrent(found.first, found.second)
                    toast("Subtítulo junto al video activado 💬")
                }
            }
        }.start()
    }

    // ---------- Nubes OAuth (solo lectura, sin contraseña en la app) ----------
    private fun showClouds() {
        val sh = sheet().title("☁ Nubes", "OAuth oficial en el navegador del proveedor · música y sync de listas")
        CloudProvider.values().forEach { prov ->
            val connected = CloudStore.isConnected(this, prov)
            val clientOk = prov == CloudProvider.DRIVE || prov == CloudProvider.WEBDAV ||
                CloudStore.clientId(this, prov).isNotBlank()
            val estado = when {
                connected -> "Conectado · toca para ver tu música"
                !clientOk -> "Falta registrar tu app y pegar el ID público"
                else -> "Toca para iniciar sesión oficial"
            }
            sh.item(prov.icon, prov.label, estado) { cloudProviderMenu(prov) }
        }
        sh.section("Tu servidor")
        sh.item("🖥", "Subsonic, Jellyfin o Plex", "Tu biblioteca en tu servidor, sin streaming") { showMediaServers() }
        sh.item("📁", "Carpeta offline", "Descargas en la carpeta que elijas") { showOfflineFolder() }
        sh.section("No disponible con OAuth")
        sh.item("🔐", "MEGA", "Sin OAuth oficial para terceros: pediría correo y contraseña") {
            dlg().setTitle("MEGA")
                .setMessage("MEGA no ofrece OAuth oficial para que una app de terceros lea tu biblioteca sin tu contraseña. Su SDK oficial inicia sesión con correo y contraseña y descifra en el cliente.\n\nPor seguridad no lo agregué: Tu Music Flow no te pedirá tu contraseña de MEGA. Alternativas: descargar tus canciones al teléfono o servirlas por WebDAV desde una computadora con MEGAcmd.")
                .setPositiveButton("Entendido", null).show()
        }
        sh.show()
    }

    private fun cloudProviderMenu(prov: CloudProvider) {
        val connected = CloudStore.isConnected(this, prov)
        val sh = sheet().title("${prov.icon} ${prov.label}",
            if (connected) "Conectado · música, offline y sync listas" else "Inicio de sesión oficial, sin contraseña en la app")
        if (connected) {
            sh.item("🎵", "Ver mi música", "Listar audios de ${prov.label}") { loadCloud(prov) }
            sh.item("🔄", "Actualizar lista", "Vuelve a leer la nube (sin cache)") { loadCloud(prov, force = true) }
            sh.item("⬆", "Subir listas a esta nube", "Sync JSON: listas, favoritos y ajustes") { syncPlaylistsCloud(prov, true) }
            sh.item("⬇", "Bajar listas de esta nube", "Aplica la copia guardada en ${prov.label}") { syncPlaylistsCloud(prov, false) }
            sh.item("📂", "Sincronizar carpetas", "Elige carpetas para tenerlas sin internet") { showSyncCarpetas(prov) }
            sh.item("💾", "Nube offline", "Descargar para escuchar sin internet") { showCloudOffline() }
            sh.item("🔌", "Desconectar", "Borra los tokens guardados en este teléfono", danger = true) {
                CloudStore.disconnect(this, prov); cloudCache.remove(prov)
                if (cloudProviderActual == prov) { cloudTracks = emptyList(); cloudLabel = ""; cloudProviderActual = null }
                toast("${prov.label} desconectado"); refresh()
            }
        } else {
            sh.item("🔑", "Iniciar sesión oficial", "Se abre la página de ${prov.label}") { startCloudLogin(prov) }
        }
        if (prov != CloudProvider.DRIVE && prov != CloudProvider.WEBDAV) {
            sh.item("⚙", "ID público de tu app", CloudStore.clientId(this, prov).ifBlank { "Sin configurar" }) {
                askCloudClientId(prov)
            }
        }
        if (prov == CloudProvider.BOX) {
            sh.item("🔐", "Secreto de tu app Box", if (CloudStore.secret(this, "box_secret").isNullOrBlank()) "Sin configurar" else "Guardado cifrado") {
                askBoxSecret()
            }
        }
        sh.item("ℹ", "Cómo configurarlo", "Registro OAuth paso a paso") { showCloudHelp(prov) }
        sh.show()
    }

    private fun askCloudClientId(prov: CloudProvider) {
        val input = EditText(this).apply {
            setText(CloudStore.clientId(this@MainActivity, prov)); hint = "Client ID / App key público"
            isSingleLine = true
        }
        dlg().setTitle("⚙ ${prov.label}: ID público")
            .setMessage("Pega solo el identificador público de tu app registrada en ${prov.label}. No es tu contraseña.\n\nRedirect URI a registrar:\n${CloudApi.redirectUri(prov)}")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                CloudStore.setClientId(this, prov, input.text.toString())
                toast("ID guardado. Ahora inicia sesión oficial 🔑")
                cloudProviderMenu(prov)
            }.show()
    }

    private fun askBoxSecret() {
        val input = EditText(this).apply {
            hint = "Client secret de tu app Box"; isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        dlg().setTitle("🔐 Secreto de tu app Box")
            .setMessage("Box exige el secreto de la app registrada para cambiar el código OAuth por token. No es tu contraseña de Box. Queda cifrado con Android Keystore en este teléfono y nunca va al repo.")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar cifrado") { _, _ ->
                CloudStore.putSecret(this, "box_secret", input.text.toString().trim())
                toast("Secreto Box guardado cifrado 🔐")
                cloudProviderMenu(CloudProvider.BOX)
            }.show()
    }

    private fun showCloudHelp(prov: CloudProvider) {
        val text = when (prov) {
            CloudProvider.DRIVE -> DriveAuth.ayuda
            CloudProvider.DROPBOX -> "1. dropbox.com/developers/apps → Create app → Scoped access → Full Dropbox.\n2. Permissions: files.metadata.read, files.content.read y files.content.write (sync listas). Submit.\n3. Settings → Redirect URIs agrega:\n${CloudApi.redirectUri(prov)}\n4. Copia la App key y pégala en “ID público de tu app”.\n5. Inicia sesión oficial (PKCE, sin secreto)."
            CloudProvider.ONEDRIVE -> "1. Microsoft Entra → Registros de aplicaciones → Nuevo registro, cuentas personales y organizativas.\n2. Autenticación → Agregar plataforma Android: paquete com.zakponeck.tumusicflow y huella de firma SHA-1 B7:B4:4E:A1:14:84:B5:E2:C7:0A:EE:43:AA:A3:15:8C:72:5A:0D:24\n   Redirect resultante:\n${CloudApi.redirectUri(prov)}\n3. Permisos API delegados: Microsoft Graph Files.ReadWrite y offline_access.\n4. Copia el ID de aplicación (cliente) y pégalo en “ID público de tu app”.\n5. Inicia sesión oficial (PKCE, sin secreto)."
            CloudProvider.BOX -> "1. Box Developer Console → Create Platform App → Custom App → User Authentication (OAuth 2.0).\n2. Configuration → OAuth 2.0 Redirect URI:\n${CloudApi.redirectUri(prov)}\n3. Application Scopes: Read and write all files and folders (sync listas).\n4. Copia Client ID a “ID público” y Client Secret a “Secreto de tu app Box” (Box lo exige; queda cifrado).\n5. Inicia sesión oficial."
            CloudProvider.PCLOUD -> "1. docs.pcloud.com/my_apps → crea tu app.\n2. Redirect URI:\n${CloudApi.redirectUri(prov)}\n3. Copia el Client ID y pégalo en “ID público de tu app”.\n4. Inicia sesión oficial: pCloud devuelve el token a la app, sin contraseña."
            CloudProvider.WEBDAV -> "Nextcloud: escribe la dirección de tu servidor (https://…) y se abre su Login Flow oficial en el navegador; la app recibe una contraseña de aplicación revocable, nunca tu contraseña principal.\n\nWebDAV genérico: servidor, usuario y contraseña de aplicación/token de tu proveedor (no tu contraseña principal)."
        }
        dlg().setTitle("ℹ ${prov.label}").setMessage(text).setPositiveButton("Entendido", null).show()
    }

    private fun startCloudLogin(prov: CloudProvider) {
        when (prov) {
            CloudProvider.DRIVE -> {
                // Normal: Google Identity oficial. Libre (F-Droid): sin GMS,
                // DriveAuth explica el límite y sugiere otra nube/WebDAV.
                DriveAuth.iniciar(
                    this,
                    lanzarResolucion = { req -> driveAuth.launch(req) },
                    onToken = { token ->
                        CloudStore.saveTokens(this, CloudProvider.DRIVE, token, null, 3600)
                        toast("Google Drive conectado ☁")
                        loadCloud(CloudProvider.DRIVE)
                    },
                    onError = { msg -> toast(msg); showCloudHelp(CloudProvider.DRIVE) }
                )
            }
            CloudProvider.WEBDAV -> askWebDavServer()
            else -> {
                if (CloudStore.clientId(this, prov).isBlank()) {
                    toast("Primero pega el ID público de tu app ${prov.label}")
                    askCloudClientId(prov)
                    return
                }
                val verifier = CloudApi.newVerifier()
                val state = CloudApi.newState()
                CloudStore.putPlain(this, "oauth_verifier_${prov.id}", verifier)
                CloudStore.putPlain(this, "oauth_state_${prov.id}", state)
                val url = CloudApi.authorizeUrl(this, prov, verifier, state)
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.onFailure { toast("No se pudo abrir el navegador") }
            }
        }
    }

    private fun askWebDavServer() {
        val input = EditText(this).apply {
            setText(CloudStore.plain(this@MainActivity, "webdav_server").orEmpty())
            hint = "https://tu-nextcloud.example.com"; isSingleLine = true
        }
        dlg().setTitle("🌐 WebDAV / Nextcloud")
            .setMessage("Nextcloud: solo la dirección del servidor; el inicio de sesión oficial se abre en tu navegador.\n\nWebDAV genérico: escribe la URL completa de la carpeta WebDAV y luego usuario + contraseña de aplicación/token.")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("WebDAV genérico") { _, _ -> askWebDavGeneric(input.text.toString().trim()) }
            .setPositiveButton("Nextcloud oficial") { _, _ ->
                val server = input.text.toString().trim().trimEnd('/')
                if (!server.startsWith("https://")) { toast("Escribe la dirección https de tu Nextcloud"); return@setPositiveButton }
                CloudStore.putPlain(this, "webdav_server", server)
                startNextcloudLogin(server)
            }.show()
    }

    private fun askWebDavGeneric(baseInput: String) {
        val col = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val base = EditText(this).apply { setText(baseInput); hint = "URL WebDAV https://…/remote.php/dav/files/USUARIO"; isSingleLine = true }
        val user = EditText(this).apply { hint = "Usuario"; isSingleLine = true }
        val pass = EditText(this).apply {
            hint = "Contraseña de aplicación / token (no la principal)"; isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        col.addView(base); col.addView(user); col.addView(pass)
        dlg().setTitle("🌐 WebDAV genérico").setView(col)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar y listar") { _, _ ->
                val b = base.text.toString().trim().trimEnd('/')
                if (!b.startsWith("https://") || user.text.isBlank() || pass.text.isBlank()) {
                    toast("Falta URL https, usuario o contraseña de aplicación"); return@setPositiveButton
                }
                CloudStore.putPlain(this, "webdav_base", b)
                CloudStore.putPlain(this, "webdav_user", user.text.toString().trim())
                CloudStore.putSecret(this, "webdav_pass", pass.text.toString())
                CloudStore.saveTokens(this, CloudProvider.WEBDAV, "webdav", null, 0)
                loadCloud(CloudProvider.WEBDAV)
            }.show()
    }

    private fun startNextcloudLogin(server: String) {
        toast("Abriendo inicio de sesión Nextcloud 🌐")
        Thread {
            val result = runCatching {
                val resp = CloudApi.request("$server/index.php/login/v2", "POST",
                    headers = mapOf("OCS-APIRequest" to "true"))
                if (resp.code !in 200..299) error("Nextcloud respondió HTTP ${resp.code}")
                val obj = org.json.JSONObject(resp.body)
                val poll = obj.getJSONObject("poll")
                val loginUrl = obj.getString("login")
                val endpoint = poll.getString("endpoint")
                val token = poll.getString("token")
                runOnUiThread {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(loginUrl))) }
                }
                val deadline = System.currentTimeMillis() + 20 * 60_000L
                var done: org.json.JSONObject? = null
                while (System.currentTimeMillis() < deadline && done == null) {
                    Thread.sleep(3000)
                    val pollResp = CloudApi.request(endpoint, "POST", formBody = mapOf("token" to token))
                    if (pollResp.code in 200..299) done = org.json.JSONObject(pollResp.body)
                }
                val final = done ?: error("Nextcloud tardó demasiado; intenta de nuevo")
                val srv = final.optString("server").ifBlank { server }.trimEnd('/')
                val loginName = final.optString("loginName")
                val appPassword = final.optString("appPassword")
                if (loginName.isBlank() || appPassword.isBlank()) error("Nextcloud no devolvió credenciales de aplicación")
                CloudStore.putPlain(this, "webdav_base", "$srv/remote.php/dav/files/${Uri.encode(loginName)}")
                CloudStore.putPlain(this, "webdav_user", loginName)
                CloudStore.putSecret(this, "webdav_pass", appPassword)
                CloudStore.saveTokens(this, CloudProvider.WEBDAV, "nextcloud", null, 0)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { toast("Nextcloud conectado 🌐"); loadCloud(CloudProvider.WEBDAV) }
                    .onFailure { toast("Nextcloud: ${it.message ?: "no se pudo conectar"}") }
            }
        }.start()
    }

    private fun loadCloud(prov: CloudProvider, force: Boolean = false) {
        tab = Tab.NUBES; openPlaylist = null; category = null; categoryValue = null
        cloudProviderActual = prov; cloudLabel = prov.label
        val cached = cloudCache[prov]
        if (!force && cached != null &&
            System.currentTimeMillis() - cached.first < 10 * 60_000L) {
            cloudTracks = cached.second; refresh()
            toast("${prov.label}: ${cached.second.size} canciones (cache, Actualizar para re-leer) ☁")
            return
        }
        refresh()
        toast("Leyendo ${prov.label} ☁")
        Thread {
            val result = runCatching { CloudApi.list(this, prov) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { tracks ->
                    cloudCache[prov] = System.currentTimeMillis() to tracks
                    cloudTracks = tracks; cloudLabel = prov.label; cloudProviderActual = prov
                    tab = Tab.NUBES; refresh()
                    toast("${prov.label}: ${tracks.size} canciones ☁")
                }.onFailure { e ->
                    toast("${prov.label}: ${e.message ?: "no se pudo leer"}")
                    if (!CloudStore.isConnected(this, prov)) cloudProviderMenu(prov)
                }
            }
        }.start()
    }

    /** Regreso del navegador OAuth: tumusicflow://oauth/<prov> o msauth://… */
    private fun handleOAuthIntent(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        val prov: CloudProvider = when {
            data.scheme == "msauth" -> CloudProvider.ONEDRIVE
            data.scheme == "tumusicflow" && data.host == "oauth" ->
                CloudProvider.values().firstOrNull { it.id == data.pathSegments.firstOrNull() } ?: return false
            else -> return false
        }
        val expectedState = CloudStore.plain(this, "oauth_state_${prov.id}")
        val params = mutableMapOf<String, String>()
        data.queryParameterNames.forEach { params[it] = data.getQueryParameter(it).orEmpty() }
        data.fragment?.split("&")?.forEach { pair ->
            val kv = pair.split("=", limit = 2)
            if (kv.size == 2) params[Uri.decode(kv[0])] = Uri.decode(kv[1])
        }
        if (expectedState.isNullOrBlank() || params["state"] != expectedState) {
            toast("${prov.label}: regreso OAuth no válido"); return true
        }
        CloudStore.putPlain(this, "oauth_state_${prov.id}", null)
        val error = params["error"]
        if (!error.isNullOrBlank()) {
            toast("${prov.label}: ${params["error_description"] ?: error}"); return true
        }
        if (prov == CloudProvider.PCLOUD) {
            val token = params["access_token"]
            if (token.isNullOrBlank()) { toast("pCloud no devolvió token"); return true }
            val host = params["hostname"]?.takeIf { it == "api.pcloud.com" || it == "eapi.pcloud.com" }
                ?: if (params["locationid"] == "2") "eapi.pcloud.com" else "api.pcloud.com"
            CloudStore.putPlain(this, "pcloud_host", host)
            CloudStore.saveTokens(this, prov, token, null, 0)
            toast("pCloud conectado ☁")
            loadCloud(prov)
            return true
        }
        val code = params["code"]
        if (code.isNullOrBlank()) { toast("${prov.label} no devolvió código OAuth"); return true }
        val verifier = CloudStore.plain(this, "oauth_verifier_${prov.id}").orEmpty()
        CloudStore.putPlain(this, "oauth_verifier_${prov.id}", null)
        toast("Conectando ${prov.label} ☁")
        Thread {
            val result = runCatching { CloudApi.exchangeCode(this, prov, code, verifier) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { toast("${prov.label} conectado ☁"); loadCloud(prov) }
                    .onFailure { toast("${prov.label}: ${it.message ?: "no se pudo conectar"}") }
            }
        }.start()
        return true
    }

    private fun showCast() {
        com.zakponeck.tumusicflow.cast.CastManager.showPicker(this, PlayerController.current)
    }

    /** DLNA/UPnP: buscar televisores/receptores en el Wi-Fi y enviar lo que suena. */
    private fun showDlna(trackElegida: Track? = null) {
        val track = trackElegida ?: PlayerController.current ?: store.recents().firstOrNull()
        if (track == null) { toast("Elige una canción y manténla presionada → Enviar por DLNA/UPnP 📺"); return }
        if (track.isCloud) {
            toast("Las canciones de nube no van por DLNA; descárgala offline primero")
            return
        }
        val buscando = sheet().title("📺 DLNA", "Buscando equipos en tu Wi-Fi…")
            .item("⏳", "Buscando…", "Televisores y receptores DLNA/UPnP") {}
        buscando.show()
        com.zakponeck.tumusicflow.cast.DlnaManager.discover(this) { devices ->
            if (isFinishing || isDestroyed) return@discover
            buscando.dismiss()
            if (devices.isEmpty()) {
                dlg().setTitle("📺 DLNA")
                    .setMessage("No se encontró ningún equipo DLNA en tu Wi-Fi.\n\n" +
                        "Revisa que el televisor/receptor esté encendido, en el mismo Wi-Fi que el teléfono " +
                        "y con DLNA/UPnP activado. Algunos routers aíslan los equipos entre sí (aislamiento AP).")
                    .setPositiveButton("Buscar de nuevo") { _, _ -> showDlna(track) }
                    .setNegativeButton("Cerrar", null).show()
                return@discover
            }
            val sh = sheet().title("📺 Enviar por DLNA", track.title.take(60))
            devices.forEach { device ->
                val host = runCatching { java.net.URI(device.location).host }.getOrNull().orEmpty()
                sh.item("📺", device.name,
                    listOf(device.model, host).filter { it.isNotBlank() }.joinToString(" · ")) {
                    toast("Enviando a ${device.name}…")
                    com.zakponeck.tumusicflow.cast.DlnaManager.send(this, device, track) { ok, msg ->
                        if (isFinishing || isDestroyed) return@send
                        toast(msg)
                        if (ok) {
                            if (PlayerController.isPlaying && PlayerController.current?.uri == track.uri) PlayerController.toggle()
                            showDlnaControls()
                        }
                    }
                }
            }
            sh.show()
        }
    }

    /** Compartir el archivo: Bluetooth directo, Wi-Fi Direct/Nearby y selector Android. */
    private fun showShareTrack(track: Track) {
        val esArchivo = !track.isRadio && !track.isCloud && track.uri.startsWith("content://")
        val sh = sheet().trackHeader(track)
        if (esArchivo) {
            sh.item("🔵", "Enviar por Bluetooth", "Elige el teléfono o equipo emparejado") { shareTrackFile(track, "bluetooth") }
            sh.item("📶", "Wi-Fi Direct / Nearby", "Selector de Android: Nearby, Wi-Fi Direct y apps compatibles") { shareTrackFile(track, "wifi") }
            sh.item("↗", "Compartir con otra app", "WhatsApp, Telegram, archivos…") { shareTrackFile(track, "chooser") }
            sh.item("⚙", "Abrir ajustes Wi-Fi Direct", "Para emparejar equipos primero") {
                val ok = runCatching {
                    startActivity(Intent("android.settings.WIFI_DIRECT_SETTINGS"))
                }.isSuccess || runCatching {
                    startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))
                }.isSuccess
                if (!ok) toast("No se pudieron abrir los ajustes Wi-Fi")
            }
        } else {
            sh.item("↗", "Compartir nombre/enlace", if (track.isRadio) "Estación de radio" else "Canción de nube: se comparte el nombre, no tu sesión") {
                runCatching {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, listOf(track.title, track.artist,
                            if (track.isRadio) track.uri else "").filter { it.isNotBlank() }.joinToString(" — "))
                    }, "Compartir canción"))
                }.onFailure { toast("No se pudo compartir") }
            }
        }
        sh.item("📋", "Copiar nombre") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("canción",
                listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" — ")))
            toast("Copiado 📋")
        }
        sh.show()
    }

    private fun shareTrackFile(track: Track, destino: String) {
        val uri = Uri.parse(track.uri)
        val mime = track.mimeType.ifBlank { if (track.isVideo) "video/*" else "audio/*" }
        fun baseIntent() = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, track.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newRawUri(track.title, uri)
        }
        val ok = when (destino) {
            "bluetooth" -> runCatching {
                // Selector Bluetooth del sistema; en algunos teléfonos el paquete cambia.
                startActivity(baseIntent().setPackage("com.android.bluetooth"))
            }.isSuccess || runCatching {
                startActivity(Intent.createChooser(baseIntent(), "Enviar por Bluetooth"))
            }.isSuccess
            "wifi" -> runCatching {
                startActivity(Intent.createChooser(baseIntent(), "Wi-Fi Direct / Nearby: elige el equipo"))
            }.isSuccess
            else -> runCatching {
                startActivity(Intent.createChooser(baseIntent(), "Compartir canción"))
            }.isSuccess
        }
        if (!ok) toast("No se pudo compartir el archivo")
    }

    private fun showDlnaControls() {
        val device = com.zakponeck.tumusicflow.cast.DlnaManager.currentDevice ?: return
        sheet().title("📺 DLNA · ${device.name}",
            com.zakponeck.tumusicflow.cast.DlnaManager.currentTitle.take(60))
            .item("⏯", "Reproducir / pausar") {
                com.zakponeck.tumusicflow.cast.DlnaManager.playPause { _, msg -> toast(msg) }
            }
            .item("⏪", "Retroceder 10 s") {
                com.zakponeck.tumusicflow.cast.DlnaManager.seekBy(-10) { _, msg -> toast(msg) }
            }
            .item("⏩", "Adelantar 10 s") {
                com.zakponeck.tumusicflow.cast.DlnaManager.seekBy(10) { _, msg -> toast(msg) }
            }
            .item("🔉", "Volumen −") {
                com.zakponeck.tumusicflow.cast.DlnaManager.volumeBy(-5) { _, msg -> toast(msg) }
            }
            .item("🔊", "Volumen +") {
                com.zakponeck.tumusicflow.cast.DlnaManager.volumeBy(5) { _, msg -> toast(msg) }
            }
            .item("⏹", "Detener DLNA") {
                com.zakponeck.tumusicflow.cast.DlnaManager.stop { _, msg -> toast(msg) }
            }
            .item("📺", "Enviar a otro equipo") { showDlna() }
            .show()
    }


    private fun updatePlayerUi() {
        val track = PlayerController.current
        rowAdapter?.refreshCurrent(track?.uri, PlayerController.isPlaying)
        // onChanged puede llegar varias veces por la misma pista/estado:
        // no reescribir widget ni textos si nada visible cambió.
        val uiKey = listOf(track?.uri.orEmpty(), track?.title.orEmpty(), track?.subtitle.orEmpty(),
            PlayerController.isPlaying.toString(), PlayerController.shuffle.toString(),
            PlayerController.repeat.name, PlayerController.radioNowPlaying.orEmpty()).joinToString("|")
        val uiCambio = uiKey != ultimaUiReproductor
        if (uiCambio) {
            ultimaUiReproductor = uiKey
            runCatching { MusicWidgetProvider.updateAll(this, track, PlayerController.isPlaying) }
        }
        val tituloUi = track?.title ?: getString(R.string.reproduciendo_nada)
        if (nowTitle.text.toString() != tituloUi) nowTitle.text = tituloUi
        val artistaUi = track?.subtitle.orEmpty()
        if (nowArtist.text.toString() != artistaUi) nowArtist.text = artistaUi
        val datosUi = track?.let {
            listOf(it.formatLabel, if (it.durationMs > 0) formatTime(it.durationMs) else "",
                if (it.year > 0) it.year.toString() else "")
                .filter { s -> s.isNotBlank() }.joinToString(" · ")
        } ?: "Toca una canción para reproducir"
        if (nowData.text.toString() != datosUi) nowData.text = datosUi
        ArtworkLoader.load(this, track, nowArt, 288)
        val iconoPlay = if (PlayerController.isPlaying) "⏸" else "▶"
        if (btnPlay.text.toString() != iconoPlay) btnPlay.text = iconoPlay
        if (uiCambio) {
            val accionPlay = if (PlayerController.isPlaying) "Pausar" else "Reproducir"
            btnPlay.contentDescription = accionPlay
            panelReproductor.contentDescription = if (track == null)
                "Reproductor actual, toca para abrir en grande"
            else buildString {
                append("Reproduciendo ").append(track.title)
                if (track.subtitle.isNotBlank()) append(". ").append(track.subtitle)
                append(". Toca para abrir en grande")
            }
            if (Build.VERSION.SDK_INT >= 30) {
                btnPlay.stateDescription = if (PlayerController.isPlaying) "Sonando" else "En pausa"
            }
        }
        seek.isEnabled = false
        if (track?.isRadio == true) { seek.max = 100; seek.progress = 100 }
        if (::grandeTitulo.isInitialized) {
            val grandeTituloUi = track?.title ?: getString(R.string.reproduciendo_nada)
            if (grandeTitulo.text.toString() != grandeTituloUi) grandeTitulo.text = grandeTituloUi
            val grandeArtistaUi = track?.subtitle.orEmpty()
            if (grandeArtista.text.toString() != grandeArtistaUi) grandeArtista.text = grandeArtistaUi
            val grandeDatosUi = track?.let {
                listOf(it.formatLabel, it.genre,
                    if (it.isVideo && it.width > 0) "${it.width}x${it.height}" else "",
                    if (it.year > 0) it.year.toString() else "",
                    if (it.durationMs > 0) formatTime(it.durationMs) else "",
                    if (it.folder.isNotBlank()) "📁 ${it.folder}" else "")
                    .filter { s -> s.isNotBlank() }.joinToString(" · ")
            }.orEmpty()
            if (grandeDatos.text.toString() != grandeDatosUi) grandeDatos.text = grandeDatosUi
            val esVideo = track?.isVideo == true
            if (pantallaCompleta && !esVideo) toggleFullscreen()
            marcoVideo.visibility = if (esVideo) View.VISIBLE else View.GONE
            if (pantallaCompleta) actualizarControlesFullscreen()
            filaVideoOpciones.visibility = if (esVideo) View.VISIBLE else View.GONE
            grandePortada.visibility = if (esVideo) View.GONE else View.VISIBLE
            if (esVideo) {
                if (grandeVideo.player !== PlayerController.exoPlayer) grandeVideo.player = PlayerController.exoPlayer
                applyVideoScreenMode()
            } else if (grandeVideo.player != null) grandeVideo.player = null
            ArtworkLoader.load(this, track, grandePortada, 720)
            if (prefs.getString("reproductor_acento", "tema") == "portada") {
                mainHandler.postDelayed({ refrescarAcentoPortada() }, 350)
                mainHandler.postDelayed({ refrescarAcentoPortada() }, 1200)
            }
            if (btnPlayGrande.text.toString() != btnPlay.text.toString()) {
                btnPlayGrande.text = btnPlay.text
            }
            btnPlayGrande.contentDescription =
                if (PlayerController.isPlaying) "Pausar" else "Reproducir"
            btnShuffleGrande.alpha = if (PlayerController.shuffle) 1f else 0.45f
            btnShuffleGrande.isSelected = PlayerController.shuffle
            btnShuffleGrande.contentDescription =
                if (PlayerController.shuffle) "Aleatorio activado" else "Aleatorio apagado"
            btnRepeatGrande.alpha = if (PlayerController.repeat == PlayerController.Repeat.OFF) 0.45f else 1f
            btnRepeatGrande.isSelected = PlayerController.repeat != PlayerController.Repeat.OFF
            btnRepeatGrande.contentDescription = when (PlayerController.repeat) {
                PlayerController.Repeat.OFF -> "Repetir apagado"
                PlayerController.Repeat.ALL -> "Repetir todo activado"
                PlayerController.Repeat.ONE -> "Repetir esta canción activado"
            }
            val iconoRepetir = if (PlayerController.repeat == PlayerController.Repeat.ONE) "🔂" else "🔁"
            if (btnRepeatGrande.text.toString() != iconoRepetir) btnRepeatGrande.text = iconoRepetir
            grandeSeek.isEnabled = track != null && !track.isRadio
            if (panelGrande.visibility == View.VISIBLE && track?.isVideo != true) attachVisualizer()
            if (panelGrande.visibility == View.VISIBLE) applyPlayerStyle()
            if (track != null && track.uri != ultimoUriPortada) {
                ultimoUriPortada = track.uri
                grandePortada.alpha = 0.25f; grandePortada.scaleX = 0.96f; grandePortada.scaleY = 0.96f
                grandePortada.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320)
                    .setInterpolator(DecelerateInterpolator()).start()
            }
            if (track?.isRadio == true) { grandeSeek.max = 100; grandeSeek.progress = 100 }
            val esFav = track != null && store.isFavorite(track)
            val textoFav = if (esFav) "⭐\nEn favs." else "⭐\nFavorito"
            if (btnFavoritoGrande.text.toString() != textoFav) btnFavoritoGrande.text = textoFav
            btnFavoritoGrande.isSelected = esFav
            btnFavoritoGrande.contentDescription =
                if (esFav) "Quitar de Favoritos" else "Agregar a Favoritos"
            findViewById<Button>(R.id.btnRadioCancionGrande)?.apply {
                visibility = if (track?.isRadio == true) View.VISIBLE else View.GONE
                text = if (PlayerController.radioNowPlaying.isNullOrBlank()) "📻\nCanción" else "🎵\nCanción"
            }
            if (track?.isRadio == true && !PlayerController.radioNowPlaying.isNullOrBlank()) {
                grandeDatos.text = "🎵 " + PlayerController.radioNowPlaying
            }
        }
    }

    private fun formatTime(ms: Long): String {
        if (ms <= 0) return "0:00"
        val total = ms / 1000; val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
    // ---------- v1.13.0 ----------
    @Volatile private var grabandoRadio = false
    private var grabacionRadioArchivo: java.io.File? = null
    private val exportTema = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching { contentResolver.openOutputStream(uri)?.use { it.write(temaJson().toByteArray()) } }
            .onSuccess { toast("Tema exportado 🎨") }.onFailure { toast("No se pudo exportar el tema") }
    }
    private val importTema = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        // Fuera del hilo principal y con tope: un archivo enorme elegido
        // por error no congela ni tumba la app.
        Thread {
            val text = leerTextoLimitado(uri, 200_000)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (text != null && aplicarTemaJson(text)) { toast("Tema importado 🎨"); applyTheme(); refresh() }
                else toast("Ese archivo no es un tema de Tu Music Flow (máx. 200 KB)")
            }
        }.start()
    }
    private val vozLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val dichos = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
        val texto = dichos?.firstOrNull()?.lowercase().orEmpty()
        if (texto.isBlank()) { toast("No te escuché 🎙"); return@registerForActivityResult }
        ejecutarComandoVoz(texto)
    }

    private fun parametricBands(): MutableList<Eq10.ParametricBand> {
        val raw = prefs.getString("eq_param", "") ?: ""
        val out = raw.split(";").mapNotNull { part ->
            val v = part.split(",").mapNotNull { it.toFloatOrNull() }
            if (v.size >= 4) Eq10.ParametricBand(v[0], v[1], v[2], v[3].toInt()) else null
        }.toMutableList()
        val defaults = listOf(60f, 250f, 1000f, 4000f, 12000f)
        while (out.size < 5) out += Eq10.ParametricBand(defaults[out.size], 1.41f, 0f, when (out.size) { 0 -> 1; 4 -> 2; else -> 0 })
        return out.take(5).toMutableList()
    }
    private fun saveParametric(bands: List<Eq10.ParametricBand>, enable: Boolean = true) {
        prefs.edit().putString("eq_param", bands.joinToString(";") {
            "${it.freq},${it.q},${it.gainDb},${it.type}"
        }).putBoolean("eq10_on", enable).apply()
        Eq10.setParametric(bands, enable)
    }
    private fun showParametricEq() {
        val bands = parametricBands(); val p = palette()
        val col = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(10))
        }
        col.addView(TextView(this).apply {
            text = "5 bandas reales: frecuencia, Q/ancho, ganancia y tipo. Se escucha al mover; protección anti-distorsión sigue activa."
            setTextColor(p.soft); textSize = 13f
        })
        val tipos = listOf("Campana", "Graves shelf", "Agudos shelf")
        bands.indices.forEach { i ->
            var band = bands[i]
            val title = TextView(this).apply { setTextColor(p.text); textSize = 14f; setTypeface(typeface, Typeface.BOLD) }
            fun paint() { title.text = "Banda ${i+1} · ${band.freq.toInt()} Hz · Q ${"%.2f".format(band.q)} · ${"%+.1f".format(band.gainDb)} dB · ${tipos[band.type.coerceIn(0,2)]}" }
            paint(); col.addView(title)
            val typeBtn = Button(this).apply { text = "Tipo: ${tipos[band.type.coerceIn(0,2)]}"; textSize = 12f; minHeight = dp(48); minWidth = dp(48); maxLines = 2 }
            typeBtn.setOnClickListener {
                band = band.copy(type = (band.type + 1) % 3); bands[i] = band
                typeBtn.text = "Tipo: ${tipos[band.type.coerceIn(0,2)]}"; paint(); saveParametric(bands)
            }
            col.addView(typeBtn)
            fun slider(label: String, max: Int, progress: Int, onChange: (Int) -> Unit) {
                col.addView(TextView(this).apply { text = label; setTextColor(p.soft); textSize = 12f })
                col.addView(SeekBar(this).apply {
                    minHeight = dp(48)
                    this.max = max; this.progress = progress
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                            if (!fromUser) return; onChange(v); bands[i] = band; paint(); saveParametric(bands)
                        }
                        override fun onStartTrackingTouch(sb: SeekBar?) {}
                        override fun onStopTrackingTouch(sb: SeekBar?) {}
                    })
                })
            }
            val freqProgress = ((kotlin.math.log10(band.freq / 20f) / kotlin.math.log10(900f)) * 1000).toInt().coerceIn(0, 1000)
            slider("Frecuencia 20 Hz–18 kHz", 1000, freqProgress) { v ->
                band = band.copy(freq = (20f * Math.pow(900.0, v / 1000.0)).toFloat())
            }
            slider("Q / ancho 0.3–10", 970, ((band.q - 0.3f) * 100).toInt().coerceIn(0, 970)) { v ->
                band = band.copy(q = 0.3f + v / 100f)
            }
            slider("Ganancia −12 a +12 dB", 240, ((band.gainDb + 12f) * 10).toInt().coerceIn(0, 240)) { v ->
                band = band.copy(gainDb = v / 10f - 12f)
            }
        }
        val scroll = ScrollView(this).apply { addView(col) }
        dlg().setTitle("🎛 EQ paramétrico").setView(scroll)
            .setNeutralButton("Aplanar") { _, _ ->
                saveParametric(bands.map { it.copy(gainDb = 0f) }); toast("EQ paramétrico plano")
            }
            .setPositiveButton("Listo", null).show()
    }

    private fun bpmKey(track: Track) = "bpm_" + Integer.toHexString(track.uri.hashCode())
    private fun cachedBpm(track: Track): Pair<Int, String>? {
        val raw = prefs.getString(bpmKey(track), null) ?: return null
        val parts = raw.split("|"); val bpm = parts.getOrNull(0)?.toIntOrNull() ?: return null
        return bpm to (parts.getOrNull(1) ?: "")
    }
    /** BPM/tono estimados decodificando hasta 45 s locales. Sin internet. */
    private fun analyzeBpm(track: Track): Pair<Int, String> {
        cachedBpm(track)?.let { return it }
        val extractor = android.media.MediaExtractor()
        val energies = mutableListOf<Double>()
        val chroma = DoubleArray(12)
        val pcm = mutableListOf<Float>()
        var sampleRateBpm = 44100
        try {
            extractor.setDataSource(this, Uri.parse(track.uri), null)
            var audioIndex = -1; var format: android.media.MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { audioIndex = i; format = f; break }
            }
            if (audioIndex < 0 || format == null) error("Sin pista de audio")
            extractor.selectTrack(audioIndex)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: error("Sin formato")
            val codec = android.media.MediaCodec.createDecoderByType(mime)
            try {
            codec.configure(format, null, null, 0); codec.start()
            val sampleRate = format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE); sampleRateBpm = sampleRate
            val channels = runCatching { format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2).coerceAtLeast(1)
            val window = (sampleRate / 100).coerceAtLeast(1) // 10 ms
            var sum = 0.0; var count = 0; var frames = 0L
            var inputDone = false; var outputDone = false
            val info = android.media.MediaCodec.BufferInfo()
            while (!outputDone && frames < sampleRate * 45L) {
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx) ?: continue
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) { codec.queueInputBuffer(idx, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { codec.queueInputBuffer(idx, 0, size, extractor.sampleTime, 0); extractor.advance() }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx >= 0) {
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0) {
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        val shorts = buf.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                        while (shorts.hasRemaining() && frames < sampleRate * 45L) {
                            var mono = 0.0
                            repeat(channels) { if (shorts.hasRemaining()) mono += shorts.get() / 32768.0 }
                            mono /= channels; frames++; sum += mono * mono; count++
                            if (pcm.size < sampleRate * 20) pcm += mono.toFloat()
                            if (count >= window) { energies += kotlin.math.sqrt(sum / count); sum = 0.0; count = 0 }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
            }
            } finally { runCatching { codec.stop() }; runCatching { codec.release() } }
            // Cromagrama aproximado Goertzel, notas C..B en 3 octavas.
            val chunk = 4096
            var start = 0
            while (start + chunk < pcm.size) {
                for (note in 0 until 12) {
                    var power = 0.0
                    for (octave in 2..4) {
                        val freq = 440.0 * Math.pow(2.0, (note - 9 + (octave - 4) * 12) / 12.0)
                        val w = 2 * Math.PI * freq / sampleRateBpm; val coeff = 2 * kotlin.math.cos(w)
                        var s1 = 0.0; var s2 = 0.0
                        for (n in 0 until chunk) { val s0 = pcm[start + n] + coeff * s1 - s2; s2 = s1; s1 = s0 }
                        power += s1 * s1 + s2 * s2 - coeff * s1 * s2
                    }
                    chroma[note] += kotlin.math.sqrt(kotlin.math.abs(power))
                }
                start += sampleRateBpm / 2
            }
        } finally { extractor.release() }
        if (energies.size < 300) error("Canción muy corta para estimar BPM")
        // Onset suavizado (ventana 3) y sin media: menos falsos picos por ruido.
        val rawOnset = DoubleArray(energies.size)
        for (i in 1 until energies.size) rawOnset[i] = maxOf(0.0, energies[i] - energies[i - 1])
        val onset = DoubleArray(energies.size)
        for (i in onset.indices) {
            var sum = 0.0; var n = 0
            for (j in maxOf(0, i - 1)..minOf(onset.lastIndex, i + 1)) { sum += rawOnset[j]; n++ }
            onset[i] = sum / n
        }
        val mean = onset.average()
        for (i in onset.indices) onset[i] = maxOf(0.0, onset[i] - mean * 0.5)
        fun autocorr(lag: Int): Double {
            var score = 0.0; var norm = 0.0
            for (i in lag until onset.size) { score += onset[i] * onset[i - lag]; norm += onset[i] * onset[i] }
            return if (norm > 0) score / norm else 0.0
        }
        var bestLag = 50; var bestScore = -1.0
        for (lag in 25..110) { // 240..55 BPM, ventana 10 ms
            // Armónico: el doble de lag (mitad de BPM) refuerza el pulso real.
            val normalized = autocorr(lag) + 0.45 * autocorr(lag * 2)
            val bpm = 6000.0 / lag
            val prior = 1.0 - kotlin.math.abs(bpm - 120.0) / 300.0
            if (normalized * prior > bestScore) { bestScore = normalized * prior; bestLag = lag }
        }
        val confianza = (bestScore * 100).toInt().coerceIn(0, 99)
        var bpm = (6000.0 / bestLag).toInt()
        while (bpm < 70) bpm *= 2; while (bpm > 180) bpm /= 2
        val names = listOf("Do", "Do#", "Re", "Re#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si")
        val root = chroma.indices.maxByOrNull { chroma[it] } ?: 0
        val minor = chroma[(root + 3) % 12] > chroma[(root + 4) % 12]
        val key = names[root] + if (minor) " menor" else " mayor"
        prefs.edit().putString(bpmKey(track), "$bpm|$key|$confianza").apply()
        return bpm to key
    }
    private fun showDjBpm() {
        val cur = PlayerController.current
        val sh = sheet().title("🎧 DJ BPM y tono", "Estimado local, sin internet · mezcla por cercanía de BPM")
        if (cur != null && !cur.isRadio && !cur.isVideo && !cur.isCloud) {
            val cached = cachedBpm(cur)
            sh.item("🎵", "Analizar canción actual", cached?.let { "${it.first} BPM · ${it.second}" } ?: cur.title) {
                toast("Analizando BPM local…")
                Thread {
                    val r = runCatching { analyzeBpm(cur) }
                    runOnUiThread { r.onSuccess { toast("${cur.title}: ${it.first} BPM · ${it.second} 🎧"); showDjBpm() }
                        .onFailure { toast("No pude estimar BPM: ${it.message}") } }
                }.start()
            }
        }
        sh.item("🔀", "Crear mezcla DJ", "Analiza hasta 24 favoritas/recientes y ordena por BPM cercano") {
            val pool = (store.tracks(PlaylistStore.FAVORITES) + store.recents() + library.shuffled())
                .filter { !it.isRadio && !it.isVideo && !it.isCloud }.distinctBy { it.uri }.take(24)
            if (pool.size < 2) { toast("Necesitas canciones locales"); return@item }
            toast("DJ analizando ${pool.size} canciones locales…")
            Thread {
                val analyzed = pool.mapNotNull { t -> runCatching { t to analyzeBpm(t) }.getOrNull() }
                runOnUiThread {
                    if (analyzed.size < 2) { toast("No pude analizar suficientes canciones"); return@runOnUiThread }
                    val seed = analyzed.firstOrNull { it.first.uri == cur?.uri } ?: analyzed.first()
                    val ordered = analyzed.sortedBy { kotlin.math.abs(it.second.first - seed.second.first) }
                    prefs.edit().putInt("crossfade_sec", 8).apply(); applyPlaybackSettings()
                    toast("Mezcla DJ: desde ${seed.second.first} BPM · crossfade 8 s 🎧")
                    playAndOpen(ordered.map { it.first }, 0)
                }
            }.start()
        }
        if (cur != null && !cur.isRadio && !cur.isVideo && !cur.isCloud) {
        sh.item("👆", "Tap tempo", "Toca al ritmo y guarda el BPM de esta canción") { showTapTempo(cur) }
        sh.item("✏", "Corregir BPM a mano", cachedBpm(cur)?.let { "Ahora: ${it.first} BPM" } ?: "Sin BPM guardado") {
            val input = EditText(this).apply {
                hint = "BPM (40-240)"; inputType = android.text.InputType.TYPE_CLASS_NUMBER
                cachedBpm(cur)?.let { setText(it.first.toString()) }
            }
            dlg().setTitle("✏ BPM de ${cur.title}").setView(input)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar") { _, _ ->
                    val bpm = input.text.toString().toIntOrNull()
                    if (bpm == null || bpm !in 40..240) toast("Escribe un BPM entre 40 y 240")
                    else {
                        val key = cachedBpm(cur)?.second.orEmpty()
                        prefs.edit().putString(bpmKey(cur), "$bpm|$key|100").apply()
                        toast("BPM guardado: $bpm 🎧"); showDjBpm()
                    }
                }.show()
        }
    }
    sh.item("📚", "Analizar biblioteca por lote", "Hasta 100 locales sin BPM, en segundo plano") {
        val pool = library.filter { !it.isRadio && !it.isVideo && cachedBpm(it) == null }.take(100)
        if (pool.isEmpty()) { toast("Tu biblioteca ya tiene BPM o no hay locales"); return@item }
        toast("Analizando BPM de ${pool.size} canciones…")
        Thread {
            var ok = 0
            pool.forEach { t -> if (runCatching { analyzeBpm(t) }.isSuccess) ok++ }
            runOnUiThread { if (!isFinishing && !isDestroyed) toast("BPM listo en $ok/${pool.size} canciones 🎧") }
        }.start()
    }
    sh.item("🎚", "Reproducir por rango BPM", "Solo canciones ya analizadas") {
        val ranges = listOf(60 to 90, 90 to 110, 110 to 130, 130 to 160, 160 to 200)
        showChoiceSheet("🎚 Rango BPM", "Canciones locales con BPM guardado",
            ranges.map { "${it.first}-${it.second} BPM" }, -1) { i ->
            val (lo, hi) = ranges[i]
            val found = library.filter { t ->
                val bpm = cachedBpm(t)?.first; bpm != null && bpm in lo..hi
            }.sortedBy { cachedBpm(it)?.first ?: 0 }
            if (found.isEmpty()) toast("Sin canciones analizadas en $lo-$hi BPM; analiza por lote primero")
            else { toast("${found.size} canciones $lo-$hi BPM 🎧"); playAndOpen(found, 0) }
        }
    }
        sh.item("ℹ", "Cómo leerlo", "BPM y tono son estimados; puede marcar mitad/doble en géneros con pulso ambiguo") {}
        sh.show()
    }

    private fun showTapTempo(track: Track) {
        val taps = mutableListOf<Long>()
        val info = TextView(this).apply { text = "Toca el botón al ritmo de la canción (mínimo 4 toques)"; textSize = 16f }
        val tapBtn = Button(this).apply { text = "👆 TAP" ; textSize = 22f }
        tapBtn.setOnClickListener {
            val now = System.currentTimeMillis()
            if (taps.isNotEmpty() && now - taps.last() > 2500) taps.clear()
            taps += now
            if (taps.size >= 2) {
                val intervals = taps.zipWithNext { a, b -> b - a }
                val bpm = (60000.0 / intervals.average()).toInt()
                info.text = "${taps.size} toques · $bpm BPM"
            } else info.text = "1 toque… sigue al ritmo"
        }
        val col = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0)
            addView(info); addView(tapBtn)
        }
        dlg().setTitle("👆 Tap tempo · ${track.title}").setView(col)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar BPM") { _, _ ->
                if (taps.size < 4) toast("Toca al menos 4 veces al ritmo")
                else {
                    val intervals = taps.zipWithNext { a, b -> b - a }
                    val bpm = (60000.0 / intervals.average()).toInt().coerceIn(40, 240)
                    val key = cachedBpm(track)?.second.orEmpty()
                    prefs.edit().putString(bpmKey(track), "$bpm|$key|100").apply()
                    toast("BPM guardado: $bpm 🎧"); showDjBpm()
                }
            }.show()
    }

    private fun showRadioRecord() {
        val cur = PlayerController.current
        val sh = sheet().title("⏺ Grabar radio", "Solo graba si la estación/ley te lo permite; queda en tu teléfono")
        if (grabandoRadio) {
            sh.item("⏹", "Detener grabación", grabacionRadioArchivo?.name ?: "") { grabandoRadio = false; toast("Deteniendo grabación…") }
        } else if (cur?.isRadio == true) {
            sh.item("⏺", "Grabar ${cur.title}", "Confirmas que tienes permiso para grabar esta emisión") {
                dlg().setTitle("⏺ Grabar radio")
                    .setMessage("Se descargará el stream de ${cur.title} a tu teléfono hasta que detengas. Úsalo solo si la estación y la ley lo permiten; no se comparte ni se sube.")
                    .setNegativeButton("Cancelar", null)
                    .setNeutralButton("Grabar 30 min") { _, _ -> startRadioRecord(cur, 30) }
                .setPositiveButton("Grabar") { _, _ -> startRadioRecord(cur) }.show()
            }
        } else sh.item("ℹ", "Reproduce una radio primero", "Luego vuelve aquí para grabarla con permiso") {}
        val dir = java.io.File(getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC), "RadioGrabaciones")
        val files = dir.listFiles()?.filter { it.isFile && it.length() > 0 }?.sortedByDescending { it.lastModified() }.orEmpty()
        if (files.isNotEmpty()) sh.section("Grabaciones (${files.size})")
        files.take(20).forEach { f ->
            sh.item("🎙", f.name, "${f.length() / 1024} KB · toca para reproducir") {
                playAndOpen(listOf(Track(id = f.absolutePath, title = f.nameWithoutExtension, artist = "Grabación de radio",
                    uri = Uri.fromFile(f).toString(), folder = "RadioGrabaciones", fileName = f.name)), 0)
            }
        }
        sh.show()
    }
    private fun startRadioRecord(track: Track, minutos: Int = 0) {
        if (grabandoRadio) return
        val dir = java.io.File(getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC), "RadioGrabaciones").apply { mkdirs() }
        val safe = track.title.replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "radio" }
        val ext = track.uri.substringAfterLast('.', "mp3").substringBefore('?').lowercase()
            .takeIf { it in listOf("mp3", "aac", "ogg", "opus", "m4a") } ?: "mp3"
        val file = java.io.File(dir, "$safe-${System.currentTimeMillis()}.$ext")
        grabandoRadio = true; grabacionRadioArchivo = file
        toast("Grabando radio ⏺ toca Grabar radio para detener")
        Thread {
            val result = runCatching {
                val conn = java.net.URL(track.uri).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 20000; conn.readTimeout = 5000
                conn.setRequestProperty("User-Agent", "TuMusicFlow/1.13.0")
                conn.setRequestProperty("Icy-MetaData", "0")
                if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                conn.inputStream.use { input -> file.outputStream().use { out ->
                    val buf = ByteArray(32 * 1024)
                    val limite = if (minutos > 0) System.currentTimeMillis() + minutos * 60_000L else Long.MAX_VALUE
                    while (grabandoRadio && System.currentTimeMillis() < limite) {
                        val n = try { input.read(buf) } catch (e: java.net.SocketTimeoutException) { continue }
                        if (n < 0) break; out.write(buf, 0, n)
                    }
                } }
                conn.disconnect(); file.length()
            }
            grabandoRadio = false
            runOnUiThread {
                result.onSuccess { toast("Grabación guardada: ${file.name} (${it / 1024} KB) 🎙"); loadLibrary() }
                    .onFailure { toast("Grabación falló: ${it.message}"); if (file.length() == 0L) file.delete() }
            }
        }.start()
    }

    private fun podcastFeeds(): MutableList<Pair<String, String>> =
        (prefs.getString("podcast_rss", "") ?: "").split("\n").mapNotNull {
            val p = it.split("|", limit = 2); if (p.size == 2 && p[1].startsWith("http")) p[0] to p[1] else null
        }.toMutableList()
    private fun savePodcastFeeds(feeds: List<Pair<String, String>>) =
        prefs.edit().putString("podcast_rss", feeds.joinToString("\n") { "${it.first}|${it.second}" }).apply()
    private fun showPodcastRss() {
        val feeds = podcastFeeds()
        val sh = sheet().title("🎙 Podcast RSS", "Suscripciones por enlace RSS; episodios en streaming o descarga")
            .item("➕", "Agregar podcast RSS", "Pega el enlace del feed") {
                val input = EditText(this).apply { hint = "https://…/feed.xml"; isSingleLine = true }
                dlg().setTitle("🎙 Agregar RSS").setView(input).setNegativeButton("Cancelar", null)
                    .setPositiveButton("Guardar") { _, _ ->
                        val url = input.text.toString().trim()
                        if (!url.startsWith("http")) toast("Ese enlace RSS no parece válido")
                        else { feeds += "Podcast RSS" to url; savePodcastFeeds(feeds.distinctBy { it.second }); showPodcastRss() }
                    }.show()
            }
        if (feeds.isEmpty()) sh.item("ℹ", "Sin suscripciones", "Agrega un feed RSS para ver episodios") {}
        feeds.forEach { (name, url) ->
            sh.item("🎙", name, url) { loadPodcastFeed(name, url) }
        }
        if (feeds.isNotEmpty()) sh.item("🗑", "Quitar una suscripción", null, danger = true) {
            showChoiceSheet("Quitar suscripción", null, feeds.map { it.first }, -1) { i ->
                feeds.removeAt(i); savePodcastFeeds(feeds); showPodcastRss()
            }
        }
        sh.show()
    }
    private fun loadPodcastFeed(name: String, url: String) {
        toast("Cargando episodios RSS…")
        Thread {
            val result = runCatching {
                val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 20000; conn.readTimeout = 60000
                conn.setRequestProperty("User-Agent", "TuMusicFlow/1.13.0")
                if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                val parser = android.util.Xml.newPullParser()
                conn.inputStream.use { input ->
                    parser.setInput(input, null)
                    var feedTitle = name; var inItem = false; var tag = ""
                    var title = ""; var audio = ""; var duration = ""; var chaptersUrl = ""
                    val episodes = mutableListOf<Track>()
                    var event = parser.eventType
                    while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT && episodes.size < 100) {
                        when (event) {
                            org.xmlpull.v1.XmlPullParser.START_TAG -> {
                                tag = parser.name.lowercase()
                                if (tag == "item" || tag == "entry") { inItem = true; title = ""; audio = ""; duration = ""; chaptersUrl = "" }
                                if (inItem && tag.contains("chapters")) {
                                    val href = parser.getAttributeValue(null, "url") ?: parser.getAttributeValue(null, "href") ?: ""
                                    if (href.startsWith("http")) chaptersUrl = href
                                }
                                if (inItem && (tag == "enclosure" || tag == "link")) {
                                    val href = parser.getAttributeValue(null, "url") ?: parser.getAttributeValue(null, "href") ?: ""
                                    val type = parser.getAttributeValue(null, "type") ?: ""
                                    if (href.startsWith("http") && (type.startsWith("audio") || CloudApi.isAudio(href))) audio = href
                                }
                            }
                            org.xmlpull.v1.XmlPullParser.TEXT -> {
                                val text = parser.text?.trim().orEmpty()
                                if (text.isNotBlank()) when {
                                    tag == "title" && !inItem && feedTitle == name -> feedTitle = text
                                    tag == "title" && inItem && title.isBlank() -> title = text
                                    tag.contains("duration") && inItem -> duration = text
                                }
                            }
                            org.xmlpull.v1.XmlPullParser.END_TAG -> {
                                if ((parser.name.lowercase() == "item" || parser.name.lowercase() == "entry") && inItem) {
                                    if (audio.startsWith("http")) {
                                        val durMs = duration.split(":").mapNotNull { it.toLongOrNull() }
                                            .fold(0L) { acc, v -> acc * 60 + v } * 1000
                                        // Episodio = audio en línea buscable, no radio en vivo:
                                        // así funcionan barra, capítulos, posición guardada y saltos.
                                        episodes += Track(id = audio, title = title.ifBlank { "Episodio" }, artist = feedTitle,
                                            album = "Podcast RSS", durationMs = durMs, uri = audio, isRadio = false,
                                            genre = "Podcast",
                                            folder = "Podcast RSS", fileName = audio.substringAfterLast('/').substringBefore('?'))
                                        if (chaptersUrl.isNotBlank()) prefs.edit().putString(
                                            "total_podcast_chapters_" + Integer.toHexString(audio.hashCode()), chaptersUrl).apply()
                                    }
                                    inItem = false
                                }
                                tag = ""
                            }
                        }
                        event = parser.next()
                    }
                    feedTitle to episodes
                }
            }
            runOnUiThread {
                result.onSuccess { (feedTitle, episodes) ->
                    if (episodes.isEmpty()) { toast("Ese RSS no traía episodios de audio"); return@onSuccess }
                    val feeds = podcastFeeds().map { if (it.second == url) feedTitle to url else it }
                    savePodcastFeeds(feeds)
                    val sh = sheet().title("🎙 $feedTitle", "${episodes.size} episodios · toca para reproducir")
                    episodes.forEach { ep ->
                        val pos = prefs.getInt("pos_" + Integer.toHexString(ep.uri.hashCode()), 0)
                        val detalle = listOf(
                            if (ep.durationMs > 0) formatTime(ep.durationMs) else "Streaming",
                            if (pos > 5_000) "ibas en ${formatTime(pos.toLong())}" else ""
                        ).filter { it.isNotBlank() }.joinToString(" · ")
                        sh.item("▶", ep.title, detalle) {
                            playAndOpen(episodes, episodes.indexOf(ep))
                            // Continuar donde ibas (si no estabas ya al final).
                            if (pos > 5_000 && (ep.durationMs <= 0 || pos < ep.durationMs - 10_000)) {
                                val u = ep.uri
                                mainHandler.postDelayed({
                                    if (PlayerController.current?.uri == u) PlayerController.seekTo(pos)
                                }, 700)
                            }
                        }
                    }
                    sh.section("Offline")
                    sh.item("⬇", "Descargar episodio actual", "Si estás escuchando uno de este podcast") {
                        val cur = PlayerController.current
                        if (cur != null && episodes.any { it.uri == cur.uri }) downloadStreamOffline(cur)
                        else toast("Reproduce un episodio primero")
                    }
                    sh.show()
                }.onFailure { toast("RSS falló: ${it.message}") }
            }
        }.start()
    }
    private fun downloadStreamOffline(track: Track) {
        toast("Descargando episodio…")
        Thread {
            val result = runCatching {
                val dir = java.io.File(filesDir, "podcast-offline").apply { mkdirs() }
                val safe = track.title.replace(Regex("[^A-Za-z0-9 _-]"), "").take(60).ifBlank { "episodio" }
                val ext = track.uri.substringAfterLast('.', "mp3").substringBefore('?').lowercase()
                    .takeIf { it in listOf("mp3", "m4a", "aac", "ogg", "opus") } ?: "mp3"
                val dest = java.io.File(dir, "$safe-${Integer.toHexString(track.uri.hashCode())}.$ext")
                CloudApi.downloadTrack(this, track.copy(cloudProvider = ""), dest)
                dest
            }
            runOnUiThread { result.onSuccess { toast("Episodio offline: ${it.name} ⬇") }
                .onFailure { toast("Descarga falló: ${it.message}") } }
        }.start()
    }

    private fun cloudOfflineDir() = java.io.File(filesDir, "nube-offline").apply { mkdirs() }
    private fun showCloudOffline() {
        val files = (cloudOfflineDir().listFiles()?.toList().orEmpty() + java.io.File(filesDir, "podcast-offline").listFiles()?.toList().orEmpty() + java.io.File(filesDir, "smb-offline").listFiles()?.toList().orEmpty())?.filter { it.isFile && !it.name.endsWith(".part") }
            ?.sortedByDescending { it.lastModified() }.orEmpty()
        val sh = sheet().title("⬇ Nube offline", "Descargadas en este teléfono; suenan sin internet")
        val cur = PlayerController.current
        if (cur?.isCloud == true) sh.item("⬇", "Descargar canción actual de nube", cur.title) { downloadCloudTrack(cur) }
        if (cloudTracks.isNotEmpty()) sh.item("⬇", "Descargar lista de nube visible", "${cloudTracks.size} canciones de $cloudLabel") {
            dlg().setTitle("⬇ Descargar nube offline")
                .setMessage("Se descargarán ${cloudTracks.size} canciones a este teléfono. Puede tardar y ocupar espacio. ¿Seguir?")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Descargar") { _, _ -> Thread { cloudTracks.take(200).forEach { runCatching { CloudApi.downloadTrack(this, it, java.io.File(cloudOfflineDir(), (it.artist+" - "+it.title).replace(Regex("[^A-Za-z0-9 _-]"),"").take(70).ifBlank{"cancion"}+"-"+Integer.toHexString(it.uri.hashCode())+"."+(it.fileName.substringAfterLast(".","mp3").lowercase().takeIf{x->x.length in 2..5}?: "mp3"))) } }; runOnUiThread { if (!isFinishing && !isDestroyed) toast("Descargas offline terminadas ⬇") } }.start(); toast("Descargando nube en segundo plano ⬇") }
                .show()
        }
        if (files.isEmpty()) sh.item("ℹ", "Sin descargas offline", "Abre una nube, reproduce una canción y vuelve aquí") {}
        files.forEach { f ->
            sh.item("🎵", f.nameWithoutExtension, "${f.length() / 1024} KB · toca para reproducir") {
                playAndOpen(listOf(Track(id = f.absolutePath, title = f.nameWithoutExtension, artist = "Nube offline",
                    uri = Uri.fromFile(f).toString(), folder = "Nube offline", fileName = f.name)), 0)
            }
        }
        if (files.isNotEmpty()) sh.item("🗑", "Borrar descargas offline", null, danger = true) {
            files.forEach { it.delete() }; toast("Descargas offline borradas"); showCloudOffline()
        }
        sh.show()
    }
    // ---------- sincronizar carpetas de nube para escuchar sin internet ----------
    private fun cloudDestFor(track: Track): java.io.File {
        val safe = (track.artist + " - " + track.title).replace(Regex("[^A-Za-z0-9 _-]"), "").take(70).ifBlank { "cancion" }
        val ext = track.fileName.substringAfterLast('.', "mp3").lowercase().takeIf { it.length in 2..5 } ?: "mp3"
        return java.io.File(cloudOfflineDir(), "$safe-${Integer.toHexString(track.uri.hashCode())}.$ext")
    }

    private fun carpetasSync(prov: CloudProvider): Set<String> =
        (prefs.getString("nube_sync_${prov.id}", "") ?: "").split("\u001f").filter { it.isNotEmpty() }.toSet()

    private fun guardarCarpetasSync(prov: CloudProvider, set: Set<String>) {
        prefs.edit().putString("nube_sync_${prov.id}", set.joinToString("\u001f")).apply()
    }

    private fun redMedida(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        return cm.isActiveNetworkMetered
    }

    private fun showSyncCarpetas(prov: CloudProvider, conocidas: List<Track>? = null) {
        if (conocidas == null) toast("Leyendo carpetas de ${prov.label}…")
        Thread {
            val r = runCatching { conocidas ?: CloudApi.list(this, prov) }
            runOnUiThread {
                r.onFailure { toast("No pude leer ${prov.label}: ${it.message}"); return@runOnUiThread }
                val pistas = r.getOrThrow().filter { CloudApi.isAudio(it.fileName.ifBlank { it.title }) || it.mimeType.startsWith("audio") }
                val grupos = pistas.groupBy { it.folder.ifBlank { "(raíz)" } }.toSortedMap()
                val marcadas = carpetasSync(prov)
                val sh = sheet().title("📂 Sincronizar ${prov.label}", "Marca las carpetas que quieres tener sin internet")
                if (grupos.isEmpty()) sh.item("ℹ", "No encontré música en la nube") {}
                grupos.forEach { (carpeta, lista) ->
                    val mb = lista.sumOf { it.sizeBytes } / 1_048_576
                    val on = carpeta in marcadas
                    sh.item(if (on) "✓" else "○", carpeta, "${lista.size} canciones" + if (mb > 0) " · ${mb} MB" else "") {
                        guardarCarpetasSync(prov, if (on) marcadas - carpeta else marcadas + carpeta)
                        showSyncCarpetas(prov, pistas)
                    }
                }
                sh.section("Opciones")
                sh.toggle("📶", "Solo con Wi‑Fi", "No gasta tus datos móviles",
                    checked = prefs.getBoolean("sync_solo_wifi", true)) { prefs.edit().putBoolean("sync_solo_wifi", it).apply() }
                sh.toggle("🔁", "Sincronizar al abrir la app", "Una vez cada 12 horas",
                    checked = prefs.getBoolean("sync_auto", false)) { prefs.edit().putBoolean("sync_auto", it).apply() }
                sh.item("⬇", "Sincronizar ahora", "${marcadas.size} carpetas marcadas") { sincronizarNube(prov, pistas) }
                sh.show()
            }
        }.start()
    }

    @Volatile private var syncEnCurso = false

    /** Baja lo que falta de las carpetas marcadas; lo ya descargado se salta. Corre mientras la app esté abierta. */
    private fun sincronizarNube(prov: CloudProvider, pistasConocidas: List<Track>? = null, silencioso: Boolean = false) {
        if (syncEnCurso) { if (!silencioso) toast("Ya hay una sincronización en curso"); return }
        val carpetas = carpetasSync(prov)
        if (carpetas.isEmpty()) { if (!silencioso) toast("Marca al menos una carpeta"); return }
        if (prefs.getBoolean("sync_solo_wifi", true) && redMedida()) {
            if (!silencioso) toast("Sin Wi‑Fi: no sincronizo (puedes cambiarlo en las opciones)"); return
        }
        syncEnCurso = true
        if (!silencioso) toast("Sincronizando…")
        Thread {
            var nuevas = 0; var ya = 0; var fallos = 0
            runCatching {
                val todas = pistasConocidas ?: CloudApi.list(applicationContext, prov)
                val objetivo = todas.filter { (it.folder.ifBlank { "(raíz)" }) in carpetas &&
                    (CloudApi.isAudio(it.fileName.ifBlank { it.title }) || it.mimeType.startsWith("audio")) }
                objetivo.forEachIndexed { i, t ->
                    val dest = cloudDestFor(t)
                    val completa = dest.exists() && dest.length() > 0L &&
                        (t.sizeBytes <= 0L || dest.length() >= t.sizeBytes)
                    if (completa) { ya++; return@forEachIndexed }
                    java.io.File(dest.parentFile, dest.name + ".part").delete()
                    runCatching { CloudApi.downloadTrack(applicationContext, t, dest) }.onSuccess { nuevas++ }.onFailure { fallos++ }
                    if (!silencioso && (i % 5 == 0)) runOnUiThread { if (!isFinishing && !isDestroyed) toast("Sincronizando ${i + 1}/${objetivo.size}…") }
                }
            }.onFailure { fallos++ }
            if (fallos == 0) prefs.edit().putLong("sync_ultima", System.currentTimeMillis()).apply()
            syncEnCurso = false
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (!silencioso || nuevas > 0) toast("Sync lista: $nuevas nuevas, $ya ya estaban" + if (fallos > 0) ", $fallos fallaron" else "")
            }
        }.start()
    }

    private fun sincronizarAlAbrir() {
        if (!prefs.getBoolean("sync_auto", false)) return
        if (System.currentTimeMillis() - prefs.getLong("sync_ultima", 0L) < 12 * 3600_000L) return
        val provs = CloudProvider.values().filter {
            carpetasSync(it).isNotEmpty() && CloudStore.isConnected(this, it)
        }
        if (provs.isEmpty()) return
        // En serie: antes el primero marcaba syncEnCurso y los demás se perdían.
        Thread {
            provs.forEach { prov ->
                while (syncEnCurso) Thread.sleep(1000)
                runOnUiThread { if (!isFinishing && !isDestroyed) sincronizarNube(prov, null, silencioso = true) }
                Thread.sleep(1500)
            }
        }.start()
    }

    private fun downloadCloudTrack(track: Track, quiet: Boolean = false) {
        if (!quiet) toast("Descargando ${track.title}…")
        Thread {
            val result = runCatching {
                val safe = (track.artist + " - " + track.title).replace(Regex("[^A-Za-z0-9 _-]"), "").take(70).ifBlank { "cancion" }
                val ext = track.fileName.substringAfterLast('.', "mp3").lowercase()
                    .takeIf { it.length in 2..5 } ?: "mp3"
                val dest = java.io.File(cloudOfflineDir(), "$safe-${Integer.toHexString(track.uri.hashCode())}.$ext")
                if (!dest.exists() || dest.length() == 0L) CloudApi.downloadTrack(this, track, dest)
                dest
            }
            runOnUiThread { if (!quiet) result.onSuccess { toast("Offline lista: ${it.name} ⬇") }
                .onFailure { toast("Descarga nube falló: ${it.message}") } }
        }.start()
    }
    private fun syncPlaylistsCloud(prov: CloudProvider, upload: Boolean) {
        if (upload) {
            dlg().setTitle("☁ Subir listas a ${prov.label}")
                .setMessage("Se subirá tu-music-flow-sync.json con listas, favoritos, descripciones y ajustes. No sube canciones ni contraseñas. Si ya había copia, se reemplaza.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Subir") { _, _ ->
                    toast("Subiendo listas…")
                    Thread {
                        val r = runCatching { CloudApi.uploadSync(this, prov, store.exportJson()) }
                        runOnUiThread { r.onSuccess { toast("Listas sincronizadas en $it ☁") }
                            .onFailure { toast("Sync falló: ${it.message}") } }
                    }.start()
                }.show()
        } else {
            dlg().setTitle("☁ Bajar listas de ${prov.label}")
                .setMessage("La copia de la nube reemplazará listas/favoritos/ajustes de este teléfono. Haz copia JSON antes si quieres conservarlos.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Bajar y aplicar") { _, _ ->
                    toast("Bajando listas…")
                    Thread {
                        val r = runCatching { CloudApi.downloadSync(this, prov) }
                        runOnUiThread {
                            r.onSuccess { text ->
                                if (store.importJson(text)) {
                                    prefs.edit().putBoolean("relink_pendiente", true).apply()
                                    toast("Listas bajadas de ${prov.label} ☁"); applyTheme(); refresh(); loadLibrary()
                                } else toast("La copia de ${prov.label} no es válida")
                            }.onFailure { toast("Sync falló: ${it.message}") }
                        }
                    }.start()
                }.show()
        }
    }

    private fun startVoiceControl() {
        val intent = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
            putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Di: DJ subida, mezcla, reconocer, letra, nube, estadísticas, pausa…")
            putExtra(android.speech.RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        runCatching { vozLauncher.launch(intent) }
            .onFailure { toast("Tu teléfono no tiene reconocimiento de voz disponible 🎙") }
    }
    private fun ejecutarComandoVoz(texto: String) {
        toast("🎙 $texto")
        when {
            texto.contains("dj") || texto.contains("mezcla dj") -> showDjEnergia()
            texto.contains("mezcla") -> showMezcla144()
            texto.contains("reconoc") -> showReconocer()
            texto.contains("letra") -> PlayerController.current?.let { showLyrics(it) } ?: toast("Elige una canción primero")
            texto.contains("nube") || texto.contains("cloud") -> showCloudDashboard()
            texto.contains("estad") -> showStats144()
            texto.contains("visual") -> showVisualizadores144()
            texto.contains("pausa") || texto.contains("detén") || texto.contains("deten") ->
                if (PlayerController.isPlaying) PlayerController.toggle()
            texto.contains("siguiente") -> PlayerController.next()
            texto.contains("anterior") -> PlayerController.previous()
            texto.contains("radio") -> go(Tab.RADIO)
            texto.contains("aleatorio") || texto.contains("mezcla") -> showSmartMixes()
            texto.contains("favorit") -> goCategory(Category.FAVORITOS)
            texto.startsWith("busca") || texto.startsWith("buscar") -> {
                go(Tab.BUSCAR); searchBox.setText(texto.removePrefix("buscar").removePrefix("busca").trim()); refresh()
            }
            texto.startsWith("reproduce") || texto.startsWith("pon ") || texto.startsWith("toca") -> {
                val query = texto.removePrefix("reproduce").removePrefix("pon ").removePrefix("toca").trim()
                val found = if (query.isBlank()) null else library.firstOrNull {
                    it.title.lowercase().contains(query) || it.artist.lowercase().contains(query)
                }
                if (found != null) playAndOpen(library, library.indexOf(found))
                else if (query.isBlank() && !PlayerController.isPlaying) PlayerController.toggle()
                else toast("No encontré “$query” en tu biblioteca")
            }
            texto.contains("reproduce") || texto.contains("play") || texto.contains("sigue") ->
                if (!PlayerController.isPlaying) PlayerController.toggle()
            else -> toast("Comando no reconocido: DJ subida, mezcla, reconocer, letra, nube, pausa, busca…")
        }
        updatePlayerUi()
    }

    private fun temaKeys() = listOf("tema", "paleta_nombre", "paleta_bg", "paleta_surface", "paleta_text",
        "paleta_soft", "paleta_accent", "icon_pack", "icon_shape", "icon_size", "label_mode", "text_scale",
        "font_name", "bold_titles", "estilo_menu", "estilo_biblioteca", "reproductor_fondo", "reproductor_acento", "nav_orden", "nav_ocultas",
        "botones_forma", "vis_modo", "portada_overlay", "portada_overlay_intensidad", "reproductor_animacion",
        "lyrics_size", "lyrics_color", "lyrics_align", "lyrics_bg", "lyrics_spacing", "lyrics_marker", "lyrics_bold")
    private fun temaJson(): String {
        val obj = org.json.JSONObject().put("app", "Tu Music Flow").put("tipo", "tema").put("version", 1)
        val values = org.json.JSONObject()
        temaKeys().forEach { key ->
            when (val v = prefs.all[key]) {
                is Boolean -> values.put(key, org.json.JSONObject().put("t", "b").put("v", v))
                is Int -> values.put(key, org.json.JSONObject().put("t", "i").put("v", v))
                is Float -> values.put(key, org.json.JSONObject().put("t", "f").put("v", v.toDouble()))
                is String -> values.put(key, org.json.JSONObject().put("t", "s").put("v", v))
            }
        }
        return obj.put("valores", values).toString(2)
    }
    private fun aplicarTemaJson(raw: String): Boolean = runCatching {
        val obj = org.json.JSONObject(raw)
        require(obj.optString("app") == "Tu Music Flow" && obj.optString("tipo") == "tema")
        val values = obj.getJSONObject("valores"); val editor = prefs.edit()
        val tiposTema = mapOf("bold_titles" to "b", "lyrics_bold" to "b",
            "paleta_bg" to "i", "paleta_surface" to "i", "paleta_text" to "i", "paleta_soft" to "i",
            "paleta_accent" to "i", "icon_size" to "i", "estilo_menu" to "i", "estilo_biblioteca" to "i",
            "vis_modo" to "i", "portada_overlay_intensidad" to "i",
            "text_scale" to "f", "lyrics_size" to "f", "lyrics_spacing" to "f")
        temaKeys().forEach { key ->
            val e = values.optJSONObject(key) ?: return@forEach
            val tipo = tiposTema[key] ?: "s"
            if (e.optString("t") != tipo) return@forEach
            when (tipo) {
                "b" -> editor.putBoolean(key, e.optBoolean("v"))
                "i" -> editor.putInt(key, e.optInt("v").let { v -> when (key) {
                    "estilo_menu" -> v.coerceIn(0, 6)
                    "estilo_biblioteca", "inicio_estilo" -> v.coerceIn(0, 3)
                    "vis_modo" -> v.coerceIn(0, 8)
                    "portada_overlay_intensidad" -> v.coerceIn(0, 2)
                    "icon_size" -> v.coerceIn(24, 96)
                    else -> v
                } })
                "f" -> editor.putFloat(key, e.optDouble("v").takeIf { it.isFinite() }?.toFloat()?.let { v ->
                    if (key == "text_scale") v.coerceIn(0.7f, 1.6f) else v.coerceIn(0f, 60f) } ?: return@forEach)
                "s" -> editor.putString(key, e.optString("v").take(500))
            }
        }
        editor.apply(); true
    }.getOrDefault(false)
    private fun showThemeTransfer() {
        sheet().title("🎨 Temas importar/exportar", "Paleta, iconos, menú, reproductor y letras en un JSON")
            .item("⬆", "Exportar mi tema", "Archivo JSON para guardar o compartir") {
                exportTema.launch("tu-music-flow-tema.json")
            }
            .item("⬇", "Importar tema", "Aplica un tema JSON de Tu Music Flow") {
                importTema.launch(arrayOf("application/json", "*/*"))
            }
            .item("🎨", "Paletas guardadas", "Guardar/aplicar paleta actual") { showPaletteManager() }
            .show()
    }

    // ---------- v1.22: servidores, carpeta offline, karaoke editor, Wear/gestos, USB DAC ----------
    private fun showMediaServers() {
        val sh = sheet().title("🖥 Servidores de música",
            "Tu biblioteca en tu servidor · sin Spotify ni streaming de terceros")
        com.zakponeck.tumusicflow.cloud.MediaServers.Kind.values().forEach { kind ->
            val configured = com.zakponeck.tumusicflow.cloud.MediaServers.isConfigured(this, kind)
            sh.item(kind.icon, kind.label,
                if (configured) com.zakponeck.tumusicflow.cloud.MediaServers.server(this, kind)
                else "Sin configurar: toca para conectar") { mediaServerMenu(kind) }
        }
        sh.item("ℹ", "Cómo funciona",
            "Subsonic/Navidrome, Jellyfin o Plex en tu casa o VPS; credenciales cifradas en el teléfono") {
            dlg().setTitle("🖥 Servidores de música")
                .setMessage("Escribe la dirección de TU servidor (ej. http://192.168.1.10:4533 Navidrome, :8096 Jellyfin, :32400 Plex).\n\n• Subsonic/Navidrome: usuario y contraseña de tu servidor.\n• Jellyfin: usuario y contraseña; la app guarda solo el token.\n• Plex: tu X-Plex-Token (sin contraseña).\n\nTodo queda cifrado con Android Keystore, fuera de copia/sync. En red local puede ser http; fuera de casa usa https/VPN. Se listan hasta 500 canciones; busca para acotar.")
                .setPositiveButton("Entendido", null).show()
        }
        sh.show()
    }

    private fun mediaServerMenu(kind: com.zakponeck.tumusicflow.cloud.MediaServers.Kind) {
        val configured = com.zakponeck.tumusicflow.cloud.MediaServers.isConfigured(this, kind)
        val sh = sheet().title("${kind.icon} ${kind.label}",
            if (configured) com.zakponeck.tumusicflow.cloud.MediaServers.server(this, kind) else "Sin configurar")
        if (configured) {
            sh.item("🎵", "Ver mi música", "Hasta 500 canciones de tu servidor") { loadMediaServer(kind, "") }
            sh.item("🔍", "Buscar en el servidor", "Título o artista") {
                val input = EditText(this).apply { hint = "Buscar…"; isSingleLine = true }
                dlg().setTitle("🔍 ${kind.label}").setView(input)
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Buscar") { _, _ -> loadMediaServer(kind, input.text.toString().trim()) }
                    .show()
            }
            sh.item("📁", "Carpeta offline", "Descarga lo visible a tu carpeta") { showOfflineFolder() }
            sh.item("🔌", "Desconectar", "Borra servidor y credenciales de este teléfono", danger = true) {
                com.zakponeck.tumusicflow.cloud.MediaServers.disconnect(this, kind)
                toast("${kind.label} desconectado"); showMediaServers()
            }
        }
        sh.item("⚙", if (configured) "Cambiar servidor" else "Conectar servidor",
            when (kind) {
                com.zakponeck.tumusicflow.cloud.MediaServers.Kind.PLEX -> "Dirección + X-Plex-Token"
                else -> "Dirección, usuario y contraseña de tu servidor"
            }) { askMediaServer(kind) }
        sh.show()
    }

    private fun askMediaServer(kind: com.zakponeck.tumusicflow.cloud.MediaServers.Kind) {
        val url = EditText(this).apply {
            setText(com.zakponeck.tumusicflow.cloud.MediaServers.server(this@MainActivity, kind))
            hint = when (kind) {
                com.zakponeck.tumusicflow.cloud.MediaServers.Kind.SUBSONIC -> "http://192.168.1.10:4533"
                com.zakponeck.tumusicflow.cloud.MediaServers.Kind.JELLYFIN -> "http://192.168.1.10:8096"
                com.zakponeck.tumusicflow.cloud.MediaServers.Kind.PLEX -> "http://192.168.1.10:32400"
            }; isSingleLine = true
        }
        val user = EditText(this).apply {
            setText(com.zakponeck.tumusicflow.cloud.MediaServers.user(this@MainActivity, kind))
            hint = "Usuario de tu servidor"; isSingleLine = true
            visibility = if (kind == com.zakponeck.tumusicflow.cloud.MediaServers.Kind.PLEX) View.GONE else View.VISIBLE
        }
        val secret = EditText(this).apply {
            hint = if (kind == com.zakponeck.tumusicflow.cloud.MediaServers.Kind.PLEX)
                "X-Plex-Token" else "Contraseña (queda cifrada; vacío = conservar)"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val col = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0)
            addView(url); addView(user); addView(secret)
        }
        dlg().setTitle("${kind.icon} ${kind.label}")
            .setMessage("Solo se conecta al servidor que escribas. Credenciales cifradas en este teléfono, nunca en copia/sync ni en el repo.")
            .setView(col).setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar y conectar") { _, _ ->
                if (url.text.toString().isBlank()) { toast("Escribe la dirección del servidor"); return@setPositiveButton }
                com.zakponeck.tumusicflow.cloud.MediaServers.save(
                    this, kind, url.text.toString(), user.text.toString(), secret.text.toString())
                loadMediaServer(kind, "")
            }.show()
    }

    private fun loadMediaServer(kind: com.zakponeck.tumusicflow.cloud.MediaServers.Kind, query: String) {
        toast("Conectando con ${kind.label}…")
        Thread {
            val result = runCatching { com.zakponeck.tumusicflow.cloud.MediaServers.list(this, kind, query) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { tracks ->
                    cloudTracks = tracks; cloudLabel = kind.label; cloudProviderActual = null
                    tab = Tab.NUBES; openPlaylist = null; refresh()
                    toast("${kind.label}: ${tracks.size} canciones 🎵")
                }.onFailure { toast(it.message ?: "No pude conectar con ${kind.label}") }
            }
        }.start()
    }

    // ---------- Carpeta offline elegida por el usuario ----------
    private fun offlineFolderUri(): Uri? =
        prefs.getString("carpeta_offline_uri", null)?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }

    private fun offlineFolderChildren(tree: Uri): List<Triple<String, String, Long>> {
        val docId = android.provider.DocumentsContract.getTreeDocumentId(tree)
        val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val out = mutableListOf<Triple<String, String, Long>>()
        runCatching {
            contentResolver.query(children, arrayOf(
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                android.provider.DocumentsContract.Document.COLUMN_SIZE
            ), null, null, null)?.use { c ->
                while (c.moveToNext() && out.size < 1000) {
                    out += Triple(c.getString(0).orEmpty(), c.getString(1).orEmpty(),
                        if (c.isNull(2)) 0L else c.getLong(2))
                }
            }
        }
        return out
    }

    private fun showOfflineFolder() {
        val tree = offlineFolderUri()
        val sh = sheet().title("📁 Carpeta offline",
            if (tree == null) "Elige una carpeta: ahí caen tus descargas sin internet"
            else "Descargas de nube/servidor en tu carpeta · sincroniza solo lo que falte")
        sh.item("📂", if (tree == null) "Elegir carpeta" else "Cambiar carpeta",
            "Android te deja elegirla; la app solo escribe ahí") { pickOfflineFolder.launch(null) }
        if (tree != null) {
            if (cloudTracks.isNotEmpty()) {
                sh.item("⬇", "Sincronizar lista visible", "${cloudTracks.size} de $cloudLabel · salta las ya descargadas") {
                    syncVisibleToOfflineFolder(tree)
                }
            } else {
                sh.item("ℹ", "Primero abre una nube o servidor", "Luego vuelve aquí para sincronizar su lista visible") { showClouds() }
            }
            val children = offlineFolderChildren(tree)
                .filter { it.second.substringAfterLast('.', "").lowercase() in
                    listOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav") }
            if (children.isNotEmpty()) sh.section("En tu carpeta (${children.size})")
            children.take(100).forEach { (docId, name, size) ->
                sh.item("🎵", name.substringBeforeLast('.'), "${size / 1024} KB · toca para reproducir") {
                    val docUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                    playAndOpen(listOf(Track(id = docUri.toString(),
                        title = name.substringBeforeLast('.').ifBlank { name },
                        artist = "Carpeta offline", uri = docUri.toString(),
                        folder = "Carpeta offline", fileName = name)), 0)
                }
            }
            sh.item("🗑", "Olvidar carpeta", "No borra archivos, solo el permiso guardado", danger = true) {
                runCatching {
                    contentResolver.releasePersistableUriPermission(tree,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                prefs.edit().remove("carpeta_offline_uri").apply()
                toast("Carpeta olvidada"); showOfflineFolder()
            }
        }
        sh.show()
    }

    private fun syncVisibleToOfflineFolder(tree: Uri) {
        val tracks = cloudTracks.take(200)
        if (tracks.isEmpty()) { toast("No hay lista visible para sincronizar"); return }
        dlg().setTitle("📁 Sincronizar carpeta offline")
            .setMessage("Se descargarán las que falten de ${tracks.size} canciones de $cloudLabel a tu carpeta. Puede tardar y ocupar espacio. ¿Seguir?")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Sincronizar") { _, _ ->
                toast("Sincronizando carpeta offline…")
                Thread {
                    var ok = 0; var saltadas = 0; var fallos = 0
                    val existing = offlineFolderChildren(tree).map { it.second.lowercase() }.toMutableSet()
                    val parentDoc = android.provider.DocumentsContract.buildDocumentUriUsingTree(
                        tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
                    for (track in tracks) {
                        val safe = (track.artist + " - " + track.title)
                            .replace(Regex("[^A-Za-z0-9 _-]"), "").take(70).ifBlank { "cancion" }
                        val ext = track.fileName.substringAfterLast('.', "mp3").lowercase()
                            .takeIf { it.length in 2..5 } ?: "mp3"
                        val name = "$safe-${Integer.toHexString(track.uri.hashCode())}.$ext"
                        if (name.lowercase() in existing) { saltadas++; continue }
                        val tmp = java.io.File(cacheDir, "offline-sync-$name")
                        val done = runCatching {
                            CloudApi.downloadTrack(this, track, tmp)
                            val doc = android.provider.DocumentsContract.createDocument(
                                contentResolver, parentDoc, "audio/*", name) ?: error("sin documento")
                            contentResolver.openOutputStream(doc)?.use { out ->
                                tmp.inputStream().use { it.copyTo(out) }
                            } ?: error("sin salida")
                            existing += name.lowercase(); true
                        }.getOrDefault(false)
                        tmp.delete()
                        if (done) ok++ else fallos++
                    }
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed)
                            toast("Carpeta offline: $ok nuevas, $saltadas ya estaban, $fallos fallos 📁")
                    }
                }.start()
            }.show()
    }

    // ---------- Editor karaoke .lrc local ----------
    private fun showKaraokeEditor() {
        val track = PlayerController.current
        if (track == null || track.isRadio || track.isVideo) {
            toast("Reproduce una canción local primero 🎤"); return
        }
        val saved = prefs.getString(lyricsKey(track), null).orEmpty()
        val sh = sheet().title("🎤 Editor karaoke", "${track.title} · solo .lrc local, sin internet")
        if (saved.isNotBlank()) {
            sh.item("✏", "Editar y sincronizar letra", "Marca cada línea mientras suena") {
                openKaraokeEditor(track, saved)
            }
            sh.item("▶", "Ver letra", "Como se ve ahora") { showLyrics(track) }
        } else {
            sh.item("📥", "Importar .lrc primero", "Luego lo sincronizas aquí") {
                pendienteLetra = track; importLyrics.launch(arrayOf("*/*"))
            }
            sh.item("✍", "Pegar letra sin tiempos", "Una línea por renglón y la sincronizas") {
                val input = EditText(this).apply { hint = "Pega la letra…"; minLines = 8 }
                dlg().setTitle("✍ Pegar letra").setView(input)
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Sincronizar") { _, _ ->
                        val text = input.text.toString().trim()
                        if (text.isBlank()) toast("Pega una letra primero")
                        else openKaraokeEditor(track, text)
                    }.show()
            }
        }
        sh.show()
    }

    private fun openKaraokeEditor(track: Track, raw: String) {
        data class Line(var timeMs: Long, var text: String)
        val parsed = Lyrics.parse(raw)
        val lines = (if (parsed.isNotEmpty()) parsed.map { Line(it.timeMs, it.text) }
            else raw.lineSequence().map { it.trim() }.filter { it.isNotBlank() }
                .map { Line(0L, it) }.toList()).toMutableList()
        if (lines.isEmpty()) { toast("Esa letra no traía líneas"); return }
        var idx = 0
        val p = palette()
        val info = TextView(this).apply { setTextColor(p.soft); textSize = 14f }
        val edit = EditText(this).apply { setTextColor(p.text); minLines = 2 }
        fun stamp(ms: Long): String {
            val totalSec = ms / 1000; val cent = (ms % 1000) / 10
            return "[%02d:%02d.%02d]".format(totalSec / 60, totalSec % 60, cent)
        }
        fun wordStamp(ms: Long): String {
            val totalSec = ms / 1000; val cent = (ms % 1000) / 10
            return "<%02d:%02d.%02d>".format(totalSec / 60, totalSec % 60, cent)
        }
        fun render() {
            val line = lines[idx]
            info.text = "Línea ${idx + 1}/${lines.size} · tiempo ${stamp(line.timeMs)}" +
                if (PlayerController.current?.uri == track.uri)
                    " · canción en ${formatTime(PlayerController.positionMs.toLong())}" else ""
            if (edit.text.toString() != line.text) edit.setText(line.text)
        }
        fun commitText() { lines[idx].text = edit.text.toString().trim().ifBlank { lines[idx].text } }
        val row1 = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        val row2 = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        fun btn(parent: android.widget.LinearLayout, label: String, action: () -> Unit) {
            parent.addView(Button(this).apply {
                text = label; minHeight = dp(48); maxLines = 2; setOnClickListener { action() }
                layoutParams = android.widget.LinearLayout.LayoutParams(0,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        btn(row1, "‹ Anterior") { commitText(); idx = (idx - 1).coerceAtLeast(0); render() }
        btn(row1, "⏱ Marcar ahora") {
            commitText()
            if (PlayerController.current?.uri != track.uri) toast("Reproduce esta canción para marcar")
            else {
                lines[idx].timeMs = PlayerController.positionMs.toLong()
                if (idx < lines.lastIndex) idx++
                render()
            }
        }
        btn(row1, "Siguiente ›") { commitText(); idx = (idx + 1).coerceAtMost(lines.lastIndex); render() }
        btn(row2, "-0.5 s") { lines[idx].timeMs = (lines[idx].timeMs - 500).coerceAtLeast(0); render() }
        btn(row2, "+0.5 s") { lines[idx].timeMs += 500; render() }
        btn(row2, "▶ Ir a la línea") {
            if (PlayerController.current?.uri == track.uri)
                PlayerController.seekTo(lines[idx].timeMs)
        }
        val col = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0)
            addView(info); addView(edit); addView(row1); addView(row2)
        }
        render()
        dlg().setTitle("🎤 ${track.title}")
            .setMessage("Reproduce la canción y toca «Marcar ahora» al empezar cada línea. Al guardar se generan tiempos por palabra repartidos hasta la línea siguiente.")
            .setView(col).setNegativeButton("Cancelar", null)
            .setNeutralButton("Guardar sin palabras") { _, _ ->
                commitText()
                val out = lines.sortedBy { it.timeMs }
                    .joinToString("\n") { "${stamp(it.timeMs)}${it.text}" }
                prefs.edit().putString(lyricsKey(track), out.take(200_000)).apply()
                if (overlayUri == track.uri) { overlayUri = null; overlayLines = emptyList(); overlayLastText = "" }
                toast("Letra sincronizada guardada offline 🎤")
            }
            .setPositiveButton("Guardar karaoke") { _, _ ->
                commitText()
                val sorted = lines.sortedBy { it.timeMs }
                val out = buildString {
                    sorted.forEachIndexed { i, line ->
                        append(stamp(line.timeMs))
                        val words = line.text.split(Regex("\\s+")).filter { it.isNotBlank() }
                        val end = sorted.getOrNull(i + 1)?.timeMs ?: (line.timeMs + 4000)
                        val span = (end - line.timeMs).coerceAtLeast(500)
                        words.forEachIndexed { wi, word ->
                            append(wordStamp(line.timeMs + span * wi / maxOf(1, words.size)))
                            append(word).append(' ')
                        }
                        append('\n')
                    }
                }
                prefs.edit().putString(lyricsKey(track), out.take(200_000)).apply()
                if (overlayUri == track.uri) { overlayUri = null; overlayLines = emptyList(); overlayLastText = "" }
                toast("Karaoke por palabra guardado offline 🎤")
            }.show()
    }

    // ---------- Wear OS + gestos pantalla apagada ----------
    private fun showWearGestures() {
        val sh = sheet().title("⌚ Wear OS y gestos",
            "El reloj controla lo que suena en el teléfono; no es app de reloj independiente")
        sh.item("⌚", "Control desde Wear OS",
            "Con la canción sonando, abre los controles multimedia del reloj") {
            dlg().setTitle("⌚ Wear OS")
                .setMessage("Tu Music Flow publica su MediaSession con cola, portada y controles: Wear OS los muestra en los controles multimedia del reloj para play/pausa, siguiente/anterior y saltar en la cola.\n\nHonesto: no hay app de reloj independiente ni música offline en el reloj; el teléfono sigue reproduciendo.")
                .setPositiveButton("Entendido", null).show()
        }
        sh.toggle("👋", "Gestos con pantalla apagada",
            "Ola sobre el sensor: 1 = siguiente, 2 = play/pausa · audífonos 1/2/3 toques",
            checked = prefs.getBoolean("gestos_pantalla_apagada", false)) { on ->
            prefs.edit().putBoolean("gestos_pantalla_apagada", on).apply()
            toast(if (on) "Gestos activados 👋" else "Gestos apagados")
            PlaybackService.refresh(this)
        }
        sh.item("ℹ", "Límites honestos",
            "Android no deja tocar la pantalla apagada; por eso sensor y botones") {
            dlg().setTitle("👋 Gestos pantalla apagada")
                .setMessage("Con la pantalla apagada Android no entrega toques a la app. Lo que sí funciona:\n\n• Ola de la mano sobre el sensor de proximidad (arriba del teléfono): una ola = siguiente, dos olas seguidas = play/pausa.\n• Botón de audífonos: 1 toque play/pausa, 2 siguiente, 3 anterior.\n• Reloj Wear OS y notificación de bloqueo.\n\nEl sensor solo se escucha mientras suena música y con el ajuste activado; puede gastar un poco más de batería.")
                .setPositiveButton("Entendido", null).show()
        }
        sh.show()
    }

    // ---------- USB DAC bit-perfect ----------
    private fun showUsbDac() {
        val info = PlayerController.usbDacInfo(this)
        val on = prefs.getBoolean("usb_bitperfect", false)
        val sh = sheet().title("🎧 USB DAC bit-perfect",
            info ?: "Sin DAC USB conectado · Android 14+ · mejor esfuerzo")
        sh.toggle("🎧", "Bit-perfect USB", "Pide al sistema no mezclar ni remuestrear",
            checked = on) { enabled ->
            prefs.edit().putBoolean("usb_bitperfect", enabled).apply()
            toast(PlayerController.applyUsbBitPerfect(this, enabled))
        }
        sh.item("ℹ", "Qué necesitas y límites",
            "DAC USB, Android 14+, EQ/crossfade apagados, volumen en el DAC") {
            dlg().setTitle("🎧 USB DAC bit-perfect")
                .setMessage("Android 14+ permite pedir el mezclador BIT_PERFECT para un DAC USB, pero solo surte efecto si tu teléfono y DAC lo anuncian y el formato de salida coincide. Muchos teléfonos no lo soportan: ahí seguirá la mezcla normal, sin daño.\n\nPara acercarte: apaga EQ, balance, crossfade y normalización, y controla el volumen en el DAC. No es el modo exclusivo USB de apps tipo UAPP.")
                .setPositiveButton("Entendido", null).show()
        }
        sh.show()
    }

    private fun showV113Menu() {
        sheet().title("✨ Novedades", "Sin Spotify · letras offline/manuales (LRCLIB solo si lo activas y tocas buscar)")
            .item("✨", "Pulido v1.44.7", "Karaoke en estribillos repetidos y valores importados seguros") {
                dlg().setTitle("✨ Pulido v1.44.7")
                    .setMessage("• Letra karaoke local: si el estribillo se repite con dos tiempos en la misma línea .lrc, las palabras ahora se resaltan en cada vuelta con su propio tiempo (antes la segunda vuelta usaba los tiempos de la primera).\n• Un sello inválido tipo [00:99] en tu .lrc ya no aparece como texto de la letra.\n• Valores extremos o invertidos en un tema/EQ importado ya no pueden cerrar la app al aplicarlos.\n\nSin Spotify ni FFmpeg, letras offline/manuales (LRCLIB solo opt-in manual), IPTV solo con tus listas y 23 radios. 👑 zakponeck · vargvikernes05@gmail.com")
                    .setPositiveButton("Entendido", null).show()
            }
            .item("✨", "Pulido v1.44.6", "Menús que ya no se quedan encolados y respaldo ZIP seguro") {
                dlg().setTitle("✨ Pulido v1.44.6")
                    .setMessage("• Si la pantalla se cerraba justo mientras un menú se estaba cerrando, la compuerta de menús podía quedar bloqueada y ningún menú volvía a abrir al regresar. Ya se limpia al cerrar la pantalla.\n• Buscar ajustes y la letra sincronizada ahora abren por la misma compuerta que el resto de diálogos (antes abrían encima de la hoja anterior) y la letra recupera el diseño propio con botones de 48 dp.\n• Un respaldo ZIP con una entrada gigante ya no puede tumbar la app por memoria: el tope de 30 MB se aplica mientras se lee, no después. Igual con listas importadas de más de 5 MB (antes se recortaban en silencio) y archivos .lrc gigantes.\n\nSin Spotify, letras offline/manuales (LRCLIB solo opt-in manual), IPTV solo con tus listas y 23 radios. 👑 zakponeck · vargvikernes05@gmail.com")
                    .setPositiveButton("Entendido", null).show()
            }
            .item("✨", "Arreglo v1.44.5", "Menús en cadena sin cierres y swipe en el mini") {
                dlg().setTitle("✨ Arreglo v1.44.5")
                    .setMessage("• Arreglada la causa de cierres al tocar menús en cadena: antes la siguiente hoja o diálogo intentaba abrir mientras la actual aún se estaba cerrando. Ahora cada acción espera a que el cierre termine, y un doble toque rápido ya no dispara la opción dos veces. Aplica a todas las hojas, la cuadrícula de accesos y los diálogos.\n• Swipe en el mini reproductor: desliza a la izquierda para la siguiente canción, a la derecha para la anterior y hacia arriba para abrir el reproductor grande, en toda su zona segura sin pelear con la barra de navegación. El toque normal y los botones siguen igual.\n\nSin Spotify, letras offline/manuales, IPTV solo con tus listas y 23 radios. 👑 zakponeck · vargvikernes05@gmail.com")
                    .setPositiveButton("Entendido", null).show()
            }
            .item("✨", "Arreglo v1.44.4", "Podcast buscable, copia sin tokens, menos batería") {
                dlg().setTitle("✨ Arreglo v1.44.4")
                    .setMessage("• Los episodios de podcast RSS ya se pueden buscar con la barra, saltar capítulos y guardar dónde ibas: antes se trataban como radio en vivo y no dejaban adelantar.\n• La copia de seguridad y la sincronización ya no llevan contraseñas ni tokens en las URLs, y los canales IPTV no viajan en la copia (reimporta tu lista al restaurar).\n• Si la última cola traía canales IPTV, ahora se restaura completa con su índice.\n• Menos batería: el reproductor ya no despierta cada 2 segundos en pausa sin temporizador.\n• Una respuesta gigante de nube, capítulos RSS, Sender o un tema importado ya no puede tumbar la app por memoria.\n\nSin Spotify, letras offline/manuales, IPTV solo con tus listas y 23 radios. 👑 zakponeck · vargvikernes05@gmail.com")
                    .setPositiveButton("Entendido", null).show()
            }
            .item("✨", "Pulido v1.44.3", "Salir sin tirón y portadas anchas sin aplastar") {
                dlg().setTitle("✨ Pulido v1.44.3")
                    .setMessage("• La copia automática ya se exporta y escribe en segundo plano al salir, sin congelar la pantalla con listas grandes.\n• Las portadas muy anchas o altas ya no se decodifican aplastadas a una franja borrosa.\n\nSin Spotify, letras offline/manuales, IPTV solo con tus listas y 23 radios. 👑 zakponeck · vargvikernes05@gmail.com")
                    .setPositiveButton("Entendido", null).show()
            }
            .item("✨", "Pulido v1.44.2", "Hora de alarma propia, teclado sin tapar, arranque y scroll") {
                dlg().setTitle("✨ Pulido v1.44.2")
                    .setMessage("• La alarma musical ya elige hora y minuto exacto en hojas propias Tu Music Flow, sin el reloj del sistema.\n• Con el teclado abierto en Buscar, ya no tapa la lista ni el mini reproductor.\n• Botones de diálogos propios con zona tocable de 48 dp.\n• Arranque más ligero: la guía IPTV espera un momento si no abres en IPTV.\n• Menús y scroll de biblioteca con menos trabajo repetido: más fluido en listas largas.\n\nSin Spotify, letras offline/manuales, IPTV solo con tus listas y 23 radios. 👑 zakponeck · vargvikernes05@gmail.com")
                    .setPositiveButton("Entendido", null).show()
            }
            .item("✨", "Pulido v1.44.1", "Visualizador y portada con menos batería, color correcto") {
                dlg().setTitle("✨ Pulido v1.44.1")
                    .setMessage("• El visualizador degradado ya no pierde tu color de acento al cambiar de estilo.\n• Con visualizador real ya no hay doble redibujo: menos batería y movimiento más fluido.\n• La animación sobre la portada va a unos 30 fps, suficiente y más ligera.\n• Ecualizador de 10 bandas con menos trabajo al arrastrar y descripción accesible.\n• Interruptores de las hojas con zona tocable de 48 dp.\n\nSin Spotify, letras offline/manuales, IPTV solo con tus listas y 23 radios. 👑 zakponeck · vargvikernes05@gmail.com")
                    .setPositiveButton("Entendido", null).show()
            }
            .item("🌍", "Compatibilidad v1.43.0", "Universal: teléfono, tablet, TV y foldable · créditos en Ajustes") {
                dlg().setTitle("🌍 Compatibilidad v1.43.0")
                    .setMessage("• Un solo APK universal: sin código nativo, sirve en ARM y x86, teléfono, tablet, TV y foldable, horizontal o vertical.\n• Ya no se filtra en equipos sin micrófono (el visualizador es opcional).\n• Idioma por app en Android 13+ (español, inglés, portugués, polaco y francés).\n• Con poca memoria, la app suelta portadas cacheadas en vez de que Android la cierre y corte la música.\n• 👑 Créditos de zakponeck visibles al pie de Ajustes.\n\nSin Spotify, letras solo offline, IPTV solo con tus listas y 23 radios.")
                    .setPositiveButton("Entendido", null).show()
            }
            .item("✨", "Pulido v1.41.3", "48 dp reales, texto completo, rotación y fluidez") {
                dlg().setTitle("✨ Pulido v1.41.3")
                    .setMessage("• Chips de búsqueda/EQ/ajustes y sliders con zona tocable de 48 dp.\n• Tarjetas de inicio más altas: título y subtítulo ya no se cortan a una línea.\n• Hojas y reproductor se reajustan al girar sin tapar controles ni salirse por el cutout.\n• Biblioteca y portadas con menos redibujos al hacer scroll.\n\nSin Spotify, letras solo offline e IPTV solo con tus listas.")
                    .setPositiveButton("Entendido", null).show()
            }
            .item("✨", "Pulido v1.38.8", "Toques más grandes, búsqueda sin resultados clara, menús con respuesta táctil") {
                dlg().setTitle("✨ Pulido v1.38.8")
                    .setMessage("• Botones del reproductor grande y «Personalizar inicio» con zona tocable de 48 dp o más.\n• Si una búsqueda no encuentra nada, ahora lo dice y cómo borrarla (mantén presionado el buscador).\n• Menús y hojas: respuesta táctil visible, asa para cerrar fácil de tocar y estado activado/desactivado claro.\n• Listas IPTV/radio con atributos entre comillas simples ya no cortan el título del canal.\n• Letra offline en texto plano conserva [Coro] y [Verso].\n\nSin Spotify, letras solo offline e IPTV solo con tus listas.")
                    .setPositiveButton("Entendido", null).show()
            }
            .item("📺", "IPTV", "Importa tu M3U y mira tus canales") { go(Tab.IPTV) }
            .item("🎛", "EQ paramétrico", "5 bandas frecuencia/Q/ganancia/tipo") { showParametricEq() }
            .item("🎤", "Karaoke por palabra", "Enhanced .lrc local <mm:ss.xx>palabra, sin internet") {
                PlayerController.current?.let { showLyrics(it) } ?: toast("Reproduce una canción con .lrc local")
            }
            .item("🎧", "DJ BPM y tono", "Analiza local y mezcla por BPM") { showDjBpm() }
            .item("⏺", "Grabar radio", "Solo con permiso de la estación") { showRadioRecord() }
            .item("🎙", "Podcast RSS", "Suscripciones y episodios") { showPodcastRss() }
            .item("☁", "Nubes: sync y offline", "Listas en nube y descargas") { showClouds() }
            .item("⬇", "Nube offline", "Descargadas para sin internet") { showCloudOffline() }
            .item("🎙", "Control por voz", "Reproduce, pausa, siguiente, busca…") { startVoiceControl() }
            .item("🎨", "Temas importar/exportar", "JSON de apariencia") { showThemeTransfer() }
            .item("📊", "Estadísticas por años", "Tiempo por mes/año desde v1.13") { showStats() }
            .item("🖥", "Servidores Subsonic/Jellyfin/Plex", "Tu servidor, tu música") { showMediaServers() }
            .item("🎤", "Editor karaoke", "Sincroniza tu .lrc local") { showKaraokeEditor() }
            .item("⌚", "Wear OS y gestos", "Reloj y pantalla apagada") { showWearGestures() }
            .item("🎧", "USB DAC bit-perfect", "Android 14+, mejor esfuerzo") { showUsbDac() }
            .show()
    }

    // ---------- v1.39.0 Paquete Pro ----------
    private fun showPaquetePro() {
        val cur = PlayerController.current
        sheet().title("✨ Paquete Pro", "Sin Spotify · letras offline · IPTV solo tus listas · 23 radios")
            .section("Cola y listas")
            .item("↕", "Cola: reordenar arrastrando", "${PlayerController.queue.size} canciones") { showQueueDrag() }
            .item("⏭", "Cola siguiente", "Subir, bajar, siguiente, quitar, guardar") { go(Tab.COLA) }
            .item("🧠", "Listas inteligentes", "Favoritas, nunca, recientes, año y más") { showSmartLists() }
            .item("🗂", "Listas por década, género y carpeta", "Se arman con tu biblioteca") { showSmartExtra() }
            .item("📊", "Estadísticas y exportar CSV", "Tiempo, artistas top e historial") { showStats() }
            .section("Sonido")
            .item("🎚", "Ecualizador 10 bandas y efectos", "Graves, espacial, presets") { showEqualizer() }
            .item("🎛", "EQ paramétrico", "5 bandas frecuencia/Q/ganancia") { showParametricEq() }
            .item("🔊", "EQ por salida", "Bocina, cable o Bluetooth") { showOutputEq() }
            .item("▶", "Crossfade, gapless, velocidad y pitch", "Transiciones y fundidos") { showPlaybackSettings() }
            .item("🌙", "Temporizador de sueño") { showSleepTimer() }
            .item("🔁", "Repetir A–B") { showAB() }
            .item("🎤", "Letras .lrc y karaoke", "Offline/manual, tamaño/color/fondo") {
                cur?.let { showLyrics(it) } ?: showLyricsCustomize()
            }
            .section("Biblioteca y respaldo")
            .item("🩺", "Salud de biblioteca", "Sin portada/etiquetas y editor por lote") { showLibraryHealth() }
            .item("🧹", "Duplicados", "Exactos y parecidos, nada se borra solo") { showDuplicates() }
            .item("📁", "Carpetas vigiladas y excluidas", "Reescaneo y carpetas ocultas") { showWatchedFolders() }
            .item("📦", "Respaldo ZIP completo", "Listas, favoritos, letras, ajustes") { showBackup() }
            .item("✂", "Convertir / cortar / tono / normalizar", "Copia WAV en Descargas, original intacto") { showAudioTools() }
            .section("Pantallas y envío")
            .item("🚗", "Modo coche", "Botones grandes") { showCarMode() }
            .item("🎨", "Visualizador y temas del reproductor") { showPlayerCustomize() }
            .item("📺", "DLNA / TV", "Enviar a televisor o receptor") { showDlna() }
            .item("⌚", "Widget, notificación, Wear y Auto", "Controles fuera de la app") { showWearGestures() }
            .show()
    }

    // ---------- v1.40.0 Paquete Total ----------
    private var senderServer: java.net.ServerSocket? = null
    private var senderPin: String = ""
    private var grabadoraMuestra: android.media.MediaRecorder? = null
    private var muestraArchivo: java.io.File? = null
    private val pickCarpetaRespaldo = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        prefs.edit().putString("total_respaldo_carpeta", uri.toString())
            .putBoolean("total_respaldo_auto", true).apply()
        toast("Carpeta de respaldo guardada 📦"); showRespaldoCarpeta()
    }


    // ---------- v1.44: reconocer, comunidad opcional, cloud, DJ voz, mezclas, stats, visual, Auto ----------
    private fun showPaquete144() {
        val letrasComunidad = prefs.getBoolean("letras_comunidad_on", false)
        sheet().title("🆕 Paquete v1.44", "Sin Spotify · IPTV solo tus listas · 23 radios · letras offline/manual por defecto")
            .section("Reconocer y letras")
            .item("🎙", "Reconocer canción", "Graba 12 s y AudD identifica; token propio opcional") { showReconocer() }
            .toggle("🌐", "Letras de comunidad LRCLIB", "Apagado por defecto; solo busca si tocas y guarda offline", checked = letrasComunidad) { on ->
                prefs.edit().putBoolean("letras_comunidad_on", on).apply(); showPaquete144()
            }
            .item("🎤", "Buscar letra comunidad de la actual", if (letrasComunidad) "Manual, eliges candidato y queda offline" else "Activa primero el interruptor") {
                val cur = PlayerController.current
                if (!letrasComunidad) toast("Activa letras de comunidad primero")
                else if (cur == null || cur.isRadio || cur.isVideo) toast("Reproduce una canción local primero")
                else buscarLetraComunidad(cur)
            }
            .section("Nube y DJ")
            .item("☁", "Panel cloud directo", "Estado de nubes, offline y accesos de sync") { showCloudDashboard() }
            .item("🎙", "DJ por voz", "Di: DJ subida, DJ bajada, mezcla, reconocer, letra…") { startVoiceControl() }
            .item("🎧", "Mezcla inteligente v1.44", "Favoritos + recientes + género/década, crossfade") { showMezcla144() }
            .section("Datos y coche")
            .item("📊", "Estadísticas avanzadas", "Nunca escuchadas, géneros, décadas, tendencia mensual") { showStats144() }
            .item("🌈", "Visualizadores nuevos", "Degradado, anillos y onda neón") { showVisualizadores144() }
            .item("🚗", "Android Auto completo", "Listas, mezclas, décadas, aleatorio, favorito/repetir") { showAuto144() }
            .show()
    }
    private fun buscarLetraComunidad(track: Track) {
        if (!prefs.getBoolean("letras_comunidad_on", false)) { toast("Letras de comunidad apagadas"); return }
        toast("Buscando en LRCLIB…")
        Thread {
            val res = OnlineApi.communityLyrics(track.title, track.artist, track.durationMs)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (res.isEmpty()) { toast("LRCLIB no encontró letra para esta canción"); return@runOnUiThread }
                val sh = sheet().title("🌐 Letras LRCLIB", "Elige una; se guarda offline y no se vuelve a buscar sola")
                res.forEach { r ->
                    val tipo = when { r.instrumental -> "instrumental"; r.synced.isNotBlank() -> "sincronizada"; else -> "texto" }
                    sh.item("🎤", r.title.ifBlank { track.title },
                        listOf(r.artist, r.album, if (r.durationSec > 0) formatTime(r.durationSec * 1000L) else "", tipo)
                            .filter { it.isNotBlank() }.joinToString(" · ")) {
                        val raw = r.synced.ifBlank { r.plain }
                        if (raw.isBlank()) toast("Es instrumental, sin letra")
                        else {
                            prefs.edit().putString(lyricsKey(track), raw.take(200_000)).apply()
                            if (overlayUri == track.uri) { overlayUri = null; overlayLines = emptyList(); overlayLastText = "" }
                            showLyricsDialog(track, raw, "LRCLIB comunidad, guardada offline")
                        }
                    }
                }
                sh.show()
            }
        }.start()
    }
    private fun showCloudDashboard() {
        val providers = CloudProvider.values()
        val connected = providers.filter { CloudStore.isConnected(this, it) }
        val offline = listOf("nube-offline", "podcast-offline", "smb-offline")
            .flatMap { java.io.File(filesDir, it).listFiles()?.toList().orEmpty() }
            .filter { it.isFile && !it.name.endsWith(".part") }
        val mb = offline.sumOf { it.length() } / 1024 / 1024
        val sh = sheet().title("☁ Panel cloud", "${connected.size}/${providers.size} nubes conectadas · ${offline.size} offline · $mb MB")
        providers.forEach { prov ->
            val ok = CloudStore.isConnected(this, prov)
            sh.item(prov.icon, prov.label, if (ok) "Conectado · música, sync y offline" else "No conectado · toca para configurar") {
                cloudProviderMenu(prov)
            }
        }
        sh.section("Acciones")
        if (cloudTracks.isNotEmpty()) sh.item("🎵", "Nube visible: $cloudLabel", "${cloudTracks.size} canciones cargadas") { showCloudOffline() }
        sh.item("⬇", "Offline cloud/SMB/podcast", "${offline.size} archivos · $mb MB") { showCloudOffline() }
        connected.firstOrNull()?.let { prov ->
            sh.item("⬆", "Sync listas a ${prov.label}", "Sube listas, favoritos y ajustes") { syncPlaylistsCloud(prov, true) }
            sh.item("⬇", "Sync listas desde ${prov.label}", "Baja la copia guardada") { syncPlaylistsCloud(prov, false) }
        }
        sh.item("🖥", "Servidores propios", "Subsonic, Jellyfin, Plex, SMB/WebDAV") { showMediaServers() }
        sh.show()
    }
    private fun showMezcla144() {
        val m = musica(); if (m.isEmpty()) { toast("Tu biblioteca todavía está cargando"); return }
        val counts = store.playCounts(); val fav = store.tracks(PlaylistStore.FAVORITES).map { it.uri }.toSet()
        val recientes = store.recents().map { it.uri }.toSet()
        fun score(t: Track): Int = (counts[t.uri] ?: 0) * 3 + (if (t.uri in fav) 25 else 0) +
            (if (t.uri in recientes) 12 else 0) + (if ((counts[t.uri] ?: 0) == 0) 4 else 0)
        fun crear(nombre: String, pool: List<Track>) {
            val orden = pool.distinctBy { it.uri }.sortedByDescending { score(it) }.take(80)
                .chunked(8).flatMap { it.shuffled() }.take(50)
            if (orden.isEmpty()) { toast("Sin canciones para esa mezcla"); return }
            val sh = sheet().title("🎧 $nombre", "${orden.size} canciones · crossfade 6 s")
            sh.item("▶", "Reproducir mezcla", orden.take(3).joinToString(" · ") { it.title }) {
                prefs.edit().putInt("crossfade_sec", 6).apply(); applyPlaybackSettings(); playAndOpen(orden, 0)
            }
            sh.item("💾", "Guardar como lista", "Queda en tus listas") {
                val n = store.createImported(nombre, orden, "Mezcla inteligente v1.44")
                toast(if (n != null) "Lista guardada: $n 🎧" else "No pude guardar la lista")
            }
            orden.take(15).forEachIndexed { i, t -> sh.item("🎵", "${i + 1}. ${t.title}", t.artist) { playAndOpen(orden, i) } }
            sh.show()
        }
        val genero = m.filter { it.genre.isNotBlank() }.groupingBy { it.genre }.eachCount().maxByOrNull { it.value }?.key
        val decada = m.filter { it.year > 0 }.groupingBy { it.year / 10 * 10 }.eachCount().maxByOrNull { it.value }?.key
        sheet().title("🎧 Mezcla inteligente v1.44", "Local y offline, sin Spotify")
            .item("⭐", "Favoritos + recientes + top", "Tu núcleo de escucha") { crear("Mezcla núcleo", m) }
            .item("🔎", "Descubrir olvidadas", "Nunca o poco escuchadas") { crear("Descubrir olvidadas", m.filter { (counts[it.uri] ?: 0) <= 1 }) }
            .item("🎸", "Género fuerte: ${genero ?: "—"}", "El género con más canciones") {
                if (genero == null) toast("Sin géneros en etiquetas") else crear("Mezcla $genero", m.filter { it.genre == genero })
            }
            .item("💿", "Década fuerte: ${decada?.let { "${it}s" } ?: "—"}", "La década con más canciones") {
                if (decada == null) toast("Sin años en etiquetas") else crear("Mezcla ${decada}s", m.filter { it.year / 10 * 10 == decada })
            }
            .item("🎙", "Pedir DJ por voz", "DJ subida / bajada / estable") { startVoiceControl() }
            .show()
    }
    private fun showStats144() {
        val m = musica(); val counts = store.playCounts()
        val byUri = m.associateBy { it.uri }; val played = counts.entries.mapNotNull { (u, n) -> byUri[u]?.let { it to n } }
        val totalPlays = counts.values.sum(); val never = m.count { (counts[it.uri] ?: 0) == 0 }
        val fav = store.tracks(PlaylistStore.FAVORITES).size
        val libraryHours = m.sumOf { it.durationMs } / 3_600_000.0
        val weightedMin = if (totalPlays > 0) played.sumOf { it.first.durationMs * it.second } / totalPlays / 60_000.0 else 0.0
        fun top(label: String, key: (Track) -> String): String {
            val totals = mutableMapOf<String, Int>()
            played.forEach { (t, n) -> val k = key(t).ifBlank { "Sin dato" }; totals[k] = (totals[k] ?: 0) + n }
            val best = totals.entries.sortedByDescending { it.value }.take(5)
            return if (best.isEmpty()) "$label: sin datos" else label + ":\n" + best.joinToString("\n") {
                "• ${it.key} — ${it.value} (${if (totalPlays > 0) it.value * 100 / totalPlays else 0}%)"
            }
        }
        val months = store.listenByMonth().entries.toList().takeLast(6)
        val trend = if (months.size >= 2) {
            val a = months[months.lastIndex - 1].value; val b = months.last().value
            when { b > a -> "subiendo 📈"; b < a -> "bajando 📉"; else -> "estable" }
        } else "sin tendencia todavía"
        val msg = buildString {
            append("🎵 ${m.size} canciones · ${"%.1f".format(libraryHours)} h de biblioteca\n")
            append("▶ $totalPlays reproducciones · duración media escuchada ${"%.1f".format(weightedMin)} min\n")
            append("🆕 Nunca escuchadas: $never (${if (m.isNotEmpty()) never * 100 / m.size else 0}%)\n")
            append("⭐ Favoritos: $fav (${if (m.isNotEmpty()) fav * 100 / m.size else 0}% de la biblioteca)\n")
            append("📅 Tendencia mensual: $trend\n")
            if (months.isNotEmpty()) append(months.joinToString("\n") { "• ${it.key}: ${it.value / 60000} min" }).append("\n")
            append("\n").append(top("🎸 Géneros", { it.genre })).append("\n\n")
            append(top("💿 Décadas", { if (it.year > 0) "${it.year / 10 * 10}s" else "Sin año" })).append("\n\n")
            append(top("📁 Carpetas", { it.folder }))
            append("\n\nTodo local, sin Spotify ni nube.")
        }
        dlg().setTitle("📊 Estadísticas avanzadas").setMessage(msg)
            .setNeutralButton("Exportar CSV") { _, _ -> exportStats.launch("tu-music-flow-estadisticas.csv") }
            .setPositiveButton("Cerrar", null).show()
    }
    private fun showVisualizadores144() {
        val modos = listOf("Barras", "Espejo", "Círculo", "Onda", "Puntos que laten", "Apagado",
            "Espectro degradado", "Anillos", "Onda neón")
        showChoiceSheet("🌈 Visualizador", "Nuevos: degradado, anillos y neón", modos, prefs.getInt("vis_modo", 0)) { i ->
            prefs.edit().putInt("vis_modo", i).apply(); applyPlayerStyle(); attachVisualizer(); toast("Visualizador: ${modos[i]} 🌈")
        }
    }
    private fun showAuto144() {
        dlg().setTitle("🚗 Android Auto completo")
            .setMessage("En el coche verás: Recientes, Favoritos, Listas, Mezclas (top, descubrir, aleatorio), Canciones, Álbumes, Artistas, Géneros, Carpetas, Décadas y Radio (23 estaciones).\n\nControles: reproducir/pausar, siguiente/anterior, buscar por voz, cola, y acciones favorito, aleatorio y repetir según soporte del coche.\n\nSin Spotify; IPTV no va en Auto por seguridad, solo tus listas en el teléfono.")
            .setPositiveButton("Entendido", null).show()
    }
    // ---------- v1.42 Paquete Nuevo ----------
    private fun showPaqueteNuevo() {
        sheet().title("🆕 Paquete Nuevo v1.42", "Sin Spotify · letras offline · IPTV solo tus listas · 23 radios")
            .section("DJ y sonido")
            .item("🎧", "Plan de transiciones DJ", "Siguientes 10 desde la actual, crossfade sugerido") { showDjTransiciones() }
            .item("🎧", "EQ Bluetooth automático", if (prefs.getBoolean("perfil_auto", true)) "Activado al conectar" else "Desactivado") {
                prefs.edit().putBoolean("perfil_auto", !prefs.getBoolean("perfil_auto", true)).apply(); showPaqueteNuevo() }
            .item("🧹", "Olvidar perfiles Bluetooth", "Borra EQ guardados por dispositivo") {
                val e=prefs.edit(); prefs.all.keys.filter{it.startsWith("total_eq_bt_")}.forEach{e.remove(it)}; e.apply(); toast("Perfiles Bluetooth olvidados") }
            .section("Letra y podcast")
            .item("🎤", "Karaoke traducción: ajuste fino", "Adelanta/atrasa traducción ±500 ms por canción") { showKaraokeOffset() }
            .item("🔖", "Capítulos: anterior/siguiente", "Salta entre capítulos del episodio actual") { showCapitulosNav() }
            .section("Offline, Sender y radio")
            .item("🖥", "Inventario SMB offline", "Tamaño, viejos y .part incompletos") { showSmbInventario() }
            .item("✈", "Sender: historial y PIN nuevo", "Últimos envíos/recepciones") { showSenderHistorial() }
            .item("⏺", "Grabaciones radio: gestionar", "Reproducir, compartir o borrar") { showRadioGestion() }
            .section("Salud, respaldo y coche")
            .item("🩺", "Plan de salud exportable", "CSV con faltantes por canción") { exportarSaludCsv() }
            .item("📦", "Verificar respaldo ZIP", "Revisa entradas seguras sin importar") { verificarZip.launch(arrayOf("application/zip","*/*")) }
            .item("🚗", "Coche noche y favoritos", "Brillo bajo, favoritos grandes y voz") { showCocheNoche() }
            .show()
    }
    private val verificarZip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri==null) return@registerForActivityResult
        Thread { val names=runCatching{ contentResolver.openInputStream(uri)?.use{ java.util.zip.ZipInputStream(it).use{z-> generateSequence{z.nextEntry}.map{it.name}.take(500).toList() } } }.getOrNull().orEmpty()
            val ok=names.count{com.zakponeck.tumusicflow.core.ProTools.safeZipEntry(it)}
            runOnUiThread{ dlg().setTitle("📦 Respaldo ZIP").setMessage("${names.size} entradas · $ok seguras\n"+names.take(20).joinToString("\n")).setPositiveButton("OK",null).show() } }.start()
    }
    private fun showDjTransiciones() {
        val cur=PlayerController.current ?: run{toast("Elige una canción primero");return}
        val base=cachedBpm(cur) ?: run{toast("Analiza BPM de la actual en DJ BPM");return}
        val cand=library.filter{!it.isVideo&&!it.isRadio&&it.uri!=cur.uri}.mapNotNull{t->cachedBpm(t)?.let{t to it}}
            .sortedBy{com.zakponeck.tumusicflow.core.ProTools.djScore(base.first,it.second.first,base.second,it.second.second,energiaDe(cur,base.first),energiaDe(it.first,it.second.first),energiaDe(cur,base.first),it.first.genre==cur.genre)}.take(10)
        val sh=sheet().title("🎧 Transiciones desde ${cur.title}","${base.first} BPM · ${base.second}")
        if(cand.isEmpty()) sh.item("ℹ","Sin BPM analizados","Analiza favoritas en DJ BPM y vuelve"){}
        cand.forEach{(t,b)-> val cf=com.zakponeck.tumusicflow.core.ProTools.crossfadeSugerido(base.first,b.first,energiaDe(cur,base.first),energiaDe(t,b.first))
            sh.item("🎵",t.title,"${b.first} BPM · ${b.second} · crossfade $cf s"){ prefs.edit().putInt("crossfade_sec",cf).apply(); playAndOpen(listOf(cur,t),1) } }
        if(cand.isNotEmpty()) sh.item("💾","Guardar plan como lista","Actual + 10 transiciones"){ store.createImported("Transiciones DJ",listOf(cur)+cand.map{it.first},"Crossfade sugerido v1.42"); toast("Lista guardada 🎧") }
        sh.show()
    }
    private fun showKaraokeOffset() {
        val cur=PlayerController.current ?: run{toast("Elige una canción primero");return}
        val key="karaoke_offset_"+Integer.toHexString(cur.uri.hashCode()); var off=prefs.getInt(key,0)
        fun guardar(d:Int){off=(off+d).coerceIn(-5000,5000);prefs.edit().putInt(key,off).apply();toast("Traducción ${if(off>=0)"+" else ""}$off ms");showKaraokeOffset()}
        sheet().title("🎤 Ajuste traducción","${cur.title} · actual $off ms · offline/manual")
            .item("⏪","Atrasar 500 ms",null){guardar(-500)}.item("⏪","Atrasar 100 ms",null){guardar(-100)}
            .item("⏩","Adelantar 100 ms",null){guardar(100)}.item("⏩","Adelantar 500 ms",null){guardar(500)}
            .item("↺","Volver a 0 ms",null){guardar(-off)}
            .item("🌐","Ver/editar traducción",null){showLetraTraduccion()}.show()
    }
    private fun capitulosActuales(): List<Pair<Long,String>> {
        val cur=PlayerController.current ?: return emptyList()
        val raw=prefs.getString("total_podcast_caps_"+Integer.toHexString(cur.uri.hashCode()),"").orEmpty()
        return raw.lines().mapNotNull{ val p=it.split("|",limit=2); p.getOrNull(0)?.toLongOrNull()?.let{ms->ms to p.getOrElse(1){"Capítulo"}} }.sortedBy{it.first}
    }
    private fun showCapitulosNav() {
        val caps=capitulosActuales(); if(caps.isEmpty()){toast("Sin capítulos guardados; usa Podcasts RSS/capítulos");return}
        val pos=PlayerController.positionMs.toLong(); val idx=com.zakponeck.tumusicflow.core.ProTools.capituloActual(caps,pos)
        val sh=sheet().title("🔖 Capítulos","Actual: ${caps.getOrNull(idx)?.second ?: "—"} · ${formatTime(pos)}")
        sh.item("⏮","Capítulo anterior",null){ caps.getOrNull((idx-1).coerceAtLeast(0))?.let{PlayerController.seekTo(it.first)} }
        sh.item("⏭","Capítulo siguiente",null){ caps.getOrNull(idx+1)?.let{PlayerController.seekTo(it.first)} ?: toast("Último capítulo") }
        caps.forEachIndexed{i,c-> sh.item(if(i==idx)"▶" else "🔖",c.second,formatTime(c.first)){PlayerController.seekTo(c.first)} }
        sh.item("📤","Compartir capítulos",null){ val txt=caps.joinToString("\n"){"${formatTime(it.first)} ${it.second}"}
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,txt),"Capítulos")) }
        sh.show()
    }
    private fun showSmbInventario() {
        val dir=java.io.File(filesDir,"smb-offline"); val files=dir.listFiles()?.filter{it.isFile}.orEmpty()
        val total=files.sumOf{it.length()}; val viejos=files.filter{System.currentTimeMillis()-it.lastModified()>30L*86400000}
        sheet().title("🖥 SMB offline","${files.size} archivos · ${com.zakponeck.tumusicflow.core.ProTools.mb(total)}")
            .item("⬇","Ver offline",null){showCloudOffline()}
            .item("🧹","Borrar incompletos .part","${files.count{it.name.endsWith(".part")}} archivos"){ files.filter{it.name.endsWith(".part")}.forEach{it.delete()}; toast("Incompletos borrados"); showSmbInventario() }
            .item("🗑","Borrar más de 30 días","${viejos.size} archivos · ${com.zakponeck.tumusicflow.core.ProTools.mb(viejos.sumOf{it.length()})}",danger=true){
                dlg().setTitle("Borrar SMB viejos").setMessage("¿Borrar ${viejos.size} descargas SMB de más de 30 días?").setNegativeButton("Cancelar",null)
                .setPositiveButton("Borrar"){_,_->viejos.forEach{it.delete()};toast("SMB viejo borrado");showSmbInventario()}.show() }
            .item("🖥","Conectar SMB",null){showSmb()}.show()
    }
    private fun showSenderHistorial() {
        val hist=prefs.getString("sender_historial","").orEmpty().lines().filter{it.isNotBlank()}
        val sh=sheet().title("✈ Sender","Misma Wi-Fi · PIN · sin internet")
        sh.item("✈","Abrir Sender",null){showSender()}
        sh.item("🔢","PIN nuevo al iniciar","El próximo Sender usará otro PIN"){ senderPin=""; toast("PIN se regenerará") }
        if(hist.isEmpty()) sh.item("ℹ","Sin historial todavía","Envía o recibe una lista"){}
        hist.takeLast(20).reversed().forEach{sh.item("•",it,null){}}
        sh.show()
    }
    private fun showRadioGestion() {
        val dir=java.io.File(getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC),"RadioGrabaciones")
        val files=dir.listFiles()?.filter{it.isFile&&it.length()>0}?.sortedByDescending{it.lastModified()}.orEmpty()
        val sh=sheet().title("⏺ Grabaciones radio","${files.size} · ${com.zakponeck.tumusicflow.core.ProTools.mb(files.sumOf{it.length()})}")
        sh.item("⏺","Grabar radio",null){showRadioRecord()}
        files.take(30).forEach{f-> sh.item("🎙",f.name,"${com.zakponeck.tumusicflow.core.ProTools.mb(f.length())} · toca opciones"){
            sheet().title(f.name).item("▶","Reproducir",null){playAndOpen(listOf(Track(id=f.absolutePath,title=f.nameWithoutExtension,artist="Grabación de radio",uri=Uri.fromFile(f).toString(),folder="RadioGrabaciones",fileName=f.name)),0)}
            .item("📤","Compartir",null){ val uri=androidx.core.content.FileProvider.getUriForFile(this,packageName+".fileprovider",f)
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("audio/*").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Grabación")) }
            .item("🗑","Borrar",null,danger=true){f.delete();toast("Grabación borrada");showRadioGestion()}.show() } }
        sh.show()
    }
    private fun exportarSaludCsv() {
        val rows=library.filter{!it.isVideo&&!it.isRadio}.map{t-> listOf(t.title,t.artist,t.album,t.genre,if(t.year>0)t.year.toString() else "",if(t.albumId>0)"sí" else "no")
            .joinToString(","){com.zakponeck.tumusicflow.core.ProTools.csvCell(it)} }
        val csv="titulo,artista,album,genero,ano,portada\n"+rows.joinToString("\n")
        val f=java.io.File(cacheDir,"salud-biblioteca.csv"); f.writeText(csv)
        val uri=androidx.core.content.FileProvider.getUriForFile(this,packageName+".fileprovider",f)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Salud biblioteca CSV"))
    }
    private fun showCocheNoche() {
        val favs=store.tracks(PlaylistStore.FAVORITES)
        sheet().title("🚗 Coche noche","Botones grandes · favoritos · voz offline")
            .item("🌙","Brillo bajo coche",if(prefs.getBoolean("coche_noche",false))"Activado" else "Desactivado"){
                val on=!prefs.getBoolean("coche_noche",false); prefs.edit().putBoolean("coche_noche",on).apply()
                val lp=window.attributes; lp.screenBrightness=if(on)0.08f else -1f; window.attributes=lp; showCocheNoche() }
            .item("⭐","Favoritos coche","${favs.size} canciones"){ if(favs.isNotEmpty())playAndOpen(favs,0) else toast("Sin favoritos") }
            .item("🎙","Voz offline",null){startVoiceControl()}
            .item("🚗","Modo coche grande",null){showCarMode()}.show()
    }

    private fun showPaqueteTotal() {
        respaldoCarpetaSiToca()
        sheet().title("🚀 Paquete Total", "Sin Spotify · letras offline · IPTV/radios solo tus listas")
            .section("DJ y sonido")
            .item("🎧", "DJ armónico BPM/tono/energía", "Estable, subida o bajada, con vista previa") { showDjEnergia() }
            .item("🎚", "EQ automático por género", "Preset según el género de cada canción") { showGenreEq() }
            .item("🎧", "Perfil audífonos Bluetooth", "EQ guardado por dispositivo emparejado") { showBtEq() }
            .section("Letras")
            .item("🌐", "Traducción manual de letra", "Pega tu traducción, queda offline") { showLetraTraduccion() }
            .item("🎤", "Karaoke grande", "Letra enorme sincronizada .lrc local") {
                prefs.edit().putBoolean("letra_grande", true).putFloat("lyrics_size", 30f).apply()
                PlayerController.current?.let { showLyrics(it) } ?: toast("Reproduce una canción con .lrc local")
            }
            .section("Biblioteca y nube")
            .item("🖥", "SMB (carpeta compartida)", "PC/NAS en tu Wi-Fi, descarga y reproduce") { showSmb() }
            .item("☁", "Drive / WebDAV y nubes", "Streaming y descarga offline") { showClouds() }
            .item("⬇", "Nube offline", "Descargadas para sin internet") { showCloudOffline() }
            .item("🩺", "Salud avanzada", "Etiquetas desde nombre, portadas, duplicados parecidos") { showSaludAvanzada() }
            .section("Radio, IPTV, video y podcast")
            .item("⭐", "Favoritos radio/IPTV y guía EPG", "Solo tus listas M3U") { showRadioIptvTotal() }
            .item("⏺", "Grabar radio", "Solo con permiso de la estación") { showRadioRecord() }
            .item("🌙", "Temporizador", "Apagar al terminar o en minutos") { showSleepTimer() }
            .item("🎬", "Video flotante PiP y subtítulos", "Mini ventana y .srt/.vtt") { showVideoTotal() }
            .item("🎙", "Podcasts RSS y capítulos", "Velocidad, continuar y marcas") { showPodcastTotal() }
            .section("Compartir y reconocer")
            .item("🔳", "Compartir lista por QR", "QR con enlace Sender y PIN") { showQrLista() }
            .item("✈", "Sender teléfono a teléfono", "Wi-Fi con PIN, listas y favoritos") { showSender() }
            .item("🎙", "Reconocer canción", "Muestra con micrófono, sin tarjeta") { showReconocer() }
            .section("Coche, gestos y voz")
            .item("🚗", "Modo coche grande", "Botones enormes") { showCarMode() }
            .item("📳", "Agitar para siguiente", null, trailing = if (prefs.getBoolean("agitar", false)) "Sí" else "No") {
                val on = !prefs.getBoolean("agitar", false)
                prefs.edit().putBoolean("agitar", on).apply()
                if (on) registrarAgitar() else sensores?.unregisterListener(agitarListener)
                toast(if (on) "Agitar activado 📳" else "Agitar apagado"); showPaqueteTotal()
            }
            .item("🎙", "Control por voz offline", "Prefiere reconocimiento sin internet") { startVoiceControl() }
            .item("⌚", "Gestos y Wear OS", "Reloj y pantalla apagada") { showWearGestures() }
            .section("Respaldo y sincronía")
            .item("📦", "Respaldo automático en carpeta/SD", "Al abrir la app · conserva los últimos 5") { showRespaldoCarpeta() }
            .item("🔁", "Sincronizar favoritos por Wi-Fi", "Con Sender y PIN entre teléfonos") { showSender() }
            .show()
    }

    private fun energiaDe(t: Track, bpm: Int): Int {
        val g = t.genre.lowercase()
        var e = bpm
        if (g.contains("metal") || g.contains("punk") || g.contains("dance") || g.contains("electr")) e += 25
        if (g.contains("balada") || g.contains("acúst") || g.contains("acust") || g.contains("clásic") || g.contains("clasic")) e -= 25
        if (t.bitrate > 256_000) e += 5
        return e.coerceIn(40, 260)
    }

    private data class DjItem(val track: Track, val bpm: Int, val key: String, val energy: Int)

    private fun showDjEnergia() {
        val cur = PlayerController.current
        fun crear(modo: String) {
            val pool = (store.tracks(PlaylistStore.FAVORITES) + store.recents() + library.shuffled())
                .filter { !it.isRadio && !it.isVideo && !it.isCloud }.distinctBy { it.uri }.take(30)
            if (pool.size < 2) { toast("Necesitas canciones locales"); return }
            toast("DJ analizando ${pool.size} canciones…")
            Thread {
                val anal = pool.mapNotNull { t -> runCatching {
                    val b = analyzeBpm(t); DjItem(t, b.first, b.second, energiaDe(t, b.first))
                }.getOrNull() }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (anal.size < 2) { toast("No pude analizar suficientes canciones"); return@runOnUiThread }
                    val rest = anal.toMutableList()
                    var actual = rest.firstOrNull { it.track.uri == cur?.uri } ?: rest.first()
                    val orden = mutableListOf(actual); rest.remove(actual)
                    val eMin = anal.minOf { it.energy }; val eMax = anal.maxOf { it.energy }
                    while (rest.isNotEmpty()) {
                        val progreso = orden.size.toFloat() / anal.size
                        val objetivo = when (modo) {
                            "subida" -> (eMin + (eMax - eMin) * progreso).toInt()
                            "bajada" -> (eMax - (eMax - eMin) * progreso).toInt()
                            else -> actual.energy
                        }
                        val sig = rest.minByOrNull { cand ->
                            com.zakponeck.tumusicflow.core.ProTools.djScore(
                                actual.bpm, cand.bpm, actual.key, cand.key,
                                actual.energy, cand.energy, objetivo,
                                actual.track.genre.isNotBlank() && actual.track.genre == cand.track.genre)
                        }!!
                        orden += sig; rest.remove(sig); actual = sig
                    }
                    val saltos = orden.zipWithNext { a, b -> kotlin.math.abs(b.bpm - a.bpm) }
                    val prom = if (saltos.isEmpty()) 0 else saltos.average().toInt()
                    val cross = when { prom <= 4 -> 12; prom <= 10 -> 8; prom <= 20 -> 5; else -> 3 }
                    val vista = orden.mapIndexed { i, d ->
                        "${i + 1}. ${d.track.title} · ${d.bpm} BPM · ${d.key} " +
                            "(${com.zakponeck.tumusicflow.core.ProTools.camelot(d.key) ?: "?"}) · energía ${d.energy}"
                    }.joinToString("\n")
                    dlg().setTitle("🎧 Mezcla DJ $modo · crossfade $cross s")
                        .setMessage(vista)
                        .setNegativeButton("Cancelar", null)
                        .setNeutralButton("Guardar lista") { _, _ ->
                            val nombre = store.createImported("DJ $modo ${java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US).format(java.util.Date())}",
                                orden.map { it.track }, "DJ BPM/tono/energía local")
                            toast(if (nombre != null) "Lista guardada: $nombre 🎧" else "No pude guardar la lista")
                        }
                        .setPositiveButton("Reproducir") { _, _ ->
                            prefs.edit().putInt("crossfade_sec", cross).apply(); applyPlaybackSettings()
                            playAndOpen(orden.map { it.track }, 0)
                        }.show()
                }
            }.start()
        }
        sheet().title("🎧 DJ automático armónico", "BPM + tono Camelot + energía, todo local")
            .item("🎧", "Mezcla estable armónica", "Parecidas en BPM, tono y energía") { crear("estable") }
            .item("📈", "Mezcla en subida", "Empieza suave y termina con energía") { crear("subida") }
            .item("📉", "Mezcla en bajada", "Empieza fuerte y baja suave") { crear("bajada") }
            .item("🎧", "DJ BPM y tono", "Analizar, tap tempo y rangos") { showDjBpm() }
            .item("ℹ", "Cómo se calcula", "Puntúa BPM cercano, tono compatible, energía y género; estimado local") {}
            .show()
    }

    private fun showLetraTraduccion() {
        val cur = PlayerController.current
        if (cur == null || cur.isRadio || cur.isVideo) { toast("Reproduce una canción local primero"); return }
        val key = "letra_trad_" + Integer.toHexString(cur.uri.hashCode())
        val guardada = prefs.getString(key, "").orEmpty()
        val sh = sheet().title("🌐 Traducción manual", cur.title + " · offline, sin buscar en internet")
        if (guardada.isNotBlank()) sh.item("👀", "Ver letra y traducción", "Línea por línea") {
            val orig = prefs.getString(lyricsKey(cur), "").orEmpty()
            val oLines = Lyrics.parse(orig).map { it.text }.ifEmpty { orig.lines().filter { it.isNotBlank() } }
            val tLines = Lyrics.parse(guardada).map { it.text }.ifEmpty { guardada.lines().filter { it.isNotBlank() } }
            val texto = (0 until maxOf(oLines.size, tLines.size)).joinToString("\n\n") { i ->
                listOf(oLines.getOrNull(i).orEmpty(), tLines.getOrNull(i)?.let { "→ $it" }.orEmpty())
                    .filter { it.isNotBlank() }.joinToString("\n")
            }
            val tv = TextView(this).apply { text = texto.ifBlank { guardada }; textSize = 16f; setPadding(dp(18), dp(8), dp(18), dp(8)) }
            dlg().setTitle("🌐 ${cur.title}").setView(ScrollView(this).apply { addView(tv) })
                .setPositiveButton("Cerrar", null).show()
        }
        sh.item("✏", if (guardada.isBlank()) "Pegar traducción" else "Editar traducción", "Texto o .lrc traducido, queda en tu teléfono") {
            val input = EditText(this).apply {
                hint = "Pega aquí tu traducción…"; setText(guardada); minLines = 6
                gravity = android.view.Gravity.TOP
            }
            dlg().setTitle("🌐 Traducción de ${cur.title}").setView(input)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar offline") { _, _ ->
                    prefs.edit().putString(key, input.text.toString().take(200_000)).apply()
                    toast("Traducción guardada offline 🌐"); showLetraTraduccion()
                }.show()
        }
        if (guardada.isNotBlank()) sh.item("🎤", "Karaoke con traducción", "Original y traducción al ritmo del .lrc") {
            val orig = Lyrics.parse(prefs.getString(lyricsKey(cur), "").orEmpty())
            val trad = Lyrics.parse(guardada).map { it.text }.ifEmpty { guardada.lines().filter { it.isNotBlank() } }
            if (orig.isEmpty()) toast("Importa primero la letra original .lrc")
            else {
                val combinado = orig.mapIndexed { i, linea ->
                    val ms = linea.timeMs.coerceAtLeast(0)
                    val marca = "[%02d:%02d.%02d]".format(ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10)
                    marca + linea.text + trad.getOrNull(i)?.let { "\n$marca→ $it" }.orEmpty()
                }.joinToString("\n")
                prefs.edit().putBoolean("letra_grande", true).putFloat("lyrics_size", 30f).apply()
                showLyricsDialog(cur, combinado, "karaoke offline con traducción manual")
            }
        }
        sh.item("🎤", "Letra original .lrc", "Importar o ver la sincronizada") { showLyrics(cur) }
        sh.show()
    }

    private fun aplicarEqGuardado(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val parts = raw.split(";")
        if (parts.getOrNull(0).isNullOrBlank()) return false
        prefs.edit().putString("eq10_gains", parts[0])
            .putFloat("eq10_pre", parts.getOrNull(1)?.toFloatOrNull() ?: 0f)
            .putBoolean("eq10_on", true).apply(); loadEq10(); return true
    }

    private fun showBtEq() {
        val permiso = Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        if (!permiso) {
            sheet().title("🎧 Audífonos Bluetooth", "Android pide permiso para ver nombres emparejados")
                .item("🔐", "Dar permiso Bluetooth", "Solo nombres de dispositivos, nada se sube") {
                    pedirBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }.show(); return
        }
        val nombres = runCatching {
            (getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager)
                .adapter?.bondedDevices?.mapNotNull { it.name }?.sorted().orEmpty()
        }.getOrDefault(emptyList())
        val sh = sheet().title("🎧 Perfil audífonos Bluetooth",
            if (nombres.isEmpty()) "Sin dispositivos emparejados visibles" else "EQ guardado por dispositivo")
            .toggle("⚡", "Aplicar solo al conectar", "Usa el EQ guardado de ese dispositivo",
                checked = prefs.getBoolean("perfil_auto", true)) { on ->
                prefs.edit().putBoolean("perfil_auto", on).apply()
            }
        nombres.forEach { nombre ->
            val key = "total_eq_bt_" + Integer.toHexString(nombre.hashCode())
            sh.item("🎧", nombre, if (prefs.contains(key)) "EQ guardado · toca para aplicar" else "Toca para guardar el EQ actual") {
                val raw = prefs.getString(key, null)
                if (raw.isNullOrBlank()) {
                    prefs.edit().putString(key, eq10Gains().joinToString(",") + ";" + prefs.getFloat("eq10_pre", 0f)).apply()
                    toast("EQ guardado para $nombre 🎧")
                } else {
                    val parts = raw.split(";")
                    prefs.edit().putString("eq10_gains", parts[0])
                        .putFloat("eq10_pre", parts.getOrNull(1)?.toFloatOrNull() ?: 0f)
                        .putBoolean("eq10_on", true).apply(); loadEq10()
                    toast("EQ de $nombre aplicado 🎧")
                }
                showBtEq()
            }
        }
        sh.item("🎚", "EQ por salida", "Bocina, cable o Bluetooth en general") { showOutputEq() }
        sh.item("🎧", "Perfiles de audífonos por marca", "Curvas suaves propias") { showHeadphoneProfiles() }
        sh.show()
    }

    private fun showSmb() {
        val host = EditText(this).apply { hint = "IP o nombre del PC/NAS (192.168.1.10)"; setText(prefs.getString("total_smb_host", "")); isSingleLine = true }
        val share = EditText(this).apply { hint = "Carpeta compartida (Musica)"; setText(prefs.getString("total_smb_share", "")); isSingleLine = true }
        val user = EditText(this).apply { hint = "Usuario SMB"; setText(prefs.getString("total_smb_user", "")); isSingleLine = true }
        val pass = EditText(this).apply {
            hint = "Contraseña SMB (solo en tu teléfono)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0)
            addView(host); addView(share); addView(user); addView(pass)
        }
        dlg().setTitle("🖥 SMB carpeta compartida").setView(col)
            .setMessage("Tu PC/NAS en la misma Wi-Fi. La contraseña se guarda solo en este teléfono, nunca en chat.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Conectar y listar") { _, _ ->
                val h = host.text.toString().trim(); val s = share.text.toString().trim().trim('/')
                if (h.isBlank() || s.isBlank()) { toast("Escribe IP y carpeta compartida"); return@setPositiveButton }
                prefs.edit().putString("total_smb_host", h).putString("total_smb_share", s)
                    .putString("total_smb_user", user.text.toString().trim()).apply()
                listarSmb(h, s, user.text.toString().trim(), pass.text.toString())
            }.show()
    }

    private fun smbContext(user: String, pass: String): jcifs.CIFSContext =
        jcifs.context.SingletonContext.getInstance()
            .withCredentials(jcifs.smb.NtlmPasswordAuthenticator("", user, pass))

    private fun listarSmb(host: String, share: String, user: String, pass: String) {
        toast("Conectando SMB…")
        Thread {
            val res = runCatching {
                val ctx = smbContext(user, pass)
                val raiz = jcifs.smb.SmbFile("smb://$host/$share/", ctx)
                val audios = mutableListOf<jcifs.smb.SmbFile>()
                fun recorrer(dir: jcifs.smb.SmbFile, nivel: Int) {
                    if (nivel > 2 || audios.size >= 300) return
                    dir.listFiles()?.forEach { f ->
                        if (f.isDirectory) recorrer(f, nivel + 1)
                        else if (f.name.lowercase().substringAfterLast('.') in
                            listOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav")) audios += f
                    }
                }
                recorrer(raiz, 0); audios
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                res.onSuccess { files ->
                    if (files.isEmpty()) { toast("SMB conectado, sin audios en esa carpeta"); return@onSuccess }
                    val sh = sheet().title("🖥 SMB $share", "${files.size} audios · toca para descargar y reproducir")
                    sh.item("⬇", "Descargar hasta 50 para offline", "Quedan en Nube offline, sin internet") {
                        toast("Descargando SMB offline…")
                        Thread {
                            var ok = 0
                            files.take(50).forEach { f -> if (runCatching {
                                val dir = java.io.File(filesDir, "smb-offline").apply { mkdirs() }
                                val dest = java.io.File(dir, f.name.replace(Regex("[^A-Za-z0-9 ._()-]"), "_"))
                                if (!dest.exists() || dest.length() != f.length())
                                    f.inputStream.use { input -> dest.outputStream().use { input.copyTo(it) } }
                            }.isSuccess) ok++ }
                            runOnUiThread { if (!isFinishing && !isDestroyed) toast("SMB offline: $ok canciones ⬇") }
                        }.start()
                    }
                    files.take(100).forEach { f ->
                        sh.item("🎵", f.name, "${f.length() / 1024} KB · se descarga a caché") {
                            descargarSmb(f, user, pass)
                        }
                    }
                    sh.show()
                }.onFailure { toast("SMB falló: ${it.message?.take(120)}") }
            }
        }.start()
    }

    private fun descargarSmb(f: jcifs.smb.SmbFile, user: String, pass: String) {
        toast("Descargando ${f.name}…")
        Thread {
            val res = runCatching {
                val dir = java.io.File(filesDir, "smb-offline").apply { mkdirs() }
                val dest = java.io.File(dir, f.name.replace(Regex("[^A-Za-z0-9 ._()-]"), "_"))
                if (!dest.exists() || dest.length() != f.length()) {
                    f.inputStream.use { input -> dest.outputStream().use { input.copyTo(it) } }
                }
                dest
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                res.onSuccess { dest ->
                    playAndOpen(listOf(Track(id = dest.absolutePath, title = dest.nameWithoutExtension,
                        artist = "SMB", uri = Uri.fromFile(dest).toString(), folder = "SMB",
                        fileName = dest.name)), 0)
                }.onFailure { toast("Descarga SMB falló: ${it.message?.take(120)}") }
            }
        }.start()
    }

    private fun showRadioIptvTotal() {
        sheet().title("⭐ Radio e IPTV", "Favoritos y guía solo de tus listas")
            .item("📻", "Radios y favoritos", "23 radios guardadas y tus M3U") { go(Tab.RADIO) }
            .item("📺", "IPTV favoritos", if (prefs.getBoolean("iptv_solo_favs", false)) "Mostrando solo favoritos" else "Mostrar todos tus canales") {
                prefs.edit().putBoolean("iptv_solo_favs", !prefs.getBoolean("iptv_solo_favs", false)).apply()
                go(Tab.IPTV); refresh()
            }
            .item("🗓", "Guía EPG XMLTV", "Programa actual/siguiente si tu lista la trae") { showIptvLists() }
            .item("⏺", "Grabar radio", "Solo con permiso") { showRadioRecord() }
            .item("🌙", "Temporizador", "Dormir con radio/IPTV") { showSleepTimer() }
            .show()
    }

    private fun showVideoTotal() {
        val cur = PlayerController.current
        sheet().title("🎬 Video flotante y subtítulos", "PiP y pistas del video")
            .item("🪟", "Mini ventana flotante PiP", "Sigue viendo fuera de la app") {
                if (cur?.isVideo == true) enterVideoPip() else toast("Reproduce un video primero 🎬")
            }
            .item("💬", "Subtítulos y pistas", "Audio, .srt/.vtt incrustados o externos") { showVideoTracksMenu() }
            .item("🎬", "Mis videos", "Videos del teléfono") { go(Tab.VIDEOS) }
            .item("📺", "IPTV", "Tus canales M3U") { go(Tab.IPTV) }
            .show()
    }

    private fun showPodcastTotal() {
        val cur = PlayerController.current
        val sh = sheet().title("🎙 Podcasts", "RSS, capítulos, velocidad y continuar")
            .item("🎙", "Podcast RSS", "Suscripciones y episodios") { showPodcastRss() }
            .item("🎧", "Podcast y audiolibros locales", "Marcadores y continuar donde ibas") { showPodcasts() }
        if (cur != null) {
            val key = "total_cap_" + Integer.toHexString(cur.uri.hashCode())
            val caps = prefs.getString(key, "").orEmpty().split("\n").filter { it.contains("|") }
            sh.section("Capítulos de ${cur.title}")
            caps.forEach { linea ->
                val p = linea.split("|", limit = 2)
                val ms = p[0].toLongOrNull() ?: 0L
                sh.item("🔖", p.getOrNull(1).orEmpty().ifBlank { "Capítulo" }, formatTime(ms)) {
                    PlayerController.seekTo(ms); toast("Capítulo ${formatTime(ms)} 🎙")
                }
            }
            sh.item("➕", "Marcar capítulo aquí", "En ${formatTime(PlayerController.positionMs.toLong())}") {
                val input = EditText(this).apply { hint = "Nombre del capítulo"; isSingleLine = true }
                dlg().setTitle("🔖 Nuevo capítulo").setView(input)
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Guardar") { _, _ ->
                        val nombre = input.text.toString().trim().ifBlank { "Capítulo" }
                        val nuevas = (caps + "${PlayerController.positionMs}|$nombre")
                            .sortedBy { it.substringBefore("|").toLongOrNull() ?: 0L }
                        prefs.edit().putString(key, nuevas.joinToString("\n")).apply()
                        toast("Capítulo guardado 🔖"); showPodcastTotal()
                    }.show()
            }
            val chaptersUrl = prefs.getString(
                "total_podcast_chapters_" + Integer.toHexString(cur.uri.hashCode()), "").orEmpty()
            if (chaptersUrl.startsWith("http")) sh.item("🗂", "Importar capítulos del RSS",
                "Capítulos Podcasting 2.0 del episodio") {
                toast("Descargando capítulos RSS…")
                Thread {
                    val res = runCatching {
                        val conn = java.net.URL(chaptersUrl).openConnection() as java.net.HttpURLConnection
                        conn.connectTimeout = 15000; conn.readTimeout = 30000
                        if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                        val json = conn.inputStream.use {
                            com.zakponeck.tumusicflow.data.TextoLimitado.leer(it, 2_000_000)
                        } ?: error("Capítulos RSS demasiado grandes")
                        conn.disconnect()
                        com.zakponeck.tumusicflow.core.ProTools.parseChaptersJson(json)
                    }
                    runOnUiThread {
                        res.onSuccess { nuevos ->
                            if (nuevos.isEmpty()) toast("Ese RSS no traía capítulos legibles")
                            else {
                                val todas = (caps.map { it.substringBefore("|").toLongOrNull() to it.substringAfter("|") }
                                    .mapNotNull { if (it.first == null) null else it.first!! to it.second } + nuevos)
                                    .distinctBy { it.first }.sortedBy { it.first }
                                prefs.edit().putString(key, todas.joinToString("\n") { "${it.first}|${it.second}" }).apply()
                                toast("${nuevos.size} capítulos RSS importados 🎙"); showPodcastTotal()
                            }
                        }.onFailure { toast("Capítulos RSS fallaron: ${it.message?.take(100)}") }
                    }
                }.start()
            }
            sh.item("⏩", "Velocidad", "0.5× a 2× para podcast") { showPlaybackSettings() }
        }
        sh.show()
    }

    private fun ipLocal(): String = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { !it.isLoopbackAddress && it is java.net.Inet4Address }?.hostAddress.orEmpty()
    }.getOrDefault("")

    private fun qrBitmap(texto: String): android.graphics.Bitmap? = runCatching {
        val size = 640
        val matrix = com.google.zxing.qrcode.QRCodeWriter()
            .encode(texto, com.google.zxing.BarcodeFormat.QR_CODE, size, size)
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.RGB_565)
        for (x in 0 until size) for (y in 0 until size)
            bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
        bmp
    }.getOrNull()

    private fun listaM3u(nombre: String): String = buildString {
        append("#EXTM3U\n#PLAYLIST:$nombre\n")
        store.tracks(nombre).forEach { t ->
            append("#EXTINF:${t.durationMs / 1000},${t.artist} - ${t.title}\n${t.uri}\n")
        }
    }

    private fun showQrLista() {
        val nombres = store.names()
        if (nombres.isEmpty()) { toast("Crea una lista primero"); return }
        showChoiceSheet("🔳 Lista para QR", "El QR abre Sender con PIN en tu Wi-Fi", nombres, -1) { i ->
            val nombre = nombres[i]
            iniciarSender(nombre)
            val ip = ipLocal(); val puerto = senderServer?.localPort ?: 0
            if (ip.isBlank() || puerto == 0) { toast("Conéctate a Wi-Fi para compartir por QR"); return@showChoiceSheet }
            val url = "http://$ip:$puerto/lista?pin=$senderPin"
            val img = ImageView(this).apply {
                setImageBitmap(qrBitmap(url)); adjustViewBounds = true
                layoutParams = LinearLayout.LayoutParams(dp(280), dp(280))
            }
            val info = TextView(this).apply {
                text = "Lista: $nombre\n$ip:$puerto · PIN $senderPin\nEn el otro teléfono: Sender → Recibir, o escanea el QR en la misma Wi-Fi."
                textSize = 15f; setPadding(dp(18), dp(8), dp(18), 0)
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER_HORIZONTAL
                addView(img); addView(info)
            }
            dlg().setTitle("🔳 QR de $nombre").setView(col)
                .setNegativeButton("Detener Sender") { _, _ -> detenerSender() }
                .setPositiveButton("Listo", null).show()
        }
    }

    private fun iniciarSender(nombreLista: String) {
        detenerSender()
        senderPin = (1000..9999).random().toString()
        val server = java.net.ServerSocket(0)
        senderServer = server
        Thread {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                Thread { atenderSender(sock, nombreLista) }.start()
            }
        }.start()
    }

    private fun detenerSender() {
        runCatching { senderServer?.close() }; senderServer = null
    }

    private fun atenderSender(sock: java.net.Socket, nombreLista: String) {
        runCatching {
            sock.soTimeout = 15000
            val input = sock.getInputStream().bufferedReader()
            val primera = input.readLine().orEmpty()
            var largo = 0
            while (true) {
                val linea = input.readLine() ?: break
                if (linea.isBlank()) break
                if (linea.lowercase().startsWith("content-length:"))
                    largo = linea.substringAfter(":").trim().toIntOrNull() ?: 0
            }
            val cuerpo = if (largo > 0) {
                val buf = CharArray(largo.coerceAtMost(200_000)); var leido = 0
                while (leido < buf.size) { val n = input.read(buf, leido, buf.size - leido); if (n < 0) break; leido += n }
                String(buf, 0, leido)
            } else ""
            val partes = primera.split(" ")
            val metodo = partes.getOrNull(0).orEmpty(); val ruta = partes.getOrNull(1).orEmpty()
            val pinOk = ruta.contains("pin=$senderPin")
            val respuesta = when {
                !pinOk -> "HTTP/1.1 403 Forbidden\r\nContent-Length: 3\r\n\r\nPIN"
                metodo == "GET" && ruta.startsWith("/lista") -> {
                    val m3u = listaM3u(nombreLista)
                    "HTTP/1.1 200 OK\r\nContent-Type: audio/x-mpegurl\r\nContent-Length: ${m3u.toByteArray().size}\r\n\r\n$m3u"
                }
                metodo == "GET" && ruta.startsWith("/favoritos") -> {
                    val json = org.json.JSONArray().apply {
                        store.tracks(PlaylistStore.FAVORITES).forEach { t ->
                            put(org.json.JSONObject().put("title", t.title).put("artist", t.artist).put("uri", t.uri))
                        }
                    }.toString()
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${json.toByteArray().size}\r\n\r\n$json"
                }
                metodo == "POST" && ruta.startsWith("/favoritos") -> {
                    val n = fusionarFavoritosJson(cuerpo)
                    runOnUiThread { if (!isFinishing && !isDestroyed) toast("Sender: $n favoritos sincronizados ✈") }
                    "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok"
                }
                else -> "HTTP/1.1 404 Not Found\r\nContent-Length: 2\r\n\r\nno"
            }
            sock.getOutputStream().write(respuesta.toByteArray()); sock.getOutputStream().flush()
        }
        runCatching { sock.close() }
    }

    private fun fusionarFavoritosJson(json: String): Int {
        var n = 0
        runCatching {
            val arr = org.json.JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val titulo = o.optString("title"); val artista = o.optString("artist")
                val encontrada = library.firstOrNull {
                    it.title.equals(titulo, true) && (artista.isBlank() || it.artist.equals(artista, true))
                }
                if (encontrada != null && store.addFavorite(encontrada)) n++
            }
        }
        return n
    }

    private fun showSender() {
        val ip = ipLocal()
        val sh = sheet().title("✈ Sender teléfono a teléfono", "Misma Wi-Fi, con PIN, sin internet")
        if (senderServer == null) {
            sh.item("📤", "Enviar favoritos/lista", "Este teléfono espera con PIN") {
                val nombres = store.names().ifEmpty { listOf(PlaylistStore.FAVORITES) }
                showChoiceSheet("✈ Lista a enviar", null, nombres, -1) { i ->
                    iniciarSender(nombres[i])
                    prefs.edit().putString("sender_historial",(prefs.getString("sender_historial","")+"\nEnvío ${nombres[i]} ${java.text.SimpleDateFormat("dd/MM HH:mm",java.util.Locale.US).format(java.util.Date())}").takeLast(2000)).apply(); toast("Sender activo: $ip:${senderServer?.localPort} · PIN $senderPin ✈")
                    showSender()
                }
            }
        } else {
            sh.item("🟢", "Sender activo", "$ip:${senderServer?.localPort} · PIN $senderPin") {}
            sh.item("⏹", "Detener Sender", null, danger = true) { detenerSender(); toast("Sender detenido"); showSender() }
        }
        sh.item("📥", "Recibir de otro teléfono", "Escribe IP, puerto y PIN del otro") {
            val dir = EditText(this).apply { hint = "192.168.1.20:12345"; isSingleLine = true }
            val pin = EditText(this).apply { hint = "PIN de 4 dígitos"; inputType = android.text.InputType.TYPE_CLASS_NUMBER; isSingleLine = true }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0)
                addView(dir); addView(pin)
            }
            dlg().setTitle("📥 Recibir por Sender").setView(col)
                .setNegativeButton("Cancelar", null)
                .setNeutralButton("Recibir lista") { _, _ ->
                    recibirSender(dir.text.toString().trim(), pin.text.toString().trim(), lista = true)
                }
                .setPositiveButton("Sincronizar favoritos") { _, _ ->
                    recibirSender(dir.text.toString().trim(), pin.text.toString().trim())
                }.show()
        }
        sh.item("🔳", "Compartir lista por QR", "QR con enlace y PIN") { showQrLista() }
        sh.item("📋", "Pegar enlace QR recibido", "Importa la lista de otro teléfono") {
            val input = EditText(this).apply { hint = "http://192.168.1.20:12345/lista?pin=1234"; isSingleLine = true }
            dlg().setTitle("📋 Enlace Sender").setView(input)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Importar lista") { _, _ ->
                    val url = input.text.toString().trim()
                    val dir = url.substringAfter("://").substringBefore("/")
                    val pin = url.substringAfter("pin=", "").takeWhile { it.isDigit() }
                    recibirSender(dir, pin, lista = true)
                }.show()
        }
        sh.show()
    }

    private fun importarListaSender(m3u: String): Int {
        val entradas = com.zakponeck.tumusicflow.core.ProTools.senderEntries(m3u)
        val encontradas = entradas.mapNotNull { (artista, titulo) ->
            library.firstOrNull { it.title.equals(titulo, true) &&
                (artista.isBlank() || it.artist.equals(artista, true)) }
        }.distinctBy { it.uri }
        if (encontradas.isNotEmpty()) store.createImported(
            "Sender ${java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US).format(java.util.Date())}",
            encontradas, "Lista recibida por Sender Wi-Fi")
        return encontradas.size
    }

    private fun recibirSender(dir: String, pin: String, lista: Boolean = false) {
        if (!dir.contains(":") || pin.length != 4) { toast("Escribe IP:puerto y PIN de 4 dígitos"); return }
        toast(if (lista) "Recibiendo lista Sender…" else "Sincronizando favoritos…")
        Thread {
            val res = runCatching {
                val ruta = if (lista) "lista" else "favoritos"
                val conn = java.net.URL("http://$dir/$ruta?pin=$pin").openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 15000; conn.readTimeout = 30000
                if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode} (revisa PIN)")
                val texto = conn.inputStream.use {
                    com.zakponeck.tumusicflow.data.TextoLimitado.leer(it, 10_000_000)
                } ?: error("Respuesta Sender demasiado grande")
                conn.disconnect()
                if (lista) importarListaSender(texto) else fusionarFavoritosJson(texto)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                res.onSuccess {
                    toast(if (lista) "Lista Sender importada: $it canciones de tu biblioteca ✈"
                        else "Favoritos sincronizados: $it nuevos ✈"); refresh()
                }.onFailure { toast("Sender falló: ${it.message?.take(100)}") }
            }
        }.start()
    }

    private fun reconocerMuestra(file: java.io.File) {
        val token = CloudStore.secret(this, "audd_token").orEmpty()
        toast("Reconociendo con AudD… 🎙")
        Thread {
            val res = OnlineApi.recognize(file, token)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                res.onFailure { dlg().setTitle("🎙 Reconocer").setMessage("No pude reconocer: ${it.message}\n\nEl token de prueba tiene límite diario; puedes pegar tu token gratis de AudD (300/14 días, sin tarjeta) en Reconocer → Token AudD.")
                    .setPositiveButton("OK", null).show() }
                res.onSuccess { r ->
                    if (r == null || r.title.isBlank()) {
                        dlg().setTitle("🎙 Reconocer").setMessage("No encontré coincidencia. Acerca el teléfono, sube volumen y graba otra muestra de 12 s.")
                            .setPositiveButton("OK", null).show(); return@onSuccess
                    }
                    val linea = "${r.artist} — ${r.title}"
                    val hist = (listOf(linea) + (prefs.getString("reconocidas_hist", "") ?: "").lines().filter { it.isNotBlank() })
                        .distinct().take(30)
                    prefs.edit().putString("reconocidas_hist", hist.joinToString("\n")).apply()
                    val local = library.firstOrNull {
                        it.title.equals(r.title, true) && (r.artist.isBlank() || it.artist.contains(r.artist, true) || r.artist.contains(it.artist, true))
                    } ?: library.firstOrNull { it.title.contains(r.title, true) }
                    val sh = sheet().title("🎙 ${r.title}", listOf(r.artist, r.album, r.releaseDate, r.timecode).filter { it.isNotBlank() }.joinToString(" · "))
                    if (local != null) sh.item("▶", "Reproducir en tu biblioteca", "${local.artist} · ${local.album}") {
                        playAndOpen(listOf(local), 0)
                    }
                    sh.item("🔎", "Buscar en tu biblioteca", linea) {
                        go(Tab.BUSCAR); searchBox.setText(r.title); refresh()
                    }
                    if (prefs.getBoolean("letras_comunidad_on", false) && local != null)
                        sh.item("🎤", "Letra comunidad LRCLIB", "Manual y guardada offline") { buscarLetraComunidad(local) }
                    sh.item("📋", "Copiar nombre", linea) {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("canción reconocida", linea)); toast("Copiado 📋")
                    }
                    if (r.link.isNotBlank()) sh.item("🌐", "Abrir enlace AudD", "Sin Spotify") {
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.link))) }
                            .onFailure { toast("No se pudo abrir el enlace") }
                    }
                    sh.show()
                }
            }
        }.start()
    }
    private fun pedirTokenAudD() {
        val input = EditText(this).apply {
            hint = "Token AudD (vacío = prueba limitada)"; isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        dlg().setTitle("🔑 Token AudD opcional")
            .setMessage("Sin token usa el de prueba de AudD, con límite diario compartido. Tu token gratis (dashboard.audd.io, 300 en 14 días, sin tarjeta) queda cifrado en este teléfono y nunca va al repo.")
            .setView(input).setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar cifrado") { _, _ ->
                CloudStore.putSecret(this, "audd_token", input.text.toString().trim())
                toast("Token AudD guardado cifrado 🔑"); showReconocer()
            }.show()
    }
    private fun showReconocer() {
        val sh = sheet().title("🎙 Reconocer canción", "AudD · graba 12 s · sin tarjeta · sin Spotify")
            .item("🔑", "Token AudD opcional", if (CloudStore.secret(this, "audd_token").isNullOrBlank()) "Prueba limitada; pega el tuyo gratis" else "Token propio guardado cifrado") { pedirTokenAudD() }
        if (grabadoraMuestra == null) {
            sh.item("⏺", "Grabar muestra 12 s", "Con micrófono, queda en tu teléfono") {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 77)
                    toast("Da permiso de micrófono y vuelve a tocar 🎙")
                } else grabarMuestra()
            }
        } else {
            sh.item("⏹", "Detener muestra", muestraArchivo?.name ?: "") { detenerMuestra() }
        }
        val dir = java.io.File(filesDir, "muestras")
        dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }?.take(10)?.forEach { f ->
            sh.item("🎙", f.name, "${f.length() / 1024} KB · toca para reconocer") { reconocerMuestra(f) }
        }
        val hist = (prefs.getString("reconocidas_hist", "") ?: "").lines().filter { it.isNotBlank() }
        if (hist.isNotEmpty()) {
            sh.section("Reconocidas")
            hist.take(10).forEach { h -> sh.item("🎵", h, "Toca para buscar en biblioteca") {
                go(Tab.BUSCAR); searchBox.setText(h.substringAfter("—").trim()); refresh()
            } }
        }
        sh.show()
    }

    private fun grabarMuestra() {
        runCatching {
            val dir = java.io.File(filesDir, "muestras").apply { mkdirs() }
            val f = java.io.File(dir, "muestra-${System.currentTimeMillis()}.m4a")
            val rec = if (Build.VERSION.SDK_INT >= 31) android.media.MediaRecorder(this)
                else @Suppress("DEPRECATION") android.media.MediaRecorder()
            rec.setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
            rec.setOutputFile(f.absolutePath); rec.prepare(); rec.start()
            grabadoraMuestra = rec; muestraArchivo = f
            toast("Grabando muestra… acerca el teléfono a la música 🎙")
            mainHandler.postDelayed({ if (grabadoraMuestra != null) detenerMuestra() }, 12_000L)
            showReconocer()
        }.onFailure { toast("No pude grabar: ${it.message?.take(100)}") }
    }

    private fun detenerMuestra() {
        runCatching { grabadoraMuestra?.stop() }; runCatching { grabadoraMuestra?.release() }
        grabadoraMuestra = null
        val f = muestraArchivo
        toast("Muestra guardada: ${f?.name} 🎙")
        if (f != null && f.isFile && f.length() > 0) reconocerMuestra(f) else showReconocer()
    }

    private fun showSaludAvanzada() {
        val m = musica()
        if (m.isEmpty()) { toast("Tu biblioteca todavía está cargando"); return }
        val faltan = m.sumOf { t ->
            listOf(t.artist.isBlank() || t.artist.contains("desconocido", true),
                t.album.isBlank(), t.genre.isBlank(), t.year <= 0, t.albumId <= 0L).count { it }
        }
        val puntaje = com.zakponeck.tumusicflow.core.ProTools.healthScore(m.size, faltan)
        sheet().title("🩺 Salud avanzada", "${m.size} canciones · puntaje $puntaje/100 · correcciones solo dentro de la app")
            .item("📋", "Resumen de salud", "Sin artista ${m.count { it.artist.isBlank() }} · sin álbum ${m.count { it.album.isBlank() }} · sin género ${m.count { it.genre.isBlank() }} · sin año ${m.count { it.year <= 0 }} · sin portada ${m.count { it.albumId <= 0 }}") { showLibraryHealth() }
            .item("🏷", "Reparar etiquetas desde nombre", "“Artista - Título” del archivo") {
                val candidatas = m.filter { t ->
                    val base = t.fileName.substringBeforeLast('.').ifBlank { t.title }
                    base.contains(" - ") && (t.artist.isBlank() || t.artist.contains("desconocido", true))
                }
                if (candidatas.isEmpty()) { toast("Nada que reparar desde nombres"); return@item }
                dlg().setTitle("🏷 Reparar ${candidatas.size} canciones")
                    .setMessage("Se tomará artista y título del nombre de archivo. No se modifican tus archivos, solo Tu Music Flow.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Reparar") { _, _ ->
                        val all = correccionesPro()
                        candidatas.take(2000).forEach { t ->
                            val base = t.fileName.substringBeforeLast('.').ifBlank { t.title }
                            val artista = base.substringBefore(" - ").trim().take(120)
                            val o = all.optJSONObject(t.uri) ?: org.json.JSONObject()
                            if (artista.isNotBlank()) o.put("artist", artista)
                            all.put(t.uri, o)
                        }
                        prefs.edit().putString("pro_correcciones", all.toString()).apply()
                        toast("Etiquetas reparadas: ${minOf(candidatas.size, 2000)} 🩺"); loadLibrary()
                    }.show()
            }
            .item("🖼", "Portadas locales por lote", "cover/folder/front junto a la música") {
                val sinPortada = m.count { it.albumId <= 0 }
                toast("Sin portada de álbum: $sinPortada · las de carpeta se usan al mostrar 🖼")
                showLibraryHealth()
            }
            .item("🎶", "Duplicados por audio parecido", "Duración cercana y mismo BPM/tono") { showDupParecidos() }
            .item("🧹", "Duplicados exactos y parecidos", "Título/artista y duración") { showDuplicates() }
            .show()
    }

    private fun showDupParecidos() {
        val conBpm = musica().filter { cachedBpm(it) != null }
        if (conBpm.size < 2) { toast("Analiza BPM primero en DJ automático 🎧"); return }
        val grupos = mutableListOf<List<Track>>()
        val usados = mutableSetOf<String>()
        conBpm.forEach { a ->
            if (a.uri in usados) return@forEach
            val grupo = conBpm.filter { b ->
                b.uri !in usados && kotlin.math.abs(b.durationMs - a.durationMs) <= 2000 &&
                    cachedBpm(b)?.first == cachedBpm(a)?.first &&
                    (cachedBpm(a)?.second.isNullOrBlank() || cachedBpm(b)?.second == cachedBpm(a)?.second)
            }
            if (grupo.size > 1) { grupos += grupo; usados += grupo.map { it.uri } }
        }
        val sh = sheet().title("🎶 Audio parecido", "${grupos.size} grupos por duración+BPM · nada se borra solo")
        if (grupos.isEmpty()) sh.item("ℹ", "Sin parecidos", "Con BPM analizado no salieron grupos") {}
        grupos.take(40).forEach { grupo ->
            val t = grupo.first()
            sh.item("🎵", t.title, "${grupo.size} parecidas · ${formatTime(t.durationMs)} · ${cachedBpm(t)?.first} BPM") {
                playAndOpen(grupo, 0)
            }
        }
        sh.show()
    }

    private fun showRespaldoCarpeta() {
        val carpeta = prefs.getString("total_respaldo_carpeta", "").orEmpty()
        val fecha = prefs.getLong("total_respaldo_fecha", 0L)
        sheet().title("📦 Respaldo en carpeta/SD", "ZIP con listas, favoritos, letras y ajustes")
            .toggle("🔁", "Respaldo automático programado",
                if (fecha > 0) "Último: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(fecha))}"
                else "Al abrir la app según el intervalo",
                checked = prefs.getBoolean("total_respaldo_auto", false)) { on ->
                prefs.edit().putBoolean("total_respaldo_auto", on).apply()
                if (on && carpeta.isBlank()) pickCarpetaRespaldo.launch(null)
            }
            .item("📂", if (carpeta.isBlank()) "Elegir carpeta o SD" else "Cambiar carpeta/SD",
                if (carpeta.isBlank()) "Donde se guardará el ZIP" else "Carpeta guardada") {
                pickCarpetaRespaldo.launch(null)
            }
            .item("🗓", "Cada cuánto", when (prefs.getString("total_respaldo_intervalo", "diario")) {
                "semanal" -> "Semanal"; else -> "Diario"
            }) {
                showChoiceSheet("Respaldo programado", null, listOf("Diario", "Semanal"), -1) { i ->
                    prefs.edit().putString("total_respaldo_intervalo", if (i == 0) "diario" else "semanal")
                        .putBoolean("total_respaldo_auto", true).apply(); showRespaldoCarpeta()
                }
            }
            .item("📦", "Respaldar ahora en carpeta", "ZIP fechado, no borra los anteriores") {
                if (carpeta.isBlank()) pickCarpetaRespaldo.launch(null)
                else Thread {
                    val ok = escribirRespaldoCarpeta()
                    runOnUiThread { toast(if (ok) "Respaldo guardado en tu carpeta 📦" else "No pude escribir en esa carpeta") }
                }.start()
            }
            .item("📦", "Respaldo ZIP manual", "Elegir archivo cada vez") { showBackup() }
            .show()
    }

    private fun respaldoCarpetaSiToca() {
        if (!prefs.getBoolean("total_respaldo_auto", false)) return
        if (prefs.getString("total_respaldo_carpeta", "").isNullOrBlank()) return
        val intervalo = if (prefs.getString("total_respaldo_intervalo", "diario") == "semanal")
            7 * 86_400_000L else 86_400_000L
        if (System.currentTimeMillis() - prefs.getLong("total_respaldo_fecha", 0L) < intervalo) return
        Thread { escribirRespaldoCarpeta() }.start()
    }

    private fun escribirRespaldoCarpeta(): Boolean = runCatching {
        val tree = Uri.parse(prefs.getString("total_respaldo_carpeta", ""))
        val docId = android.provider.DocumentsContract.getTreeDocumentId(tree)
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        val nombre = "tu-music-flow-respaldo-" +
            java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date()) + ".zip"
        val destino = android.provider.DocumentsContract.createDocument(
            contentResolver, parent, "application/zip", nombre) ?: return false
        escribirRespaldoZip(destino)
        prefs.edit().putLong("total_respaldo_fecha", System.currentTimeMillis()).apply()
        runCatching {
            val hijosUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val viejos = mutableListOf<Pair<String, Long>>()
            contentResolver.query(hijosUri, arrayOf(
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue; val nom = c.getString(1) ?: continue
                    if (nom.startsWith("tu-music-flow-respaldo-") && nom.endsWith(".zip"))
                        viejos += id to c.getLong(2)
                }
            }
            viejos.sortedByDescending { it.second }.drop(5).forEach { (id, _) ->
                android.provider.DocumentsContract.deleteDocument(contentResolver,
                    android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id))
            }
        }
        true
    }.getOrDefault(false)

    private fun showQueueDrag() {
        val q = PlayerController.queue
        if (q.size < 2) { toast("Reproduce una lista para reordenar la cola"); return }
        val labels = q.mapIndexed { i, t ->
            (if (i == PlayerController.index) "▶ " else "${i + 1}. ") + t.title + " · " + t.artist
        }.toMutableList()
        val adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        val list = ListView(this).apply { this.adapter = adapter; choiceMode = ListView.CHOICE_MODE_SINGLE }
        var drag = -1
        list.setOnItemLongClickListener { _, _, pos, _ ->
            if (pos == PlayerController.index) { toast("La canción actual no se mueve"); true }
            else { drag = pos; list.setItemChecked(pos, true); toast("Arrastra ${q[pos].title}"); true }
        }
        list.setOnTouchListener { v, e ->
            if (drag >= 0) {
                when (e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        val target = list.pointToPosition(e.x.toInt(), e.y.toInt())
                        if (target in labels.indices && target != drag && target != PlayerController.index) {
                            if (PlayerController.moveQueue(drag, target)) {
                                labels.add(target, labels.removeAt(drag)); drag = target
                                adapter.notifyDataSetChanged(); list.setItemChecked(drag, true)
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        drag = -1; refresh(); updatePlayerUi(); toast("Cola reordenada ↕"); true
                    }
                    else -> true
                }
            } else false
        }
        dlg().setTitle("↕ Reordenar cola").setMessage("Mantén presionada una canción y arrástrala. La actual queda fija.")
            .setView(list).setPositiveButton("Listo") { _, _ -> refresh(); updatePlayerUi() }.show()
    }

    private fun showSmartExtra() {
        val m = musica()
        if (m.isEmpty()) { toast("Tu biblioteca todavía está cargando"); return }
        val sh = sheet().title("🗂 Listas por década, género y carpeta", "Toca para reproducir")
        fun addGroup(title: String, groups: Map<String, List<Track>>) {
            sh.section(title)
            groups.entries.sortedByDescending { it.value.size }.take(12).forEach { (name, tracks) ->
                sh.item("🎵", name, "${tracks.size} canciones") { playAndOpen(tracks.shuffled().take(200), 0) }
            }
        }
        addGroup("Décadas", m.groupBy { com.zakponeck.tumusicflow.core.ProTools.decade(it.year) })
        addGroup("Géneros", m.filter { it.genre.isNotBlank() }.groupBy { it.genre })
        addGroup("Carpetas", m.filter { it.folder.isNotBlank() }.groupBy { it.folder })
        sh.show()
    }

    private fun correccionesPro(): org.json.JSONObject =
        runCatching { org.json.JSONObject(prefs.getString("pro_correcciones", "{}")) }
            .getOrDefault(org.json.JSONObject())

    private fun aplicarCorreccionPro(t: Track): Track {
        val o = correccionesPro().optJSONObject(t.uri) ?: return t
        return t.copy(
            artist = o.optString("artist", t.artist).ifBlank { t.artist },
            album = o.optString("album", t.album).ifBlank { t.album },
            genre = o.optString("genre", t.genre).ifBlank { t.genre },
            year = o.optInt("year", t.year).takeIf { it in 1900..2100 } ?: t.year
        )
    }

    private fun showLibraryHealth() {
        val m = musica()
        if (m.isEmpty()) { toast("Tu biblioteca todavía está cargando"); return }
        val groups = listOf(
            "Sin artista" to m.filter { it.artist.isBlank() || it.artist.contains("desconocido", true) },
            "Sin álbum" to m.filter { it.album.isBlank() },
            "Sin género" to m.filter { it.genre.isBlank() },
            "Sin año" to m.filter { it.year !in 1900..2100 },
            "Sin portada de álbum" to m.filter { it.albumId <= 0 }
        )
        val sh = sheet().title("🩺 Salud de biblioteca", "${m.size} canciones · correcciones solo dentro de Tu Music Flow")
        groups.forEach { (name, tracks) ->
            sh.item("🎵", name, "${tracks.size} canciones · toca para corregir por lote") {
                if (tracks.isEmpty()) toast("Nada que corregir aquí") else showBatchFix(name, tracks)
            }
        }
        sh.item("🖼", "Portadas locales de carpeta", "Usa cover/folder/front junto a la música si existe") {
            toast("Las portadas locales de carpeta se usan al mostrar la biblioteca")
        }.show()
    }

    private fun showBatchFix(group: String, tracks: List<Track>) {
        val fields = listOf("Artista", "Álbum", "Género", "Año")
        showChoiceSheet("✏ Corregir $group", "${tracks.size} canciones · no modifica tus archivos", fields, -1) { fi ->
            val input = EditText(this).apply {
                hint = fields[fi]; if (fi == 3) inputType = android.text.InputType.TYPE_CLASS_NUMBER
            }
            dlg().setTitle("${fields[fi]} para ${tracks.size} canciones").setView(input)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Aplicar") { _, _ ->
                    val value = input.text.toString().trim().take(120)
                    if (value.isBlank() || (fi == 3 && value.toIntOrNull() !in 1900..2100)) {
                        toast("Escribe un valor válido"); return@setPositiveButton
                    }
                    val all = correccionesPro(); val key = listOf("artist", "album", "genre", "year")[fi]
                    tracks.take(2000).forEach { t ->
                        val o = all.optJSONObject(t.uri) ?: org.json.JSONObject()
                        if (fi == 3) o.put(key, value.toInt()) else o.put(key, value)
                        all.put(t.uri, o)
                    }
                    prefs.edit().putString("pro_correcciones", all.toString()).apply()
                    toast("Corregidas ${minOf(tracks.size, 2000)} canciones 🩺"); loadLibrary()
                }.show()
        }
    }

    private fun showWatchedFolders() {
        sheet().title("📁 Carpetas vigiladas", "Android avisa cambios de música/video y la app reescanea")
            .toggle("👁", "Vigilar biblioteca", "Reescaneo automático al agregar o borrar archivos",
                checked = prefs.getBoolean("pro_vigilar", true)) { on ->
                prefs.edit().putBoolean("pro_vigilar", on).apply()
                toast(if (on) "Vigilancia activada" else "Vigilancia pausada")
            }
            .item("🔄", "Reescanear ahora", "${library.size} canciones · ${videos.size} videos") { loadLibrary(); toast("Reescaneando biblioteca…") }
            .item("🙈", "Excluir carpetas", "WhatsApp, notas de voz y demás") { showHiddenFolders() }
            .item("📂", "Carpetas conocidas", carpetasConocidas.take(8).joinToString(", ").ifBlank { "Cargando…" }) { showHiddenFolders() }
            .show()
    }

    private fun salidaActual(): String {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return when {
            devices.any { it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == 26 } -> "bluetooth"
            devices.any { it.type in setOf(android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_USB_HEADSET) } -> "cable"
            else -> "bocina"
        }
    }

    private fun showOutputEq() {
        val salida = salidaActual()
        val nombre = mapOf("bluetooth" to "Bluetooth", "cable" to "Cable/USB", "bocina" to "Bocina")[salida]
        sheet().title("🔊 EQ por salida", "Salida actual: $nombre")
            .toggle("⚡", "Aplicar solo al cambiar salida", "Bluetooth o cable, si guardaste su EQ",
                checked = prefs.getBoolean("eq_salida_auto", false)) { on ->
                prefs.edit().putBoolean("eq_salida_auto", on).apply()
            }
            .item("💾", "Guardar EQ actual para $nombre", "Bandas y preamp de ahora") {
                prefs.edit().putString("pro_eq_$salida",
                    eq10Gains().joinToString(",") + ";" + prefs.getFloat("eq10_pre", 0f)).apply()
                toast("EQ guardado para $nombre 🔊")
            }
            .item("▶", "Aplicar EQ guardado de $nombre", null) {
                val raw = prefs.getString("pro_eq_$salida", null)
                if (raw.isNullOrBlank()) toast("Aún no guardas EQ para $nombre")
                else {
                    val parts = raw.split(";")
                    prefs.edit().putString("eq10_gains", parts[0])
                        .putFloat("eq10_pre", parts.getOrNull(1)?.toFloatOrNull() ?: 0f)
                        .putBoolean("eq10_on", true).apply(); loadEq10(); toast("EQ de $nombre aplicado 🔊")
                }
            }
            .item("🎚", "Abrir ecualizador", "10 bandas, graves y espacial") { showEqualizer() }
            .show()
    }

    private fun estadisticasCsv(): String {
        val counts = store.playCounts()
        val byUri = (library + store.recents()).associateBy { it.uri }
        return buildString {
            append("titulo,artista,album,genero,anio,reproducciones\n")
            counts.entries.sortedByDescending { it.value }.forEach { (uri, n) ->
                val t = byUri[uri] ?: return@forEach
                append(listOf(t.title, t.artist, t.album, t.genre, t.year.toString(), n.toString())
                    .joinToString(",") { com.zakponeck.tumusicflow.core.ProTools.csvCell(it) }).append("\n")
            }
        }
    }

    private fun escribirRespaldoZip(uri: Uri) {
        contentResolver.openOutputStream(uri)?.use { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                fun add(name: String, text: String) {
                    zip.putNextEntry(java.util.zip.ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
                }
                add("backup.json", store.exportJson())
                add("estadisticas.csv", estadisticasCsv())
                add("listas.m3u", buildString {
                    append("#EXTM3U\n")
                    store.names().forEach { name ->
                        append("#PLAYLIST:$name\n")
                        store.tracks(name).forEach { t -> append("#EXTINF:${t.durationMs / 1000},${t.artist} - ${t.title}\n${t.uri}\n") }
                    }
                })
                prefs.all.entries.filter { it.key.startsWith("letra_") && it.value is String }
                    .take(2000).forEach { add("letras/${it.key.removePrefix("letra_")}.lrc", it.value as String) }
            }
        } ?: error("Sin salida")
    }

    private fun leerRespaldoZip(uri: Uri): Boolean {
        var backup: String? = null; val letras = mutableMapOf<String, String>(); var total = 0L
        contentResolver.openInputStream(uri)?.use { input ->
            java.util.zip.ZipInputStream(input).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    require(com.zakponeck.tumusicflow.core.ProTools.safeZipEntry(e.name)) { "Entrada no permitida" }
                    // Tope DURANTE la lectura de cada entrada: readBytes()
                    // metía la entrada entera en memoria y el límite de
                    // 30 MB se miraba después (bomba ZIP = cierre).
                    val bytes = com.zakponeck.tumusicflow.data.TextoLimitado
                        .leerBytes(zip, (30_000_000L - total).toInt())
                        ?: error("ZIP demasiado grande")
                    total += bytes.size
                    when {
                        e.name == "backup.json" -> backup = bytes.decodeToString()
                        e.name.startsWith("letras/") -> letras[e.name.removePrefix("letras/").removeSuffix(".lrc")] =
                            bytes.decodeToString().take(200_000)
                    }
                    e = zip.nextEntry
                }
            }
        } ?: return false
        val json = backup ?: return false
        if (!store.importJson(json)) return false
        val editor = prefs.edit()
        letras.entries.take(2000).forEach { editor.putString("letra_" + it.key, it.value) }
        editor.putBoolean("relink_pendiente", true).apply()
        return true
    }

    private fun showAudioTools() {
        val cur = PlayerController.current
        if (cur == null || cur.isRadio || cur.isCloud) { toast("Reproduce una canción local primero"); return }
        val dur = (cur.durationMs / 1000).toInt().coerceAtLeast(1)
        val start = EditText(this).apply { hint = "Inicio en segundos"; setText("0"); inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val end = EditText(this).apply { hint = "Fin en segundos"; setText(minOf(dur, 30).toString()); inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(8)); addView(start); addView(end) }
        dlg().setTitle("✂ Audio: ${cur.title}").setView(col)
            .setMessage("Crea una copia WAV en Descargas/TuMusicFlow. Convertir = canción completa; cortar/tono = tramo; normalizar = volumen parejo. MP3 no: Android no trae codificador libre.")
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Convertir completa") { _, _ -> exportarWav(cur, 0, dur, false, "convertida") }
            .setPositiveButton("Cortar / tono") { _, _ ->
                val range = com.zakponeck.tumusicflow.core.ProTools.validRange(
                    start.text.toString().toIntOrNull() ?: 0, end.text.toString().toIntOrNull() ?: 30, dur)
                if (range == null) toast("Tramo válido: 1 a 600 segundos")
                else exportarWav(cur, range.first, range.second, true, "tono")
            }.show()
    }

    private fun exportarWav(track: Track, startSec: Int, endSec: Int, normalize: Boolean, suffix: String) {
        toast("Creando copia WAV…")
        Thread {
            val result = runCatching { decodeToWav(track, startSec, endSec, normalize, suffix) }
            runOnUiThread {
                result.onSuccess { toast("Guardado en Descargas/TuMusicFlow: $it 🎵"); loadLibrary() }
                    .onFailure { toast("No pude crear el WAV: ${it.message ?: "formato no compatible"}") }
            }
        }.start()
    }

    private fun decodeToWav(track: Track, startSec: Int, endSec: Int, normalize: Boolean, suffix: String): String {
        val extractor = android.media.MediaExtractor()
        val temp = java.io.File(cacheDir, "pro-${System.currentTimeMillis()}.pcm")
        try {
            extractor.setDataSource(this, Uri.parse(track.uri), null)
            var index = -1; var format: android.media.MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { index = i; format = f; break }
            }
            require(index >= 0 && format != null) { "Sin pista de audio" }
            extractor.selectTrack(index); extractor.seekTo(startSec * 1_000_000L, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: error("Sin formato")
            val sampleRate = format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
            val channels = runCatching { format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2).coerceIn(1, 2)
            val codec = android.media.MediaCodec.createDecoderByType(mime)
            var peak = 1
            try {
                codec.configure(format, null, null, 0); codec.start()
                val info = android.media.MediaCodec.BufferInfo(); var inputDone = false; var outputDone = false
                temp.outputStream().buffered().use { pcm ->
                    while (!outputDone) {
                        if (!inputDone) {
                            val idx = codec.dequeueInputBuffer(10_000)
                            if (idx >= 0) {
                                val buf = codec.getInputBuffer(idx)
                                val time = extractor.sampleTime
                                val size = if (buf == null || time < 0 || time > endSec * 1_000_000L) -1 else extractor.readSampleData(buf, 0)
                                if (size < 0) { codec.queueInputBuffer(idx, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                                else { codec.queueInputBuffer(idx, 0, size, time, 0); extractor.advance() }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                        if (outIdx >= 0) {
                            if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                            val buf = codec.getOutputBuffer(outIdx)
                            if (buf != null && info.size > 0 && info.presentationTimeUs <= endSec * 1_000_000L) {
                                val bytes = ByteArray(info.size); buf.position(info.offset); buf.get(bytes)
                                for (i in bytes.indices step 2) {
                                    val v = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xff)).toShort().toInt()
                                    peak = maxOf(peak, kotlin.math.abs(v))
                                }
                                pcm.write(bytes)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                        }
                    }
                }
            } finally { runCatching { codec.stop() }; runCatching { codec.release() } }
            require(temp.length() > 44) { "No se decodificó audio" }
            val gain = if (normalize) com.zakponeck.tumusicflow.core.ProTools.normalizeGain(peak) else 1.0
            val safe = track.title.replace(Regex("[^A-Za-z0-9áéíóúñ _-]"), "").trim().ifBlank { "cancion" }.take(60)
            val name = "$safe-$suffix.wav"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/TuMusicFlow")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Sin permiso de Descargas")
            contentResolver.openOutputStream(uri)?.use { out ->
                val dataSize = temp.length()
                fun le(v: Long, n: Int) { repeat(n) { out.write(((v shr (it * 8)) and 0xff).toInt()) } }
                out.write("RIFF".toByteArray()); le(36 + dataSize, 4); out.write("WAVEfmt ".toByteArray())
                le(16, 4); le(1, 2); le(channels.toLong(), 2); le(sampleRate.toLong(), 4)
                le((sampleRate * channels * 2).toLong(), 4); le((channels * 2).toLong(), 2); le(16, 2)
                out.write("data".toByteArray()); le(dataSize, 4)
                temp.inputStream().buffered().use { input ->
                    val buf = ByteArray(8192); var read: Int
                    while (input.read(buf).also { read = it } > 0) {
                        if (gain != 1.0) for (i in 0 until read - 1 step 2) {
                            val v = (((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xff)).toShort().toInt() * gain)
                                .toInt().coerceIn(-32768, 32767)
                            buf[i] = (v and 0xff).toByte(); buf[i + 1] = ((v shr 8) and 0xff).toByte()
                        }
                        out.write(buf, 0, read)
                    }
                }
            } ?: error("No se pudo escribir")
            return name
        } finally { extractor.release(); temp.delete() }
    }

    private fun toast(msg: String) = Toast.makeText(this, com.zakponeck.tumusicflow.ui.Idioma.t(msg), Toast.LENGTH_SHORT).show()

    private class RowHolder(view: View) {
        var estiloAplicado: Int = -1
        var escalaAplicada: Float = -1f
        var ultimoTitulo: String? = null
        var ultimoSubtitulo: String? = null
        var ultimoDato: String? = null
        var ultimoActual: Int? = null
        var ultimaDescripcion: String? = null
        var descTitulo: String? = null; var descSubtitulo: String? = null
        var descDato: String? = null; var descActual: Boolean? = null
        var descSonando: Boolean? = null
        var ultimoColorTitulo: Int? = null
        var ultimoColorSuave: Int? = null
        var ultimaFuenteTitulo: Typeface? = null
        var ultimaFuenteSub: Typeface? = null
        var ultimaVisibilidadPortada: Int? = null
        var ultimoSeleccionado: Boolean? = null
        val titulo: TextView = view.findViewById(R.id.itemTitulo)
        val subtitulo: TextView = view.findViewById(R.id.itemSubtitulo)
        val dato: TextView = view.findViewById(R.id.itemDato)
        val portada: ImageView = view.findViewById(R.id.itemPortada)
        init {
            // Portada con esquinas redondeadas como el resto de la app.
            val radio = Diseno.RADIO_PORTADA * view.resources.displayMetrics.density
            portada.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, v.width, v.height, radio)
                }
            }
            portada.clipToOutline = true
        }
    }

    private inner class RowAdapter(
        initialRows: List<Row>,
        initialState: RowState
    ) : BaseAdapter() {
        private var items: List<Row> = initialRows
        var state: RowState = initialState
            private set
        // Estilo leído una vez por actualización, no por cada fila al hacer scroll.
        private var cachedPalette: Palette = palette()
        private var cachedEstiloBib: Int = prefs.getInt("estilo_biblioteca", 0)
        private var cachedPortadas: Boolean = prefs.getBoolean("portadas", true)
        private var cachedEscala: Float = prefs.getFloat("text_scale", 1f)
        private var cachedBold: Boolean = prefs.getBoolean("bold_titles", false)
        // Typeface una vez por actualizacion, no por fila al hacer scroll.
        private var cachedTypefaceTitulo: Typeface = appTypeface(cachedBold)
        private var cachedTypefaceSub: Typeface = appTypeface(false)
        private var cachedTypefaceActual: Typeface = appTypeface(true)
        private var currentUri: String? = PlayerController.current?.uri
        private var currentPlaying: Boolean = PlayerController.isPlaying

        fun refreshCurrent(uri: String?, playing: Boolean) {
            if (currentUri == uri && currentPlaying == playing) return
            currentUri = uri; currentPlaying = playing
            val first = listView.firstVisiblePosition
            for (i in 0 until listView.childCount) {
                val pos = first + i
                if (pos in items.indices) getView(pos, listView.getChildAt(i), listView)
            }
        }
        private var padH = dp(10); private var padV = dp(8); private var padVCompacto = dp(4)

        fun update(newRows: List<Row>, newState: RowState) {
            items = newRows
            state = newState
            cachedPalette = palette()
            cachedEstiloBib = prefs.getInt("estilo_biblioteca", 0)
            cachedPortadas = prefs.getBoolean("portadas", true)
            cachedEscala = prefs.getFloat("text_scale", 1f)
            cachedBold = prefs.getBoolean("bold_titles", false)
            cachedTypefaceTitulo = appTypeface(cachedBold)
            cachedTypefaceSub = appTypeface(false)
            cachedTypefaceActual = appTypeface(true)
            currentUri = PlayerController.current?.uri
            currentPlaying = PlayerController.isPlaying
            notifyDataSetChanged()
        }
        fun rowAt(position: Int): Row? = items.getOrNull(position)
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = items.getOrNull(position)?.key?.startsWith("seccion:") != true
        override fun getCount() = items.size
        override fun getItem(position: Int) = items.getOrNull(position)
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: LayoutInflater.from(this@MainActivity)
                .inflate(R.layout.item_track, parent, false).also { it.tag = RowHolder(it) }
            val holder = view.tag as? RowHolder ?: RowHolder(view).also { view.tag = it }
            val row = items.getOrNull(position) ?: return view
            val p = cachedPalette
            val track = row.track
            val esActual = track != null && track.uri == currentUri
            if (holder.ultimoTitulo != row.title) {
                holder.ultimoTitulo = row.title; holder.titulo.text = row.title
            }
            if (holder.ultimoSubtitulo != row.subtitle) {
                holder.ultimoSubtitulo = row.subtitle; holder.subtitulo.text = row.subtitle
            }
            val colorTitulo = if (esActual) p.accent else p.text
            if (holder.ultimoColorTitulo != colorTitulo) {
                holder.ultimoColorTitulo = colorTitulo; holder.titulo.setTextColor(colorTitulo)
            }
            val fuenteTitulo = if (esActual) cachedTypefaceActual else cachedTypefaceTitulo
            if (holder.ultimaFuenteTitulo !== fuenteTitulo) {
                holder.ultimaFuenteTitulo = fuenteTitulo; holder.titulo.typeface = fuenteTitulo
            }
            if (holder.ultimoColorSuave != p.soft) {
                holder.ultimoColorSuave = p.soft; holder.subtitulo.setTextColor(p.soft)
            }
            if (holder.ultimaFuenteSub !== cachedTypefaceSub) {
                holder.ultimaFuenteSub = cachedTypefaceSub; holder.subtitulo.typeface = cachedTypefaceSub
            }
            val esGrupo = state.tab == Tab.CATEGORIAS && state.category?.grouped == true &&
                state.categoryValue == null
            val dato = when {
                esGrupo -> "›"
                esActual -> (if (currentPlaying) "▶" else "⏸") +
                    if (row.datoText.isBlank()) "" else "\n" + row.datoText
                else -> row.datoText
            }
            if (holder.ultimoDato != dato) { holder.ultimoDato = dato; holder.dato.text = dato }
            val colorDato = if (esActual) p.accent else p.soft
            if (holder.dato.currentTextColor != colorDato) holder.dato.setTextColor(colorDato)
            val claveActual = if (esActual) p.accent else 0
            if (holder.ultimoActual != claveActual) {
                holder.ultimoActual = claveActual
                view.background = if (esActual) Diseno.fondoChip(
                    p.accent, dp(Diseno.RADIO_TARJETA).toFloat(), dp(1)) else null
            }
            val estiloBib = cachedEstiloBib
            val visibilidadPortada = if (cachedPortadas && estiloBib != 3) View.VISIBLE else View.GONE
            if (holder.ultimaVisibilidadPortada != visibilidadPortada) {
                holder.ultimaVisibilidadPortada = visibilidadPortada
                holder.portada.visibility = visibilidadPortada
            }
            val coverDp = when (estiloBib) { 1 -> 38; 2 -> 76; else -> 54 }
            val coverPx = dp(coverDp)
            if (holder.portada.layoutParams.width != coverPx || holder.portada.layoutParams.height != coverPx) {
                holder.portada.layoutParams = holder.portada.layoutParams.apply {
                    width = coverPx; height = coverPx
                }
            }
            val escala = cachedEscala
            if (holder.estiloAplicado != estiloBib || holder.escalaAplicada != escala) {
                holder.estiloAplicado = estiloBib; holder.escalaAplicada = escala
                holder.titulo.textSize = when (estiloBib) { 1 -> 13f; 2 -> 17f; else -> 15f } * escala
                holder.subtitulo.textSize = (if (estiloBib == 1) 11f else 12f) * escala
                view.setPadding(padH, if (estiloBib == 1) padVCompacto else padV, padH, if (estiloBib == 1) padVCompacto else padV)
            }
            if (holder.portada.visibility == View.VISIBLE) {
                ArtworkLoader.load(this@MainActivity, track, holder.portada, if (estiloBib == 2) 288 else 144)
            }
            // TalkBack lee la fila como una sola descripción clara (con estado
            // si es la que suena), no título/subtítulo/dato por separado.
            if (holder.ultimoSeleccionado != esActual) {
                holder.ultimoSeleccionado = esActual; view.isSelected = esActual
            }
            // Solo reconstruir el texto accesible cuando cambia alguna parte:
            // en scroll rapido eran miles de cadenas identicas por segundo.
            if (holder.descTitulo != row.title || holder.descSubtitulo != row.subtitle ||
                holder.descDato != row.datoText || holder.descActual != esActual ||
                holder.descSonando != currentPlaying) {
                holder.descTitulo = row.title; holder.descSubtitulo = row.subtitle
                holder.descDato = row.datoText; holder.descActual = esActual
                holder.descSonando = currentPlaying
                val descripcion = buildString {
                    append(row.title)
                    if (row.subtitle.isNotBlank()) append(". ").append(row.subtitle)
                    if (row.datoText.isNotBlank()) append(". ")
                        .append(row.datoText.replace("\n", ", "))
                    if (esActual) append(if (currentPlaying) ". Sonando ahora" else ". En pausa")
                }
                holder.ultimaDescripcion = descripcion
                view.contentDescription = descripcion
            }
            return view
        }
    }

}
