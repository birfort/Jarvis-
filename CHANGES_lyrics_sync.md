# Единые часы текста (Остров + плеер)
- NEW lyrics/LyricsClock.kt: PlaybackAnchor (позиция + метка времени + скорость + epoch), LyricsClock (плавные часы без пилы),
  LyricsOffsets (единое смещение трека, дефолт +500 мс, ±1.5 с), LyricsTiming (общий бинарный поиск строки).
- JarvisAudioPlayer.playbackAnchor(): позиция ExoPlayer с меткой времени, epoch на seek/смене трека (+ фасад JarvisBuiltInPlayer).
- NowPlayingControls.playbackAnchor(): ExoPlayer / MediaSession (lastPositionUpdateTime) / запасной вариант.
- DotifyBirfortLyricsPane: позиция из LyricsClock (покадрово, на паузе кадры не гоняются); автоскролл — следящий контур
  вместо animateScrollToItem на каждую строку; параметры reportedPositionMs/isPlaying/playbackSpeed заменены на clock.
- DotifyPlayerAndLyrics.LyricsPane: якорь каждые 200 мс + сразу при паузе/старте/seek; позиция больше не течёт в панель state-ом.
- MediaIslandController: якорь PlaybackAnchor, смещение через LyricsOffsets (тот же файл и ключ), Lyrics.activeIndex через LyricsTiming.
- SmoothLyricsEngine: удалён неиспользуемый дубль таймера rememberSmoothPlaybackPosition*.
- LyricsPrefs/ControlSheet: смещение трека читается/пишется в общее хранилище (миграция старого значения), двойной тап = дефолт.
Не проверено сборкой (в среде нет Gradle/Android SDK/сети).
