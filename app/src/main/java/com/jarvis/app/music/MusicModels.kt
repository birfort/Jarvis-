package com.jarvis.app.music

import androidx.compose.runtime.Immutable
import android.net.Uri
import com.jarvis.app.player.StreamResolver
import com.jarvis.app.v101.JarvisTrack

/** Источники каталога. Порядок важен только для UI-переключателя. */
enum class MusicSource(val label: String) {
    YOUTUBE("YouTube Music"),
    SOUNDCLOUD("SoundCloud"),
    SPOTIFY("Spotify"),
    DEEZER("Deezer"),
    APPLE("Apple Music"),
    YANDEX("Яндекс Музыка"),
    VK("VK Музыка"),
    AUDIUS("Audius"),

    /**
     * Служебный «источник» для треков, перенесённых из старого хранилища (лайки и история профиля):
     * у них есть только «Артист — Название». В поиске не участвует, поток подбирается при Play.
     */
    LOCAL("Моя библиотека");

    /** true — источник отдаёт сразу полные потоки; false — только метаданные, поток ищется при Play. */
    val hasOwnStreams: Boolean get() = this == YOUTUBE || this == SOUNDCLOUD || this == AUDIUS

    /** Участвует в поиске и в переключателе площадок. */
    val searchable: Boolean get() = this != LOCAL

    companion object {
        /** Площадки для поиска и переключателя (без служебного LOCAL). */
        val searchables: List<MusicSource> by lazy { values().filter { it.searchable } }
    }
}

/**
 * Ключ «артист|название» в нижнем регистре. Совпадает до символа со старым хранилищем лайков
 * («like:артист|название» в SharedPreferences «dotify_likes»), поэтому без trim().
 */
fun likeKeyOf(artist: String, title: String): String = "${artist.lowercase()}|${title.lowercase()}"

/** Трек выдачи. [source] — откуда он пришёл, сохраняется и при объединении двух источников. */
@Immutable
data class MusicTrack(
    val source: MusicSource,
    val externalId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverUrl: String? = null,
    val durationMs: Long = 0L,
    val isExplicit: Boolean = false,
    /** Другие площадки, где нашёлся тот же трек (склейка дублей в мультипоиске). */
    val alsoIn: List<MusicSource> = emptyList()
) {
    /** Глобальный id: уникален между источниками. */
    val id: String get() = "${source.name}:$externalId"

    val durationText: String
        get() {
            if (durationMs <= 0L) return "--:--"
            val s = durationMs / 1000L
            return "%d:%02d".format(s / 60, s % 60)
        }

    /**
     * Трек для плеера. Ссылка на поток подставляется лениво в момент загрузки (см. StreamResolver / MusicStreamResolver):
     * очередь строится мгновенно и без сети.
     */
    fun toJarvisTrack(): JarvisTrack = JarvisTrack(
        id = id,
        title = title,
        artist = artist,
        durationMs = durationMs,
        durationText = durationText,
        // LOCAL-трек без src/ext: поток ищется по «Артист — Название», а ключ кэша общий с прежним playByQuery
        streamUri = if (source == MusicSource.LOCAL) StreamResolver.metaUri(id, artist, title)
        else StreamResolver.metaUri(id, artist, title, source.name, externalId, durationMs),
        isExplicit = isExplicit,
        isDownloaded = false,
        // обложка едет вместе с треком: MediaItem, мини-плеер, большой плеер и остров берут её отсюда
        artworkUrl = coverUrl?.takeIf { it.isNotBlank() }
    )
}

@Immutable
data class MusicAlbum(
    val source: MusicSource,
    val externalId: String,
    val title: String,
    val artist: String,
    val coverUrl: String? = null,
    val trackCount: Int = 0,
    val year: Int = 0
) {
    val id: String get() = "${source.name}:$externalId"
}

@Immutable
data class MusicArtist(
    val source: MusicSource,
    val externalId: String,
    val name: String,
    val imageUrl: String? = null,
    val followers: Long = 0L
) {
    val id: String get() = "${source.name}:$externalId"
}

/** Лучшее совпадение для вкладки «Всё». */
sealed interface TopHit {
    val source: MusicSource
    @Immutable
    data class OfTrack(val track: MusicTrack) : TopHit { override val source get() = track.source }
    @Immutable
    data class OfAlbum(val album: MusicAlbum) : TopHit { override val source get() = album.source }
    @Immutable
    data class OfArtist(val artist: MusicArtist) : TopHit { override val source get() = artist.source }
}

/**
 * Ответ поиска для вкладок «Всё» (topHit + срезы), «Треки», «Альбомы», «Артисты».
 * [failures] — источники, которые не ответили (нет связи, нужен токен...): UI может показать подсказку,
 * остальные источники при этом работают.
 */
@Immutable
data class SearchResultBundle(
    val query: String,
    val sources: List<MusicSource>,
    val topHit: TopHit?,
    val tracks: List<MusicTrack>,
    val albums: List<MusicAlbum>,
    val artists: List<MusicArtist>,
    val failures: Map<MusicSource, String> = emptyMap()
) {
    val isEmpty: Boolean get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()

    companion object {
        fun empty(query: String, sources: List<MusicSource>) =
            SearchResultBundle(query, sources, null, emptyList(), emptyList(), emptyList())
    }
}

/** Что вернул один источник. */
@Immutable
data class CatalogResult(
    val tracks: List<MusicTrack> = emptyList(),
    val albums: List<MusicAlbum> = emptyList(),
    val artists: List<MusicArtist> = emptyList()
)

/** Источник недоступен прямо сейчас (нужен токен, API закрыто): объясняем причину, а не молчим. */
class SourceUnavailableException(message: String) : java.io.IOException(message)

internal fun parseTrackUri(uri: Uri): Triple<String, String, Long>? {
    val src = uri.getQueryParameter("src") ?: return null
    val ext = uri.getQueryParameter("ext") ?: return null
    return Triple(src, ext, uri.getQueryParameter("dur")?.toLongOrNull() ?: 0L)
}
