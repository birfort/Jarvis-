package com.jarvis.app.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private inline fun <T> JSONArray?.mapObjects(block: (JSONObject) -> T?): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) optJSONObject(i)?.let { o -> block(o)?.let(out::add) }
    return out
}

// ============================================================================
// DEEZER: открытый api.deezer.com/search, ключ не нужен. Только метаданные (preview 30 с игнорируем).
// ============================================================================
internal class DeezerCatalog : MusicCatalog {
    override val source = MusicSource.DEEZER

    override suspend fun search(query: String, limit: Int): CatalogResult = withContext(Dispatchers.IO) {
        coroutineScope {
            val q = CatalogHttp.enc(query)
            val base = "https://api.deezer.com"
            val tracks = async { CatalogHttp.getJson("$base/search?q=$q&limit=$limit") }
            val albums = async { runCatching { CatalogHttp.getJson("$base/search/album?q=$q&limit=$limit") }.getOrNull() }
            val artists = async { runCatching { CatalogHttp.getJson("$base/search/artist?q=$q&limit=$limit") }.getOrNull() }

            val t = tracks.await()
            t.optJSONObject("error")?.let { throw IOException("Deezer: ${it.str("message")}") }
            CatalogResult(
                tracks = t.optJSONArray("data").mapObjects { o ->
                    val id = o.str("id")
                    val title = o.str("title")
                    if (id.isEmpty() || title.isEmpty()) return@mapObjects null
                    val album = o.optJSONObject("album")
                    MusicTrack(
                        source = source,
                        externalId = id,
                        title = title,
                        artist = o.optJSONObject("artist")?.str("name").orEmpty(),
                        album = album?.str("title")?.ifEmpty { null },
                        coverUrl = album?.let { it.str("cover_xl").ifEmpty { it.str("cover_big") } }?.ifEmpty { null },
                        durationMs = o.optLong("duration", 0L) * 1000L,
                        isExplicit = o.optBoolean("explicit_lyrics", false)
                    )
                },
                albums = albums.await()?.optJSONArray("data").mapObjects { o ->
                    val id = o.str("id")
                    if (id.isEmpty()) return@mapObjects null
                    MusicAlbum(
                        source = source,
                        externalId = id,
                        title = o.str("title"),
                        artist = o.optJSONObject("artist")?.str("name").orEmpty(),
                        coverUrl = o.str("cover_xl").ifEmpty { o.str("cover_big") }.ifEmpty { null },
                        trackCount = o.optInt("nb_tracks", 0)
                    )
                },
                artists = artists.await()?.optJSONArray("data").mapObjects { o ->
                    val id = o.str("id")
                    if (id.isEmpty()) return@mapObjects null
                    MusicArtist(
                        source = source,
                        externalId = id,
                        name = o.str("name"),
                        imageUrl = o.str("picture_xl").ifEmpty { o.str("picture_big") }.ifEmpty { null },
                        followers = o.optLong("nb_fan", 0L)
                    )
                }
            )
        }
    }
}

// ============================================================================
// APPLE MUSIC: открытый iTunes Search API, ключ не нужен. Только метаданные, поток подбирается при Play.
// ============================================================================
internal class AppleCatalog : MusicCatalog {
    override val source = MusicSource.APPLE

    override suspend fun search(query: String, limit: Int): CatalogResult = withContext(Dispatchers.IO) {
        coroutineScope {
            val base = "https://itunes.apple.com/search?media=music&term=${CatalogHttp.enc(query)}"
            fun results(entity: String) = CatalogHttp.getJson("$base&entity=$entity&limit=$limit").optJSONArray("results")
            val songs = async { results("song") }
            val albums = async { runCatching { results("album") }.getOrNull() }
            val artists = async { runCatching { results("musicArtist") }.getOrNull() }
            fun cover(o: JSONObject) = o.str("artworkUrl100").replace("100x100bb", "600x600bb").ifEmpty { null }

            CatalogResult(
                tracks = songs.await().mapObjects { o ->
                    val id = o.str("trackId")
                    val title = o.str("trackName")
                    if (id.isEmpty() || title.isEmpty()) return@mapObjects null
                    MusicTrack(
                        source = source,
                        externalId = id,
                        title = title,
                        artist = o.str("artistName"),
                        album = o.str("collectionName").ifEmpty { null },
                        coverUrl = cover(o),
                        durationMs = o.optLong("trackTimeMillis", 0L),
                        isExplicit = o.str("trackExplicitness") == "explicit"
                    )
                },
                albums = albums.await().mapObjects { o ->
                    val id = o.str("collectionId")
                    if (id.isEmpty()) return@mapObjects null
                    MusicAlbum(
                        source, id, o.str("collectionName"), o.str("artistName"), cover(o),
                        o.optInt("trackCount", 0), o.str("releaseDate").take(4).toIntOrNull() ?: 0
                    )
                },
                artists = artists.await().mapObjects { o ->
                    val id = o.str("artistId")
                    if (id.isEmpty()) return@mapObjects null
                    MusicArtist(source, id, o.str("artistName"))
                }
            )
        }
    }
}

