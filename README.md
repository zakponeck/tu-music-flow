# Tu Music Flow 🎵

![Logo de Tu Music Flow](assets/logo.png)

Reproductor de música **offline y ligero para Android**, creado desde cero.

👑 **Creador: Brandon Alberto Mendoza Morales (zakponeck)** · ✉ vargvikernes05@gmail.com
Sin anuncios, sin suscripciones, sin cuenta y sin copiar código de ninguna otra app.

> Estado: **v1.44.7** — pulido: karaoke .lrc local en estribillos repetidos resalta palabras con el tiempo de cada vuelta, sellos inválidos [00:99] ya no se muestran como letra y valores extremos/invertidos de tema/EQ importado no cierran la app. Sin Spotify ni FFmpeg; letras offline/manuales (LRCLIB solo opt-in manual); IPTV solo listas del usuario; 23 radios. Base **v1.44.6** — pulido: la compuerta de menús se limpia si la pantalla se destruye a mitad de un cierre (antes ningún menú volvía a abrir), Buscar ajustes y letra sincronizada abren por la compuerta con diseño propio (botones 48 dp), y topes de memoria durante la lectura en respaldo ZIP (30 MB por entrada, sin bomba ZIP), listas importadas (5 MB, sin recorte silencioso) y .lrc local (512 KB). Sin Spotify; letras offline/manuales (LRCLIB solo opt-in manual); IPTV solo listas del usuario; 23 radios. Base **v1.44.5** — arreglo de menús: la siguiente hoja/diálogo ya no intenta abrir mientras la actual se cierra (acción encadenada al fin del cierre en todas las hojas, cuadrícula y diálogos, con guardia anti doble toque) y swipe en la zona segura del mini reproductor (izquierda siguiente, derecha anterior, arriba reproductor grande). Sin cambio de licencia ni motor nuevo. Base **v1.44.4** — arreglo: episodios podcast RSS buscables (barra, capítulos y posición guardada; antes radio en vivo sin adelantar), copia/sync sin credenciales ni tokens en URLs y sin canales IPTV, última cola IPTV restaurada completa, temporizador del reproductor apagado en pausa sin sueño (batería) y lecturas de nube/capítulos/Sender/tema con tope real de memoria. Base **v1.44.3** — pulido: copia automática en segundo plano al salir (sin tirón/ANR con listas grandes) y portadas anchas/altas sin decodificar aplastadas. Sin Spotify; letras offline/manuales; IPTV solo listas del usuario; 23 radios. Base **v1.44.2** — pulido: alarma musical con selector de hora/minuto exacto en hojas propias (sin reloj del sistema), teclado de Buscar ya no tapa lista ni mini reproductor (insets IME), botones de diálogos propios de 48 dp, EPG diferido al arrancar si no abres en IPTV y menos trabajo repetido en menús/scroll. Sin Spotify; letras offline/manuales (LRCLIB opcional apagado por defecto, solo manual); IPTV solo listas del usuario; 23 radios. Base **v1.44.1** — pulido sobre v1.44.0: visualizador degradado ya no pierde el color de acento, sin doble redibujo con FFT real, animación de portada a ~30 fps, EQ 10 bandas con degradado cacheado y descripción accesible, interruptores de hojas con zona tocable de 48 dp. Sin Spotify; letras offline/manuales (LRCLIB opcional apagado por defecto, solo manual); IPTV solo listas del usuario; 23 radios. Base **v1.44.0** — Paquete v1.44 (☰ Menú → Herramientas): reconocer canción AudD grabando 12 s (token propio opcional cifrado, prueba limitada, sin Spotify), letras comunidad LRCLIB opcionales apagadas por defecto y solo manuales guardadas offline (offline/manual sigue siendo la base), panel cloud directo, DJ/mezcla por voz, mezcla inteligente, estadísticas avanzadas, visualizadores degradado/anillos/neón y Android Auto con listas/mezclas/décadas/acciones. IPTV solo listas del usuario; 23 radios. Base v1.43.0 — compatibilidad/optimización: APK universal sin código nativo (ARM/x86, teléfono/tablet/TV/foldable, sin filtro por micrófono ni orientación), idioma por app Android 13+, caché de portadas que se suelta con presión de memoria y créditos 👑 zakponeck · vargvikernes05@gmail.com visibles al pie de Ajustes. Base v1.42.0 — Paquete Nuevo (☰ Menú → Herramientas → 🆕 Paquete Nuevo v1.42): plan de transiciones DJ con crossfade sugerido, EQ Bluetooth automático/olvidar perfiles, ajuste fino karaoke traducción, capítulos anterior/siguiente/compartir, inventario SMB offline, historial Sender, gestión grabaciones radio, plan salud CSV, verificar respaldo ZIP y coche noche. Sin Spotify; letras offline/manuales; IPTV solo listas del usuario; 23 radios. Base v1.41.3 — pulido: últimos chips/botones de 40–44 dp a 48 dp, sliders EQ y diálogos con zona tocable de 48 dp, tarjetas de inicio más altas con título/subtítulo de 2 líneas, hojas que recalculan alto al girar, portada/video según ancho real sin cutout y menos redibujos en biblioteca/portadas. Base v1.41.2 — IPTV/video en pantalla completa real sin bordes del reproductor: overlay a toda la pantalla, barras del sistema ocultas, controles auto-ocultos, Ajustar/Recortar/Estirar, horizontal, PiP y Back para salir sin cerrar el canal. Base v1.41.1 — pulido sobre v1.41.0: insets completos con cutout y navegación lateral, rotación sin perder reproductor/lista, Back moderno, estados accesibles dinámicos, ticker/crossfade adaptativos para batería, hojas con insets y notificación con portada personalizada. Base v1.41.0 — huecos reales del Paquete Total: DJ armónico BPM/tono Camelot/energía con vista previa y guardar lista, EQ Bluetooth/salida automático al conectar, karaoke con traducción manual sincronizada, SMB offline por lote, capítulos Podcasting 2.0 RSS, recibir listas Sender/QR, grabar radio 30 min, salud con puntaje, respaldo al abrir conservando 5 y voz/favoritos en modo coche. Sin Spotify; letras offline/manuales; IPTV solo listas del usuario y 23 radios conservadas. Base v1.40.0 Paquete Total y v1.38.8 — pulido: zonas tocables de 48 dp+ en reproductor
> grande e inicio, mensaje claro cuando una búsqueda no encuentra nada
> (☰ Menú → ✨ Novedades → Pulido v1.38.8), menús/hojas con respuesta
> táctil y asa de cierre fácil de tocar, títulos IPTV/radio con atributos
> entre comillas simples sin cortarse y letra plana offline que conserva
> [Coro]/[Verso]. Base v1.38.7 — corrección IPTV: tocar el nombre de tu lista en
> Mis listas la abre de inmediato con aviso «Abriendo…/cargando», sin
> quedarse en blanco ni parecer que no pasa nada; abrir una lista apaga
> «solo favoritos» y limpia la búsqueda que la ocultaba, y entrar a la
> pestaña IPTV dispara la carga si faltaba. Base v1.38.6: IPTV con listas
> grandes sin trabarse. Base v1.38.5: canción actual resaltada,
> búsqueda por palabras en cualquier orden. Base v1.38.4: — PR #15–#18 integrados (acento de carátula, límite de
> volumen, perfiles, pestañas ordenables, sync de carpetas de nube, estilos de
> menú, alarma con fundido, modo foco, listas con reglas, compartir tarjeta),
> pantalla de errores con reporte copiable y pruebas automáticas de parsers,
> reglas y estadísticas en CI. Sin Spotify; letras solo offline/manuales.
> El APK se genera en GitHub Actions (artefacto `tu-music-flow-debug`) en cada push a `main`.
> Repo público: https://github.com/zakponeck/tu-music-flow

