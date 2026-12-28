# JNI bridge: native code looks these up by name.
-keep class com.reelcap.app.whisper.WhisperLib { native <methods>; }
-keep interface com.reelcap.app.whisper.WhisperLib$ProgressListener { *; }
-keepclasseswithmembernames class * { native <methods>; }

# The music remover's engine makes its objects from native code, by name, and ships no rules of its own: renamed, the
# app closed the moment music was being removed. scripts/check_mapping.sh stops a build where these get renamed.
-keep class ai.onnxruntime.** { *; }

# The same goes for the engine that finds the person when the background is changed.
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**

# kotlinx.serialization brings its own rules; these only quiet it. Saved names (projects, live config)
# are fixed when the app is compiled, so classes can be renamed safely.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

# Everything that can be renamed goes into one flat package, so the app's structure isn't readable.
-repackageclasses ""
-allowaccessmodification

# Crash reports keep line numbers (the mapping inside the AAB turns them back into real names); file names don't ship.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute ""
