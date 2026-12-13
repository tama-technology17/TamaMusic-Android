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
