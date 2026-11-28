# KS Music ProGuard / R8 Rules

# Preserve source file and line numbers for readable crash stack traces
-keepattributes SourceFile,LineNumberTable

# Strip debug performance logging in release builds
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}

# NewPipeExtractor & Mozilla Rhino JavaScript engine (required for YouTube signature deobfuscation)
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.schabi.newpipe.extractor.**
-dontwarn javax.annotation.**
-dontwarn javax.script.**
-dontwarn java.lang.invoke.**
-dontwarn com.google.re2j.**

# OkHttp / Okio optional platform classes
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Media3 / ExoPlayer reflection & service entry points
-keep class com.example.audio.KsMusicPlaybackService { *; }
-keep class com.example.widget.KsMusicWidgetReceiver { *; }
-keep class com.example.widget.KsMusicGlanceWidget { *; }
-keep class com.example.widget.KsMusicWidgetActionCallback { *; }

# Room database & entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
