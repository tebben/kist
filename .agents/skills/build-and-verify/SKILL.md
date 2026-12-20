---
name: build-and-verify
description: >-
  Build Kist, run JVM unit tests, check FOSS/UI invariants, and install or verify on a connected Pixel 7 Pro over ADB.
---

# Build and Verify Kist

Use this runbook after editing Kotlin code, Gradle configuration, or Android resources.

## Steps

1. Verify `local.properties` points `sdk.dir` to the local Android SDK (`$HOME/Android/Sdk`).
2. Run tests, lint, and build using `just` (`just test`, `just lint`, `just screenshots`, `just build`, backed by `scripts/gradle.sh`), or invoke Gradle directly with JDK 21 (required because Gradle 8.14.3 does not run on OpenJDK 27):
   ```bash
   JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :core:model:test :core:engine:test :core:data:testDebugUnitTest :app:testDebugUnitTest :core:data:lintDebug :app:lintDebug :app:assembleDebug
   ```
3. Verify FOSS and v1 scope invariants:
   - Confirm zero occurrences of `com.google.android.gms`, `com.google.mlkit`, or `firebase` in Gradle files and Kotlin sources (outside the exclusion block in `app/build.gradle.kts`).
   - Confirm zero microphone/voice capture or cloud backup UI in `:app`.
4. If a Pixel 7 Pro is connected over USB/wireless ADB (`adb devices`), install (`just deploy` or `adb`) and inspect startup logs (`just logs`):
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   adb logcat -d -s AndroidRuntime:E Kist:*
   ```
