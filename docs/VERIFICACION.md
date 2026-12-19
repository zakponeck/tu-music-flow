# Verificación — qué está probado y qué no

Fecha de creación: 2026-12-18.

## Verificado en el entorno de creación

- Estructura completa del proyecto Android (Gradle Kotlin DSL, manifiesto,
  layouts, recursos es-MX, código Kotlin).
- `assets/radios-puebla.m3u` copiado del M3U que Brandon ya usaba:
  **22 estaciones** (`grep -c '^#EXTINF'` = 22).
- Sin código copiado de OfflineTune ni de apps GPL (ver FUENTES-Y-LICENCIAS.md).
- Dependencias mínimas: solo AndroidX Core/AppCompat (Apache-2.0).

## NO verificado todavía (importante)

- ❌ **No se compiló el APK**: en el entorno de creación no había Java ni
  Android SDK (`java: command not found`). Puede haber errores de compilación
  menores por corregir en la primera compilación.
- ❌ No se probó en el realme C75: permiso de audio, lectura de biblioteca,
  streams de radio (algunos marcados "(probar)" en el M3U original),
  notificación en segundo plano.
- ❌ Falta generar el Gradle Wrapper (`gradlew` + jar): se genera con
  `gradle wrapper --gradle-version 8.7` o al abrir en Android Studio.

## Checklist primera prueba (Brandon, desde el teléfono/PC)

1. Abrir en Android Studio o compilar `assembleDebug`.
2. Instalar en el realme C75 y aceptar permiso de audio.
3. Biblioteca: ¿salen tus canciones? ¿reproduce, pausa, siguiente, progreso?
4. Mantener presionada una canción → Favoritos → pestaña Listas.
5. Radio: probar 3-4 estaciones de Puebla con Wi-Fi y con datos.
6. Salir de la app con música sonando: ¿sigue y sale la notificación?
7. Anotar errores con captura y corregir en v0.1.1.
