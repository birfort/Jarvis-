package com.jarvis.app.lyrics

import com.jarvis.app.island.Lyrics

/**
 * Переход от общей модели текстов (Lyrics, её читает и Остров) к модели нового LyricsPane.
 * endTimeMs считается так же, как в parseSyncedLyrics(): до начала следующей строки.
 */
fun Lyrics.toSyncedLines(trackDurationMs: Long = 0L): List<SyncedLyricLine> {
    val sorted = lines.sortedBy { it.timeMs }
    return sorted.mapIndexed { i, l ->
        val next = sorted.getOrNull(i + 1)?.timeMs
            ?: if (trackDurationMs > l.timeMs) trackDurationMs else l.timeMs + 4_000L
        SyncedLyricLine(
            startTimeMs = l.timeMs,
            endTimeMs = next.coerceAtLeast(l.timeMs + 250L),
            text = l.text,
            words = l.words
        )
    }
}
