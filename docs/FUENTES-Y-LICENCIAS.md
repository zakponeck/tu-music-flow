# Fuentes y licencias — cómo se apoyó Tu Music Flow sin copiar

Tu Music Flow se escribió **desde cero** (código propio, licencia MIT).
No se copió código de OfflineTune (sin licencia ni código fuente publicado)
ni de ninguna otra app. Lo que sí se hizo fue estudiar apps abiertas como
referencia de ideas y usar solo librerías con licencia compatible.

## Regla de compatibilidad usada

Este proyecto es **MIT**. Por eso:

- ✅ **Apache-2.0 / MIT / BSD**: se pueden usar como librería, citando la licencia.
- ⚠️ **GPL-3.0**: si se copiara código GPL, todo el derivado tendría que ser GPL-3.0.
  Por eso de las apps GPL solo se tomaron *ideas generales* (qué funciones
  espera un usuario), **ninguna línea de código**.
- ❌ **Sin licencia / código cerrado**: no se copia nada. Es el caso de OfflineTune.

## Referencias revisadas (2026-12-18)

| Proyecto | Licencia | Qué se aprendió (idea, no código) | Fuente |
|---|---|---|---|
| Auxio | GPL-3.0 | Reproductor local simple y rápido; reproducción moderna con Media3 | https://github.com/oxygencobalt/Auxio |
| Retro Music Player | GPL-3.0 | Temas, listas, widget y controles en lockscreen como expectativa de usuario | https://github.com/RetroMusicPlayer/RetroMusicPlayer |
| OuterTune | GPL-3.0 | Idea general de radio/picks a partir de una canción; aquí radio local de la biblioteca, sin YouTube | https://github.com/OuterTune/OuterTune |
| ViMusic | GPL-3.0 | Idea general de historial/picks rápidos; aquí solo biblioteca local | https://github.com/vfsfitvnm/ViMusic |
| Vinyl / Fossify Music / Vanilla Music | GPL-3.0 | Biblioteca local, cola y listas como funciones base | https://alternativeto.net/software/vanilla-music-player/?license=opensource |
| AndroidX Media3 (ExoPlayer) | **Apache-2.0** | Librería oficial recomendada para audio/streaming; candidata v0.2, compatible con MIT | https://github.com/androidx/media |
| AndroidX Core / AppCompat | Apache-2.0 | Únicas dependencias actuales de Tu Music Flow | https://github.com/androidx/media (familia AndroidX, Apache-2.0) |

## Qué usa hoy Tu Music Flow v0.1.0

- `MediaPlayer`, `MediaStore`, `SharedPreferences`: APIs del sistema Android, sin código de terceros.
- `androidx.core:core-ktx` y `androidx.appcompat:appcompat`: Apache-2.0, usadas sin modificar.
- Parser M3U, listas, cola/aleatorio/repetir e interfaz: código propio de este repo.
- Estaciones de radio: enlaces públicos en `assets/radios-puebla.m3u`
  (el M3U que Brandon ya usaba; cada emisora es dueña de su stream).

## Si en el futuro se quiere tomar código de una app GPL

Hay dos caminos legales, ninguno es "copiar y ya":

1. **Cambiar Tu Music Flow a GPL-3.0** y publicar todo el código fuente
   cumpliendo la GPL, con avisos de copyright de los autores originales.
2. **Pedir permiso escrito** al autor para usar ese código bajo MIT.

Mientras tanto, la ruta segura es la actual: ideas sí, código GPL no,
librerías Apache-2.0/MIT sí.
