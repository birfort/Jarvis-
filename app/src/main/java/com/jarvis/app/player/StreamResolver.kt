package com.jarvis.app.player

import android.net.Uri
import com.jarvis.app.music.MusicStreamResolver
import com.jarvis.app.music.MusicSource
import com.jarvis.app.music.StreamMatcher
import android.util.LruCache
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Готовый к воспроизведению поток.
 *
 * [isPreview] = true, если источник отдаёт только фрагмент трека (встроенные источники такого не делают).
 * [pin] — «паспорт» выбранного потока (видео, формат, битрейт): он сохраняется рядом с дисковым кэшем, и при следующем
 * запуске трек разрешается точно в тот же поток, поэтому в кэше не смешиваются байты разных потоков.
 * [userAgent] — если источнику нужен особый User-Agent (ссылки googlevideo привязаны к клиенту).
 */
data class ResolvedStream(
    val url: String,
    val source: String,
    val isPreview: Boolean,
    val durationMs: Long = 0L,
    val pin: String? = null,
    val userAgent: String? = null
)

/** Поток не найден ни одним источником. Сообщение показывается пользователю как есть. */
class NoStreamException(message: String) : IOException(message)

/** Источник аудиопотоков по метаданным. Вызывается из фонового потока загрузчика ExoPlayer, поэтому блокирующий. */
interface StreamSource {
    val name: String

    @Throws(IOException::class)
    fun find(artist: String, title: String): ResolvedStream?

    /** Восстанавливает поток по [ResolvedStream.pin] без повторного поиска. null — паспорт чужой или поток недоступен. */
    @Throws(IOException::class)
    fun resolvePinned(pin: String): ResolvedStream? = null
}

/**
 * Превращает «трек без ссылки» в аудиопоток.
 *
 * Трек без streamUri кладётся в плейлист ExoPlayer как URI вида jarvis-resolve://track?id=..&artist=..&title=..,
 * а настоящая ссылка подставляется лениво через ResolvingDataSource в момент загрузки (см. AudioCache.dataSourceFactory).
 * Поэтому очередь строится мгновенно, а поиск потока идёт только для тех треков, до которых дошла загрузка.
 *
 * Встроенные источники по порядку: NewPipeExtractor (YouTube, полные треки) и Audius (полные треки, ключ не нужен).
 * 30-секундных превью больше нет: если полного потока нет нигде, трек честно сообщает об ошибке и очередь идёт дальше.
 * Свой источник подключается через [register] и проверяется раньше встроенных.
 *
 * Дисковый кэш ключуется по треку (см. [cacheKeyOf]); найденный поток закрепляется в метаданных кэша (pin),
 * поэтому повторные запуски не ищут заново и не смешивают в кэше разные потоки.
 */
object StreamResolver {
    const val SCHEME = "jarvis-resolve"

    private const val USER_AGENT = MediaHttp.USER_AGENT
    /** Подписанные ссылки YouTube живут несколько часов; 90 минут с запасом. */
    private const val CACHE_TTL_MS = 90 * 60_000L
    private const val MIN_SCORE = 55

    /** Порог похожести для строгого подбора (см. StreamMatcher). */
    internal const val MIN_SCORE_PUBLIC = MIN_SCORE

    private class Cached(val stream: ResolvedStream, val savedAt: Long)

    private val cache = LruCache<String, Cached>(96)
    private val locks = ConcurrentHashMap<String, Any>()
    private val sources = CopyOnWriteArrayList<StreamSource>(listOf(NewPipeSource, AudiusSource))

    /**
     * Принудительный режим для ближайшего разрешения трека (ставится плеером после ошибки воспроизведения):
     *  - [Force.REFRESH]: забыть найденную ссылку (память + Room) и получить свежую. Закреплённый поток (pin) остаётся:
     *    берём тот же поток, но с новой подписанной ссылкой, и байты в дисковом кэше не смешиваются;
     *  - [Force.FALLBACK]: основной источник трека не работает — стереть его кэш и найти трек заново по «Артист — Название»
     *    через резервные источники (YouTube Music → SoundCloud → YouTube, без жёсткой проверки длительности),
     *    не выбирая тот же самый поток, который только что упал.
     * Режим одноразовый: снимается при первом же разрешении.
     */
    private enum class Force { NONE, REFRESH, FALLBACK }

    private val forced = ConcurrentHashMap<String, Force>()

    /** Клиент для коротких JSON-запросов: общий пул соединений, но с жёстким общим таймаутом. */
    private val http: OkHttpClient = MediaHttp.client.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    /** Вызывается из потока загрузчика, когда для трека [id] найден поток. */
    @Volatile
    var onResolved: ((id: String, stream: ResolvedStream) -> Unit)? = null

