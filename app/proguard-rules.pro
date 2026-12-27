# Debug-сборка не обфусцируется. Файл оставлен для release.
-keep class com.jarvis.app.telegram.** { *; }

# NewPipeExtractor (+ Rhino для расшифровки ссылок YouTube)
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-keep class org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper { public static *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.JavaToJSONConverters
-dontwarn org.mozilla.javascript.tools.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-keepclassmembers class org.schabi.newpipe.extractor.services.soundcloud.SoundcloudParsingHelper { static *; }

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keep @kotlinx.serialization.Serializable class * { *; }
-keepclassmembers class ** { *** Companion; }
-keepclasseswithmembers class ** { kotlinx.serialization.KSerializer serializer(...); }
-keep class * implements kotlinx.serialization.KSerializer { *; }

# Supabase / Ktor
-keep class io.github.jan.supabase.** { *; }
-keep class io.ktor.** { *; }

# Room
-keep class androidx.room.** { *; }
-keep class **Database_Impl { *; }

# модели и DTO
-keep class com.jarvis.app.cloud.** { *; }
-keep class com.jarvis.app.v101.** { *; }

# Vosk / JNA (вызовы из нативного кода)
-keep class com.alphacephei.vosk.** { *; }
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }

# необязательные зависимости библиотек, которых нет в APK
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn java.awt.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.re2j.**