## Qué hace (base v0.5.1; los cambios posteriores están en el historial al final)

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
- **Radio por internet**: trae incluidas **23 estaciones** (Puebla, Atlixco, Texmelucan, Polonia y CDMX) en
  `app/src/main/assets/radios-puebla.m3u`, el mismo M3U que ya usaba Brandon en Symfonium.
  - También importa cualquier archivo **.m3u / .m3u8** desde el teléfono (botón **Importar M3U**).
  - Ojo: la radio sí usa datos/Wi-Fi; la música local no.
- **Notificación con controles**: portada, anterior, play/pausa y siguiente sin abrir la app.
- **Ligera**: sin Compose. AndroidX Core/AppCompat + Media3 ExoPlayer (Apache-2.0).
  Meta de tamaño: APK de pocos MB.

## Qué NO hace todavía

- No descarga música ni trae servidores de música: es para tu propia biblioteca y tus radios.
- Sin letras sincronizadas, sin Chromecast/DLNA, sin widget (ver [docs/ROADMAP.md](docs/ROADMAP.md)). Video sin subtítulos externos ni PiP todavía.

## Requisitos

- Android 8.0 (API 26) o más nuevo. Probado en diseño para realme C75 (Android 14/15).
- Permiso de audio: en Android 13+ pide `READ_MEDIA_AUDIO`; en versiones viejas, almacenamiento.

## Compilar

Necesitas Android Studio o JDK 17 + Android SDK (API 35):

```bash
cd tu-music-flow
./gradlew assembleNormalDebug assembleLibreDebug
# APK normal en app/build/outputs/apk/normal/debug/app-normal-debug.apk
# APK libre (F-Droid) en app/build/outputs/apk/libre/debug/app-libre-debug.apk
```

Sin computadora: al estar el repo en GitHub, **Actions → Compilar APK debug**
genera el APK gratis y lo deja como artefacto descargable desde el teléfono.

En Android Studio: **Open** → carpeta `tu-music-flow` → Run ▶ en el teléfono.

## Estructura

