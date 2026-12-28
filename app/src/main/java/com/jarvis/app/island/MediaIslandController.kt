package com.jarvis.app.island

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import com.jarvis.app.lyrics.LyricsOffsets
import com.jarvis.app.lyrics.PlaybackAnchor
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Следит за активным медиаплеером и отдаёт острову точное время трека.
 * Никакого опроса в цикле: позиция считается по формуле
 * position + (elapsedRealtime - lastPositionUpdateTime) * speed на каждом кадре.
 */
object MediaIslandController {
    const val ITEM_ID = "music"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var manager: MediaSessionManager? = null
    private var component: ComponentName? = null
    private var controller: MediaController? = null
    private var lyricsJob: Job? = null
    private var started = false

    @Volatile var title: String = ""
    @Volatile var artist: String = ""
    @Volatile var cover: Bitmap? = null
    @Volatile var durationMs: Long = 0L
    @Volatile var playing: Boolean = false
    @Volatile var speed: Float = 1f
    @Volatile var lyrics: Lyrics? = null
    @Volatile var packageName: String = ""
    @Volatile var coverVersion: Int = 0
    @Volatile var coverColor: Int = 0
    @Volatile var coverPalette: IntArray = IntArray(0)
    @Volatile var parsedTitle: String = ""
    /** Живой перевод субтитров видео. */
    @Volatile var videoSubOrig: String = ""
    @Volatile var videoSubRu: String = ""
    /** Подстройка тайминга текста, мс. Сбрасывается при смене трека. */
    @Volatile var lyricsOffsetMs: Long = 0L
    /** Повтор отрезка A-B: -1 — точка не задана. */
    @Volatile var loopA: Long = -1L
    @Volatile var loopB: Long = -1L
    private var vPos = 0L
    private var vTick = 0L
    private var vInit = false
    private var sylIdx = -1
    private var sylBase = 0L
    private var sylFrac = 0f
    @Volatile var parsedArtist: String = ""
    val shownTitle: String get() = parsedTitle.ifBlank { title }
    val shownArtist: String get() = parsedArtist.ifBlank { artist }
    private var appCtx: Context? = null
    private val handler = Handler(Looper.getMainLooper())
    private val hideTask = Runnable { if (!playing) IslandBus.remove(ITEM_ID) }

