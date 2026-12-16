# Add app-specific ProGuard rules here if needed.
-keep class ai.onnxruntime.** { *; }

# LiteRT-LM (ADR 0007): JNI callbacks + Gson/kotlin-reflect tool reflection.
# Do NOT keep `com.google.ai.edge.litert.**`: LiteRT-LM never calls it, and R8 must be free to strip
# litert-api's Play AI-pack `AiPackModelProvider` so no Play/GMS signatures remain in release dex.
-keep class com.google.ai.edge.litertlm.** { *; }
# Play / GMS artifacts referenced by litert-api are excluded from the graph (see app/build.gradle.kts).
-dontwarn com.google.android.play.**
-dontwarn com.google.android.gms.**
