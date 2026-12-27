package com.jarvis.app.player

import kotlinx.coroutines.withContext
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.jarvis.app.ui.dotify.TrackArtworkCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Единый OkHttp-клиент для всего аудиотракта: воспроизведение (OkHttpDataSource), поиск потоков (StreamResolver),
 * запросы NewPipeExtractor и скачивание обложек. Один пул соединений и один набор настроек вместо нескольких.
 *
 * callTimeout у основного клиента намеренно не задан: он ограничивает весь вызов вместе с чтением тела и оборвал бы трек
 * посреди потока. Редиректы (в том числе http → https) следуют автоматически: потоки Audius и CDN часто отвечают 302.
 *
 * Обложки ([Artwork]) качаются отдельным клиентом с жёстким общим таймаутом, нормальным браузерным User-Agent,
 * Accept без AVIF (BitmapFactory его не знает до Android 12) и повторной попыткой с Referer, если CDN ответил 403.
 */
object MediaHttp {

    /** Обычный мобильный Chrome: часть CDN отдаёт 403 на «самодельные» User-Agent. */
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Mobile Safari/537.36"

    private const val IMAGE_ACCEPT = "image/jpeg,image/png,image/webp,image/*;q=0.8,*/*;q=0.5"
    private const val MAX_IMAGE_BYTES = 8 * 1024 * 1024