    /** Подключает свой источник; он проверяется раньше встроенных. */
    fun register(source: StreamSource) {
        sources.add(0, source)
    }

    // ── URI и ключи ──

    /**
     * [src] / [ext] / [durationMs] есть у треков каталога (MusicSource, id в источнике, длительность для проверки ±5 с);
     * у «голых» треков (по запросу агента) их нет, и работает прежний поиск по «артист + название».
     */
    fun metaUri(
        id: String,
        artist: String,
        title: String,
        src: String? = null,
        ext: String? = null,
        durationMs: Long = 0L
    ): Uri {
        val b = Uri.Builder()
            .scheme(SCHEME)
            .authority("track")
            .appendQueryParameter("id", id)
            .appendQueryParameter("artist", artist)
            .appendQueryParameter("title", title)
        if (src != null && ext != null) {
            b.appendQueryParameter("src", src).appendQueryParameter("ext", ext)
            if (durationMs > 0L) b.appendQueryParameter("dur", durationMs.toString())
        }
        return b.build()
    }

    fun isResolveUri(uri: Uri): Boolean = uri.scheme == SCHEME

    /** Локальный файл или content://: играется как есть. */
    fun isLocal(uri: Uri): Boolean = uri.scheme == "content" || uri.scheme == "file" || uri.scheme == "android.resource"

    /** Прямая ссылка на аудиофайл или поток по расширению (без запроса в сеть). */
    fun isDirectAudioUrl(url: String): Boolean {
        val u = try { Uri.parse(url.trim()) } catch (_: Exception) { return false }
        val scheme = u.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val path = u.path?.lowercase() ?: return false
        return AUDIO_EXTENSIONS.any { path.endsWith(it) }
    }

    /** Стоит ли класть этот запрос в дисковый кэш: треки по метаданным и файлы по прямой ссылке, но не бесконечное радио. */
    fun isCacheable(uri: Uri): Boolean = isResolveUri(uri) || isDirectAudioUrl(uri.toString())

    /** Стабильный ключ дискового кэша трека: не зависит от подписанной ссылки, которая меняется при каждом разрешении. */
    fun cacheKeyOf(artist: String, title: String): String = "jt:${norm(artist)}|${norm(title)}"

    /** Трек каталога ключуется своим id («SPOTIFY:abc»): версии одной песни из разных источников не смешиваются в кэше. */
    fun cacheKeyOf(uri: Uri): String =
        if (uri.getQueryParameter("src") != null) "jt:" + uri.getQueryParameter("id").orEmpty()
        else cacheKeyOf(uri.getQueryParameter("artist").orEmpty(), uri.getQueryParameter("title").orEmpty())

    /** Забывает найденную ссылку (истекла или дала 403): следующее открытие разрешит её заново. */
    fun invalidate(uri: Uri) {
        if (!isResolveUri(uri)) return
        cache.remove(cacheKeyOf(uri))
        if (uri.getQueryParameter("src") != null) MusicStreamResolver.invalidate(uri.getQueryParameter("id").orEmpty())
    }

    /** Следующее разрешение трека идёт мимо всех кэшей ссылок (память, Room): ссылка протухла, дала 403 / 410 или таймаут. */
    fun forceRefresh(uri: Uri) {
        if (!isResolveUri(uri)) return
        invalidate(uri)
        forced[cacheKeyOf(uri)] = Force.REFRESH
    }

    /** Основной источник не отдаёт поток: следующее разрешение ищет трек заново через резервные источники. */
    fun forceFallback(uri: Uri) {
        if (!isResolveUri(uri)) return
        invalidate(uri)
        forced[cacheKeyOf(uri)] = Force.FALLBACK
    }

    /** Сброс ссылок в памяти (после очистки кэша). */
    fun clearLinks() = cache.evictAll()

    // ── без цензуры ──

    /** Ищет другую версию без цензуры (блокирующе, только Dispatchers.IO). Кэш не трогает. */
    fun findUncensored(uri: Uri): ResolvedStream? {
        if (!isResolveUri(uri)) return null
        val avoid = HashSet<String>()
        AudioCache.pinOf(cacheKeyOf(uri))?.split('|')?.getOrNull(1)?.let(avoid::add)
        uri.getQueryParameter("ext")?.let(avoid::add)
        return StreamMatcher.matchUncensored(
            uri.getQueryParameter("artist").orEmpty(), uri.getQueryParameter("title").orEmpty(),
            uri.getQueryParameter("dur")?.toLongOrNull() ?: 0L, avoid
        )
    }

    /** Заменяет старый pin / кэш / ссылку найденной версией. */
    fun forceUncensored(uri: Uri, stream: ResolvedStream) {
        val key = cacheKeyOf(uri)
        val id = uri.getQueryParameter("id").orEmpty()
        forced.remove(key)
        invalidate(uri)
        AudioCache.evict(key)
        if (uri.getQueryParameter("src") != null) MusicStreamResolver.saveLink(id, stream)
        publish(id, key, stream, savePin = true)
    }

