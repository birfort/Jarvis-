Birfort 11.1.1 (versionCode 1111)
• 5 новых тем, стираемый иней, фазы 11:11 / 03:33.
• Реакция погоды на бас, кассета (slowed), 8D-компас.
• Чёрный ящик уведомлений и тона быстрого ответа.
• Исправления сборки и фильтра одноразовых кодов.

Birfort 11.0.0 (versionCode 1100)
• Единая сезонная погода на всех основных экранах, физика наклона, выбор эффекта и интенсивности.
• Убран залипший слой сакуры.
• Obsidian Glass: тёмные карточки и поля, новые иконки настроек, аккуратный мини-плеер.
• Новые «Итоги 2026»: оценочные минуты помечены «≈», новые слайды и 3 темы карточки.
• Переключатель верхней пилюли трека.

Jarvis 10.6.0 (versionCode 1060):
• Версия повышена с 10.5.0 до 10.6.0: app/build.gradle.kts, GithubUpdater.APP_VERSION, JarvisAppMeta.VERSION_NAME, окно «Что нового» (JarvisUi.kt).
• Сборка из трёх этапов: Media3-плеер, профиль, текст песен (см. CHANGES_stage2.md, CHANGES_stage3.md).

Jarvis 10.5.0 (versionCode 1050):
• Версия повышена с 10.4.0 до 10.5.0: app/build.gradle.kts, GithubUpdater.APP_VERSION, JarvisAppMeta.VERSION_NAME, окно «Что нового» (JarvisUi.kt).
• Профиль: вид шапки, шрифт и эффект ника, блок «Витрина».

Jarvis 10.4.0 (versionCode 1040):
• Версия повышена с 10.3.0 до 10.4.0: app/build.gradle.kts, GithubUpdater.APP_VERSION, JarvisAppMeta.VERSION_NAME, окно «Что нового».
• Умная автосинхронизация текстов и перевод строк (CORE+).

Jarvis 10.3.0 (versionCode 1030):
• Версия приложения повышена с 10.2.0 до 10.3.0 во всех местах: app/build.gradle.kts, GithubUpdater.APP_VERSION, JarvisAppMeta.VERSION_NAME, окно «Что нового» в JarvisUi.kt.
• В релиз входят изменения Jarvis 65–68: звук без щелчков и реверб, экран текста песни, обложки треков, компактный плеер.

Jarvis 68 (Экран текста песни и обложки треков):
• Текст песни:
  - DotifyNowPlayingSheet: на странице текста поверх живого фона затемняющее покрытие (0xFF080A0F, alpha 0.48), чтобы лепестки не перекрывали белые буквы.
  - Скорость воспроизведения: playbackSpeed в LyricsPane и DotifyBirfortLyricsPane → rememberSmoothPlaybackPosition (для встроенного плеера берётся soundSettings.speed, для внешних 1f).
  - SyncedLyricLine/Lyrics.toSyncedLines сохраняют пословные тайминги (words); заливка активной строки идёт по словам, а без них — не дольше 6000 мс, поэтому на проигрышах строка не застревает полузалитой.
  - DotifyLyricRow: мягкая тень у активной строки, соседние строки приглушены (alpha 0.34), остальные 0.18; при изменении высоты активной строки (многострочные куплеты) она центрируется заново.
  - LyricsRepository.invalidate(artist, title); в LyricsPane кнопка «↻ Обновить текст» (экран «Текст не найден» и нижняя панель при скролле; повторный поиск учитывается в дневном лимите текстов) и бейдж «Текст без таймингов» для виртуального текста.
• Обложки (ui/dotify/TrackArtworkCache.kt):
  - Кэш в памяти (LruCache 100) и на диске (cacheDir/track_art_cache, SHA-256 от «исполнитель|название»), дедупликация параллельных запросов, негативный кэш на 10 минут (ошибки сети в него не попадают), общий таймаут 4 с.
  - Источники: iTunes Search (artworkUrl100 → 300x300bb), затем Deezer (album.cover_medium); декодирование с inSampleSize до ~256 px.
  - rememberTrackArtwork подключён в Очереди, Библиотеке и Истории (TrackListSheet и LibraryHistorySheet) и в пилюле «Далее» (обложка следующего трека). В Очереди убрано «—:—» при неизвестной длительности.

Jarvis 67 (Плеер Dotify: компактная компоновка и очередь по пилюле «Далее»):
• DotifyNowPlayingSheet (ui/dotify/DotifyPlayerAndLyrics.kt):
  - Нижняя панель снова в границах экрана: корневой Column с padding(18.dp, 4.dp) и spacedBy(6.dp); капсула управления с vertical = 6.dp; Prev/Next 46.dp (иконки 34.dp), Repeat/Shuffle 42.dp (24.dp), PlayButton 58.dp; кнопка источника 44.dp (иконка 26.dp); кнопки реакций и «T | эквалайзер» 42.dp (иконки 22.dp, «T» 22.sp).
  - TrackTitle: название в одну строку (maxLines = 1) с уменьшением шрифта для длинных названий (28/24/20 sp).
  - В пилюле плейлиста вместо лупы иконка QueueMusic.
  - Пилюля «Далее» теперь открывает шторку очереди (вкладка 0), а не переключает трек; показывается всегда («Очередь», если подсказки нет); в кружке — обложка следующего трека из очереди, иначе иконка QueueMusic.

