package com.zakponeck.tumusicflow

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.zakponeck.tumusicflow.data.M3uParser
import com.zakponeck.tumusicflow.data.MusicRepository
import com.zakponeck.tumusicflow.data.PlaylistStore
import com.zakponeck.tumusicflow.data.Track
import com.zakponeck.tumusicflow.player.PlayerController

/**
 * Pantalla principal: Biblioteca / Listas / Radio + reproductor.
 * UI simple con Views (sin Compose) para que la app pese poco.
 */
class MainActivity : AppCompatActivity() {

    private enum class Tab { BIBLIOTECA, LISTAS, RADIO }

    private lateinit var store: PlaylistStore
    private var tab = Tab.BIBLIOTECA
    private var library: List<Track> = emptyList()
    private var radio: List<Track> = emptyList()
    private var visible: List<Track> = emptyList()
    private var openPlaylist: String? = null // si no es null, estamos dentro de una lista

    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private lateinit var searchBox: EditText
    private lateinit var nowTitle: TextView
    private lateinit var nowArtist: TextView
    private lateinit var seek: SeekBar
    private lateinit var btnPlay: Button
    private lateinit var btnShuffle: Button
    private lateinit var btnRepeat: Button

    private val handler = Handler(Looper.getMainLooper())
    private var seeking = false
    private val ticker = object : Runnable {
        override fun run() {
            if (!seeking) {
                val dur = PlayerController.durationMs
                if (dur > 0) {
                    seek.max = dur
                    seek.progress = PlayerController.positionMs
                }
            }
            handler.postDelayed(this, 500)
        }
    }

