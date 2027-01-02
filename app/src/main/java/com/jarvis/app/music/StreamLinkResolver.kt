package com.jarvis.app.music

import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import java.util.concurrent.Callable
import java.io.InterruptedIOException
import android.content.Context
import com.jarvis.app.player.ResolvedStream
import com.jarvis.app.player.StreamResolver
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import kotlin.math.abs

/**
 * Подбор полного потока по «Артист - Название» для источников, которые отдают только метаданные
 * (Spotify, Deezer, Яндекс, VK), а также запасной путь для трека без источника и резервный поиск после сбоя.
 *
 * Порядок: YouTube Music (песни) → SoundCloud (треки) → обычный YouTube (видео, с жёсткими рамками по длительности).
 * Строгий режим ([match]): кандидат принимается только если его длительность отличается от ожидаемой не более чем на ±5 секунд
 * (это отсекает превью, лайвы, ремиксы и версии с интро) и название/артист достаточно похожи.
 * Мягкий режим ([matchLoose]) нужен, когда строгий ничего не дал или основной источник упал: длительность не проверяется
 * (достаточно, чтобы она была не короче 45 секунд), порог похожести ниже, запросов несколько, исключённые адреса пропускаются.
 *
 * В каждом шаге пробуются до трёх лучших кандидатов, а не только лучший: у одного видео поток может оказаться недоступным
 * (возрастное ограничение, региональный запрет), и раньше именно из-за этого трек «не находился».
 */
