# Reglas de R8 / ProGuard para StreamModular

# --- Kotlinx Serialization ---
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.streammodular.app.model.**$$serializer { *; }
-keepclassmembers class com.streammodular.app.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.streammodular.app.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# --- OkHttp / Okio ---
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# --- Jsoup ---
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**

# --- Media3 / ExoPlayer ---
-dontwarn androidx.media3.**
-keep class androidx.media3.exoplayer.** { *; }

# --- Planillas JSON del usuario (SpecModule y compañía) ---
-keep class com.streammodular.app.spec.** { *; }
-keep class com.streammodular.app.model.** { *; }

# --- OkHttp / Jsoup: reflexión interna ---
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-keepclassmembers class * implements java.io.Serializable { *; }

# --- MoonGetter y Ktor ---
-keep class com.ead.lib.moongetter.** { *; }
-keep class io.ktor.** { *; }
-keep class kotlinx.coroutines.** { *; }
-dontwarn io.ktor.**
-dontwarn com.ead.lib.moongetter.**
-dontwarn org.slf4j.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.eclipse.jetty.**
-dontwarn java.lang.management.**
-dontwarn kotlinx.coroutines.debug.**
-dontwarn io.netty.**

# --- Rhino (lo usa MoonGetter para desofuscar JS) referencia APIs de escritorio ---
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn org.mozilla.javascript.**
-keep class org.mozilla.javascript.** { *; }

# --- yt-dlp embebido (Python) ---
-keep class com.yausername.** { *; }
-keepclassmembers class com.yausername.** { *; }
-dontwarn com.yausername.**
-keep class org.python.** { *; }
-keepclassmembers class org.python.** { *; }
-dontwarn org.python.**
