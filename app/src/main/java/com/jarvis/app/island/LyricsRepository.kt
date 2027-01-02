package com.jarvis.app.island

import com.jarvis.app.lyrics.toSyncedLines
import com.jarvis.app.lyrics.buildLyricDisplayItems
import com.jarvis.app.lyrics.LyricDisplayItem
import android.content.Context
import android.util.LruCache
import com.jarvis.app.JarvisApp
import com.jarvis.app.cloud.Tier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** [endMs] = 0 — конец слова неизвестен. */
class LyricWord(val startMs: Long, val charStart: Int, val charEnd: Int, val endMs: Long = 0L)

class LyricLine(val timeMs: Long, val text: String, val words: List<LyricWord>?)

/**
 * [virtual] — текст без таймкодов (тайминги грубо растянуты по длине строк).
 * [autoSynced] — тайминги получены умной автосинхронизацией (CORE+).
 * [rawPlain] — исходный обычный текст (с пустыми строками между куплетами) для пересчёта автосинхронизации.
 */
class Lyrics(
    val lines: List<LyricLine>,
    val virtual: Boolean = false,
    val autoSynced: Boolean = false,
    val rawPlain: String? = null
) {
    private var displayDuration = -1L
    private var display: List<LyricDisplayItem> = emptyList()
    private var fillEnds = LongArray(0)

    /** Те же строки и проигрыши, что строит основной плеер; пересчёт только при смене длительности. */
    private fun prepare(durationMs: Long) {
        if (durationMs == displayDuration) return
        displayDuration = durationMs
        display = buildLyricDisplayItems(toSyncedLines(durationMs), durationMs)
        fillEnds = LongArray(lines.size)
        display.forEach { if (it is LyricDisplayItem.Line && it.sourceIndex in fillEnds.indices) fillEnds[it.sourceIndex] = it.line.endTimeMs }
    }

    /** Проигрыш / вступление / аутро в позиции [posMs]; null — сейчас вокал или текст без таймкодов. */
    fun gapAt(posMs: Long, durationMs: Long): LyricDisplayItem.Gap? {
        if (virtual) return null
        prepare(durationMs)
        val i = com.jarvis.app.lyrics.LyricsTiming.indexAtOrBefore(display.size, posMs.toDouble()) { display[it].startMs }
        return display.getOrNull(i) as? LyricDisplayItem.Gap
    }

    /** Конец заливки строки по общим правилам; 0 — неизвестен. */
    fun fillEndMs(index: Int, durationMs: Long): Long {
        if (virtual) return 0L
        prepare(durationMs)
        return fillEnds.getOrElse(index) { 0L }
    }

    /** Индекс активной строки для позиции [posMs]; -1 — песня ещё не началась. */
    fun activeIndex(posMs: Long): Int {
        if (lines.isEmpty()) return -1
        return com.jarvis.app.lyrics.LyricsTiming.indexAtOrBefore(lines.size, posMs.toDouble()) { lines[it].timeMs }
    }

    /**
     * Сколько символов строки уже «спето» (дробное число от 0 до длины строки).
     * Пословные таймкоды используются, если они есть; иначе заливка равномерно
     * растягивается до следующей строки, но не дольше 6 секунд.
     */
    fun litChars(index: Int, posMs: Long, fillEndMs: Long = 0L): Float {
        if (index < 0 || index >= lines.size) return 0f
        val line = lines[index]
        val total = line.text.length
        if (total == 0) return 0f
        val nextStart = if (index + 1 < lines.size) lines[index + 1].timeMs else line.timeMs + MAX_FILL_MS
        val words = line.words
        if (words != null && words.isNotEmpty()) {
            var lit = 0f
            for (i in words.indices) {
                val w = words[i]
                if (posMs < w.startMs) break
                val end = if (i + 1 < words.size) words[i + 1].startMs
                else minOf(nextStart, if (w.endMs > w.startMs) w.endMs else w.startMs + LAST_WORD_MS)
                val span = (end - w.startMs).coerceAtLeast(1L)
                val f = ((posMs - w.startMs).toFloat() / span).coerceIn(0f, 1f)
                lit = w.charStart + (w.charEnd - w.charStart) * f
            }
            return lit.coerceIn(0f, total.toFloat())
        }
        val span = if (fillEndMs > line.timeMs) fillEndMs - line.timeMs
        else minOf((nextStart - line.timeMs).coerceAtLeast(1L), MAX_FILL_MS)
        val f = ((posMs - line.timeMs).toFloat() / span).coerceIn(0f, 1f)
        return total * f
    }

    companion object {
        const val MAX_FILL_MS = 6000L
        const val LAST_WORD_MS = 1200L
    }
}

class LyricsResult(val lyrics: Lyrics, val artist: String, val title: String, val parsed: Boolean)

object LyricsRepository {
    private val NONE = LyricsResult(Lyrics(emptyList()), "", "", false)
    private val cache = LruCache<String, LyricsResult>(60)

