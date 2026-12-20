# F-Droid: metadatos preparados (sin enviar)

Estado al 2026-12-20: metadatos fastlane listos en el repo; **no se envió
ningún MR a fdroiddata y no se subió nada a Google Play** (la cuenta de
Google no interviene en F-Droid: F-Droid compila desde el código fuente y
firma con su propia llave).

## Qué quedó preparado

- `fastlane/metadata/android/es-MX/` y `en-US/`: `title.txt`,
  `short_description.txt` (≤80 caracteres), `full_description.txt`,
  `images/icon.png` (512×512 desde `assets/logo.png`) y
  `changelogs/51.txt` (v1.29.0, versionCode 51).
- `docs/fdroid/com.zakponeck.tumusicflow.yml`: borrador de la ficha de
  fdroiddata (categoría Multimedia, licencia MIT, autor/correo, repo,
  build Gradle en `app/`). Es solo borrador local.

## Bloqueos antes de poder enviar el MR

1. **Dependencias propietarias de Google Play Services** en
   `app/build.gradle.kts`: `play-services-cast-framework` (Chromecast) y
   `play-services-auth` (Drive). F-Droid no acepta librerías propietarias:
   hay que crear un flavor libre sin GMS (DLNA ya cubre enviar a TV; Drive
   puede ir por OAuth en navegador) o quitarlas. Sin esto, el MR sería
   rechazado.
2. **Capturas reales**: faltan `images/phoneScreenshots/` (2–8 capturas del
   realme C75: inicio, reproductor, biblioteca, EQ). No se fabricaron.
3. **Tags de versión**: el repo no tiene tags; para `UpdateCheckMode: Tags`
   hay que etiquetar cada release (p. ej. `v1.29.0`).
4. **Firma distinta**: F-Droid firma con su llave, así que su APK no
   instalará encima del de GitHub Actions (habría que desinstalar una vez y
   restaurar copia). Avisarlo en la ficha si se publica.
5. Posibles anti-features a declarar/revisar con los revisores: servicios
   de red no libres opcionales (nubes, Last.fm, MusicBrainz manual). La
   radio/IPTV usa listas del usuario, sin fuentes incluidas.

## Siguiente paso (solo con aprobación de Brandon)

Flavor libre sin GMS + capturas + tag, y recién entonces fork de
fdroiddata y MR. Nada de eso se hizo todavía.
