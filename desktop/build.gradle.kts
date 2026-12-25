import java.security.MessageDigest
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.1.21"
    kotlin("plugin.serialization") version "2.1.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21"
    id("org.jetbrains.compose") version "1.8.2"
}

/** The Windows app's own version, apart from the Android one. Released as "windows-v<version>". */
val appVersion = "0.2.0"
val appDir = file("../app/src/main")

/** Code shared with the Android app, compiled from where it is: playlists, guide and quality names behave the same in both. */
val sharedFiles = listOf(
    "data/model/Models.kt",
    "data/source/PlaylistSource.kt", "data/source/StreamHeaders.kt", "data/source/ServerZone.kt", "data/source/Drm.kt",
    "data/source/M3uParser.kt", "data/source/M3uSource.kt", "data/source/XtreamApi.kt", "data/source/XtreamSource.kt",
    "data/epg/XmltvParser.kt", "data/epg/NameNormaliser.kt", "data/epg/BuiltinRule.kt",
    "data/net/LenientTls.kt", "data/security/Secrets.kt", "ui/vod/VodVersions.kt",
    "data/source/CatchUp.kt", "data/source/M3uCatchUp.kt", "recording/StreamCapture.kt", "recording/HlsPlaylist.kt", "recording/RecordingNames.kt",
    "data/sports/Espn.kt", "data/sports/CompetitionNames.kt", "data/sports/GuideSports.kt",
).map { "org/imdtv/iptvtv/$it" }

/** The few Android names the shared code mentions, R.string among them, come from src/shims and from here. */
val sharedNames = tasks.register("sharedNames") {
    val res = appDir.resolve("res/values"); val out = layout.buildDirectory.dir("generated/names")
    inputs.dir(res); outputs.dir(out); inputs.property("version", appVersion)
    doLast {
        val names = res.listFiles()!!.filter { it.name.startsWith("strings") }
            .flatMap { Regex("<string name=\"(\\w+)\"").findAll(it.readText()).map { m -> m.groupValues[1] } }.distinct().sorted()
        val dir = out.get().asFile.apply { mkdirs() }
        dir.resolve("R.kt").writeText("package org.imdtv.iptvtv\n\nobject R { object string {\n" + names.withIndex().joinToString("") { (i, n) -> "    const val `$n` = ${i + 1}\n" } + "} }\n")
        dir.resolve("BuildConfig.kt").writeText("package org.imdtv.iptvtv\n\nobject BuildConfig { const val VERSION_NAME = \"$appVersion\" }\n")
        dir.resolve("Build.kt").writeText("package tv.ghostcable.desktop\n\nconst val VERSION = \"$appVersion\"\n")
    }
}

sourceSets.main {
    kotlin.srcDirs("src/shims/kotlin", sharedNames)
    kotlin.srcDir(appDir.resolve("java")).include { f -> !f.file.startsWith(appDir) || f.isDirectory || sharedFiles.any { f.file.invariantSeparatorsPath.endsWith(it) } }
}
tasks.processResources {
    from(appDir.resolve("res/font/inter.ttf")); from("../art/mark.png"); from(appDir.resolve("assets/sports_teams.txt")); from("../LICENSE"); from("../NOTICE")
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.2.0")
    implementation("net.sf.kxml:kxml2:2.3.0")
    implementation("uk.co.caprica:vlcj:4.8.3") // GPL-3.0, as this app is
    implementation("net.java.dev.jna:jna-platform:5.14.0") // Windows' own encryption for saved logins
    testImplementation(kotlin("test-junit"))
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

/** VideoLAN's own Windows build of VLC's engine, bundled so users needn't install VLC. */
val vlcVersion = "3.0.24"
val vlc = tasks.register("vlc") {
    val out = layout.buildDirectory.dir("vlc/windows-x64/vlc"); val pkg = layout.buildDirectory.file("vlc-$vlcVersion.nupkg")
    inputs.property("version", vlcVersion); outputs.dir(out)
    doLast {
        val file = pkg.get().asFile.apply { parentFile.mkdirs() }
        ant.withGroovyBuilder { "get"("src" to "https://api.nuget.org/v3-flatcontainer/videolan.libvlc.windows/$vlcVersion/videolan.libvlc.windows.$vlcVersion.nupkg", "dest" to file) }
        val sha = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { b -> "%02x".format(b) }
        check(sha == "3da3f37ee2b2b10e5c788d830a3b513658c36521ea1b0f966ed86eb69f41ef3c") { "Unexpected VLC download: $sha" }
        project.sync { from(project.zipTree(file)) { include("build/x64/**"); exclude("**/*.lib", "**/include/**", "**/lua/**"); eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(2).toTypedArray()) }; includeEmptyDirs = false }; into(out) }
    }
}

compose.desktop.application {
    mainClass = "tv.ghostcable.desktop.MainKt"
    jvmArgs += listOf("-Xmx2g", "-XX:+UseG1GC", "-Dfile.encoding=UTF-8")
    buildTypes.release.proguard.isEnabled.set(false)
    nativeDistributions {
        targetFormats(TargetFormat.Exe)
        packageName = "Ghost Cable TV"
        packageVersion = appVersion
        description = "IPTV player"; vendor = "Ghost Cable TV"
        licenseFile.set(file("../LICENSE"))
        modules("java.naming", "java.logging", "java.management", "java.instrument", "jdk.unsupported", "jdk.crypto.ec", "jdk.accessibility")
        appResourcesRootDir.set(layout.buildDirectory.dir("vlc"))
        windows {
            iconFile.set(file("icon.ico"))
            menu = true; shortcut = true; dirChooser = true; perUserInstall = true; menuGroup = "Ghost Cable TV"
            upgradeUuid = "6f0f6f2e-58f1-4b0b-9a43-2f4d5a0b7c11" // never change: a new version replaces the installed one by it
        }
    }
}
afterEvaluate { tasks.named("prepareAppResources") { if (System.getProperty("os.name").startsWith("Windows")) dependsOn(vlc) } }
