package com.zakponeck.tumusicflow

import android.Manifest
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.PlayerView
import com.zakponeck.tumusicflow.data.ArtworkLoader
import com.zakponeck.tumusicflow.data.M3uParser
import com.zakponeck.tumusicflow.data.MusicRepository
import com.zakponeck.tumusicflow.data.PlaylistStore
import com.zakponeck.tumusicflow.data.Track
import com.zakponeck.tumusicflow.player.PlayerController
import java.util.Calendar
import kotlin.random.Random

class MainActivity : AppCompatActivity() {
    private enum class Tab { INICIO, BIBLIOTECA, CATEGORIAS, LISTAS, RADIO, VIDEOS, BUSCAR, AJUSTES }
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
        COMPOSITORES("Compositores", "✍", true)
    }
    private data class Row(val title: String, val subtitle: String, val track: Track? = null, val key: String? = null)
    private data class Palette(val bg: Int, val surface: Int, val text: Int, val soft: Int, val accent: Int)

    private lateinit var store: PlaylistStore
    private val prefs by lazy { getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE) }
    private var tab = Tab.INICIO
    private var library: List<Track> = emptyList()
    private var radio: List<Track> = emptyList()
    private var videos: List<Track> = emptyList()
    private var pantallaCompleta = false
    private var visible: List<Track> = emptyList()
    private var openPlaylist: String? = null
    private var category: Category? = null
    private var categoryValue: String? = null
    private var rows: List<Row> = emptyList()
    private var lastRecentUri: String? = null
    private var searchFilter = "Todo"

    private lateinit var root: View
    private lateinit var panelInicio: View
    private lateinit var panelReproductor: View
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
    private lateinit var timeNow: TextView
    private lateinit var timeTotal: TextView
    private lateinit var btnPlay: Button
    private lateinit var btnShuffle: Button
    private lateinit var btnRepeat: Button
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

    private val handler = Handler(Looper.getMainLooper())
    private var seeking = false
    private val ticker = object : Runnable {
        override fun run() {
            if (!seeking) {
                val dur = PlayerController.durationMs
                if (dur > 0) {
                    seek.max = dur; seek.progress = PlayerController.positionMs
                    if (::grandeSeek.isInitialized) { grandeSeek.max = dur; grandeSeek.progress = PlayerController.positionMs }
                }
                timeNow.text = formatTime(PlayerController.positionMs.toLong())
                timeTotal.text = if (PlayerController.current?.isRadio == true) "EN VIVO" else formatTime(dur.toLong())
                if (::grandeTiempoActual.isInitialized) {
                    grandeTiempoActual.text = timeNow.text
                    grandeTiempoTotal.text = timeTotal.text
                }
            }
            handler.postDelayed(this, 500)
        }
    }

    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) loadLibrary()
        else { toast(getString(R.string.permiso_denegado)); refresh() }
    }
    private val importM3u = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching { contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }
            .getOrNull()?.let { text ->
                val parsed = M3uParser.parse(text)
                if (parsed.isNotEmpty()) {
                    radio = parsed; tab = Tab.RADIO; openPlaylist = null; refresh()
                    toast("Radio importada: ${parsed.size} estaciones 📻")
                } else toast("Ese archivo no traía estaciones válidas")
            } ?: toast("No se pudo leer el archivo")
    }

    private val exportBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching { contentResolver.openOutputStream(uri)?.use { it.write(store.exportJson().toByteArray()) } }
            .onSuccess { toast("Copia de seguridad guardada ☁") }.onFailure { toast("No se pudo guardar la copia") }
    }
    private val importBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val text = runCatching { contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
        if (text != null && store.importJson(text)) { toast("Copia restaurada: listas y favoritos ☁"); refresh() }
        else toast("Esa copia no es válida de Tu Music Flow")
    }

    override fun attachBaseContext(newBase: Context) {
        val p = newBase.getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE)
        if (p.getBoolean("letra_grande", false)) {
            val config = android.content.res.Configuration(newBase.resources.configuration)
            config.fontScale = 1.18f
            super.attachBaseContext(newBase.createConfigurationContext(config))
        } else super.attachBaseContext(newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = PlaylistStore(this)
        tab = when (prefs.getString("pantalla_inicial", "INICIO")) {
            "BIBLIOTECA" -> Tab.BIBLIOTECA; "CATEGORIAS" -> Tab.CATEGORIAS
            "LISTAS" -> Tab.LISTAS; "RADIO" -> Tab.RADIO; "VIDEOS" -> Tab.VIDEOS; "BUSCAR" -> Tab.BUSCAR; "AJUSTES" -> Tab.AJUSTES; else -> Tab.INICIO
        }
        root = findViewById(R.id.raiz); panelInicio = findViewById(R.id.panelInicio)
        panelReproductor = findViewById(R.id.panelReproductor)
        saludo = findViewById(R.id.saludo); resumen = findViewById(R.id.resumen)
        seccionInicio = findViewById(R.id.seccionInicio)
        listView = findViewById(R.id.lista); emptyView = findViewById(R.id.vacio)
        searchBox = findViewById(R.id.buscar); nowTitle = findViewById(R.id.ahoraTitulo)
        nowArtist = findViewById(R.id.ahoraArtista); nowData = findViewById(R.id.ahoraDatos)
        nowArt = findViewById(R.id.ahoraPortada); seek = findViewById(R.id.progreso)
        timeNow = findViewById(R.id.tiempoActual); timeTotal = findViewById(R.id.tiempoTotal)
        btnPlay = findViewById(R.id.btnPlay); btnShuffle = findViewById(R.id.btnAleatorio)
        btnRepeat = findViewById(R.id.btnRepetir)
        panelGrande = findViewById(R.id.panelGrande); filaRuta = findViewById(R.id.filaRuta)
        ruta = findViewById(R.id.ruta)
        btnAccion1 = findViewById(R.id.btnNuevaLista); btnAccion2 = findViewById(R.id.btnImportar)
        grandeTitulo = findViewById(R.id.grandeTitulo); grandeArtista = findViewById(R.id.grandeArtista)
        grandeDatos = findViewById(R.id.grandeDatos); grandePortada = findViewById(R.id.grandePortada)
        grandeSeek = findViewById(R.id.grandeProgreso)
        grandeTiempoActual = findViewById(R.id.grandeTiempoActual); grandeTiempoTotal = findViewById(R.id.grandeTiempoTotal)
        btnPlayGrande = findViewById(R.id.btnPlayGrande); btnShuffleGrande = findViewById(R.id.btnAleatorioGrande)
        btnRepeatGrande = findViewById(R.id.btnRepetirGrande); btnFavoritoGrande = findViewById(R.id.btnFavoritoGrande); grandeVideo = findViewById(R.id.grandeVideo)
        radio = runCatching { MusicRepository.loadBundledRadio(this) }.getOrDefault(emptyList())

        findViewById<Button>(R.id.navInicio).setOnClickListener { go(Tab.INICIO) }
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
        findViewById<Button>(R.id.bibFormatos).setOnClickListener { goCategory(Category.FORMATOS) }
        findViewById<Button>(R.id.bibFavoritos).setOnClickListener { goCategory(Category.FAVORITOS) }
        findViewById<Button>(R.id.ajInterfaz).setOnClickListener { showSettings() }
        findViewById<Button>(R.id.ajReproduccion).setOnClickListener { showPlaybackSettings() }
        findViewById<Button>(R.id.ajCache).setOnClickListener { askClearCache() }
        findViewById<Button>(R.id.ajAlmacenamiento).setOnClickListener { showStorage() }
        findViewById<Button>(R.id.ajCopia).setOnClickListener { showBackup() }
        findViewById<Button>(R.id.ajAcerca).setOnClickListener { showAbout() }
        findViewById<Button>(R.id.btnPersonalizarInicio).setOnClickListener { showHomeCustomize() }
        findViewById<Button>(R.id.btnAjustes).setOnClickListener { showMainMenu() }
        btnAccion1.setOnClickListener { onAction1() }
        btnAccion2.setOnClickListener { onAction2() }
        findViewById<Button>(R.id.btnAtras).setOnClickListener { goBack() }
        findViewById<Button>(R.id.btnGenerosInicio).setOnClickListener { goCategory(Category.GENEROS) }
        findViewById<Button>(R.id.btnArtistasInicio).setOnClickListener { goCategory(Category.ARTISTAS) }
        findViewById<Button>(R.id.btnAlbumesInicio).setOnClickListener { goCategory(Category.ALBUMES) }
        findViewById<Button>(R.id.btnAleatorioInicio).setOnClickListener {
            if (library.isEmpty()) toast("Todavía no cargó tu biblioteca") else {
                PlayerController.shuffle = true
                PlayerController.playQueue(this, library, Random.nextInt(library.size))
            }
        }
        findViewById<Button>(R.id.btnFavoritosInicio).setOnClickListener {
            val favs = store.tracks(PlaylistStore.FAVORITES)
            if (favs.isEmpty()) toast("Aún no tienes favoritos ⭐") else PlayerController.playQueue(this, favs, 0)
        }
        findViewById<Button>(R.id.btnRadioInicio).setOnClickListener { go(Tab.RADIO) }
        findViewById<Button>(R.id.btnDatos).setOnClickListener {
            PlayerController.current?.let { showTrackData(it) } ?: toast("Elige una canción primero")
        }
        panelReproductor.setOnClickListener { openFullPlayer() }
        findViewById<Button>(R.id.btnCerrarGrande).setOnClickListener { closeFullPlayer() }
        findViewById<Button>(R.id.btnPantallaCompleta).setOnClickListener { toggleFullscreen() }
        findViewById<Button>(R.id.btnEcualizadorGrande).setOnClickListener { showEqualizer() }
        findViewById<Button>(R.id.btnDatosGrande).setOnClickListener {
            PlayerController.current?.let { showTrackData(it) } ?: toast("Elige una canción primero")
        }
        btnPlayGrande.setOnClickListener { btnPlay.performClick() }
        findViewById<Button>(R.id.btnSiguienteGrande).setOnClickListener { PlayerController.next() }
        findViewById<Button>(R.id.btnAnteriorGrande).setOnClickListener { PlayerController.previous() }
        btnShuffleGrande.setOnClickListener { btnShuffle.performClick() }
        btnRepeatGrande.setOnClickListener { btnRepeat.performClick() }
        btnFavoritoGrande.setOnClickListener {
            val t = PlayerController.current ?: return@setOnClickListener
            toast(if (store.addFavorite(t)) getString(R.string.agregada_favoritos) else "Ya estaba en Favoritos ⭐")
            updatePlayerUi()
        }
        findViewById<Button>(R.id.btnAgregarGrande).setOnClickListener {
            PlayerController.current?.let { askAddToPlaylist(it) } ?: toast("Elige una canción primero")
        }
        grandeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) grandeTiempoActual.text = formatTime(progress.toLong())
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) { seeking = false; PlayerController.seekTo(grandeSeek.progress) }
        })

        btnPlay.setOnClickListener {
            if (PlayerController.current == null && visible.isNotEmpty()) PlayerController.playQueue(this, visible, 0)
            else PlayerController.toggle()
        }
        findViewById<Button>(R.id.btnSiguiente).setOnClickListener { PlayerController.next() }
        findViewById<Button>(R.id.btnAnterior).setOnClickListener { PlayerController.previous() }
        btnShuffle.setOnClickListener {
            PlayerController.shuffle = !PlayerController.shuffle; updatePlayerUi()
            toast(if (PlayerController.shuffle) "Aleatorio activado 🔀" else "Aleatorio apagado")
        }
        btnRepeat.setOnClickListener {
            val mode = PlayerController.cycleRepeat(); updatePlayerUi()
            toast(when (mode) {
                PlayerController.Repeat.OFF -> "Repetir apagado"
                PlayerController.Repeat.ALL -> "Repetir todo 🔁"
                PlayerController.Repeat.ONE -> "Repetir esta canción 🔂"
            })
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) timeNow.text = formatTime(progress.toLong())
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) { seeking = false; PlayerController.seekTo(seek.progress) }
        })
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { refresh() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        searchBox.setOnEditorActionListener { _, _, _ -> saveRecentSearch(); false }
        listView.setOnItemClickListener { _, _, position, _ -> onRowClicked(position) }
        listView.setOnItemLongClickListener { _, _, position, _ -> onRowLongClicked(position) }

        PlayerController.onChanged = { runOnUiThread {
            val cur = PlayerController.current
            if (cur != null && cur.uri != lastRecentUri) {
                lastRecentUri = cur.uri; if (!cur.isVideo) { store.addRecent(cur); store.incrementPlay(cur) }
                if (tab == Tab.INICIO) refresh()
            }
            applyEqualizerSettings()
            updatePlayerUi()
        } }
        PlayerController.configure(
            prefs.getInt("crossfade_sec", 0),
            prefs.getBoolean("fade_play_pause", true),
            prefs.getFloat("speed", 1f),
            prefs.getBoolean("normalize", false)
        )
        PlayerController.onSleepEnd = { runOnUiThread { toast("Temporizador de sueño: reproducción pausada 🌙") } }
        PlayerController.onError = { track -> runOnUiThread {
            toast(getString(if (track?.isRadio == true) R.string.error_radio else R.string.error_local))
        } }

        applyTheme()
        applyWindowInsets()
        setupSwipeTabs()
        requestAudioIfNeeded()
        refresh(); updatePlayerUi()
    }

    override fun onResume() { super.onResume(); handler.post(ticker); updatePlayerUi() }
    override fun onPause() { handler.removeCallbacks(ticker); super.onPause() }

    /** Transición ligera de lista: desvanecer + deslizar suave, sin librerías. */
    private fun animateList(direction: Int = 1) {
        if (!::listView.isInitialized) return
        listView.alpha = 0.35f
        listView.translationX = 36f * direction
        listView.animate().alpha(1f).translationX(0f).setDuration(200).start()
        if (::panelInicio.isInitialized && panelInicio.visibility == View.VISIBLE) {
            panelInicio.alpha = 0.5f
            panelInicio.animate().alpha(1f).setDuration(200).start()
        }
    }
    private fun go(newTab: Tab) {
        val direction = if (newTab.ordinal >= tab.ordinal) 1 else -1
        tab = newTab; openPlaylist = null
        if (newTab == Tab.CATEGORIAS) { category = null; categoryValue = null }
        refresh(); animateList(direction)
    }
    private fun goCategory(cat: Category) {
        tab = Tab.CATEGORIAS; openPlaylist = null; category = cat; categoryValue = null
        refresh(); animateList(1)
    }
    private fun openFullPlayer() {
        if (PlayerController.current == null) { toast("Elige una canción y luego toca el reproductor para abrirlo en grande 🎵"); return }
        panelGrande.visibility = View.VISIBLE; updatePlayerUi()
        panelGrande.alpha = 0f; panelGrande.translationY = 60f
        panelGrande.animate().alpha(1f).translationY(0f).setDuration(220).start()
    }
    /** Atrás por niveles: reproductor grande → grupo → categorías → lista. */
    private fun closeFullPlayer() {
        if (pantallaCompleta) toggleFullscreen()
        if (::grandeVideo.isInitialized) grandeVideo.player = null
        panelGrande.animate().alpha(0f).translationY(40f).setDuration(180).withEndAction {
            panelGrande.visibility = View.GONE; panelGrande.alpha = 1f; panelGrande.translationY = 0f
        }.start()
    }
    private fun toggleFullscreen() {
        pantallaCompleta = !pantallaCompleta
        val controller = WindowInsetsControllerCompat(window, root)
        if (pantallaCompleta) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            grandeVideo.layoutParams = grandeVideo.layoutParams.apply {
                height = (resources.displayMetrics.heightPixels * 0.62f).toInt()
            }
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            grandeVideo.layoutParams = grandeVideo.layoutParams.apply {
                height = (240 * resources.displayMetrics.density).toInt()
            }
        }
        grandeVideo.requestLayout()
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
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!goBack()) super.onBackPressed() }

    private fun onAction1() {
        when (tab) {
            Tab.BIBLIOTECA -> {
                val ordenes = listOf("TITULO", "ARTISTA", "ALBUM", "ANO", "DURACION")
                val actual = prefs.getString("orden", "TITULO") ?: "TITULO"
                val siguiente = ordenes[(ordenes.indexOf(actual) + 1).mod(ordenes.size)]
                prefs.edit().putString("orden", siguiente).apply()
                toast("Orden: ${siguiente.lowercase()}"); refresh()
            }
            Tab.CATEGORIAS -> if (!goBack()) toast("Ya estás en Categorías 🗂")
            Tab.LISTAS -> askNewPlaylist()
            Tab.RADIO -> importM3u.launch(arrayOf("*/*"))
            Tab.VIDEOS -> toast("${videos.size} videos en tu teléfono 🎬")
            Tab.INICIO, Tab.BUSCAR, Tab.AJUSTES -> {}
        }
    }
    private fun onAction2() {
        when (tab) {
            Tab.BIBLIOTECA -> go(Tab.CATEGORIAS)
            Tab.CATEGORIAS -> {
                if (visible.isEmpty()) toast("Abre una categoría primero 🗂") else {
                    PlayerController.shuffle = true
                    PlayerController.playQueue(this, visible, Random.nextInt(visible.size))
                }
            }
            Tab.LISTAS -> { openPlaylist = PlaylistStore.FAVORITES; refresh() }
            Tab.RADIO -> {
                radio = runCatching { MusicRepository.loadBundledRadio(this) }.getOrDefault(radio)
                toast("Radios incluidas restauradas: ${radio.size} 📻"); refresh()
            }
            Tab.VIDEOS -> goCategory(Category.CARPETAS)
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
    private fun loadLibrary() {
        Thread {
            val loaded = runCatching { MusicRepository.loadLocalMusic(this) }.getOrDefault(emptyList())
            val loadedVideos = runCatching { MusicRepository.loadLocalVideos(this) }.getOrDefault(emptyList())
            runOnUiThread { library = loaded; videos = loadedVideos; refresh() }
        }.start()
    }

    private fun homeSource(): List<Track> {
        val recents = store.recents()
        if (recents.isNotEmpty()) { seccionInicio.text = "🕘 Recientes"; return recents }
        val favs = store.tracks(PlaylistStore.FAVORITES)
        if (favs.isNotEmpty()) { seccionInicio.text = "⭐ Favoritos"; return favs }
        seccionInicio.text = "🎵 Tu biblioteca"
        return library.take(30)
    }

    private fun sortedTracks(list: List<Track>): List<Track> = when (prefs.getString("orden", "TITULO")) {
        "ARTISTA" -> list.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.trackNumber % 1000 }, { it.title.lowercase() }))
        "ALBUM" -> list.sortedWith(compareBy({ it.album.lowercase() }, { it.trackNumber % 1000 }, { it.title.lowercase() }))
        "ANO" -> list.sortedWith(compareByDescending<Track> { it.year }.thenBy { it.title.lowercase() })
        "DURACION" -> list.sortedByDescending { it.durationMs }
        else -> list.sortedBy { it.title.lowercase() }
    }

    private fun mostPlayed(): List<Track> {
        val counts = store.playCounts()
        if (counts.isEmpty()) return emptyList()
        val byUri = (library + store.recents() + store.tracks(PlaylistStore.FAVORITES))
            .associateBy { it.uri }
        return counts.entries.sortedByDescending { it.value }
            .mapNotNull { byUri[it.key] }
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
            .map { it.key to sortedTracks(it.value) }
            .sortedWith(
                if (cat == Category.ANOS) compareByDescending { it.first.toIntOrNull() ?: 0 }
                else compareBy { it.first.lowercase() }
            )

    private fun categoryTracks(cat: Category, value: String?): List<Track> = when (cat) {
        Category.TODAS -> sortedTracks(library)
        Category.FAVORITOS -> store.tracks(PlaylistStore.FAVORITES)
        Category.RECIENTES -> store.recents()
        Category.MAS -> mostPlayed()
        else -> sortedTracks(library.filter { groupKey(cat, it) == value })
    }

    private fun categoryCount(cat: Category): Int = when {
        cat.grouped -> categoryGroups(cat).size
        else -> categoryTracks(cat, null).size
    }

    private fun trackRow(t: Track): Row {
        val extra = when {
            tab == Tab.CATEGORIAS && category == Category.MAS ->
                " · 🔥 ${store.playCounts()[t.uri] ?: 0} veces"
            tab == Tab.CATEGORIAS && category == Category.CARPETAS && t.folder.isNotBlank() ->
                " · 📁 ${t.folder}"
            else -> ""
        }
        return Row(t.title, t.subtitle + extra, t)
    }

    private fun refresh() {
        if (!::listView.isInitialized) return
        updateTabUi()
        panelInicio.visibility = if (tab == Tab.INICIO && openPlaylist == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.panelBiblioteca).visibility =
            if (tab == Tab.CATEGORIAS && category == null && openPlaylist == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.panelBuscar).visibility = if (tab == Tab.BUSCAR) View.VISIBLE else View.GONE
        findViewById<View>(R.id.panelAjustes).visibility = if (tab == Tab.AJUSTES) View.VISIBLE else View.GONE
        findViewById<View>(R.id.filaAcciones).visibility =
            if (tab == Tab.INICIO || tab == Tab.BUSCAR || tab == Tab.AJUSTES ||
                (tab == Tab.CATEGORIAS && category == null)) View.GONE else View.VISIBLE
        searchBox.visibility = if (tab == Tab.AJUSTES) View.GONE else View.VISIBLE
        if (tab == Tab.INICIO) buildHomeCards()
        if (tab == Tab.BUSCAR) buildSearchChips()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greet = when (hour) { in 5..11 -> "Buenos días"; in 12..19 -> "Buenas tardes"; else -> "Buenas noches" }
        val name = prefs.getString("nombre", "Brandon").orEmpty().ifBlank { "Brandon" }
        saludo.text = "$greet, $name 👋"
        val flac = library.count { it.isFlac }
        resumen.text = "${library.size} canciones · $flac FLAC · ${videos.size} videos · ${store.tracks(PlaylistStore.FAVORITES).size} favoritos · ${radio.size} radios"
        searchBox.hint = when (tab) {
            Tab.CATEGORIAS -> "Buscar género, artista, álbum, carpeta…"
            Tab.RADIO -> "Buscar estación…"
            Tab.VIDEOS -> "Buscar video o carpeta…"
            Tab.LISTAS -> "Buscar lista o canción…"
            Tab.BUSCAR -> "Buscar en todo: pistas, álbumes, artistas…"
            else -> "Buscar canción, artista o álbum…"
        }
        when (tab) {
            Tab.BIBLIOTECA -> {
                btnAccion1.text = "↕ Orden: ${(prefs.getString("orden", "TITULO") ?: "TITULO").lowercase()}"
                btnAccion2.text = "🗂 Categorías"
            }
            Tab.CATEGORIAS -> { btnAccion1.text = "← Atrás"; btnAccion2.text = "🔀 Reproducir todo" }
            Tab.LISTAS -> { btnAccion1.text = "➕ Nueva lista"; btnAccion2.text = "⭐ Favoritos" }
            Tab.RADIO -> { btnAccion1.text = "📥 Importar M3U"; btnAccion2.text = "📻 Radios incluidas" }
            Tab.VIDEOS -> { btnAccion1.text = "🎬 ${videos.size} videos"; btnAccion2.text = "📁 Carpetas" }
            Tab.INICIO, Tab.BUSCAR, Tab.AJUSTES -> {}
        }

        var rutaText: String? = null
        var emptyText = getString(R.string.sin_canciones)
        val allRows: List<Row> = when {
            openPlaylist != null -> {
                rutaText = "⭐ Listas › $openPlaylist"
                emptyText = "Esta lista está vacía.\nMantén presionada una canción para agregarla."
                store.tracks(openPlaylist!!).map { trackRow(it) }
            }
            tab == Tab.INICIO -> homeSource().map { trackRow(it) }
            tab == Tab.BIBLIOTECA -> sortedTracks(library).map { trackRow(it) }
            tab == Tab.RADIO -> {
                emptyText = "Sin estaciones. Importa un archivo .m3u"
                radio.map { trackRow(it) }
            }
            tab == Tab.VIDEOS -> {
                emptyText = "Sin videos o falta el permiso de video.\nFormatos según códecs de tu teléfono: MP4, MKV, WebM, MOV…"
                videos.map { trackRow(it) }
            }
            tab == Tab.LISTAS -> {
                emptyText = getString(R.string.sin_listas)
                store.names().map { Row(it, "${store.tracks(it).size} canciones · toca para abrir", key = it) }
            }
            tab == Tab.AJUSTES -> { emptyText = ""; emptyList() }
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
                categoryGroups(cat).map { (value, tracks) ->
                    val cover = tracks.firstOrNull()
                    Row(value, "${tracks.size} canciones · toca para ver", cover, key = value)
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

        val query = searchBox.text?.toString()?.trim().orEmpty().lowercase()
        rows = if (query.isEmpty()) allRows else allRows.filter { row ->
            row.title.lowercase().contains(query) || row.subtitle.lowercase().contains(query) ||
                (row.track?.let {
                    it.genre.lowercase().contains(query) || it.folder.lowercase().contains(query) ||
                        it.formatLabel.lowercase().contains(query) || it.year.toString().contains(query)
                } ?: false)
        }
        visible = rows.mapNotNull { it.track }
            .filter { row -> tab != Tab.CATEGORIAS || categoryValue != null || category?.grouped != true }
        // En la lista de grupos la portada es solo ilustrativa: no es cola de reproducción.
        if (tab == Tab.CATEGORIAS && category?.grouped == true && categoryValue == null) visible = emptyList()
        listView.adapter = RowAdapter(rows)
        emptyView.text = emptyText
        emptyView.visibility = if (rows.isEmpty() && tab != Tab.AJUSTES && !(tab == Tab.CATEGORIAS && category == null)) View.VISIBLE else View.GONE
    }

    private fun onRowClicked(position: Int) {
        val row = rows.getOrNull(position) ?: return
        if (tab == Tab.BUSCAR) saveRecentSearch()
        when {
            openPlaylist != null -> playRow(row)
            tab == Tab.LISTAS -> { openPlaylist = row.key; refresh(); animateList(1) }
            tab == Tab.CATEGORIAS && category == null -> {
                category = Category.values().firstOrNull { it.name == row.key }
                categoryValue = null; refresh(); animateList(1)
            }
            tab == Tab.CATEGORIAS && category?.grouped == true && categoryValue == null -> {
                categoryValue = row.key; refresh(); animateList(1)
            }
            tab == Tab.BUSCAR && row.key?.contains(":") == true -> {
                val catName = row.key!!.substringBefore(":"); val value = row.key!!.substringAfter(":")
                category = Category.values().firstOrNull { it.name == catName }; categoryValue = value
                tab = Tab.CATEGORIAS; refresh(); animateList(1)
            }
            else -> playRow(row)
        }
    }

    private fun playRow(row: Row) {
        val track = row.track ?: return
        val index = visible.indexOfFirst { it.uri == track.uri }
        if (index >= 0) PlayerController.playQueue(this, visible, index)
        else PlayerController.playQueue(this, listOf(track), 0)
        if (track.isVideo) openFullPlayer()
    }

    private fun onRowLongClicked(position: Int): Boolean {
        val row = rows.getOrNull(position) ?: return false
        // En menús de grupos/listas, mantener presionado no abre opciones de canción.
        if (openPlaylist == null && (tab == Tab.LISTAS ||
            (tab == Tab.CATEGORIAS && (category == null || (category?.grouped == true && categoryValue == null))))) return false
        val track = row.track ?: return false
        val options = arrayOf("⭐ Agregar a Favoritos", "➕ Agregar a una lista…", "ℹ Ver datos de la canción")
        AlertDialog.Builder(this).setTitle(track.title).setItems(options) { _, which ->
            when (which) {
                0 -> toast(if (store.addFavorite(track)) getString(R.string.agregada_favoritos) else "Ya estaba en Favoritos ⭐")
                1 -> askAddToPlaylist(track)
                2 -> showTrackData(track)
            }
        }.show()
        return true
    }

    private fun askAddToPlaylist(track: Track) {
        val names = store.names().toTypedArray()
        AlertDialog.Builder(this).setTitle("Agregar a…").setItems(names) { _, i ->
            toast(if (store.add(names[i], track)) "Agregada a ${names[i]}" else "Ya estaba en ${names[i]}")
        }.show()
    }

    /** Aplica ecualizador guardado (activado, preset o bandas) si hay sesión de audio. */
    private fun applyEqualizerSettings() {
        val eq = PlayerController.equalizer() ?: return
        runCatching {
            eq.enabled = prefs.getBoolean("eq_enabled", false)
            if (!eq.enabled) return
            val bands = prefs.getString("eq_bands", null)
            val preset = prefs.getInt("eq_preset", -1)
            if (!bands.isNullOrBlank()) {
                val levels = bands.split(",").mapNotNull { it.toShortOrNull() }
                for (i in 0 until minOf(levels.size, eq.numberOfBands.toInt())) {
                    eq.setBandLevel(i.toShort(), levels[i].coerceIn(eq.bandLevelRange[0], eq.bandLevelRange[1]))
                }
            } else if (preset in 0 until eq.numberOfPresets) {
                eq.usePreset(preset.toShort())
            }
        }
    }

    private fun showEqualizer() {
        val eq = PlayerController.equalizer()
        if (eq == null) {
            toast("Reproduce una canción primero para activar el ecualizador 🎚")
            return
        }
        val estado = if (prefs.getBoolean("eq_enabled", false)) "activado" else "apagado"
        val options = arrayOf(
            "🎚 Ecualizador: $estado (toca para cambiar)",
            "🎛 Presets del teléfono (${eq.numberOfPresets})",
            "📊 Bandas manuales (${eq.numberOfBands} bandas)",
            "↩ Restablecer (plano)"
        )
        AlertDialog.Builder(this).setTitle("Ecualizador")
            .setMessage("Ecualizador del sistema Android. Bandas y presets dependen de tu teléfono; algunos equipos lo limitan con audífonos Bluetooth.")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val nuevo = !prefs.getBoolean("eq_enabled", false)
                        prefs.edit().putBoolean("eq_enabled", nuevo).apply()
                        applyEqualizerSettings()
                        toast(if (nuevo) "Ecualizador activado 🎚" else "Ecualizador apagado")
                    }
                    1 -> {
                        val names = (0 until eq.numberOfPresets).map { eq.getPresetName(it.toShort()) }.toTypedArray()
                        if (names.isEmpty()) toast("Tu teléfono no trae presets") else
                            AlertDialog.Builder(this).setTitle("Preset").setItems(names) { _, i ->
                                prefs.edit().putBoolean("eq_enabled", true)
                                    .putInt("eq_preset", i).remove("eq_bands").apply()
                                applyEqualizerSettings(); toast("Preset: ${names[i]} 🎛")
                            }.show()
                    }
                    2 -> showEqualizerBands(eq)
                    3 -> {
                        prefs.edit().remove("eq_bands").remove("eq_preset").apply()
                        runCatching {
                            for (i in 0 until eq.numberOfBands) eq.setBandLevel(i.toShort(), 0)
                        }
                        toast("Ecualizador plano ↩")
                    }
                }
            }.setNegativeButton("Cerrar", null).show()
    }

    private fun showEqualizerBands(eq: android.media.audiofx.Equalizer) {
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 24)
        }
        val min = eq.bandLevelRange[0].toInt(); val max = eq.bandLevelRange[1].toInt()
        for (band in 0 until eq.numberOfBands) {
            val freqHz = eq.getCenterFreq(band.toShort()) / 1000
            val label = TextView(this)
            fun labelText(level: Int) =
                if (freqHz >= 1000) "${freqHz / 1000} kHz · ${"%.1f".format(level / 100.0)} dB"
                else "$freqHz Hz · ${"%.1f".format(level / 100.0)} dB"
            label.text = labelText(eq.getBandLevel(band.toShort()).toInt())
            val seekBar = SeekBar(this).apply {
                this.max = max - min
                progress = eq.getBandLevel(band.toShort()).toInt() - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        val level = (progress + min).toShort()
                        runCatching { eq.setBandLevel(band.toShort(), level) }
                        label.text = labelText(level.toInt())
                        val levels = (0 until eq.numberOfBands).map { eq.getBandLevel(it.toShort()).toString() }
                        prefs.edit().putBoolean("eq_enabled", true)
                            .putString("eq_bands", levels.joinToString(",")).remove("eq_preset").apply()
                        runCatching { eq.enabled = true }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            }
            container.addView(label); container.addView(seekBar)
        }
        AlertDialog.Builder(this).setTitle("Bandas del ecualizador")
            .setView(ScrollView(this).apply { addView(container) })
            .setPositiveButton("Listo", null).show()
    }

    /** Borra caché de portadas/temporales. NO borra listas, favoritos ni ajustes. */
    private fun askClearCache() {
        AlertDialog.Builder(this).setTitle("Borrar caché")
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
            prefs.getBoolean("normalize", false)
        )
    }

    /** Ajustes de reproducción (ideas tipo Symfonium, código propio). */
    private fun showPlaybackSettings() {
        val crossfade = prefs.getInt("crossfade_sec", 0)
        val fade = prefs.getBoolean("fade_play_pause", true)
        val speed = prefs.getFloat("speed", 1f)
        val normalize = prefs.getBoolean("normalize", false)
        val sleepMin = (PlayerController.sleepRemainingMs / 60000).toInt()
        val options = arrayOf(
            "🔀 Crossfade entre canciones: ${if (crossfade == 0) "apagado (gapless)" else "$crossfade s"}",
            "🎚 Fundido al pausar/reproducir: ${if (fade) "sí" else "no"}",
            "⏩ Velocidad: ${speed}x",
            "🔊 Normalización de volumen: ${if (normalize) "sí (aprox. +3 dB)" else "no"}",
            "🌙 Temporizador de sueño: ${if (sleepMin > 0) "quedan ~$sleepMin min" else "apagado"}",
            "ℹ Gapless: siempre activo con crossfade apagado"
        )
        AlertDialog.Builder(this).setTitle("Ajustes de reproducción")
            .setMessage("Gapless y crossfade no van juntos: con crossfade apagado, ExoPlayer pasa sin hueco (mejor mismo códec/muestreo); con crossfade, las canciones se mezclan unos segundos (solo audio local, no radio/video).")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val secs = intArrayOf(0, 2, 3, 5, 8, 10, 12)
                        val labels = secs.map { if (it == 0) "Apagado (gapless)" else "$it segundos" }.toTypedArray()
                        AlertDialog.Builder(this).setTitle("Crossfade").setItems(labels) { _, i ->
                            prefs.edit().putInt("crossfade_sec", secs[i]).apply()
                            applyPlaybackSettings(); showPlaybackSettings()
                        }.show()
                    }
                    1 -> {
                        prefs.edit().putBoolean("fade_play_pause", !fade).apply()
                        applyPlaybackSettings(); showPlaybackSettings()
                    }
                    2 -> {
                        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                        val labels = speeds.map { "${it}x" }.toTypedArray()
                        AlertDialog.Builder(this).setTitle("Velocidad").setItems(labels) { _, i ->
                            prefs.edit().putFloat("speed", speeds[i]).apply()
                            applyPlaybackSettings(); showPlaybackSettings()
                        }.show()
                    }
                    3 -> {
                        prefs.edit().putBoolean("normalize", !normalize).apply()
                        applyPlaybackSettings()
                        toast("Normalización aproximada del sistema; puede saturar pistas ya altas")
                        showPlaybackSettings()
                    }
                    4 -> showSleepTimer()
                    5 -> toast("Gapless activo: deja crossfade apagado para paso sin hueco 🎵")
                }
            }.setNegativeButton("Cerrar", null).show()
    }

    private fun showSleepTimer() {
        val mins = intArrayOf(0, 5, 10, 15, 30, 45, 60, 90)
        val labels = mins.map { if (it == 0) "Apagado" else "$it minutos" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Temporizador de sueño 🌙")
            .setMessage("Al terminar baja el volumen suave y pausa. No se guarda si cierras la app.")
            .setItems(labels) { _, i ->
                PlayerController.setSleepTimer(mins[i])
                toast(if (mins[i] == 0) "Temporizador apagado" else "Se pausará en ${mins[i]} minutos 🌙")
            }.show()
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
        AlertDialog.Builder(this).setTitle("Datos de la canción")
            .setMessage(lines.joinToString("\n")).setPositiveButton("Cerrar", null).show()
    }

    private fun askNewPlaylist() {
        val input = EditText(this).apply { hint = getString(R.string.nombre_lista) }
        AlertDialog.Builder(this).setTitle(getString(R.string.nueva_lista)).setView(input)
            .setPositiveButton(getString(R.string.crear)) { _, _ ->
                if (store.create(input.text.toString())) { toast(getString(R.string.lista_creada)); go(Tab.LISTAS) }
                else toast("Ese nombre ya existe o está vacío")
            }.setNegativeButton(getString(R.string.cancelar), null).show()
    }

    // ---------- personalización ----------
    private fun palette(): Palette = when (prefs.getString("tema", "oscuro")) {
        "claro" -> Palette(Color.parseColor("#F4F6FB"), Color.WHITE, Color.parseColor("#172033"), Color.parseColor("#5B6B82"), Color.parseColor("#1565C0"))
        "morado" -> Palette(Color.parseColor("#1B102E"), Color.parseColor("#2C1B4D"), Color.WHITE, Color.parseColor("#C9B8E8"), Color.parseColor("#BA68C8"))
        "verde" -> Palette(Color.parseColor("#0C1F18"), Color.parseColor("#173529"), Color.WHITE, Color.parseColor("#A9CBBB"), Color.parseColor("#2ECC71"))
        "naranja" -> Palette(Color.parseColor("#211408"), Color.parseColor("#38220F"), Color.WHITE, Color.parseColor("#E4C39A"), Color.parseColor("#FF9800"))
        else -> Palette(Color.parseColor("#0E1220"), Color.parseColor("#1A2138"), Color.parseColor("#F2F5FA"), Color.parseColor("#9AA7BD"), Color.parseColor("#4FC3F7"))
    }

    private fun applyTheme() {
        val p = palette()
        root.setBackgroundColor(p.bg); panelInicio.setBackgroundColor(p.surface); panelReproductor.setBackgroundColor(p.surface)
        if (::panelGrande.isInitialized) panelGrande.setBackgroundColor(p.bg)
        window.statusBarColor = p.bg; window.navigationBarColor = p.bg
        fun walk(v: View) {
            when (v) {
                is Button -> { v.backgroundTintList = ColorStateList.valueOf(p.surface); v.setTextColor(p.text) }
                is EditText -> { v.setTextColor(p.text); v.setHintTextColor(p.soft) }
                is TextView -> v.setTextColor(
                    if (v === resumen || v === nowArtist || v === nowData ||
                        (::grandeArtista.isInitialized && v === grandeArtista) ||
                        (::grandeDatos.isInitialized && v === grandeDatos)) p.soft else p.text
                )
                is SeekBar -> { v.progressTintList = ColorStateList.valueOf(p.accent); v.thumbTintList = ColorStateList.valueOf(p.accent) }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        btnPlay.backgroundTintList = ColorStateList.valueOf(p.accent)
        btnPlay.setTextColor(Color.WHITE)
        if (::btnPlayGrande.isInitialized) {
            btnPlayGrande.backgroundTintList = ColorStateList.valueOf(p.accent)
            btnPlayGrande.setTextColor(Color.WHITE)
        }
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
            b.backgroundTintList = ColorStateList.valueOf(if (active) p.accent else p.surface)
            b.setTextColor(if (active) Color.WHITE else p.text)
            b.alpha = if (active) 1f else 0.75f
        }
    }

    /** La barra de navegación Android (3 botones/gestos) no debe tapar el reproductor. */
    private fun applyWindowInsets() {
        val base = (14 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(base, base + bars.top, base, base + bars.bottom)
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
                    }
                }
            }
            false // no consumir: la lista sigue haciendo scroll y clics
        }
        listView.setOnTouchListener(listener)
        panelInicio.setOnTouchListener(listener)
    }

    private fun swipeTab(direction: Int) {
        if (direction < 0 && (openPlaylist != null || categoryValue != null || category != null)) {
            goBack(); return
        }
        val order = listOf(Tab.INICIO, Tab.CATEGORIAS, Tab.BUSCAR, Tab.AJUSTES)
        val next = (order.indexOf(tab) + direction).coerceIn(0, order.lastIndex)
        if (order[next] != tab) go(order[next])
    }

    /** Menú principal estilo reproductores clásicos: todo en un toque. */
    private fun showMainMenu() {
        val options = arrayOf("🏠 Inicio", "🎵 Música (todas)", "🗂 Categorías", "🎸 Géneros",
            "🎤 Artistas", "💿 Álbumes", "📁 Carpetas", "🔥 Más reproducidas",
            "⭐ Listas", "📻 Radio", "🎬 Videos", "➕ Nueva lista", "📥 Importar M3U",
            "🎚 Ecualizador", "▶ Ajustes de reproducción", "🌙 Temporizador de sueño", "ℹ Datos de la canción actual", "⚙ Personalización")
        AlertDialog.Builder(this).setTitle("Tu Music Flow").setItems(options) { _, which ->
            when (which) {
                0 -> go(Tab.INICIO); 1 -> go(Tab.BIBLIOTECA); 2 -> go(Tab.CATEGORIAS)
                3 -> goCategory(Category.GENEROS); 4 -> goCategory(Category.ARTISTAS)
                5 -> goCategory(Category.ALBUMES); 6 -> goCategory(Category.CARPETAS)
                7 -> goCategory(Category.MAS); 8 -> go(Tab.LISTAS); 9 -> go(Tab.RADIO)
                10 -> go(Tab.VIDEOS)
                11 -> askNewPlaylist()
                12 -> importM3u.launch(arrayOf("*/*"))
                13 -> showEqualizer()
                14 -> showPlaybackSettings()
                15 -> showSleepTimer()
                16 -> PlayerController.current?.let { showTrackData(it) } ?: toast("Elige una canción primero")
                17 -> showSettings()
            }
        }.setNegativeButton("Cerrar", null).show()
    }


    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun buildHomeCards() {
        val box = findViewById<android.widget.LinearLayout>(R.id.tarjetasInicio) ?: return
        box.removeAllViews()
        val p = palette()
        fun card(title: String, sub: String, track: Track?, onClick: () -> Unit) {
            val col = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                layoutParams = android.widget.LinearLayout.LayoutParams(dp(112), dp(148)).apply { marginEnd = dp(8) }
                setBackgroundColor(p.surface); setPadding(dp(6), dp(6), dp(6), dp(6)); isClickable = true
                setOnClickListener { onClick() }
            }
            val img = ImageView(this).apply { layoutParams = android.widget.LinearLayout.LayoutParams(dp(100), dp(92)); scaleType = ImageView.ScaleType.CENTER_CROP }
            ArtworkLoader.load(this, track, img, 288)
            col.addView(img)
            col.addView(TextView(this).apply { text = title; setTextColor(p.text); textSize = 12f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            col.addView(TextView(this).apply { text = sub; setTextColor(p.soft); textSize = 11f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            box.addView(col)
        }
        if (prefs.getBoolean("inicio_continuar", true)) {
            val cont = PlayerController.current ?: store.recents().firstOrNull()
            if (cont != null) card("▶ Continuar", cont.title, cont) {
                if (PlayerController.current?.uri == cont.uri) openFullPlayer()
                else PlayerController.playQueue(this, listOf(cont), 0)
            }
        }
        if (prefs.getBoolean("inicio_albumes", true)) {
            library.distinctBy { it.album.lowercase() }.filter { it.album.isNotBlank() }.take(6).forEach { t ->
                card(t.album, t.artist.ifBlank { "Álbum" }, t) { goCategory(Category.ALBUMES); categoryValue = t.album; refresh() }
            }
        }
        if (prefs.getBoolean("inicio_recientes", true)) {
            store.recents().take(6).forEach { t -> card(t.title, "🕘 Reciente", t) { PlayerController.playQueue(this, store.recents(), store.recents().indexOf(t).coerceAtLeast(0)) } }
        }
        if (prefs.getBoolean("inicio_mas", true)) {
            mostPlayed().take(6).forEach { t -> card(t.title, "🔥 Más reproducida", t) { PlayerController.playQueue(this, mostPlayed(), mostPlayed().indexOf(t).coerceAtLeast(0)) } }
        }
        if (box.childCount == 0) card("🎵 Tu biblioteca", "${library.size} canciones", library.firstOrNull()) { go(Tab.BIBLIOTECA) }
    }
    private fun showHomeCustomize() {
        val keys = listOf("inicio_continuar" to "▶ Continuar escuchando", "inicio_albumes" to "💿 Álbumes recientes",
            "inicio_recientes" to "🕘 Recientes", "inicio_mas" to "🔥 Más reproducidas")
        val labels = keys.map { (k, l) -> "$l: ${if (prefs.getBoolean(k, true)) "sí" else "no"}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Personalizar inicio").setItems(labels) { _, i ->
            val k = keys[i].first
            prefs.edit().putBoolean(k, !prefs.getBoolean(k, true)).apply(); refresh(); showHomeCustomize()
        }.setNegativeButton("Cerrar", null).show()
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
        filtros.removeAllViews()
        listOf("Todo", "Pistas", "Álbumes", "Artistas", "Géneros", "Radios", "Videos").forEach { f ->
            filtros.addView(Button(this).apply {
                text = f; isSingleLine = true; textSize = 12f
                layoutParams = android.widget.LinearLayout.LayoutParams(-2, dp(40)).apply { marginEnd = dp(6) }
                backgroundTintList = ColorStateList.valueOf(if (f == searchFilter) p.accent else p.surface)
                setTextColor(if (f == searchFilter) Color.WHITE else p.text)
                setOnClickListener { searchFilter = f; refresh() }
            })
        }
        val rec = findViewById<android.widget.LinearLayout>(R.id.recientesBuscar) ?: return
        rec.removeAllViews()
        recentSearches().forEach { q ->
            rec.addView(Button(this).apply {
                text = "🕘 $q"; isSingleLine = true; textSize = 12f
                layoutParams = android.widget.LinearLayout.LayoutParams(-2, dp(36)).apply { marginEnd = dp(6) }
                backgroundTintList = ColorStateList.valueOf(p.surface); setTextColor(p.soft)
                setOnClickListener { searchBox.setText(q); searchBox.setSelection(q.length); refresh() }
            })
        }
    }
    private fun searchRows(): List<Row> {
        val q = searchBox.text?.toString()?.trim().orEmpty().lowercase()
        if (q.isEmpty()) return store.recents().take(10).map { trackRow(it) }
        fun match(t: Track) = listOf(t.title, t.artist, t.album, t.genre, t.composer, t.folder, t.formatLabel)
            .any { it.lowercase().contains(q) }
        return when (searchFilter) {
            "Pistas" -> library.filter(::match).map { trackRow(it) }
            "Álbumes" -> categoryGroups(Category.ALBUMES).filter { it.first.lowercase().contains(q) }
                .map { Row("💿 ${it.first}", "${it.second.size} canciones", it.second.firstOrNull(), key = "ALBUMES:${it.first}") }
            "Artistas" -> categoryGroups(Category.ARTISTAS).filter { it.first.lowercase().contains(q) }
                .map { Row("🎤 ${it.first}", "${it.second.size} canciones", it.second.firstOrNull(), key = "ARTISTAS:${it.first}") }
            "Géneros" -> categoryGroups(Category.GENEROS).filter { it.first.lowercase().contains(q) }
                .map { Row("🎸 ${it.first}", "${it.second.size} canciones", it.second.firstOrNull(), key = "GENEROS:${it.first}") }
            "Radios" -> radio.filter(::match).map { trackRow(it) }
            "Videos" -> videos.filter(::match).map { trackRow(it) }
            else -> (library.filter(::match) + radio.filter(::match) + videos.filter(::match)).map { trackRow(it) }
        }
    }
    private fun showStorage() {
        val musicMb = library.sumOf { it.sizeBytes } / 1048576.0
        val videoMb = videos.sumOf { it.sizeBytes } / 1048576.0
        var cacheBytes = 0L
        fun walk(f: java.io.File) { if (f.isDirectory) f.listFiles()?.forEach(::walk) else cacheBytes += f.length() }
        runCatching { cacheDir.listFiles()?.forEach(::walk) }
        AlertDialog.Builder(this).setTitle("Almacenamiento")
            .setMessage("🎵 ${library.size} canciones · ${"%.1f".format(musicMb)} MB\n🎬 ${videos.size} videos · ${"%.1f".format(videoMb)} MB\n📻 ${radio.size} radios\n🧹 Caché de la app: ${"%.2f".format(cacheBytes / 1048576.0)} MB\n\nTu música vive en tu teléfono; la app no la copia.")
            .setPositiveButton("Borrar caché") { _, _ -> askClearCache() }
            .setNegativeButton("Cerrar", null).show()
    }
    private fun showBackup() {
        AlertDialog.Builder(this).setTitle("Copia de seguridad")
            .setMessage("Guarda listas, favoritos, recientes y conteos en un archivo JSON tuyo. No incluye tu música ni sale a internet.")
            .setPositiveButton("Exportar") { _, _ -> exportBackup.launch("tu-music-flow-copia.json") }
            .setNeutralButton("Importar") { _, _ -> importBackup.launch(arrayOf("application/json", "*/*")) }
            .setNegativeButton("Cerrar", null).show()
    }
    private fun showAbout() {
        AlertDialog.Builder(this).setTitle("Tu Music Flow v0.5.2")
            .setMessage("Reproductor tuyo, sin anuncios, para música local, radio M3U y video.\n\nIdeas de navegación inspiradas en reproductores clásicos; código y diseño propios, sin copiar Symfonium, Musicolet, VLC ni OfflineTune.\n\nRepo: github.com/zakponeck/tu-music-flow")
            .setPositiveButton("Cerrar", null).show()
    }

    private fun showSettings() {
        val tema = prefs.getString("tema", "oscuro")
        val portadas = prefs.getBoolean("portadas", true)
        val grande = prefs.getBoolean("letra_grande", false)
        val inicial = prefs.getString("pantalla_inicial", "INICIO")
        val options = arrayOf(
            "🎨 Tema: $tema", "🖼 Portadas en lista: ${if (portadas) "sí" else "no"}",
            "🔠 Letra grande: ${if (grande) "sí" else "no"}", "🏠 Pantalla inicial: $inicial",
            "👋 Nombre del saludo: ${prefs.getString("nombre", "Brandon")}",
            "🎚 Ecualizador: ${if (prefs.getBoolean("eq_enabled", false)) "activado" else "apagado"}",
            "🧹 Borrar caché (sin borrar listas)",
            "▶ Ajustes de reproducción (crossfade, velocidad…)"
        )
        AlertDialog.Builder(this).setTitle("Personalización").setItems(options) { _, which ->
            when (which) {
                0 -> {
                    val temas = arrayOf("oscuro", "claro", "morado", "verde", "naranja")
                    AlertDialog.Builder(this).setTitle("Tema").setItems(temas) { _, i ->
                        prefs.edit().putString("tema", temas[i]).apply(); applyTheme(); refresh()
                    }.show()
                }
                1 -> { prefs.edit().putBoolean("portadas", !portadas).apply(); refresh(); showSettings() }
                2 -> { prefs.edit().putBoolean("letra_grande", !grande).apply(); recreate() }
                3 -> {
                    val pantallas = arrayOf("INICIO", "CATEGORIAS", "BUSCAR", "AJUSTES")
                    AlertDialog.Builder(this).setTitle("Pantalla inicial").setItems(pantallas) { _, i ->
                        prefs.edit().putString("pantalla_inicial", pantallas[i]).apply(); toast("Queda para la próxima vez que abras la app")
                    }.show()
                }
                5 -> showEqualizer()
                6 -> askClearCache()
                7 -> showPlaybackSettings()
                4 -> {
                    val input = EditText(this).apply { setText(prefs.getString("nombre", "Brandon")); hint = "Tu nombre" }
                    AlertDialog.Builder(this).setTitle("Nombre del saludo").setView(input)
                        .setPositiveButton("Guardar") { _, _ ->
                            prefs.edit().putString("nombre", input.text.toString().trim()).apply(); refresh()
                        }.setNegativeButton("Cancelar", null).show()
                }
            }
        }.setNegativeButton("Cerrar", null).show()
    }

    private fun updatePlayerUi() {
        val track = PlayerController.current
        nowTitle.text = track?.title ?: getString(R.string.reproduciendo_nada)
        nowArtist.text = track?.subtitle.orEmpty()
        nowData.text = track?.let {
            listOf(it.formatLabel, if (it.durationMs > 0) formatTime(it.durationMs) else "",
                if (it.year > 0) it.year.toString() else "", "toca para abrir en grande ⌃")
                .filter { s -> s.isNotBlank() }.joinToString(" · ")
        } ?: "Toca el reproductor para abrirlo en grande ⌃"
        ArtworkLoader.load(this, track, nowArt, 288)
        btnPlay.text = if (PlayerController.isPlaying) "⏸" else "▶"
        btnShuffle.alpha = if (PlayerController.shuffle) 1f else 0.45f
        btnRepeat.alpha = if (PlayerController.repeat == PlayerController.Repeat.OFF) 0.45f else 1f
        btnRepeat.text = if (PlayerController.repeat == PlayerController.Repeat.ONE) "🔂" else "🔁"
        seek.isEnabled = track != null && !track.isRadio
        if (track?.isRadio == true) { seek.max = 100; seek.progress = 100 }
        if (::grandeTitulo.isInitialized) {
            grandeTitulo.text = track?.title ?: getString(R.string.reproduciendo_nada)
            grandeArtista.text = track?.subtitle.orEmpty()
            grandeDatos.text = track?.let {
                listOf(it.formatLabel, it.genre,
                    if (it.isVideo && it.width > 0) "${it.width}x${it.height}" else "",
                    if (it.year > 0) it.year.toString() else "",
                    if (it.durationMs > 0) formatTime(it.durationMs) else "",
                    if (it.folder.isNotBlank()) "📁 ${it.folder}" else "")
                    .filter { s -> s.isNotBlank() }.joinToString(" · ")
            }.orEmpty()
            val esVideo = track?.isVideo == true
            grandeVideo.visibility = if (esVideo) View.VISIBLE else View.GONE
            grandePortada.visibility = if (esVideo) View.GONE else View.VISIBLE
            if (esVideo) {
                if (grandeVideo.player !== PlayerController.exoPlayer) grandeVideo.player = PlayerController.exoPlayer
            } else if (grandeVideo.player != null) grandeVideo.player = null
            ArtworkLoader.load(this, track, grandePortada, 720)
            btnPlayGrande.text = btnPlay.text
            btnShuffleGrande.alpha = btnShuffle.alpha
            btnRepeatGrande.alpha = btnRepeat.alpha
            btnRepeatGrande.text = btnRepeat.text
            grandeSeek.isEnabled = seek.isEnabled
            if (track?.isRadio == true) { grandeSeek.max = 100; grandeSeek.progress = 100 }
            val esFav = track != null && store.tracks(PlaylistStore.FAVORITES).any { it.uri == track.uri }
            btnFavoritoGrande.text = if (esFav) "⭐ En Favoritos" else "⭐ Favorito"
        }
    }

    private fun formatTime(ms: Long): String {
        if (ms <= 0) return "0:00"
        val total = ms / 1000; val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private inner class RowAdapter(
        private val rows: List<Row>
    ) : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: LayoutInflater.from(this@MainActivity).inflate(R.layout.item_track, parent, false)
            val p = palette()
            view.findViewById<TextView>(R.id.itemTitulo).apply { text = rows[position].title; setTextColor(p.text) }
            view.findViewById<TextView>(R.id.itemSubtitulo).apply { text = rows[position].subtitle; setTextColor(p.soft) }
            val track = rows[position].track
            view.findViewById<TextView>(R.id.itemDato).apply {
                setTextColor(p.soft)
                val esGrupo = tab == Tab.CATEGORIAS && category?.grouped == true && categoryValue == null
                text = if (esGrupo) "›" else track?.let {
                    listOf(if (it.durationMs > 0) formatTime(it.durationMs) else "", it.formatLabel)
                        .filter { s -> s.isNotBlank() && s != "Audio" }.joinToString("\n")
                }.orEmpty()
            }
            val art = view.findViewById<ImageView>(R.id.itemPortada)
            art.visibility = if (prefs.getBoolean("portadas", true)) View.VISIBLE else View.GONE
            if (art.visibility == View.VISIBLE) ArtworkLoader.load(this@MainActivity, track, art, 144)
            return view
        }
    }
}
