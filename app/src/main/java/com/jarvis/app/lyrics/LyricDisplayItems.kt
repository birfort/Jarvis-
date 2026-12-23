package com.jarvis.app.lyrics

import androidx.compose.runtime.Immutable

/** Единая модель показа текста: строки вокала и перемычки. Правила пауз общие для всех экранов. */
sealed interface LyricDisplayItem {
    /** Момент, с которого элемент получает фокус. По нему работает [LyricsTiming.indexAtOrBefore]. */
    val startMs: Long

    /**
     * [sourceIndex] — индекс в исходном списке строк (по нему берётся перевод).
     * У [line] поле endTimeMs — конец заливки: vocalEndMs, если дальше перемычка, иначе начало следующей строки.
     */
    @Immutable
    data class Line(val sourceIndex: Int, val line: SyncedLyricLine, val vocalEndMs: Long) : LyricDisplayItem {
        override val startMs: Long get() = line.startTimeMs
    }

    @Immutable
    data class Gap(val gapStartMs: Long, val gapEndMs: Long, val kind: Kind) : LyricDisplayItem {
        override val startMs: Long get() = gapStartMs
    }

    enum class Kind { INTRO, BRIDGE, OUTRO }
}

object LyricGapRules {
    const val INTRO_MIN_MS = 4_500L
    const val BRIDGE_MIN_MS = 5_000L
    /** Без пословных таймингов и маркера проигрыш возможен только при таком расстоянии между строками. */
    const val BLIND_BRIDGE_MIN_MS = 20_000L
    const val OUTRO_MIN_MS = 5_000L
    const val SING_MIN_MS = 1_500L
    const val SING_MAX_MS = 9_000L
    const val MS_PER_WORD = 420L
    const val MS_PER_CHAR = 95L
    /** Заглушка («♪», пустая) не дальше этого от старта строки считается явным концом вокала. */
    const val MARKER_TRUST_MS = 8_000L
    const val LAST_WORD_MS = 1_200L
}

private val SYMBOLS_ONLY = Regex("""^[\s♪♫♬🎵🎶•·.,\-–—_*#~…\[\](){}|/]*$""")
// «solo», «break», «music» без скобок могут быть словами песни, поэтому пометкой считаются только в скобках / звёздочках
private val SERVICE_TAG = Regex(
    """^(instrumental( break)?|инструментал|проигрыш|[\[(*]\s*(instrumental( break)?|music|interlude|guitar solo|solo|break|инструментал|проигрыш|музыка)\s*[\])*])[\s.]*$""",
    RegexOption.IGNORE_CASE
)

/** true — не вокал: пустая строка, символы или служебная пометка. */
fun isLyricPlaceholder(text: String): Boolean {
    val s = text.trim()
    return SYMBOLS_ONLY.matches(s) || SERVICE_TAG.matches(s)
}

/**
 * Конец вокала строки.
 * [nextEntryMs] — следующий более поздний таймкод (строка или заглушка) или конец трека; Long.MAX_VALUE, если нет.
 * [nextIsMarker] — этот таймкод принадлежит заглушке.
 * [speed] — темп вокала относительно шкалы таймкодов. Позиция плеера уже в этой шкале, поэтому обычно 1f.
 */
fun estimateVocalEndMs(
    line: SyncedLyricLine,
    nextEntryMs: Long,
    nextIsMarker: Boolean = false,
    speed: Float = 1f
): Long {
    val start = line.startTimeMs
    val end = line.words?.lastOrNull()?.let { last ->
        if (last.endMs > last.startMs) last.endMs else last.startMs + LyricGapRules.LAST_WORD_MS
    } ?: if (nextIsMarker && nextEntryMs - start <= LyricGapRules.MARKER_TRUST_MS) {
        nextEntryMs
    } else {
        val words = line.text.split(Regex("""[\s\-]+""")).count { it.isNotBlank() }
        val chars = line.text.count { it.isLetterOrDigit() }
        val raw = maxOf(words * LyricGapRules.MS_PER_WORD, chars * LyricGapRules.MS_PER_CHAR)
        start + (raw / speed.coerceIn(0.5f, 2f)).toLong()
            .coerceIn(LyricGapRules.SING_MIN_MS, LyricGapRules.SING_MAX_MS)
    }
    return end.coerceAtMost(nextEntryMs).coerceAtLeast(start)
}

