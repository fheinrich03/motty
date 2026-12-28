// Kotlin support is built into AGP 9, so there is no kotlin-android plugin.
// Declaring the Compose compiler plugin here aligns the Kotlin Gradle Plugin to its version.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
