# JARVIS Companion R8 / ProGuard Rules

# Keep Android entry points & services
-keep class com.jarvis.companion.MainActivity { *; }
-keep class com.jarvis.companion.agent.JarvisAccessibilityService { *; }
-keep class com.jarvis.companion.quick.JarvisTileService { *; }
-keep class com.jarvis.companion.activation.** { *; }
-keep class com.jarvis.companion.assistant.** { *; }
-keep class com.jarvis.companion.bubble.** { *; }
-keep class com.jarvis.companion.screenintel.** { *; }
-keep class com.jarvis.companion.update.** { *; }

# Keep data models
-keep class com.jarvis.companion.data.** { *; }

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations

# AndroidX Security Crypto / Tink
-dontwarn com.google.crypto.tink.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-keep class androidx.security.crypto.** { *; }
-keep class com.google.crypto.tink.** { *; }

# Kotlin Coroutines
-dontwarn kotlinx.coroutines.**
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# Preserve line numbers for readable crash traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