```
tu-music-flow/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── assets/radios-puebla.m3u        # 23 estaciones incluidas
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

## v0.7.0 — video suave y gestión de archivos

- **Gestos en el video** (reproductor grande): deslizar vertical a la izquierda = brillo de la ventana (se restaura al cerrar), a la derecha = volumen multimedia, deslizar horizontal = buscar con vista previa (salta al soltar), doble toque izquierda/derecha = −10 s/+10 s, toque = play/pausa. Indicador grande y suave en pantalla; el gesto no pelea con el desplazamiento de la página.
- **Pantalla y zoom** (botón ⛶ Pantalla y zoom, también el botón Pantalla en video): pantalla completa, **Ajustar** (se ve todo con franjas), **Llenar/recortar** (sin franjas), **Estirar** (deforma), zoom 1.00x–2.50x por pasos y relación de aspecto original/16:9/4:3/21:9/1:1. Todo guardado en el teléfono.
- **Pistas del video** (🎧 Audio · 💬 Subtítulos): elige pista de audio o subtítulos incrustados si el archivo los trae (MKV/MP4 con varias pistas), con idioma/códec/canales y opción "Sin subtítulos". Subtítulos externos (.srt sueltos) todavía no.
- **Borrar / renombrar / mover archivos** (mantén presionada una canción o video): confirmación propia con tamaño y carpeta, y después el **diálogo de permiso de Android** vía MediaStore (`createDeleteRequest`/`createWriteRequest` en Android 11+). Al borrar se quita de listas, favoritos, recientes y conteos; si era lo que sonaba, la reproducción se detiene. Renombrar conserva la extensión; mover ofrece carpetas existentes y comunes (Music/Movies/Download…). Según el teléfono, lo borrado puede ir a la papelera del sistema o borrarse definitivo.
- **Sin accesibilidad a propósito:** no se agregó permiso de accesibilidad ni "acceso a todos los archivos". La accesibilidad puede leer el contenido de la pantalla y tocar por ti en cualquier app: es un permiso muy amplio y riesgoso (y Play lo restringe) para una app de música. Para leer tu biblioteca basta `READ_MEDIA_AUDIO`/`READ_MEDIA_VIDEO`, y para borrar/renombrar/mover Android ya da su propio diálogo de permiso por archivo vía MediaStore, que es justo el camino seguro. Si un archivo está fuera de MediaStore (carpeta rara no indexada), Android puede bloquear el cambio y la app lo avisa sin inventar.
- Actualización encima de v0.6.0 con la misma firma consistente; listas, favoritos y ajustes se conservan.

## v0.8.0 — notificación, efectos y diálogos propios

- **Notificación del reproductor arreglada:** la causa era doble. En Android 13+ el permiso `POST_NOTIFICATIONS` estaba declarado pero nunca se pedía en tiempo de ejecución, y sin ese permiso la notificación no aparece aunque el servicio en primer plano corra; ahora se pide al reproducir y, si quedó bloqueado para siempre, la app ofrece abrir Ajustes → Notificaciones (también desde Ajustes de reproducción). Además el canal viejo era de importancia baja (se esconde/minimiza en muchos teléfonos) y Android no deja subir la importancia de un canal ya creado, así que se usa un canal nuevo visible, sin sonido ni vibración.
- **MediaSession real:** la notificación lleva sesión de medios con título/artista/álbum, portada, estado y posición, progreso en la notificación y controles anterior/play-pausa/siguiente + buscar, en barra de notificaciones y pantalla de bloqueo. Ícono propio de nota musical.
- **Más efectos al reproducir** (botón 🎚 Efectos en el reproductor grande): ecualizador con presets propios y bandas manuales, graves extra (BassBoost), espacial (Virtualizer), **reverberación** por ambiente (cuarto chico/cuarto/sala/plate…), **volumen extra** loudness −15…+15 dB, **velocidad** 0.50x–2.00x y **tono (pitch)** 0.50x–1.50x independientes, **visualizador** en barras/espejo/círculo y botón restablecer. Todo guardado; reverb y bandas dependen del fabricante/Bluetooth, y loudness alto puede saturar pistas ya altas.
- **Diálogos propios:** datos de la canción, menús y confirmaciones usan tema propio oscuro redondeado de Tu Music Flow, no la pantalla gris del sistema. El diálogo de permiso de Android para borrar/modificar archivos sigue siendo del sistema, como debe ser.
- Actualización encima de v0.7.0 con la misma firma consistente; listas, favoritos y ajustes se conservan. Falta verificar en el realme C75 que la notificación aparece y responde.

## v0.8.1 — reproductor grande en una pantalla e inmersivo

- **Cabe sin jalar abajo:** portada adaptable al tamaño de pantalla (tope según alto), visualizador compacto, título/artista/datos en una línea, progreso y controles más compactos; Favorito, A lista, Pantalla y Efectos visibles sin desplazar. El panel de Efectos sigue abriéndose hacia abajo con desplazamiento, como debe ser.
- **Inmersivo:** al abrir el reproductor grande (audio o video) se ocultan teclas de navegación Android y barra de estado; deslizar desde el borde las muestra temporalmente y se vuelven a ocultar solas. Al cerrar el reproductor o volver de un diálogo/notificación, los controles no quedan tapados (insets + reaplicar inmersivo al recuperar foco). En Ajustes de reproducción se puede elegir mantener las barras siempre visibles.
- Actualización encima de v0.8.0 con la misma firma consistente.

## v0.9.0 — revisión de bugs y comodidad

- **Foco de audio y auriculares:** ExoPlayer pide foco de audio (baja/pausa con llamadas y otras apps) y pausa al desconectar auriculares (becoming noisy), sin sonar por bocina de golpe. Wake lock según fuente: red en radio, local en archivos.
- **Listas completas:** quitar de Favoritos (botón ⭐ alterna), quitar de la lista abierta, renombrar y borrar listas propias (mantén presionada la lista). Favoritos no se renombra ni se borra; borrar lista no borra canciones.
- **Radio importada guardada:** importar M3U se guarda y se fusiona con las incluidas sin duplicar; ya no reemplaza ni se pierde al cerrar. Botón en Radio para quitar solo las importadas. Reintento automático de radio (3 veces) y título ICY en vivo cuando la estación lo manda.
- **Última cola:** recuerda cola, índice, posición, aleatorio y repetir; al abrir restaura en pausa donde ibas.
- **Copia estable:** exporta también ajustes (tema, efectos, radios importadas) con tipos; importar valida la estructura antes de tocar nada, una copia mala no borra lo bueno. Copias v1 anteriores siguen importando.
- **Rendimiento:** listas/recientes/conteos con caché en memoria, ya no se reparsea todo el JSON en cada pantalla. Portada de la notificación en hilo de fondo con caché; pausar desde la notificación ya no se bloquea decodificando.
- **Carreras corregidas:** fundidos play/pausa con generación (un fundido viejo no pausa tras reanudar), crossfade y temporizador de sueño cancelan fundidos al interrumpirse.
- **singleTop y fugas:** tocar la notificación reusa la misma pantalla; al destruirse se limpian callbacks del reproductor global, visualizador y barras.
- **Biblioteca fresca:** refresco automático al volver si pasaron 5 minutos y botón 🔄 en Personalización.
- **Búsqueda sin acentos:** "cancion" encuentra "Canción". Textos de accesibilidad en botones de icono. Tema claro con iconos/barras legibles.
- **Cleartext limitado:** http prohibido en general; solo los dos hosts http de las radios incluidas sin https. Radios importadas http de otros hosts quedan bloqueadas por Android: usa su versión https si existe.
- Actualización encima de v0.8.1 con la misma firma consistente.

## v0.9.1 — arreglos de la revisión

- **Copia de seguridad que re-vincula:** al importar una copia (otro teléfono, reinstalación o ids de MediaStore distintos) las listas, favoritos, recientes y conteos se re-vinculan con tus archivos reales por título, duración (±1.5 s) y tamaño. Lo que no se encuentra se queda como estaba. La última cola de la copia se descarta porque apunta a esos ids.
- **Servicio y notificación:** al pausar, la notificación ya se puede descartar deslizando; si no hay nada que reproducir (cola vaciada o proceso reciclado) el servicio se cierra solo en vez de dejar una notificación vacía.
- **Temporizador de sueño:** cancelarlo durante el fundido final devuelve el volumen.
- **Crossfade con aleatorio:** el segundo reproductor copia el orden aleatorio del actual, ya no sortea otro.

## v0.9.2–v0.9.3 — menús como hojas inferiores

- Menú principal, canción/lista, Reproducción y Personalización como hojas inferiores propias: suben desde abajo, iconos en círculo, secciones, interruptores que no cierran la hoja, entrada escalonada y navegación inferior con píldora suave y rebote.
- v0.9.3 completa los que faltaban: pantalla del video (ajustar/llenar/estirar, zoom y relación, reabriendo para seguir ajustando), pistas de audio/subtítulos, mover a carpeta, agregar a lista y personalizar inicio con interruptores.
- La hoja respeta las teclas de navegación de 3 botones (inset inferior), filas e interruptores con descripción de accesibilidad y asa tocable para cerrar.
- Actualización encima con la misma firma consistente; listas, favoritos y ajustes se conservan.


## v0.9.4 — corrección urgente de arranque

- La app se cerraba al abrir desde v0.8.0: el setter de reverberación llamaba a `applyAudioFx()` y esa función volvía a asignar la misma propiedad, en recursión infinita (StackOverflow) durante `onCreate`, antes de terminar de mostrar Inicio.
- Ahora el valor vive en un respaldo privado y `applyAudioFx()` escribe ahí directo, sin reentrar al setter.
- Actualización encima con la misma firma consistente; listas, favoritos y ajustes se conservan. No desinstalar ni borrar datos.

## v0.9.5 — cierre al pasar entre menús

- Navegación protegida: `refresh()` sin reentradas y con captura de errores (la app ya no se cierra por un dato raro al cambiar de menú; el error queda guardado y se muestra al volver).
- Inicio y Buscar ya no reconstruyen tarjetas/chips ni recargan portadas en cada paso entre menús; portadas sin decodificaciones duplicadas.
- Animaciones de píldora/lista se cancelan antes de reiniciar, hojas ejecutan su acción tras cerrarse y la Activity ya no se recrea por cambios de fuente/tema/densidad.
- Actualización encima con la misma firma consistente; listas, favoritos y ajustes se conservan.

## v0.9.6 — auditoría de errores

- Notificación protegida al arrancar servicio en primer plano, refresh con freno y MediaStyle con sesión explícita.
- Portadas con clave por URI de pista, vistas en espera atendidas y decodificación reducida por cualquier dimensión.
- Menús más ligeros: adaptador reutilizable con ViewHolder, resúmenes de categoría sin ordenar cada grupo, más reproducidas con caché y clics ligados a la lista/estado visible.
- Ecualizador revalida la sesión al mover bandas; hojas no se muestran si la Activity ya cerró.
- Actualización encima con la misma firma consistente; no desinstalar ni borrar datos.


## v1.4.0 — personalización tipo Symfonium, ideas sin copiar código

- **Buscar ajustes:** filtro por categoría, resaltado del texto encontrado y salto directo a la opción.
- **Packs de iconos propios básicos:** clásico, neón, minimal y retro, con forma, tamaño y etiquetas (icono/texto/ambos).
- **Vista previa de apariencia en vivo:** Inicio, Biblioteca, Buscar, Álbum, Artista, Género y Listas con la paleta, iconos y textos actuales.
- **Personalización de iconos, textos y letras:** fuente, tamaño, negrita; letras .lrc con tamaño, color, alineación, fondo, espaciado y marcador.
- **Paleta guardada como tema:** guarda la paleta actual con nombre, cambia el acento, reaplica o borra paletas.
- **Descripciones de listas:** al crear o mantener presionada una lista; se ven en Listas, viajan en la copia JSON y en la exportación M3U (`#PLAYLIST` / `#DESCRIPTION`).
- **Visor de etiquetas:** etiquetas incrustadas leídas del archivo con MediaMetadataRetriever, datos faltantes como “sin dato” y vista de valores múltiples separados.
- Sin Spotify. Actualización encima con la misma firma consistente; listas, favoritos y ajustes se conservan.

