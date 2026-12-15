package com.jarvis.app.player

import com.jarvis.app.music.NewPipeClient
import com.jarvis.app.music.StreamMatcher

/**
 * Запасной источник старого пути: трек без метаданных каталога («включи Артист Название» от агента).
 * Вся работа с NewPipeExtractor теперь в [NewPipeClient], а подбор потока по «Артист — Название» — в [StreamMatcher]
 * (тот же код, что и для Spotify/Deezer/Яндекс/VK): поиск в YouTube Music → SoundCloud → обычный YouTube.
 */
object NewPipeSource : StreamSource {
    override val name = "YouTube"

    override fun find(artist: String, title: String): ResolvedStream? = StreamMatcher.match(artist, title, 0L)

    override fun resolvePinned(pin: String): ResolvedStream? = NewPipeClient.audioPinned(pin)
}
