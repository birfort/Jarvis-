package com.jarvis.app.music

import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import android.content.Context
import android.content.SharedPreferences
import com.jarvis.app.player.MediaHttp
import com.jarvis.app.player.ResolvedStream
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import kotlin.math.abs

/**
 * Единственная точка входа в NewPipeExtractor: инициализация (через наш OkHttpClient), поиск и извлечение аудиопотока.
 * Всё блокирующее: вызывается из фоновых потоков (Dispatchers.IO репозитория или поток загрузчика ExoPlayer).
 */
object NewPipeClient {

    val youtube: StreamingService get() = ServiceList.YouTube
    val soundcloud: StreamingService get() = ServiceList.SoundCloud

    @Volatile
    private var ready = false

    fun ensureInit() {
        if (ready) return
        synchronized(this) {
            if (!ready) {
                NewPipe.init(OkDownloader, Localization("ru", "UA"), ContentCountry("UA"))
                ready = true
            }
        }
    }

    /** Поиск с фильтром сервиса (YouTube: music_songs / music_albums / music_artists / videos; SoundCloud: tracks / albums / users). */
    fun search(service: StreamingService, query: String, filter: String): List<InfoItem> {
        ensureInit()
        return try {
            val handler = service.searchQHFactory.fromQuery(query, listOf(filter), "")
            val extractor = service.getSearchExtractor(handler)
            extractor.fetchPage()
            extractor.initialPage.items
        } catch (e: IOException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun thumb(images: List<Image>?): String? =
        images?.maxByOrNull { it.height.coerceAtLeast(0) }?.url

    /** Имя сервиса в «паспорте» потока: yt | sc. */
    private fun tag(service: StreamingService) = if (service.serviceId == ServiceList.SoundCloud.serviceId) "sc" else "yt"

    private fun serviceOf(tag: String) = if (tag == "sc") soundcloud else youtube

    /**
     * Полный аудиопоток страницы [pageUrl]. [wantFormat]/[wantKbps] — повторить ранее выбранный поток (по паспорту);
     * без них берётся M4A с лучшим битрейтом, иначе Opus, WebM, MP3. HLS и DASH не берём: нужны прогрессивные ссылки.
     */
    fun audio(service: StreamingService, pageUrl: String, wantFormat: String? = null, wantKbps: Int = 0): ResolvedStream? {
        ensureInit()
        // SoundCloud: сначала свой клиент со свежим client_id (см. SoundCloudClient), потом прежний путь через экстрактор
        if (service.serviceId == ServiceList.SoundCloud.serviceId) {
            try {
                SoundCloudClient.audio(pageUrl)?.let { return it }
            } catch (e: IOException) {
                // нет связи: экстрактор тоже не дотянется, но пробуем: у него свой путь к тому же CDN
            } catch (_: Exception) {
            }
        }
        val info = StreamInfo.getInfo(service, pageUrl)
        val stream = choose(info.audioStreams, wantFormat, wantKbps) ?: return null
        val url = stream.content
        if (url.isNullOrBlank()) return null
        val format = stream.format?.name ?: "UNKNOWN"
        val t = tag(service)
        return ResolvedStream(
            url = url,
            source = if (t == "sc") "SoundCloud" else "YouTube",
            isPreview = false,
            durationMs = info.duration.coerceAtLeast(0L) * 1000L,
            pin = "$t|$pageUrl|$format|${kbps(stream)}",
            userAgent = if (t == "yt") youtubeUserAgent(url) else null
        )
    }

    /** Восстановить поток по паспорту «yt|url|FORMAT|kbps» / «sc|...»; null — паспорт чужой. */
    fun audioPinned(pin: String): ResolvedStream? {
        val p = pin.split('|')
        if (p.size < 4 || (p[0] != "yt" && p[0] != "sc")) return null
        return audio(serviceOf(p[0]), p[1], p[2], p[3].toIntOrNull() ?: 0)
    }

    private fun kbps(s: AudioStream): Int = s.averageBitrate.coerceAtLeast(0)

    private fun choose(all: List<AudioStream>, wantFormat: String?, wantKbps: Int): AudioStream? {
        val playable = all.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        if (wantFormat != null) {
            val closest = playable.filter { it.format?.name == wantFormat }
                .minByOrNull { abs(kbps(it) - wantKbps) } ?: return null
            return if (abs(kbps(closest) - wantKbps) <= 8) closest else null
        }
        fun top(f: MediaFormat) = playable.filter { it.format == f }.maxByOrNull { kbps(it) }
        return top(MediaFormat.M4A) ?: top(MediaFormat.WEBMA_OPUS) ?: top(MediaFormat.WEBMA) ?: top(MediaFormat.MP3)
    }

    /**
     * Ссылки googlevideo привязаны к клиенту (ANDROID / IOS) и ждут его User-Agent. Берём тот же, что использует экстрактор,
     * через рефлексию: сборка не зависит от имён служебных методов. Не нашли — null (будет обычный Chrome-UA).
     */
    private fun youtubeUserAgent(url: String): String? = try {
        val helper = Class.forName("org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper")
        val localizationClass = Class.forName("org.schabi.newpipe.extractor.localization.Localization")
        fun isUrl(method: String) = helper.getMethod(method, String::class.java).invoke(null, url) as Boolean
        fun agent(method: String) = helper.getMethod(method, localizationClass).invoke(null, null as Any?) as String
        when {
            isUrl("isAndroidStreamingUrl") -> agent("getAndroidUserAgent")
            isUrl("isIosStreamingUrl") -> agent("getIosUserAgent")
            else -> null
        }
    } catch (_: Throwable) {
        null
    }

    /** Downloader для NewPipeExtractor поверх общего OkHttp-клиента. */
    private object OkDownloader : Downloader() {
        @Throws(IOException::class, ReCaptchaException::class)
        override fun execute(request: Request): Response {
            val method = request.httpMethod()
            val url = request.url()
            val data = request.dataToSend()
            val body: RequestBody? = when {
                data != null -> data.toRequestBody(null)
                method.equals("POST", true) || method.equals("PUT", true) -> ByteArray(0).toRequestBody(null)
                else -> null
            }
            val builder = okhttp3.Request.Builder().method(method, body).url(url)
            var hasAgent = false
            for ((header, values) in request.headers()) {
                builder.removeHeader(header)
                for (v in values) builder.addHeader(header, v)
                if (header.equals("User-Agent", true)) hasAgent = true
            }
            if (!hasAgent) builder.header("User-Agent", MediaHttp.USER_AGENT)

            return MediaHttp.client.newCall(builder.build()).execute().use { resp ->
                if (resp.code == 429) throw ReCaptchaException("reCaptcha Challenge requested", url)
                val text = resp.body?.string()
                Response(resp.code, resp.message, resp.headers.toMultimap(), text, resp.request.url.toString())
            }
        }
    }
}


// ============================================================================
// SOUNDCLOUD: собственный клиент api-v2 с автоматическим client_id.
//
// Раньше SoundCloud отдавал пустую выдачу: NewPipeExtractor держит свой client_id, который устаревает, а любую ошибку
// разбора NewPipeClient.search превращает в emptyList(). Теперь:
//  1) client_id парсится из JS-бандлов главной страницы soundcloud.com (<script src="https://a-v2.sndcdn.com/assets/*.js">);
//  2) он кэшируется в памяти и в SharedPreferences (переживает перезапуск), через [CLIENT_TTL_MS] обновляется заранее;
//  3) при ответе 401/403 id считается протухшим: берётся новый и запрос повторяется один раз;
//  4) свежий id подкладывается и в сам NewPipeExtractor (best effort, через рефлексию), чтобы его запасной путь тоже ожил.
// Поиск и потоки работают из коробки, без ручных настроек.
// ============================================================================

/** Трек SoundCloud из выдачи api-v2. [url] — permalink страницы (он же externalId трека каталога). */
class ScTrack(val id: Long, val url: String, val title: String, val artist: String, val coverUrl: String?, val durationMs: Long)

class ScAlbum(val url: String, val title: String, val artist: String, val coverUrl: String?, val trackCount: Int)

class ScUser(val url: String, val name: String, val avatarUrl: String?, val followers: Long)

/** Ответ api-v2 с кодом ошибки: по нему решается, нужно ли обновить client_id. */
class ScHttpException(val code: Int) : IOException("SoundCloud: HTTP $code")

object SoundCloudClient {

    private const val HOME = "https://soundcloud.com"
    private const val API = "https://api-v2.soundcloud.com"
    private const val PREFS = "jarvis_soundcloud"
    private const val KEY_ID = "client_id"
    private const val KEY_AT = "client_id_at"

    /** Сколько живёт найденный client_id до плановой проверки. Реально SoundCloud меняет его раз в недели. */
    private const val CLIENT_TTL_MS = 12L * 60L * 60L * 1000L
    /** Не чаще раза в минуту ходим за новым id: иначе при недоступной сети каждый запрос поиска тянул бы главную страницу. */
    private const val REFRESH_COOLDOWN_MS = 60_000L

    private val scriptSrc = Regex("<script[^>]+src=\"(https://[a-z0-9.-]*sndcdn\\.com/assets/[^\"]+\\.js)\"")
    private val idPatterns = listOf(
        Regex("[,{(\\s]client_id\\s*:\\s*\"([A-Za-z0-9]{32})\""),
        Regex("client_id=([A-Za-z0-9]{32})"),
        Regex("\"client_id\"\\s*:\\s*\"([A-Za-z0-9]{32})\"")
    )

    private val http: okhttp3.OkHttpClient by lazy {
        MediaHttp.client.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var clientId: String? = null
    @Volatile private var clientIdAt = 0L
    @Volatile private var lastRefreshTry = 0L

    /** Подключает хранилище: сохранённый id подхватывается сразу, без обращения к сети. Идемпотентно. */
    fun attach(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = p
            val saved = p.getString(KEY_ID, null)
            if (clientId == null && !saved.isNullOrBlank()) {
                clientId = saved
                clientIdAt = p.getLong(KEY_AT, 0L)
                pushToNewPipe(saved)
            }
        }
    }

    // ── client_id ──

    /** Действующий client_id: из кэша, а если его нет или он состарился — из JS-бандлов soundcloud.com. */
    @Throws(IOException::class)
    fun clientId(): String {
        val cur = clientId
        val fresh = cur != null && System.currentTimeMillis() - clientIdAt < CLIENT_TTL_MS
        if (fresh) return cur!!
        return try {
            refresh(force = cur == null)
        } catch (e: IOException) {
            // плановое обновление не удалось, а старый id у нас есть: пробуем с ним, он мог ещё не протухнуть
            cur ?: throw e
        }
    }

    /** Принудительно берёт новый client_id (после 401/403). Параллельные вызовы ждут друг друга и не качают бандлы дважды. */
    @Throws(IOException::class)
    fun refresh(force: Boolean = true): String = synchronized(this) {
        val now = System.currentTimeMillis()
        val have = clientId
        if (!force && have != null && now - clientIdAt < CLIENT_TTL_MS) return have
        // вторая попытка сразу после неудачной: не мучаем сеть и сайт, отдаём что есть
        if (now - lastRefreshTry < REFRESH_COOLDOWN_MS && have != null && !force) return have
        lastRefreshTry = now

        val html = text(HOME) ?: throw IOException("SoundCloud: главная страница недоступна")
        val bundles = scriptSrc.findAll(html).map { it.groupValues[1] }.distinct().toList()
        if (bundles.isEmpty()) throw IOException("SoundCloud: не нашёл скрипты на главной странице")

        var found: String? = null
        // client_id лежит в одном из последних бандлов: идём с конца и не качаем больше восьми файлов
        for (url in bundles.asReversed().take(8)) {
            val js = text(url, limit = 8 * 1024 * 1024) ?: continue
            for (re in idPatterns) {
                val m = re.find(js)
                if (m != null) {
                    found = m.groupValues[1]
                    break
                }
            }
            if (found != null) break
        }
        val id = found ?: throw IOException("SoundCloud: не нашёл client_id в скриптах страницы")
        clientId = id
        clientIdAt = System.currentTimeMillis()
        prefs?.edit()?.putString(KEY_ID, id)?.putLong(KEY_AT, clientIdAt)?.apply()
        pushToNewPipe(id)
        return id
    }

    /** Подкладывает свежий id в приватное поле NewPipeExtractor: его запасной путь поиска/потоков тоже заработает. Best effort. */
    private fun pushToNewPipe(id: String) {
        try {
            val helper = Class.forName("org.schabi.newpipe.extractor.services.soundcloud.SoundcloudParsingHelper")
            val f = helper.getDeclaredField("clientId")
            f.isAccessible = true
            f.set(null, id)
        } catch (_: Throwable) {
        }
    }

    /** Выполняет [block] с client_id; при 401/403 обновляет id и повторяет один раз. */
    @Throws(IOException::class)
    private fun <T> authed(block: (String) -> T): T {
        val id = clientId()
        return try {
            block(id)
        } catch (e: ScHttpException) {
            if (e.code != 401 && e.code != 403) throw e
            block(refresh(force = true))
        }
    }

    // ── поиск ──

    @Throws(IOException::class)
    fun searchTracks(query: String, limit: Int): List<ScTrack> = authed { id ->
        collection("search/tracks", query, limit, id).mapObjects { parseTrack(it) }
    }

    @Throws(IOException::class)
    fun searchAlbums(query: String, limit: Int): List<ScAlbum> = authed { id ->
        collection("search/albums", query, limit, id).mapObjects { o ->
            val url = o.optString("permalink_url")
            if (url.isBlank()) return@mapObjects null
            ScAlbum(
                url = url,
                title = o.optString("title"),
                artist = o.optJSONObject("user")?.optString("username").orEmpty(),
                coverUrl = cover(o.optString("artwork_url"), o.optJSONObject("user")?.optString("avatar_url")),
                trackCount = o.optInt("track_count", 0)
            )
        }
    }

    @Throws(IOException::class)
    fun searchUsers(query: String, limit: Int): List<ScUser> = authed { id ->
        collection("search/users", query, limit, id).mapObjects { o ->
            val url = o.optString("permalink_url")
            if (url.isBlank()) return@mapObjects null
            ScUser(
                url = url,
                name = o.optString("username"),
                avatarUrl = cover(o.optString("avatar_url"), null),
                followers = o.optLong("followers_count", 0L)
            )
        }
    }

    private fun collection(path: String, query: String, limit: Int, id: String): JSONArray {
        val q = URLEncoder.encode(query, "UTF-8")
        val json = getJson("$API/$path?q=$q&client_id=$id&limit=${limit.coerceIn(1, 50)}&offset=0&linked_partitioning=1&app_locale=en")
        return json.optJSONArray("collection") ?: JSONArray()
    }

    private fun parseTrack(o: JSONObject): ScTrack? {
        if (o.optString("kind", "track") != "track") return null
        val url = o.optString("permalink_url")
        val title = o.optString("title")
        if (url.isBlank() || title.isBlank()) return null
        // BLOCK — трек закрыт для региона/правообладателем: показывать бессмысленно, он не заиграет
        if (o.optString("policy") == "BLOCK") return null
        val user = o.optJSONObject("user")
        val artist = o.optJSONObject("publisher_metadata")?.optString("artist")?.takeIf { it.isNotBlank() }
            ?: user?.optString("username").orEmpty()
        return ScTrack(
            id = o.optLong("id", 0L),
            url = url,
            title = title,
            artist = artist,
            coverUrl = cover(o.optString("artwork_url"), user?.optString("avatar_url")),
            durationMs = o.optLong("full_duration", o.optLong("duration", 0L))
        )
    }

    /** artwork_url приходит 100×100 («-large.jpg»): берём 500×500. Нет обложки трека — аватар автора. */
    private fun cover(artwork: String?, avatar: String?): String? {
        val raw = artwork?.takeIf { it.isNotBlank() && it != "null" } ?: avatar?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        return raw.replace("-large.", "-t500x500.")
    }

    // ── поток ──

    /**
     * Прямая ссылка на полный mp3 (progressive-транскодинг) по permalink страницы трека. null — потока нет
     * (только HLS, трек закрыт или отдаёт 30-секундный фрагмент SNIP): StreamResolver возьмёт другой источник.
     */
    @Throws(IOException::class)
    fun audio(pageUrl: String): ResolvedStream? = authed { id ->
        val track = getJson("$API/resolve?url=${URLEncoder.encode(pageUrl, "UTF-8")}&client_id=$id")
        if (track.optString("policy") == "BLOCK" || track.optString("policy") == "SNIP") return@authed null
        val auth = track.optString("track_authorization")
        val list = track.optJSONObject("media")?.optJSONArray("transcodings") ?: return@authed null

        var best: JSONObject? = null
        for (i in 0 until list.length()) {
            val t = list.optJSONObject(i) ?: continue
            val fmt = t.optJSONObject("format") ?: continue
            if (fmt.optString("protocol") != "progressive") continue
            if (best == null || fmt.optString("mime_type").contains("mpeg")) best = t
        }
        val chosen = best ?: return@authed null
        val api = chosen.optString("url")
        if (api.isBlank()) return@authed null
        val sep = if (api.contains('?')) "&" else "?"
        val link = getJson("$api${sep}client_id=$id" + if (auth.isNotBlank()) "&track_authorization=$auth" else "")
        val direct = link.optString("url")
        if (direct.isBlank()) return@authed null
        ResolvedStream(
            url = direct,
            source = "SoundCloud",
            isPreview = false,
            durationMs = track.optLong("full_duration", track.optLong("duration", 0L)),
            // паспорт в формате «sc|страница|формат|kbps»: StreamResolver.resolvePinned → NewPipeClient.audioPinned → снова сюда
            pin = "sc|$pageUrl|MP3|128"
        )
    }

    // ── HTTP ──

    private fun getJson(url: String): JSONObject {
        val req = okhttp3.Request.Builder().url(url)
            .header("User-Agent", MediaHttp.USER_AGENT)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Origin", HOME)
            .header("Referer", "$HOME/")
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw ScHttpException(r.code)
            val body = r.body?.string().orEmpty()
            return try {
                JSONObject(body)
            } catch (e: Exception) {
                throw IOException("SoundCloud: некорректный ответ", e)
            }
        }
    }

    private fun text(url: String, limit: Int = 2 * 1024 * 1024): String? = try {
        val req = okhttp3.Request.Builder().url(url)
            .header("User-Agent", MediaHttp.USER_AGENT)
            .header("Accept", "text/html,application/javascript,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) null
            else r.body?.source()?.let { src ->
                src.request(limit.toLong())
                src.buffer.snapshot(minOf(src.buffer.size, limit.toLong()).toInt()).utf8()
            }
        }
    } catch (_: IOException) {
        null
    }

    private inline fun <T> JSONArray.mapObjects(block: (JSONObject) -> T?): List<T> {
        val out = ArrayList<T>(length())
        for (i in 0 until length()) optJSONObject(i)?.let { o -> block(o)?.let(out::add) }
        return out
    }
}
