# Keep line numbers for clean crash stack traces across Android 10-17
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room Database entities and DAOs
-keep class com.example.data.db.** { *; }
-dontwarn androidx.room.**

# Data models serialized via org.json and enums stored by name
-keep class com.example.data.model.** { *; }
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Foreground export service
-keep class com.example.engine.DanteExportService { *; }

# Media3 / ExoPlayer / Transformer / Effects
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# ML Kit Selfie Segmentation
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.odml.**

# Coil image loader
-dontwarn coil.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Kotlin Coroutines
-dontwarn kotlinx.coroutines.**
