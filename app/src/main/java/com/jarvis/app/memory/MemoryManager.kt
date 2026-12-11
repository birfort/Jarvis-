package com.jarvis.app.memory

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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.ChatTurn
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.data.Memory
import com.jarvis.app.data.UserPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@Entity(tableName = "facts", indices = [Index(value = ["norm"], unique = true)])
data class FactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val norm: String,
    val category: String,
    val createdAt: Long,
    val lastUsedAt: Long,
    val uses: Int = 0
)

@Dao
interface FactDao {
    @Query("SELECT * FROM facts ORDER BY createdAt DESC")
    suspend fun all(): List<FactEntity>

    @Query("SELECT * FROM facts ORDER BY createdAt DESC")
    fun observe(): Flow<List<FactEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(f: FactEntity): Long

    @Query("DELETE FROM facts WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM facts")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM facts")
    suspend fun count(): Int

    @Query("DELETE FROM facts WHERE id IN (SELECT id FROM facts ORDER BY lastUsedAt ASC LIMIT :n)")
    suspend fun trimOldest(n: Int)

    @Query("UPDATE facts SET lastUsedAt = :t, uses = uses + 1 WHERE id IN (:ids)")
    suspend fun touch(ids: List<Long>, t: Long)
}

@Database(entities = [FactEntity::class, ClientProject::class, WatchedSite::class], version = 2, exportSchema = false)
abstract class JarvisDb : RoomDatabase() {
    abstract fun facts(): FactDao
    abstract fun crm(): CrmDao
    abstract fun sites(): WatchDao

