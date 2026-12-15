package com.jarvis.app.music

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** История поисковых запросов. */
@Entity(tableName = "search_history", indices = [Index("lastUsedAt")])
data class SearchHistoryEntity(
    @PrimaryKey val text: String,
    val lastUsedAt: Long,
    val useCount: Int = 1
)

/**
 * Одна таблица на три роли трека:
 *  - библиотека: [inLibrary] = true;
 *  - история прослушиваний: [lastPlayedAt] > 0 и счётчик [playCount];
 *  - кэш ссылок на поток: [streamUrl] с временем жизни [streamExpiresAt] (5 часов).
 */
@Entity(
    tableName = "tracks",
    indices = [Index("inLibrary"), Index("lastPlayedAt"), Index("playCount")]
)
data class TrackEntity(
    @PrimaryKey val id: String,
    val source: String,
    val externalId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverUrl: String? = null,
    val durationMs: Long = 0L,
    val isExplicit: Boolean = false,
    val inLibrary: Boolean = false,
    val addedAt: Long = 0L,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val streamUrl: String? = null,
    val streamUserAgent: String? = null,
    val streamPin: String? = null,
    val streamSource: String? = null,
    val streamExpiresAt: Long = 0L
) {
    fun toMusicTrack(): MusicTrack = MusicTrack(
        source = runCatching { MusicSource.valueOf(source) }.getOrDefault(MusicSource.YOUTUBE),
        externalId = externalId,
        title = title,
        artist = artist,
        album = album,
        coverUrl = coverUrl,
        durationMs = durationMs,
        isExplicit = isExplicit
    )
}

fun MusicTrack.toEntity(): TrackEntity = TrackEntity(
    id = id,
    source = source.name,
    externalId = externalId,
    title = title,
    artist = artist,
    album = album,
    coverUrl = coverUrl,
    durationMs = durationMs,
    isExplicit = isExplicit
)

/** Ссылка на поток, лежащая в кэше. */
data class CachedLink(
    val streamUrl: String?,
    val streamUserAgent: String?,
    val streamPin: String?,
    val streamSource: String?,
    val streamExpiresAt: Long
)

@Dao
abstract class MusicDao {

    // ── метаданные ──

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract fun insertIgnore(track: TrackEntity): Long

    @Query(
        "UPDATE tracks SET title = :title, artist = :artist, album = COALESCE(:album, album), " +
            "coverUrl = COALESCE(:coverUrl, coverUrl), " +
            "durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END, " +
            "isExplicit = :explicit WHERE id = :id"
    )
    abstract fun refreshMeta(id: String, title: String, artist: String, album: String?, coverUrl: String?, durationMs: Long, explicit: Boolean)

    /** Создаёт трек или обновляет только описание: счётчики, библиотека и кэш ссылки не затираются. */
    @Transaction
    open fun upsertMeta(t: TrackEntity) {
        if (insertIgnore(t) == -1L) {
            refreshMeta(t.id, t.title, t.artist, t.album, t.coverUrl, t.durationMs, t.isExplicit)
        }
    }

    @Transaction
    open fun upsertMeta(list: List<TrackEntity>) {
        for (t in list) upsertMeta(t)
    }

    // ── прослушивания ──

    /** Атомарный инкремент на стороне SQLite: без чтения-изменения-записи, гонки невозможны. */
    @Query("UPDATE tracks SET playCount = playCount + 1, lastPlayedAt = :now WHERE id = :id")
    abstract fun incrementPlay(id: String, now: Long): Int

    @Query("SELECT playCount FROM tracks WHERE id = :id")
    abstract fun playCountOf(id: String): Int

    /** Реальный старт воспроизведения: создать трек при необходимости и атомарно +1. Возвращает новый счётчик. */
    @Transaction
    open fun registerPlayStart(t: TrackEntity, now: Long): Int {
        upsertMeta(t)
        incrementPlay(t.id, now)
        return playCountOf(t.id)
    }

    // ── библиотека и история ──

