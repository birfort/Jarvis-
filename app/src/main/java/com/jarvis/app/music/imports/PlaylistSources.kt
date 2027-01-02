package com.jarvis.app.music.imports

import com.jarvis.app.music.MusicSource
import com.jarvis.app.music.MusicTrack
import com.jarvis.app.music.NewPipeClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** Запись из внешнего плейлиста. [ready] — уже готовый трек (YouTube / SoundCloud), матчинг не нужен. */
data class ImportEntry(
    val artist: String,
    val title: String,
    val durationMs: Long = 0L,
    val coverUrl: String? = null,
    val ready: MusicTrack? = null
)

data class ImportedPlaylist(
    val name: String,
    val coverUrl: String?,
    val entries: List<ImportEntry>,
    val note: String? = null
)

/** Ошибка с текстом, который можно показать пользователю. */
class ImportException(message: String) : IOException(message)

/** Новая площадка: реализовать интерфейс и добавить в [PlaylistImport.sources]. */
interface PlaylistImportSource {
    fun matches(url: HttpUrl): Boolean
    suspend fun load(url: HttpUrl): ImportedPlaylist
}

object PlaylistImport {
    const val MAX_TRACKS = 2000
    private const val HINT = "Можно воспользоваться импортом «Списком»."

    // порядок важен: GenericSource принимает всё и стоит последним
    private val sources = listOf(
        NewPipeSource, SpotifySource, AppleSource, YandexSource, DeezerSource, GenericSource
    )

    fun extractUrl(text: String): HttpUrl? =
        Regex("https?://\\S+").find(text)?.value?.trimEnd('.', ',', ')')?.toHttpUrlOrNull()
            ?: text.trim().takeIf { '.' in it && '/' in it && ' ' !in it }?.let { "https://$it".toHttpUrlOrNull() }

    suspend fun load(text: String): ImportedPlaylist = withContext(Dispatchers.IO) {
        val url = extractUrl(text) ?: throw ImportException("Это не похоже на ссылку. $HINT")
        try {
            val result = sources.first { it.matches(url) }.load(url)
            if (result.entries.isEmpty()) throw ImportException("Треки не найдены: плейлист приватный, пустой или площадка изменила страницу. $HINT")
            result.copy(entries = result.entries.take(MAX_TRACKS))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ImportException) {
            throw e
        } catch (e: Exception) {
            coroutineContext.ensureActive()
            val why = if (e is IOException) "Нет связи или площадка не отвечает." else "Не удалось прочитать: плейлист приватный, заблокирован или вёрстка изменилась."
            throw ImportException("$why $HINT")
        }
    }
}

// ───────────────────────── сеть и разбор ─────────────────────────

private object Net {
    private const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS)
        .build()

    class Response(val url: HttpUrl, val body: String)

    suspend fun get(url: String): Response {
        delay(350)
        return runInterruptible {
            val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", "ru,en;q=0.8").build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) {
                    throw ImportException("Площадка ответила ${r.code}: плейлист приватный, удалён или доступ закрыт. Попробуйте импорт «Списком».")
                }
                Response(r.request.url, r.body?.string().orEmpty())
            }
        }
    }

    suspend fun json(url: String) = JSONObject(get(url).body)
}

private fun HttpUrl.on(vararg domains: String) = domains.any { host == it || host.endsWith(".$it") }

private fun HttpUrl.after(segment: String): String? =
    pathSegments.indexOf(segment).takeIf { it >= 0 }?.let { pathSegments.getOrNull(it + 1) }?.takeIf { it.isNotBlank() }

private fun JSONObject.text(k: String) = if (isNull(k)) "" else optString(k).trim()

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** Все объекты JSON-дерева в порядке документа: не зависим от точного пути в чужой вёрстке. */
private fun walk(node: Any?, visit: (JSONObject) -> Unit) {
    when (node) {
        is JSONObject -> {
            visit(node)
            node.keys().forEach { walk(node.opt(it), visit) }
        }
        is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), visit)
    }
}