## v1.5.0 — Nubes OAuth

- ☰ → **Nubes**: Google Drive, Dropbox, OneDrive, Box, pCloud y
  WebDAV/Nextcloud, solo lectura, con OAuth oficial en el navegador del
  proveedor. Sin contraseña en la app y sin Spotify.
- Tokens cifrados con Android Keystore; desconectar los borra del teléfono.
- Configuración única por proveedor (registro de app OAuth) en
  [docs/NUBES-OAUTH.md](docs/NUBES-OAUTH.md). Google Drive no requiere pegar
  ID en la app; Dropbox/OneDrive/Box/pCloud piden el ID público de tu app.
- MEGA no incluido: no ofrece OAuth oficial para terceros sin contraseña.

## v1.6.0 — reverb ajustable, letra sobre portada, animaciones y audífonos

- **Reverberación ajustable:** ambiente (cuarto, sala, plate…) + deslizador
  de **cantidad 0–100 %** con EnvironmentalReverb del sistema (respaldo
  PresetReverb si el teléfono no lo expone). En 🎚 Efectos.
- **Letra intuitiva sobre portada/pantalla:** la letra .lrc local aparece
  sola sobre la portada (línea anterior, actual en negrita/color y
  siguiente). Botón **Letras** cambia: sobre portada → pantalla completa
  de la portada → oculta; mantener presionado abre la letra completa o
  importar .lrc. Sin internet.
