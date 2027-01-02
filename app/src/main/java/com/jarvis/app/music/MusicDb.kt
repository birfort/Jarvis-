package com.jarvis.app.music

import androidx.compose.runtime.Immutable
import android.content.Context
import androidx.room.ColumnInfo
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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** История поисковых запросов. */
@Entity(tableName = "search_history", indices = [Index("lastUsedAt")])
@Immutable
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
 *
 * Для единой библиотеки со старым хранилищем профиля (SharedPreferences «dotify_likes» / «birfort_tracks»):
 *  - [likeKey] — «артист|название» в нижнем регистре, тот же ключ, что у старых лайков (см. [likeKeyOf]);
 *  - [disliked] — реакция «не нравится»;
 *  - [downloadedAt] > 0 — трек целиком скачан в офлайн-кэш (см. OfflineDownloads).
 */
@Entity(
    tableName = "tracks",
    indices = [Index("inLibrary"), Index("lastPlayedAt"), Index("playCount"), Index("likeKey"), Index("downloadedAt")]
)
@Immutable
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
    val streamExpiresAt: Long = 0L,
    @ColumnInfo(defaultValue = "''") val likeKey: String = "",
    @ColumnInfo(defaultValue = "0") val disliked: Boolean = false,
    @ColumnInfo(defaultValue = "0") val downloadedAt: Long = 0L
) {
    fun toMusicTrack(): MusicTrack = MusicTrack(
        // неизвестный источник (старые строки «OTHER») — это трек без площадки: LOCAL, а не YouTube
        source = runCatching { MusicSource.valueOf(source) }.getOrDefault(MusicSource.LOCAL),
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
    isExplicit = isExplicit,
    likeKey = likeKeyOf(artist, title)
)

/** Трек, у которого известны только артист и название (старые лайки и история). */
fun localEntity(artist: String, title: String): TrackEntity {
    val key = likeKeyOf(artist, title)
    return TrackEntity(
        id = "LOCAL:$key", source = MusicSource.LOCAL.name, externalId = key,
        title = title, artist = artist, likeKey = key
    )
}

/** Ссылка на поток, лежащая в кэше. */
@Immutable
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
    open fun upsertMeta(t0: TrackEntity) {
        val t = if (t0.likeKey.isEmpty()) t0.copy(likeKey = likeKeyOf(t0.artist, t0.title)) else t0
        if (insertIgnore(t) == -1L) {
            refreshMeta(t.id, t.title, t.artist, t.album, t.coverUrl, t.durationMs, t.isExplicit)
        } else if (t.source != MusicSource.LOCAL.name) {
            absorbLocal(t.id, t.likeKey)
        }
    }

    /**
     * Появилась «настоящая» запись трека (с площадкой и обложкой), а раньше он жил как LOCAL из старого хранилища:
     * переносим на неё библиотеку, историю, реакции и загрузку и удаляем дубль, чтобы в списках не было двух копий.
     */
    @Transaction
    open fun absorbLocal(realId: String, key: String) {
        if (key.isEmpty()) return
        val local = byId("LOCAL:$key") ?: return
        val real = byId(realId) ?: return
        if (real.id == local.id) return
        mergeInto(
            realId,
            inLibrary = real.inLibrary || local.inLibrary,
            addedAt = maxOf(real.addedAt, local.addedAt),
            playCount = maxOf(real.playCount, local.playCount),
            lastPlayedAt = maxOf(real.lastPlayedAt, local.lastPlayedAt),
            disliked = real.disliked || local.disliked,
            downloadedAt = maxOf(real.downloadedAt, local.downloadedAt)
        )
        deleteById(local.id)
    }

    @Query(
        "UPDATE tracks SET inLibrary = :inLibrary, addedAt = :addedAt, playCount = :playCount, lastPlayedAt = :lastPlayedAt, " +
            "disliked = :disliked, downloadedAt = :downloadedAt WHERE id = :id"
    )
    abstract fun mergeInto(id: String, inLibrary: Boolean, addedAt: Long, playCount: Int, lastPlayedAt: Long, disliked: Boolean, downloadedAt: Long): Int

    @Query("DELETE FROM tracks WHERE id = :id")
    abstract fun deleteById(id: String): Int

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
    open fun registerPlayStart(t0: TrackEntity, now: Long): Int {
        val t = if (t0.likeKey.isEmpty()) t0.copy(likeKey = likeKeyOf(t0.artist, t0.title)) else t0
        upsertMeta(t)
        // трек без площадки считаем на «настоящей» записи, если она уже есть (иначе в истории будут две копии)
        val id = if (t.source == MusicSource.LOCAL.name) (preferredByKey(t.likeKey)?.id ?: t.id) else t.id
        incrementPlay(id, now)
        return playCountOf(id)
    }

    @Query("SELECT * FROM tracks WHERE playCount > 0 AND lastPlayedAt >= :from AND lastPlayedAt < :to")
    abstract fun playedBetween(from: Long, to: Long): List<TrackEntity>

    // ── библиотека и история ──

    @Query("SELECT * FROM tracks WHERE inLibrary = 1 ORDER BY addedAt DESC")
    abstract fun libraryFlow(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT :limit")
    abstract fun historyFlow(limit: Int): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT :limit")
    abstract fun historyNow(limit: Int): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT :limit")
    abstract fun mostPlayedFlow(limit: Int): Flow<List<TrackEntity>>

    @Query("SELECT inLibrary FROM tracks WHERE id = :id")
    abstract fun inLibraryFlow(id: String): Flow<Boolean?>

    @Query("SELECT * FROM tracks WHERE id = :id")
    abstract fun byId(id: String): TrackEntity?

    /** Запись по ключу «артист|название»: настоящая (с площадкой) важнее LOCAL. */
    @Query("SELECT * FROM tracks WHERE likeKey = :key ORDER BY (source = 'LOCAL') ASC, inLibrary DESC LIMIT 1")
    abstract fun preferredByKey(key: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE likeKey = :key")
    abstract fun allByKey(key: String): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE inLibrary = 1")
    abstract fun libraryNow(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE likeKey = ''")
    abstract fun withoutKey(): List<TrackEntity>

    @Query("UPDATE tracks SET likeKey = :key WHERE id = :id")
    abstract fun setKey(id: String, key: String): Int

    @Query("UPDATE tracks SET inLibrary = :inLibrary, addedAt = :now WHERE likeKey = :key")
    abstract fun setInLibraryByKey(key: String, inLibrary: Boolean, now: Long): Int

    /** Лайк из старого хранилища: включает трек в библиотеку, а если его в Room ещё нет — создаёт LOCAL-запись. */
    @Transaction
    open fun likeByKey(artist: String, title: String, liked: Boolean, at: Long) {
        if (artist.isBlank() && title.isBlank()) return
        val key = likeKeyOf(artist, title)
        if (liked) {
            val row = preferredByKey(key)
            if (row == null) {
                insertIgnore(localEntity(artist, title))
                setInLibrary("LOCAL:$key", true, at)
            } else if (!row.inLibrary) {
                setInLibrary(row.id, true, at)
            }
        } else {
            setInLibraryByKey(key, false, 0L)
        }
    }

    /** История из старого хранилища: поднимает lastPlayedAt и счётчик, но никогда не уменьшает уже накопленное. */
    @Transaction
    open fun mergeHistory(artist: String, title: String, lastAt: Long, plays: Int) {
        if (artist.isBlank() && title.isBlank()) return
        val key = likeKeyOf(artist, title)
        var row = preferredByKey(key)
        if (row == null) {
            insertIgnore(localEntity(artist, title))
            row = byId("LOCAL:$key")
        }
        val r = row ?: return
        mergeInto(
            r.id, r.inLibrary, r.addedAt, maxOf(r.playCount, plays), maxOf(r.lastPlayedAt, lastAt), r.disliked, r.downloadedAt
        )
    }

    @Query("UPDATE tracks SET disliked = :disliked WHERE likeKey = :key")
    abstract fun setDislikedByKey(key: String, disliked: Boolean): Int

    /** «Не нравится»: если трека в Room ещё нет, заводим для него невидимую LOCAL-запись, чтобы реакция не потерялась. */
    @Transaction
    open fun dislikeByKey(artist: String, title: String, disliked: Boolean) {
        if (artist.isBlank() && title.isBlank()) return
        val key = likeKeyOf(artist, title)
        if (disliked && preferredByKey(key) == null) insertIgnore(localEntity(artist, title))
        setDislikedByKey(key, disliked)
    }

    @Query("UPDATE tracks SET lastPlayedAt = 0 WHERE likeKey = :key")
    abstract fun removeFromHistoryByKey(key: String): Int

    @Query("SELECT likeKey FROM tracks WHERE disliked = 1")
    abstract fun dislikedKeys(): List<String>

    // ── офлайн ──

    @Query("SELECT id FROM tracks WHERE downloadedAt > 0")
    abstract fun downloadedIdsFlow(): Flow<List<String>>

    @Query("SELECT * FROM tracks WHERE downloadedAt > 0")
    abstract fun downloadedNow(): List<TrackEntity>

    @Query("UPDATE tracks SET downloadedAt = :at WHERE id = :id")
    abstract fun setDownloaded(id: String, at: Long): Int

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
    @Query("DELETE FROM tracks WHERE inLibrary = 0 AND lastPlayedAt = 0 AND downloadedAt = 0 AND disliked = 0 AND streamExpiresAt < :now")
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

    @Query("UPDATE tracks SET streamUrl = NULL, streamExpiresAt = 0 WHERE streamUrl IS NOT NULL")
    abstract fun dropAllLinks(): Int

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

// ───────────────────────── плейлисты ─────────────────────────

@Entity(tableName = "playlists")
@Immutable
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val coverUrl: String? = null,
    val sourceUrl: String? = null,
    val createdAt: Long
)

/** Своя копия метаданных: очистка таблицы tracks (purgeUnused) плейлисты не задевает. */
@Entity(tableName = "playlist_tracks", primaryKeys = ["playlistId", "position"])
@Immutable
data class PlaylistTrackEntity(
    val playlistId: Long,
    val position: Int,
    val source: String,
    val externalId: String,
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val durationMs: Long
) {
    fun toMusicTrack() = MusicTrack(
        source = runCatching { MusicSource.valueOf(source) }.getOrDefault(MusicSource.LOCAL),
        externalId = externalId, title = title, artist = artist, coverUrl = coverUrl, durationMs = durationMs
    )
}

@Immutable
data class PlaylistSummary(val id: Long, val name: String, val coverUrl: String?, val sourceUrl: String?, val count: Int)

@Dao
abstract class PlaylistDao {
    @Query(
        "SELECT p.id, p.name, p.coverUrl, p.sourceUrl, COUNT(t.position) AS count FROM playlists p " +
            "LEFT JOIN playlist_tracks t ON t.playlistId = p.id GROUP BY p.id ORDER BY p.createdAt DESC"
    )
    abstract fun summaries(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :id ORDER BY position")
    abstract fun tracks(id: Long): List<PlaylistTrackEntity>

    @Query("SELECT * FROM playlists")
    abstract fun all(): List<PlaylistEntity>

    @Insert
    abstract fun insert(p: PlaylistEntity): Long

    @Insert
    abstract fun insertTracks(list: List<PlaylistTrackEntity>)

    @Query("DELETE FROM playlists WHERE id = :id")
    abstract fun deletePlaylist(id: Long)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id")
    abstract fun deleteTracks(id: Long)

    @Transaction
    open fun delete(id: Long) {
        deleteTracks(id)
        deletePlaylist(id)
    }

    /** Дописывает в конец только те треки, которых в плейлисте ещё нет. */
    @Transaction
    open fun append(id: Long, list: List<MusicTrack>): Int {
        val have = tracks(id)
        val keys = have.mapTo(HashSet()) { likeKeyOf(it.artist, it.title) }
        val fresh = list.filter { keys.add(likeKeyOf(it.artist, it.title)) }
        var position = (have.maxOfOrNull { it.position } ?: -1) + 1
        insertTracks(fresh.map { t ->
            PlaylistTrackEntity(id, position++, t.source.name, t.externalId, t.title, t.artist, t.coverUrl, t.durationMs)
        })
        return fresh.size
    }

    /** [replaceId] — заменить существующий плейлист одной транзакцией. */
    @Transaction
    open fun save(p: PlaylistEntity, list: List<MusicTrack>, replaceId: Long?): Long {
        if (replaceId != null) delete(replaceId)
        val id = insert(p)
        insertTracks(list.mapIndexed { i, t ->
            PlaylistTrackEntity(id, i, t.source.name, t.externalId, t.title, t.artist, t.coverUrl, t.durationMs)
        })
        return id
    }
}

/** Отдельная база музыки: не трогает JarvisDb (память, CRM) и не требует её миграций. */
@Database(entities = [SearchHistoryEntity::class, TrackEntity::class, PlaylistEntity::class, PlaylistTrackEntity::class], version = 3, exportSchema = false)
abstract class MusicDb : RoomDatabase() {
    abstract fun music(): MusicDao
    abstract fun playlists(): PlaylistDao

    companion object {
        @Volatile
        private var inst: MusicDb? = null

        /**
         * 1 → 2: ключ «артист|название», реакция «не нравится», отметка офлайн-загрузки.
         * Ключи уже существующих строк дозаполняются в Kotlin (SQLite lower() не понимает кириллицу).
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN likeKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE tracks ADD COLUMN disliked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tracks ADD COLUMN downloadedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_likeKey ON tracks (likeKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_downloadedAt ON tracks (downloadedAt)")
                db.query("SELECT id, artist, title, source FROM tracks").use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0)
                        val key = likeKeyOf(c.getString(1).orEmpty(), c.getString(2).orEmpty())
                        db.execSQL("UPDATE tracks SET likeKey = ? WHERE id = ?", arrayOf<Any>(key, id))
                        // старые строки «OTHER» (трек без площадки) становятся LOCAL с общим id «LOCAL:артист|название»
                        if (c.getString(3) == "OTHER") {
                            db.execSQL(
                                "UPDATE OR IGNORE tracks SET id = ?, source = 'LOCAL', externalId = ? WHERE id = ?",
                                arrayOf<Any>("LOCAL:$key", key, id)
                            )
                        }
                    }
                }
                db.execSQL("DELETE FROM tracks WHERE source = 'OTHER'") // дубли, которые не удалось переименовать
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `coverUrl` TEXT, `sourceUrl` TEXT, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `playlist_tracks` (`playlistId` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
                        "`source` TEXT NOT NULL, `externalId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, " +
                        "`coverUrl` TEXT, `durationMs` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `position`))"
                )
            }
        }

        fun get(context: Context): MusicDb =
            inst ?: synchronized(this) {
                inst ?: Room.databaseBuilder(context.applicationContext, MusicDb::class.java, "jarvis_music.db")
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { inst = it }
            }
    }
}