Jarvis 66 (Звук: без щелчков, настоящий реверб, плавный 8D/16D, надёжная скорость):
• Внешние плееры (ui/dotify/AudioFxEngine.kt):
  - Полностью удалён LFO-цикл syncLfo()/lfoJob: частые setBandLevel/setStrength на системных эффектах рвали буфер и давали постоянное щелканье.
  - 8D/16D теперь статичные: один раз Virtualizer 450/650 + LoudnessEnhancer +350/+500 мБ, без фоновых корутин и без изменения Equalizer; BassBoost не используется.
  - Реверб: PresetReverb заменён на EnvironmentalReverb (roomLevel, reverbLevel, decayTime, diffusion/density считаются от ползунка 1..100, 0 — выключен).
  - Новое поле ignoredSessionId: сессия встроенного ExoPlayer пропускается (и глобальная сессия 0 не создаётся, пока активен встроенный плеер), поэтому на него больше не накладываются два эквалайзера и два виртуализатора.
• Встроенный плеер (v101/JarvisV101Module.kt):
  - StereoPanAudioProcessor: gainL/gainR сглаживаются по-сэмплово (убраны блоки BLOCK = 16 и sideK, съедавший громкость и стерео), компенсация громкости ×1.12 при 8D/16D с ограничением [-1, 1].
  - Встроенный DSP-реверб (Freeverb/Schroeder: 4 comb + 2 allpass на канал), setReverbMix(0..1), wet = mix·0.42, dry = 1 − mix·0.18; линии задержки очищаются в onFlush()/onReset().
  - v101.AudioFxEngine: удалены spatialJob и системный PresetReverb (applyReverb → pan.setReverbMix); attachToPlayer передаёт ignoredSessionId, сбрасывает lastExternal и вешает Player.Listener (смена трека, STATE_READY/STATE_BUFFERING, смена аудиосессии) для повторного применения скорости; applySpeed(force) без пропуска при старте воспроизведения.
• Шторка звука и внешняя скорость:
  - SoundSheet: чипы и слайдер скорости при выборе и отпускании вызывают update(cur().withSpeed(v), true); внизу — строка статуса AudioFxEngine.status.
  - SystemMediaBridge.setSpeed: проверка ACTION_SET_PLAYBACK_SPEED; если внешний плеер не поддерживает смену скорости, статус «Внешний плеер не меняет скорость — работает во встроенном плеере».

Jarvis 65 (Единый релиз: Звук + Экран текста + Живой фон Dotify):
• Звуковой движок и скорость (из 63):
  - Встроенный плеер (Media3): constant-power 8D/16D панорамирование (StereoPanAudioProcessor через JarvisRenderersFactory с компенсацией √2 и LFO 0.16/0.38 Гц), реальные Slowed / Обычная / Быстро / Своя 💎 через PlaybackParameters(speed, pitch), LoudnessEnhancer и мягкий реверб.
  - Внешние плееры: PresetReverb, противофазная LFO-модуляция EQ, компенсация громкости +380..+580 мБ, сохранение скорости при смене трека и индикация поддержки setPlaybackSpeed в шторке.
  - Библиотека и История: запуск трека по тапу (сначала во встроенном плеере, иначе через SystemMediaBridge.playTrackByQuery), меню ⋮ (Играть / Поделиться / Копировать).
• Экран текста Dotify (из 64):
  - Полноэкранный прозрачный DotifyBirfortLyricsPane без рамки/подложки/бейджа/таймера; единый шрифт и высота строк (без прыжков вёрстки), заливка активной строки по progress, scale 1.04 и alpha 1.0/0.42/0.22.
  - Центрирование активной строки через animateScrollToItem и кнопка «↻ ВЕРНУТЬ СИНХРОНИЗАЦИЮ» только при реальном свайпе пальцем (автовозврат через 3 с).
• Единый плеер, живой фон и профиль (из 64.1):
  - DotifyAmbientBackground (3 дрейфующих радиальных пятна из Palette обложки + лепестки/частицы, плавная смена 900 мс, заморозка на ON_PAUSE/ON_STOP и ecoMode) и единый LiveGlassBackground(artworkBitmap) на всех экранах.
  - Единый DotifyNowPlayingSheet без verticalScroll для внешних и встроенного плееров через NowPlayingControls; у встроенного плеера добавлены повтор и перемешивание.
  - Профиль: учёт локального ROOT/APEX из Entitlements (больше не пишет «Без подписки») и максимум прослушанных треков из облака и локального счётчика.
