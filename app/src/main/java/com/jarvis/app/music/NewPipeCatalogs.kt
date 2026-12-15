package com.jarvis.app.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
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

internal fun soundCloudCatalog(): MusicCatalog =
    NewPipeCatalog(MusicSource.SOUNDCLOUD, { NewPipeClient.soundcloud }, "tracks", "albums", "users")
