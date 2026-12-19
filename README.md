# Tu Music Flow 🎵

Reproductor de música **offline y ligero para Android**, creado desde cero para Brandon (zakponeck).
Sin anuncios, sin suscripciones, sin cuenta y sin copiar código de ninguna otra app.

> Estado: **v0.1.0 — base funcional en código, con GitHub Actions para compilar el APK gratis.**
> El APK se genera en GitHub Actions (artefacto `tu-music-flow-debug`) al publicar el repo; falta probarlo en el teléfono. Ver [docs/VERIFICACION.md](docs/VERIFICACION.md).

## Qué hace hoy (v0.1.0)

- **Biblioteca local**: lee la música del teléfono con `MediaStore` (MP3, M4A, FLAC, OGG, WAV… según lo que soporte Android).
- **Reproductor**: reproducir/pausar, siguiente, anterior, barra de progreso, aleatorio y repetir.
- **Listas**: Favoritos y listas propias guardadas en el teléfono (`SharedPreferences`, sin nube).
  - Toca una canción para reproducirla.
  - Mantén presionada una canción para agregarla a Favoritos.
  - Botón **＋ Lista** para crear una lista; al abrirla puedes reproducirla completa.
- **Radio por internet**: trae incluidas **22 estaciones** (Puebla, Atlixco, Texmelucan, Polonia y CDMX) en
  `app/src/main/assets/radios-puebla.m3u`, el mismo M3U que ya usaba Brandon en Symfonium.
  - También importa cualquier archivo **.m3u / .m3u8** desde el teléfono (botón **Importar M3U**).
  - Ojo: la radio sí usa datos/Wi-Fi; la música local no.
- **Segundo plano básico**: servicio en primer plano con notificación para que Android no mate la reproducción al salir de la app.
- **Ligera de verdad**: sin Compose, sin librerías de terceros. Solo AndroidX Core/AppCompat y el `MediaPlayer` del sistema.
  Meta de tamaño: APK de pocos MB.

## Qué NO hace todavía

- No descarga música ni trae servidores de música: es para tu propia biblioteca y tus radios.
- Sin ecualizador, sin letras sincronizadas, sin Chromecast/DLNA, sin widget (ver [docs/ROADMAP.md](docs/ROADMAP.md)).
- Controles en la notificación/lockscreen completos (MediaSession) quedan para la v0.2.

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

Repo pensado para `zakponeck/tu-music-flow`, **todavía no publicado**.
Pasos y verificaciones antes de subir: [docs/GITHUB.md](docs/GITHUB.md).

## Licencia y fuentes

MIT — ver [LICENSE](LICENSE). Código escrito desde cero para este proyecto.
Se estudiaron apps abiertas como referencia de ideas (Auxio, Retro Music:
GPL-3.0, sin copiar código) y solo se usan librerías Apache-2.0 compatibles.
Detalle y fuentes citadas: [docs/FUENTES-Y-LICENCIAS.md](docs/FUENTES-Y-LICENCIAS.md).
Las estaciones de radio son enlaces públicos de cada emisora; cada quien es responsable de lo que agrega a su M3U.
