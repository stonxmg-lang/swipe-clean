plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.stonx.swipeclean"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.stonx.swipeclean"
        minSdk = 30
        targetSdk = 35
        versionCode = 100 + (System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 0)
        versionName = "2." + (System.getenv("GITHUB_RUN_NUMBER") ?: "dev")
        // The downloader ships native python/ffmpeg; 64-bit ARM only keeps the APK smaller.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    packaging {
        // python/ffmpeg/qjs must be extracted to disk so they can be executed.
        jniLibs { useLegacyPackaging = true }
    }

    // One fixed key, so every build from GitHub can update the installed app.
    signingConfigs {
        create("farz") {
            storeFile = file("farz.keystore")
            storePassword = "farz1234"
            keyAlias = "farz"
            keyPassword = "farz1234"
        }
    }
    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("farz")
            // Drops library code Farz never uses (about 28 MB off every download and update).
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("farz")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.5")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    // Downloader engine (yt-dlp + ffmpeg), from the Stown app
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    // Watch room web server (formerly the Node server on Termux)
    implementation("org.nanohttpd:nanohttpd-websocket:2.3.1")
}
