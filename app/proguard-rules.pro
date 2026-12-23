# Preserve stack trace line numbers cleanly
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Required annotations and Kotlin metadata for Navigation Compose & Serialization
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Navigation Compose @Serializable routes & data models
-keep,includedescriptorclasses class com.example.ui.navigation.**$$serializer { *; }
-keepclassmembers class com.example.ui.navigation.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.ui.navigation.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.example.ui.navigation.** { *; }
-keep class com.example.data.model.** { *; }

# Sherpa-ONNX JNI classes & callbacks invoked from C++ native code
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class kotlin.jvm.functions.Function1 { *; }
-dontwarn com.k2fsa.sherpa.onnx.**

# PDFBox-Android reflection & font/encryption classes
-keep class com.tom_roush.pdfbox.android.** { *; }
-keep class com.tom_roush.pdfbox.filter.** { *; }
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.**

# Apache Commons Compress optional unbundled codecs
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.**
-dontwarn com.github.luben.**
-dontwarn com.google.errorprone.annotations.**

# OkHttp / Conscrypt optional SSL providers
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.codehaus.mojo.animal_sniffer.**

# Room & Android components
-keep class com.example.data.local.** { *; }
-keep class com.example.audio.FolioAudioService { *; }