// ============================================================================
// SPOTIFY: метаданные из api.spotify.com/v1/search.
// Токен: 1) свои Client ID/Secret (официальный client credentials), если заданы;
//        Без ключей источник скрыт.
// ============================================================================
internal class SpotifyCatalog(private val config: MusicConfig) : MusicCatalog {
    override val source = MusicSource.SPOTIFY

    @Volatile private var token: String? = null
    @Volatile private var tokenExpiresAt = 0L
    @Volatile private var tokenKeysVersion = -1

    override suspend fun search(query: String, limit: Int): CatalogResult = withContext(Dispatchers.IO) {
        val n = limit.coerceIn(1, 10) // Web API после 2026 принимает не больше 10 на тип
        val url = "https://api.spotify.com/v1/search?q=${CatalogHttp.enc(query)}&type=track,album,artist&limit=$n"
        val json = try {
            CatalogHttp.getJson(url, mapOf("Authorization" to "Bearer ${accessToken()}"))
        } catch (e: HttpFailure) {
            token = null
            when (e.code) {
                401 -> CatalogHttp.getJson(url, mapOf("Authorization" to "Bearer ${accessToken(force = true)}"))
                403, 429 -> throw SourceUnavailableException(
                    if (e.code == 429) "Spotify: слишком много запросов, повторите позже"
                    else "Spotify: ошибка 403, доступ закрыт. Введите свои Client ID и Secret в настройках источников"
                )
                else -> throw e
            }
        }
        parse(json)
    }

    private fun accessToken(force: Boolean = false): String {
        val cached = token
        // ключи поменяли в настройках — прежний токен недействителен
        if (!force && cached != null && tokenKeysVersion == config.keysVersion.value && System.currentTimeMillis() < tokenExpiresAt - 60_000L) return cached
        val id = config.spotifyClientId
        val secret = config.spotifyClientSecret
        if (id.isNotEmpty() && secret.isNotEmpty()) {
            val j = CatalogHttp.postForm(
                "https://accounts.spotify.com/api/token",
                mapOf("grant_type" to "client_credentials"),
                mapOf("Authorization" to Credentials.basic(id, secret))
            )
            return store(j.str("access_token"), System.currentTimeMillis() + j.optLong("expires_in", 3600L) * 1000L)
        }
        throw SourceUnavailableException("Spotify: нужны свои Client ID и Secret")
    }

    private fun store(t: String, expiresAt: Long): String {
        if (t.isEmpty()) throw SourceUnavailableException("Spotify не выдал токен")
        token = t
        tokenExpiresAt = expiresAt
        tokenKeysVersion = config.keysVersion.value
        return t
    }

    private fun bestImage(images: JSONArray?): String? {
        var best: String? = null
        var bestH = -1
        images.mapObjects { o ->
            val h = o.optInt("height", 0)
            if (h > bestH) { bestH = h; best = o.str("url") }
            Unit
        }
        return best?.ifEmpty { null }
    }

    private fun artistNames(arr: JSONArray?): String = arr.mapObjects { it.str("name").ifEmpty { null } }.joinToString(", ")

