package com.jarvis.app.player

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.jarvis.app.cloud.Tier
import com.jarvis.app.music.MultiSourceMusicRepository
import com.jarvis.app.music.MusicDb
import com.jarvis.app.music.likeKeyOf
import com.jarvis.app.v101.JarvisTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap

enum class WaveMood(val label: String) {
    ALL("Моя волна"), CHILL("Спокойное"), DRIVE("Бодрое"),
    DARK("Ночное"), FAMILIAR("Любимое"), NEW("Незнакомое")
}

// ── правила волны по тарифу ──

val WaveMood.requiredTier: Tier
    get() = when (this) {
        WaveMood.ALL, WaveMood.CHILL -> Tier.FREE
        WaveMood.DRIVE, WaveMood.DARK -> Tier.CORE
        WaveMood.FAMILIAR, WaveMood.NEW -> Tier.APEX
    }

fun WaveMood.allowedFor(tier: Tier): Boolean = tier.atLeast(requiredTier)

/** Лимит треков за сессию волны; APEX — без лимита. */
val Tier.waveLimit: Int
    get() = when (this) {
        Tier.FREE -> 20
        Tier.CORE -> 50
        Tier.APEX -> Int.MAX_VALUE
    }

/** Стартовая пачка APEX. */
const val WAVE_APEX_PREFILL = 50

/**
 * Подбор треков «Волны»: сиды, антиповтор (80 последних), анти-артист, временный бан мёртвых треков.
 * Плеером не управляет и про JarvisAudioPlayer не знает.
 */
object WaveEngine {
    private const val PREFS = "wave_engine"
    private const val RECENT_MAX = 80
    private const val ARTIST_GAP = 3 // артист не чаще 1 раза на 4 трека
    private const val BAN_MS = 15 * 60_000L
    private const val HISTORY_MS = 14L * 24 * 60 * 60_000L

    private var prefs: SharedPreferences? = null
    private val recent = ArrayDeque<String>()
    private val banned = ConcurrentHashMap<String, Long>()

