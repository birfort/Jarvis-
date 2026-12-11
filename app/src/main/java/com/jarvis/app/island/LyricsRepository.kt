package com.jarvis.app.island

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class LyricWord(val startMs: Long, val charStart: Int, val charEnd: Int)

class LyricLine(val timeMs: Long, val text: String, val words: List<LyricWord>?)

class Lyrics(val lines: List<LyricLine>, val virtual: Boolean = false) {
    /** Индекс активной строки для позиции [posMs]; -1 — песня ещё не началась. */
    fun activeIndex(posMs: Long): Int {
        if (lines.isEmpty() || posMs < lines[0].timeMs) return -1
        var lo = 0
        var hi = lines.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (lines[mid].timeMs <= posMs) lo = mid else hi = mid - 1
        }
        return lo
    }

    /**
     * Сколько символов строки уже «спето» (дробное число от 0 до длины строки).
     * Пословные таймкоды используются, если они есть; иначе заливка равномерно
     * растягивается до следующей строки, но не дольше 6 секунд.
     */
    fun litChars(index: Int, posMs: Long): Float {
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
                else minOf(nextStart, w.startMs + LAST_WORD_MS)
                val span = (end - w.startMs).coerceAtLeast(1L)
                val f = ((posMs - w.startMs).toFloat() / span).coerceIn(0f, 1f)
                lit = w.charStart + (w.charEnd - w.charStart) * f
            }
            return lit.coerceIn(0f, total.toFloat())
        }
        val span = minOf((nextStart - line.timeMs).coerceAtLeast(1L), MAX_FILL_MS)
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

    /** Шаг 1. LRCLIB /api/search со скорингом по названию, артисту и длительности (±12 с). */
    private fun lrclib(artist: String, title: String, durMs: Long): Pair<Lyrics?, String?>? {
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
                if (diff > 12.0) continue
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
    private fun netease(artist: String, title: String, durMs: Long): Lyrics? {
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
                if (Math.abs(d - durMs) > 15_000L) continue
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
        return Lyrics(out, true)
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
        return Lyrics(out, ly.virtual)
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
                val words = parsed.second?.map { LyricWord(it.startMs + shift, it.charStart, it.charEnd) }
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
        for ((i, t) in tags.withIndex()) {
            val segEnd = if (i + 1 < tags.size) tags[i + 1].range.first else rest.length
            val seg = rest.substring(t.range.last + 1, segEnd)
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
            if (ce > cs) words += LyricWord(r.first, cs, ce)
        }
        if (words.isEmpty()) return text to null
        return text to words
    }
}