object StreamMatcher {
    const val DURATION_TOLERANCE_MS = 5_000L
    private const val MIN_VIDEO_SECONDS = 45L
    private const val MAX_VIDEO_SECONDS = 15 * 60L
    private const val CANDIDATES_PER_STEP = 3
    private const val LOOSE_MIN_SCORE = 40
    private const val SEARCH_TIMEOUT_MS = 4_000L
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "stream-search").apply { isDaemon = true } }

    private val modifiers = Regex(
        "(?i)(?<![\\p{L}\\p{N}])(live|cover|karaoke|instrumental|nightcore|slowed|sped up|speed up|8d|16d|reverb|" +
            "reaction|mashup|remix|acoustic|shorts|кавер|караоке|минус|минусовка|ремикс|концерт|замедленн?\\p{L}*|ускоренн?\\p{L}*)" +
            "(?![\\p{L}\\p{N}])"
    )

    private val censoredModifiers = Regex(
        "(?i)(?<![\\p{L}\\p{N}])(clean version|clean|censored|radio edit|edited|цензура|без мата|запиканная)(?![\\p{L}\\p{N}])"
    )
    private val uncensoredMarks = Regex(
        "(?i)(?<![\\p{L}\\p{N}])(explicit|uncensored|без цензуры|оригинал|full)(?![\\p{L}\\p{N}])"
    )

    private fun modifiersIn(s: String): Set<String> = modifiers.findAll(s).map { it.value.lowercase() }.toSet()

    /** Кандидат из поисковой выдачи любого сервиса. */
    private class Cand(val url: String, val name: String, val uploader: String, val seconds: Long)

    private enum class Kind { YT_MUSIC, SOUNDCLOUD, YT_VIDEO }

    private class Step(val kind: Kind, val strict: Boolean)

    private val steps = listOf(
        Step(Kind.YT_MUSIC, false),
        Step(Kind.SOUNDCLOUD, false),
        Step(Kind.YT_VIDEO, true)
    )

    /** null — подходящего потока нет. IOException — нет связи (и ничего не найдено). */
    @Throws(IOException::class)
    fun match(artist: String, title: String, durationMs: Long): ResolvedStream? =
        run(artist, title, durationMs, listOf(queryOf(artist, title, " - ")), loose = false, avoid = emptySet())

    /**
     * Мягкий резервный поиск (см. описание объекта). [avoid] — адреса страниц, которые только что отказали и повторно
     * выбираться не должны.
     */
    @Throws(IOException::class)
    fun matchLoose(artist: String, title: String, durationMs: Long, avoid: Set<String> = emptySet()): ResolvedStream? {
        val cleanTitle = title
            .replace(Regex("\\((feat|ft|with)\\.?[^)]*\\)", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+-\\s+(remaster(ed)?|single|radio edit|album version).*$", RegexOption.IGNORE_CASE), " ")
            .trim()
            .ifBlank { title }
        val queries = LinkedHashSet<String>().apply {
            add(queryOf(artist, title, " - "))
            add(queryOf(artist, cleanTitle, " "))
            add(queryOf(artist, cleanTitle, " ") + " audio")
        }.filter { it.isNotBlank() }
        return run(artist, title, durationMs, queries, loose = true, avoid = avoid)
    }

    /** Поиск оригинала без цензуры: SoundCloud → YouTube (видео) → YouTube Music. */
    @Throws(IOException::class)
    fun matchUncensored(artist: String, title: String, durationMs: Long, avoid: Set<String> = emptySet()): ResolvedStream? {
        val base = queryOf(artist, title, " ")
        return run(
            artist, title, durationMs, listOf("$base без цензуры", "$base uncensored", base),
            loose = true, avoid = avoid, uncensored = true
        )
    }

    private fun queryOf(artist: String, title: String, glue: String): String =
        listOf(StreamResolver.firstArtist(artist), title).filter { it.isNotBlank() }.joinToString(glue)

    private fun run(
        artist: String,
        title: String,
        durationMs: Long,
        queries: List<String>,
        loose: Boolean,
        avoid: Set<String>,
        uncensored: Boolean = MusicConfig.uncensoredNow,
    ): ResolvedStream? {
        if (title.isBlank()) return null
        NewPipeClient.ensureInit()
        var network: IOException? = null
        val wantMs = durationMs
        // потолок по времени и числу разборов страниц: запас прочности не должен превращаться в минуту ожидания
        val deadline = System.currentTimeMillis() + if (loose) 30_000L else 20_000L
        val maxExtractions = if (loose) 6 else 4
        val explicitSearch = queries.any { it.endsWith("uncensored") }
        var extractions = 0
        // площадка, не ответившая на поиск (таймаут, 429), в этом подборе больше не опрашивается
        val down = HashSet<Kind>()
        // обычный подбор: по запросам, внутри по площадкам; «без цензуры»: сначала площадка, потом запросы
        val plan = if (explicitSearch) {
            listOf(Kind.SOUNDCLOUD, Kind.YT_VIDEO, Kind.YT_MUSIC)
                .flatMap { k -> queries.map { q -> q to Step(k, k == Kind.YT_VIDEO) } }
        } else {
            queries.flatMap { q -> steps.map { q to it } }
        }
        outer@ for ((query, step) in plan) {
            // YT Music и SoundCloud ищутся одновременно одним шагом, YT Video остаётся резервом
            if (!explicitSearch && step.kind == Kind.SOUNDCLOUD) continue
            if (System.currentTimeMillis() > deadline) break@outer
            val kinds = (if (!explicitSearch && step.kind == Kind.YT_MUSIC) listOf(Kind.YT_MUSIC, Kind.SOUNDCLOUD) else listOf(step.kind))
                .filter { it !in down }
            val futures = kinds.map { k -> k to pool.submit(Callable { search(k, query) }) }
            val until = System.currentTimeMillis() + SEARCH_TIMEOUT_MS
            val found = ArrayList<Triple<Int, Kind, Cand>>()
            for ((k, future) in futures) {
                try {
                    val items = future.get((until - System.currentTimeMillis()).coerceAtLeast(1L), TimeUnit.MILLISECONDS)
                    rank(artist, title, wantMs, items, step.strict, loose, avoid, uncensored)
                        .forEach { found.add(Triple(it.first, k, it.second)) }
                } catch (e: InterruptedException) {
                    futures.forEach { it.second.cancel(true) }
                    throw InterruptedIOException()
                } catch (e: Exception) {
                    future.cancel(true)
                    network = e.cause as? IOException ?: IOException("поиск не ответил", e)
                    down.add(k)
                }
            }
            for ((_, kind, cand) in found.sortedByDescending { it.first }) {
                if (extractions++ >= maxExtractions || System.currentTimeMillis() > deadline) break@outer
                try {
                    val service = if (kind == Kind.SOUNDCLOUD) NewPipeClient.soundcloud else NewPipeClient.youtube
                    NewPipeClient.audio(service, cand.url)?.let { return it }
                } catch (e: IOException) {
                    network = e
                } catch (_: Exception) {
                    // сбой разбора страницы одного кандидата: пробуем следующего
                }
            }
        }
        if (network != null) throw network
        return null
    }

    private fun search(kind: Kind, query: String): List<Cand> = when (kind) {
        Kind.SOUNDCLOUD -> {
            // свой клиент с автоматическим client_id; если он не ответил — прежний путь через NewPipeExtractor
            val own = try {
                SoundCloudClient.searchTracks(query, 10).map { Cand(it.url, it.title, it.artist, it.durationMs / 1000L) }
            } catch (_: IOException) {
                emptyList()
            }
            own.ifEmpty { viaNewPipe(NewPipeClient.soundcloud, query, "tracks") }
        }
        Kind.YT_MUSIC -> viaNewPipe(NewPipeClient.youtube, query, "music_songs")
        Kind.YT_VIDEO -> viaNewPipe(NewPipeClient.youtube, query, "videos")
    }

    private fun viaNewPipe(service: StreamingService, query: String, filter: String): List<Cand> =
        NewPipeClient.search(service, query, filter).filterIsInstance<StreamInfoItem>()
            .map { Cand(it.url, it.name.orEmpty(), it.uploaderName.orEmpty(), it.duration) }

    /** До [CANDIDATES_PER_STEP] лучших кандидатов по убыванию оценки. */
    private fun rank(
        artist: String,
        title: String,
        durationMs: Long,
        items: List<Cand>,
        strict: Boolean,
        loose: Boolean,
        avoid: Set<String>,
        uncensored: Boolean
    ): List<Pair<Int, Cand>> {
        val wanted = modifiersIn("$artist $title")
        val mainArtist = StreamResolver.norm(StreamResolver.firstArtist(artist))
        val minScore = if (loose) LOOSE_MIN_SCORE else StreamResolver.MIN_SCORE_PUBLIC
        val scored = ArrayList<Pair<Int, Cand>>()
        // если clean-версию просили в названии, фильтр выключен
        val dropCensored = uncensored && !censoredModifiers.containsMatchIn("$artist $title")
        for (item in items) {
            if (item.url in avoid) continue
            val seconds = item.seconds
            // строго ±5 с; в мягком режиме допуск шире (25 %, но не меньше 30 с)
            val tolerance = if (loose) maxOf(30_000L, durationMs / 4) else DURATION_TOLERANCE_MS
            if (durationMs > 0L && seconds > 0L && abs(seconds * 1000L - durationMs) > tolerance) continue
            if ((strict || loose) && seconds > 0L && (seconds < MIN_VIDEO_SECONDS || seconds > MAX_VIDEO_SECONDS)) continue
            var score = StreamResolver.score(artist, title, item.uploader, item.name)
            // кавер, slowed, live и т. п., которых не просили, не берём совсем
            if (!wanted.containsAll(modifiersIn(item.name))) continue
            // артист обязан встретиться в авторе или названии: одно совпавшее название — это часто чужая песня
            if (mainArtist.isNotEmpty()) {
                val where = StreamResolver.norm(item.uploader) + " " + StreamResolver.norm(item.name)
                if (!where.replace(" ", "").contains(mainArtist.replace(" ", ""))) continue
            }
            if (dropCensored && censoredModifiers.containsMatchIn(item.name)) continue
            if (score < minScore) continue
            // бонус только после порога: пометка не должна протаскивать чужую песню
            if (dropCensored && uncensoredMarks.containsMatchIn(item.name)) score += 15
            scored.add(score to item)
        }
        return scored.sortedByDescending { it.first }.take(CANDIDATES_PER_STEP)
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
        // client_id SoundCloud переживает перезапуск приложения: поиск и потоки стартуют без обращения к главной странице
        SoundCloudClient.attach(context)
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
                MusicSource.AUDIUS -> ResolvedStream(
                    url = AudiusCatalog.streamUrl(ext), source = "Audius", isPreview = false, pin = "audius|$ext"
                )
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