    private val lineTag = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val wordTag = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")

    private fun key(artist: String, title: String) = (artist.trim() + "|" + title.trim()).lowercase()

    fun cached(artist: String, title: String): LyricsResult? = cache.get(key(artist, title))?.takeIf { it !== NONE }

    /** Сбрасывает запись кэша (в том числе «не найдено»), чтобы следующий resolve() искал текст заново. */
    fun invalidate(artist: String, title: String) {
        cache.remove(key(artist, title))
    }

    /** Совместимый вызов: только текст. */
    suspend fun fetch(artist: String, title: String, durationMs: Long = 0L): Lyrics? =
        resolve(artist, title, durationMs)?.lyrics

    /** Каскадный поиск текста; вместе с текстом возвращает распознанного автора и чистое название. */
    suspend fun resolve(artist: String, title: String, durationMs: Long): LyricsResult? {
        val k = key(artist, title)
        cache.get(k)?.let { return if (it === NONE) null else it }
        val found = withContext(Dispatchers.IO) { cascade(artist, title, durationMs) }
        cache.put(k, found ?: NONE)
        return found
    }

    // ------------------------------------------------------------ очистка названий

    private val tagWords = "slowed|reverb|sped\\s*up|speed\\s*up|nightcore|bass\\s*boost\\w*|snippet|сниппет|слив|demo|full|prod\\.?|remaster\\w*|official|lyrics?|audio|video|клип|visualizer"
    private val bracketTag = Regex("[(\\[【][^)\\]】]*(?:$tagWords)[^)\\]】]*[)\\]】]", RegexOption.IGNORE_CASE)
    private val anyBracket = Regex("[\\[【][^\\]】]*[\\]】]")
    private val emoji = Regex("[\\p{So}\\p{Cs}\\u2600-\\u27BF\\uFE0F]")
    private val topic = Regex("""\s*[-–—]\s*Topic\s*$|\s*VEVO\s*$""", RegexOption.IGNORE_CASE)
    private val ftTail = Regex("""\s+(?:feat\.?|ft\.?)\s+.*$""", RegexOption.IGNORE_CASE)

    fun cleanTitle(raw: String): String {
        var t = raw
        t = bracketTag.replace(t, " ")
        t = anyBracket.replace(t, " ")
        t = emoji.replace(t, " ")
        t = Regex("""\(\s*(?:prod|ft|feat)\.?[^)]*\)""", RegexOption.IGNORE_CASE).replace(t, " ")
        t = ftTail.replace(t, "")
        t = topic.replace(t.trim(), "")
        return t.replace(Regex("""\s+"""), " ").trim().trim('-', '–', '—', '/', '|', '~', '•').trim()
    }

    fun cleanArtist(raw: String): String {
        var a = emoji.replace(raw, " ")
        a = topic.replace(a.trim(), "")
        a = a.split(',', '&', ';').first()
        return ftTail.replace(a, "").replace(Regex("""\s+"""), " ").trim()
    }

    private val splitter = Regex("""\s+(?:-|–|—|//|/|\||~|•)\s+|:\s+""")

    /** Кандидаты для поиска: как есть, разбор «Автор — Название» (и обратный), только название. */
    fun buildSearchCandidates(rawArtist: String, rawTitle: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val artist = cleanArtist(rawArtist)
        val title = cleanTitle(rawTitle)
        if (title.isNotBlank()) out += artist to title
        val m = splitter.find(cleanTitle(rawTitle).ifBlank { rawTitle })
        if (m != null) {
            val src = cleanTitle(rawTitle).ifBlank { rawTitle }
            val left = cleanTitle(src.substring(0, m.range.first))
            val right = cleanTitle(src.substring(m.range.last + 1))
            if (left.isNotBlank() && right.isNotBlank()) {
                out += left to right
                out += right to left
            }
        }
        if (title.isNotBlank()) out += "" to title
        return out.distinctBy { (it.first.lowercase() + "|" + it.second.lowercase()) }
    }

    // ------------------------------------------------------------ каскад

    private fun cascade(rawArtist: String, rawTitle: String, durMs: Long): LyricsResult? {
        val cands = buildSearchCandidates(rawArtist, rawTitle)
        val rawA = cleanArtist(rawArtist)
        for ((idx, c) in cands.withIndex()) {
            val (a, t) = c
            if (t.isBlank()) continue
            // «разобранным» считаем кандидат из заголовка (индексы 1 и 2 при наличии разделителя)
            val fromTitle = idx > 0 && a.isNotBlank() && !a.equals(rawA, true)
            var plain: String? = null
            try {
                val lr = lrclib(a, t, durMs)
                if (lr != null) {
                    lr.first?.let { return LyricsResult(it, a, t, fromTitle) }
                    plain = lr.second
                }
            } catch (_: Exception) {
            }
            try {
                netease(a, t, durMs)?.let { return LyricsResult(it, a, t, fromTitle) }
            } catch (_: Exception) {
            }
            if (plain == null) {
                try {
                    plain = genius("$a $t".trim())
                } catch (_: Exception) {
                }
            }
            if (plain == null && a.isNotBlank()) {
                try {
                    plain = ovh(a, t)
                } catch (_: Exception) {
                }
            }
            if (plain != null) {
                virtual(plain, durMs)?.let { return LyricsResult(it, a, t, fromTitle) }
            }
        }
        return null
    }

