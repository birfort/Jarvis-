package com.jarvis.app.music

import androidx.compose.runtime.Immutable
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

@Immutable
data class ArtistProfile(
    val imageUrl: String? = null,
    val tracks: List<MusicTrack> = emptyList(),
    val albums: List<MusicAlbum> = emptyList(),
    val similar: List<MusicArtist> = emptyList()
)

/** Данные профиля артиста только из keyless-источников: Deezer, iTunes, YouTube, SoundCloud. */
object ArtistRepository {
    private const val TIMEOUT_MS = 7_000L
    private const val DEEZER = "https://api.deezer.com"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = LruCache<String, ArtistProfile>(16)

    private fun norm(s: String) = s.lowercase().replace('ё', 'е').filter { it.isLetterOrDigit() }

    /** true, если [name] — один из исполнителей строки [credit]. */
    fun isBy(credit: String, name: String): Boolean {
        val want = norm(name)
        return norm(credit.removeSuffix(" - Topic")) == want ||
            credit.split(",", " feat. ", " feat ", " ft. ", " & ").any { norm(it) == want }
    }

    /** Основной исполнитель из «A, B feat. C». «&» не режем: это часто часть названия группы. */
    fun primaryName(credit: String): String =
        credit.split(",", " feat. ", " feat ", " ft. ").first().removeSuffix(" - Topic").trim()

    /** Блокирующие запросы нельзя отменить, поэтому ждём отдельную задачу не дольше таймаута. */
    private suspend fun <T> quiet(block: suspend () -> T): T? {
        val job = scope.async { runCatching { block() }.getOrNull() }
        return withTimeoutOrNull(TIMEOUT_MS) { job.await() }
    }

    private fun list(url: String): List<JSONObject> {
        val a = CatalogHttp.getJson(url).optJSONArray("data") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    private fun JSONObject.pic(prefix: String) = str("${prefix}_xl").ifEmpty { str("${prefix}_big") }.ifEmpty { null }

    private fun track(o: JSONObject, cover: String? = null): MusicTrack? {
        val id = o.str("id")
        val title = o.str("title")
        if (id.isEmpty() || title.isEmpty()) return null
        val album = o.optJSONObject("album")
        return MusicTrack(
            source = MusicSource.DEEZER, externalId = id, title = title,
            artist = o.optJSONObject("artist")?.str("name").orEmpty(),
            album = album?.str("title")?.ifEmpty { null },
            coverUrl = album?.pic("cover") ?: cover,
            durationMs = o.optLong("duration") * 1000L,
            isExplicit = o.optBoolean("explicit_lyrics")
        )
    }

    /** [onPartial] вызывается по мере ответов источников. */
    suspend fun load(name: String, fallbackImage: String?, onPartial: (ArtistProfile) -> Unit): ArtistProfile {
        val key = norm(name)
        cache.get(key)?.let { return it }
        var result = ArtistProfile(imageUrl = fallbackImage)
        var failed = 0
        val lock = Mutex()
        suspend fun update(change: (ArtistProfile) -> ArtistProfile) = lock.withLock {
            result = change(result)
            onPartial(result)
        }
        fun merge(old: List<MusicTrack>, new: List<MusicTrack>) =
            (old + new).distinctBy { likeKeyOf(it.artist, it.title) }.take(40)

        coroutineScope {
            launch {
                // только точное совпадение имени, чтобы не показать чужого артиста
                val a = quiet { list("$DEEZER/search/artist?q=${CatalogHttp.enc(name)}&limit=10") }
                    ?.firstOrNull { norm(it.str("name")) == key }
                if (a == null) return@launch
                val id = a.str("id")
                update { it.copy(imageUrl = a.pic("picture") ?: it.imageUrl) }
                launch {
                    val top = quiet { list("$DEEZER/artist/$id/top?limit=25").mapNotNull { track(it) } }.orEmpty()
                    // Deezer даёт порядок по популярности, поэтому он идёт первым
                    update { it.copy(tracks = merge(top, it.tracks)) }
                }
                launch {
                    val albums = quiet {
                        list("$DEEZER/artist/$id/albums?limit=30").map {
                            MusicAlbum(
                                MusicSource.DEEZER, it.str("id"), it.str("title"), name, it.pic("cover"),
                                it.optInt("nb_tracks"), it.str("release_date").take(4).toIntOrNull() ?: 0
                            )
                        }
                    }.orEmpty()
                    if (albums.isNotEmpty()) update { it.copy(albums = albums.distinctBy { x -> norm(x.title) }) }
                }
                launch {
                    val similar = quiet {
                        list("$DEEZER/artist/$id/related?limit=12").map {
                            MusicArtist(MusicSource.DEEZER, it.str("id"), it.str("name"), it.pic("picture"), it.optLong("nb_fan"))
                        }
                    }.orEmpty()
                    update { it.copy(similar = similar) }
                }
            }
            listOf(AppleCatalog(), youTubeCatalog(), soundCloudCatalog()).forEach { catalog ->
                launch {
                    val r = quiet { catalog.search(name, 25) }
                    if (r == null) {
                        lock.withLock { failed++ }
                        return@launch
                    }
                    update { p ->
                        p.copy(
                            tracks = merge(p.tracks, r.tracks.filter { isBy(it.artist, name) }),
                            albums = p.albums.ifEmpty { r.albums.filter { isBy(it.artist, name) } },
                            imageUrl = p.imageUrl ?: r.artists.firstOrNull { norm(it.name) == key }?.imageUrl
                        )
                    }
                }
            }
        }
        // неполный ответ не кэшируем
        if (failed == 0 && result.tracks.isNotEmpty()) cache.put(key, result)
        return result
    }

    /** Треки альбома (Deezer и Apple). */
    suspend fun albumTracks(album: MusicAlbum): List<MusicTrack> = quiet {
        when (album.source) {
            MusicSource.DEEZER -> list("$DEEZER/album/${album.externalId}/tracks?limit=100")
                .mapNotNull { track(it, album.coverUrl) }
            MusicSource.APPLE -> {
                val a = CatalogHttp.getJson("https://itunes.apple.com/lookup?id=${album.externalId}&entity=song")
                    .optJSONArray("results")
                (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }
                    .filter { it.str("trackId").isNotEmpty() }
                    .map {
                        MusicTrack(
                            MusicSource.APPLE, it.str("trackId"), it.str("trackName"), it.str("artistName"),
                            album.title, album.coverUrl, it.optLong("trackTimeMillis")
                        )
                    }
            }
            else -> emptyList()
        }
    }.orEmpty()
}