- **Animaciones superpuestas en la portada a elegir:** partículas,
  anillos, ondas, estrellas o brillo, con intensidad suave/media/fuerte,
  en Personalizar reproductor. No bloquean los gestos de la portada.
- **Perfiles de audífonos por marca/estilo, solo si eliges:** Sony, JBL,
  Bose, Beats, Sennheiser, Audio-Technica, AirPods, Galaxy Buds,
  Xiaomi/Redmi, realme, in-ear, diadema y estilos (equilibrado, voces,
  graves, agudos suaves, brillante). Al elegir uno adapta el EQ de 10
  bandas + graves/espacial; por defecto **Ninguno** y nada se cambia solo.
  Curvas suaves propias, no mediciones de laboratorio.
- Incluye las nubes OAuth de v1.5.0. Sin Spotify. Misma firma: instala
  encima, sin desinstalar ni borrar datos.


## v1.7.0 — pulido, mezclas y letras solo offline

- **Letras solo offline y manual:** nunca busca letras automáticamente ni en
  internet. Sobre la portada solo aparece la letra .lrc ya importada/guardada;
  buscar un .lrc en el teléfono o importarlo es solo cuando tú tocas Letras.
- **Mezclas automáticas locales:** diaria (cambia cada día), descubrir
  (poco reproducidas), favoritas/recientes, por tu género fuerte y álbum al
  azar. En ☰ → Mezclas automáticas y tarjetas en Inicio.
- **Carátulas locales:** elegida por ti, incrustada, del álbum o
  cover/folder/front junto a la canción. Nunca internet.
- **Fluidez:** caché de orden/categorías/resumen, búsqueda normalizada por
  fila, estilo de lista leído una vez y portadas con caché negativa para no
  reintentar fallos al hacer scroll.
- Sin Spotify. Misma firma: instala encima, sin desinstalar ni borrar datos.


## v1.8.0 — ideas Auxio/Retro/OuterTune/ViMusic y canción de radio

- Ideas con **código propio, sin copiar GPL**: saltar a letra A–Z y recién
  agregadas (biblioteca rápida), radio local de esta canción con parecidas
  de tu biblioteca y tarjetas rápidas en Inicio. Sin streaming de YouTube
  ni Spotify.
- **Botón Canción en radio:** muestra la canción anunciada por metadatos
  ICY, copiar, buscar en web/YouTube o compartir solo si tocas. Historial
  de anunciadas en la sesión. No es reconocimiento de audio tipo Shazam:
  si la estación no manda ICY, no inventa el nombre.
- Estaciones de radio incluidas conservadas tal cual (23, con ESKA Rock).
- Incluye v1.7.0: letras solo offline/manual, mezclas y carátulas locales.
- Misma firma: instala encima, sin desinstalar ni borrar datos.


## v1.9.0 — gesto de portada intuitivo e historial de radio

