# Tu Music Flow 🎵

Reproductor de música **offline y ligero para Android**, creado desde cero para Brandon (zakponeck).
Sin anuncios, sin suscripciones, sin cuenta y sin copiar código de ninguna otra app.

> Estado: **v0.5.1 — categorías, video, ecualizador, crossfade/gapless y ajustes de reproducción.**
> El APK se genera en GitHub Actions (artefacto `tu-music-flow-debug`) al publicar el repo; falta probarlo en el teléfono. Ver [docs/VERIFICACION.md](docs/VERIFICACION.md).

## Qué hace hoy (v0.5.1)

- **Ajustes de reproducción** (menú ☰ / Personalización, ideas tipo Symfonium sin copiar código): crossfade configurable 0/2/3/5/8/10/12 s con segundo reproductor (solo audio local), gapless de ExoPlayer con crossfade apagado (mejor mismo códec/muestreo; MP3 puede traer hueco del propio archivo), fundido al pausar/reproducir, velocidad 0.5x–2x, temporizador de sueño con fundido final (no persiste si cierras la app) y normalización aproximada +3 dB con LoudnessEnhancer del sistema (no es ReplayGain por pista y puede saturar pistas ya altas).
- **Video**: pestaña 🎬 Videos con tu biblioteca de videos, miniatura, carpeta, duración, formato y resolución; toca un video y se abre en el reproductor grande con controles y botón ⛶ Pantalla completa (horizontal + barras ocultas). Contenedores que Media3/ExoPlayer sabe abrir: MP4, MKV, WebM, MOV, MPEG-TS y streams HLS; códecs según tu teléfono (H.264/H.265/VP9/AV1 y AAC/MP3/Opus/FLAC según hardware). **No es VLC**: no se copió VLC/libVLC (licencia distinta) y los decodificadores por software de Media3 (FFmpeg/AV1/VP9/FLAC/Opus) no se publican en Maven oficial, así que AVI/WMV/RM y códecs raros pueden no reproducir; el aviso dirá que es el archivo, no tu conexión.
- **Ecualizador**: 🎚 en reproductor grande, menú y Personalización; presets y bandas manuales del ecualizador del sistema Android, guardado en el teléfono. Bandas/presets dependen del fabricante y puede limitarse con Bluetooth.
- **Caché**: Personalización → 🧹 Borrar caché borra portadas en memoria y temporales, **sin borrar listas, favoritos ni ajustes**.
- **Animaciones**: transiciones ligeras al cambiar pestaña/categoría y al abrir/cerrar el reproductor grande.
- **Categorías**: 🗂 pestaña propia con Todas, Géneros, Artistas, Álbumes, Carpetas, Años, Formatos, Favoritos, Recientes y Más reproducidas (conteo local), con ruta visible (Categorías › Géneros › Rock) y botón ← Atrás por niveles.
- **Reproductor grande**: toca el mini reproductor y se abre en pantalla completa con portada grande, controles, progreso, favorito, agregar a lista y datos; ⌄ Cerrar o Atrás vuelve.
- **Navegación**: pestañas Inicio/Música/Categorías/Listas/Radio con pestaña activa resaltada, **deslizar izquierda/derecha** para cambiar y menú ☰ (ideas de navegación tipo Musicolet, sin copiar código). La barra de navegación Android ya no tapa el reproductor (insets/padding inferior).
- **Pantalla de inicio**: saludo, resumen, aleatorio, favoritos, radio y recientes.
- **Personalización**: temas oscuro/claro/morado/verde/naranja, portadas en lista sí/no, letra grande, pantalla inicial y nombre del saludo.
- **Portadas y datos**: foto de la canción en lista, reproductor y notificación; ficha con artista, álbum, año, pista, género, formato, duración, tamaño y bitrate aprox. (mantén presionada una canción → Ver datos, o botón ℹ Datos).
- **Biblioteca local**: lee la música del teléfono con `MediaStore` (MP3, M4A, FLAC, OGG, WAV… según lo que soporte Android). **FLAC sí**: se incluye aunque no esté marcado como música y se reproduce con Media3 ExoPlayer; si un FLAC concreto falla, el aviso dice que es el archivo local, no tu conexión.
- **Errores claros**: local y radio tienen mensajes distintos; un error viejo de radio ya no aparece sobre canciones locales.
- **Reproductor**: reproducir/pausar, siguiente, anterior, barra de progreso, aleatorio y repetir.
- **Listas**: Favoritos y listas propias guardadas en el teléfono (`SharedPreferences`, sin nube).
  - Toca una canción para reproducirla.
  - Mantén presionada una canción para agregarla a Favoritos.
  - Botón **＋ Lista** para crear una lista; al abrirla puedes reproducirla completa.
- **Radio por internet**: trae incluidas **22 estaciones** (Puebla, Atlixco, Texmelucan, Polonia y CDMX) en
  `app/src/main/assets/radios-puebla.m3u`, el mismo M3U que ya usaba Brandon en Symfonium.
  - También importa cualquier archivo **.m3u / .m3u8** desde el teléfono (botón **Importar M3U**).
  - Ojo: la radio sí usa datos/Wi-Fi; la música local no.
- **Notificación con controles**: portada, anterior, play/pausa y siguiente sin abrir la app.
- **Ligera**: sin Compose. AndroidX Core/AppCompat + Media3 ExoPlayer (Apache-2.0).
  Meta de tamaño: APK de pocos MB.

## Qué NO hace todavía