/** [lines] — все строки, включая заглушки. Результат отсортирован по startMs. */
fun buildLyricDisplayItems(
    lines: List<SyncedLyricLine>,
    trackDurationMs: Long,
    speed: Float = 1f
): List<LyricDisplayItem> {
    val order = lines.indices.sortedBy { lines[it].startTimeMs }
    val real = order.filter { !isLyricPlaceholder(lines[it].text) }
    if (real.isEmpty()) return emptyList()

    // конец вокала каждой настоящей строки
    val vocalEnd = HashMap<Int, Long>(real.size * 2)
    var nextMs = Long.MAX_VALUE
    var nextMarker = false
    var groupEnd = order.size
    while (groupEnd > 0) {
        // строки с одинаковым таймкодом видят один и тот же «следующий» момент
        val t = lines[order[groupEnd - 1]].startTimeMs
        var groupStart = groupEnd - 1
        while (groupStart > 0 && lines[order[groupStart - 1]].startTimeMs == t) groupStart--
        val limit = if (nextMs == Long.MAX_VALUE && trackDurationMs > t) trackDurationMs else nextMs
        var allMarkers = true
        for (k in groupStart until groupEnd) {
            val i = order[k]
            if (isLyricPlaceholder(lines[i].text)) continue
            allMarkers = false
            vocalEnd[i] = estimateVocalEndMs(lines[i], limit, nextMarker, speed)
        }
        nextMs = t
        nextMarker = allMarkers
        groupEnd = groupStart
    }

    val out = ArrayList<LyricDisplayItem>(real.size + 8)
    val firstStart = lines[real.first()].startTimeMs
    if (firstStart >= LyricGapRules.INTRO_MIN_MS) {
        out += LyricDisplayItem.Gap(0L, firstStart, LyricDisplayItem.Kind.INTRO)
    }
    var sungUntil = 0L
    real.forEachIndexed { n, i ->
        val line = lines[i]
        val end = vocalEnd.getValue(i)
        sungUntil = maxOf(sungUntil, end)
        val nextStart = real.getOrNull(n + 1)?.let { lines[it].startTimeMs }
        val boundary = nextStart ?: trackDurationMs
        val minGap = if (nextStart != null) LyricGapRules.BRIDGE_MIN_MS else LyricGapRules.OUTRO_MIN_MS
        // настоящий конец вокала известен только если у последнего слова есть свой endMs
        val timedEnd = line.words?.lastOrNull()?.let { it.endMs > it.startMs } == true
        val trusted = nextStart == null || timedEnd ||
            lines.any { isLyricPlaceholder(it.text) && it.startTimeMs > line.startTimeMs && it.startTimeMs < boundary } ||
            boundary - line.startTimeMs >= LyricGapRules.BLIND_BRIDGE_MIN_MS
        val hasGap = trusted && boundary > 0L && boundary - sungUntil >= minGap
        val fillEnd = when {
            hasGap -> end
            boundary > line.startTimeMs -> boundary
            else -> end
        }.coerceAtLeast(line.startTimeMs + 250L)
        out += LyricDisplayItem.Line(i, line.copy(endTimeMs = fillEnd), end)
        if (hasGap) {
            val kind = if (nextStart != null) LyricDisplayItem.Kind.BRIDGE else LyricDisplayItem.Kind.OUTRO
            out += LyricDisplayItem.Gap(sungUntil, boundary, kind)
        }
    }
    return out
}

/**
 * Перенос длинных повторов «на-на-на»: дефис делается неразрывным (U+2011), разрыв остаётся только после кусков
 * от 8 символов. Замена символ в символ, поэтому индексы пословных таймингов не сдвигаются.
 */
fun keepHyphenChunks(text: String): String {
    if ('-' !in text) return text
    val out = text.toCharArray()
    var chunk = 0
    for (i in out.indices) {
        if (out[i].isWhitespace()) { chunk = 0; continue }
        chunk++
        if (out[i] != '-') continue
        var rest = 0
        while (i + 1 + rest < out.size && !out[i + 1 + rest].isWhitespace()) rest++
        if (chunk >= 8 && rest >= 4) chunk = 0 else out[i] = '\u2011'
    }
    return String(out)
}
