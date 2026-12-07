import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.kover)
}

kotlin {
    jvmToolchain(25)
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.shared)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        getByName("desktopMain").dependencies {
            implementation(libs.compose.desktop)
            implementation(libs.kotlinx.coroutines.swing)
        }
        getByName("desktopTest").dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.compose.ui.test)
            implementation(libs.compose.ui.test.junit4)
            implementation(compose.desktop.currentOs)
        }
    }
}

ktlint {
    version.set(
        libs.versions.ktlint.cli
            .get(),
    )
    android.set(false)
    outputToConsole.set(true)
    ignoreFailures.set(false)
    filter {
        exclude("**/generated/**")
    }
}

dependencies {
    ktlintRuleset(libs.compose.rules.ktlint)
}

val jdk25Home =
    extensions
        .getByType<JavaToolchainService>()
        .launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
        .get()
        .metadata.installationPath.asFile.absolutePath

compose.desktop {
    application {
        javaHome = jdk25Home
        mainClass = "dev.kokako.MainKt"
        jvmArgs(
            "-Dapple.awt.application.name=Kokako",
            "-Dapple.laf.useScreenMenuBar=true",
            "-Dskiko.rendering.macos.metalSynchronousLiveResize=true",
            "--enable-native-access=ALL-UNNAMED",
        )

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Deb, TargetFormat.AppImage)
            packageName = "Kokako"
            packageVersion = "1.0.0"
            description = "Cross-platform HTTP/HTTPS proxy, mock workbench, and mobile testing studio"
            vendor = "Kokako Contributors"
            copyright = "Copyright (c) 2026 Kokako Contributors (MIT License)"
            modules(
                "java.desktop",
                "java.instrument",
                "java.logging",
                "java.management",
                "java.naming",
                "java.net.http",
                "java.prefs",
                "java.scripting",
                "java.security.jgss",
                "java.security.sasl",
                "java.sql",
                "java.xml",
                "jdk.accessibility",
                "jdk.charsets",
                "jdk.crypto.cryptoki",
                "jdk.crypto.ec",
                "jdk.dynalink",
                "jdk.jfr",
                "jdk.localedata",
                "jdk.naming.dns",
                "jdk.unsupported",
                "jdk.unsupported.desktop",
                "jdk.zipfs",
            )

            macOS {
                bundleID = "dev.kokako.app"
                packageVersion = "1.0.0"
                dmgPackageVersion = "1.0.0"
                iconFile.set(rootProject.file("packaging/icons/kokako.icns"))
            }

            linux {
                packageVersion = "0.4.0"
                debPackageVersion = "0.4.0"
                menuGroup = "Development"
                shortcut = true
                iconFile.set(rootProject.file("packaging/icons/kokako.png"))
            }
        }
    }
}
