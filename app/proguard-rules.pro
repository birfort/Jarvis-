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
