package com.jarvis.app.ui.dotify

import android.content.Context
import android.os.SystemClock
import com.jarvis.app.music.MusicDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

data class YearTrackStat(val title: String, val artist: String, val count: Int, val coverUrl: String?)

data class YearRecap(
    val year: Int,
    val totalPlays: Int,
    val totalMinutes: Int,
    val nightPlays: Int,
    val artists: List<Pair<String, Int>>,
    val tracks: List<YearTrackStat>,
    val monthly: List<Int>,
    val hourly: List<Int>,
    val activeDays: Int,
    val bestStreak: Int,
    val tasteTitle: String,
    val isEstimated: Boolean,
    val album: String? = null,
    val albumPlays: Int = 0,
    val albumTrack: YearTrackStat? = null,
    /** null — сравнивать не с чем: за прошлые годы данных нет. */
    val newArtists: List<String>? = null,
    val peakDay: String? = null,
    val peakPlays: Int = 0,
    val source: String? = null,
    /** true — минуты посчитаны оценкой, показывать только со знаком «≈». */
    val minutesApprox: Boolean = false,
    val albumTracks: Int = 0,
    val artistTrack: String? = null
) {
    val hasEnough: Boolean get() = totalPlays >= 3 || artists.isNotEmpty()
}

/** Годовая статистика. Порядок блокировок всегда: этот lock -> lock TasteStatsTracker. */
object YearRecapStore {
    private const val PREFS = "year_recap"
    private const val FIRST_YEAR = 2026
    private const val DEDUPE_MS = 30_000L
    private val lock = Any()
    private var lastKey = ""
    private var lastAt = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var timeJob: Job? = null

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun load(c: Context, year: Int): JSONObject =
        runCatching { JSONObject(prefs(c).getString("y_$year", "{}") ?: "{}") }.getOrDefault(JSONObject())

    private fun save(c: Context, year: Int, o: JSONObject) {
        prefs(c).edit().putString("y_$year", o.toString()).apply()
    }

    private fun JSONObject.obj(k: String) = optJSONObject(k) ?: JSONObject().also { put(k, it) }
    private fun JSONObject.arr(k: String, n: Int) =
        optJSONArray(k) ?: JSONArray().also { a -> repeat(n) { a.put(0) }; put(k, a) }
    private fun JSONObject.add(k: String, d: Long) = put(k, optLong(k) + d)
    private fun JSONObject.atLeast(k: String, v: Long) = put(k, maxOf(optLong(k), v))

    /** Окно автопоказа: 17 декабря – 7 января. null — вне окна. */
    fun autoYear(today: LocalDate = LocalDate.now()): Int? = when {
        today.monthValue == 12 && today.dayOfMonth >= 17 -> today.year
        today.monthValue == 1 && today.dayOfMonth <= 7 -> today.year - 1
        else -> null
    }?.takeIf { it >= FIRST_YEAR }

    fun targetYear(): Int = autoYear() ?: LocalDate.now().year

    fun wasAutoShown(c: Context, year: Int) = prefs(c).getBoolean("year_recap_auto_shown_$year", false)
    fun markAutoShown(c: Context, year: Int) {
        prefs(c).edit().putBoolean("year_recap_auto_shown_$year", true).apply()
    }

    fun years(c: Context): List<Int> =
        prefs(c).all.keys.filter { it.startsWith("y_") }.mapNotNull { it.drop(2).toIntOrNull() }.sorted()

