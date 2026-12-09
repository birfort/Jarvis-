# Jarvis51 → плеер / мини-плеер / настройки / шрифт

Новые: DotifyCommon.kt, PlayerSettings.kt, PlayerSettingsScreens.kt
Переписаны: DotifyPlayerAndLyrics.kt (полноэкранный плеер, 7 ползунков, текст), SystemMediaBridgeAndOverlay.kt (мини-плеер 4 стиля, очередь/реакции/источник в мосту)
Правки: Tier.kt (+savedPresets, customAssets), ThemeEngine.kt (+theme.player), JarvisFonts.kt (поиск шрифта, диагностика), JarvisUi.kt (bridge в мини-плеер, жесты «Библиотека»), CloudUi.kt (вход в DotifyCustomizationHost)

Шрифт: положить Minecraft .ttf с кириллицей в app/src/main/assets/fonts/pixel.ttf (или любой *.ttf в этой папке / res/font/minecraft.ttf).
Для кнопки «источник» на Android 11+ добавить в AndroidManifest.xml:
<queries><intent><action android:name="android.intent.action.MAIN"/></intent></queries>