    var mood: WaveMood = WaveMood.ALL
        private set

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        mood = runCatching { WaveMood.valueOf(p.getString("mood", null) ?: "ALL") }.getOrDefault(WaveMood.ALL)
        runCatching {
            val a = JSONArray(p.getString("recent", "[]"))
            for (i in 0 until a.length()) recent.addLast(a.getString(i))
        }
    }

    fun setMood(value: WaveMood) {
        mood = value
        prefs?.edit()?.putString("mood", value.name)?.apply()
    }

    fun keyOf(artist: String, title: String): String = likeKeyOf(artist.trim(), title.trim())
    fun keyOf(t: JarvisTrack): String = keyOf(t.artist, t.title)

    private fun artistOf(artist: String) = StreamResolver.firstArtist(artist).trim().lowercase()

    @Synchronized
    fun markPlayed(t: JarvisTrack) {
        val key = keyOf(t)
        recent.remove(key)
        recent.addLast(key)
        while (recent.size > RECENT_MAX) recent.removeFirst()
        prefs?.edit()?.putString("recent", JSONArray(recent.toList()).toString())?.apply()
    }

    fun ban(t: JarvisTrack) {
        banned[keyOf(t)] = SystemClock.elapsedRealtime() + BAN_MS
    }

    fun isBanned(t: JarvisTrack): Boolean {
        val key = keyOf(t)
        val until = banned[key] ?: return false
        if (SystemClock.elapsedRealtime() < until) return true
        banned.remove(key)
        return false
    }

    private class Seed(val artist: String, val title: String)

    /** До [count] новых треков, которые можно поставить после [queue]. Пусто — сеть или сиды ничего не дали. */
    suspend fun nextBatch(context: Context, queue: List<JarvisTrack>, seed: JarvisTrack?, count: Int = 6): List<JarvisTrack> =
        withContext(Dispatchers.IO) {
            init(context)
            val app = context.applicationContext
            val repo = MultiSourceMusicRepository.get(app)
            val wanted = mood

            val liked = runCatching { repo.library.first() }.getOrDefault(emptyList())
            val now = System.currentTimeMillis()
            val history = runCatching { MusicDb.get(app).music().playedBetween(now - HISTORY_MS, now + 1) }
                .getOrDefault(emptyList())
            val dislikes = app.getSharedPreferences("dotify_likes", Context.MODE_PRIVATE)

            val seeds = buildList {
                liked.forEach { add(Seed(it.artist, it.title)) }
                history.forEach { add(Seed(it.artist, it.title)) }
                if (seed != null) {
                    add(Seed(seed.artist, seed.title))
                    queue.takeLast(10).forEach { add(Seed(it.artist, it.title)) }
                }
            }

            val taken = HashSet<String>()
            synchronized(this@WaveEngine) { taken.addAll(recent) }
            queue.forEach { taken.add(keyOf(it)) }
            // «Незнакомое»: ничего из библиотеки и истории
            if (wanted == WaveMood.NEW) seeds.forEach { taken.add(keyOf(it.artist, it.title)) }

            val lastArtists = ArrayDeque(queue.takeLast(ARTIST_GAP).map { artistOf(it.artist) })
            val out = ArrayList<JarvisTrack>()

            fun offer(t: JarvisTrack): Boolean {
                if (out.size >= count || t.title.isBlank()) return false
                val key = keyOf(t)
                val artist = artistOf(t.artist)
                if (key in taken || isBanned(t)) return false
                if (artist.isNotBlank() && artist in lastArtists) return false
                if (dislikes.getBoolean("dis:like:$key", false)) return false
                taken.add(key)
                lastArtists.addLast(artist)
                while (lastArtists.size > ARTIST_GAP) lastArtists.removeFirst()
                out.add(t)
                return true
            }

            fun familiar(): List<JarvisTrack> =
                (liked.map { it.toJarvisTrack() } + history.map { row ->
                    val id = "wave:" + keyOf(row.artist, row.title).hashCode().toUInt().toString(16)
                    JarvisTrack(
                        id = id, title = row.title, artist = row.artist, durationMs = 0L,
                        durationText = "--:--", streamUri = StreamResolver.metaUri(id, row.artist, row.title)
                    )
                }).shuffled()

            if (wanted == WaveMood.FAMILIAR) familiar().forEach { offer(it) }
            // «Моя волна»: примерно треть знакомого
            if (wanted == WaveMood.ALL && seed == null) familiar().asSequence().filter { offer(it) }.take(count / 3).count()

            if (out.size < count) {
                // «волна по треку»: сначала артист и название сида, потом остальное
                val seedArtist = seed?.let { StreamResolver.firstArtist(it.artist).trim() }.orEmpty()
                val seedQueries = if (seed == null) emptyList() else
                    listOf(seedArtist, "$seedArtist mix".trim(), "${seed.title} mix").filter { it.isNotBlank() && it != "mix" }
                val artists = seeds.map { StreamResolver.firstArtist(it.artist).trim() }
                    .filter { it.isNotBlank() }.distinct().shuffled().take(6)
                val suffix = when (wanted) {
                    WaveMood.CHILL -> listOf("chill", "acoustic", "lofi")
                    WaveMood.DRIVE -> listOf("remix", "energy", "phonk")
                    WaveMood.DARK -> listOf("dark", "night", "slowed")
                    else -> listOf("", "mix")
                }
                val fallback = when (wanted) {
                    WaveMood.CHILL -> listOf("lofi chill", "chill acoustic")
                    WaveMood.DRIVE -> listOf("drive phonk", "energy hits")
                    WaveMood.DARK -> listOf("dark ambient", "night drive")
                    else -> listOf("новинки музыки", "popular hits", "indie mix")
                }
                val queries = seedQueries + artists.map { "$it ${suffix.random()}".trim() } + fallback.shuffled()
                for (q in queries) {
                    if (out.size >= count) break
                    val found = runCatching { repo.search(q, limit = 15, record = false).tracks }
                        .getOrDefault(emptyList()).shuffled()
                    // не больше двух треков с одного запроса: волна разнообразнее
                    found.asSequence().filter { offer(it.toJarvisTrack()) }.take(2).count()
                }
            }
            out
        }
}