    /** Вызывается из TasteStatsTracker.recordListen ДО обновления его счётчиков. */
    fun record(c: Context, artist: String, title: String) {
        synchronized(lock) {
            ensureLegacy(c)
            val key = "${artist.lowercase()}|${title.lowercase()}"
            val at = SystemClock.elapsedRealtime()
            // защита от дубля «встроенный плеер + trackWatcher»
            if (key == lastKey && at - lastAt < DEDUPE_MS) return
            lastKey = key
            lastAt = at
            val now = LocalDateTime.now()
            val o = load(c, now.year)
            o.add("total", 1)
            if (now.hour < 5) o.add("night", 1) // как в TasteStatsTracker: 00:00–05:00
            o.obj("artists").add(artist, 1)
            if (title.isNotBlank()) {
                val t = o.obj("tracks").obj(key)
                t.put("title", title).put("artist", artist).add("count", 1)
                TrackArtworkCache.knownUrl(artist, title)?.let { t.put("cover", it) }
            }
            val m = o.arr("months", 12)
            m.put(now.monthValue - 1, m.optInt(now.monthValue - 1) + 1)
            val h = o.arr("hours", 24)
            h.put(now.hour, h.optInt(now.hour) + 1)
            val days = o.obj("days")
            val today = now.toLocalDate().toString()
            days.put(today, days.optInt(today) + 1)
            o.obj("sources").add(
                if (com.jarvis.app.player.JarvisAudioPlayer.isPlaying.value) "Плеер BIRFORT" else "Внешние плееры", 1
            )
            save(c, now.year, o)
        }
    }

    /** Реальное время звучания встроенного плеера, порциями по 15 секунд. */
    fun onPlaying(c: Context, playing: Boolean) {
        synchronized(lock) {
            if (playing == (timeJob != null)) return
            if (!playing) {
                timeJob?.cancel()
                timeJob = null
                return
            }
            val app = c.applicationContext
            timeJob = scope.launch {
                var from = SystemClock.elapsedRealtime()
                try {
                    while (isActive) {
                        delay(15_000L)
                        val now = SystemClock.elapsedRealtime()
                        addTime(app, now - from)
                        from = now
                    }
                } finally {
                    // остаток после паузы; сон процесса дольше порции не засчитываем
                    addTime(app, (SystemClock.elapsedRealtime() - from).coerceAtMost(15_000L))
                }
            }
        }
    }

    private fun addTime(c: Context, ms: Long): Unit = synchronized(lock) {
        val year = LocalDate.now().year
        val o = load(c, year)
        o.add("ms", ms.coerceAtLeast(0L))
        save(c, year, o)
    }

    private fun legacyAllowed(): Boolean {
        val d = LocalDate.now()
        return d.year == FIRST_YEAR || (d.year == FIRST_YEAR + 1 && d.monthValue == 1)
    }

    private fun ensureLegacy(c: Context) {
        val p = prefs(c)
        if (p.getBoolean("legacy_done", false)) return
        if (legacyAllowed()) {
            val total = TasteStatsTracker.getTotalTracks(c)
            if (total > 0) {
                val o = load(c, FIRST_YEAR)
                o.atLeast("total", total.toLong())
                o.atLeast("night", TasteStatsTracker.getNightTracks(c).toLong())
                val artists = o.obj("artists")
                TasteStatsTracker.getAllTimeArtists(c).forEach { (a, n) -> artists.atLeast(a, n.toLong()) }
                val month = TasteStatsTracker.getMonthTracks(c)
                val today = LocalDate.now()
                if (month > 0 && today.year == FIRST_YEAR) {
                    o.arr("months", 12).put(today.monthValue - 1, month)
                    o.put("title", TasteStatsTracker.getTasteTitle(c))
                }
                o.put("estimated", true)
                save(c, FIRST_YEAR, o)
            }
        }
        p.edit().putBoolean("legacy_done", true).apply()
    }