    private fun parse(j: JSONObject): CatalogResult = CatalogResult(
        tracks = j.optJSONObject("tracks")?.optJSONArray("items").mapObjects { o ->
            val id = o.str("id")
            if (id.isEmpty()) return@mapObjects null
            val album = o.optJSONObject("album")
            MusicTrack(
                source = source,
                externalId = id,
                title = o.str("name"),
                artist = artistNames(o.optJSONArray("artists")),
                album = album?.str("name")?.ifEmpty { null },
                coverUrl = bestImage(album?.optJSONArray("images")),
                durationMs = o.optLong("duration_ms", 0L),
                isExplicit = o.optBoolean("explicit", false)
            )
        },
        albums = j.optJSONObject("albums")?.optJSONArray("items").mapObjects { o ->
            val id = o.str("id")
            if (id.isEmpty()) return@mapObjects null
            MusicAlbum(
                source = source,
                externalId = id,
                title = o.str("name"),
                artist = artistNames(o.optJSONArray("artists")),
                coverUrl = bestImage(o.optJSONArray("images")),
                trackCount = o.optInt("total_tracks", 0),
                year = o.str("release_date").take(4).toIntOrNull() ?: 0
            )
        },
        artists = j.optJSONObject("artists")?.optJSONArray("items").mapObjects { o ->
            val id = o.str("id")
            if (id.isEmpty()) return@mapObjects null
            MusicArtist(
                source = source,
                externalId = id,
                name = o.str("name"),
                imageUrl = bestImage(o.optJSONArray("images")),
                followers = o.optJSONObject("followers")?.optLong("total", 0L) ?: 0L
            )
        }
    )
}

// ============================================================================
// ЯНДЕКС МУЗЫКА: api.music.yandex.net/search. Только метаданные; поток подбирается при Play.
// Работает не во всех регионах и иногда требует OAuth-токен (настройки музыки).
// ============================================================================
internal class YandexCatalog(private val config: MusicConfig) : MusicCatalog {
    override val source = MusicSource.YANDEX

    override suspend fun search(query: String, limit: Int): CatalogResult = withContext(Dispatchers.IO) {
        val headers = HashMap<String, String>()
        headers["X-Yandex-Music-Client"] = "YandexMusicAndroid/24023231"
        headers["User-Agent"] = "Yandex-Music-API"
        config.yandexToken.takeIf { it.isNotEmpty() }?.let { headers["Authorization"] = "OAuth $it" }
        val json = try {
            CatalogHttp.getJson(
                "https://api.music.yandex.net/search?text=${CatalogHttp.enc(query)}&nocorrect=false&type=all&page=0&playlist-in-best=true",
                headers
            )
        } catch (e: HttpFailure) {
            if (e.code == 401 || e.code == 403) {
                throw SourceUnavailableException("Яндекс Музыка требует токен (или недоступна в вашем регионе). Введите OAuth-токен в настройках музыки")
            }
            throw e
        }
        val r = json.optJSONObject("result") ?: return@withContext CatalogResult()

        fun cover(uri: String): String? =
            if (uri.isEmpty()) null else "https://" + uri.replace("%%", "400x400")

        CatalogResult(
            tracks = r.optJSONObject("tracks")?.optJSONArray("results").mapObjects { o ->
                val id = o.str("id")
                if (id.isEmpty()) return@mapObjects null
                val album = o.optJSONArray("albums")?.optJSONObject(0)
                MusicTrack(
                    source = source,
                    externalId = id,
                    title = o.str("title") + o.str("version").let { if (it.isEmpty()) "" else " ($it)" },
                    artist = o.optJSONArray("artists").mapObjects { a -> a.str("name").ifEmpty { null } }.joinToString(", "),
                    album = album?.str("title")?.ifEmpty { null },
                    coverUrl = cover(o.str("coverUri").ifEmpty { album?.str("coverUri").orEmpty() }),
                    durationMs = o.optLong("durationMs", 0L),
                    isExplicit = o.str("contentWarning") == "explicit"
                )
            }.take(limit),
            albums = r.optJSONObject("albums")?.optJSONArray("results").mapObjects { o ->
                val id = o.str("id")
                if (id.isEmpty()) return@mapObjects null
                MusicAlbum(
                    source = source,
                    externalId = id,
                    title = o.str("title"),
                    artist = o.optJSONArray("artists").mapObjects { a -> a.str("name").ifEmpty { null } }.joinToString(", "),
                    coverUrl = cover(o.str("coverUri")),
                    trackCount = o.optInt("trackCount", 0),
                    year = o.optInt("year", 0)
                )
            }.take(limit),
            artists = r.optJSONObject("artists")?.optJSONArray("results").mapObjects { o ->
                val id = o.str("id")
                if (id.isEmpty()) return@mapObjects null
                MusicArtist(
                    source = source,
                    externalId = id,
                    name = o.str("name"),
                    imageUrl = cover(o.optJSONObject("cover")?.str("uri").orEmpty()),
                    followers = o.optJSONObject("counts")?.optLong("tracks", 0L) ?: 0L
                )
            }.take(limit)
        )
    }
}

