# Shurufa ProGuard / R8 rules (enabled from v1.3.0)

-keepattributes *Annotation*
-keepattributes Signature
-keepattributes SourceFile,LineNumberTable

# OkHttp optional platform / annotation classes not shipped on Android
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**

# Coil GIF / ImageDecoder factories
-keep class coil.decode.** { *; }
-keep class coil.fetch.** { *; }
-keep class coil.intercept.** { *; }
-keep class coil.map.** { *; }

# org.json / Android framework components
-keep class org.json.** { *; }
