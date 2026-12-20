plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.baselineprofile)
}

// Generates Kist's baseline profile on a connected phone: `just baseline-profile`. Test-only module; nothing here
// ships in the app (AGENTS.md invariant 3: tooling only, androidx Apache 2.0, no Play Services).
android {
    namespace = "io.github.tebben.kist.baselineprofile"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    targetProjectPath = ":app"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin {
    jvmToolchain(21)
}

baselineProfile {
    // The Pixel 7 Pro over ADB; no Gradle-managed emulator (no KVM in CI or the cloud container).
    useConnectedDevices = true
}

androidComponents {
    onVariants { v ->
        val artifactsLoader = v.artifacts.getBuiltArtifactsLoader()
        v.instrumentationRunnerArguments.put(
            "targetAppId",
            v.testedApks.map {
                artifactsLoader.load(it)?.applicationId ?: "io.github.tebben.kist.benchmark"
            }
        )
    }
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}

// The plugin hangs the on-device run under `assemble`, so a plain `./gradlew build` would fail without a phone.
// Run it only when a baseline-profile task was asked for (`just baseline-profile`).
val profileRequested = gradle.startParameter.taskNames.any {
    it.substringAfterLast(':').let { task -> task.startsWith("generate") && task.endsWith("BaselineProfile") }
}
tasks.matching { it.name.startsWith("connected") || it.name.startsWith("collect") }.configureEach {
    onlyIf("a baseline-profile task was requested") { profileRequested }
}
