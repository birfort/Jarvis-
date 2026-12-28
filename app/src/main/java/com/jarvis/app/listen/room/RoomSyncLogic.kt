package com.jarvis.app.listen.room

import kotlin.math.abs

/** Чистая логика без Android: расчёт рассинхрона и снимок очереди хоста. */
object RoomSync {
    const val DRIFT_THRESHOLD_MS = 1_750L
    const val EARLY_NEXT_MS = 4_000L
    const val STALE_STATE_MS = 12_000L

    /** Гость уже сам перешёл на следующий трек, а хост ещё доигрывает предыдущий: назад не переключаем. */
    fun aheadOfHost(s: PlayerState, localTrack: String, nowSyncedMs: Long): Boolean =
        s.isPlaying && s.durationMs > 0 && s.nextTrack?.sourceKey == localTrack && s.sourceKey != localTrack &&
            expectedPosition(s, nowSyncedMs) >= s.durationMs - EARLY_NEXT_MS

    /** Хост играет, но состояния давно не приходят — канал, скорее всего, мёртв. */
    fun isStale(ageMs: Long, hostPlaying: Boolean): Boolean = hostPlaying && ageMs > STALE_STATE_MS

    /** Пауза перед повторным подключением: 1, 2, 4, 8, 16, дальше по 30 с. */
    fun backoffMs(attempt: Int): Long = (1_000L shl attempt.coerceIn(0, 5)).coerceAtMost(30_000L)

    /** Поправка часов: serverNow ≈ localNow + offset (середина RTT). */
    fun clockOffset(sentAtMs: Long, serverMs: Long, receivedAtMs: Long): Long =
        serverMs - (sentAtMs + receivedAtMs) / 2

    /** Из нескольких замеров (sent, server, received) берём с наименьшим RTT. */
    fun bestOffset(samples: List<Triple<Long, Long, Long>>): Long =
        samples.minByOrNull { it.third - it.first }?.let { clockOffset(it.first, it.second, it.third) } ?: 0L

    fun expectedPosition(s: PlayerState, nowSyncedMs: Long): Long {
        val elapsed = if (s.isPlaying) (nowSyncedMs - s.serverUpdatedAtMs).coerceAtLeast(0L) else 0L
        val pos = (s.positionMs + elapsed).coerceAtLeast(0L)
        return if (s.durationMs > 0) pos.coerceAtMost(s.durationMs) else pos
    }

    /** Позиция для seekTo или null, если рассинхрон в пределах порога. */
    fun seekTarget(s: PlayerState, localPosMs: Long, nowSyncedMs: Long): Long? {
        val expected = expectedPosition(s, nowSyncedMs)
        // у самого конца не дёргаем: хост вот-вот сменит трек
        if (s.durationMs > 0 && expected >= s.durationMs - 500) return null
        return expected.takeIf { abs(it - localPosMs) > DRIFT_THRESHOLD_MS }
    }
}

data class QueueSnapshot<T>(val queue: List<T>, val index: Int, val positionMs: Long)

object HostQueue {
    /**
     * Вызывать перед каждым добавлением чужих треков. Пока играет свой трек, снимок обновляется
     * (без чужих). Пока играет чужой — сохраняется прежний снимок.
     */
    fun <T> capture(
        old: QueueSnapshot<T>?, queue: List<T>, index: Int, positionMs: Long,
        id: (T) -> String, foreign: Set<String>
    ): QueueSnapshot<T>? {
        val current = queue.getOrNull(index) ?: return old
        if (id(current) in foreign) return old
        val own = queue.filter { id(it) !in foreign }
        return QueueSnapshot(own, own.indexOfFirst { id(it) == id(current) }, positionMs)
    }
}