    @Query("SELECT * FROM tracks WHERE inLibrary = 1 ORDER BY addedAt DESC")
    abstract fun libraryFlow(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT :limit")
    abstract fun historyFlow(limit: Int): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT :limit")
    abstract fun mostPlayedFlow(limit: Int): Flow<List<TrackEntity>>

    @Query("SELECT inLibrary FROM tracks WHERE id = :id")
    abstract fun inLibraryFlow(id: String): Flow<Boolean?>

    @Query("SELECT * FROM tracks WHERE id = :id")
    abstract fun byId(id: String): TrackEntity?

    @Query("UPDATE tracks SET inLibrary = :inLibrary, addedAt = :now WHERE id = :id")
    abstract fun setInLibrary(id: String, inLibrary: Boolean, now: Long): Int

    @Transaction
    open fun addToLibrary(t: TrackEntity, now: Long) {
        upsertMeta(t)
        setInLibrary(t.id, true, now)
    }

    /** Из истории убираем только запись о прослушивании; трек в библиотеке остаётся. */
    @Query("UPDATE tracks SET lastPlayedAt = 0 WHERE lastPlayedAt > 0")
    abstract fun clearHistory(): Int

    /** Убрать из истории один трек (счётчик прослушиваний и библиотека не трогаются). */
    @Query("UPDATE tracks SET lastPlayedAt = 0 WHERE id = :id")
    abstract fun removeFromHistory(id: String): Int

    /** Строки, которые не нужны ни библиотеке, ни истории, ни живому кэшу ссылок. */
    @Query("DELETE FROM tracks WHERE inLibrary = 0 AND lastPlayedAt = 0 AND streamExpiresAt < :now")
    abstract fun purgeUnused(now: Long): Int

    // ── кэш ссылок ──

    @Query("SELECT streamUrl, streamUserAgent, streamPin, streamSource, streamExpiresAt FROM tracks WHERE id = :id")
    abstract fun linkOf(id: String): CachedLink?

    @Query(
        "UPDATE tracks SET streamUrl = :url, streamUserAgent = :ua, streamPin = :pin, streamSource = :src, " +
            "streamExpiresAt = :expiresAt WHERE id = :id"
    )
    abstract fun saveLink(id: String, url: String, ua: String?, pin: String?, src: String?, expiresAt: Long): Int

    @Query("UPDATE tracks SET streamUrl = NULL, streamExpiresAt = 0 WHERE id = :id")
    abstract fun dropLink(id: String): Int

    @Query("UPDATE tracks SET streamUrl = NULL, streamExpiresAt = 0 WHERE streamExpiresAt < :now AND streamUrl IS NOT NULL")
    abstract fun dropExpiredLinks(now: Long): Int

    // ── история запросов ──

    @Query("UPDATE search_history SET lastUsedAt = :now, useCount = useCount + 1 WHERE text = :text")
    abstract fun touchQuery(text: String, now: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract fun insertQuery(e: SearchHistoryEntity): Long

    @Transaction
    open fun recordQuery(text: String, now: Long) {
        if (touchQuery(text, now) == 0) insertQuery(SearchHistoryEntity(text, now, 1))
    }

    @Query("SELECT * FROM search_history ORDER BY lastUsedAt DESC LIMIT :limit")
    abstract fun recentQueriesFlow(limit: Int): Flow<List<SearchHistoryEntity>>

    /** Подсказки при вводе: запросы с таким началом (prefix уже экранирован и дополнен %). */
    @Query("SELECT * FROM search_history WHERE text LIKE :prefix ESCAPE '\\' ORDER BY useCount DESC, lastUsedAt DESC LIMIT :limit")
    abstract fun suggestions(prefix: String, limit: Int): List<SearchHistoryEntity>

    @Query("DELETE FROM search_history WHERE text = :text")
    abstract fun deleteQuery(text: String): Int

    @Query("DELETE FROM search_history")
    abstract fun clearQueries(): Int

    /** Хранить не больше N последних запросов. */
    @Query("DELETE FROM search_history WHERE text NOT IN (SELECT text FROM search_history ORDER BY lastUsedAt DESC LIMIT :keep)")
    abstract fun trimQueries(keep: Int): Int
}

/** Отдельная база музыки: не трогает JarvisDb (память, CRM) и не требует её миграций. */
@Database(entities = [SearchHistoryEntity::class, TrackEntity::class], version = 1, exportSchema = false)
abstract class MusicDb : RoomDatabase() {
    abstract fun music(): MusicDao

    companion object {
        @Volatile
        private var inst: MusicDb? = null

        fun get(context: Context): MusicDb =
            inst ?: synchronized(this) {
                inst ?: Room.databaseBuilder(context.applicationContext, MusicDb::class.java, "jarvis_music.db")
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { inst = it }
            }
    }
}
