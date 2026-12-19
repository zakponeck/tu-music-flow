# GitHub — preparado para zakponeck, sin publicar todavía

Repo pensado: **`zakponeck/tu-music-flow`** (público, como los demás bots/apps
de Brandon; el único privado es mini-hermes).

## Estado

- ✅ Repo local creado en `~/workspace/tu-music-flow` con README, LICENSE MIT,
  .gitignore y docs.
- ❌ **No publicado**: no se creó el repo en GitHub ni se hizo push.
  Primero hay que compilar/probar (ver VERIFICACION.md) y que Brandon dé el sí.

## Antes de publicar, verificar

1. Que el APK compila (`assembleDebug`) y abre en el realme C75.
2. Que no haya secretos en el repo: no hay llaves, tokens ni contraseñas;
   el M3U solo trae enlaces públicos de radio.
3. Nombre libre: revisar que `zakponeck/tu-music-flow` no exista ya.
4. Licencia MIT y fuentes citadas (docs/FUENTES-Y-LICENCIAS.md).

## Publicar (cuando Brandon diga)

```bash
cd ~/workspace/tu-music-flow
git init -b main
git add .
git commit -m "Tu Music Flow v0.1.0: reproductor offline, listas y radio M3U"
# crear repo vacío tu-music-flow en github.com/zakponeck (sin README)
git remote add origin https://github.com/zakponeck/tu-music-flow.git
git push -u origin main
```

Descripción sugerida para GitHub:
"🎵 Tu Music Flow — reproductor de música offline ligero para Android, sin anuncios. Listas locales y radio M3U (Puebla). Código propio, MIT."

Topics sugeridos: `android`, `kotlin`, `music-player`, `offline`, `radio`, `m3u`

## Release opcional (sin romper firma)
- El APK que se entrega sale de `assembleDebug` firmado con la llave
  consistente de secretos `TMF_KEYSTORE_*`; esa es la firma que Android
  acepta para actualizar encima. No cambiarla.
- `assembleRelease` ya usa la misma llave cuando Actions pasa los secretos
  (ver `app/build.gradle.kts`), con minify/shrink. Para publicar un release
  firmado igual: correr manualmente un workflow que ejecute
  `./gradlew assembleRelease` restaurando la llave desde los mismos secretos
  y verificar el certificado SHA-256 en el log antes de entregar.
  Ojo: el token OAuth actual no tiene alcance `workflow`, así que crear o
  editar workflows se hace desde la web de GitHub, no por push.
