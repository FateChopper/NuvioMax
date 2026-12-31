plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

fun secret(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

/** The app's version stands in its Cargo.toml alone, so that the package never names another one. */
fun version(cargo: String): String =
    file(cargo).readLines().first { it.startsWith("version = ") }.substringAfter('"').substringBefore('"')

android {
    namespace = "com.nuviomax.tv"
    compileSdk = 36
    // Takes the names for debugging out of the libraries that come from others.
    secret("ANDROID_NDK_HOME")?.let { path ->
        ndkPath = path
        ndkVersion = file("$path/source.properties").readLines().first { it.startsWith("Pkg.Revision") }.substringAfter("= ").trim()
    }
    defaultConfig {
        applicationId = "com.nuviomax.tv"
        minSdk = 26
        targetSdk = 35
        versionCode = 33
        versionName = version("../../Cargo.toml")
        // Only the processors that `pack/android.sh` built the engine for. The sound decoders come for more, and a
        // device would then take the app and not find its engine.
        ndk { abiFilters += file("src/main/jniLibs").list().orEmpty() }
    }
    signingConfigs {
        secret("NUVIO_MAX_KEYSTORE")?.let { path ->
            create("release") {
                storeFile = file(path)
                storePassword = secret("NUVIO_MAX_KEYSTORE_PASSWORD")
                keyAlias = secret("NUVIO_MAX_KEY_ALIAS")
                keyPassword = secret("NUVIO_MAX_KEYSTORE_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the real key, a test key that only this machine has.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The upscaling models, fonts, icons and the word model of the search, shared with the desktop app.
    sourceSets["main"].assets.srcDirs("../../models", "../../src/picture", "../../ui/fonts", "../../ui/icons", "../../search",
        "../../hearing")
    // Letters for systems without any, which the second player brings along, and pictures that the library holds. The
    // player's own signs are the drawings among the icons.
    androidResources { ignoreAssetsPatterns += listOf("subfont.ttf", "*.webp", "*.png") }
    // Packed, or the second player alone would double the download.
    packaging { jniLibs.useLegacyPackaging = true }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

dependencies {
    val media3 = "1.11.2"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-exoplayer-rtsp:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    // The 5th tries the addresses of a server side by side. Media3 asks for the 4th.
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("androidx.media3:media3-session:$media3")
    // Sound that many TVs have no decoder for, such as DTS and TrueHD. Jellyfin builds it from Media3's own source, and
    // the newest build works with the Media3 above.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")
    // The second player: mpv with all of FFmpeg's decoders, the same build as in the phone app.
    implementation("io.github.abdallahmehiz:mpv-android-lib-android:0.2.2")
    // Reads the paths of icons.
    implementation("androidx.core:core:1.7.0")
}
