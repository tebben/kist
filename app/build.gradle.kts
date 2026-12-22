import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.baselineprofile)
}

val appVersionName = providers
    .fileContents(rootProject.layout.projectDirectory.file("version.txt"))
    .asText
    .get()
    .trim()
val appVersionCode = appVersionName
    .substringBefore("-")
    .split(".")
    .also { parts ->
        require(parts.size == 3 && parts.all { it.toIntOrNull() != null }) {
            "Expected semver MAJOR.MINOR.PATCH in version.txt, got '$appVersionName'"
        }
    }
    .let { (major, minor, patch) ->
        major.toInt() * 1_000_000 + minor.toInt() * 1_000 + patch.toInt()
    }

// Google's client id for the Drive backup. It belongs to whoever builds the app, so it is not in the repository; without
// it everything works except signing in to Google Drive.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use(::load)
}

fun googleValue(name: String): String = "\"" + localProperties.getProperty(name, "").trim().replace("\"", "") + "\""

android {
    namespace = "io.github.tebben.kist"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.tebben.kist"
        minSdk = 29
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "GOOGLE_CLIENT_ID", googleValue("kist.google.clientId"))
        buildConfigField("String", "GOOGLE_CLIENT_SECRET", googleValue("kist.google.clientSecret"))
    }

    buildTypes {
        // The debug build is a separate app ("Kist Dev", io.github.tebben.kist.debug) with its own data, so it
        // installs next to the release build instead of replacing it. See README "Building & installing".
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
            buildConfigField("boolean", "APP_LOCK_DEFAULT", "false")
            // LiteRT-LM ships only arm64-v8a and x86_64 libraries, so the 32-bit ABIs were dead weight
            // (about 50 MB of ONNX Runtime). x86_64 stays here for emulators. (AGP unions build-type and
            // defaultConfig ABI filters, so each build type sets its own list.)
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            // The daily "Kist" only runs on the phone; x86_64 is kept in debug for emulators.
            ndk { abiFilters += "arm64-v8a" }
            buildConfigField("boolean", "APP_LOCK_DEFAULT", "true")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        // APP_LOCK_DEFAULT: App lock on in release "Kist", off in debug "Kist Dev" and the profiling build.
        buildConfig = true
    }

    testOptions {
        // Robolectric needs merged resources/manifest to launch the real activities in screenshot tests.
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    jvmToolchain(21)
}

// Baseline profile: `just baseline-profile` with the phone connected runs :baselineprofile and writes
// src/release/generated/baselineProfiles/baseline-prof.txt, which ships in the release APK.
baselineProfile {
    // Generate on demand only; a normal release build never needs a device.
    automaticGenerationDuringBuild = false
}

androidComponents {
    // The profile build types the plugin adds (nonMinifiedRelease, benchmarkRelease) install as their own app
    // with an empty vault and App lock off, so profiling never touches the daily "Kist" or stops at the lock.
    onVariants(selector().withBuildType("nonMinifiedRelease")) { it.profileOnlyApp() }
    onVariants(selector().withBuildType("benchmarkRelease")) { it.profileOnlyApp() }
}

fun com.android.build.api.variant.ApplicationVariant.profileOnlyApp() {
    applicationId.set("io.github.tebben.kist.benchmark")
    buildConfigFields?.put(
        "APP_LOCK_DEFAULT",
        com.android.build.api.variant.BuildConfigField("boolean", "false", "profiling build")
    )
}

composeCompiler {
    // Domain models live in :core:model, which has no Compose compiler, so Compose treated MemoryRecord as
    // unstable and recomposed every visible card on each refresh (the 1,5 s processing poll included).
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("compose-stability.conf"))
}

// FOSS guard (AGENTS.md invariant 1, ADR 0007): fail-safe exclusion of proprietary Play / GMS
// artifacts that any transitive dependency (e.g., LiteRT `litert-api`) might pull in.
configurations.configureEach {
    exclude(group = "com.google.android.gms")
    exclude(group = "com.google.android.play")
    exclude(group = "com.google.firebase")
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:engine"))
    implementation(project(":core:data"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    // Installs the baseline profile on sideloaded installs (no Play Store to do it).
    implementation(libs.androidx.profileinstaller)

    // Map view and known-place picker (ADR 0017). Native renderer, BSD-2, no Play Services.
    implementation(libs.maplibre.android)
    baselineProfile(project(":baselineprofile"))

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // JVM screenshot tests: ./gradlew :app:recordRoborazziDebug writes PNGs to app/build/outputs/roborazzi
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.exifinterface)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