    private fun norm(s: String) = s.lowercase().replace('ё', 'е').replace(Regex("""[^\p{L}\p{N} ]"""), " ").replace(Regex("""\s+"""), " ").trim()

    private fun sim(a: String, b: String): Int {
        val x = norm(a)
        val y = norm(b)
        if (x.isEmpty() || y.isEmpty()) return 0
        if (x == y) return 6
        if (x.contains(y) || y.contains(x)) return 4
        val wa = x.split(' ').toSet()
        val wb = y.split(' ').toSet()
        val common = wa.intersect(wb).size
        return if (common == 0) 0 else 1 + (3 * common / maxOf(wa.size, wb.size))
    }

    /** Шаг 1. LRCLIB /api/search со скорингом по названию, артисту и длительности (по умолчанию ±12 с). */
    private fun lrclib(artist: String, title: String, durMs: Long, tolMs: Long = 12_000L): Pair<Lyrics?, String?>? {
        val raw = httpGet("https://lrclib.net/api/search?q=" + enc("$artist $title".trim())) ?: return null
        val arr = JSONArray(raw)
        var best: JSONObject? = null
        var bestScore = 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            var sc = sim(title, o.optString("trackName")) * 3
            if (artist.isNotBlank()) sc += sim(artist, o.optString("artistName")) * 2
            val d = o.optDouble("duration", 0.0)
            if (durMs > 0 && d > 0) {
                val diff = Math.abs(d * 1000.0 - durMs) / 1000.0
                if (diff > tolMs / 1000.0) continue
                sc += (6 - (diff / 2).toInt()).coerceAtLeast(0)
            }
            if (o.optString("syncedLyrics").isNotBlank()) sc += 5
            if (sc > bestScore) {
                bestScore = sc
                best = o
            }
        }
        val b = best ?: return null
        if (bestScore < 8) return null
        val synced = b.optString("syncedLyrics")
        if (synced.isNotBlank()) parse(synced)?.let { return it to null }
        val plain = b.optString("plainLyrics")
        return if (plain.isNotBlank()) null to plain else null
    }

    /** Шаг 2. NetEase Cloud Music: синхронизированные LRC. */
    private fun netease(artist: String, title: String, durMs: Long, tolMs: Long = 15_000L): Lyrics? {
        val raw = httpGet("https://music.163.com/api/search/get?s=" + enc("$artist $title".trim()) + "&type=1&limit=5", netease = true) ?: return null
        val songs = JSONObject(raw).optJSONObject("result")?.optJSONArray("songs") ?: return null
        var bestId = 0L
        var bestScore = 0
        for (i in 0 until songs.length()) {
            val o = songs.getJSONObject(i)
            var sc = sim(title, o.optString("name")) * 3
            val artists = o.optJSONArray("artists")
            if (artist.isNotBlank() && artists != null && artists.length() > 0) sc += sim(artist, artists.getJSONObject(0).optString("name")) * 2
            val d = o.optLong("duration", 0L)
            if (durMs > 0 && d > 0) {
                if (Math.abs(d - durMs) > tolMs) continue
                sc += 3
            }
            if (sc > bestScore) {
                bestScore = sc
                bestId = o.optLong("id")
            }
        }
        if (bestId == 0L || bestScore < 8) return null
        val lyr = httpGet("https://music.163.com/api/song/lyric?id=$bestId&lv=1&tv=-1", netease = true) ?: return null
        val lrc = JSONObject(lyr).optJSONObject("lrc")?.optString("lyric").orEmpty()
        return if (lrc.isBlank()) null else parse(lrc)
    }

    /** Шаг 3. Genius: обычный текст из блоков data-lyrics-container. */
    private fun genius(q: String): String? {
        val raw = httpGet("https://genius.com/api/search/multi?q=" + enc(q)) ?: return null
        val sections = JSONObject(raw).optJSONObject("response")?.optJSONArray("sections") ?: return null
        var url = ""
        for (i in 0 until sections.length()) {
            val sec = sections.getJSONObject(i)
            if (sec.optString("type") != "song") continue
            val hits = sec.optJSONArray("hits") ?: continue
            if (hits.length() > 0) {
                url = hits.getJSONObject(0).optJSONObject("result")?.optString("url").orEmpty()
                break
            }
        }
        if (url.isBlank()) return null
        val html = httpGet(url, html = true) ?: return null
        val sb = StringBuilder()
        var from = 0
        val marker = "data-lyrics-container=\"true\""
        while (true) {
            val at = html.indexOf(marker, from)
            if (at < 0) break
            val open = html.indexOf('>', at)
            if (open < 0) break
            var depth = 1
            var pos = open + 1
            while (pos < html.length && depth > 0) {
                val nextOpen = html.indexOf("<div", pos)
                val nextClose = html.indexOf("</div>", pos)
                if (nextClose < 0) break
                if (nextOpen in 0 until nextClose) {
                    depth++
                    pos = nextOpen + 4
                } else {
                    depth--
                    pos = nextClose + 6
                }
            }
            val inner = html.substring(open + 1, (pos - 6).coerceAtLeast(open + 1))
            sb.append(inner.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")).append('\n')
            from = pos
        }
        if (sb.isBlank()) return null
        // сначала сохраняем переносы строк, потом декодируем сущности, и только затем режем оставшиеся теги
        var text = sb.toString()
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div)>"), "\n")
            .replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'")
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
        text = text.replace(Regex("<[^>]+>"), "")
        val cleaned = cleanPlain(text).joinToString("\n")
        return cleaned.ifBlank { null }
    }

    /** Шаг 4. Lyrics.ovh. */
    private fun ovh(artist: String, title: String): String? {
        val raw = httpGet("https://api.lyrics.ovh/v1/" + enc(artist).replace("+", "%20") + "/" + enc(title).replace("+", "%20")) ?: return null
        val t = JSONObject(raw).optString("lyrics").trim()
        return t.ifBlank { null }
    }

    private val capitalSplit = Regex("([а-яёa-z0-9!?.,])\\s+([А-ЯЁA-Z])")
    private val sectionTag = Regex("""\[[^\]]*]""")

    /** Чистый текст: без заголовка Genius и секционных тегов, длинные строки (больше 65 символов) разбиты. */
    fun cleanPlain(raw: String): List<String> {
        var lines = raw.lines().map { it.trim() }
        val first = lines.firstOrNull { it.isNotEmpty() }
        if (first != null && (first.endsWith("Lyrics") || first.contains("Текст песни"))) {
            lines = lines.drop(lines.indexOf(first) + 1)
        }
        val out = ArrayList<String>()
        for (l in lines) {
            val c = sectionTag.replace(l, "").trim()
            if (c.isEmpty()) continue
            if (c.length > 65) {
                for (part in c.replace(capitalSplit, "$1\n$2").split('\n')) {
                    val p = part.trim()
                    if (p.isNotEmpty()) out += p
                }
            } else {
                out += c
            }
        }
        return out
    }

    /** Авто-караоке для текста без таймкодов: 8% на вступление, 6% на концовку, остальное по длине строк. */
    fun virtual(plain: String, durMs: Long): Lyrics? {
        if (durMs <= 15_000L) return null
        val lines = cleanPlain(plain)
        if (lines.isEmpty()) return null
        val total = lines.sumOf { it.length.coerceAtLeast(1) }.toDouble()
        val start = durMs * 0.08
        val usable = durMs * (1.0 - 0.14)
        var cum = 0.0
        val out = ArrayList<LyricLine>()
        for (l in lines) {
            out += LyricLine((start + usable * cum / total).toLong(), l, null)
            cum += l.length.coerceAtLeast(1)
        }
        return Lyrics(out, true, rawPlain = plain)
    }

    /** Tap-to-Sync: строка [from] становится текущей в момент [startMs], остальные распределяются до [endMs]. */
    fun redistribute(ly: Lyrics, from: Int, startMs: Long, endMs: Long): Lyrics {
        val lines = ly.lines
        if (from !in lines.indices) return ly
        val total = (from until lines.size).sumOf { lines[it].text.length.coerceAtLeast(1) }.toDouble()
        val span = (endMs - startMs).coerceAtLeast(1000L)
        var cum = 0.0
        val out = ArrayList<LyricLine>(lines.size)
        for (i in lines.indices) {
            if (i < from) {
                out += lines[i]
            } else {
                out += LyricLine(startMs + (span * cum / total).toLong(), lines[i].text, null)
                cum += lines[i].text.length.coerceAtLeast(1)
            }
        }
        return Lyrics(out, ly.virtual, ly.autoSynced, ly.rawPlain)
    }

    // ============================================================ умная автосинхронизация (CORE+)

    private const val SYNC_PREFS = "dotify_synced_cache"
    private const val SYNC_MAX_ENTRIES = 200
    private const val EXT_TOL_MS = 25_000L
    private const val SMART_DEADLINE_MS = 30_000L

    private val vowelRun = Regex("[aeiouyаеёиоуыэюяіїє]+", RegexOption.IGNORE_CASE)
    private val aiStamp = Regex("""^\s*(\d{1,3})\s*[|:]\s*\[?(\d{1,3}):(\d{2})(?:[.,](\d{1,3}))?]?""")

    /**
     * Текст песни с учётом тарифа: для CORE/APEX обычный текст без таймкодов автоматически превращается
     * в синхронизированный ([smartAutoSync]); результат хранится в постоянном кэше "dotify_synced_cache".
     * [force] — пересчитать заново (кнопка «Синхронизировать текст»).
     */
    suspend fun resolveSmart(
        ctx: Context,
        artist: String,
        title: String,
        durationMs: Long,
        tier: Tier,
        force: Boolean = false
    ): LyricsResult? {
        val app = ctx.applicationContext
        val core = tier.atLeast(Tier.CORE)
        if (force) {
            invalidate(artist, title)
            clearSynced(app, artist, title)
        } else if (core) {
            loadSynced(app, artist, title)?.let { return it }
        }
        val res = resolve(artist, title, durationMs) ?: return null
        if (!core || !res.lyrics.virtual) return res
        val plain = res.lyrics.rawPlain ?: res.lyrics.lines.joinToString("\n") { it.text }
        val synced = smartAutoSync(app, tier, res.artist, res.title, plain, durationMs) ?: return res
        val out = LyricsResult(synced, res.artist, res.title, res.parsed)
        cache.put(key(artist, title), out)
        saveSynced(app, artist, title, out)
        return out
    }

    /**
     * Умная автосинхронизация обычного текста (только CORE+):
     * 1) расширенный поиск готового LRC (LRCLIB/NetEase, допуск ±25 с, очищенные варианты названия);
     * 2) структурная разметка (вступление 8–12%, паузы 1.8–3.2 с между блоками, темп слогов) и, если есть
     *    свой ключ (квота приложения не тратится), уточнение таймкодов `[mm:ss.xx]` через ИИ. Результат — Lyrics(autoSynced = true).
     */
    suspend fun smartAutoSync(
        ctx: Context,
        tier: Tier,
        artist: String,
        title: String,
        rawPlain: String,
        durationMs: Long
    ): Lyrics? = withContext(Dispatchers.IO) {
        if (!tier.atLeast(Tier.CORE) || durationMs <= 15_000L) return@withContext null
        val blocks = cleanPlainBlocks(rawPlain)
        if (blocks.isEmpty()) return@withContext null
        val deadline = System.currentTimeMillis() + SMART_DEADLINE_MS
        extendedLrc(artist, title, durationMs, blocks.size, deadline)?.let {
            return@withContext Lyrics(it.lines, virtual = false, autoSynced = true)
        }
        val structural = structuralSync(blocks, durationMs)
        val lines = aiSync(ctx, tier, artist, title, blocks, structural, durationMs) ?: structural
        Lyrics(lines, virtual = false, autoSynced = true)
    }

    /** Варианты названия без feat., скобок, slowed/reverb и т.п. */
    private fun extendedVariants(rawArtist: String, rawTitle: String): List<Pair<String, String>> {
        val out = ArrayList(buildSearchCandidates(rawArtist, rawTitle))
        val a = cleanArtist(rawArtist)
        val base = cleanTitle(rawTitle)
        val noBrackets = base.replace(Regex("""\([^)]*\)|\[[^\]]*]"""), " ").replace(Regex("""\s+"""), " ").trim()
        val head = base.split(Regex("""\s+[-–—]\s+""")).first().trim()
        for (t in listOf(noBrackets, head)) {
            if (t.isNotBlank()) {
                out += a to t
                out += "" to t
            }
        }
        return out.filter { it.second.isNotBlank() }
            .distinctBy { it.first.lowercase() + "|" + it.second.lowercase() }
            .take(8)
    }

    private fun extendedLrc(artist: String, title: String, durMs: Long, plainLines: Int, deadline: Long): Lyrics? {
        fun ok(l: Lyrics?) = l != null && l.lines.isNotEmpty() && (plainLines <= 0 || l.lines.size >= plainLines * 0.5)
        for ((a, t) in extendedVariants(artist, title)) {
            if (System.currentTimeMillis() > deadline) break
            try {
                lrclib(a, t, durMs, EXT_TOL_MS)?.first?.takeIf { ok(it) }?.let { return it }
            } catch (_: Exception) {
            }
            if (System.currentTimeMillis() > deadline) break
            try {
                netease(a, t, durMs, EXT_TOL_MS)?.takeIf { ok(it) }?.let { return it }
            } catch (_: Exception) {
            }
        }
        return null
    }

    /** Как [cleanPlain], но помнит, что перед строкой была пустая строка / секционный тег (граница блока). */
    fun cleanPlainBlocks(raw: String): List<Pair<String, Boolean>> {
        var lines = raw.lines().map { it.trim() }
        val first = lines.firstOrNull { it.isNotEmpty() }
        if (first != null && (first.endsWith("Lyrics") || first.contains("Текст песни"))) {
            lines = lines.drop(lines.indexOf(first) + 1)
        }
        val out = ArrayList<Pair<String, Boolean>>()
        var brk = false
        for (l in lines) {
            val c = sectionTag.replace(l, "").trim()
            if (c.isEmpty()) {
                brk = true
                continue
            }
            val parts = if (c.length > 65) c.replace(capitalSplit, "$1\n$2").split('\n').map { it.trim() }.filter { it.isNotEmpty() } else listOf(c)
            for ((i, p) in parts.withIndex()) {
                out += p to (brk && i == 0 && out.isNotEmpty())
            }
            brk = false
        }
        return out
    }

    private fun syllables(s: String) = vowelRun.findAll(s).count().coerceAtLeast(1)

    /** Структурная разметка: вступление 8–12%, паузы 1.8–3.2 с между блоками, темп по слогам, концовка 6%. */
    fun structuralSync(blocks: List<Pair<String, Boolean>>, durMs: Long): List<LyricLine> {
        val n = blocks.size
        val introFrac = 0.08 + 0.04 * ((durMs - 150_000.0) / 150_000.0).coerceIn(0.0, 1.0)
        val start = durMs * introFrac
        val end = durMs * 0.94
        val pauses = DoubleArray(n)
        var cur = 0
        for (i in 0 until n) {
            if (blocks[i].second && i > 0) {
                pauses[i] = 1800.0 + 1400.0 * (cur / 8.0).coerceAtMost(1.0)
                cur = 0
            }
            cur++
        }
        val avail = (end - start).coerceAtLeast(1000.0)
        val pauseSum = pauses.sum()
        if (pauseSum > avail * 0.35) {
            val k = avail * 0.35 / pauseSum
            for (i in 0 until n) pauses[i] *= k
        }
        val space = avail - pauses.sum()
        val weights = DoubleArray(n) { syllables(blocks[it].first) + 0.8 }
        val total = weights.sum()
        var t = start
        val out = ArrayList<LyricLine>(n)
        for (i in 0 until n) {
            t += pauses[i]
            out += LyricLine(t.toLong(), blocks[i].first, null)
            t += space * weights[i] / total
        }
        return out
    }

    private fun fmt(ms: Long): String {
        val m = ms / 60_000
        val s = (ms % 60_000) / 1000.0
        return String.format(java.util.Locale.US, "%02d:%05.2f", m, s)
    }

    /** Просит ИИ расставить таймкоды; ответ проверяется, при любом сомнении возвращает null (останется структурная). */
    private fun aiSync(
        ctx: Context,
        tier: Tier,
        artist: String,
        title: String,
        blocks: List<Pair<String, Boolean>>,
        structural: List<LyricLine>,
        durMs: Long
    ): List<LyricLine>? {
        try {
            val app = ctx.applicationContext as? JarvisApp ?: return null
            if (!IslandAi.hasKey(app)) return null
            val sb = StringBuilder()
            sb.append("Трек: ").append(artist).append(" — ").append(title).append('\n')
            sb.append("Длительность: ").append(fmt(durMs)).append("\nСтроки (N|примерное время|текст):\n")
            for ((i, b) in blocks.withIndex()) {
                if (b.second) sb.append("---\n")
                sb.append(i + 1).append('|').append(fmt(structural[i].timeMs).substringBefore('.')).append('|').append(b.first).append('\n')
            }
            if (sb.length > 7800) return null
            // сюда доходим только со своим ключом (проверка выше): лимит приложения не тратим, лишь считаем
            DailyQuota.tryConsume(ctx.applicationContext, "lyrics_ai", Int.MAX_VALUE)
            val system = "Ты движок разметки таймкодов для караоке. Тебе дают трек, его длительность и пронумерованные " +
                "строки текста с примерным временем; «---» — граница куплета/припева. Верни ТОЛЬКО строки вида N|mm:ss.xx " +
                "для КАЖДОЙ строки по возрастанию времени, без текста песни, пояснений и markdown. Учитывай вступление, " +
                "проигрыши между блоками (2–3 с), повторы припевов и темп вокала. Последняя строка начинается до конца трека."
            val answer = IslandAi.ask(app, system, sb.toString(), maxTokens = (blocks.size * 14).coerceIn(600, 4000))
            val times = LongArray(blocks.size) { -1L }
            for (l in answer.lines()) {
                val m = aiStamp.find(l) ?: continue
                val idx = m.groupValues[1].toInt() - 1
                if (idx in times.indices) times[idx] = ms(m.groupValues[2], m.groupValues[3], m.groupValues[4].ifEmpty { null })
            }
            if (times.any { it < 0 }) return null
            for (i in 1 until times.size) if (times[i] < times[i - 1] + 300L) return null
            if (times.last() > durMs - 500L || times.first() < 0L) return null
            if (times.last() - times.first() < durMs * 0.4) return null
            val dev = times.indices.sumOf { Math.abs(times[it] - structural[it].timeMs) } / times.size
            if (dev > durMs * 0.2) return null
            return blocks.indices.map { LyricLine(times[it], blocks[it].first, null) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
    }

    // ---- постоянный кэш автосинхронизации: SharedPreferences("dotify_synced_cache")

    fun loadSynced(ctx: Context, artist: String, title: String): LyricsResult? {
        return try {
            val p = ctx.applicationContext.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE)
            val raw = p.getString(key(artist, title), null) ?: return null
            val o = JSONObject(raw)
            val arr = o.getJSONArray("l")
            val lines = ArrayList<LyricLine>(arr.length())
            for (i in 0 until arr.length()) {
                val e = arr.getJSONArray(i)
                val w = e.optJSONArray(2)?.let { wa ->
                    (0 until wa.length()).map { j ->
                        val x = wa.getJSONArray(j)
                        LyricWord(x.getLong(0), x.getInt(1), x.getInt(2), x.optLong(3, 0L))
                    }
                }
                lines += LyricLine(e.getLong(0), e.getString(1), w)
            }
            if (lines.isEmpty()) return null
            val res = LyricsResult(Lyrics(lines, virtual = false, autoSynced = true), o.optString("a"), o.optString("t"), o.optBoolean("p"))
            cache.put(key(artist, title), res)
            res
        } catch (_: Exception) {
            null
        }
    }

    private fun saveSynced(ctx: Context, artist: String, title: String, r: LyricsResult) {
        try {
            val arr = JSONArray()
            for (l in r.lyrics.lines) {
                val e = JSONArray().put(l.timeMs).put(l.text)
                l.words?.let { ws ->
                    val wa = JSONArray()
                    for (w in ws) wa.put(JSONArray().put(w.startMs).put(w.charStart).put(w.charEnd).put(w.endMs))
                    e.put(wa)
                }
                arr.put(e)
            }
            val o = JSONObject().put("a", r.artist).put("t", r.title).put("p", r.parsed).put("l", arr)
            val p = ctx.applicationContext.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE)
            val ed = p.edit()
            val k = key(artist, title)
            // ограничиваем размер: при переполнении выбрасываем самые старые записи
            val stamps = p.all.keys.filter { it.startsWith("ts:") }
            if (p.all.size / 2 >= SYNC_MAX_ENTRIES) {
                stamps.sortedBy { p.getLong(it, 0L) }.take(30).forEach {
                    ed.remove(it).remove(it.removePrefix("ts:"))
                }
            }
            ed.putString(k, o.toString()).putLong("ts:$k", System.currentTimeMillis()).apply()
        } catch (_: Exception) {
        }
    }

    private fun clearSynced(ctx: Context, artist: String, title: String) {
        val k = key(artist, title)
        ctx.applicationContext.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE).edit().remove(k).remove("ts:$k").apply()
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun httpGet(url: String, netease: Boolean = false, html: Boolean = false): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 6000
            c.readTimeout = 9000
            c.setRequestProperty("User-Agent", if (html || netease) "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36" else "birfort/4.7 (com.jarvis.app)")
            if (netease) c.setRequestProperty("Referer", "https://music.163.com/")
            if (c.responseCode !in 200..299) null else c.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            c.disconnect()
        }
    }

    private fun ms(m: String, s: String, frac: String?): Long {
        val fracMs = when {
            frac.isNullOrEmpty() -> 0L
            frac.length == 1 -> frac.toLong() * 100
            frac.length == 2 -> frac.toLong() * 10
            else -> frac.take(3).toLong()
        }
        return m.toLong() * 60_000L + s.toLong() * 1000L + fracMs
    }

    /** Разбор LRC: строки `[mm:ss.xx]` и пословные `<mm:ss.xx>` (Enhanced LRC). */
    fun parse(raw: String): Lyrics? {
        // Обычный LRC — единый парсер parseSyncedLyrics(); пословные <mm:ss> (Enhanced LRC) разбираем ниже,
        // чтобы не потерять караоке-заливку по словам.
        if (!wordTag.containsMatchIn(raw)) {
            val synced = com.jarvis.app.lyrics.parseSyncedLyrics(raw)
            if (synced.isEmpty()) return null
            return Lyrics(synced.map { LyricLine(it.startTimeMs, it.text, null) })
        }
        val out = ArrayList<LyricLine>()
        for (rawLine in raw.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val stamps = ArrayList<Long>()
            var rest = line
            while (true) {
                val m = lineTag.find(rest)
                if (m == null || m.range.first != 0) break
                stamps += ms(m.groupValues[1], m.groupValues[2], m.groupValues[3].ifEmpty { null })
                rest = rest.substring(m.range.last + 1).trimStart()
            }
            if (stamps.isEmpty()) continue
            val parsed = parseWords(rest, stamps[0])
            for (t in stamps) {
                val shift = t - stamps[0]
                val words = parsed.second?.map { LyricWord(it.startMs + shift, it.charStart, it.charEnd, if (it.endMs > 0L) it.endMs + shift else 0L) }
                out += LyricLine(t, parsed.first, words)
            }
        }
        if (out.isEmpty()) return null
        out.sortBy { it.timeMs }
        return Lyrics(out)
    }

    private fun parseWords(rest: String, lineStart: Long): Pair<String, List<LyricWord>?> {
        val tags = wordTag.findAll(rest).toList()
        if (tags.isEmpty()) return rest.trim() to null
        val sb = StringBuilder()
        val raw = ArrayList<Triple<Long, Int, Int>>()
        val head = rest.substring(0, tags[0].range.first)
        if (head.isNotBlank()) {
            sb.append(head)
            raw += Triple(lineStart, 0, sb.length)
        }
        var lastEnd = 0L
        for ((i, t) in tags.withIndex()) {
            val segEnd = if (i + 1 < tags.size) tags[i + 1].range.first else rest.length
            val seg = rest.substring(t.range.last + 1, segEnd)
            if (seg.isBlank() && i == tags.lastIndex) {
                // хвостовой тег <mm:ss.xx> без текста — настоящий конец вокала
                lastEnd = ms(t.groupValues[1], t.groupValues[2], t.groupValues[3].ifEmpty { null })
                continue
            }
            if (seg.isEmpty()) continue
            val start = sb.length
            sb.append(seg)
            raw += Triple(ms(t.groupValues[1], t.groupValues[2], t.groupValues[3].ifEmpty { null }), start, sb.length)
        }
        val text = sb.toString().trimEnd()
        val words = ArrayList<LyricWord>()
        for ((i, r) in raw.withIndex()) {
            val end = if (i + 1 < raw.size) raw[i + 1].second else text.length
            val cs = r.second.coerceAtMost(text.length)
            val ce = end.coerceAtMost(text.length)
            if (ce > cs) words += LyricWord(r.first, cs, ce, if (i == raw.lastIndex) lastEnd else 0L)
        }
        if (words.isEmpty()) return text to null
        return text to words
    }
}


