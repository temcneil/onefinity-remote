import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.toddshop.onefinity"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.toddshop.onefinity"
        minSdk = 31
        targetSdk = 36
        // Bump both for every build given to Todd: versionCode = major*10000 + minor*100 + patch.
        versionCode = 10701
        versionName = "1.7.1"
        // Pixel 8 Pro is arm64; keeps the VLC native libraries from bloating the APK.
        ndk { abiFilters += "arm64-v8a" }
    }

    // Permanent signing key, kept on Todd's PC outside the repo (%USERPROFILE%\.onefinity-signing). Every build Todd
    // installs must be signed with it, or Android refuses to update over the installed app.
    val signingProps = Properties().apply {
        val f = File(System.getProperty("user.home"), ".onefinity-signing/keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    signingConfigs {
        if (signingProps.getProperty("storeFile") != null) create("todd") {
            storeFile = File(signingProps.getProperty("storeFile"))
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("todd")
        }
        debug {
            // Debug builds also run on an x86_64 emulator (README screenshots); release stays arm64-only.
            ndk { abiFilters += "x86_64" }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Controller client, machine state and toolpath parsing are shared with the Windows app (desktop/).
    sourceSets {
        getByName("main") {
            kotlin.srcDir("../shared/src/main/kotlin")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.datastore:datastore-preferences:1.3.0")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")

    // Tapo live view: VLC copes with the camera's irregular RTP timestamps far better than ExoPlayer.
    implementation("org.videolan.android:libvlc-all:3.7.8")

    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
}
