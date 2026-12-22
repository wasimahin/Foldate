import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing: keystore.properties next to settings.gradle.kts (local, never committed) or FOLDATE_* environment
// variables (CI). Without either, release builds fall back to the debug key so they still install for testing.
val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signingValue(key: String, env: String): String? = signing.getProperty(key) ?: System.getenv(env)
val releaseStore: String? = signingValue("storeFile", "FOLDATE_KEYSTORE")

android {
    namespace = "app.foldate"
    // Compose 1.13 needs the Android 17 QPR platform (37.1+). targetSdk stays 37.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.foldate"
        minSdk = 34
        targetSdk = 37
        versionCode = 14
        versionName = "0.5.0-beta.5.1"
        buildConfigField("boolean", "BRIDGE", "false")
        buildConfigField("String", "UPDATE_REPO", "\"wasimahin/Foldate\"")
    }

    signingConfigs {
        if (releaseStore != null) {
            create("release") {
                storeFile = file(releaseStore)
                storePassword = signingValue("storePassword", "FOLDATE_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "FOLDATE_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "FOLDATE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // Installs beside the published app (its own name, data and update check off), so a phone can test both.
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("String", "UPDATE_REPO", "\"\"")
        }
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Release plus loopback network access, so live mode can reach tools/bridge/foldate_bridge.py on a Mac
        // through `adb reverse`. For testing on a phone over USB only; never published.
        create("bridge") {
            initWith(getByName("release"))
            buildConfigField("boolean", "BRIDGE", "true")
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.window)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.hiddenapibypass)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    // Android's org.json is a stub in local unit tests; the real one parses the release list.
    testImplementation(libs.org.json)
}
