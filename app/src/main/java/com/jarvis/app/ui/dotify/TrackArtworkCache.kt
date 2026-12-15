package com.jarvis.app.ui.dotify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.jarvis.app.island.LyricsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Кэшируемая подгрузка обложек по паре «исполнитель — название» для Очереди, Библиотеки, Истории и пилюли «Далее».
 *
 * - память: LruCache на 100 обложек;
 * - диск: cacheDir/track_art_cache, имя файла — SHA-256 ключа "cleanArtist|cleanTitle";
 * - параллельные запросы одного и того же трека объединяются (дедупликация по ключу);
 * - ненайденные треки запоминаются на 10 минут (негативный кэш), ошибки сети в него не попадают;
 * - источники: iTunes Search API, затем Deezer Search API; на весь поиск — не более 4 секунд.
 */
object TrackArtworkCache {

    private const val DIR = "track_art_cache"
    private const val TIMEOUT_MS = 4000L
    private const val NEGATIVE_TTL_MS = 10 * 60 * 1000L
    private const val TARGET_PX = 256

    private enum class Outcome { FOUND, NOT_FOUND, ERROR }

    private class Loaded(val bitmap: Bitmap?, val outcome: Outcome)

    private val memory = LruCache<String, Bitmap>(100)
    private val inFlight = HashMap<String, Deferred<Bitmap?>>()
    private val negative = HashMap<String, Long>()
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val netGate = Semaphore(4)
    /** Обложки, которые уже пришли вместе с метаданными поиска (Spotify, Deezer, Yandex...): сеть для их поиска не нужна. */
    private val knownCovers = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun registerCover(artist: String, title: String, url: String?) {
        if (!url.isNullOrBlank()) knownCovers[key(artist, title)] = url
    }

    /** Ключ кэша: очищенные исполнитель и название в нижнем регистре. */
    fun key(artist: String, title: String): String =
        (LyricsRepository.cleanArtist(artist) + "|" + LyricsRepository.cleanTitle(title)).lowercase().trim()

    /** Мгновенная проверка памяти без сети и диска. */
    fun peek(artist: String, title: String): Bitmap? {
        if (artist.isBlank() && title.isBlank()) return null
        return memory.get(key(artist, title))
    }

    /** Обложка из памяти, с диска или из сети; null — не найдена (или ещё недоступна сеть). */
    suspend fun get(context: Context, artist: String, title: String): Bitmap? {
        if (title.isBlank()) return null
        val k = key(artist, title)
        if (k == "|" || k.isBlank()) return null
        memory.get(k)?.let { return it }

        val deferred = synchronized(lock) {
            val failedAt = negative[k]
            if (failedAt != null) {
                if (System.currentTimeMillis() - failedAt < NEGATIVE_TTL_MS) return null
                negative.remove(k)
            }
            inFlight[k] ?: scope.async {
                try {
                    load(context.applicationContext, k, artist, title)
                } finally {
                    synchronized(lock) { inFlight.remove(k) }
                }
            }.also { inFlight[k] = it }
        }
        return deferred.await()
    }

    private suspend fun load(ctx: Context, k: String, artist: String, title: String): Bitmap? {
        val file = File(File(ctx.cacheDir, DIR), sha256(k) + ".jpg")
        if (file.isFile) {
            val fromDisk = try { decodeSampled(file.readBytes()) } catch (_: Throwable) { null }
            if (fromDisk != null) {
                memory.put(k, fromDisk)
                return fromDisk
            }
            file.delete()
        }

        val res = withTimeoutOrNull(TIMEOUT_MS) {
            netGate.withPermit { withContext(Dispatchers.IO) { fetch(artist, title) } }
        } ?: Loaded(null, Outcome.ERROR)

        val bmp = res.bitmap
        if (bmp != null) {
            memory.put(k, bmp)
            try {
                file.parentFile?.mkdirs()
                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            } catch (_: Throwable) {
            }
        } else if (res.outcome == Outcome.NOT_FOUND) {
            synchronized(lock) { negative[k] = System.currentTimeMillis() }
        }
        return bmp
    }

