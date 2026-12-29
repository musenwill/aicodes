// AGP 9 compiles Kotlin through its built-in Kotlin support and uses whichever
// Kotlin Gradle Plugin (KGP) it finds on the build classpath. Its bundled
// default predates the JDK used here, so pin a current KGP; keep this in sync
// with the compose compiler plugin version in gradle/libs.versions.toml.
buildscript {
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
