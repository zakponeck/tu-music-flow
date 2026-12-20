package com.zakponeck.tumusicflow.ui

/** Traducción español → inglés de menús y avisos. Lo que no está en el diccionario queda en español. */
object Idioma {
    @Volatile var en = false
    @Volatile var codigo = "es"

    private val prefijo = Regex("^([^\\p{L}\\p{N}]*)(.*)$", RegexOption.DOT_MATCHES_ALL)

    fun t(s: String): String {
        if (s.isEmpty() || codigo == "es") return s
        val mapa = when (codigo) { "pt" -> MAPA_PT; "pl" -> MAPA_PL; "fr" -> MAPA_FR; else -> MAPA }
        mapa[s]?.let { return it }
        val m = prefijo.find(s) ?: return s
        val (pre, resto) = m.destructured
        return mapa[resto]?.let { pre + it } ?: MAPA[resto]?.let { pre + it } ?: s
    }

    private val MAPA_PT: Map<String, String> = mapOf(
        "Inicio" to "Início", "Música" to "Música", "Biblioteca" to "Biblioteca", "Buscar" to "Buscar",
        "Ajustes" to "Ajustes", "Categorías" to "Categorias", "Listas" to "Listas", "Videos" to "Vídeos",
        "Nubes" to "Nuvem", "Favoritos" to "Favoritos", "Géneros" to "Gêneros", "Artistas" to "Artistas",
        "Álbumes" to "Álbuns", "Carpetas" to "Pastas", "Nueva lista" to "Nova lista",
        "Ecualizador y efectos" to "Equalizador e efeitos", "Reproducción" to "Reprodução",
        "Compartir" to "Compartilhar", "Cancelar" to "Cancelar", "Borrar" to "Excluir",
        "Agregar a Favoritos" to "Adicionar aos Favoritos", "Quitar de Favoritos" to "Remover dos Favoritos",
        "Elige una canción primero" to "Escolha uma música primeiro", "Tema" to "Tema",
        "Personalizar inicio" to "Personalizar início", "Copia de seguridad" to "Backup")
    private val MAPA_PL: Map<String, String> = mapOf(
        "Inicio" to "Start", "Música" to "Muzyka", "Biblioteca" to "Biblioteka", "Buscar" to "Szukaj",
        "Ajustes" to "Ustawienia", "Categorías" to "Kategorie", "Listas" to "Playlisty", "Videos" to "Wideo",
        "Nubes" to "Chmura", "Favoritos" to "Ulubione", "Géneros" to "Gatunki", "Artistas" to "Artyści",
        "Álbumes" to "Albumy", "Carpetas" to "Foldery", "Nueva lista" to "Nowa playlista",
        "Ecualizador y efectos" to "Korektor i efekty", "Reproducción" to "Odtwarzanie",
        "Compartir" to "Udostępnij", "Cancelar" to "Anuluj", "Borrar" to "Usuń",
        "Agregar a Favoritos" to "Dodaj do ulubionych", "Quitar de Favoritos" to "Usuń z ulubionych",
        "Elige una canción primero" to "Najpierw wybierz utwór", "Tema" to "Motyw",
        "Personalizar inicio" to "Dostosuj start", "Copia de seguridad" to "Kopia zapasowa")
    private val MAPA_FR: Map<String, String> = mapOf(
        "Inicio" to "Accueil", "Música" to "Musique", "Biblioteca" to "Bibliothèque", "Buscar" to "Rechercher",
        "Ajustes" to "Réglages", "Categorías" to "Catégories", "Listas" to "Listes", "Videos" to "Vidéos",
        "Nubes" to "Cloud", "Favoritos" to "Favoris", "Géneros" to "Genres", "Artistas" to "Artistes",
        "Álbumes" to "Albums", "Carpetas" to "Dossiers", "Nueva lista" to "Nouvelle liste",
        "Ecualizador y efectos" to "Égaliseur et effets", "Reproducción" to "Lecture",
        "Compartir" to "Partager", "Cancelar" to "Annuler", "Borrar" to "Supprimer",
        "Agregar a Favoritos" to "Ajouter aux favoris", "Quitar de Favoritos" to "Retirer des favoris",
        "Elige una canción primero" to "Choisissez d'abord une chanson", "Tema" to "Thème",
        "Personalizar inicio" to "Personnaliser l'accueil", "Copia de seguridad" to "Sauvegarde")