- **Deslizar la portada:** sigue tu dedo; izquierda = siguiente, derecha =
  anterior de verdad (no reinicia la actual), con umbral corto y gesto
  rápido. Todo el marco responde, la letra/animación no bloquean.
  Doble toque pausa; arriba/abajo volumen.
- **Historial de radio guardado:** canciones anunciadas por ICY quedan en
  el teléfono (hasta 100, con estación), sobreviven cerrar la app, se
  copian tocándolas y se pueden borrar desde el botón Canción.
- Incluye v1.7.0/v1.8.0. Misma firma: instala encima sin borrar datos.


## v1.13.0
- EQ paramétrico 5 bandas (frecuencia/Q/ganancia/campana-shelf), karaoke por palabra solo enhanced .lrc local offline.
- DJ BPM/tono estimado local y mezcla por BPM con crossfade; grabar radio solo con confirmación de permiso.
- Podcast RSS suscripciones/episodios/descarga; nubes sync listas JSON y descarga offline (permisos escritura OAuth al reconectar).
- Control por voz, temas importar/exportar JSON, estadísticas por mes/año/década desde esta versión.
- Sin Spotify. Letras nunca se buscan automáticamente ni en internet.

## v1.14.0
- PiP en video al salir con Home, saltar intro/final en podcast/audiolibros, pausar al terminar la canción.
- Alarma musical (no sobrevive a reiniciar el teléfono), resumen compartible, importar listas .pls y recarga automática de biblioteca con la app abierta.
- Fusionado encima de v1.13.1 sin perder sus correcciones. Sin Spotify. Letras solo offline/manual.

## v1.16.1
- PR #11: repetir tramo A–B, ahorro de batería (apaga visualizador/animaciones con 20% o menos sin cargar) y bloqueo con PIN para Ajustes y borrar/renombrar/mover archivos.
- PR #12 sin letras por internet: solo buscar datos y carátula en MusicBrainz/Cover Art Archive tocando el botón en el menú de la canción. Letras en línea (LRCLIB) y traducción de letras (MyMemory) quedaron fuera a propósito.
- Fusionado encima de v1.14.0. Sin Spotify. Letras solo offline/manual (.lrc local). Misma firma: instala encima.

## v1.16.2
- Verificación de nuevo de v1.16.1 con correcciones: importar copia/tema ya no puede cambiar tipos ni rangos de ajustes (una copia mala no deja la app en bucle de cierre); el PIN ya no sale en copia/sync y ahora también protege copia, reproducción, caché, almacenamiento y editar etiquetas.
- A–B sigue repitiendo en segundo plano/pantalla apagada; ahorro de batería sí libera el visualizador; deslizar pestaña ya no pulsa también la fila; estilo de menú Tarjetas ya se ve.
- Cast: sin fuga de Activity y el mini servidor local pide token de sesión (nadie más en el Wi-Fi descarga la pista). WebDAV/OneDrive/pCloud no mandan credenciales a otro host; respuestas de nube con tope y paginación acotada.
- Widget no controlable por otras apps; ajustes fuera del backup de Android; M3U importado solo http(s) con tope; letra .lrc local con tope de tamaño; portada de notificación muestreada.
- Sin Spotify. Letras solo offline/manual (.lrc local). Radios incluidas intactas (23). Misma firma: instala encima.

## v1.20.0
- **Balance izquierda/derecha** en Ecualizador y efectos: deslizador L/R con
  imán al centro y botón Centro, guardado en el teléfono y en la copia.
  Funciona aunque el EQ de 10 bandas esté apagado (en mono no cambia nada).
- **Importar listas** de otros reproductores: M3U/M3U8, PLS y XSPF, varios
  archivos a la vez, desde Listas → Importar listas, menú Herramientas o
  Copia de seguridad. Cada lista se empareja con tu biblioteca por archivo,
  carpeta, artista/título y duración; las URL http entran como radio y lo
  local no encontrado se reporta sin agregar pistas rotas. No pisa listas
  existentes: si el nombre ya está, crea "Nombre (importada)".
- **DLNA/UPnP**: enviar lo que suena a un televisor o receptor en tu Wi-Fi
  (descubrimiento SSDP y AVTransport propios, sin librerías nuevas), con
  play/pausa, ±10 s, volumen y stop. El archivo local se sirve con el mismo
  mini servidor con token de Chromecast; las canciones de nube no van por
  DLNA. Necesita el mismo Wi-Fi y DLNA activado en el equipo.
- Sin Spotify. Letras solo offline/manual (.lrc local). Radios incluidas
  intactas (23). Misma firma: instala encima, sin desinstalar ni borrar datos.

## v1.21.0
- **EQ por canción**: manten presionada una canción → «EQ para esta canción»
  y elige un preset o guarda tu curva actual (bandas + preamp) solo para esa
  canción. Al sonar se aplica solo; al pasar a otra vuelve tu EQ base.
  Prioridad: canción > género > tu EQ base. Lista y apagado en menú Sonido /
  Ajustes → Ecualizador por canción. Se guarda en la copia/sync.
