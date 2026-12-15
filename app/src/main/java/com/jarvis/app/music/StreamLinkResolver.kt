package com.jarvis.app.music

import android.content.Context
import com.jarvis.app.player.ResolvedStream
import com.jarvis.app.player.StreamResolver
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import kotlin.math.abs

/**
 * Подбор полного потока по «Артист - Название» для источников, которые отдают только метаданные
 * (Spotify, Deezer, Яндекс, VK), а также запасной путь для трека без источника.
 *
 * Порядок: YouTube Music (песни) → SoundCloud (треки) → обычный YouTube (видео, с жёсткими рамками по длительности).
 * Кандидат принимается только если его длительность отличается от ожидаемой не более чем на ±5 секунд
 * (это отсекает превью, лайвы, ремиксы и версии с интро) и название/артист достаточно похожи.
 */
object StreamMatcher {
    const val DURATION_TOLERANCE_MS = 5_000L
    private const val MIN_VIDEO_SECONDS = 45L
    private const val MAX_VIDEO_SECONDS = 15 * 60L

    private val modifiers = Regex(
        "(?i)\\b(live|cover|karaoke|instrumental|nightcore|slowed|sped up|8d|16d|reverb|reaction|mashup|remix|acoustic)\\b"
    )

    private class Step(val service: () -> StreamingService, val filter: String, val strict: Boolean)

    private val steps = listOf(
        Step({ NewPipeClient.youtube }, "music_songs", false),
        Step({ NewPipeClient.soundcloud }, "tracks", false),
        Step({ NewPipeClient.youtube }, "videos", true)
    )

    /** null — подходящего потока нет. IOException — нет связи (и ничего не найдено). */
    @Throws(IOException::class)
    fun match(artist: String, title: String, durationMs: Long): ResolvedStream? {
        if (title.isBlank()) return null
        NewPipeClient.ensureInit()
        val query = listOf(StreamResolver.firstArtist(artist), title).filter { it.isNotBlank() }.joinToString(" - ")
        var network: IOException? = null
        for (step in steps) {
            val service = step.service()
            val items = try {
                NewPipeClient.search(service, query, step.filter).filterIsInstance<StreamInfoItem>()
            } catch (e: IOException) {
                network = e
                continue
            }
            val best = pick(artist, title, durationMs, items, step.strict) ?: continue
            try {
                NewPipeClient.audio(service, best.url)?.let { return it }
            } catch (e: IOException) {
                network = e
            } catch (_: Exception) {
                // сбой разбора страницы одного кандидата: пробуем следующий источник
            }
        }
        if (network != null) throw network
        return null
    }

    private fun pick(artist: String, title: String, durationMs: Long, items: List<StreamInfoItem>, strict: Boolean): StreamInfoItem? {
        val wantsModifier = modifiers.containsMatchIn(title)
        var best: StreamInfoItem? = null
        var bestScore = -1
        for (item in items) {
            val seconds = item.duration
            if (durationMs > 0L && seconds > 0L && abs(seconds * 1000L - durationMs) > DURATION_TOLERANCE_MS) continue
            if (strict && seconds > 0L && (seconds < MIN_VIDEO_SECONDS || seconds > MAX_VIDEO_SECONDS)) continue
            var score = StreamResolver.score(artist, title, item.uploaderName.orEmpty(), item.name.orEmpty())
            if (!wantsModifier && modifiers.containsMatchIn(item.name.orEmpty())) score -= 40
            if (score > bestScore) {
                bestScore = score
                best = item
            }
        }
        return if (best != null && StreamResolver.accept(bestScore)) best else null
    }
}

/**
 * Разрешение потока трека каталога + кэш прямых ссылок в Room на 5 часов.
 * Вызывается из StreamResolver в потоке загрузчика ExoPlayer (блокирующе, не в главном потоке).
 */
object MusicStreamResolver {
    const val LINK_TTL_MS = 5L * 60L * 60L * 1000L

    @Volatile
    private var dao: MusicDao? = null

    fun init(context: Context) {
        if (dao == null) dao = MusicDb.get(context).music()
    }

    /** Живая ссылка из Room или null. Без сети и без поиска: именно так прослушанные треки стартуют мгновенно. */
    fun cachedLink(trackId: String): ResolvedStream? {
        val link = try { dao?.linkOf(trackId) } catch (_: Exception) { null } ?: return null
        val url = link.streamUrl
        if (url.isNullOrBlank() || link.streamExpiresAt <= System.currentTimeMillis()) return null
        return ResolvedStream(
            url = url,
            source = link.streamSource ?: "кэш",
            isPreview = false,
            pin = link.streamPin,
            userAgent = link.streamUserAgent
        )
    }

    fun saveLink(trackId: String, stream: ResolvedStream) {
        try {
            dao?.saveLink(
                trackId, stream.url, stream.userAgent, stream.pin, stream.source,
                System.currentTimeMillis() + LINK_TTL_MS
            )
        } catch (_: Exception) {
        }
    }

    /** Ссылка протухла (403 / 404 / 410): забываем её, следующее открытие разрешит заново. */
    fun invalidate(trackId: String) {
        try { dao?.dropLink(trackId) } catch (_: Exception) {}
    }

    /** Новый поиск потока. YouTube и SoundCloud — по их собственной ссылке; остальные — подбор по «Артист - Название». */
    @Throws(IOException::class)
    fun resolveFresh(src: String, ext: String, artist: String, title: String, durationMs: Long): ResolvedStream? {
        val source = runCatching { MusicSource.valueOf(src) }.getOrNull()
        val direct = try {
            when (source) {
                MusicSource.YOUTUBE -> NewPipeClient.audio(NewPipeClient.youtube, ext)
                MusicSource.SOUNDCLOUD -> NewPipeClient.audio(NewPipeClient.soundcloud, ext)
                else -> null
            }
        } catch (e: IOException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return direct ?: StreamMatcher.match(artist, title, durationMs)
    }
}
