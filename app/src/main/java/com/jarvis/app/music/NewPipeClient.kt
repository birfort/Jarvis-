package com.jarvis.app.music

import com.jarvis.app.player.MediaHttp
import com.jarvis.app.player.ResolvedStream
import okhttp3.RequestBody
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
                NewPipe.init(OkDownloader)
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
        val localization = Class.forName("org.schabi.newpipe.extractor.localization.Localization")
        fun isUrl(method: String) = helper.getMethod(method, String::class.java).invoke(null, url) as Boolean
        fun agent(method: String) = helper.getMethod(method, localization).invoke(null, null as Any?) as String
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
