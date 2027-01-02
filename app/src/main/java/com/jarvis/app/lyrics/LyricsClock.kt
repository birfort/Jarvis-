package com.jarvis.app.lyrics

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import android.content.Context
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.exp

/**
 * ЕДИНЫЙ источник правды по времени трека для Dynamic Island и основного плеера (LyricsPane).
 *
 * Модель — та же, что у системной MediaSession: плеер отдаёт не «позицию сейчас», а ЯКОРЬ
 * (позиция + момент замера + скорость + играет ли). Позиция в любой момент = якорь + прошедшее время * скорость.
 * Возраст замера известен точно, поэтому нет ни запаздывания на период опроса, ни пилы от подтягивания.
 */
@Immutable
class PlaybackAnchor(
    /** Позиция трека в момент замера, мс. */
    val posMs: Long,
    /** Момент замера: [SystemClock.elapsedRealtimeNanos]. */
    val atNs: Long,
    val speed: Float = 1f,
    /** true — позиция реально идёт вперёд (не пауза и не буферизация). */
    val playing: Boolean = false,
    val durationMs: Long = 0L,
    /** Растёт при каждом разрыве позиции (seek, смена трека): часы не сглаживают, а прыгают. */
    val epoch: Int = 0
) {
    /** Позиция (мс, дробная) в момент [nowNs]. */
    fun positionAtNs(nowNs: Long): Double {
        val p = if (playing) posMs + (nowNs - atNs) / 1_000_000.0 * speed else posMs.toDouble()
        val top = if (durationMs > 0L) durationMs.toDouble() else Double.MAX_VALUE
        return p.coerceIn(0.0, top)
    }

    companion object {
        fun nowNs(): Long = SystemClock.elapsedRealtimeNanos()

        /** Позиция получена «только что» (источник без метки времени). */
        fun reported(posMs: Long, playing: Boolean, speed: Float, durationMs: Long, epoch: Int = 0) =
            PlaybackAnchor(posMs.coerceAtLeast(0L), nowNs(), if (speed > 0f) speed else 1f, playing, durationMs, epoch)

        /** Якорь из системной MediaSession; метка времени плеера (lastPositionUpdateTime) сохраняется. */
        fun fromSession(ps: PlaybackState, durationMs: Long): PlaybackAnchor {
            val stampMs = ps.lastPositionUpdateTime
            // Старая метка при игре нормальна (плееры шлют её редко); отсекаем будущее и мусор старше 6 часов
            val age = SystemClock.elapsedRealtime() - stampMs
            val at = if (stampMs > 0L && age in -1_000L..21_600_000L) stampMs * 1_000_000L else nowNs()
            return PlaybackAnchor(
                posMs = ps.position.coerceAtLeast(0L),
                atNs = at,
                speed = if (ps.playbackSpeed > 0f) ps.playbackSpeed else 1f,
                playing = ps.state == PlaybackState.STATE_PLAYING,
                durationMs = durationMs
            )
        }
    }
}

/**
 * Плавные часы текста. Позиция = экстраполяция якоря + затухающая поправка.
 * Новый якорь, расходящийся с тем, что уже показано, не даёт скачка: разница (< [SNAP_MS]) гасится экспонентой
 * с постоянной [TAU_MS]. Перемотка (смена epoch, разрыв >= [SNAP_MS]), пауза и старт — жёсткая привязка.
 * Значение — чистая функция времени от неизменяемого снимка: читать можно из любого потока и из нескольких мест.
 */
class LyricsClock {
    private class Snap(val anchor: PlaybackAnchor, val corrMs: Double, val atNs: Long)

    @Volatile private var snap: Snap? = null

    /** Идёт ли позиция вперёд: нужно, чтобы не гонять кадры на паузе. */
    val advancing: Boolean get() = snap?.anchor?.playing == true

    @Synchronized
    fun submit(a: PlaybackAnchor, nowNs: Long = PlaybackAnchor.nowNs()) {
        val old = snap
        var corr = 0.0
        if (old != null && a.playing && old.anchor.playing && a.epoch == old.anchor.epoch) {
            val err = valueOf(old, nowNs) - a.positionAtNs(nowNs)
            if (abs(err) < SNAP_MS) corr = err
        }
        snap = Snap(a, corr, nowNs)
    }

    /** Полная очистка (стоп / смена трека). */
    @Synchronized
    fun reset() { snap = null }

    /** Позиция в мс без пользовательского смещения. */
    fun positionMs(nowNs: Long = PlaybackAnchor.nowNs()): Double {
        val s = snap ?: return 0.0
        return valueOf(s, nowNs)
    }

    private fun valueOf(s: Snap, nowNs: Long): Double {
        val base = s.anchor.positionAtNs(nowNs)
        if (s.corrMs == 0.0) return base
        val dtMs = (nowNs - s.atNs) / 1_000_000.0
        return base + s.corrMs * exp(-dtMs / TAU_MS)
    }

    companion object {
        const val SNAP_MS = 350.0
        const val TAU_MS = 180.0
    }
}

/**
 * Единое смещение тайминга текста для трека — общее для Острова и плеера (раньше у каждого было своё хранилище).
 * Ключ — [lyricsTrackKey]; файл тот же, что исторически использовал Остров ("birfort_lyric_offsets").
 */
object LyricsOffsets {
    /** Опережение по умолчанию: текст чуть раньше вокала выглядит «в бит». Одна константа на всё приложение. */
    const val DEFAULT_LEAD_MS = 500L
    const val LIMIT_MS = 1500L
    private const val PREFS = "birfort_lyric_offsets"

    /** Растёт при каждом сохранении: Остров и плеер перечитывают смещение сразу, а не на следующем треке. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision

    fun get(ctx: Context, trackKey: String, legacy: Long? = null): Long {
        if (trackKey.isBlank()) return DEFAULT_LEAD_MS
        val sp = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val k = trackKey.trim().lowercase()
        val v = if (sp.contains(k)) sp.getLong(k, DEFAULT_LEAD_MS) else legacy ?: DEFAULT_LEAD_MS
        if (!sp.contains(k) && legacy != null) sp.edit().putLong(k, v.coerceIn(-LIMIT_MS, LIMIT_MS)).apply()
        return v.coerceIn(-LIMIT_MS, LIMIT_MS)
    }

    fun set(ctx: Context, trackKey: String, offsetMs: Long) {
        if (trackKey.isBlank()) return
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(trackKey.trim().lowercase(), offsetMs.coerceIn(-LIMIT_MS, LIMIT_MS)).apply()
        _revision.value += 1
    }
}

/** Единый поиск «последний элемент, чей старт <= позиции»: бинарный поиск по отсортированным стартам. */
object LyricsTiming {
    /** 0: всё опережение задаёт [LyricsOffsets.DEFAULT_LEAD_MS] — итого +500 мс и у Острова, и у плеера. */
    const val LOOKAHEAD_MS = 0f

    inline fun indexAtOrBefore(size: Int, posMs: Double, startOf: (Int) -> Long): Int {
        var lo = 0
        var hi = size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (posMs >= startOf(mid)) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }
}
