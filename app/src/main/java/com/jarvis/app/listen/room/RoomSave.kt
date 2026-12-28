package com.jarvis.app.listen.room

import android.content.Context
import com.jarvis.app.music.MultiSourceMusicRepository
import com.jarvis.app.music.MusicDb
import com.jarvis.app.music.MusicSource
import com.jarvis.app.music.MusicTrack
import com.jarvis.app.music.PlaylistEntity
import com.jarvis.app.music.likeKeyOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Сохранение музыки из комнаты себе, без дублей по «артист|название». */
object RoomSave {
    private fun TrackRef.toMusic(): MusicTrack {
        val source = MusicSource.values().firstOrNull { it.name == sourceKey.substringBefore(':') }
        return MusicTrack(
            source = source ?: MusicSource.LOCAL,
            externalId = if (source != null) sourceKey.substringAfter(':') else sourceKey,
            title = title, artist = artist, coverUrl = coverUrl, durationMs = durationMs
        )
    }

    /** false — трек уже был в лайках. */
    suspend fun like(ctx: Context, ref: TrackRef): Boolean = withContext(Dispatchers.IO) {
        val have = MusicDb.get(ctx).music().preferredByKey(likeKeyOf(ref.artist, ref.title))
        if (have?.inLibrary == true) false
        else {
            MultiSourceMusicRepository.get(ctx).addToLibrary(ref.toMusic())
            true
        }
    }

    suspend fun playlists(ctx: Context): List<PlaylistEntity> =
        withContext(Dispatchers.IO) { MusicDb.get(ctx).playlists().all() }

    /** [id] == null — плейлист с именем [name] (создаётся, если нет). Возвращает, сколько треков добавлено. */
    suspend fun toPlaylist(ctx: Context, id: Long?, name: String, refs: List<TrackRef>): Int = withContext(Dispatchers.IO) {
        val dao = MusicDb.get(ctx).playlists()
        val tracks = refs.map { it.toMusic() }.distinctBy { likeKeyOf(it.artist, it.title) }
        val target = id ?: dao.all().firstOrNull { it.sourceUrl == null && it.name.equals(name, true) }?.id
        if (target != null) dao.append(target, tracks)
        else {
            dao.save(
                PlaylistEntity(name = name, coverUrl = tracks.firstOrNull()?.coverUrl, sourceUrl = null, createdAt = System.currentTimeMillis()),
                tracks, null
            )
            tracks.size
        }
    }
}
