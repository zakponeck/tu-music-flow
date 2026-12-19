package com.zakponeck.tumusicflow

import android.Manifest
import android.content.Context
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
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.zakponeck.tumusicflow.data.ArtworkLoader
import com.zakponeck.tumusicflow.data.M3uParser
import com.zakponeck.tumusicflow.data.MusicRepository
import com.zakponeck.tumusicflow.data.PlaylistStore
import com.zakponeck.tumusicflow.data.Track
import com.zakponeck.tumusicflow.player.PlayerController
import java.util.Calendar
import kotlin.random.Random

class MainActivity : AppCompatActivity() {
    private enum class Tab { INICIO, BIBLIOTECA, LISTAS, RADIO }
    private data class Palette(val bg: Int, val surface: Int, val text: Int, val soft: Int, val accent: Int)

    private lateinit var store: PlaylistStore
    private val prefs by lazy { getSharedPreferences("tu_music_flow_settings", Context.MODE_PRIVATE) }
    private var tab = Tab.INICIO
    private var library: List<Track> = emptyList()
    private var radio: List<Track> = emptyList()
    private var visible: List<Track> = emptyList()
    private var openPlaylist: String? = null
    private var lastRecentUri: String? = null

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

    private val handler = Handler(Looper.getMainLooper())
    private var seeking = false
    private val ticker = object : Runnable {
        override fun run() {
            if (!seeking) {
                val dur = PlayerController.durationMs
                if (dur > 0) { seek.max = dur; seek.progress = PlayerController.positionMs }
                timeNow.text = formatTime(PlayerController.positionMs.toLong())
                timeTotal.text = if (PlayerController.current?.isRadio == true) "EN VIVO" else formatTime(dur.toLong())
            }
            handler.postDelayed(this, 500)
        }
    }

    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) loadLibrary() else { toast(getString(R.string.permiso_denegado)); refresh() }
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
            "BIBLIOTECA" -> Tab.BIBLIOTECA; "RADIO" -> Tab.RADIO; else -> Tab.INICIO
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
        radio = runCatching { MusicRepository.loadBundledRadio(this) }.getOrDefault(emptyList())

        findViewById<Button>(R.id.btnInicio).setOnClickListener { go(Tab.INICIO) }
        findViewById<Button>(R.id.btnBiblioteca).setOnClickListener { go(Tab.BIBLIOTECA) }
        findViewById<Button>(R.id.btnListas).setOnClickListener { go(Tab.LISTAS) }
        findViewById<Button>(R.id.btnRadio).setOnClickListener { go(Tab.RADIO) }
        findViewById<Button>(R.id.btnAjustes).setOnClickListener { showMainMenu() }
        findViewById<Button>(R.id.btnNuevaLista).setOnClickListener { askNewPlaylist() }
        findViewById<Button>(R.id.btnImportar).setOnClickListener { importM3u.launch(arrayOf("*/*")) }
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
        listView.setOnItemClickListener { _, _, position, _ -> onRowClicked(position) }
        listView.setOnItemLongClickListener { _, _, position, _ -> onRowLongClicked(position) }

        PlayerController.onChanged = { runOnUiThread {
            val cur = PlayerController.current
            if (cur != null && cur.uri != lastRecentUri) {
                lastRecentUri = cur.uri; store.addRecent(cur)
                if (tab == Tab.INICIO) refresh()
            }
            updatePlayerUi()
        } }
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

    private fun go(newTab: Tab) { tab = newTab; openPlaylist = null; refresh() }

    private fun requestAudioIfNeeded() {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) loadLibrary()
        else audioPermission.launch(permission)
    }
    private fun loadLibrary() {
        Thread {
            val loaded = runCatching { MusicRepository.loadLocalMusic(this) }.getOrDefault(emptyList())
            runOnUiThread { library = loaded; refresh() }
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
    private fun currentSource(): List<Track> = when {
        openPlaylist != null -> store.tracks(openPlaylist!!)
        tab == Tab.INICIO -> homeSource()
        tab == Tab.BIBLIOTECA -> library
        tab == Tab.RADIO -> radio
        else -> emptyList()
    }

    private fun refresh() {
        if (!::listView.isInitialized) return
        updateTabUi()
        panelInicio.visibility = if (tab == Tab.INICIO && openPlaylist == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.filaAcciones).visibility = if (tab == Tab.INICIO) View.GONE else View.VISIBLE
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greet = when (hour) { in 5..11 -> "Buenos días"; in 12..19 -> "Buenas tardes"; else -> "Buenas noches" }
        val name = prefs.getString("nombre", "Brandon").orEmpty().ifBlank { "Brandon" }
        saludo.text = "$greet, $name 👋"
        val flac = library.count { it.isFlac }
        resumen.text = "${library.size} canciones · $flac FLAC · ${store.tracks(PlaylistStore.FAVORITES).size} favoritos · ${radio.size} radios"
        val query = searchBox.text?.toString()?.trim().orEmpty().lowercase()
        if (tab == Tab.LISTAS && openPlaylist == null) {
            val names = store.names().filter { query.isEmpty() || it.lowercase().contains(query) }
            visible = emptyList()
            listView.adapter = RowAdapter(names.map { it to "${store.tracks(it).size} canciones · toca para abrir" }, emptyList())
            emptyView.text = getString(R.string.sin_listas)
            emptyView.visibility = if (names.isEmpty()) View.VISIBLE else View.GONE
            return
        }
        val source = currentSource()
        visible = if (query.isEmpty()) source else source.filter {
            it.title.lowercase().contains(query) || it.artist.lowercase().contains(query) ||
                it.album.lowercase().contains(query) || it.genre.lowercase().contains(query)
        }
        listView.adapter = RowAdapter(visible.map { it.title to it.subtitle }, visible)
        emptyView.text = when {
            openPlaylist != null -> "Esta lista está vacía.\nMantén presionada una canción para agregarla."
            tab == Tab.RADIO -> "Sin estaciones. Importa un archivo .m3u"
            tab == Tab.INICIO -> "Tu música aparecerá aquí cuando cargue la biblioteca."
            else -> getString(R.string.sin_canciones)
        }
        emptyView.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun onRowClicked(position: Int) {
        if (tab == Tab.LISTAS && openPlaylist == null) {
            val query = searchBox.text?.toString()?.trim().orEmpty().lowercase()
            val names = store.names().filter { query.isEmpty() || it.lowercase().contains(query) }
            val name = names.getOrNull(position) ?: return
            openPlaylist = name; toast(name); refresh(); return
        }
        if (visible.isNotEmpty() && position in visible.indices) PlayerController.playQueue(this, visible, position)
    }

    private fun onRowLongClicked(position: Int): Boolean {
        val track = visible.getOrNull(position) ?: return false
        val options = arrayOf("⭐ Agregar a Favoritos", "➕ Agregar a una lista…", "ℹ Ver datos de la canción")
        AlertDialog.Builder(this).setTitle(track.title).setItems(options) { _, which ->
            when (which) {
                0 -> toast(if (store.addFavorite(track)) getString(R.string.agregada_favoritos) else "Ya estaba en Favoritos ⭐")
                1 -> {
                    val names = store.names().toTypedArray()
                    AlertDialog.Builder(this).setTitle("Agregar a…").setItems(names) { _, i ->
                        toast(if (store.add(names[i], track)) "Agregada a ${names[i]}" else "Ya estaba en ${names[i]}")
                    }.show()
                }
                2 -> showTrackData(track)
            }
        }.show()
        return true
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
        lines += "Tipo: ${if (t.isRadio) "Radio en vivo" else "Archivo local"}"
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
        window.statusBarColor = p.bg; window.navigationBarColor = p.bg
        fun walk(v: View) {
            when (v) {
                is Button -> { v.backgroundTintList = ColorStateList.valueOf(p.surface); v.setTextColor(p.text) }
                is EditText -> { v.setTextColor(p.text); v.setHintTextColor(p.soft) }
                is TextView -> v.setTextColor(if (v === resumen || v === nowArtist || v === nowData) p.soft else p.text)
                is SeekBar -> { v.progressTintList = ColorStateList.valueOf(p.accent); v.thumbTintList = ColorStateList.valueOf(p.accent) }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        btnPlay.backgroundTintList = ColorStateList.valueOf(p.accent)
        btnPlay.setTextColor(Color.WHITE)
        updateTabUi()
    }

    /** Pestaña activa resaltada, idea de navegación tipo Musicolet sin copiar código. */
    private fun updateTabUi() {
        if (!::root.isInitialized) return
        val p = palette()
        val tabs = listOf(R.id.btnInicio to Tab.INICIO, R.id.btnBiblioteca to Tab.BIBLIOTECA,
            R.id.btnListas to Tab.LISTAS, R.id.btnRadio to Tab.RADIO)
        for ((id, t) in tabs) {
            val b = findViewById<Button>(id) ?: continue
            val active = t == tab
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

    /** Deslizar izquierda/derecha cambia de pestaña: Inicio ↔ Biblioteca ↔ Listas ↔ Radio. */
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
        if (openPlaylist != null && direction < 0) { openPlaylist = null; refresh(); return }
        val order = listOf(Tab.INICIO, Tab.BIBLIOTECA, Tab.LISTAS, Tab.RADIO)
        val next = (order.indexOf(tab) + direction).coerceIn(0, order.lastIndex)
        if (order[next] != tab) go(order[next])
    }

    /** Menú principal estilo reproductores clásicos: todo en un toque. */
    private fun showMainMenu() {
        val options = arrayOf("🏠 Inicio", "🎵 Biblioteca", "⭐ Listas", "📻 Radio",
            "➕ Nueva lista", "📥 Importar M3U", "ℹ Datos de la canción actual", "⚙ Personalización")
        AlertDialog.Builder(this).setTitle("Tu Music Flow").setItems(options) { _, which ->
            when (which) {
                0 -> go(Tab.INICIO); 1 -> go(Tab.BIBLIOTECA); 2 -> go(Tab.LISTAS); 3 -> go(Tab.RADIO)
                4 -> askNewPlaylist()
                5 -> importM3u.launch(arrayOf("*/*"))
                6 -> PlayerController.current?.let { showTrackData(it) } ?: toast("Elige una canción primero")
                7 -> showSettings()
            }
        }.setNegativeButton("Cerrar", null).show()
    }

    private fun showSettings() {
        val tema = prefs.getString("tema", "oscuro")
        val portadas = prefs.getBoolean("portadas", true)
        val grande = prefs.getBoolean("letra_grande", false)
        val inicial = prefs.getString("pantalla_inicial", "INICIO")
        val options = arrayOf(
            "🎨 Tema: $tema", "🖼 Portadas en lista: ${if (portadas) "sí" else "no"}",
            "🔠 Letra grande: ${if (grande) "sí" else "no"}", "🏠 Pantalla inicial: $inicial",
            "👋 Nombre del saludo: ${prefs.getString("nombre", "Brandon")}"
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
                    val pantallas = arrayOf("INICIO", "BIBLIOTECA", "RADIO")
                    AlertDialog.Builder(this).setTitle("Pantalla inicial").setItems(pantallas) { _, i ->
                        prefs.edit().putString("pantalla_inicial", pantallas[i]).apply(); toast("Queda para la próxima vez que abras la app")
                    }.show()
                }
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
                if (it.year > 0) it.year.toString() else "").filter { s -> s.isNotBlank() }.joinToString(" · ")
        }.orEmpty()
        ArtworkLoader.load(this, track, nowArt, 288)
        btnPlay.text = if (PlayerController.isPlaying) "⏸" else "▶"
        btnShuffle.alpha = if (PlayerController.shuffle) 1f else 0.45f
        btnRepeat.alpha = if (PlayerController.repeat == PlayerController.Repeat.OFF) 0.45f else 1f
        btnRepeat.text = if (PlayerController.repeat == PlayerController.Repeat.ONE) "🔂" else "🔁"
        seek.isEnabled = track != null && !track.isRadio
        if (track?.isRadio == true) { seek.max = 100; seek.progress = 100 }
    }

    private fun formatTime(ms: Long): String {
        if (ms <= 0) return "0:00"
        val total = ms / 1000; val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private inner class RowAdapter(
        private val rows: List<Pair<String, String>>,
        private val tracks: List<Track>
    ) : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: LayoutInflater.from(this@MainActivity).inflate(R.layout.item_track, parent, false)
            val p = palette()
            view.findViewById<TextView>(R.id.itemTitulo).apply { text = rows[position].first; setTextColor(p.text) }
            view.findViewById<TextView>(R.id.itemSubtitulo).apply { text = rows[position].second; setTextColor(p.soft) }
            val track = tracks.getOrNull(position)
            view.findViewById<TextView>(R.id.itemDato).apply {
                setTextColor(p.soft)
                text = track?.let {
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