- **Scrobble Last.fm** (opcional, apagado de fábrica): Last.fm pide una API
  key propia gratis (last.fm/api/account/create, sin tarjeta); pegas key y
  shared secret, autorizas en tu navegador de last.fm y la app guarda solo la
  sesión en el teléfono (fuera de copia/sync, tu contraseña nunca entra).
  Envía «ahora suena» y scrobble al oír la mitad o 4 minutos, con cola de
  pendientes sin internet. Convive con ListenBrainz; puedes usar uno o ambos.
- **Duplicados mejorado**: grupos exactos (mismo tamaño/duración) y parecidos
  (título/artista normalizados, feat./remaster no cuentan, duración ±3 s),
  espacio recuperable total y por grupo, y copia recomendada para conservar
  por calidad (FLAC/bitrate/tamaño). Nada se borra solo: cada copia pide tu
  confirmación y la de Android.
- Sin Spotify. Letras solo offline/manual (.lrc local). Radios incluidas
  intactas (23). Misma firma: instala encima, sin desinstalar ni borrar datos.

## v1.22.0
- **Logo nuevo**: onda sonora simétrica con play al centro, degradado azul
  noche/violeta, icono adaptativo + monocromo (Android 13+) y placeholder de
  carátula a juego (`assets/logo.svg`, `assets/logo.png`).
- **BPM mejorado**: onset suavizado, armónico de doble lag y confianza;
  tap tempo, corrección manual, análisis por lote (100) y reproducir por
  rango de BPM. Sigue siendo estimado local, sin internet.
- **Servidores de música**: Subsonic/Navidrome, Jellyfin y Plex tuyos
  (menú Radio/nubes → Servidores). Credenciales cifradas en el teléfono,
  fuera de copia/sync; hasta 500 canciones por lista, con búsqueda.
- **Carpeta offline**: eliges una carpeta (SAF) y sincronizas ahí la lista
  visible de nube/servidor; salta las ya descargadas y suenan sin internet.
- **Importar listas** también de iTunes/Apple Music (Library XML), Rekordbox
  (colección XML) y Musicolet (M3U, CSV o JSON), emparejando con tu biblioteca.
- **Editor karaoke**: sincroniza tu .lrc local línea a línea marcando al
  ritmo y genera tiempos por palabra. Letras solo offline/manual, como siempre.
- **Wear OS y gestos**: el reloj controla lo que suena en el teléfono vía
  MediaSession (con cola); gestos con pantalla apagada por ola sobre el
  sensor de proximidad y 1/2/3 toques de audífonos. Sin app de reloj propia.
- **USB DAC bit-perfect** (Android 14+, mejor esfuerzo): pide al sistema el
  mezclador BIT_PERFECT; solo surte efecto si teléfono y DAC lo anuncian.
- **Pulido**: biblioteca sin buscar columnas por fila, búsqueda con debounce
  y texto normalizado cacheado, carátulas con caché según memoria y buckets
  de tamaño, Android Auto por álbumes/artistas/géneros/carpetas con carátula
  y cola. Sin Spotify. Radios incluidas intactas (23). Misma firma.


## v1.23.0

- **Bienvenida suave** la primera vez: eliges tu nombre de usuario, estilo de menú
  (Hoja/Compacto/Tarjetas/Minimalista) y tema; se puede repetir en Ajustes →
  👋 Bienvenida y tu nombre. Nada se borra al cambiarlo.
- **Créditos**: Brandon Alberto Mendoza Morales (zakponeck), creador ·
  vargvikernes05@gmail.com — en Ajustes → 👑 Créditos, en Acerca de y aquí.
- **Widget** con portada de la canción y botón ❤ favorito, además de
  anterior/play/siguiente.
- **Cola**: guardar la cola actual como lista nueva, mezclar siguientes o
  quitar siguientes desde 💾 Cola: guardar / mezclar.
- **Estabilidad**: registro de último cierre ya existente + auditoría de
  arranque/menús/listas; sin Spotify y letras solo offline/manuales, como siempre.

## v1.24.0

- **DLNA/UPnP visible y fácil**: botón 📺 DLNA/UPnP en Inicio y en el
  reproductor grande, y «Enviar por DLNA/UPnP» manteniendo presionada
  cualquier canción (ya no hace falta que esté sonando). Busca televisores y
  receptores en tu Wi-Fi y controla play/pausa, ±10 s, volumen y stop.
- **Compartir canción**: botón ↗ Compartir en Inicio/reproductor y en el menú
  de cada canción. Archivo local por **Bluetooth** directo, **Wi-Fi
  Direct/Nearby** (selector de Android) u otra app, con permiso de lectura
  temporal; radio/nube comparten nombre/enlace, nunca tu sesión.
- **Estilos de inicio**: botón 🎨 Estilos en Inicio (y Ajustes → Estilo de
  inicio) con los estilos ya hechos de los menús: Hoja clásica, Compacto,
  Tarjetas grandes y Minimalista. Cambia tarjetas del inicio y estilo de
  menús al instante; las secciones se siguen eligiendo ahí mismo.
- Sin Spotify y letras solo offline/manuales. Radios intactas (23). Misma firma.

## v1.25.0

- **IPTV en el reproductor de video**: pestaña 📺 IPTV (Biblioteca, menú ☰,
  Videos → Canales IPTV). Importa tus listas **.m3u/.m3u8** (botón 📥),
  se guardan por nombre en la app, puedes tener varias y borrarlas en
  📺 Mis listas IPTV. Busca canal/grupo y toca para verlo en el reproductor
  grande con pantalla completa/PiP. Soporta HLS (.m3u8), streams http/https
  y RTSP, `group-title` y hasta 5000 canales por conjunto.
