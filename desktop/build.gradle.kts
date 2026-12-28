import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.5.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
}

// Bump for every build given to Todd. Windows installers need MAJOR.MINOR.BUILD.
val appVersion = "1.8.2"

kotlin {
    jvmToolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
        vendor.set(JvmVendorSpec.ADOPTIUM)
    }
}

// Generated BuildInfo.kt so the app can show its version in Settings.
val generateBuildInfo by tasks.registering {
    val out = layout.buildDirectory.dir("generated/buildinfo")
    val version = appVersion
    inputs.property("version", version)
    outputs.dir(out)
    doLast {
        val f = out.get().file("com/toddshop/onefinity/desktop/BuildInfo.kt").asFile
        f.parentFile.mkdirs()
        f.writeText(
            "package com.toddshop.onefinity.desktop\n\nobject BuildInfo {\n    const val VERSION = \"$version\"\n}\n"
        )
    }
}

sourceSets {
    main {
        // Controller client, machine state and toolpath parsing are shared with the Android app.
        kotlin.srcDir("../shared/src/main/kotlin")
        kotlin.srcDir(generateBuildInfo)
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(platform("org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.11.0"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // Tapo live view through libVLC (VLC 3.x).
    implementation("uk.co.caprica:vlcj:4.12.1")
    // Windows DPAPI for the camera password.
    implementation("net.java.dev.jna:jna-platform:5.19.1")
}

// Bundle VLC's runtime (libvlc + plugins) from the local VLC install, so the installed app needs no separate VLC.
val vlcInstall = file("C:/Program Files/VideoLAN/VLC")
val copyVlc by tasks.registering(Sync::class) {
    from(vlcInstall) {
        include("libvlc.dll", "libvlccore.dll", "plugins/**")
        // Not needed for an RTSP live view: VLC's own UI, scripting, visualisations and the Blu-ray Java jars.
        exclude("plugins/gui/**", "plugins/lua/**", "plugins/visualization/**", "plugins/**/*.jar", "plugins/plugins.dat")
    }
    into(layout.buildDirectory.dir("app-resources/windows/vlc"))
}

compose.desktop {
    application {
        mainClass = "com.toddshop.onefinity.desktop.MainKt"
        javaHome = javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
            vendor.set(JvmVendorSpec.ADOPTIUM)
        }.get().metadata.installationPath.asFile.absolutePath
        jvmArgs += listOf("-Xmx1536m")

        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Onefinity Remote"
            packageVersion = appVersion
            description = "Monitor and control for the Onefinity CNC"
            vendor = "toddshop"
            includeAllModules = true
            appResourcesRootDir.set(layout.buildDirectory.dir("app-resources"))
            windows {
                iconFile.set(project.file("icon.ico"))
                menuGroup = "Onefinity Remote"
                shortcut = true
                perUserInstall = true
                dirChooser = true
                // Keep this fixed so new versions upgrade the installed one in place.
                upgradeUuid = "6d0f6a8e-3b0c-4c7e-9a52-1f0c2e7b9d41"
            }
        }
    }
}

tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copyVlc) }

// jpackage's JpFindRelatedProducts custom action breaks upgrades of this per-user install: its MsiEnumRelatedProducts
// call fails (error 87) and it then wipes JP_UPGRADABLE_FOUND / MIGRATE, so older versions stay in Add/Remove Programs.
// fix-msi-upgrade.ps1 removes it from every MSI we build; the build fails if it can't (e.g. a jpackage change).
val fixMsiScript = file("fix-msi-upgrade.ps1")
tasks.matching { it.name == "packageMsi" || it.name == "packageReleaseMsi" }.configureEach {
    doLast {
        val dir = outputs.files.files.firstOrNull { it.isDirectory } ?: error("No output folder for $name")
        val msi = dir.walkTopDown().filter { it.extension == "msi" && it.name.contains(appVersion) }.toList()
            .singleOrNull() ?: error("Expected one $appVersion .msi in $dir")
        val proc = ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
            fixMsiScript.absolutePath, msi.absolutePath).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        logger.lifecycle(out.trim())
        if (proc.waitFor() != 0) error("fix-msi-upgrade.ps1 failed for $msi")
    }
}

// Developer check: render the dashboard off-screen to PNGs (read-only; no window).
tasks.register<JavaExec>("snapshot") {
    dependsOn("classes")
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.toddshop.onefinity.desktop.SnapshotKt")
    args = (project.findProperty("snapArgs") as String? ?: "build").split(" ")
    // -Psnaphost=127.0.0.1:8080: use that controller with default settings, never the saved ones (fake-controller.js).
    (project.findProperty("snaphost") as String?)?.let { systemProperty("snap.host", it) }
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(21))
        vendor.set(JvmVendorSpec.ADOPTIUM)
    })
}