    /** Якорь позиции — тот же тип, что у основного плеера (LyricsClock): позиция + метка времени замера + скорость. */
    private var anchor = PlaybackAnchor(0L, SystemClock.elapsedRealtimeNanos(), 1f, true)
    private var lyricsKey = ""
    private var coverKey = ""

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        pick(list.orEmpty())
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            readMetadata(metadata)
            publish()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            readState(state)
            publish()
        }

        override fun onSessionDestroyed() {
            detach()
            publish()
        }
    }

    fun start(context: Context, listener: ComponentName) {
        val app = context.applicationContext
        appCtx = app
        component = listener
        try {
            val m = app.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            manager = m
            if (!started) {
                m.addOnActiveSessionsChangedListener(sessionsListener, listener)
                started = true
            }
            pick(m.getActiveSessions(listener))
        } catch (_: SecurityException) {
            // нет доступа к уведомлениям — остров без плеера
        } catch (_: Exception) {
        }
    }

    fun stop() {
        try {
            manager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        started = false
        detach()
        publish()
    }

    private fun pick(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull { it.metadata != null }
        if (best == null) {
            detach()
        } else if (controller?.sessionToken != best.sessionToken) {
            detach()
            controller = best
            packageName = best.packageName.orEmpty()
            try {
                best.registerCallback(callback)
            } catch (_: Exception) {
            }
            readMetadata(best.metadata)
            readState(best.playbackState)
        }
        publish()
    }

    private fun detach() {
        try {
            controller?.unregisterCallback(callback)
        } catch (_: Exception) {
        }
        controller = null
        title = ""
        artist = ""
        cover = null
        coverKey = ""
        lyrics = null
        lyricsKey = ""
        lyricsJob?.cancel()
        playing = false
        coverColor = 0
        coverPalette = IntArray(0)
        videoSubOrig = ""
        videoSubRu = ""
        SpectrumTap.stop()
        resetLoop()
        handler.removeCallbacks(hideTask)
        durationMs = 0L
    }

    private fun readMetadata(m: MediaMetadata?) {
        if (m == null) return
        val t = m.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty()
        val a = m.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty()
        durationMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
        val art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (art != null) {
            val key = "$t|$a|${art.width}x${art.height}|${art.generationId}"
            val old = cover?.takeIf { !it.isRecycled }
            if (old == null || key != coverKey) {
                coverKey = key
                val thumb = squareThumb(art)
                // плееры часто присылают ту же картинку новым объектом (другой generationId) — сверяем пиксели
                if (old == null || !old.sameAs(thumb)) applyCover("cover|$t|$a|${art.width}x${art.height}", thumb)
            }
        } else if (t != title) {
            cover = null
            coverKey = ""
            coverColor = 0
            coverPalette = IntArray(0)
            coverVersion++
        }
        title = t
        artist = a
        requestLyrics()
    }

    private fun applyCover(cacheKey: String, thumb: Bitmap) {
        // v8.0: миниатюра хранится в общем LRU-кэше
        if (!thumb.isRecycled) com.jarvis.app.v8.BitmapCache.put(cacheKey, thumb)
        cover = thumb
        coverColor = try { CoverColor.dominant(thumb) } catch (_: Exception) { 0 }
        coverPalette = try { CoverColor.palette(thumb) } catch (_: Exception) { IntArray(0) }
        coverVersion++
    }

    private fun readState(s: PlaybackState?) {
        if (s == null) {
            playing = false
            return
        }
        playing = s.state == PlaybackState.STATE_PLAYING || s.state == PlaybackState.STATE_BUFFERING
        handler.removeCallbacks(hideTask)
        val c = appCtx
        if (c != null && playing) SpectrumTap.start(c) else SpectrumTap.stop()
        if (!playing) {
            val delay = if (!IslandPrefs.b("idleShow")) 3000L else if (IslandPrefs.b("autoHideOn")) IslandPrefs.f("autoHideSec").toLong() * 1000L else 0L
            if (delay > 0L) handler.postDelayed(hideTask, delay)
        }
        speed = if (s.playbackSpeed == 0f) 1f else s.playbackSpeed
        val a = PlaybackAnchor.fromSession(s, 0L)
        // playing и буферизация считаются «идёт» (как и раньше): якорь всегда бежит, останавливает его флаг playing
        anchor = PlaybackAnchor(a.posMs, a.atNs, speed, true)
        // на паузе повтор A-B спит; будим, когда воспроизведение пошло
        loopHandler.removeCallbacks(loopTick)
        if (playing && loopA >= 0 && loopB > loopA) loopHandler.post(loopTick)
    }

    private fun squareThumb(src: Bitmap): Bitmap {
        val side = minOf(src.width, src.height).coerceAtLeast(1)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        return try {
            val square = Bitmap.createBitmap(src, x, y, side, side)
            Bitmap.createScaledBitmap(square, 144, 144, true)
        } catch (_: Exception) {
            src
        }
    }

    /** Точная позиция трека на этот кадр. */
    fun positionMs(): Long {
        val p = if (playing) anchor.positionAtNs(SystemClock.elapsedRealtimeNanos()).toLong() else anchor.posMs
        return if (durationMs > 0) p.coerceIn(0L, durationMs) else p.coerceAtLeast(0L)
    }

    private fun requestLyrics() {
        if (title.isBlank()) return
        if (!IslandPrefs.module("lyrics")) {
            lyrics = null
            return
        }
        val key = artist.trim() + "|" + title.trim()
        if (key == lyricsKey) return
        lyricsKey = key
        lyricsOffsetMs = loadOffset()
        vInit = false
        sylIdx = -1
        resetLoop()
        parsedTitle = ""
        parsedArtist = ""
        val hit = LyricsRepository.cached(artist, title)
        lyrics = hit?.lyrics
        if (hit != null) {
            applyParsed(hit)
            return
        }
        lyricsJob?.cancel()
        val a = artist
        val t = title
        lyricsJob = scope.launch {
            val found = try {
                LyricsRepository.resolve(a, t, durationMs)
            } catch (_: Exception) {
                null
            }
            if (lyricsKey == a.trim() + "|" + t.trim()) {
                lyrics = found?.lyrics
                if (found != null) applyParsed(found)
                IslandBus.touch()
            }
        }
    }

    /** Если заголовок успешно разобран на «Автор — Название», показываем распознанные имена. */
    private fun applyParsed(r: LyricsResult) {
        if (r.parsed) {
            parsedArtist = r.artist
            parsedTitle = r.title
        }
    }

    // ---- позиция текста: для обычных текстов часы идут только пока есть вокал ----

    /** Позиция для расчёта активной строки: реальная для LRC, «вокальные часы» для текстов без таймкодов. */
    private var offsetRevision = 0

    fun lyricPosition(): Long {
        val revision = LyricsOffsets.revision.value
        if (revision != offsetRevision && lyricsKey.isNotBlank()) {
            offsetRevision = revision
            lyricsOffsetMs = loadOffset()
        }
        val real = positionMs()
        val ly = lyrics
        if (ly == null || !ly.virtual) return real + lyricsOffsetMs
        val now = SystemClock.elapsedRealtime()
        if (!vInit) {
            vPos = real
            vTick = now
            vInit = true
        }
        val dt = (now - vTick).coerceIn(0L, 200L)
        vTick = now
        // перемотка в любую сторону возвращает часы к реальной позиции; отставать больше 1.2 с нельзя
        if (kotlin.math.abs(real - vPos) > 1500L) vPos = real
        if (real - vPos > 1200L) vPos = real - 1200L
        val gated = !IslandPrefs.b("vocalSync") || SpectrumTap.vocalActive(SystemClock.uptimeMillis())
        if (playing && gated) vPos += (dt * speed).toLong()
        if (vPos > real) vPos = real
        return vPos + lyricsOffsetMs
    }

    private fun estimateSyllables(text: String): Int =
        text.lowercase().count { it in "аеёиоуыэюяaeiouy" }.coerceAtLeast(2)

    /** Сколько символов активной строки уже «спето» по пикам слогов (а не по таймеру). */
    fun syllableLit(idx: Int, text: String): Float {
        if (idx != sylIdx) {
            sylIdx = idx
            sylBase = SpectrumTap.syllables
            sylFrac = 0f
        }
        val target = ((SpectrumTap.syllables - sylBase).toFloat() / estimateSyllables(text)).coerceIn(0f, 1f)
        sylFrac += (target - sylFrac) * 0.35f
        return sylFrac * text.length
    }

    /** Tap-to-Sync: тап по строке делает её текущей и пересчитывает остальные от этой точки. */
    fun syncToLine(i: Int) {
        val ly = lyrics ?: return
        if (i !in ly.lines.indices) return
        val real = positionMs()
        if (!ly.virtual) {
            lyricsOffsetMs = ly.lines[i].timeMs - real
            saveOffset()
        } else {
            val end = (durationMs * 0.94).toLong().coerceAtLeast(real + 5000L)
            lyrics = LyricsRepository.redistribute(ly, i, real, end)
            vPos = real
            vTick = SystemClock.elapsedRealtime()
            vInit = true
            lyricsOffsetMs = 0L
            sylIdx = -1
        }
        IslandBus.touch()
    }

    // ---- сдвиг текста: по умолчанию +0.5 с, дальше запоминается отдельно для каждого трека ----

    // хранилище и значение по умолчанию — общие с основным плеером (LyricsOffsets); ключ тот же, что и раньше

    fun loadOffset(): Long {
        val c = appCtx ?: return LyricsOffsets.DEFAULT_LEAD_MS
        return LyricsOffsets.get(c, lyricsKey)
    }

    fun saveOffset() {
        if (lyricsKey.isBlank()) return
        appCtx?.let { LyricsOffsets.set(it, lyricsKey, lyricsOffsetMs) }
    }

    fun nudgeOffset(deltaMs: Long) {
        lyricsOffsetMs += deltaMs
        saveOffset()
    }

    // ---- скретч-перемотка винилом ----

    private var scratchWasPlaying = false

    fun scratchStart() {
        scratchWasPlaying = playing
        if (playing) {
            try {
                controller?.transportControls?.pause()
            } catch (_: Exception) {
            }
        }
    }

    /** Относительная перемотка в миллисекундах (вперёд — по часовой стрелке). */
    fun scratchSeek(deltaMs: Float) {
        val limit = if (durationMs > 0) durationMs else Long.MAX_VALUE
        val target = (positionMs() + deltaMs.toLong()).coerceIn(0L, limit)
        seekTo(target)
    }

    fun scratchEnd() {
        if (scratchWasPlaying) {
            try {
                controller?.transportControls?.play()
            } catch (_: Exception) {
            }
        }
        scratchWasPlaying = false
    }

    // ---- повтор отрезка A-B ----

    private val loopHandler = Handler(Looper.getMainLooper())
    private val loopTick = object : Runnable {
        override fun run() {
            val b = loopB
            val a = loopA
            if (a >= 0 && b > a && playing) {
                if (positionMs() >= b) seekTo(a)
                loopHandler.postDelayed(this, (b - positionMs()).coerceIn(40L, 250L))
            }
        }
    }

    /** 1-й тап — точка A, 2-й — точка B и цикл, 3-й — сброс. */
    fun loopTap() {
        val pos = positionMs()
        when {
            loopA < 0 -> loopA = pos
            loopB < 0 -> {
                if (pos > loopA + 500L) {
                    loopB = pos
                    loopHandler.removeCallbacks(loopTick)
                    loopHandler.post(loopTick)
                }
            }
            else -> resetLoop()
        }
        IslandBus.touch()
    }

    fun resetLoop() {
        loopA = -1L
        loopB = -1L
        loopHandler.removeCallbacks(loopTick)
    }

    private fun publish() {
        if (controller == null || title.isBlank()) {
            IslandBus.remove(ITEM_ID)
            return
        }
        val old = IslandBus.get(ITEM_ID)
        if (old != null && old.title == title && old.subtitle == artist) {
            // тот же трек — остров перерисует кадр сам
            IslandBus.touch()
            return
        }
        IslandBus.post(IslandItem(ITEM_ID, Kind.MUSIC).apply {
            this.title = MediaIslandController.title
            this.subtitle = artist
            this.pkg = packageName
        })
    }

    // ---- управление ----

    fun togglePlay() {
        val c = controller ?: return
        try {
            if (playing) c.transportControls.pause() else c.transportControls.play()
        } catch (_: Exception) {
        }
    }

    fun next() {
        try {
            controller?.transportControls?.skipToNext()
        } catch (_: Exception) {
        }
    }

    fun previous() {
        try {
            controller?.transportControls?.skipToPrevious()
        } catch (_: Exception) {
        }
    }

    fun seekTo(ms: Long) {
        try {
            controller?.transportControls?.seekTo(ms.coerceAtLeast(0L))
            anchor = PlaybackAnchor(ms, SystemClock.elapsedRealtimeNanos(), speed, true)
        } catch (_: Exception) {
        }
    }

    fun openPlayer(context: Context) {
        try {
            val pi = controller?.sessionActivity
            if (pi != null) {
                pi.send()
                return
            }
        } catch (_: Exception) {
        }
        val pkg = packageName
        if (pkg.isBlank()) return
        try {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}
