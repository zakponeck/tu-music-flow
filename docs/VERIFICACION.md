# Verificación — qué está probado y qué no

Fecha de creación: 2026-12-18.

## Verificado en el entorno de creación

- Estructura completa del proyecto Android (Gradle Kotlin DSL, manifiesto,
  layouts, recursos es-MX, código Kotlin).
- `assets/radios-puebla.m3u` copiado del M3U que Brandon ya usaba:
  **22 estaciones** (`grep -c '^#EXTINF'` = 22).
- Sin código copiado de OfflineTune ni de apps GPL (ver FUENTES-Y-LICENCIAS.md).
- Dependencias mínimas: solo AndroidX Core/AppCompat (Apache-2.0).

## Compilación (2026-12-18, segundo intento)

- ✅ JDK 17 Temurin descargado e instalado en el entorno de Muse
  (`~/workspace/tools/jdk17`, OpenJDK 17.0.21.1) y Android SDK ya presente
  (API 35 + build-tools 35.0.0 en `~/Android/Sdk`).
- ✅ Gradle Wrapper generado (`gradlew`, `gradlew.bat`,
  `gradle/wrapper/gradle-wrapper.jar`, Gradle 8.7) y verificado: el wrapper
  descarga la distribución correctamente.
- ❌ **APK local todavía no generado**: en este sandbox el daemon de Gradle
  no puede salir a internet por el proxy (conexión reseteada al resolver
  plugins de Google/Maven), aunque el launcher y curl sí descargan.
  No es error del código; es límite de red del entorno.
- ✅ **GitHub Actions gratis listo**: `.github/workflows/build.yml` compila
  `assembleDebug` en ubuntu-latest con JDK 17 + SDK 35 y sube
  `app-debug.apk` como artefacto `tu-music-flow-debug`.
  Al publicar el repo en `zakponeck/tu-music-flow`, cada push a `main`
  (o ejecución manual) genera el APK sin computadora.
- ❌ No se probó en el realme C75: permiso de audio, lectura de biblioteca,
  streams de radio, notificación en segundo plano.

## Checklist primera prueba (Brandon, desde el teléfono/PC)

1. Abrir en Android Studio o compilar `assembleDebug`.
2. Instalar en el realme C75 y aceptar permiso de audio.
3. Biblioteca: ¿salen tus canciones? ¿reproduce, pausa, siguiente, progreso?
4. Mantener presionada una canción → Favoritos → pestaña Listas.
5. Radio: probar 3-4 estaciones de Puebla con Wi-Fi y con datos.
6. Salir de la app con música sonando: ¿sigue y sale la notificación?
7. Anotar errores con captura y corregir en v0.1.1.


## v0.2.0 (2026-12-18 noche)
- Probado por Brandon en realme C75 v0.1.0: biblioteca y radio visibles; aviso
  genérico de conexión al reproducir y falta de inicio/personalizacion/portada.
- Cambios: inicio, temas, portadas, ficha de datos, FLAC en MediaStore,
  Media3 ExoPlayer, mensajes de error local vs radio separados.
- Pendiente tras compilar en Actions: instalar encima y probar FLAC real,
  portadas, temas y que ya no salga aviso de conexión en locales.

## v0.8.0–v0.9.0 (2026-12-19)
- v0.8.0: notificación MediaSession + permiso Android 13+, efectos (reverb,
  loudness, velocidad, tono, visualizador) y diálogos propios oscuros.
  Actions success, certificado consistente verificado en log.
- v0.8.1: reproductor grande en una pantalla e inmersivo sin teclas.
  Actions success, mismo certificado.
- v0.9.0: revisión de bugs (foco/noisy, listas, radio guardada, última cola,
  copia con ajustes validada, caché JSON, carreras, singleTop, cleartext
  limitado). Pendiente prueba en realme C75 de todo lo anterior.

## v0.9.1 (2026-12-19)
- Arreglos de la revisión: re-vinculación de copia, cierre del servicio al pausar o sin cola,
  volumen al cancelar el temporizador de sueño y orden aleatorio en crossfade.
- Sin compilar localmente (sin SDK en el entorno de edición): pendiente correr Actions sobre
  la rama `fix/v0.9.1` y probar en el realme C75 (importar copia, pausar y deslizar la notificación,
  crossfade con aleatorio).

## v0.9.2–v0.9.3 (2026-12-19)
- Ramas `fix/v0.9.1` y `feat/menu-hojas` compiladas en Actions (workflow_dispatch) y fusionadas a `main`; v0.9.3 sube versionCode a 15 porque la rama de menús no había subido la versión.
- Pendiente prueba en realme C75: hojas de menú/canción/Reproducción/Personalización/video, interruptores sin cerrar, última fila libre de las teclas de navegación, píldora de navegación y actualización encima conservando listas.


## v0.9.4 (2026-12-19)
- Causa del cierre al abrir en realme C75: recursión infinita setter de `reverbPreset` ↔ `applyAudioFx()` en PlayerController, introducida en v0.8.0 y disparada por `configure()` en `onCreate`. Corregida con respaldo privado `reverbPresetValue`.
- Pendiente: compilar en Actions, verificar firma consistente y que Brandon instale encima y abra sin salirse.

## v0.9.5 (2026-12-19)
- Brandon reportó en realme C75: v0.9.4 abre pero se cierra al pasar entre menús. Sin log del teléfono, se reforzó la ruta completa de navegación: refresh sin reentradas y protegido, tarjetas de Inicio/chips de Buscar con caché por firma, portadas sin duplicar decodificación, animaciones canceladas antes de reiniciar, acción de hoja tras dismiss y configChanges ampliado.
- Se guarda el último crash y se muestra al volver a abrir, para diagnóstico real si reaparece.
- Pendiente: compilar en Actions, verificar firma consistente y prueba de Brandon pasando Inicio/Biblioteca/Buscar/Ajustes y hojas.

## v0.9.6 (2026-12-19)
- Auditoría de código tras v0.9.5: servicio de notificación, portadas, refresh/adaptador, clics de filas, ecualizador y hojas.
- Pendiente: compilar en Actions, verificar firma consistente y prueba en realme C75 instalando encima.


## v1.4.0 (2026-12-19)
- Ideas de capturas de Symfonium implementadas con código propio: buscar ajustes, packs de iconos, vista previa, iconos/textos/letras, paleta guardada, descripciones de listas y visor de etiquetas. Sin Spotify.
- Pendiente: compilar en Actions, verificar firma consistente y prueba en realme C75 instalando encima.
