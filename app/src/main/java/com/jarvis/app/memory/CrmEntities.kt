package com.jarvis.app.memory

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Заказ мини-CRM. status: in_work | wait_pay | done. deadline и closedAt — миллисекунды, 0 = нет. */
@Entity(tableName = "client_projects")
data class ClientProject(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val client: String = "",
    val amount: Double = 0.0,
    val status: String = "in_work",
    val deadline: Long = 0L,
    val createdAt: Long,
    val updatedAt: Long,
    val closedAt: Long = 0L,
    val note: String = "",
    val remindedAt: Long = 0L
)

/** Страница под наблюдением: хеш текста без цифр, цены отдельно, снимок текста для краткого сравнения. */
@Entity(tableName = "watched_sites", indices = [Index(value = ["url"], unique = true)])
data class WatchedSite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val hash: String,
    val snapshot: String,
    val prices: String,
    val intervalMin: Int,
    val lastCheck: Long,
    val lastChange: Long,
    val lastError: String,
    val createdAt: Long,
    val enabled: Boolean
)

@Dao
interface CrmDao {
    @Insert
    suspend fun insert(p: ClientProject): Long

    @Update
    suspend fun update(p: ClientProject)

    @Delete
    suspend fun delete(p: ClientProject)

    @Query("SELECT * FROM client_projects ORDER BY CASE status WHEN 'done' THEN 1 ELSE 0 END, CASE WHEN deadline = 0 THEN 9223372036854775807 ELSE deadline END ASC, id DESC")
    suspend fun all(): List<ClientProject>

    @Query("SELECT * FROM client_projects ORDER BY CASE status WHEN 'done' THEN 1 ELSE 0 END, CASE WHEN deadline = 0 THEN 9223372036854775807 ELSE deadline END ASC, id DESC")
    fun observe(): Flow<List<ClientProject>>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM client_projects WHERE status = 'done' AND closedAt BETWEEN :from AND :to")
    suspend fun earned(from: Long, to: Long): Double

    @Query("SELECT COALESCE(SUM(amount), 0) FROM client_projects WHERE status = :status")
    suspend fun sumByStatus(status: String): Double

    @Query("SELECT * FROM client_projects WHERE status != 'done' AND deadline > 0 AND deadline <= :until AND remindedAt < :since")
    suspend fun due(until: Long, since: Long): List<ClientProject>
}

@Dao
interface WatchDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(s: WatchedSite): Long

    @Update
    suspend fun update(s: WatchedSite)

    @Delete
    suspend fun delete(s: WatchedSite)

    @Query("SELECT * FROM watched_sites ORDER BY createdAt DESC")
    suspend fun all(): List<WatchedSite>

    @Query("SELECT * FROM watched_sites ORDER BY createdAt DESC")
    fun observe(): Flow<List<WatchedSite>>

    @Query("SELECT * FROM watched_sites WHERE url = :url LIMIT 1")
    suspend fun byUrl(url: String): WatchedSite?
}
