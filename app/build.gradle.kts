plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.zakponeck.tumusicflow"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.zakponeck.tumusicflow"
        minSdk = 26
        targetSdk = 35
        versionCode = 52
        versionName = "1.30.0"
    }

    // Dos sabores, mismo applicationId: normal (Cast + Drive con GMS, el de
    // Brandon) y libre (sin Google Play Services, para F-Droid; DLNA cubre TV).
    flavorDimensions += "distribucion"
    productFlavors {
        create("normal") {
            dimension = "distribucion"
            isDefault = true
        }
        create("libre") {
            dimension = "distribucion"
        }
    }

    // Firma consistente: en Actions llega por secretos (TMF_KEYSTORE_*); sin eso, debug efímero local.
    signingConfigs {
        create("consistente") {
            val ks = System.getenv("TMF_KEYSTORE_FILE")
            if (!ks.isNullOrBlank() && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("TMF_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("TMF_KEY_ALIAS") ?: "tumusicflow"
                keyPassword = System.getenv("TMF_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        debug {
            if (!System.getenv("TMF_KEYSTORE_FILE").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("consistente")
            }
        }
        release {
            if (!System.getenv("TMF_KEYSTORE_FILE").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("consistente")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Solo lo mínimo: nada de Compose ni librerías pesadas.
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    // Media3 ExoPlayer (Apache-2.0): mejor FLAC local y radio HLS que MediaPlayer.
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media:media:1.7.0") // estilo media en notificación
    implementation("androidx.media3:media3-ui:1.5.1") // PlayerView video (Apache-2.0)
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1") // streams HLS (Apache-2.0)
    implementation("androidx.media3:media3-exoplayer-rtsp:1.5.1") // canales IPTV RTSP del usuario (Apache-2.0)
    implementation("androidx.media3:media3-exoplayer-dash:1.5.1") // IPTV DASH .mpd (Apache-2.0)
    implementation("androidx.media3:media3-extractor:1.5.1") // MKV/WebM/AVI/MP4/MOV y subtítulos SRT/VTT (Apache-2.0)
    // Chromecast Cast SDK (gratis, receptor por defecto) + botón Cast
    "normalImplementation"("com.google.android.gms:play-services-cast-framework:21.5.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    implementation("androidx.media3:media3-datasource:1.5.1") // cabeceras OAuth solo al proveedor (Apache-2.0)
    // Google Identity Services: autorización oficial Drive sin contraseña en la app
    "normalImplementation"("com.google.android.gms:play-services-auth:21.2.0")
}

// El CI actual (sin scope workflow para actualizarlo) verifica y sube
// outputs/apk/debug/app-debug.apk; con flavors el normal sale en
// outputs/apk/normal/debug/. Copiarlo a la ruta esperada tras assembleDebug.
tasks.register<Copy>("copiarApkNormalDebug") {
    dependsOn("assembleNormalDebug")
    from(layout.buildDirectory.file("outputs/apk/normal/debug/app-normal-debug.apk"))
    into(layout.buildDirectory.dir("outputs/apk/debug"))
    rename { "app-debug.apk" }
}
tasks.configureEach {
    if (name == "assembleDebug") finalizedBy("copiarApkNormalDebug")
}

// Diagnóstico CI: el log completo no es accesible sin admin; emitir la
// causa del fallo como anotación de GitHub para poder leerla por API.
val tmfBuildDir = layout.buildDirectory.get().asFile
gradle.buildFinished {
    var f: Throwable? = failure
    var nivel = 0
    while (f != null && nivel < 6) {
        val msg = (f.message ?: f.javaClass.name).replace("\n", "%0A").take(1500)
        println("::error::BUILDFAIL[$nivel] $msg")
        f = f.cause
        nivel++
    }
    if (failure != null) {
        val bd = tmfBuildDir
        listOf(bd, java.io.File(System.getProperty("user.home"), ".kotlin"),
            java.io.File(System.getProperty("user.home"), ".gradle/kotlin"))
            .filter { it.exists() }.forEach { root -> root.walkTopDown().maxDepth(6)
            .filter { it.isFile && (it.name.contains("error", true) || it.extension == "log") && it.length() in 1..200000 }
            .take(5).forEach { file ->
                val txt = file.readText().replace("\n", "%0A").take(1800)
                println("::error::KOTLINLOG ${file.name} $txt")
            } }
    }
}
