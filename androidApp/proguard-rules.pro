# Keep Kotlinx Serialization runtime metadata and generated serializers
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.vevolei.shared.**$$serializer { *; }
-keepclassmembers class com.vevolei.shared.** {
    *** Companion;
}
-keepclasseswithmembers class com.vevolei.shared.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.vevolei.shared.api.** { *; }
-keep class com.vevolei.shared.model.** { *; }

# Keep Ktor CIO HTTP/WebSocket engine & plugins
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
-dontwarn io.netty.**
-dontwarn com.typesafe.**
-dontwarn ch.qos.logback.**

# Keep ZXing QR generation
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# Keep Media3 Transformer / Effect reflection entry points
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Keep Kotlin coroutines metadata
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlin.reflect.**
