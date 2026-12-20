# F-Droid: flavor libre listo, MR sin enviar

Estado al 2026-12-20 (v1.30.0): metadatos fastlane listos y **flavor libre
sin Google Play Services compilando en CI**; **no se envió ningún MR a
fdroiddata y no se subió nada a Google Play** (la cuenta de Google no
interviene en F-Droid: F-Droid compila desde el código fuente y firma con
su propia llave).

## Qué quedó hecho

- `fastlane/metadata/android/es-MX/` y `en-US/`: `title.txt`,
  `short_description.txt` (≤80 caracteres), `full_description.txt`,
  `images/icon.png` (512×512 desde `assets/logo.png`) y changelogs
  `51.txt` (v1.29.0) y `52.txt` (v1.30.0).
- **Flavors** en `app/build.gradle.kts` (mismo `applicationId`):
  - `normal`: el de siempre, con Cast SDK y Google Identity para Drive
    (`normalImplementation`), misma firma, instala encima.
  - `libre`: sin `play-services-cast-framework` ni `play-services-auth`.
    Cast vive en `src/normal`, un stub en `src/libre` oculta el botón y
    DLNA/UPnP (código propio, servidor local en `main`) cubre enviar a TV.
    Drive no inicia sesión en libre v1: Google Identity exige GMS y el
    OAuth en navegador exige el esquema invertido del client ID
    registrado, que no puede ir fijo en el manifest para cada usuario;
    Dropbox/OneDrive/Box/pCloud/WebDAV sí van por navegador. La app lo
    explica en la propia pantalla de Drive, sin botón que falle.
  - Meta-datos GMS (Cast/Auto) solo en `src/normal/AndroidManifest.xml`.
- CI (`.github/workflows/build.yml`) compila `assembleNormalDebug`,
  `assembleLibreDebug` y `assembleLibreRelease` (lo que compilaría
  F-Droid, con R8), verifica el certificado del normal, falla si el
  árbol `libreDebugRuntimeClasspath` trae play-services y sube el libre
  como artefacto separado `tu-music-flow-libre-debug`.
- `docs/fdroid/com.zakponeck.tumusicflow.yml`: borrador de la ficha de
  fdroiddata con `gradle: [libre]`. Es solo borrador local.
- Tag de versión `v1.30.0` en el repo para `UpdateCheckMode: Tags`.

## Lo que falta antes de poder enviar el MR

1. **Capturas reales**: faltan `images/phoneScreenshots/` (2–8 capturas
   del realme C75: inicio, reproductor, biblioteca, EQ). No se fabricaron.
2. **Aprobación final de Brandon** para abrir el MR en fdroiddata.
3. **Firma distinta**: F-Droid firma con su llave, así que su APK no
   instalará encima del de GitHub Actions (habría que desinstalar una vez
   y restaurar copia). Avisarlo en la ficha si se publica.
4. Posibles anti-features a declarar/revisar con los revisores: servicios
   de red no libres opcionales (nubes, Last.fm, MusicBrainz manual,
   `NonFreeNet`). La radio/IPTV usa listas del usuario, sin fuentes
   incluidas.
5. El `build.gradle.kts` menciona GMS solo para el flavor `normal`
   (patrón habitual gms/foss); confirmarlo con el revisor con el árbol de
   dependencias de `libre` limpio que ya verifica CI.

## Siguiente paso (solo con aprobación de Brandon)

Capturas reales de su teléfono + su sí final, y recién entonces fork de
fdroiddata y MR con la ficha de `docs/fdroid/`.