private fun scripts(html: String, marker: String): List<Any> =
    Regex("<script[^>]*$marker[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).findAll(html)
        .mapNotNull { runCatching { JSONTokener(it.groupValues[1].trim()).nextValue() }.getOrNull() }
        .toList()

private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

private fun og(html: String, name: String): String? =
    Regex("<meta[^>]+property=\"og:$name\"[^>]+content=\"([^\"]*)\"").find(html)?.groupValues?.get(1)
        ?.let(::unescape)?.takeIf { it.isNotBlank() }

// ───────────────────────── YouTube, SoundCloud, Bandcamp (NewPipeExtractor) ─────────────────────────

private object NewPipeSource : PlaylistImportSource {
    override fun matches(url: HttpUrl) = url.on("youtube.com", "youtu.be", "soundcloud.com", "bandcamp.com")

    override suspend fun load(url: HttpUrl): ImportedPlaylist {
        NewPipeClient.ensureInit()
        val youtube = url.on("youtube.com", "youtu.be")
        val service: StreamingService = when {
            youtube -> ServiceList.YouTube
            url.on("soundcloud.com") -> ServiceList.SoundCloud
            else -> ServiceList.Bandcamp
        }
        var link = url.toString()
        if (youtube) {
            var list = url.queryParameter("list")
            // альбом YouTube Music (/browse/MPREb_…): id плейлиста берём из самой страницы
            if (list == null && "browse" in url.pathSegments) {
                list = Regex("OLAK5uy_[\\w-]+").find(Net.get(link).body)?.value
            }
            if (list == null) throw ImportException("В ссылке нет плейлиста или альбома.")
            if (list == "LM" || list == "LL") throw ImportException("«Понравившиеся» — приватный список. Сделайте открытый плейлист или импортируйте «Списком».")
            link = "https://www.youtube.com/playlist?list=$list"
        } else if (url.on("soundcloud.com") && url.host == "on.soundcloud.com") {
            link = Net.get(link).url.toString()
        }
        val info = runInterruptible { PlaylistInfo.getInfo(service, link) }
        val items = ArrayList<StreamInfoItem>(info.relatedItems)
        var page: Page? = info.nextPage
        while (Page.isValid(page) && items.size < PlaylistImport.MAX_TRACKS) {
            delay(350)
            val next = runInterruptible { PlaylistInfo.getMoreItems(service, link, page) }
            items.addAll(next.items)
            page = next.nextPage
        }
        val source = when {
            youtube -> MusicSource.YOUTUBE
            url.on("soundcloud.com") -> MusicSource.SOUNDCLOUD
            else -> null // Bandcamp: плеер не берёт поток напрямую, нужен матчинг
        }
        val entries = items.map { i ->
            val artist = i.uploaderName.orEmpty().removeSuffix(" - Topic")
            val title = i.name.orEmpty()
            val dur = i.duration.coerceAtLeast(0L) * 1000L
            val cover = NewPipeClient.thumb(i.thumbnails)
            ImportEntry(artist, title, dur, cover, source?.let {
                MusicTrack(source = it, externalId = i.url, title = title, artist = artist, coverUrl = cover, durationMs = dur)
            })
        }.filter { it.title.isNotBlank() && it.title != "[Private video]" && it.title != "[Deleted video]" }
        return ImportedPlaylist(info.name.orEmpty(), NewPipeClient.thumb(info.thumbnails), entries)
    }
}

// ───────────────────────── Spotify (embed) ─────────────────────────

private object SpotifySource : PlaylistImportSource {
    override fun matches(url: HttpUrl) = url.on("spotify.com", "spotify.link")

    override suspend fun load(url: HttpUrl): ImportedPlaylist {
        val real = if (url.on("spotify.link")) Net.get(url.toString()).url else url
        val type = listOf("playlist", "album", "track").firstOrNull { real.after(it) != null }
            ?: throw ImportException("Нужна ссылка на плейлист, альбом или трек Spotify.")
        val html = Net.get("https://open.spotify.com/embed/$type/${real.after(type)}").body
        var entity: JSONObject? = null
        scripts(html, "id=\"__NEXT_DATA__\"").forEach { root ->
            walk(root) { if (entity == null && (it.has("trackList") || (type == "track" && it.has("duration") && it.has("artists")))) entity = it }
        }
        val e = entity ?: return ImportedPlaylist("", null, emptyList())
        var cover: String? = null
        walk(e.opt("coverArt") ?: e.opt("visualIdentity")) { if (cover == null) cover = it.text("url").ifEmpty { null } }
        val name = e.text("name").ifEmpty { e.text("title") }
        val entries = if (e.has("trackList")) {
            e.optJSONArray("trackList").objects().map {
                ImportEntry(it.text("subtitle").replace('\u00a0', ' '), it.text("title"), it.optLong("duration"))
            }
        } else {
            listOf(ImportEntry(e.optJSONArray("artists").objects().joinToString { it.text("name") }, name, e.optLong("duration"), cover))
        }
        val note = if (entries.size >= 100) "Spotify отдаёт без входа только первые ~100 треков. Остальные добавьте «Списком»." else null
        return ImportedPlaylist(name, cover, entries.filter { it.title.isNotBlank() }, note)
    }
}

// ───────────────────────── Apple Music ─────────────────────────

private object AppleSource : PlaylistImportSource {
    override fun matches(url: HttpUrl) = url.on("music.apple.com", "itunes.apple.com")

    override suspend fun load(url: HttpUrl): ImportedPlaylist {
        val id = url.pathSegments.lastOrNull { it.isNotBlank() }?.removePrefix("id").orEmpty()
        if ("album" in url.pathSegments && id.all { it.isDigit() }) {
            val country = url.pathSegments.first().takeIf { it.length == 2 } ?: "us"
            val rows = Net.json("https://itunes.apple.com/lookup?id=$id&entity=song&limit=200&country=$country")
                .optJSONArray("results").objects()
            val songs = rows.filter { it.text("wrapperType") == "track" }.map {
                ImportEntry(it.text("artistName"), it.text("trackName"), it.optLong("trackTimeMillis"), it.text("artworkUrl100").replace("100x100", "600x600"))
            }
            if (songs.isNotEmpty()) return ImportedPlaylist(rows.first().text("collectionName"), songs.first().coverUrl, songs)
        }
        val html = Net.get(url.toString()).body
        val songs = ArrayList<ImportEntry>()
        scripts(html, "id=\"serialized-server-data\"").forEach { root ->
            walk(root) {
                val artist = it.text("artistName")
                val title = it.text("title")
                val dur = it.optLong("duration")
                if (artist.isNotEmpty() && title.isNotEmpty() && dur > 0) songs.add(ImportEntry(artist, title, dur))
            }
        }
        if (songs.isEmpty()) return GenericSource.parse(html)
        return ImportedPlaylist(og(html, "title").orEmpty(), og(html, "image"), songs)
    }
}

// ───────────────────────── Яндекс Музыка ─────────────────────────

private object YandexSource : PlaylistImportSource {
    private const val API = "https://api.music.yandex.net"
    override fun matches(url: HttpUrl) = url.host.startsWith("music.yandex.")

    override suspend fun load(url: HttpUrl): ImportedPlaylist {
        val user = url.after("users")
        val album = url.after("album")
        val list = url.after("playlists")
        val api = when {
            user != null && list != null -> "$API/users/$user/playlists/$list"
            album != null -> "$API/albums/$album/with-tracks"
            list != null -> "$API/playlist/$list"
            else -> throw ImportException("Нужна ссылка на плейлист или альбом Яндекс Музыки.")
        }
        val r = Net.json(api).getJSONObject("result")
        val volumes = r.optJSONArray("volumes")
        val raw = if (volumes != null) {
            (0 until volumes.length()).flatMap { volumes.optJSONArray(it).objects() }
        } else {
            r.optJSONArray("tracks").objects().map { it.optJSONObject("track") ?: it }
        }
        fun cover(u: String) = u.takeIf { it.isNotEmpty() }?.let { "https://" + it.replace("%%", "400x400") }
        val entries = raw.map { t ->
            val version = t.text("version")
            ImportEntry(
                t.optJSONArray("artists").objects().joinToString { it.text("name") },
                t.text("title") + if (version.isEmpty()) "" else " ($version)",
                t.optLong("durationMs"),
                cover(t.text("coverUri"))
            )
        }.filter { it.title.isNotBlank() }
        val art = r.text("coverUri").ifEmpty { r.optJSONObject("cover")?.text("uri").orEmpty() }
        return ImportedPlaylist(r.text("title"), cover(art) ?: entries.firstOrNull()?.coverUrl, entries)
    }
}

// ───────────────────────── Deezer ─────────────────────────

private object DeezerSource : PlaylistImportSource {
    override fun matches(url: HttpUrl) = url.on("deezer.com", "deezer.page.link")

    override suspend fun load(url: HttpUrl): ImportedPlaylist {
        val real = if (url.after("playlist") == null && url.after("album") == null) Net.get(url.toString()).url else url
        val type = if (real.after("album") != null) "album" else "playlist"
        val id = real.after(type) ?: throw ImportException("Нужна ссылка на плейлист или альбом Deezer.")
        val root = Net.json("https://api.deezer.com/$type/$id")
        if (root.has("error")) throw ImportException("Deezer: плейлист приватный или не существует.")
        val cover = root.text("picture_big").ifEmpty { root.text("cover_big") }.ifEmpty { null }
        val entries = ArrayList<ImportEntry>()
        var page = root.optJSONObject("tracks")
        while (page != null) {
            page.optJSONArray("data").objects().forEach {
                entries.add(ImportEntry(it.optJSONObject("artist")?.text("name").orEmpty(), it.text("title"), it.optLong("duration") * 1000L))
            }
            val next = page.text("next")
            page = if (next.isEmpty() || entries.size >= PlaylistImport.MAX_TRACKS) null else Net.json(next)
        }
        return ImportedPlaylist(root.text("title"), cover, entries)
    }
}

// ───────────────────────── прочие площадки: JSON-LD + OpenGraph ─────────────────────────

private object GenericSource : PlaylistImportSource {
    override fun matches(url: HttpUrl) = url.scheme == "https"

    override suspend fun load(url: HttpUrl) = parse(Net.get(url.toString()).body)

    fun parse(html: String): ImportedPlaylist {
        val songs = ArrayList<ImportEntry>()
        var name = og(html, "title").orEmpty()
        scripts(html, "application/ld\\+json").forEach { root ->
            walk(root) { o ->
                val type = o.opt("@type")?.toString().orEmpty()
                if (type.contains("MusicRecording")) {
                    val by = o.opt("byArtist")
                    val artist = when (by) {
                        is JSONObject -> by.text("name")
                        is JSONArray -> by.objects().joinToString { it.text("name") }
                        else -> ""
                    }
                    val m = Regex("PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?").matchEntire(o.text("duration"))
                    val sec = m?.groupValues?.drop(1)?.fold(0L) { acc, v -> acc * 60 + (v.toLongOrNull() ?: 0L) } ?: 0L
                    if (o.text("name").isNotEmpty()) songs.add(ImportEntry(artist, unescape(o.text("name")), sec * 1000L))
                } else if (type.contains("MusicPlaylist") || type.contains("MusicAlbum")) {
                    o.text("name").takeIf { it.isNotEmpty() }?.let { name = unescape(it) }
                }
            }
        }
        return ImportedPlaylist(name, og(html, "image"), songs)
    }
}
