# InnerTubeX ships Kotlin serialization based models; keep them intact for release builds.
-keep class com.metrolist.innertubex.** { *; }
-keep class com.metrolist.quackjs.** { *; }
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-dontwarn com.metrolist.innertubex.**
-dontwarn com.metrolist.quackjs.**

# Ktor / OkHttp reflection used by the engines.
-dontwarn org.slf4j.**
-dontwarn org.conscrypt.**

# ML Kit (via Firebase Components) discovers its registrars from manifest
# metadata and instantiates them with reflection. Keep the whole class,
# especially the no-arg constructor, so R8 cannot strip it in release builds.
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