- **Sin fuentes piratas ni incluidas**: la app no trae ningún canal ni lista;
  solo reproduce la lista legal que tú importes de tu proveedor.
- Pulido final: botones IPTV/DLNA/Compartir también en Biblioteca.
  Sin Spotify, letras offline, radios intactas (23), misma firma.

## v1.26.0

- **Inicio deslizable por secciones**: desliza hacia abajo en Inicio y ves
  🕘 Recientes → 🔥 Más escuchado → ⭐ Favoritos hasta abajo, cada sección
  con su encabezado. Respeta Personalizar inicio / 🎨 Estilos.

## v1.27.0

- **Menú ⋮ visible arriba del reproductor**: botón de tres puntos junto a
  ℹ Datos en el reproductor grande; abre el menú completo de la canción
  actual (favoritos, listas, DLNA/UPnP, compartir Bluetooth/Wi-Fi Direct,
  EQ por canción, letra offline, datos y archivo).

## v1.28.0

- **⋮ con todo visible**: en radio salen ⏺ Grabar radio y 📻 Canción que
  suena; en video/IPTV ⛶ Pantalla/zoom y 🎧 Audio/subtítulos; en canción
  🖼 Editar carátula, 🎤 Letra offline, 🎚 Ecualizador, 📺 DLNA/UPnP y
  ↗ Compartir Bluetooth/Wi-Fi Direct, sin buscar en otros menús.

## v1.29.0

- **Compatibilidad sin inflar**: DASH (.mpd) además de HLS/RTSP, Android TV
  (Leanback opcional), tablet/pantalla dividida, Wear OS, Android Auto,
  Chromecast y DLNA. Detalle y licencias en `docs/COMPATIBILIDAD.md`.
- **5 idiomas**: español, inglés, portugués, polaco y francés en
  Ajustes → Idioma (menús principales y textos del sistema).

## v1.30.0

- **Diseño consistente (prioridad)**: sistema de diseño único
  (`ui/Diseno.kt` + `res/values/dimens.xml`): espaciado 4/8/12/16/20,
  radios chip 16 / tarjeta 20 / hoja-diálogo 24 / portada 12 y tipografía
  11/12/13/15/17/20/22. Inicio y mini-reproductor recuperan sus esquinas
  redondeadas (antes el tema los volvía cuadrados), los chips ya no se
  pierden sobre su propio panel (tinte de acento visible sobre fondo y
  tarjeta), diálogos con la paleta del tema actual (antes siempre azul
  oscuro), texto legible sobre acentos claros, tarjetas de Inicio
  redondeadas con ripple, portadas redondeadas en lista/mini/tarjetas,
  huecos de 8dp entre chips y margen de pantalla único de 16dp. Los
  estilos elegibles (inicio/menú, temas, personalización del reproductor)
  se quedan como estaban.
- **Fluidez y arranque**: filas de biblioteca y categorías en caché
  (bibliotecas de ~5k) con scroll rápido, música y videos cargan en
  paralelo, IPTV carga en segundo plano al arrancar, portadas de carpeta
  con una sola consulta y caché por álbum (sin re-decodificar el mismo
  disco cientos de veces ni decodificar filas ya recicladas), Typeface
  del adaptador reutilizado, widget que no hace nada si no hay widget en
  pantalla, mezclas sin aleatorio por comparación, última cola guardada
  solo cuando cambia y cola de la sesión (Wear/Auto) solo se reconstruye
  cuando cambia.
- **Batería**: el sensor de proximidad solo escucha mientras suena música,
  la posición de podcast se guarda cada 5 s (antes cada 500 ms), el
  reproductor grande no se actualiza si está cerrado, en pausa el ticker
  de UI baja a 1 s y el interno del reproductor a 2 s (antes 250 ms
  eternos), y el visualizador se libera al salir de la app.
- **Android Auto / Wear OS**: Auto suma Recientes y Favoritos, refresca la
  biblioteca cada 5 min y agrupa sin crear listas por grupo; Wear/Auto
  ganan corazón de favorito (rating) en la sesión.
- **Nubes más usables**: listado en caché 10 min por nube; «Actualizar
  lista» re-lee sin caché. Al reproducir de Dropbox/pCloud solo se
  resuelven los enlaces de la elegida y las 3 siguientes (antes hasta 60
  llamadas secuenciales antes de sonar).
- **Flavor libre para F-Droid**: `libre` sin Google Play Services (sin
  Cast SDK ni Google Identity; DLNA/UPnP cubre enviar a TV y las demás
  nubes inician sesión por navegador; Drive queda como límite honesto de
  esta versión libre) y `normal` como siempre, misma firma e instala
  encima. CI compila ambos, verifica que libre no traiga play-services y
  compila también `libreRelease` (lo que compilaría F-Droid).

## v1.40.0 Paquete Total
DJ energía, traducción manual offline, EQ Bluetooth, SMB (jcifs-ng LGPL-2.1), QR (ZXing Apache-2.0), Sender Wi-Fi PIN, capítulos podcast, muestra para reconocer, salud avanzada y respaldo programado en carpeta/SD. Sin Spotify, letras offline, IPTV/radios solo listas del usuario.
