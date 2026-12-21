# Room entities
-keep class app.olus.ytmusic.autolauncher.data.local.entity.** { *; }

# NewPipeExtractor / Rhino JS engine
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn org.schabi.newpipe.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn javax.annotation.**
-dontwarn org.jsoup.**
-dontwarn com.grack.nanojson.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Security Crypto / Tink
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.crypto.**
