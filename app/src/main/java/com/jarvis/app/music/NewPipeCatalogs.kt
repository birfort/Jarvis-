package com.jarvis.app.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.IOException
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * YouTube Music и SoundCloud: поиск и потоки целиком через NewPipeExtractor (через наш OkHttpClient).
 * Три запроса (песни, альбомы, артисты) идут параллельно. Ошибка песен — ошибка источника; пустые альбомы и артисты — не ошибка.
 */
private class NewPipeCatalog(
    override val source: MusicSource,
    private val service: () -> StreamingService,
    private val tracksFilter: String,
    private val albumsFilter: String,
    private val artistsFilter: String
) : MusicCatalog {

    override suspend fun search(query: String, limit: Int): CatalogResult = withContext(Dispatchers.IO) {
        coroutineScope {
            val svc = service()
            val tracks = async { NewPipeClient.search(svc, query, tracksFilter) }
            val albums = async { runCatching { NewPipeClient.search(svc, query, albumsFilter) }.getOrDefault(emptyList()) }
            val artists = async { runCatching { NewPipeClient.search(svc, query, artistsFilter) }.getOrDefault(emptyList()) }
            CatalogResult(
                tracks = tracks.await().filterIsInstance<StreamInfoItem>().take(limit).map(::toTrack),
                albums = albums.await().filterIsInstance<PlaylistInfoItem>().take(limit).map(::toAlbum),
                artists = artists.await().filterIsInstance<ChannelInfoItem>().take(limit).map(::toArtist)
            )
        }
    }

    private fun toTrack(i: StreamInfoItem) = MusicTrack(
        source = source,
        externalId = i.url,
        title = i.name.orEmpty(),
        artist = i.uploaderName.orEmpty().removeSuffix(" - Topic"),
        coverUrl = NewPipeClient.thumb(i.thumbnails),
        durationMs = i.duration.coerceAtLeast(0L) * 1000L
    )

    private fun toAlbum(i: PlaylistInfoItem) = MusicAlbum(
        source = source,
        externalId = i.url,
        title = i.name.orEmpty(),
        artist = i.uploaderName.orEmpty(),
        coverUrl = NewPipeClient.thumb(i.thumbnails),
        trackCount = i.streamCount.coerceAtLeast(0L).toInt()
    )

    private fun toArtist(i: ChannelInfoItem) = MusicArtist(
        source = source,
        externalId = i.url,
        name = i.name.orEmpty(),
        imageUrl = NewPipeClient.thumb(i.thumbnails),
        followers = i.subscriberCount.coerceAtLeast(0L)
    )
}

internal fun youTubeCatalog(): MusicCatalog =
    NewPipeCatalog(MusicSource.YOUTUBE, { NewPipeClient.youtube }, "music_songs", "music_albums", "music_artists")

/**
 * SoundCloud: поиск через собственный клиент api-v2 с автоматическим client_id ([SoundCloudClient]) — работает из коробки.
 * Если он не ответил или вернул пустоту, выдачу даёт прежний путь через NewPipeExtractor; пустой результат — только когда
 * не нашлось ничего нигде, а ошибка сети не прячется за «ничего не нашлось».
 */
private class SoundCloudCatalog : MusicCatalog {
    override val source = MusicSource.SOUNDCLOUD

    private val fallback = NewPipeCatalog(MusicSource.SOUNDCLOUD, { NewPipeClient.soundcloud }, "tracks", "albums", "users")

    override suspend fun search(query: String, limit: Int): CatalogResult = withContext(Dispatchers.IO) {
        var ownError: IOException? = null
        val own: CatalogResult? = try {
            coroutineScope {
                val tracks = async { SoundCloudClient.searchTracks(query, limit) }
                val albums = async { try { SoundCloudClient.searchAlbums(query, limit) } catch (e: IOException) { emptyList() } }
                val users = async { try { SoundCloudClient.searchUsers(query, limit) } catch (e: IOException) { emptyList() } }
                CatalogResult(
                    tracks = tracks.await().map {
                        MusicTrack(
                            source = source,
                            externalId = it.url,
                            title = it.title,
                            artist = it.artist,
                            coverUrl = it.coverUrl,
                            durationMs = it.durationMs
                        )
                    },
                    albums = albums.await().map {
                        MusicAlbum(source, it.url, it.title, it.artist, it.coverUrl, it.trackCount)
                    },
                    artists = users.await().map { MusicArtist(source, it.url, it.name, it.avatarUrl, it.followers) }
                )
            }
        } catch (e: IOException) {
            ownError = e
            null
        }
        if (own != null && own.tracks.isNotEmpty()) return@withContext own

        // запасной путь: NewPipeExtractor (у него свой client_id, который мы тоже обновили)
        var fbError: IOException? = null
        val fb: CatalogResult? = try {
            fallback.search(query, limit)
        } catch (e: IOException) {
            fbError = e
            null
        }
        when {
            fb != null && fb.tracks.isNotEmpty() -> fb
            own != null -> own
            fb != null -> fb
            else -> throw (ownError ?: fbError ?: IOException("SoundCloud недоступен"))
        }
    }
}

internal fun soundCloudCatalog(): MusicCatalog = SoundCloudCatalog()
