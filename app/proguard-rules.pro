# JNI bridge: native code looks these up by name.
-keep class com.reelcap.app.whisper.WhisperLib { *; }
-keep interface com.reelcap.app.whisper.WhisperLib$ProgressListener { *; }
-keepclasseswithmembernames class * { native <methods>; }

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.reelcap.app.**$$serializer { *; }
-keepclassmembers class com.reelcap.app.** { *** Companion; }
-keepclasseswithmembers class com.reelcap.app.** { kotlinx.serialization.KSerializer serializer(...); }