/** Построчный перевод текста песни на русский; кэш — SharedPreferences("dotify_lyrics_translations") по trackKey. */
object LyricsTranslator {
    private const val PREFS = "dotify_lyrics_translations"
    private const val MAX_ENTRIES = 300

    private fun hash(lines: List<String>) = lines.joinToString("\n").hashCode().toString()

    /** Сохранённый перевод; null, если его нет или строки текста изменились (другое число/содержимое). */
    fun cached(ctx: Context, trackKey: String, lines: List<String>): List<String>? {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val v = p.getString(trackKey, null) ?: return null
        if (p.getString("$trackKey#h", null) != hash(lines)) return null
        val parts = v.split("\n")
        return if (parts.size == lines.size) parts else null
    }

    /** Переводит [lines] (результат ровно lines.size строк). null — перевести не удалось. */
    suspend fun translate(ctx: Context, trackKey: String, lines: List<String>): List<String>? =
        withContext(Dispatchers.IO) {
            val out = arrayOfNulls<String>(lines.size)
            val idxs = lines.indices.filter { lines[it].isNotBlank() }
            if (idxs.isEmpty()) return@withContext null
            var fails = 0
            var okCount = 0
            var i = 0
            while (i < idxs.size) {
                val chunk = ArrayList<Int>()
                var len = 0
                while (i < idxs.size && chunk.size < 25 && (chunk.isEmpty() || len + lines[idxs[i]].length < 1500)) {
                    chunk += idxs[i]
                    len += lines[idxs[i]].length + 1
                    i++
                }
                val joined = chunk.joinToString("\n") { lines[it].replace('\n', ' ').trim() }
                val parts = try {
                    VideoSubTranslator.translateBlocking(joined)?.split("\n")
                } catch (_: Exception) {
                    null
                }
                if (parts != null && parts.size == chunk.size) {
                    chunk.forEachIndexed { k, idx -> out[idx] = parts[k].trim() }
                    okCount += chunk.size
                    continue
                }
                // число строк не совпало — переводим каждую строку отдельно
                for (idx in chunk) {
                    if (fails >= 3) {
                        out[idx] = lines[idx]
                        continue
                    }
                    val one = try {
                        VideoSubTranslator.translateBlocking(lines[idx].replace('\n', ' ').trim())
                    } catch (_: Exception) {
                        null
                    }
                    if (one.isNullOrBlank()) {
                        fails++
                        out[idx] = lines[idx]
                    } else {
                        out[idx] = one.replace('\n', ' ').trim()
                        okCount++
                    }
                }
            }
            if (okCount == 0) return@withContext null
            val result = lines.indices.map { out[it] ?: "" }
            if (fails == 0) {
                val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val ed = p.edit()
                if (p.all.size > MAX_ENTRIES) ed.clear()
                ed.putString(trackKey, result.joinToString("\n")).putString("$trackKey#h", hash(lines)).apply()
            }
            result
        }
}
