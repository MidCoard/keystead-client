import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.testing.Test

plugins {
    kotlin("jvm") version "2.4.10"
    id("org.jetbrains.compose") version "1.10.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10"
}

group = "top.focess"
version = "1.2.2"

val isMacHost = System.getProperty("os.name").lowercase().contains("mac")
val isWindowsHost = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
val windowsAwtFontConfig = layout.buildDirectory.file("app-resources/windows/awt-fontconfig.properties")
val windowsJavaLauncher = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(25))
}
val prepareWindowsAwtFontConfig = tasks.register("prepareWindowsAwtFontConfig") {
    onlyIf { isWindowsHost }
    val source = windowsJavaLauncher.map { it.metadata.installationPath.file("lib/fontconfig.properties.src") }
    if (isWindowsHost) inputs.file(source)
    outputs.file(windowsAwtFontConfig)
    doLast {
        // JDK 25's default UTF-8 AWT sequence omits Chinese, even on zh_CN Windows.
        // Extend the JDK configuration, preserving its other fonts and locale mappings.
        val original = source.get().asFile.readText()
        val defaultSequence = "sequence.allfonts=alphabetic/default,dingbats,symbol"
        check(defaultSequence in original) { "Review the Windows JDK font configuration before packaging" }
        val target = windowsAwtFontConfig.get().asFile
        target.parentFile.mkdirs()
        target.writeText(original.replace(defaultSequence, "sequence.allfonts=alphabetic/default,chinese-ms936,dingbats,symbol"))
    }
}
val macTouchIdHelper = layout.buildDirectory.file("app-resources/macos/keystead-mac-secure-store")
val unsignedMacTouchIdHelper = layout.buildDirectory.file("tmp/mac-touch-id/keystead-mac-secure-store")
val macDmgFile = layout.buildDirectory.file("compose/binaries/main/dmg/Keystead-${project.version}.dmg")
val compileMacTouchIdHelperBinary =
    tasks.register<Exec>("compileMacTouchIdHelperBinary") {
        onlyIf { isMacHost }
        val source = layout.projectDirectory.file("src/main/swift/KeysteadMacSecureStore.swift")
        val infoPlist = layout.projectDirectory.file("src/main/swift/KeysteadMacSecureStore-Info.plist")
        inputs.file(source)
        inputs.file(infoPlist)
        outputs.file(unsignedMacTouchIdHelper)
        doFirst { unsignedMacTouchIdHelper.get().asFile.parentFile.mkdirs() }
        commandLine(
            "xcrun",
            "swiftc",
            "-O",
            "-framework",
            "LocalAuthentication",
            "-framework",
            "Security",
            "-framework",
            "CryptoKit",
            "-Xlinker",
            "-sectcreate",
            "-Xlinker",
            "__TEXT",
            "-Xlinker",
            "__info_plist",
            "-Xlinker",
            infoPlist.asFile.absolutePath,
            source.asFile.absolutePath,
            "-o",
            unsignedMacTouchIdHelper.get().asFile.absolutePath,
        )
    }
val compileMacTouchIdHelper =
    tasks.register<Exec>("compileMacTouchIdHelper") {
        onlyIf { isMacHost }
        dependsOn(compileMacTouchIdHelperBinary)
        val reuse = providers.environmentVariable("KEYSTEAD_MAC_HELPER").orElse("")
        val script = layout.projectDirectory.file("scripts/prepare-mac-helper.sh")
        inputs.file(unsignedMacTouchIdHelper)
        inputs.files(script, "src/main/swift/KeysteadMacSecureStore.swift", "src/main/swift/KeysteadMacSecureStore-Info.plist")
        inputs.property("reuse", reuse)
        if (reuse.get() !in listOf("", "release")) inputs.file(reuse.get())
        outputs.file(macTouchIdHelper)
        commandLine(
            "/bin/bash", script.asFile.absolutePath,
            unsignedMacTouchIdHelper.get().asFile.absolutePath,
            macTouchIdHelper.get().asFile.absolutePath,
            reuse.get(),
        )
    }

val quickAccessHelper = layout.buildDirectory.file("app-resources/macos/keystead-quick-access")
val compileQuickAccessHelper = tasks.register<Exec>("compileQuickAccessHelper") {
    onlyIf { isMacHost }
    val source = layout.projectDirectory.file("src/main/swift/KeysteadQuickAccess.swift")
    inputs.file(source)
    outputs.file(quickAccessHelper)
    doFirst { quickAccessHelper.get().asFile.parentFile.mkdirs() }
    commandLine("xcrun", "swiftc", "-O", source.asFile.absolutePath, "-o", quickAccessHelper.get().asFile.absolutePath)
}

val fixMacDmgVolumeIcon =
    tasks.register<Exec>("fixMacDmgVolumeIcon") {
        onlyIf { isMacHost }
        val brandIcon = layout.projectDirectory.file("src/main/resources/keystead-icon.icns")
        val iconScript = layout.projectDirectory.file("scripts/set-macos-dmg-icon.sh")
        inputs.file(brandIcon)
        inputs.file(iconScript)
        outputs.upToDateWhen { false }
        commandLine(
            "bash",
            iconScript.asFile.absolutePath,
            macDmgFile.get().asFile.absolutePath,
            brandIcon.asFile.absolutePath,
        )
    }

