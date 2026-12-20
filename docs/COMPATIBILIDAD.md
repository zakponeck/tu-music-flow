# Compatibilidad Tu Music Flow

## Dispositivos y Android
- Android 8.0+ (minSdk 26), teléfono, tablet (redimensionable, pantalla
  dividida), Android TV (Leanback no obligatorio, mando con foco estándar),
  Wear OS como control del teléfono vía MediaSession, Android Auto
  (MediaBrowser), Chromecast y DLNA/UPnP.
- Sin hardware obligatorio: touchscreen, Bluetooth y Wi-Fi Direct son
  opcionales en el manifiesto.

## Formatos y códecs (Media3/ExoPlayer, Apache-2.0)
- Audio: MP3, M4A/AAC, FLAC, OGG/Vorbis/Opus, WAV y lo que decodifique el
  teléfono. Video: MP4, MKV, WebM, MOV, TS según códecs del equipo
  (H.264/H.265/VP9/AV1, AAC/MP3/Opus/FLAC según hardware).
- Streams: HLS (.m3u8), DASH (.mpd), RTSP, progresivo http/https.
  AVI/WMV/RM y códecs raros pueden fallar: no se incluye VLC/FFmpeg
  (licencias/peso), para no inflar la app.

## Idiomas
- Interfaz principal: español, inglés, portugués, polaco y francés
  (Ajustes → Idioma). Textos largos pueden seguir en español.

## Licencias
- Código propio MIT. Media3/AndroidX Apache-2.0. Sin código GPL copiado,
  sin Spotify, sin fuentes IPTV incluidas.
