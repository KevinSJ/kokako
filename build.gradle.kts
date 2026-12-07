plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.jetbrains.compose) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.kover)
}

allprojects {
    group = "dev.kokako"
    version = "0.4.0"
}

dependencies {
    kover(project(":shared"))
    kover(project(":composeApp"))
}