    val client: OkHttpClient by lazy {
        com.jarvis.app.cloud.SharedHttp.base.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Клиент для картинок и коротких текстовых запросов: тот же пул соединений, но общий таймаут на вызов. */
    private val shortClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    // ───────────────────────── адреса обложек ─────────────────────────

    /**
     * Приводит адрес обложки к виду, который точно скачается: «//cdn…» → https, http → https (cleartext у части CDN закрыт),
     * а миниатюры Google / SoundCloud подменяются на крупный размер.
     */
    fun normalizeUrl(raw: String): String {
        var u = raw.trim()
        if (u.startsWith("//")) u = "https:$u"
        if (u.startsWith("http://")) u = "https://" + u.removePrefix("http://")
        return upgradeSize(u)
    }

    private val googleSize = Regex("=[ws]\\d+(-h\\d+)?(-[a-zA-Z0-9]+)*$")

    private fun upgradeSize(u: String): String = when {
        // YouTube Music / Google: ...=w60-h60-l90-rj → крупная квадратная обложка
        (u.contains("googleusercontent.com") || u.contains("ggpht.com")) && googleSize.containsMatchIn(u) ->
            u.replace(googleSize, "=w544-h544-l90-rj")
        // SoundCloud: ...-large.jpg (100×100) → -t500x500.jpg
        u.contains("sndcdn.com") && u.contains("-large.") -> u.replace("-large.", "-t500x500.")
        else -> u
    }

    /** Referer, который ждут отдельные CDN (Яндекс, VK) — ставится только со второй попытки, после 403. */
    private fun refererFor(url: String): String? = when {
        url.contains("avatars.yandex.net") || url.contains("yandex.") -> "https://music.yandex.ru/"
        url.contains("userapi.com") || url.contains("vk.com") || url.contains("vkuser") -> "https://vk.com/"
        url.contains("sndcdn.com") -> "https://soundcloud.com/"
        url.contains("ytimg.com") || url.contains("googleusercontent.com") || url.contains("ggpht.com") -> "https://music.youtube.com/"
        url.contains("dzcdn.net") || url.contains("deezer.com") -> "https://www.deezer.com/"
        url.contains("scdn.co") || url.contains("spotify") -> "https://open.spotify.com/"
        else -> null
    }

    // ───────────────────────── запросы ─────────────────────────

    /** Блокирующее скачивание картинки. null — недоступна (после одной повторной попытки с Referer). */
    fun getImageBytes(url: String): ByteArray? {
        val u = normalizeUrl(url)
        val first = fetchImage(u, null)
        if (first.bytes != null) return first.bytes
        // 403/401/429 или пустой ответ: пробуем «как из браузера со страницы сервиса»
        val ref = refererFor(u) ?: return null
        if (first.code in setOf(400, 401, 403, 429) || first.code == 0) return fetchImage(u, ref).bytes
        return null
    }

    private class ImageResult(val bytes: ByteArray?, val code: Int)

    private fun fetchImage(url: String, referer: String?): ImageResult = try {
        val b = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", IMAGE_ACCEPT)
            .header("Accept-Language", "ru,en;q=0.8")
        if (referer != null) b.header("Referer", referer)
        shortClient.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) return@use ImageResult(null, r.code)
            val body = r.body ?: return@use ImageResult(null, 0)
            if (body.contentLength() > MAX_IMAGE_BYTES) return@use ImageResult(null, 0)
            val bytes = body.bytes()
            if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) ImageResult(null, 0) else ImageResult(bytes, r.code)
        }
    } catch (_: IOException) {
        ImageResult(null, 0)
    } catch (_: IllegalArgumentException) {
        ImageResult(null, 0) // кривой URL
    }

    /** Короткий текстовый GET (JSON и HTML) с браузерным User-Agent. null — не удалось. */
    fun getText(url: String, headers: Map<String, String> = emptyMap()): String? = try {
        val b = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        for ((k, v) in headers) b.header(k, v)
        shortClient.newCall(b.build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    } catch (_: Exception) {
        null
    }

    // ───────────────────────── кэш обложек ─────────────────────────

    /**
     * Общий кэш обложек по URL: один на мини-плеер, большой плеер, Dynamic Island, шторку/экран блокировки и списки
     * поиска. Обложка, показанная в выдаче, в плеере появляется мгновенно, без второго запроса в сеть.
     *
     *  - память: LruCache по размеру в байтах (1/10 кучи, 6–48 МБ), декодирование до ~512 px по короткой стороне;
     *  - параллельные запросы одного URL объединяются;
     *  - неудача запоминается на 90 секунд (чтобы битая ссылка не долбила сеть при каждой перерисовке).
     */
    object Artwork {
        private const val TARGET_PX = 512
        private const val NEGATIVE_TTL_MS = 90_000L

        private val mem = object : LruCache<String, Bitmap>(
            (Runtime.getRuntime().maxMemory() / 10L).toInt().coerceIn(6 shl 20, 48 shl 20)
        ) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
        }

        private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()
        private val failed = ConcurrentHashMap<String, Long>()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val gate = Semaphore(6)

        private const val THUMB_PX = 160
        private val thumbs = object : LruCache<String, Bitmap>(8 shl 20) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
        }

        fun peekThumb(url: String?): Bitmap? {
            if (url.isNullOrBlank()) return null
            return thumbs.get(normalizeUrl(url)) ?: peek(url)
        }

        /** Миниатюра для строк списков: декодируется сразу маленькой и не занимает кэш больших обложек. */
        suspend fun loadThumb(url: String?): Bitmap? {
            if (url.isNullOrBlank()) return null
            peekThumb(url)?.let { return it }
            val key = normalizeUrl(url)
            failed[key]?.let { if (System.currentTimeMillis() - it < NEGATIVE_TTL_MS) return null }
            return withContext(Dispatchers.IO) {
                gate.withPermit {
                    thumbs.get(key) ?: run {
                        val bmp = runCatching { getImageBytes(key)?.let { decode(it, THUMB_PX) } }.getOrNull()
                        if (bmp != null) thumbs.put(key, bmp) else failed[key] = System.currentTimeMillis()
                        bmp
                    }
                }
            }
        }

        /** Мгновенная проверка памяти: без сети, диска и блокировок. */
        fun peek(url: String?): Bitmap? {
            if (url.isNullOrBlank()) return null
            return mem.get(normalizeUrl(url))?.takeIf { !it.isRecycled }
        }

        fun put(url: String, bmp: Bitmap) {
            if (url.isNotBlank() && !bmp.isRecycled) mem.put(normalizeUrl(url), bmp)
        }

        /** Обложка из памяти или из сети. null — недоступна. */
        suspend fun load(url: String?): Bitmap? {
            if (url.isNullOrBlank()) return null
            val key = normalizeUrl(url)
            mem.get(key)?.takeIf { !it.isRecycled }?.let { return it }
            failed[key]?.let { if (System.currentTimeMillis() - it < NEGATIVE_TTL_MS) return null }

            val fresh = CompletableDeferred<Bitmap?>()
            val existing = inFlight.putIfAbsent(key, fresh)
            val job = existing ?: fresh.also {
                scope.launch {
                    try {
                        it.complete(download(key))
                    } catch (_: Throwable) {
                        it.complete(null)
                    } finally {
                        inFlight.remove(key)
                    }
                }
            }
            return job.await()
        }

        /** То же, но блокирующе: для потоков загрузчика Media3 (BitmapLoader сессии). */
        fun loadBlocking(url: String?): Bitmap? = runBlocking(Dispatchers.IO) { load(url) }

        /** Греет кэш заранее (следующие треки очереди); результат не нужен. */
        fun prefetch(url: String?) {
            if (url.isNullOrBlank() || peek(url) != null) return
            scope.launch { load(url) }
        }

        private suspend fun download(key: String): Bitmap? = gate.withPermit {
            mem.get(key)?.takeIf { !it.isRecycled }?.let { return@withPermit it }
            var bmp: Bitmap? = null
            // одна повторная попытка: первый запрос часто тонет на «холодном» соединении к CDN
            for (attempt in 0..1) {
                val bytes = getImageBytes(key)
                bmp = bytes?.let { decode(it) }
                if (bmp != null) break
            }
            if (bmp != null) {
                mem.put(key, bmp)
                failed.remove(key)
            } else {
                failed[key] = System.currentTimeMillis()
            }
            bmp
        }

        /** Декодирование с inSampleSize: сторона не меньше [TARGET_PX]. WebP/JPEG/PNG понимает сам BitmapFactory. */
        fun decode(bytes: ByteArray, targetPx: Int = TARGET_PX): Bitmap? = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                null
            } else {
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= targetPx && bounds.outHeight / (sample * 2) >= targetPx) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * Единая точка получения обложки трека для UI: сначала по URL из метаданных каталога (общий кэш [MediaHttp.Artwork]),
 * затем запасной поиск iTunes/Deezer по «Артист — Название» ([TrackArtworkCache]).
 */
object JarvisArtwork {

    fun peek(url: String?, artist: String, title: String): Bitmap? =
        MediaHttp.Artwork.peek(url) ?: TrackArtworkCache.peek(artist, title)

    suspend fun load(ctx: Context, url: String?, artist: String, title: String): Bitmap? {
        if (!url.isNullOrBlank()) {
            TrackArtworkCache.registerCover(artist, title, url)
            MediaHttp.Artwork.load(url)?.let { return it }
        }
        return TrackArtworkCache.get(ctx, artist, title)
    }
}
