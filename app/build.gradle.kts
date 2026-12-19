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
        versionCode = 6
        versionName = "0.5.0"
    }

    buildTypes {
        release {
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
}