    private val MAPA: Map<String, String> = mapOf(
        // navegación
        "Inicio" to "Home", "Música" to "Music", "Biblioteca" to "Library", "Buscar" to "Search", "Ajustes" to "Settings",
        "Categorías" to "Categories", "Listas" to "Playlists", "Radio" to "Radio", "Videos" to "Videos", "Nubes" to "Cloud",
        "Todas tus canciones" to "All your songs", "Favoritos y tus listas" to "Favorites and your playlists",
        "Géneros" to "Genres", "Artistas" to "Artists", "Álbumes" to "Albums", "Carpetas" to "Folders",
        "Más reproducidas" to "Most played", "Recién agregadas" to "Recently added", "Cola siguiente" to "Up next",
        "Navegar" to "Browse", "Explorar" to "Explore", "Herramientas" to "Tools", "App" to "App",
        // menú principal
        "Nueva lista" to "New playlist", "Importar M3U" to "Import M3U", "Agrega estaciones de radio" to "Add radio stations",
        "Ecualizador y efectos" to "Equalizer and effects", "Reproducción" to "Playback",
        "Crossfade, velocidad, fundidos" to "Crossfade, speed, fades",
        "Letra de la canción actual" to "Current song lyrics", "Solo .lrc offline, manual" to "Offline .lrc only, manual",
        "Estadísticas de escucha" to "Listening stats", "Podcast y audiolibros" to "Podcasts and audiobooks",
        "Marcadores y velocidad" to "Bookmarks and speed", "Modo coche" to "Car mode", "Botones grandes" to "Big buttons",
        "Enviar a Chromecast" to "Cast to Chromecast", "Música, video o radio" to "Music, video or radio",
        "Personalizar reproductor" to "Customize player", "Visualizador, fondo, botones, animaciones" to "Visualizer, background, buttons, animations",
        "Duplicados" to "Duplicates", "Canciones repetidas en tu biblioteca" to "Repeated songs in your library",
        "Datos de la canción actual" to "Current song info", "Listas inteligentes" to "Smart playlists",
        "Más escuchadas, nunca escuchadas, largas, cortas…" to "Most played, never played, long, short…",
        "Google Drive y nube" to "Google Drive and cloud",
        // reproducción
        "Transición" to "Transition", "Sonido" to "Sound", "Sesión" to "Session",
        "Transiciones, sonido y sesión" to "Transitions, sound and session",
        "Crossfade entre canciones" to "Crossfade between songs", "Fundido al pausar y reproducir" to "Fade on pause and play",
        "Velocidad" to "Speed", "Tono (pitch)" to "Pitch", "Se ajusta en Ecualizador y efectos" to "Set in Equalizer and effects",
        "ReplayGain / normalizar volumen" to "ReplayGain / normalize volume",
        "Usa la etiqueta ReplayGain de cada pista, con límite por pico" to "Uses each track's ReplayGain tag, with peak limit",
        "Omitir silencios" to "Skip silence", "Salta los silencios largos dentro de las canciones" to "Skips long silences inside songs",
        "Cola inteligente" to "Smart queue", "Al terminar la lista sigue con canciones parecidas" to "When the list ends, continues with similar songs",
        "Temporizador de sueño" to "Sleep timer", "Abrir reproductor grande al reproducir" to "Open full player when playing",
        "Inmersivo sin teclas de navegación" to "Immersive, no navigation keys", "Desliza desde el borde para verlas" to "Swipe from the edge to show them",
        "Notificación del reproductor" to "Player notification", "Duración" to "Duration",
        "Bajar volumen al final" to "Fade volume at the end", "Fundido suave antes de pausar" to "Gentle fade before pausing",
        "Extender 10 minutos" to "Extend 10 minutes",
        // cola y canción
        "Reproducir desde aquí" to "Play from here", "Subir en la cola" to "Move up in queue", "Bajar en la cola" to "Move down in queue",
        "Poner como siguiente" to "Play next", "Quitar de la cola" to "Remove from queue", "Reproducir siguiente" to "Play next",
        "Agregar al final de la cola" to "Add to end of queue", "Agregar a una lista…" to "Add to a playlist…",
        "Agregar a Favoritos" to "Add to Favorites", "Quitar de Favoritos" to "Remove from Favorites",
        "Quitar de esta lista" to "Remove from this playlist", "Compartir" to "Share", "Copiar nombre" to "Copy name",
        "Buscar en la web" to "Search the web", "Editar etiquetas…" to "Edit tags…", "Título, artista, álbum, año y género" to "Title, artist, album, year and genre",
        "Cambiar carátula…" to "Change cover…", "Imagen de tu teléfono" to "Image from your phone", "Renombrar archivo…" to "Rename file…",
        "Mover a carpeta…" to "Move to folder…", "Borrar archivo…" to "Delete file…", "Android te pedirá confirmar" to "Android will ask you to confirm",
        "Visor de etiquetas" to "Tag viewer", "Parecidas de tu biblioteca" to "Similar in your library",
        "Radio local de esta canción" to "Local radio from this song", "Descripción de la lista…" to "Playlist description…",
        "Renombrar lista…" to "Rename playlist…", "Borrar lista…" to "Delete playlist…", "Las canciones no se borran" to "Songs are not deleted",
        "Nueva lista…" to "New playlist…", "Mezcla diaria" to "Daily mix", "50 canciones, cambia cada día" to "50 songs, changes daily",
        "Descubrir" to "Discover", "Las que menos has reproducido" to "The ones you played least",
        "Álbum al azar" to "Random album", "Un álbum completo en orden" to "A full album in order",
        "Mezclas automáticas" to "Automatic mixes", "Biblioteca rápida" to "Quick library", "Saltar a letra A–Z" to "Jump to letter A–Z",
        // ajustes
        "Buscar ajustes" to "Search settings", "Vista previa de apariencia" to "Appearance preview",
        "Personalización" to "Customization", "Tema, inicio, caché" to "Theme, home, cache", "Tema" to "Theme",
        "Paleta personalizada" to "Custom palette", "Packs de iconos" to "Icon packs", "Iconos y textos" to "Icons and text",
        "Estilo de letras" to "Lyrics style", "Portadas en la lista" to "Covers in list", "Estilo de menú" to "Menu style",
        "Organización de biblioteca" to "Library layout", "Orden de canciones" to "Song order", "Letra grande" to "Large text",
        "La pantalla se reinicia para aplicarla" to "The screen restarts to apply it", "Pantalla inicial" to "Start screen",
        "Nombre del saludo" to "Greeting name", "Ecualizador por género" to "Genre equalizer", "Refrescar biblioteca" to "Refresh library",
        "Borrar caché" to "Clear cache", "Tus listas, favoritos y ajustes no se borran" to "Your playlists, favorites and settings stay",
        "Apariencia" to "Appearance", "Mantenimiento" to "Maintenance", "Copia de seguridad" to "Backup",
        "Exportar copia JSON" to "Export JSON backup", "Importar copia JSON" to "Import JSON backup",
        "Exportar listas en M3U" to "Export playlists as M3U", "Copia automática al salir" to "Auto backup on exit",
        "Perfil de audífonos" to "Headphone profile", "Ninguno" to "None", "Color de acento" to "Accent color",
        "Estilo del visualizador" to "Visualizer style", "Fondo del reproductor" to "Player background",
        "Forma de botones" to "Button shape", "Tamaño de portada" to "Cover size", "Gestos en la portada" to "Cover gestures",
        "Personalizar inicio" to "Customize home", "Elige qué secciones se ven" to "Choose which sections show",
        "Idioma / Language" to "Idioma / Language",
        "Tema, inicio y mantenimiento" to "Theme, home and maintenance",
        // visuales de video/podcast
        "Pista de audio" to "Audio track", "Subtítulos" to "Subtitles", "Cargar subtítulos .srt / .vtt" to "Load .srt / .vtt subtitles",
        "Marcadores" to "Bookmarks", "Guardar marcador aquí" to "Save bookmark here", "Sin marcadores todavía" to "No bookmarks yet",
        "Borrar marcadores" to "Delete bookmarks",
        // avisos
        "Elige una canción primero" to "Pick a song first", "Tu biblioteca todavía está cargando" to "Your library is still loading",
        "Archivo borrado 🗑" to "File deleted 🗑", "Favorito actualizado ⭐" to "Favorite updated ⭐",
        "Todavía no tienes favoritos" to "You have no favorites yet", "Aleatorio activado" to "Shuffle on", "Aleatorio apagado" to "Shuffle off",
        "No se pudo abrir el selector de carpetas" to "Could not open the folder picker",
        "Todavía no hay canciones para esta lista" to "No songs for this list yet",
        "Sin canciones por ahora" to "No songs for now", "Cancelar" to "Cancel", "Borrar" to "Delete", "Salir" to "Exit",
        "Se aplicó" to "Applied"
    )
}
