import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing: keystore.properties next to settings.gradle.kts (local, never committed). Without it, release builds
// fall back to the debug key so they still install for testing. GitHub's releases are built with -Pfoldate.unsigned and
// signed afterwards, in a job of their own (.github/workflows/release.yml).
val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val unsigned = providers.gradleProperty("foldate.unsigned").isPresent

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
        versionCode = 15
        versionName = "0.5.0-beta.6"
        buildConfigField("boolean", "BRIDGE", "false")
        buildConfigField("String", "UPDATE_REPO", "\"wasimahin/Foldate\"")
        buildConfigField("String", "UPDATE_API", "\"https://api.github.com\"")
    }

    signingConfigs {
        if (signing.containsKey("storeFile")) {
            create("release") {
                storeFile = file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // Installs beside the published app (its own name, data and update check off), so a phone can test both.
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("String", "UPDATE_REPO", "\"\"")
            // Updating can be tested against a computer standing in for GitHub (docs/development.md).
            val standIn = providers.gradleProperty("foldate.updatesFrom").orNull
            if (standIn != null) {
                buildConfigField("String", "UPDATE_REPO", "\"wasimahin/Foldate\"")
                buildConfigField("String", "UPDATE_API", "\"$standIn\"")
            }
            manifestPlaceholders["cleartext"] = standIn != null
        }
        release {
            signingConfig = if (unsigned) null else signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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
        buildConfig = true
    }
}

// What's new in this version, for the app to show after an update: its section of the changelog.
abstract class WhatsNewTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val changelog: RegularFileProperty

    /** The sections to look for, the first that has anything in it wins. */
    @get:Input
    abstract val sections: ListProperty<String>

    @get:OutputDirectory
    abstract val out: DirectoryProperty

    @TaskAction
    fun write() {
        val lines = changelog.get().asFile.readLines()
        val notes = sections.get().firstNotNullOfOrNull { name ->
            val from = lines.indexOfFirst { it.startsWith("## [$name]") }
            if (from < 0) return@firstNotNullOfOrNull null
            lines.drop(from + 1).takeWhile { !it.startsWith("## [") }.joinToString("\n").trim().ifEmpty { null }
        }.orEmpty()
        out.get().asFile.apply { mkdirs() }.resolve("whats_new.md").writeText(notes)
    }
}

androidComponents {
    onVariants { variant ->
        val version = android.defaultConfig.versionName!!
        val task = tasks.register<WhatsNewTask>("whatsNew" + variant.name.replaceFirstChar { it.uppercase() }) {
            changelog = rootProject.file("CHANGELOG.md")
            sections = if (variant.buildType == "debug") listOf("Unreleased", version) else listOf(version, "Unreleased")
        }
        variant.sources.assets?.addGeneratedSourceDirectory(task, WhatsNewTask::out)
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
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    // Android's org.json is a stub in local unit tests; the real one parses the release list.
    testImplementation(libs.org.json)
}
