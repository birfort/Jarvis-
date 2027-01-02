# Скорость, офлайн-кнопка, «Birfort Плеер»

НЕ СКОМПИЛИРОВАНО (нет Android SDK). Запусти `./gradlew :app:compileDebugKotlin`.

- player/JarvisAudioPlayer.kt: буферы, прогрев next (512 КБ) и next+1, мгновенная смена трека
- music/StreamLinkResolver.kt: YT Music и SoundCloud параллельно, таймаут 4 с
- player/AudioCache.kt, OfflineDownloads.kt: состояния кэша, без `!!`, removeAll
- player/StreamResolver.kt, music/MusicDb.kt: сброс ссылок
- ui/dotify/DotifyPlayerAndLyrics.kt: офлайн-кнопка, индикаторы, вибрация
- ui/profile/BirfortMiniPlayer.kt: индикаторы, вибрация
- ui/dotify/PlayerSettingsScreens.kt: «Кэш и память»
- ui/BuiltInPlayerGlue.kt: «Birfort Плеер»
