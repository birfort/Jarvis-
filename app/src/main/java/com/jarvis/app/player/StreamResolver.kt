package com.jarvis.app.player

import android.net.Uri
import android.util.LruCache
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** Готовый к воспроизведению поток. [isPreview] = true, если источник отдаёт только фрагмент трека. */
data class ResolvedStream(
    val url: String,
    val source: String,
    val isPreview: Boolean,
    val durationMs: Long = 0L
)

/** Поток не найден ни одним источником. Сообщение показывается пользователю как есть. */
class NoStreamException(message: String) : IOException(message)

/** Источник аудиопотоков по метаданным. Вызывается из фонового потока загрузчика ExoPlayer, поэтому блокирующий. */
interface StreamSource {
    val name: String

    @Throws(IOException::class)
    fun find(artist: String, title: String): ResolvedStream?
}

/**
 * Превращает «трек без ссылки» в аудиопоток.
 *
 * Трек без streamUri кладётся в плейлист ExoPlayer как URI вида jarvis-resolve://track?id=..&artist=..&title=..,
 * а настоящая ссылка подставляется лениво через ResolvingDataSource в момент загрузки (см. JarvisAudioPlayer).
 * Поэтому очередь строится мгновенно, а поиск потока идёт только для тех треков, до которых дошла загрузка.
 *
 * Встроенные источники: Audius (полные треки, ключ не нужен) и 30-секундные превью Deezer как последний запасной
 * вариант. Свой источник подключается через [register].
 */
object StreamResolver {
    const val SCHEME = "jarvis-resolve"

    private const val USER_AGENT = "JarvisBirfort/10 (Android)"
    private const val CACHE_TTL_MS = 15 * 60_000L
    private const val MIN_SCORE = 55

    private class Cached(val stream: ResolvedStream, val savedAt: Long)

    private val cache = LruCache<String, Cached>(96)
    private val sources = CopyOnWriteArrayList<StreamSource>(listOf(AudiusSource, DeezerPreviewSource))

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Вызывается из потока загрузчика, когда для трека [id] найден поток. */
    @Volatile
    var onResolved: ((id: String, stream: ResolvedStream) -> Unit)? = null

    /** Подключает свой источник; он проверяется раньше встроенных. */
    fun register(source: StreamSource) {
        sources.add(0, source)
    }

    // ── URI ──

    fun metaUri(id: String, artist: String, title: String): Uri =
        Uri.Builder()
            .scheme(SCHEME)
            .authority("track")
            .appendQueryParameter("id", id)
            .appendQueryParameter("artist", artist)
            .appendQueryParameter("title", title)
            .build()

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

    // ── разрешение ──

    /**
     * Блокирующее разрешение URI вида jarvis-resolve://. Только из фонового потока.
     * Результат кэшируется на 15 минут: ExoPlayer заново открывает источник при каждой перемотке.
     */
    @Throws(IOException::class)
    fun resolveBlocking(uri: Uri): ResolvedStream {
        val id = uri.getQueryParameter("id").orEmpty()
        val artist = uri.getQueryParameter("artist").orEmpty()
        val title = uri.getQueryParameter("title").orEmpty()
        if (title.isBlank()) throw NoStreamException("У трека нет названия — искать поток не по чему")
        val key = "${norm(artist)}|${norm(title)}"

        val hit = cache.get(key)
        if (hit != null && System.currentTimeMillis() - hit.savedAt < CACHE_TTL_MS) {
            onResolved?.invoke(id, hit.stream)
            return hit.stream
        }

        var lastError: IOException? = null
        for (source in sources) {
            try {
                val found = source.find(artist, title)
                if (found != null) {
                    cache.put(key, Cached(found, System.currentTimeMillis()))
                    onResolved?.invoke(id, found)
                    return found
                }
            } catch (e: IOException) {
                lastError = e
            } catch (_: Exception) {
                // сбой разбора ответа одного источника не должен ронять остальные
            }
        }
        val who = if (artist.isBlank()) title else "$artist — $title"
        throw NoStreamException(
            if (lastError != null) "Не нашёл поток для «$who»: нет связи с источниками"
            else "Не нашёл поток для «$who»"
        )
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
                url = "https://api.audius.co/v1/tracks/$id/stream?app_name=JarvisBirfort",
                source = name,
                isPreview = false,
                durationMs = pick.optLong("duration", 0L) * 1000L
            )
        }
    }

    // ── Deezer: только 30-секундные превью, используется как последний запасной вариант ──

    private object DeezerPreviewSource : StreamSource {
        override val name = "Deezer"

        override fun find(artist: String, title: String): ResolvedStream? {
            val a = StreamResolver.firstArtist(artist)
            val strict = if (a.isNotBlank()) "artist:\"$a\" track:\"$title\"" else "track:\"$title\""
            return search(artist, title, strict) ?: search(artist, title, "$a $title".trim())
        }

        private fun search(artist: String, title: String, q: String): ResolvedStream? {
            val json = StreamResolver.getJson("https://api.deezer.com/search?q=${StreamResolver.enc(q)}&limit=10")
            val arr = json.optJSONArray("data") ?: return null
            var bestScore = -1
            var best: JSONObject? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("preview").isBlank()) continue
                val who = o.optJSONObject("artist")?.optString("name").orEmpty()
                val sc = StreamResolver.score(artist, title, who, o.optString("title"))
                if (sc > bestScore) {
                    bestScore = sc
                    best = o
                }
            }
            val pick = best ?: return null
            if (!StreamResolver.accept(bestScore)) return null
            return ResolvedStream(
                url = pick.optString("preview"),
                source = name,
                isPreview = true,
                durationMs = 30_000L
            )
        }
    }
}