    // ── разрешение ──

    /**
     * Блокирующее разрешение URI вида jarvis-resolve://. Только из фонового потока.
     * Порядок: память (90 минут) → ссылка из Room → закреплённый поток из кэша → поиск по источникам:
     * свой источник трека → резервный поиск по «Артист — Название» → прочие встроенные источники (Audius).
     * Параллельные запросы одного трека (перемотка, предзагрузка) ждут друг друга и не ищут дважды.
     * После ошибки воспроизведения плеер включает [Force.REFRESH] / [Force.FALLBACK] (см. [forceRefresh], [forceFallback]).
     */
    @Throws(IOException::class)
    fun resolveBlocking(uri: Uri): ResolvedStream {
        val id = uri.getQueryParameter("id").orEmpty()
        val artist = uri.getQueryParameter("artist").orEmpty()
        val title = uri.getQueryParameter("title").orEmpty()
        if (title.isBlank()) throw NoStreamException("У трека нет названия — искать поток не по чему")
        val key = cacheKeyOf(uri)
        val src = uri.getQueryParameter("src")
        val ext = uri.getQueryParameter("ext").orEmpty()
        val durationMs = uri.getQueryParameter("dur")?.toLongOrNull() ?: 0L

        synchronized(locks.getOrPut(key) { Any() }) {
            val force = forced.remove(key) ?: Force.NONE
            if (force == Force.NONE) {
                val hit = cache.get(key)
                if (hit != null && System.currentTimeMillis() - hit.savedAt < CACHE_TTL_MS) {
                    onResolved?.invoke(id, hit.stream)
                    return hit.stream
                }
            } else {
                cache.remove(key)
            }
            val who = if (artist.isBlank()) title else "$artist — $title"

            // 0) трек каталога: живая ссылка из Room (5 часов) — без поиска и без сети (не при принудительном обновлении)
            if (src != null && force == Force.NONE) {
                MusicStreamResolver.cachedLink(id)?.let { link ->
                    cache.put(key, Cached(link, System.currentTimeMillis()))
                    onResolved?.invoke(id, link)
                    return link
                }
            }

            // потоки, которые только что отказали: в режиме FALLBACK резервный поиск их не выбирает
            val avoid = HashSet<String>()
            val pin = AudioCache.pinOf(key)
            if (force == Force.FALLBACK) {
                pin?.split('|')?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let(avoid::add)
                if (src == MusicSource.YOUTUBE.name || src == MusicSource.SOUNDCLOUD.name) if (ext.isNotBlank()) avoid.add(ext)
                AudioCache.evict(key)
            }

            // 1) поток, закреплённый за этим ключом в дисковом кэше: поиск не нужен, байты в кэше те же
            if (pin != null && force != Force.FALLBACK) {
                var network: IOException? = null
                for (source in sources) {
                    try {
                        val again = source.resolvePinned(pin)
                        if (again != null) {
                            if (src != null) MusicStreamResolver.saveLink(id, again)
                            return publish(id, key, again, savePin = false)
                        }
                    } catch (e: IOException) {
                        network = e
                    } catch (_: Exception) {
                    }
                }
                // нет связи — кэш не трогаем (треку можно доиграть из него); иначе поток пропал: чистим ключ
                if (network != null && force == Force.NONE) throw NoStreamException("Не нашёл поток для «$who»: нет связи с источниками")
                AudioCache.evict(key)
            }

            // 2) трек каталога: YouTube/SoundCloud по своей ссылке, остальные — подбор полного потока с проверкой длительности
            var lastError: IOException? = null
            if (src != null && force != Force.FALLBACK) {
                try {
                    val found = MusicStreamResolver.resolveFresh(src, ext, artist, title, durationMs)
                    if (found != null) {
                        MusicStreamResolver.saveLink(id, found)
                        return publish(id, key, found, savePin = true)
                    }
                } catch (e: IOException) {
                    lastError = e
                } catch (_: Exception) {
                }
            }

            // 3) резервный поиск по «Артист — Название»: YouTube Music → SoundCloud → YouTube, без жёсткой проверки длительности.
            //    Именно здесь трек оживает, когда основной источник не дал поток, вместо того чтобы улететь в пропуск.
            try {
                val found = StreamMatcher.matchLoose(artist, title, durationMs, avoid)
                if (found != null) {
                    if (src != null) MusicStreamResolver.saveLink(id, found)
                    return publish(id, key, found, savePin = true)
                }
            } catch (e: IOException) {
                lastError = e
            } catch (_: Exception) {
            }

            // 4) прочие встроенные источники (Audius и подключённые через register); NewPipe уже опрошен шагом 3
            for (source in sources) {
                if (source === NewPipeSource) continue
                try {
                    val found = source.find(artist, title)
                    if (found != null) return publish(id, key, found, savePin = !found.isPreview)
                } catch (e: IOException) {
                    lastError = e
                } catch (_: Exception) {
                    // сбой разбора ответа одного источника не должен ронять остальные
                }
            }
            throw NoStreamException(
                if (lastError != null) "Не нашёл поток для «$who»: нет связи с источниками"
                else "Не нашёл поток для «$who»"
            )
        }
    }