    /** Разовый добор из Room. Только maxOf, поэтому с уже посчитанным не складывается. */
    suspend fun backfill(c: Context) = withContext(Dispatchers.IO) {
        synchronized(lock) { ensureLegacy(c) }
        val p = prefs(c)
        if (p.getBoolean("year_2026_backfilled", false) || !legacyAllowed()) return@withContext
        val zone = ZoneId.systemDefault()
        fun startOf(y: Int) = LocalDate.of(y, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = runCatching {
            MusicDb.get(c).music().playedBetween(startOf(FIRST_YEAR), startOf(FIRST_YEAR + 1))
        }.getOrNull() ?: return@withContext // попробуем при следующем запуске
        synchronized(lock) {
            if (rows.isNotEmpty()) {
                val o = load(c, FIRST_YEAR)
                val tracks = o.obj("tracks")
                rows.groupBy { "${it.artist.lowercase()}|${it.title.lowercase()}" }.forEach { (key, same) ->
                    val best = same.maxBy { it.playCount }
                    val t = tracks.obj(key)
                    t.put("title", best.title).put("artist", best.artist)
                    t.atLeast("count", best.playCount.toLong())
                    same.firstNotNullOfOrNull { it.coverUrl }?.let { t.put("cover", it) }
                }
                val artists = o.obj("artists")
                rows.filter { it.artist.isNotBlank() }.groupBy { it.artist }.forEach { (a, list) ->
                    artists.atLeast(a, list.sumOf { it.playCount }.toLong())
                }
                o.atLeast("total", rows.sumOf { it.playCount }.toLong())
                // у Room есть только время последнего запуска: годится для дней, но не для графиков
                val days = o.obj("days")
                rows.forEach {
                    val day = java.time.Instant.ofEpochMilli(it.lastPlayedAt).atZone(zone).toLocalDate().toString()
                    if (!days.has(day)) days.put(day, 1)
                }
                o.put("estimated", true)
                save(c, FIRST_YEAR, o)
            }
            p.edit().putBoolean("year_2026_backfilled", true).apply()
        }
    }

    /** Подмешивает облачный снимок: счётчики по максимуму. */
    fun mergeCloud(c: Context, totalPlays: Int, totalMinutes: Int, tasteJson: String): Unit = synchronized(lock) {
        ensureLegacy(c)
        val taste = runCatching { JSONObject(tasteJson) }.getOrDefault(JSONObject())
        val yearly = taste.optJSONObject("yearly")
        yearly?.keys()?.forEach { k ->
            val year = k.toIntOrNull() ?: return@forEach
            val s = yearly.optJSONObject(k) ?: return@forEach
            val o = load(c, year)
            o.atLeast("total", s.optLong("total_plays"))
            o.atLeast("night", s.optLong("night_plays"))
            o.atLeast("ms", s.optLong("minutes") * 60_000L)
            mergeArtists(o, s.optJSONArray("top_artists"))
            if (s.optBoolean("estimated")) o.put("estimated", true)
            save(c, year, o)
        }
        // старые общие счётчики сервера относим только к 2026
        if (legacyAllowed() && LocalDate.now().year == FIRST_YEAR && (totalPlays > 0 || totalMinutes > 0)) {
            val o = load(c, FIRST_YEAR)
            if (totalPlays > o.optInt("total") || totalMinutes * 60_000L > o.optLong("ms")) o.put("estimated", true)
            o.atLeast("total", totalPlays.toLong())
            o.atLeast("ms", totalMinutes * 60_000L)
            if (o.obj("artists").length() == 0) {
                mergeArtists(o, taste.optJSONArray("top_artists"))
                o.atLeast("night", taste.optLong("night_tracks"))
            }
            save(c, FIRST_YEAR, o)
        }
    }

    private fun mergeArtists(o: JSONObject, list: JSONArray?) {
        val artists = o.obj("artists")
        for (i in 0 until (list?.length() ?: 0)) {
            val a = list?.optJSONObject(i) ?: continue
            val name = a.optString("artist")
            if (name.isNotBlank()) artists.atLeast(name, a.optLong("plays"))
        }
    }

    fun read(c: Context, year: Int): YearRecap = synchronized(lock) {
        ensureLegacy(c)
        val o = load(c, year)
        val a = o.obj("artists")
        val artists = a.keys().asSequence().map { it to a.optInt(it) }
            .filter { it.second > 0 }.sortedByDescending { it.second }.toList()
        val t = o.obj("tracks")
        val tracks = t.keys().asSequence().mapNotNull { t.optJSONObject(it) }.map {
            YearTrackStat(it.optString("title"), it.optString("artist"), it.optInt("count"),
                it.optString("cover").ifBlank { null })
        }.filter { it.count > 0 }.sortedByDescending { it.count }.take(5).toList()
        val months = o.arr("months", 12)
        val hours = o.arr("hours", 24)
        val days = o.obj("days").keys().asSequence()
            .mapNotNull { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() }.sorted().toList()
        var streak = 0
        var best = 0
        days.forEachIndexed { i, d ->
            streak = if (i > 0 && d - days[i - 1] == 1L) streak + 1 else 1
            best = maxOf(best, streak)
        }
        val total = o.optInt("total")
        val night = o.optInt("night").coerceAtMost(total)
        val title = o.optString("title").ifBlank {
            when {
                total < 5 -> "Вкус только формируется"
                night * 100 / total >= 60 -> "Ваш вкус после полуночи"
                night * 100 / total >= 35 -> "Ночной меланхолик"
                (artists.firstOrNull()?.second ?: 0) * 2 >= total -> "Верный фанат"
                artists.size >= 10 -> "Всеядный коллекционер"
                else -> "Дневной странник"
            }
        }
        YearRecap(
            year, total, (o.optLong("ms") / 60_000L).toInt(), night, artists.take(5), tracks,
            List(12) { months.optInt(it) }, List(24) { hours.optInt(it) },
            days.size, best, title, o.optBoolean("estimated")
        )
    }

    /** Итоги вместе с альбомом, открытиями и рекордами. Всё чтение и расчёты вне главного потока. */
    suspend fun readFull(c: Context, year: Int): YearRecap = withContext(Dispatchers.IO) {
        val base = read(c, year)
        val o = synchronized(lock) { JSONObject(load(c, year).toString()) }

        // альбом: прослушивания этого года + название альбома из библиотеки
        val zone = ZoneId.systemDefault()
        fun startOf(y: Int) = LocalDate.of(y, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = runCatching { MusicDb.get(c).music().playedBetween(startOf(year), startOf(year + 1)) }
            .getOrDefault(emptyList())
        val yearTracks = o.optJSONObject("tracks")
        val albums = rows.filter { !it.album.isNullOrBlank() }
            .distinctBy { "${it.artist.lowercase()}|${it.title.lowercase()}" }
            .mapNotNull { row ->
                val n = yearTracks?.optJSONObject("${row.artist.lowercase()}|${row.title.lowercase()}")?.optInt("count") ?: 0
                if (n > 0) Triple(row.album.orEmpty(), n, YearTrackStat(row.title, row.artist, n, row.coverUrl)) else null
            }
            .groupBy { it.first.lowercase() + "|" + it.third.artist.lowercase() }
        val best = albums.values.maxByOrNull { list -> list.sumOf { it.second } }

        val earlier = years(c).filter { it < year }.flatMap { y ->
            load(c, y).optJSONObject("artists")?.keys()?.asSequence()?.toList().orEmpty()
        }.map { it.lowercase() }.toSet()
        val artists = o.optJSONObject("artists")
        val fresh = if (earlier.isEmpty() || artists == null) null else artists.keys().asSequence()
            .filter { it.isNotBlank() && it.lowercase() !in earlier }
            .sortedByDescending { artists.optInt(it) }.toList()

        fun top(key: String): Pair<String, Int>? {
            val j = o.optJSONObject(key) ?: return null
            return j.keys().asSequence().map { it to j.optInt(it) }.maxByOrNull { it.second }
        }
        val peak = top("days")?.takeIf { it.second > 1 }

        // меньше 1,5 мин на прослушивание: измеренное время неполное (старые счётчики без длительности)
        val approx = base.totalPlays > 0 && base.totalMinutes < base.totalPlays * 3 / 2
        val avgMs = rows.map { it.durationMs }.filter { it > 0L }.average()
            .let { if (it.isNaN()) 180_000.0 else it.coerceIn(135_000.0, 210_000.0) }
        val topArtist = base.artists.firstOrNull()?.first
        val artistTrack = yearTracks?.let { j ->
            j.keys().asSequence().mapNotNull { j.optJSONObject(it) }
                .filter { it.optString("artist").equals(topArtist, ignoreCase = true) }
                .maxByOrNull { it.optInt("count") }?.optString("title")
        }

        base.copy(
            totalMinutes = if (approx) (base.totalPlays * avgMs / 60_000.0).toInt() else base.totalMinutes,
            minutesApprox = approx,
            albumTracks = best?.size ?: 0,
            artistTrack = artistTrack,
            album = best?.first()?.first,
            albumPlays = best?.sumOf { it.second } ?: 0,
            albumTrack = best?.maxByOrNull { it.second }?.third,
            newArtists = fresh,
            peakDay = peak?.first,
            peakPlays = (peak?.second ?: 0).coerceAtMost(base.totalPlays),
            source = top("sources")?.first
        )
    }
}
