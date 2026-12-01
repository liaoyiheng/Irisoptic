# Irisoptic Android R8 / ProGuard keep rules

# UniFFI + JNA native bindings (libiris_ffi.so)
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class uniffi.iris_ffi.** { *; }
-dontwarn com.sun.jna.**
-dontwarn java.awt.**

# libmpv JNI bindings
-keep class is.xyz.mpv.** { *; }
-dontwarn is.xyz.mpv.**

# Jellyfin Media3 FFmpeg extension & Media3 reflection entrypoints
-keep class org.jellyfin.media3.** { *; }
-keep class androidx.media3.** { *; }
-dontwarn org.jellyfin.media3.**

# AkDanmaku
-keep class com.kuaishou.akdanmaku.** { *; }
-dontwarn com.kuaishou.akdanmaku.**

# Android Spider DEX/JAR host & CatVod compatibility layer (invoked via reflection by external spider JARs)
-keep class com.github.catvod.** { *; }
-keep class app.irisoptic.spiderhost.** { *; }
-dontwarn com.github.catvod.**
-dontwarn org.json.**

# Kotlin coroutines & serialization safety
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**