tasks.configureEach {
    if (name in listOf("prepareAppResources", "prepareReleaseAppResources", "run", "runRelease")) {
        dependsOn(compileMacTouchIdHelper, compileQuickAccessHelper)
    }
    if (isWindowsHost && name in listOf("prepareAppResources", "prepareReleaseAppResources", "run", "runRelease", "test")) {
        dependsOn(prepareWindowsAwtFontConfig)
    }
    if (isWindowsHost && this is JavaExec && name in listOf("run", "runRelease")) {
        doFirst { jvmArgs("-Dsun.awt.fontconfig=${windowsAwtFontConfig.get().asFile.absolutePath}") }
    }
    if (name == "packageDmg") finalizedBy(fixMacDmgVolumeIcon)
    if (name == "createDistributable" && isMacHost) {
        inputs.file(macTouchIdHelper)
        inputs.file(quickAccessHelper)
        doLast {
            val packagedHelper =
                layout.buildDirectory
                    .file("compose/binaries/main/app/Keystead.app/Contents/app/resources/keystead-mac-secure-store")
                    .get()
                    .asFile
            check(packagedHelper.readBytes().contentEquals(macTouchIdHelper.get().asFile.readBytes())) {
                "Packaging changed the macOS Keychain helper signature"
            }
            val shortcut = packagedHelper.resolveSibling("keystead-quick-access")
            check(shortcut.isFile && shortcut.setExecutable(true, false) && shortcut.canExecute())
            check(packagedHelper.isFile && packagedHelper.setExecutable(true, false) && packagedHelper.canExecute()) {
                "Packaged macOS Touch ID helper is missing or not executable"
            }
        }
    }
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_24)
    }
}

// An isolated historical writer for protocol compatibility tests; never bundled with the app.
val legacySyncCore = configurations.create("legacySyncCore") {
    isCanBeConsumed = false
    isTransitive = false
    resolutionStrategy.useGlobalDependencySubstitutionRules = false
}

dependencies {
    add(legacySyncCore.name, "top.focess:keystead-core:0.5.3")
    implementation("top.focess:keystead-core:0.5.4")
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.components:components-resources:1.10.0")
    implementation("org.jetbrains.compose.material3:material3:1.9.0")
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("net.java.dev.jna:jna-platform:5.19.0")
    testImplementation(kotlin("test"))
}

compose.resources {
    packageOfResClass = "top.focess.keystead.client.generated.resources"
}

tasks.test {
    if (isWindowsHost) {
        inputs.file(windowsAwtFontConfig)
        systemProperty("keystead.test.awtFontConfig", windowsAwtFontConfig.get().asFile.absolutePath)
    }
    doFirst {
        systemProperty("keystead.legacyCoreJar", legacySyncCore.singleFile.absolutePath)
    }
    useJUnitPlatform()
    // keystead-core runs on the classpath here; its fail-closed native locked memory
    // requires native access to be granted to the unnamed module.
    jvmArgs(
        "--enable-native-access=ALL-UNNAMED",
        // Tink 1.22 currently brings Protobuf, which still uses the JDK's deprecated
        // sun.misc.Unsafe memory helpers. JDK 25 supports explicitly allowing the
        // current behavior; remove this once Protobuf no longer makes that call.
        "--sun-misc-unsafe-memory-access=allow",
    )
    if (isMacHost) {
        dependsOn(compileMacTouchIdHelper)
        systemProperty("keystead.mac.touch-id.helper", macTouchIdHelper.get().asFile.absolutePath)
    }
}

tasks.register<Test>("liveServerVaultSmoke") {
    group = "verification"
    description =
        "Runs the real two-device encrypted-vault round trip against a live Keystead Server."
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform()
    include("**/LiveTwoClientVaultFlowTest.class")
    include("**/LiveReviewFixesTest.class")
    include("**/LiveSyncConvergenceTest.class")
    outputs.upToDateWhen { false }
    environment(
        "KEYSTEAD_LIVE_TEST_URL",
        providers.gradleProperty("keysteadSmokeServerUrl")
            .orElse(providers.environmentVariable("KEYSTEAD_LIVE_TEST_URL"))
            .orElse("http://127.0.0.1:22144")
            .get(),
    )
    jvmArgs(
        "--enable-native-access=ALL-UNNAMED",
        "--sun-misc-unsafe-memory-access=allow",
    )
    shouldRunAfter(tasks.test)
}

compose.desktop {
    application {
        mainClass = "top.focess.keystead.client.MainKt"
        jvmArgs += "--sun-misc-unsafe-memory-access=allow"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Dmg)
            packageName = "Keystead"
            appResourcesRootDir.set(layout.buildDirectory.dir("app-resources"))
            // The packaged image is produced with jlink. HttpClient is loaded by
            // the server clients at runtime, so static module discovery does not
            // reliably include it in the minimized JRE.
            modules("java.net.http", "jdk.httpserver")
            // Installer version mirrors the project release version. Bump per release.
            // macOS DMG requires MAJOR > 0; the project is now 1.x so Dmg is built.
            packageVersion = project.version.toString()
            // keystead-core's fail-closed native locked memory requires native access
            // to be granted to the unnamed module. Without this the packaged launcher
            // (Msi/Dmg/Deb) crashes with NativeMemoryUnavailableException on the first
            // secret operation, exactly as the test JVM did before tasks.test set it.
            jvmArgs +=
                listOf(
                    "--enable-native-access=ALL-UNNAMED",
                    "--sun-misc-unsafe-memory-access=allow",
                )
            if (isWindowsHost) {
                // jpackage expands APPDIR at launch, so portable copies remain relocatable.
                jvmArgs += "-Dsun.awt.fontconfig=\$APPDIR/resources/awt-fontconfig.properties"
            }
            windows {
                iconFile.set(project.file("src/main/resources/keystead-icon.ico"))
            }
            macOS {
                iconFile.set(project.file("src/main/resources/keystead-icon.icns"))
            }
            linux {
                iconFile.set(project.file("src/main/resources/keystead-icon.png"))
            }
        }
    }
}
