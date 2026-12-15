# Jarvis83: аудиодвижок
- Полные треки: NewPipeExtractor (YouTube Music) → Audius. 30-секундные превью Deezer убраны.
- OkHttpDataSource (Chrome UA, редиректы) + SimpleCache 250 МБ в cacheDir/audio_cache, ключ кэша по треку, закрепление потока (pin).
- Spatial8dAudioProcessor (8D 0.12 Гц, 16D 0.25 Гц, constant-power, x1.15) и ReverbAudioProcessor вместо StereoPanAudioProcessor.
- AudioFxEngine вынесен в v101/JarvisAudioFx.kt: перепривязка эффектов по onAudioSessionIdChanged (> 0), дифференциальное применение настроек, троттлинг скорости.

# Мультиисточниковый поиск (пакет com.jarvis.app.music)
- MultiSourceMusicRepository: поиск по 1-2 источникам (YOUTUBE, SOUNDCLOUD, SPOTIFY, DEEZER, YANDEX, VK), параллельно, SearchResultBundle(topHit, tracks, albums, artists).
- MusicDb (Room, jarvis_music.db): search_history и tracks (библиотека + история + кэш ссылок на 5 ч); атомарный playCount = playCount + 1.
- Подбор потока для метаданных: YouTube Music -> SoundCloud -> YouTube, длительность +-5 с (StreamMatcher).
- Счётчик прослушиваний и Fame: только из JarvisAudioPlayer.onPlaybackStarted (реальный старт звука).
