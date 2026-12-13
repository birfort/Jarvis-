# jarvis65 — единый релиз (объединение 63 + 64 + 64.1 поверх jarvis62)

Итоговый список изменённых файлов (10 файлов):
1. v101/JarvisV101Module.kt — StereoPanAudioProcessor, JarvisRenderersFactory, AudioFxEngine (speed+pitch, LoudnessEnhancer, реверб), повтор и перемешивание во встроенном плеере.
2. ui/dotify/AudioFxEngine.kt — SoundSettings.pitch/withSpeed, PresetReverb для 8D/16D, фазовая модуляция EQ, компенсация громкости, сохранение скорости между треками.
3. ui/dotify/SystemMediaBridgeAndOverlay.kt — playTrackByQuery, setSpeed с проверкой поддержки и повторной отправкой при смене трека.
4. ui/lyrics/DotifyBirfortLyricsPane.kt — прозрачный full-bleed экран текста, одинаковая высота строк, заливка по progress, scale 1.04, определение ручного скролла по жесту пальца.
5. ui/dotify/DotifyPlayerAndLyrics.kt — единый экран DotifyNowPlayingSheet без скролла (weight(1f)), интерфейс NowPlayingControls / SystemControls, DotifyAmbientBackground, режимы «Стандартный» и «Пластинка», тап по треку в Библиотеке/Истории и чипы «Медленно / Обычная / Быстро / Своя 💎».
6. ui/dotify/ThemeEngine.kt — DotifyAmbientBackground (Palette + 3 радиальных пятна + лепестки/частицы + ecoMode/lifecycle) и LiveGlassBackground(artworkBitmap).
7. ui/BuiltInPlayerGlue.kt — BuiltInControls (адаптер встроенного плеера для DotifyNowPlayingSheet) и передача repeatOn / shuffleOn.
8. ui/JarvisUi.kt — единый DotifyNowPlayingSheet для встроенного и внешних плееров (убран старый JarvisPlayerScreen), передача nowPlaying.art в LiveGlassBackground.
9. ui/CloudUi.kt — старший тариф из облака и Entitlements в шапке профиля, учёт локальных прослушиваний в счётчике треков, передача bridge в LibraryHistorySheet.
10. RELEASE_NOTES.md, CHANGES_jarvis65.md — документация единого релиза jarvis65.
