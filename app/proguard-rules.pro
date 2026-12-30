# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Keep model entities & serialization
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Kotlin Coroutines & Flow
-keepnames class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# Kotlinx Serialization
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,allowobfuscation,allowshrinking class * {
    <fields>;
}

# Room & SQLite
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**
-keep class com.example.data.** { *; }

# Network Models & DTOs
-keep class com.example.model.** { *; }

# WebView JavaScript Interfaces & WebChromeClient
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# OkHttp & Ktor
-dontwarn okhttp3.**
-dontwarn okio.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase


# JNI calls into the rustls-platform-verifier Android trust manager.
-keep, includedescriptorclasses class org.rustls.platformverifier.** { *; }

# BloodView registers its native methods dynamically from JNI_OnLoad.
-keep class org.bloodlang.ui.BloodView { native <methods>; }
-keep class org.bloodlang.ui.BloodEditor { *; }

# Preserve the JNI entry points and callback used by the isolated Blood browser host.
-keepclassmembers class com.example.blood.BloodBrowserHostView {
    private native <methods>;
    public void onBloodCommand(int, byte[]);
}
