# Этап 3 — обложки, стабильный запуск треков, SoundCloud, ключи Spotify/VK
База: оригинал Jarvis85 + этап 1-2 (Jarvis_step2_changed) + JarvisUi / MusicSearchScreen / Entitlements + extra-gates патч.

## 1. Обложки (мини-плеер, большой плеер, остров, шторка)
Причина: в MediaItem не передавался artworkUri, а `art` встроенного плеера в DotifyMediaState всегда был null.
- v101/JarvisV101Module.kt: JarvisTrack.artworkUrl; music/MusicModels.kt: toJarvisTrack передаёт coverUrl.
- player/JarvisAudioPlayer.kt: artworkUri в MediaMetadata (URL каталога, иначе псевдо-адрес jarvis-art:// для поиска по «Артист — Название»), регистрация обложек очереди, предзагрузка текущего и двух следующих.
- player/MediaHttp.kt: браузерный UA, Accept без AVIF, https-нормализация, повтор с Referer после 403, апгрейд размеров Google/SoundCloud, общий кэш в памяти MediaHttp.Artwork (LRU, дедупликация, негативный кэш), JarvisArtwork.
- player/ArtworkBitmapLoader.kt (новый) + JarvisPlaybackService: обложки шторки / экрана блокировки / острова через общий кэш.
- ui/BuiltInPlayerGlue.kt: art для мини-плеера и большого плеера. TrackArtworkCache и список поиска используют тот же кэш.

## 2. Запуск без пропусков
- Политика ExoPlayer: 401/403/404/410/429 не ретраятся вслепую, ошибка сразу идёт в восстановление.
- JarvisAudioPlayer.recoverCurrent: 1) принудительное обновление ссылки (мимо кэшей памяти/Room), 2) резервный источник по «Артист — Название»; только потом пропуск. Позиция сохраняется.
- StreamResolver: Force.REFRESH / Force.FALLBACK; шаг резервного поиска теперь есть и для треков каталога (раньше NewPipe для них пропускался).
- StreamMatcher.matchLoose: без жёсткой длительности, несколько запросов, до 3 кандидатов на шаг, исключает упавший поток, лимиты по времени.

## 3. SoundCloud и ключи
- music/NewPipeClient.kt: SoundCloudClient — client_id из JS-бандлов soundcloud.com, кэш в памяти и SharedPreferences, авто-обновление при 401/403, поиск треков/альбомов/артистов, прямой mp3-поток; id подкладывается и в NewPipe. NewPipeCatalogs: SoundCloudCatalog с фоллбэком на NewPipe.
- music/MusicCatalog.kt: ключи Spotify/Yandex/VK в EncryptedSharedPreferences с миграцией; keysVersion сбрасывает токен Spotify.
- ui/catalog/SourceUi.kt: «Настройка источников (API)» — стеклянная шторка (Client ID/Secret, токен VK, токен Яндекса, вставить/показать); пункт в панели источников.
- ui/catalog/MusicSearchScreen.kt: при 403 / «нужен ключ» под ошибкой кнопка перехода в это окно.

Не проверено сборкой (в среде нет Gradle/сети): сделай Build и пришли ошибки, если будут.
