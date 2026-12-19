# Tu Music Flow 🎵

Reproductor de música **offline y ligero para Android**, creado desde cero para Brandon (zakponeck).
Sin anuncios, sin suscripciones, sin cuenta y sin copiar código de ninguna otra app.

> Estado: **v0.3.0 — categorías completas, reproductor grande y menús más intuitivos.**
> El APK se genera en GitHub Actions (artefacto `tu-music-flow-debug`) al publicar el repo; falta probarlo en el teléfono. Ver [docs/VERIFICACION.md](docs/VERIFICACION.md).

## Qué hace hoy (v0.3.0)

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
- Sin ecualizador, sin letras sincronizadas, sin Chromecast/DLNA, sin widget (ver [docs/ROADMAP.md](docs/ROADMAP.md)).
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