- No descarga música ni trae servidores de música: es para tu propia biblioteca y tus radios.
- Sin letras sincronizadas, sin Chromecast/DLNA, sin widget (ver [docs/ROADMAP.md](docs/ROADMAP.md)). Video sin subtítulos externos ni PiP todavía.
- Controles en la notificación/lockscreen completos (MediaSession) quedan para una versión siguiente.

## Requisitos

- Android 8.0 (API 26) o más nuevo. Probado en diseño para realme C75 (Android 14/15).
- Permiso de audio: en Android 13+ pide `READ_MEDIA_AUDIO`; en versiones viejas, almacenamiento.

## Compilar

Necesitas Android Studio o JDK 17 + Android SDK (API 35):

```bash
cd tu-music-flow
./gradlew assembleDebug
# APK en app/build/outputs/apk/debug/app-debug.apk
```

Sin computadora: al estar el repo en GitHub, **Actions → Compilar APK debug**
genera el APK gratis y lo deja como artefacto descargable desde el teléfono.

En Android Studio: **Open** → carpeta `tu-music-flow` → Run ▶ en el teléfono.

## Estructura

```
tu-music-flow/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── assets/radios-puebla.m3u        # 22 estaciones incluidas
│   ├── java/com/zakponeck/tumusicflow/
│   │   ├── MainActivity.kt             # pantalla principal (Biblioteca/Listas/Radio)
│   │   ├── data/
│   │   │   ├── Track.kt                # modelo canción/estación
│   │   │   ├── MusicRepository.kt      # lectura MediaStore
│   │   │   ├── M3uParser.kt            # parser M3U/M3U8 propio
│   │   │   └── PlaylistStore.kt        # listas y favoritos locales
│   │   └── player/
│   │       ├── PlayerController.kt     # cola, aleatorio, repetir, MediaPlayer
│   │       └── PlaybackService.kt      # servicio + notificación
│   └── res/                            # layouts, textos es-MX, ícono
├── docs/                               # roadmap, verificación, GitHub
├── build.gradle.kts / settings.gradle.kts / gradle.properties
└── LICENSE                             # MIT (código propio)
```

## Privacidad

- No recolecta datos, no tiene analítica, no pide cuenta.
- Solo se conecta a internet cuando reproduces una estación de radio que tú elegiste.
- Las listas viven solo en tu teléfono.

## GitHub

Repo público: https://github.com/zakponeck/tu-music-flow
Pasos y verificaciones antes de subir: [docs/GITHUB.md](docs/GITHUB.md).

## Licencia y fuentes

MIT — ver [LICENSE](LICENSE). Código escrito desde cero para este proyecto.
Se estudiaron apps abiertas como referencia de ideas (Auxio, Retro Music:
GPL-3.0, sin copiar código) y solo se usan librerías Apache-2.0 compatibles.
Detalle y fuentes citadas: [docs/FUENTES-Y-LICENCIAS.md](docs/FUENTES-Y-LICENCIAS.md).
Las estaciones de radio son enlaces públicos de cada emisora; cada quien es responsable de lo que agrega a su M3U.


## v0.5.2

- Corrección urgente: la lista ya no queda tapada por el mini reproductor; pestañas de texto partido eliminadas.
- Barra inferior de 4: Inicio, Biblioteca, Buscar y Ajustes (ideas de navegación, diseño y código propios; sin copiar Symfonium).
- Inicio con tarjetas Continuar, álbumes, recientes y más reproducidas, personalizable.
- Biblioteca en cuadrícula: Álbumes, Artistas, Géneros, Pistas, Listas, Archivos, Radios, Compositores, Años, Videos, Formatos y Favoritos.
- Buscar con filtros Todo/Pistas/Álbumes/Artistas/Géneros/Radios/Videos y búsquedas recientes.
- Ajustes por secciones: Interfaz, Reproducción, Caché, Almacenamiento, Copia de seguridad (exportar/importar JSON local) y Acerca de.
- Mini reproductor compacto encima de la navegación inferior; actualización encima conservando listas y ajustes.

## v0.6.0 — pulido serio y firma consistente

- **Firma consistente (importante):** hasta v0.5.2 cada compilación de GitHub Actions usaba una llave debug efímera distinta, por eso Android rechazaba actualizar encima aunque el paquete y versionCode fueran correctos. Desde v0.6.0 el APK se firma siempre con la llave propia de Tu Music Flow guardada como secreto de Actions (`TMF_KEYSTORE_*`, nunca en el repo). **Esta vez sí hay que desinstalar una vez** la versión anterior (firma distinta) e instalar v0.6.0; antes exporta tu copia en Ajustes → Copia de seguridad para conservar listas/favoritos y restáurala después. De v0.6.0 en adelante las actualizaciones sí van encima.
- **Reproductor grande automático:** al tocar una canción (o aleatorio/favoritos/recientes) se abre en grande con animación suave; el mini reproductor compacto solo queda al salir con ⌄ o Atrás. Se puede apagar en Ajustes de reproducción.
- **Ecualizador propio:** panel dentro del reproductor grande (ya no un diálogo del sistema que ocultaba opciones), presets propios Plano/Graves+/Rock/Pop/Vocal/Electrónica/Jazz/Clásica/Metal/Suave, bandas manuales audibles al mover, graves extra (BassBoost) y espacial (Virtualizer), todo guardado. Las bandas reales dependen del teléfono.
- **Visualizador de barras propio** en el reproductor grande (permiso de micrófono solo para capturar la salida de la app; sin permiso queda en reposo).
- **Diseño suave:** paneles y botones redondeados, mini reproductor compacto con play circular, botones sin partir texto (Favorito/A lista/Pantalla/Ecualiz.), animaciones al abrir/cerrar y al cambiar portada. Ideas de JetAudio/Poweramp/Symfonium, diseño y código originales.
