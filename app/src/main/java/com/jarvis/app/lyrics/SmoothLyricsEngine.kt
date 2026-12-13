package com.jarvis.app.lyrics

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.jarvis.app.island.LyricWord
import kotlin.math.abs

data class SyncedLyricLine(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val text: String,
    /** Пословные тайминги (индексы символов относятся к text); null — только построчная синхронизация. */
    val words: List<LyricWord>? = null
)

private val LRC_TIME_REGEX = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
private val LRC_META_REGEX = Regex("""^\[(ar|ti|al|au|by|offset|length|re|ve):.*]$""", RegexOption.IGNORE_CASE)

/**
 * Чистый парсер LRC (для LRCLIB, NetEase и др.):
 * - отбрасывает служебные мета-теги;
 * - поддерживает таймкоды [mm:ss.xx] и [mm:ss.xxx], включая мульти-таймкоды на одну строку;
 * - рассчитывает точный endTimeMs для плавной караоке-заливки.
 */
fun parseSyncedLyrics(rawLrc: String?, trackDurationMs: Long = 0L): List<SyncedLyricLine> {
    if (rawLrc.isNullOrBlank()) return emptyList()

    val parsed = mutableListOf<Pair<Long, String>>()
    rawLrc.lineSequence().forEach { rawLine ->
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || LRC_META_REGEX.matches(trimmed)) return@forEach

        val matches = LRC_TIME_REGEX.findAll(trimmed).toList()
        if (matches.isEmpty()) return@forEach

        val lyricText = trimmed.replace(LRC_TIME_REGEX, "").trim()
        for (match in matches) {
            val min = match.groupValues[1].toLongOrNull() ?: 0L
            val sec = match.groupValues[2].toLongOrNull() ?: 0L
            val fracRaw = match.groupValues[3]
            val millis = when (fracRaw.length) {
                0 -> 0L
                1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                else -> fracRaw.take(3).toLongOrNull() ?: 0L
            }
            val startMs = min * 60_000L + sec * 1_000L + millis
            parsed.add(startMs to lyricText)
        }
    }

    val sorted = parsed.sortedBy { it.first }
    return sorted.mapIndexed { index, (startMs, text) ->
        val nextStart = sorted.getOrNull(index + 1)?.first
            ?: if (trackDurationMs > startMs) trackDurationMs else startMs + 4_000L
        SyncedLyricLine(
            startTimeMs = startMs,
            endTimeMs = nextStart.coerceAtLeast(startMs + 250L),
            text = text
        )
    }
}

/**
 * Поиск индекса активной строки с лёгким визуальным упреждением (55 мс).
 */
fun findActiveLyricIndex(
    lines: List<SyncedLyricLine>,
    smoothPositionMs: Long,
    lookaheadMs: Long = 55L
): Int {
    if (lines.isEmpty()) return -1
    val target = smoothPositionMs + lookaheadMs
    var found = -1
    for (i in lines.indices) {
        if (target >= lines[i].startTimeMs) {
            found = i
        } else {
            break
        }
    }
    return found
}

/** Единый нормализованный ключ трека для плеера, текста и таймера. */
fun lyricsTrackKey(artist: String, title: String): String =
    "${artist.trim().lowercase()}|${title.trim().lowercase()}"

/**
 * ЕДИНЫЙ монотонный таймер воспроизведения для Dynamic Island и LyricsPane.
 * По-кадровая интерполяция (withFrameNanos) + мягкая фазовая автоподстройка якоря:
 *  - расхождение с отчётом плеера <= 120 мс — якорь не трогаем (зона нечувствительности);
 *  - 120..900 мс — плавно подтягиваем якорь на 30% разницы, без скачков назад/вперёд;
 *  - жёсткий сброс только при смене trackKey, паузе или реальной перемотке (> 900 мс).
 * [offsetMs] — индивидуальное смещение трека, применяется к итоговой позиции.
 */
@Composable
fun rememberSmoothPlaybackPosition(
    trackKey: String,
    reportedPositionMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float = 1.0f,
    offsetMs: Long = 0L
): Long {
    var anchorPositionMs by remember(trackKey) { mutableLongStateOf(reportedPositionMs) }
    var anchorRealtimeMs by remember(trackKey) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var smoothPositionMs by remember(trackKey) { mutableLongStateOf(reportedPositionMs) }

    LaunchedEffect(trackKey, reportedPositionMs, isPlaying) {
        val now = SystemClock.elapsedRealtime()
        if (!isPlaying) {
            anchorPositionMs = reportedPositionMs
            anchorRealtimeMs = now
            smoothPositionMs = reportedPositionMs
            return@LaunchedEffect
        }
        val predicted = anchorPositionMs + ((now - anchorRealtimeMs) * playbackSpeed).toLong()
        val diff = reportedPositionMs - predicted
        val absDiff = abs(diff)
        when {
            absDiff <= 120L -> Unit
            absDiff <= 900L -> anchorPositionMs += (diff * 0.3f).toLong()
            else -> {
                anchorPositionMs = reportedPositionMs
                anchorRealtimeMs = now
                smoothPositionMs = reportedPositionMs
            }
        }
    }

    LaunchedEffect(trackKey, isPlaying, anchorPositionMs, anchorRealtimeMs, playbackSpeed) {
        if (!isPlaying) {
            smoothPositionMs = anchorPositionMs
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos {
                val elapsed = SystemClock.elapsedRealtime() - anchorRealtimeMs
                smoothPositionMs = anchorPositionMs + (elapsed * playbackSpeed).toLong()
            }
        }
    }

    return (smoothPositionMs + offsetMs).coerceAtLeast(0L)
}
