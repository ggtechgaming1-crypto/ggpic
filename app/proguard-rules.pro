# Keep Compose + Kotlin metadata intact.
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# Coil
-dontwarn okio.**
-dontwarn okhttp3.**