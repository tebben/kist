#!/usr/bin/env bash
# Run Gradle with JDK 21 and the Android SDK set up. Usage: scripts/gradle.sh <tasks…>
source "$(dirname "$0")/lib.sh"
exec ./gradlew "$@"
