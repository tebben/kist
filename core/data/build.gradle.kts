plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "io.github.tebben.kist.core.data"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:engine"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.onnxruntime.android)
    // ADR 0007: LiteRT-LM (Apache 2.0). Its transitive `litert-api` drags in Play AI-pack delivery
    // (`com.google.android.play:*` -> `com.google.android.gms:*`), which Kist never uses.
    implementation(libs.litertlm.android) {
        exclude(group = "com.google.android.play")
        exclude(group = "com.google.android.gms")
    }
    testImplementation(libs.junit4)
}
