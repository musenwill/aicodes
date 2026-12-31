import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// Release signing is configured from keystore.properties (never committed;
// `make apk` creates it on first use). Without it, the release build falls
// back to the debug key so that assembleRelease always yields an installable APK.
val keystoreProperties = rootProject.file("keystore.properties")

android {
    namespace = "io.github.musenwill.pedesis"
    // Current AndroidX releases require compiling against API 37.2; the
    // targetSdk stays one major version behind so no new runtime behaviors
    // are opted into unreviewed.
    compileSdk = libs.versions.compileSdk.get().toInt()
    compileSdkMinor = libs.versions.compileSdkMinor.get().toInt()

    defaultConfig {
        applicationId = "io.github.musenwill.pedesis"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 3
        versionName = "0.2.0"
    }

    signingConfigs {
        if (keystoreProperties.exists()) {
            val props = Properties()
            keystoreProperties.inputStream().use { props.load(it) }
            create("release") {
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // The whole game logic lives in core/ as plain Kotlin; only the thin
    // Android layer (Activity, custom View, SoundPool) needs AndroidX.
    implementation(libs.androidx.core.ktx)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
}

// Robolectric loads a native runtime; JDK 22+ prints a warning on every run
// unless native access is enabled explicitly. Older JDKs do not know the flag.
tasks.withType<Test>().configureEach {
    if (JavaVersion.current() >= JavaVersion.VERSION_22) {
        jvmArgs("--enable-native-access=ALL-UNNAMED")
    }
    // Robolectric fetches its Android runtime jars itself; keep that on the same mirror as the rest.
    systemProperty("robolectric.dependency.repo.url", "https://maven.aliyun.com/repository/public")
}