// ============================================================================
// VK МУЗЫКА: audio.search. Метод закрыт для обычных приложений и работает только с пользовательским токеном
// (настройки музыки). Только метаданные, даже если VK вернул ссылку: поток подбирается при Play.
// ============================================================================
internal class VkCatalog(private val config: MusicConfig) : MusicCatalog {
    override val source = MusicSource.VK

    override suspend fun search(query: String, limit: Int): CatalogResult = withContext(Dispatchers.IO) {
        val token = config.vkToken
        if (token.isEmpty()) throw SourceUnavailableException("VK Музыка: введите токен пользователя в настройках музыки")
        val json = CatalogHttp.getJson(
            "https://api.vk.com/method/audio.search?q=${CatalogHttp.enc(query)}&count=$limit&auto_complete=1&sort=0&v=5.131&access_token=$token",
            mapOf("User-Agent" to "KateMobileAndroid/56 lite-460 (Android 4.4.2; SDK 19; x86; unknown Android SDK built for x86; en)")
        )
        json.optJSONObject("error")?.let { e ->
            val code = e.optInt("error_code")
            if (code == 5 || code == 15 || code == 7) {
                throw SourceUnavailableException("VK Музыка: токен не подходит для audio.search (${e.str("error_msg")})")
            }
            throw IOException("VK: ${e.str("error_msg")}")
        }
        CatalogResult(
            tracks = json.optJSONObject("response")?.optJSONArray("items").mapObjects { o ->
                val owner = o.str("owner_id")
                val id = o.str("id")
                if (owner.isEmpty() || id.isEmpty() || o.optInt("content_restricted", 0) != 0) return@mapObjects null
                val thumb = o.optJSONObject("album")?.optJSONObject("thumb")
                MusicTrack(
                    source = source,
                    externalId = "${owner}_$id",
                    title = o.str("title"),
                    artist = o.str("artist"),
                    album = o.optJSONObject("album")?.str("title")?.ifEmpty { null },
                    coverUrl = thumb?.let { it.str("photo_600").ifEmpty { it.str("photo_300") } }?.ifEmpty { null },
                    durationMs = o.optLong("duration", 0L) * 1000L,
                    isExplicit = o.optBoolean("is_explicit", false)
                )
            }
        )
    }
}

// ============================================================================
// AUDIUS: открытый API без ключа, полные потоки.
// ============================================================================
internal class AudiusCatalog : MusicCatalog {
    override val source = MusicSource.AUDIUS

    override suspend fun search(query: String, limit: Int): CatalogResult = withContext(Dispatchers.IO) {
        val url = "https://api.audius.co/v1/tracks/search?query=${CatalogHttp.enc(query)}&limit=$limit&app_name=BirfortPlayer"
        val found = CatalogHttp.getJson(url).optJSONArray("data").mapObjects { o ->
            val id = o.str("id")
            val title = o.str("title")
            if (id.isEmpty() || title.isEmpty() || !o.optBoolean("is_streamable", true)) return@mapObjects null
            val art = o.optJSONObject("artwork")
            MusicTrack(
                source = source,
                externalId = id,
                title = title,
                artist = o.optJSONObject("user")?.str("name").orEmpty(),
                coverUrl = art?.let { it.str("480x480").ifEmpty { it.str("150x150") } }?.ifEmpty { null },
                durationMs = o.optLong("duration", 0L) * 1000L
            )
        }
        CatalogResult(tracks = found.take(limit))
    }

    companion object {
        fun streamUrl(id: String) = "https://api.audius.co/v1/tracks/$id/stream?app_name=BirfortPlayer"
    }
}
