# ScanShop Release R8 / ProGuard Configuration
# Obfuscates application bytecode while preserving required reflection & generated adapters.

# Keep line numbers for crash diagnostics but hide original source file names
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Strip verbose/debug/info logs from release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Moshi + KSP generated JSON adapters + Kotlin reflection metadata
-keep class kotlin.Metadata { *; }
-keep class com.example.data.remote.*JsonAdapter { *; }
-keepclasseswithmembers class * {
    @com.squareup.moshi.Json <fields>;
    @com.squareup.moshi.Json <methods>;
}
-keep @com.squareup.moshi.JsonClass class * { *; }

# Room Database, DAOs, and Entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.example.data.local.*_Impl { *; }

# WorkManager Workers (instantiated reflectively by WorkManager)
-keep class com.example.worker.PriceCheckWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# OkHttp / Okio optional platform providers
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
