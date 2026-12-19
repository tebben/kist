plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":core:model"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit4)
}

// `just eval-compare before after`: prints the second Ask eval run's report with a before/after section.
tasks.register<JavaExec>("evalCompare") {
    group = "verification"
    description = "Compares two Ask eval runs (-Pbefore=<results.tsv|dir> -Pafter=<results.tsv|dir>)."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("io.github.tebben.kist.core.engine.eval.AskEvalCompareKt")
    workingDir = rootDir
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
    args = listOfNotNull(findProperty("before")?.toString(), findProperty("after")?.toString())
}