    private fun fetch(artist: String, title: String): Loaded {
        val a = LyricsRepository.cleanArtist(artist)
        val t = LyricsRepository.cleanTitle(title)
        val query = "$a $t".trim()
        if (query.isBlank()) return Loaded(null, Outcome.NOT_FOUND)
        val q = URLEncoder.encode(query, "UTF-8")
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        var errored = false

        // 0) обложка из метаданных самого источника поиска
        knownCovers[key(artist, title)]?.let { known ->
            val bmp = httpBytes(known)?.let { decodeSampled(it) }
            if (bmp != null) return Loaded(bmp, Outcome.FOUND)
        }

        // 1) iTunes
        try {
            val json = httpText("https://itunes.apple.com/search?term=$q&entity=song&limit=1")
            if (json == null) errored = true
            else {
                val url = JSONObject(json).optJSONArray("results")?.optJSONObject(0)
                    ?.optString("artworkUrl100").orEmpty()
                if (url.isNotBlank()) {
                    val bytes = httpBytes(url.replace("100x100bb", "300x300bb"))
                    val bmp = bytes?.let { decodeSampled(it) }
                    if (bmp != null) return Loaded(bmp, Outcome.FOUND)
                    if (bytes == null) errored = true
                }
            }
        } catch (_: Throwable) {
            errored = true
        }

        // 2) Deezer
        if (System.currentTimeMillis() < deadline) {
            try {
                val json = httpText("https://api.deezer.com/search?q=$q&limit=1")
                if (json == null) errored = true
                else {
                    val url = JSONObject(json).optJSONArray("data")?.optJSONObject(0)
                        ?.optJSONObject("album")?.optString("cover_medium").orEmpty()
                    if (url.isNotBlank()) {
                        val bytes = httpBytes(url)
                        val bmp = bytes?.let { decodeSampled(it) }
                        if (bmp != null) return Loaded(bmp, Outcome.FOUND)
                        if (bytes == null) errored = true
                    }
                }
            } catch (_: Throwable) {
                errored = true
            }
        } else {
            errored = true
        }
        return Loaded(null, if (errored) Outcome.ERROR else Outcome.NOT_FOUND)
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 2000
        c.readTimeout = 2500
        c.setRequestProperty("User-Agent", "birfort/4.7 (com.jarvis.app)")
        return c
    }

    private fun httpText(url: String): String? {
        val c = open(url)
        return try {
            if (c.responseCode !in 200..299) null else c.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            c.disconnect()
        }
    }

    private fun httpBytes(url: String): ByteArray? {
        val c = open(url)
        return try {
            if (c.responseCode !in 200..299) null else c.inputStream.use { it.readBytes() }
        } catch (_: Throwable) {
            null
        } finally {
            c.disconnect()
        }
    }

    /** Декодирует картинку с inSampleSize так, чтобы сторона была около 256 px. */
    private fun decodeSampled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= TARGET_PX && bounds.outHeight / (sample * 2) >= TARGET_PX) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/**
 * Обложка трека для списков и пилюли «Далее»: сначала встроенная [embedded] (если есть), иначе
 * подгружается и кэшируется по исполнителю и названию. Пока грузится или не найдена — null (показывайте иконку).
 */
@Composable
fun rememberTrackArtwork(artist: String, title: String, embedded: Bitmap? = null): Bitmap? {
    val ctx = LocalContext.current.applicationContext
    val loaded by produceState<Bitmap?>(
        initialValue = TrackArtworkCache.peek(artist, title),
        artist, title, embedded == null
    ) {
        if (embedded != null) return@produceState
        value = TrackArtworkCache.get(ctx, artist, title)
    }
    return embedded ?: loaded
}
