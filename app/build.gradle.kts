import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "org.imdtv.iptvtv"
    compileSdk = 35
    // Two newer libraries each carry this OSGi manifest: unused at runtime.
    packaging {
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        // Packed in the APK: libmpv would make it some 40 MB larger to download otherwise.
        jniLibs.useLegacyPackaging = true
        // libmpv (25 MB per kind of processor) only for ARM, which TV boxes, sticks and phones have; -PmpvEverywhere for an emulator.
        if (!providers.gradleProperty("mpvEverywhere").isPresent) for (abi in listOf("x86", "x86_64"))
            for (lib in listOf("mpv", "player", "avcodec", "avdevice", "avfilter", "avformat", "avutil", "postproc", "swresample", "swscale", "c++_shared")) jniLibs.excludes += "lib/$abi/lib$lib.so"
    }

    defaultConfig {
        // Its own id, so it installs beside the app it is based on. Never change it once people have installed the app.
        applicationId = "io.github.ghostcabletv"
        // 25: Fire Stick 4K 1st gen (Fire OS 6 = Android 7.1) said "problem parsing the package" at 26 (#30).
        minSdk = 25
        targetSdk = 35
        versionCode = 24
        versionName = "1.15.2"
        // The TMDB key everyone uses unless they override it: from the TMDB_KEY secret on GitHub, never in the code. Empty = users need their own.
        buildConfigField("String", "TMDB_KEY", "\"${providers.environmentVariable("TMDB_KEY").getOrElse("").filter { it.isLetterOrDigit() || it in "._-" }}\"")
        buildConfigField("String", "UPDATE_REPO", "\"${providers.gradleProperty("updateRepo").getOrElse("")}\"")
    }

    // Release key, kept outside the repo: ~/.config/ghost-cable-tv/keystore.properties (storeFile, storePassword, keyAlias,
    // keyPassword), or the file named by the IPTV_KEYSTORE_PROPERTIES environment variable. Without it, release builds
    // are signed with the debug key so anyone can build; those can't update an install signed with the release key.
    val keystoreProps = File(System.getenv("IPTV_KEYSTORE_PROPERTIES")
        ?: "${System.getProperty("user.home")}/.config/ghost-cable-tv/keystore.properties")
    val releaseKey = if (keystoreProps.isFile) Properties().apply { keystoreProps.inputStream().use(::load) } else null
    signingConfigs {
        if (releaseKey != null) create("release") {
            storeFile = file(releaseKey.getProperty("storeFile"))
            storePassword = releaseKey.getProperty("storePassword")
            keyAlias = releaseKey.getProperty("keyAlias")
            keyPassword = releaseKey.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // TV testing only (assembleTvTest): release without R8, ~minutes instead of ~30. Same id and key, so install -r works over a release.
        // Never shipped: real releases and testers' APKs stay assembleRelease.
        create("tvTest") {
            initWith(getByName("release"))
            isMinifyEnabled = false
            isShrinkResources = false
            matchingFallbacks += "release"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true // java.time on Android 7.1
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // All 1,200 run in one process; Gradle's own 512 MB runs out near the end.
        unitTests.all { it.maxHeapSize = "2g" }
        // The log on GitHub is all there is to see of a failure there.
        unitTests.all { it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }
    sourceSets {
        // Robolectric only sees merged app assets, not test assets; debug-only so release ships without them.
        getByName("debug").assets.srcDir("$projectDir/schemas")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.3")
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.tv.material)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime)
    implementation(libs.coroutines.android)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.datastore.preferences)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.dash) // DASH (.mpd) streams: iptv-org's BBC channels and some providers
    implementation(libs.media3.ui)
    implementation(libs.media3.ffmpeg)
    implementation(libs.libmpv) // the second engine, for what ExoPlayer can't play. 1.x needs a newer Kotlin than this project has
    implementation(libs.work.runtime)
    implementation(libs.coil.compose)
    implementation(libs.smbj) // recordings on a network share
    implementation(libs.zxing.core) // QR code for the log page

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.room.testing)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test) // touch gesture tests (Robolectric)
    debugImplementation(libs.compose.ui.test.manifest)
}