    companion object {
        @Volatile
        private var inst: JarvisDb? = null

        /** 1 -> 2: добавлены мини-CRM и наблюдение за сайтами; факты памяти не трогаем. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `client_projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `client` TEXT NOT NULL, " +
                        "`amount` REAL NOT NULL, `status` TEXT NOT NULL, `deadline` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`closedAt` INTEGER NOT NULL, `note` TEXT NOT NULL, `remindedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `watched_sites` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `url` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`hash` TEXT NOT NULL, `snapshot` TEXT NOT NULL, `prices` TEXT NOT NULL, `intervalMin` INTEGER NOT NULL, `lastCheck` INTEGER NOT NULL, " +
                        "`lastChange` INTEGER NOT NULL, `lastError` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `enabled` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_watched_sites_url` ON `watched_sites` (`url`)")
            }
        }

        fun get(ctx: Context): JarvisDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, JarvisDb::class.java, "jarvis_v6.db")
                .addMigrations(MIGRATION_1_2)
                .build().also { inst = it }
        }
    }
}

/** Скользящее окно диалога (20 реплик) + фоновое извлечение фактов о пользователе в Room. */
object MemoryManager {
    private const val WINDOW = 20
    private const val EXTRACT_EVERY = 4
    private const val MAX_FACTS = 300

    private lateinit var db: JarvisDb
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val extracting = AtomicBoolean(false)
    private val turnCounter = AtomicInteger(0)
    private val window = ArrayList<ChatTurn>()

    private const val EXTRACT_SYSTEM = """Ты извлекаешь долговременные факты о пользователе из диалога. Верни ТОЛЬКО JSON:
{"facts":[{"text":"короткий факт одним предложением","category":"person|music|project|habit|task|other"}]}
Бери только новое и устойчивое: имена друзей и близких, названия треков, артистов и проектов, привычки, задачи, предпочтения, рабочие детали. Максимум 5 фактов. Пиши от третьего лица («Друга зовут Артём»). Не записывай пароли, ключи, номера карт и документов, точные адреса, диагнозы, разовые настроения и то, что уже известно. Если нового нет — {"facts":[]}."""

    fun init(ctx: Context) {
        db = JarvisDb.get(ctx)
    }

    private fun dao() = db.facts()

    fun database(): JarvisDb = db

    // ------------------------------------------------------------ окно диалога

    fun seed(turns: List<ChatTurn>) {
        synchronized(window) {
            if (window.isEmpty()) window.addAll(turns.takeLast(WINDOW))
        }
    }

    fun window(): List<ChatTurn> = synchronized(window) { window.toList() }

    fun onExchange(app: JarvisApp, user: String, assistant: String) {
        synchronized(window) {
            window += ChatTurn("user", user.take(800))
            if (assistant.isNotBlank()) window += ChatTurn("assistant", assistant.take(800))
            while (window.size > WINDOW) window.removeAt(0)
        }
        if (!Memory.enabled(app.prefs)) return
        if (turnCounter.incrementAndGet() % EXTRACT_EVERY == 0) scope.launch { extract(app) }
    }

    // ------------------------------------------------------------ факты

    suspend fun relevant(app: JarvisApp, query: String, limit: Int = 10): List<String> {
        if (!Memory.enabled(app.prefs)) return emptyList()
        val all = dao().all()
        if (all.isEmpty()) return emptyList()
        val q = tokens(query)
        val now = System.currentTimeMillis()
        val scored = all.map { f ->
            val overlap = tokens(f.text).count { it in q }
            val ageDays = (now - maxOf(f.lastUsedAt, f.createdAt)) / 86_400_000.0
            Triple(f, overlap, overlap * 3.0 + 1.0 / (1.0 + ageDays) + minOf(f.uses, 5) * 0.1)
        }
        val hits = scored.filter { it.second > 0 }.sortedByDescending { it.third }.take(limit).map { it.first }.toMutableList()
        if (hits.size < 3) {
            for (f in all) {
                if (hits.size >= 3) break
                if (hits.none { it.id == f.id }) hits += f
            }
        }
        dao().touch(hits.map { it.id }, now)
        return hits.map { it.text }
    }

    suspend fun all(): List<FactEntity> = dao().all()
    fun observe(): Flow<List<FactEntity>> = dao().observe()
    suspend fun delete(id: Long) = dao().delete(id)
    suspend fun clear() = dao().clear()
    suspend fun add(text: String, category: String = "other"): Boolean = addInternal(text, category)

    /** Переносит факты из старого хранилища («запомни …») в Room один раз и очищает старый ключ. */
    suspend fun importLegacy(prefs: UserPrefs) {
        val old = Memory.list(prefs)
        if (old.isEmpty()) return
        old.forEach { addInternal(it, "other") }
        prefs.setRawString("memory_facts", "")
    }

    private suspend fun addInternal(raw: String, category: String): Boolean {
        val text = raw.replace("\n", " ").trim().take(240)
        if (text.length < 4 || looksSecret(text)) return false
        val norm = norm(text)
        val existing = dao().all()
        val stems = stemSet(text)
        if (existing.any { it.norm == norm || jaccard(stemSet(it.text), stems) >= 0.7 }) return false
        val now = System.currentTimeMillis()
        val id = dao().insert(FactEntity(text = text, norm = norm, category = category.take(20), createdAt = now, lastUsedAt = now))
        val over = dao().count() - MAX_FACTS
        if (over > 0) dao().trimOldest(over)
        return id > 0
    }

    private suspend fun extract(app: JarvisApp) {
        if (!extracting.compareAndSet(false, true)) return
        try {
            val cfg = app.v6
            if (!cfg.active()) return
            val recent = window().takeLast(10)
            if (recent.isEmpty()) return
            val known = dao().all().take(40).joinToString("\n") { "- " + it.text }
            val dialog = recent.joinToString("\n") { (if (it.role == "user") "Пользователь: " else "Джарвис: ") + it.content }
            val raw = JarvisBrain.complete(
                cfg, EXTRACT_SYSTEM,
                listOf(ChatTurn("user", "Уже известно:\n$known\n\nДиалог:\n$dialog")),
                400, json = true, readTimeoutSec = 40, temperature = 0.1
            )
            val s = raw.substring(raw.indexOf('{').coerceAtLeast(0), raw.lastIndexOf('}').let { if (it < 0) raw.length else it + 1 })
            val arr = JSONObject(s).optJSONArray("facts") ?: return
            for (i in 0 until minOf(arr.length(), 5)) {
                val f = arr.optJSONObject(i) ?: continue
                addInternal(f.optString("text"), f.optString("category", "other"))
            }
        } catch (_: Exception) {
            // фоновая задача: ошибки сети и разбора не должны мешать диалогу
        } finally {
            extracting.set(false)
        }
    }

    // ------------------------------------------------------------ утилиты

    private fun norm(s: String) = s.lowercase().replace('ё', 'е').replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun tokens(s: String): Set<String> =
        norm(s).split(' ').filter { it.length >= 3 }.map { it.take(5) }.toSet()

    private fun stemSet(s: String) = tokens(s)

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.count { it in b }.toDouble()
        return inter / (a.size + b.size - inter)
    }

    private val secretWords = listOf("пароль", "password", "cvv", "pin-код", "пин-код", "номер карты", "токен", "api key", "api-ключ")

    private fun looksSecret(s: String): Boolean {
        val low = s.lowercase()
        return secretWords.any { low.contains(it) } || Regex("\\d{12,}").containsMatchIn(s.replace(" ", ""))
    }
}