    private val audioPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) loadLibrary() else {
            toast(getString(R.string.permiso_denegado))
            refresh()
        }
    }

    private val importM3u = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()?.let { text ->
            val parsed = M3uParser.parse(text)
            if (parsed.isNotEmpty()) {
                radio = parsed
                tab = Tab.RADIO
                openPlaylist = null
                refresh()
                toast("Radio importada: ${parsed.size} estaciones 📻")
            } else toast("Ese archivo no traía estaciones válidas")
        } ?: toast("No se pudo leer el archivo")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = PlaylistStore(this)

        listView = findViewById(R.id.lista)
        emptyView = findViewById(R.id.vacio)
        searchBox = findViewById(R.id.buscar)
        nowTitle = findViewById(R.id.ahoraTitulo)
        nowArtist = findViewById(R.id.ahoraArtista)
        seek = findViewById(R.id.progreso)
        btnPlay = findViewById(R.id.btnPlay)
        btnShuffle = findViewById(R.id.btnAleatorio)
        btnRepeat = findViewById(R.id.btnRepetir)

        radio = runCatching { MusicRepository.loadBundledRadio(this) }.getOrDefault(emptyList())

        findViewById<Button>(R.id.btnBiblioteca).setOnClickListener {
            tab = Tab.BIBLIOTECA; openPlaylist = null; refresh()
        }
        findViewById<Button>(R.id.btnListas).setOnClickListener {
            tab = Tab.LISTAS; openPlaylist = null; refresh()
        }
        findViewById<Button>(R.id.btnRadio).setOnClickListener {
            tab = Tab.RADIO; openPlaylist = null; refresh()
        }
        findViewById<Button>(R.id.btnNuevaLista).setOnClickListener { askNewPlaylist() }
        findViewById<Button>(R.id.btnImportar).setOnClickListener {
            importM3u.launch(arrayOf("*/*"))
        }

        btnPlay.setOnClickListener {
            if (PlayerController.current == null && visible.isNotEmpty()) {
                PlayerController.playQueue(this, visible, 0)
            } else PlayerController.toggle()
        }
        findViewById<Button>(R.id.btnSiguiente).setOnClickListener { PlayerController.next() }
        findViewById<Button>(R.id.btnAnterior).setOnClickListener { PlayerController.previous() }
        btnShuffle.setOnClickListener {
            PlayerController.shuffle = !PlayerController.shuffle
            updatePlayerUi()
            toast(if (PlayerController.shuffle) "Aleatorio activado 🔀" else "Aleatorio apagado")
        }
        btnRepeat.setOnClickListener {
            val mode = PlayerController.cycleRepeat()
            updatePlayerUi()
            toast(
                when (mode) {
                    PlayerController.Repeat.OFF -> "Repetir apagado"
                    PlayerController.Repeat.ALL -> "Repetir todo 🔁"
                    PlayerController.Repeat.ONE -> "Repetir esta canción 🔂"
                }
            )
        }

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                seeking = false
                PlayerController.seekTo(seek.progress)
            }
        })

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { refresh() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        listView.setOnItemClickListener { _, _, position, _ -> onRowClicked(position) }
        listView.setOnItemLongClickListener { _, _, position, _ -> onRowLongClicked(position) }

        PlayerController.onChanged = { runOnUiThread { updatePlayerUi() } }
        PlayerController.onError = {
            runOnUiThread { toast(getString(R.string.error_reproducir)) }
        }

        requestAudioIfNeeded()
        refresh()
        updatePlayerUi()
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
        updatePlayerUi()
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    // ---------- datos / pestañas ----------

    private fun requestAudioIfNeeded() {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            loadLibrary()
        } else {
            audioPermission.launch(permission)
        }
    }

    private fun loadLibrary() {
        Thread {
            val loaded = runCatching { MusicRepository.loadLocalMusic(this) }
                .getOrDefault(emptyList())
            runOnUiThread {
                library = loaded
                refresh()
            }
        }.start()
    }

    private fun currentSource(): List<Track> = when {
        openPlaylist != null -> store.tracks(openPlaylist!!)
        tab == Tab.BIBLIOTECA -> library
        tab == Tab.RADIO -> radio
        else -> emptyList()
    }

    private fun refresh() {
        val query = searchBox.text?.toString()?.trim().orEmpty().lowercase()
        val showingPlaylistNames = tab == Tab.LISTAS && openPlaylist == null

        if (showingPlaylistNames) {
            val names = store.names().filter { query.isEmpty() || it.lowercase().contains(query) }
            visible = emptyList()
            listView.adapter = RowAdapter(names.map { name ->
                val count = store.tracks(name).size
                name to "$count canciones · toca para abrir"
            })
            emptyView.text = getString(R.string.sin_listas)
            emptyView.visibility = if (names.isEmpty()) View.VISIBLE else View.GONE
            return
        }

        val source = currentSource()
        visible = if (query.isEmpty()) source else source.filter {
            it.title.lowercase().contains(query) ||
                it.artist.lowercase().contains(query) ||
                it.album.lowercase().contains(query)
        }
        listView.adapter = RowAdapter(visible.map { it.title to it.subtitle })
        emptyView.text = when {
            openPlaylist != null -> "Esta lista está vacía.\nMantén presionada una canción en Biblioteca para agregarla a Favoritos."
            tab == Tab.RADIO -> "Sin estaciones. Importa un archivo .m3u"
            else -> getString(R.string.sin_canciones)
        }
        emptyView.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun onRowClicked(position: Int) {
        if (tab == Tab.LISTAS && openPlaylist == null) {
            val names = store.names()
            val name = names.getOrNull(position) ?: return
            openPlaylist = name
            toast(name)
            refresh()
            return
        }
        if (visible.isNotEmpty()) PlayerController.playQueue(this, visible, position)
    }

    private fun onRowLongClicked(position: Int): Boolean {
        val track = visible.getOrNull(position) ?: return false
        val added = store.addFavorite(track)
        toast(if (added) getString(R.string.agregada_favoritos) else "Ya estaba en Favoritos ⭐")
        return true
    }

    private fun askNewPlaylist() {
        val input = EditText(this).apply { hint = getString(R.string.nombre_lista) }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.nueva_lista))
            .setView(input)
            .setPositiveButton(getString(R.string.crear)) { _, _ ->
                if (store.create(input.text.toString())) {
                    toast(getString(R.string.lista_creada))
                    tab = Tab.LISTAS; openPlaylist = null; refresh()
                } else toast("Ese nombre ya existe o está vacío")
            }
            .setNegativeButton(getString(R.string.cancelar), null)
            .show()
    }

    // ---------- reproductor UI ----------

    private fun updatePlayerUi() {
        val track = PlayerController.current
        nowTitle.text = track?.title ?: getString(R.string.reproduciendo_nada)
        nowArtist.text = track?.subtitle.orEmpty()
        btnPlay.text = if (PlayerController.isPlaying) "⏸" else "▶"
        btnShuffle.alpha = if (PlayerController.shuffle) 1f else 0.45f
        btnRepeat.alpha = if (PlayerController.repeat == PlayerController.Repeat.OFF) 0.45f else 1f
        btnRepeat.text = if (PlayerController.repeat == PlayerController.Repeat.ONE) "🔂" else "🔁"
        seek.isEnabled = track != null && !track.isRadio
        if (track?.isRadio == true) {
            seek.max = 100
            seek.progress = 100
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private inner class RowAdapter(private val rows: List<Pair<String, String>>) : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: LayoutInflater.from(this@MainActivity)
                .inflate(R.layout.item_track, parent, false)
            view.findViewById<TextView>(R.id.itemTitulo).text = rows[position].first
            view.findViewById<TextView>(R.id.itemSubtitulo).text = rows[position].second
            return view
        }
    }
}