    private fun publish(id: String, key: String, stream: ResolvedStream, savePin: Boolean): ResolvedStream {
        cache.put(key, Cached(stream, System.currentTimeMillis()))
        val pin = stream.pin
        if (savePin && pin != null) AudioCache.setPin(key, pin)
        onResolved?.invoke(id, stream)
        return stream
    }

    // ── общие помощники для источников ──

    internal fun getJson(url: String): JSONObject {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IOException("пустой ответ")
            return JSONObject(body)
        }
    }

    internal fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    internal fun norm(s: String): String =
        s.lowercase()
            .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    /** Первый исполнитель из «A, B feat. C & D» для поискового запроса. */
    internal fun firstArtist(artist: String): String =
        artist.split(",", "&", " feat.", " feat ", " ft.", " x ").firstOrNull()?.trim().orEmpty()

    private fun artistTokens(artist: String): List<String> =
        artist.split(",", "&", " feat.", " feat ", " ft.", " x ")
            .map { norm(it) }
            .filter { it.isNotEmpty() }

    /** Оценка совпадения найденного трека с запрошенным: 0..100+. */
    internal fun score(wantArtist: String, wantTitle: String, gotArtist: String, gotTitle: String): Int {
        val wt = norm(wantTitle)
        val gt = norm(gotTitle)
        var s = 0
        s += when {
            wt.isEmpty() || gt.isEmpty() -> 0
            wt == gt -> 60
            gt.contains(wt) || wt.contains(gt) -> 38
            else -> {
                val a = wt.split(" ").toSet()
                val b = gt.split(" ").toSet()
                val common = a.intersect(b).size
                (30f * common / maxOf(a.size, b.size).coerceAtLeast(1)).toInt()
            }
        }
        val wanted = artistTokens(wantArtist)
        if (wanted.isEmpty()) {
            s += 12
        } else {
            val ga = norm(gotArtist)
            s += when {
                wanted.any { it == ga } -> 40
                wanted.any { ga.contains(it) || it.contains(ga) } && ga.isNotEmpty() -> 28
                else -> 0
            }
        }
        return s
    }

    internal fun accept(score: Int): Boolean = score >= MIN_SCORE

    private val AUDIO_EXTENSIONS = listOf(
        ".mp3", ".m4a", ".aac", ".ogg", ".oga", ".opus", ".flac", ".wav", ".weba", ".mka", ".amr", ".mp2"
    )

    // ── Audius: полные треки независимых артистов, ключ не нужен ──

    private object AudiusSource : StreamSource {
        override val name = "Audius"
        private const val PIN_PREFIX = "audius|"

        private fun streamUrl(id: String) = "https://api.audius.co/v1/tracks/$id/stream?app_name=JarvisBirfort"

        override fun find(artist: String, title: String): ResolvedStream? {
            val query = listOf(StreamResolver.firstArtist(artist), title).filter { it.isNotBlank() }.joinToString(" ")
            val json = StreamResolver.getJson("https://api.audius.co/v1/tracks/search?query=${StreamResolver.enc(query)}&limit=10&app_name=JarvisBirfort")
            val arr = json.optJSONArray("data") ?: return null
            var bestScore = -1
            var best: JSONObject? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (!o.optBoolean("is_streamable", true)) continue
                val who = o.optJSONObject("user")?.optString("name").orEmpty()
                val sc = StreamResolver.score(artist, title, who, o.optString("title"))
                if (sc > bestScore) {
                    bestScore = sc
                    best = o
                }
            }
            val pick = best ?: return null
            if (!StreamResolver.accept(bestScore)) return null
            val id = pick.optString("id")
            if (id.isBlank()) return null
            return ResolvedStream(
                url = streamUrl(id),
                source = name,
                isPreview = false,
                durationMs = pick.optLong("duration", 0L) * 1000L,
                pin = "$PIN_PREFIX$id"
            )
        }

        override fun resolvePinned(pin: String): ResolvedStream? {
            if (!pin.startsWith(PIN_PREFIX)) return null
            val id = pin.removePrefix(PIN_PREFIX)
            if (id.isBlank()) return null
            return ResolvedStream(url = streamUrl(id), source = name, isPreview = false, pin = pin)
        }
    }
}
