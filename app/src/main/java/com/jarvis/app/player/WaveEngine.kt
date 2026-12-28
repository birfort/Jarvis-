package com.jarvis.app.player

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.jarvis.app.cloud.Tier
import com.jarvis.app.music.MultiSourceMusicRepository
import com.jarvis.app.music.MusicDb
import com.jarvis.app.v101.JarvisTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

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
 * Подбор треков «Волны»: сиды, антиповтор (80 последних), скоринг, лимиты на артиста, фильтр мусора, скипы и временный бан.
 * Плеером не управляет и про JarvisAudioPlayer не знает.
 */
object WaveEngine {
    private const val PREFS = "wave_engine"
    private const val RECENT_MAX = 200
    private const val ARTIST_GAP = 4 // любой артист: не чаще 1 раза на 5 треков
    private const val SEED_GAP = 7 // артист сида: не чаще 1 раза на 8 треков
    private const val SKIP_MS = 15_000L
    private const val PENALTY_MS = 25 * 60_000L
    private const val MIN_DURATION = 55_000L
    private const val MAX_DURATION = 8 * 60_000L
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
            for (i in 0 until a.length()) {
                val raw = a.getString(i)
                recent.addLast(keyOf(raw.substringBefore('|'), raw.substringAfter('|')))
            }
        }
    }

    fun setMood(value: WaveMood) {
        mood = value
        prefs?.edit()?.putString("mood", value.name)?.apply()
    }

    private val brackets = Regex("\\([^()]*\\)|\\[[^\\[\\]]*\\]|\\{[^{}]*\\}|【[^】]*】")
    private val featTail = Regex("(?<![\\p{L}\\p{N}])(feat\\.?|ft\\.|prod\\.?)(?![\\p{L}\\p{N}]).*")
    private val noise = Regex("(?<![\\p{L}\\p{N}])(official|music video|audio|lyrics?|video|visuali[sz]er|hd|4k)(?![\\p{L}\\p{N}])")
    private val artistNoise = Regex("\\s*-\\s*topic$|vevo$|(?<![\\p{L}\\p{N}])official(?![\\p{L}\\p{N}])")
    private val notWord = Regex("[^\\p{L}\\p{N}]+")
    private val artistSplit = Regex(",|&|;| feat\\.? | ft\\.? | x ")

    // явный мусор — в любом месте названия
    private val junk = Regex(
        "(?<![\\p{L}\\p{N}])(karaoke|караоке|instrumental|минус|минусовка|8d|16d|slowed|sped[ -]?up|speed[ -]?up|" +
            "nightcore|bass[ -]?boost(ed)?|reaction|реакция|podcast|подкаст|(1|one) hour|1 час|mix 1 hour|" +
            "teaser|тизер|snippet|сниппет|отрывок|compilation|сборник|full album|весь альбом|tutorial|разбор)(?![\\p{L}\\p{N}])|#(shorts|tiktok)"
    )
    // cover / live — только как пометка: в скобках или после тире, чтобы не выкинуть «Live Your Life»
    private val junkTag = Regex(
        "[(\\[][^)\\]]*(?<![\\p{L}\\p{N}])(cover|кавер|live)(?![\\p{L}\\p{N}])[^)\\]]*[)\\]]|" +
            "[-|–—]\\s*(cover|кавер|live)(?![\\p{L}\\p{N}])|(?<![\\p{L}\\p{N}])(cover by|live (at|in|from))(?![\\p{L}\\p{N}])"
    )

    // хвост «- DJ X Remix» / «- Radio Edit»: для ключа это тот же трек
    private val versionTail = Regex("\\s+[-–—|]\\s+[^-–—|]*(?<![\\p{L}\\p{N}])(remix|ремикс|rework|mashup|bootleg|edit|version)(?![\\p{L}\\p{N}])[^-–—|]*$")
    private val remixMark = Regex("(?<![\\p{L}\\p{N}])(remix|ремикс|rework|mashup|bootleg)(?![\\p{L}\\p{N}])")

    private fun isRemix(t: JarvisTrack) = remixMark.containsMatchIn(t.title.lowercase())

    /** Длинное название (3+ слова) ловит перезаливы одной песни с другим «артистом»; короткие не трогаем. */
    private fun longTitle(key: String): String? =
        key.substringAfter('|').takeIf { it.length >= 14 && it.count { c -> c == ' ' } >= 2 }

    private fun clean(s: String) = s.replace(notWord, " ").trim()

    private fun artistsOf(artist: String): List<String> =
        artist.lowercase().split(artistSplit)
            .map { clean(it.trim().replace(artistNoise, "").replace(brackets, " ")) }
            .filter { it.isNotEmpty() }

    private fun artistOf(artist: String) = artistsOf(artist).firstOrNull().orEmpty()

    private fun titleOf(artist: String, title: String): String {
        var t = title.lowercase().replace(brackets, " ")
        // YouTube / SoundCloud часто пишут «Артист - Название»
        val parts = t.split(" - ", " – ", " — ", limit = 2)
        if (parts.size == 2 && clean(parts[0]) == artistOf(artist)) t = parts[1]
        return clean(t.replace(versionTail, " ").replace(featTail, " ").replace(noise, " ")).ifEmpty { clean(title.lowercase()) }
    }

    fun keyOf(artist: String, title: String): String = "${artistOf(artist)}|${titleOf(artist, title)}"
    fun keyOf(t: JarvisTrack): String = keyOf(t.artist, t.title)

    private fun isJunk(t: JarvisTrack): Boolean {
        if (t.durationMs > 0L && (t.durationMs < MIN_DURATION || t.durationMs > MAX_DURATION)) return true
        val title = t.title.lowercase()
        return junk.containsMatchIn(title) || junkTag.containsMatchIn(title)
    }

    // ── сессия: скипы и дизлайки ──

    private val skipped = ConcurrentHashMap<String, Long>()
    private val disliked = ConcurrentHashMap.newKeySet<String>()

    fun newSession() {
        skipped.clear()
        disliked.clear()
    }

    fun onSkipped(t: JarvisTrack, playedMs: Long) {
        if (playedMs >= SKIP_MS) return
        val artist = artistOf(t.artist)
        if (artist.isNotEmpty()) skipped[artist] = SystemClock.elapsedRealtime() + PENALTY_MS
    }

    fun dislike(t: JarvisTrack) {
        ban(t)
        val artist = artistOf(t.artist)
        if (artist.isNotEmpty()) disliked.add(artist)
    }

    private fun penalty(artist: String): Int {
        var p = 0
        val until = skipped[artist]
        if (until != null && SystemClock.elapsedRealtime() < until) p += 30
        if (artist in disliked) p += 50
        return p
    }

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
    private class Candidate(val track: JarvisTrack, val moodMatch: Boolean)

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
            val prefsLikes = app.getSharedPreferences("dotify_likes", Context.MODE_PRIVATE)
            val dislikedKeys = prefsLikes.all
                .filter { it.key.startsWith("dis:like:") && it.value == true }
                .map { val raw = it.key.removePrefix("dis:like:"); keyOf(raw.substringBefore('|'), raw.substringAfter('|')) }
                .toHashSet()

            val seeds = buildList {
                liked.forEach { add(Seed(it.artist, it.title)) }
                history.forEach { add(Seed(it.artist, it.title)) }
                if (seed != null) queue.takeLast(10).forEach { add(Seed(it.artist, it.title)) }
            }
            val knownArtists = HashSet<String>()
            liked.forEach { knownArtists.add(artistOf(it.artist)) }
            history.forEach { knownArtists.add(artistOf(it.artist)) }

            val taken = HashSet<String>()
            val last5 = synchronized(this@WaveEngine) {
                taken.addAll(recent)
                recent.toList().takeLast(5)
            }
            val recentArtists = last5.map { it.substringBefore('|') }.toHashSet()
            queue.forEach { taken.add(keyOf(it)) }
            seed?.let { taken.add(keyOf(it)) }
            // «Незнакомое»: ничего из библиотеки и истории
            if (wanted == WaveMood.NEW) {
                liked.forEach { taken.add(keyOf(it.artist, it.title)) }
                history.forEach { taken.add(keyOf(it.artist, it.title)) }
            }

            val takenTitles = taken.mapNotNullTo(HashSet()) { longTitle(it) }

            val seedArtist = seed?.let { artistOf(it.artist) }.orEmpty()
            val seedTitle = seed?.let { titleOf(it.artist, it.title) }.orEmpty()

            fun usable(t: JarvisTrack): Boolean {
                if (t.title.isBlank() || isJunk(t)) return false
                val key = keyOf(t)
                return key !in taken && longTitle(key)?.let { it in takenTitles } != true &&
                    key !in dislikedKeys && !isBanned(t)
            }

            // артисты (включая фиты) по порядку очереди — для лимитов повторов
            val timeline = ArrayList<List<String>>(queue.map { artistsOf(it.artist) })

            fun fitsLimits(t: JarvisTrack): Boolean {
                val artists = artistsOf(t.artist)
                if (seedArtist.isNotEmpty() && seedArtist in artists &&
                    timeline.takeLast(SEED_GAP).any { seedArtist in it }
                ) return false
                val window = timeline.takeLast(ARTIST_GAP)
                return artists.none { a -> window.any { a in it } }
            }

            fun score(c: Candidate): Int {
                val artist = artistOf(c.track.artist)
                var s = 0
                if (artist != seedArtist && titleOf(c.track.artist, c.track.title) != seedTitle) s += 35
                if (artist in knownArtists && artist !in recentArtists) s += 25
                if (c.moodMatch) s += 20
                if (c.track.durationMs in 90_000L..270_000L) s += 15
                if (artist in recentArtists) s -= 60
                return s - penalty(artist)
            }

            val out = ArrayList<JarvisTrack>()

            /** Взвешенный выбор из топ-10; лимиты по артисту и дубли — жёсткие. */
            fun pick(pool: MutableList<Candidate>, max: Int) {
                var added = 0
                while (added < max && out.size < count) {
                    val top = pool.filter { usable(it.track) && fitsLimits(it.track) }
                        .map { it to score(it) }
                        .sortedByDescending { it.second }
                        .take(10)
                    if (top.isEmpty()) return
                    val floor = top.last().second - 10
                    var roll = Random.nextInt(top.sumOf { it.second - floor })
                    val chosen = top.first { roll -= it.second - floor; roll < 0 }.first
                    pool.remove(chosen)
                    out.add(chosen.track)
                    taken.add(keyOf(chosen.track))
                    longTitle(keyOf(chosen.track))?.let { takenTitles.add(it) }
                    timeline.add(artistsOf(chosen.track.artist))
                    added++
                }
            }

            fun familiar(): MutableList<Candidate> =
                (liked.map { it.toJarvisTrack() } + history.map { row ->
                    val id = "wave:" + keyOf(row.artist, row.title).hashCode().toUInt().toString(16)
                    JarvisTrack(
                        id = id, title = row.title, artist = row.artist, durationMs = 0L,
                        durationText = "--:--", streamUri = StreamResolver.metaUri(id, row.artist, row.title)
                    )
                }).distinctBy { keyOf(it) }.shuffled()
                    .map { Candidate(it, wanted == WaveMood.ALL) }.toMutableList()

            if (wanted == WaveMood.FAMILIAR) pick(familiar(), count)
            // «Моя волна»: примерно треть знакомого
            if (wanted == WaveMood.ALL && seed == null) pick(familiar(), count / 3)

            if (out.size < count) {
                val suffixes = when (wanted) {
                    WaveMood.CHILL -> listOf("chill", "acoustic", "lofi")
                    WaveMood.DRIVE -> listOf("drive", "energy", "phonk")
                    WaveMood.DARK -> listOf("dark", "night", "мрачное")
                    else -> listOf("", "similar")
                }
                val fallback = when (wanted) {
                    WaveMood.CHILL -> listOf("lofi chill", "chill acoustic")
                    WaveMood.DRIVE -> listOf("drive phonk", "energy hits")
                    WaveMood.DARK -> listOf("dark ambient", "night drive")
                    else -> listOf("новинки музыки", "popular hits", "indie mix")
                }
                // «волна по треку»: сначала смежное, сам артист сида — только одним запросом
                val rawSeedArtist = seed?.let { StreamResolver.firstArtist(it.artist).trim() }.orEmpty()
                val seedQueries = if (seed == null) emptyList() else listOf(
                    "артисты похожие на $rawSeedArtist", "$rawSeedArtist similar artists", "${seed.title} mix", rawSeedArtist
                ).filter { rawSeedArtist.isNotEmpty() || it.endsWith(" mix") }
                val others = seeds.map { StreamResolver.firstArtist(it.artist).trim() }
                    .filter { it.isNotBlank() && artistOf(it) != seedArtist }
                    .distinctBy { artistOf(it) }.shuffled().take(6)
                val queries = seedQueries + others.map { "$it ${suffixes.random()}".trim() } + fallback.shuffled()
                val moodQueries = (others.map { a -> suffixes.map { "$a $it".trim() } }.flatten() + fallback).toHashSet()

                val pool = ArrayList<Candidate>()
                val enough = maxOf(count * 5, 30)
                for (chunk in queries.chunked(3)) {
                    val results = coroutineScope {
                        chunk.map { q ->
                            async {
                                q to runCatching { repo.search(q, limit = 15, record = false).tracks }.getOrDefault(emptyList())
                            }
                        }.awaitAll()
                    }
                    for ((q, found) in results) {
                        val moodMatch = wanted == WaveMood.ALL || q in moodQueries
                        found.map { it.toJarvisTrack() }.filter { usable(it) }
                            .forEach { pool.add(Candidate(it, moodMatch)) }
                    }
                    val unique = pool.distinctBy { keyOf(it.track) }
                    // нужен не только объём, но и разные артисты
                    if (unique.size >= enough && unique.distinctBy { artistOf(it.track.artist) }.size >= count + ARTIST_GAP) break
                }
                // оригинал важнее ремикса: при одном ключе остаётся он; ремикс с чужим «артистом» тоже уходит
                val originalTitles = pool.filter { !isRemix(it.track) }
                    .mapTo(HashSet()) { keyOf(it.track).substringAfter('|') }
                val preferred = pool.sortedBy { isRemix(it.track) }.distinctBy { keyOf(it.track) }
                    .filter { !isRemix(it.track) || keyOf(it.track).substringAfter('|') !in originalTitles }
                pick(preferred.toMutableList(), count)
            }
            out
        }
}
