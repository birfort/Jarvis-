package com.jarvis.app.ui.dotify

import androidx.compose.runtime.collectAsState

import androidx.compose.animation.core.animateFloat

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.LruCache
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// 1. Состояние
// ─────────────────────────────────────────────────────────────────────────────

data class NowPlayingState(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val albumArt: Bitmap? = null,
    val isLiked: Boolean = false,
    val nextTrackHint: String = ""
)

// ─────────────────────────────────────────────────────────────────────────────
// 2. Мост к системным медиа-сессиям + загрузчик текстов
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Следит за активными медиа-сессиями системы.
 *
 * Если доступ к уведомлениям (NotificationListener) отозван — getActiveSessions бросает
 * SecurityException, и мост переключается на данные из SharedPreferences [FALLBACK_PREFS],
 * которые существующий NotificationListener может обновлять через [saveFallback].
 * Каждые ~5 секунд мост пробует восстановить подключение к системным сессиям.
 */
class SystemMediaBridge(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs = appContext.getSharedPreferences(FALLBACK_PREFS, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionManager =
        appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    /** Компонент вашего NotificationListenerService. Если null — ищется автоматически по пакету. */
    var listenerComponent: ComponentName? = null

    private val _state = MutableStateFlow(NowPlayingState("", "", false, 0L, 0L))
    val state: StateFlow<NowPlayingState> = _state.asStateFlow()

    private var controllers: List<MediaController> = emptyList()
    private var active: MediaController? = null
    private var listenerRegistered = false
    private var permissionOk = false
    private var pollJob: Job? = null
    private val likedKeys = HashSet<String>()
    private val lyricsCache = LruCache<String, List<Pair<Long, String>>>(64)

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) = refresh()
        override fun onSessionDestroyed() = connect()
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> onSessions(list) }

    init {
        prefs.getStringSet(KEY_LIKED, emptySet())?.let { likedKeys.addAll(it) }
        connect()
        refresh()
        startPolling()
    }

    // ── подключение ──────────────────────────────────────────────────────────

    private fun findListenerComponent(): ComponentName? {
        listenerComponent?.let { return it }
        val flat = Settings.Secure.getString(appContext.contentResolver, "enabled_notification_listeners")
            ?: return null
        return flat.split(":")
            .mapNotNull { ComponentName.unflattenFromString(it) }
            .firstOrNull { it.packageName == appContext.packageName }
    }

    /** Можно вызвать после выдачи доступа к уведомлениям, чтобы подключиться немедленно. */
    fun reconnect() = connect()

    private fun connect() {
        val mgr = sessionManager
        val component = findListenerComponent()
        if (mgr == null || component == null) {
            permissionOk = false
            return
        }
        try {
            if (listenerRegistered) {
                try { mgr.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
                listenerRegistered = false
            }
            mgr.addOnActiveSessionsChangedListener(sessionsListener, component, mainHandler)
            listenerRegistered = true
            permissionOk = true
            onSessions(mgr.getActiveSessions(component))
        } catch (_: SecurityException) {
            permissionOk = false
            listenerRegistered = false
            onSessions(emptyList())
        } catch (_: Exception) {
            permissionOk = false
        }
    }

    private fun onSessions(list: List<MediaController>?) {
        controllers.forEach { c -> try { c.unregisterCallback(controllerCallback) } catch (_: Exception) {} }
        controllers = list.orEmpty()
        controllers.forEach { c -> try { c.registerCallback(controllerCallback, mainHandler) } catch (_: Exception) {} }
        refresh()
    }

    // ── состояние ────────────────────────────────────────────────────────────

    private fun refresh() {
        val c = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: controllers.firstOrNull { it.metadata != null }
        active = c
        if (c == null) {
            _state.value = readFallback()
            return
        }
        val md = c.metadata
        val ps = c.playbackState
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val duration = (md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).coerceAtLeast(0L)
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val playing = ps?.state == PlaybackState.STATE_PLAYING || ps?.state == PlaybackState.STATE_BUFFERING
        _state.value = NowPlayingState(
            title = title,
            artist = artist,
            isPlaying = playing,
            positionMs = computePosition(ps, duration),
            durationMs = duration,
            albumArt = art,
            isLiked = likedKeys.contains(trackKey(title, artist)),
            nextTrackHint = nextHint(c, ps)
        )
    }

    private fun computePosition(ps: PlaybackState?, duration: Long): Long {
        if (ps == null) return 0L
        var p = ps.position
        if (p < 0L) p = 0L
        if (ps.state == PlaybackState.STATE_PLAYING) {
            val delta = SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime
            p += (delta * ps.playbackSpeed).toLong()
        }
        return if (duration > 0L) p.coerceIn(0L, duration) else p.coerceAtLeast(0L)
    }

    private fun nextHint(c: MediaController, ps: PlaybackState?): String {
        val queue = try { c.queue } catch (_: Exception) { null } ?: return ""
        val activeId = ps?.activeQueueItemId ?: return ""
        val idx = queue.indexOfFirst { it.queueId == activeId }
        if (idx < 0) return ""
        val d = queue.getOrNull(idx + 1)?.description ?: return ""
        val t = d.title?.toString().orEmpty()
        val s = d.subtitle?.toString().orEmpty()
        return when {
            t.isBlank() -> ""
            s.isBlank() -> t
            else -> "$t — $s"
        }
    }

    private fun readFallback(): NowPlayingState {
        val title = prefs.getString(KEY_TITLE, "") ?: ""
        val artist = prefs.getString(KEY_ARTIST, "") ?: ""
        if (title.isBlank()) return NowPlayingState("", "", false, 0L, 0L)
        val playing = prefs.getBoolean(KEY_PLAYING, false)
        val duration = prefs.getLong(KEY_DURATION, 0L).coerceAtLeast(0L)
        var pos = prefs.getLong(KEY_POSITION, 0L).coerceAtLeast(0L)
        val ts = prefs.getLong(KEY_TIMESTAMP, 0L)
        if (playing && ts > 0L) pos += (System.currentTimeMillis() - ts).coerceAtLeast(0L)
        if (duration > 0L) pos = pos.coerceIn(0L, duration)
        return NowPlayingState(
            title = title,
            artist = artist,
            isPlaying = playing,
            positionMs = pos,
            durationMs = duration,
            albumArt = null,
            isLiked = likedKeys.contains(trackKey(title, artist)),
            nextTrackHint = ""
        )
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var ticks = 0
            while (isActive) {
                delay(300L)
                ticks++
                val c = active
                if (c != null) {
                    val s = _state.value
                    if (s.isPlaying) {
                        _state.value = s.copy(positionMs = computePosition(c.playbackState, s.durationMs))
                    }
                } else {
                    val fb = readFallback()
                    if (fb != _state.value) _state.value = fb
                    if (!permissionOk && ticks % 16 == 0) connect()
                }
            }
        }
    }

    // ── управление ───────────────────────────────────────────────────────────

    fun togglePlayPause() {
        val c = active
        if (c != null) {
            val controls = c.transportControls
            if (_state.value.isPlaying) controls.pause() else controls.play()
            _state.update { it.copy(isPlaying = !it.isPlaying) }
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        }
    }

    fun skipNext() {
        val c = active
        if (c != null) {
            c.transportControls.skipToNext()
            _state.update { it.copy(positionMs = 0L) }
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        }
    }

    fun skipPrevious() {
        val c = active
        if (c != null) {
            c.transportControls.skipToPrevious()
            _state.update { it.copy(positionMs = 0L) }
        } else {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
    }

    fun seekTo(positionMs: Long) {
        val c = active ?: return
        val target = positionMs.coerceAtLeast(0L).let {
            val d = _state.value.durationMs
            if (d > 0L) it.coerceAtMost(d) else it
        }
        c.transportControls.seekTo(target)
        _state.update { it.copy(positionMs = target) }
    }

    /**
     * Большинство плееров не дают «лайкнуть» через стандартные transportControls, поэтому:
     * 1) пробуем найти custom action плеера (like / heart / favorite / thumb …),
     * 2) в любом случае сохраняем локальную отметку, чтобы UI отражал выбор.
     */
    fun toggleLike() {
        val s = _state.value
        if (s.title.isBlank()) return
        val key = trackKey(s.title, s.artist)
        val nowLiked = !s.isLiked
        if (nowLiked) likedKeys.add(key) else likedKeys.remove(key)
        prefs.edit().putStringSet(KEY_LIKED, HashSet(likedKeys)).apply()
        sendCustomActionContaining(listOf("like", "heart", "favor", "love", "thumb", "save"))
        _state.update { it.copy(isLiked = nowLiked) }
    }

    /** Попытка переключить перемешивание через custom action плеера. Возвращает true, если найдено. */
    fun toggleShuffle(): Boolean = sendCustomActionContaining(listOf("shuffle"))

    /** Попытка переключить повтор через custom action плеера. Возвращает true, если найдено. */
    fun toggleRepeat(): Boolean = sendCustomActionContaining(listOf("repeat", "loop"))

    private fun sendCustomActionContaining(words: List<String>): Boolean {
        val c = active ?: return false
        val actions = c.playbackState?.customActions ?: return false
        val match = actions.firstOrNull { a ->
            val label = (a.name?.toString() ?: "").lowercase()
            val id = (a.action ?: "").lowercase()
            words.any { label.contains(it) || id.contains(it) }
        } ?: return false
        return try {
            c.transportControls.sendCustomAction(match, null)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun dispatchMediaKey(code: Int) {
        val am = audioManager ?: return
        try {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        } catch (_: Exception) {
        }
    }

    fun release() {
        pollJob?.cancel()
        controllers.forEach { c -> try { c.unregisterCallback(controllerCallback) } catch (_: Exception) {} }
        controllers = emptyList()
        if (listenerRegistered) {
            try { sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
            listenerRegistered = false
        }
        scope.cancel()
    }

    // ── тексты песен (lrclib.net) ────────────────────────────────────────────

    /**
     * Возвращает список (таймкод в мс, строка). Для несинхронизированного текста таймкод = -1.
     * Пустой список — текст не найден или нет сети. Результаты кэшируются в памяти.
     */
    suspend fun fetchLyrics(artist: String, title: String): List<Pair<Long, String>> =
        withContext(Dispatchers.IO) {
            val a = artist.trim()
            val t = title.trim()
            if (t.isEmpty()) return@withContext emptyList<Pair<Long, String>>()
            val key = "${a.lowercase()}|${t.lowercase()}"
            lyricsCache.get(key)?.let { return@withContext it }

            val resolved = try {
                com.jarvis.app.island.LyricsRepository.resolve(a, t, _state.value.durationMs)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
            val result = resolved?.lyrics?.lines
                ?.map { line -> (if (resolved.lyrics.virtual) -1L else line.timeMs) to line.text }
                .orEmpty()
            if (result.isNotEmpty()) lyricsCache.put(key, result)
            result
        }
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun httpGet(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", "birfort/3.3.1 (com.jarvis.app)")
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode != HttpURLConnection.HTTP_OK) null
            else conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key, "")

    private fun parseLyricsObject(obj: JSONObject): List<Pair<Long, String>> {
        val synced = obj.str("syncedLyrics")
        if (synced.isNotBlank()) {
            val parsed = parseSynced(synced)
            if (parsed.isNotEmpty()) return parsed
        }
        val plain = obj.str("plainLyrics")
        if (plain.isNotBlank()) {
            return plain.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { -1L to it }
        }
        return emptyList()
    }

    private fun parseSynced(raw: String): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>()
        for (line in raw.lines()) {
            val matches = TIME_TAG.findAll(line).toList()
            if (matches.isEmpty()) continue
            val text = line.substring(matches.last().range.last + 1).trim()
            for (m in matches) {
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val ms = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100L
                    2 -> frac.toLong() * 10L
                    else -> frac.take(3).toLong()
                }
                out.add((min * 60_000L + sec * 1_000L + ms) to text)
            }
        }
        return out.sortedBy { it.first }
    }

    private fun trackKey(title: String, artist: String) = "${artist.lowercase()}|${title.lowercase()}"

    companion object {
        const val FALLBACK_PREFS = "jarvis_now_playing"
        private const val KEY_TITLE = "title"
        private const val KEY_ARTIST = "artist"
        private const val KEY_PLAYING = "is_playing"
        private const val KEY_POSITION = "position_ms"
        private const val KEY_DURATION = "duration_ms"
        private const val KEY_TIMESTAMP = "timestamp_ms"
        private const val KEY_LIKED = "liked_tracks"
        private val TIME_TAG = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")

        /**
         * Вызывайте из существующего NotificationListener при каждом обновлении медиа-уведомления,
         * чтобы мост мог работать, даже если доступ к MediaSessionManager временно недоступен.
         */
        fun saveFallback(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
            positionMs: Long = 0L,
            durationMs: Long = 0L
        ) {
            context.applicationContext
                .getSharedPreferences(FALLBACK_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TITLE, title)
                .putString(KEY_ARTIST, artist)
                .putBoolean(KEY_PLAYING, isPlaying)
                .putLong(KEY_POSITION, positionMs)
                .putLong(KEY_DURATION, durationMs)
                .putLong(KEY_TIMESTAMP, System.currentTimeMillis())
                .apply()
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Общие утилиты UI
// ─────────────────────────────────────────────────────────────────────────────

private val DotifyGray = Color(0xFFA0A0AB)
private val DotifyDark = Color(0xFF08080D)

private fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

private enum class Glyph { Play, Pause, Next, Prev, Heart, HeartOutline, Close, Repeat, Shuffle, Sparkle }

/** Иконки рисуются на Canvas, чтобы не зависеть от material-icons-extended. */
@Composable
private fun GlyphIcon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        fun fill(path: Path) {
            drawPath(path, tint)
            drawPath(path, tint, style = Stroke(width = w * 0.08f, join = StrokeJoin.Round))
        }

        fun tri(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            fill(Path().apply {
                moveTo(w * x1, h * y1); lineTo(w * x2, h * y2); lineTo(w * x3, h * y3); close()
            })
        }

        when (glyph) {
            Glyph.Play -> tri(.30f, .18f, .80f, .50f, .30f, .82f)
            Glyph.Pause -> {
                drawRoundRect(tint, Offset(w * .26f, h * .20f), Size(w * .18f, h * .60f), CornerRadius(w * .05f))
                drawRoundRect(tint, Offset(w * .56f, h * .20f), Size(w * .18f, h * .60f), CornerRadius(w * .05f))
            }
            Glyph.Next -> {
                tri(.20f, .22f, .66f, .50f, .20f, .78f)
                drawRoundRect(tint, Offset(w * .70f, h * .22f), Size(w * .10f, h * .56f), CornerRadius(w * .04f))
            }
            Glyph.Prev -> {
                tri(.80f, .22f, .34f, .50f, .80f, .78f)
                drawRoundRect(tint, Offset(w * .20f, h * .22f), Size(w * .10f, h * .56f), CornerRadius(w * .04f))
            }
            Glyph.Heart, Glyph.HeartOutline -> {
                val p = Path().apply {
                    moveTo(w * .5f, h * .84f)
                    cubicTo(w * .12f, h * .58f, w * .06f, h * .32f, w * .24f, h * .22f)
                    cubicTo(w * .38f, h * .14f, w * .5f, h * .26f, w * .5f, h * .34f)
                    cubicTo(w * .5f, h * .26f, w * .62f, h * .14f, w * .76f, h * .22f)
                    cubicTo(w * .94f, h * .32f, w * .88f, h * .58f, w * .5f, h * .84f)
                    close()
                }
                if (glyph == Glyph.Heart) fill(p) else drawPath(p, tint, style = stroke)
            }
            Glyph.Close -> {
                drawLine(tint, Offset(w * .26f, h * .26f), Offset(w * .74f, h * .74f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * .74f, h * .26f), Offset(w * .26f, h * .74f), stroke.width, StrokeCap.Round)
            }
            Glyph.Repeat -> {
                val top = Path().apply {
                    moveTo(w * .18f, h * .55f); lineTo(w * .18f, h * .42f)
                    quadraticBezierTo(w * .18f, h * .30f, w * .30f, h * .30f)
                    lineTo(w * .68f, h * .30f)
                }
                val bottom = Path().apply {
                    moveTo(w * .82f, h * .45f); lineTo(w * .82f, h * .58f)
                    quadraticBezierTo(w * .82f, h * .70f, w * .70f, h * .70f)
                    lineTo(w * .32f, h * .70f)
                }
                drawPath(top, tint, style = stroke)
                drawPath(bottom, tint, style = stroke)
                tri(.68f, .18f, .88f, .30f, .68f, .42f)
                tri(.32f, .58f, .12f, .70f, .32f, .82f)
            }
            Glyph.Shuffle -> {
                val a = Path().apply {
                    moveTo(w * .10f, h * .30f)
                    cubicTo(w * .45f, h * .30f, w * .50f, h * .70f, w * .76f, h * .70f)
                }
                val b = Path().apply {
                    moveTo(w * .10f, h * .70f)
                    cubicTo(w * .45f, h * .70f, w * .50f, h * .30f, w * .76f, h * .30f)
                }
                drawPath(a, tint, style = stroke)
                drawPath(b, tint, style = stroke)
                tri(.74f, .56f, .92f, .70f, .74f, .84f)
                tri(.74f, .16f, .92f, .30f, .74f, .44f)
            }
            Glyph.Sparkle -> {
                fill(Path().apply {
                    moveTo(w * .5f, h * .10f)
                    quadraticBezierTo(w * .5f, h * .5f, w * .9f, h * .5f)
                    quadraticBezierTo(w * .5f, h * .5f, w * .5f, h * .9f)
                    quadraticBezierTo(w * .5f, h * .5f, w * .1f, h * .5f)
                    quadraticBezierTo(w * .5f, h * .5f, w * .5f, h * .10f)
                    close()
                })
            }
        }
    }
}

@Composable
private fun GlyphButton(
    glyph: Glyph,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 40.dp,
    iconSize: Dp = 22.dp
) {
    Box(
        modifier = modifier
            .size(buttonSize)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        GlyphIcon(glyph, tint, Modifier.size(iconSize))
    }
}

@Composable
private fun LikeGlyphButton(
    liked: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 40.dp,
    iconSize: Dp = 22.dp
) {
    val scale by animateFloatAsState(
        targetValue = if (liked) 1.12f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "likeScale"
    )
    Box(
        modifier = modifier
            .size(buttonSize)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        GlyphIcon(
            glyph = if (liked) Glyph.Heart else Glyph.HeartOutline,
            tint = if (liked) accent else Color.White.copy(alpha = 0.85f),
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer { scaleX = scale; scaleY = scale }
        )
    }
}

/** Угол вращения, который «замирает» на паузе и продолжается с того же места. */
@Composable
private fun rememberSpinAngle(playing: Boolean, periodMs: Int = 9000): Float {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(playing) {
        if (playing) {
            while (true) {
                val start = angle.value % 360f
                angle.snapTo(start)
                angle.animateTo(
                    targetValue = start + 360f,
                    animationSpec = tween(
                        durationMillis = (periodMs * (360f / 360f)).toInt(),
                        easing = LinearEasing
                    )
                )
            }
        }
    }
    return angle.value
}

private fun DrawScope.drawNeonVinyl(accent: Color) {
    val r = size.minDimension / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    drawCircle(Color(0xFF09090E), r, c)
    drawCircle(accent.copy(alpha = 0.95f), r * 0.97f, c, style = Stroke(width = r * 0.06f))
    for (i in 1..4) {
        drawCircle(Color.White.copy(alpha = 0.07f), r * (0.40f + i * 0.11f), c, style = Stroke(width = r * 0.012f))
    }
    val arcR = r * 0.72f
    drawArc(
        color = accent.copy(alpha = 0.55f), startAngle = 200f, sweepAngle = 55f, useCenter = false,
        topLeft = Offset(c.x - arcR, c.y - arcR), size = Size(arcR * 2, arcR * 2),
        style = Stroke(width = r * 0.08f, cap = StrokeCap.Round)
    )
    drawArc(
        color = Color.White.copy(alpha = 0.18f), startAngle = 20f, sweepAngle = 40f, useCenter = false,
        topLeft = Offset(c.x - arcR, c.y - arcR), size = Size(arcR * 2, arcR * 2),
        style = Stroke(width = r * 0.06f, cap = StrokeCap.Round)
    )
    drawCircle(accent, r * 0.28f, c)
    drawCircle(Color(0xFF09090E), r * 0.07f, c)
}

@Composable
private fun SpinningDisc(
    art: Bitmap?,
    playing: Boolean,
    accent: Color,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val angle = rememberSpinAngle(playing)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (art != null) {
            Image(
                bitmap = art.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .rotate(angle)
                    .clip(CircleShape)
                    .border(1.5.dp, accent.copy(alpha = 0.8f), CircleShape)
            )
            Box(
                Modifier
                    .size(size * 0.16f)
                    .clip(CircleShape)
                    .background(DotifyDark)
            )
        } else {
            Canvas(Modifier.fillMaxSize().rotate(angle)) { drawNeonVinyl(accent) }
        }
    }
}

private fun Modifier.glassPanel(shape: RoundedCornerShape, fillAlpha: Float, borderAlpha: Float = 0.14f): Modifier =
    this
        .clip(shape)
        .background(Color.White.copy(alpha = fillAlpha))
        .border(1.dp, Color.White.copy(alpha = borderAlpha), shape)

// ─────────────────────────────────────────────────────────────────────────────
// 3. Мини-плеер «пилюля»
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun GlassMiniPlayerPill(
    state: NowPlayingState,
    accentColor: Color,
    glassBg: Color,
    borderColor: Color,
    onTogglePlay: () -> Unit,
    onToggleLike: () -> Unit,
    onExpandClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = state.title.isNotBlank() &&
            (state.isPlaying || state.nextTrackHint.isNotBlank() || state.positionMs > 0L)

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(250)) + slideInVertically(tween(300)) { it / 2 } + scaleIn(tween(300), initialScale = 0.92f),
        exit = fadeOut(tween(200)) + slideOutVertically(tween(250)) { it / 2 } + scaleOut(tween(250), targetScale = 0.92f)
    ) {
        val shape = RoundedCornerShape(22.dp)
        val progress = if (state.durationMs > 0L)
            (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(shape)
                .background(glassBg)
                .background(Brush.horizontalGradient(listOf(accentColor.copy(alpha = 0.12f), Color.Transparent)))
                .drawBehind {
                    drawRect(
                        color = accentColor.copy(alpha = 0.9f),
                        topLeft = Offset(0f, size.height - 2.dp.toPx()),
                        size = Size(size.width * progress, 2.dp.toPx())
                    )
                }
                .border(1.dp, borderColor, shape)
                .clickable(onClick = onExpandClick)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpinningDisc(art = state.albumArt, playing = state.isPlaying, accent = accentColor, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = state.title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = state.artist,
                    color = DotifyGray,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            LikeGlyphButton(liked = state.isLiked, accent = accentColor, onClick = onToggleLike)
            Spacer(Modifier.width(2.dp))
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .clickable(onClick = onTogglePlay),
                contentAlignment = Alignment.Center
            ) {
                GlyphIcon(if (state.isPlaying) Glyph.Pause else Glyph.Play, Color.White, Modifier.size(22.dp))
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 4. Полноэкранный плеер + 90 Гц побуквенное караоке + 7 стилей ползунка
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DotifyNowPlayingSheet(
    state: NowPlayingState,
    bridge: SystemMediaBridge,
    accentColor: Color,
    theme: ThemeController? = null,
    isPro: Boolean = false,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val playerStyle by (theme?.playerStyle ?: remember { kotlinx.coroutines.flow.MutableStateFlow(0) }).collectAsState()
    val playerBgStyle by (theme?.playerBgStyle ?: remember { kotlinx.coroutines.flow.MutableStateFlow(0) }).collectAsState()
    val seekBarStyle by (theme?.seekBarStyle ?: remember { kotlinx.coroutines.flow.MutableStateFlow(5) }).collectAsState()
    val coverInCover by (theme?.coverInCover ?: remember { kotlinx.coroutines.flow.MutableStateFlow(true) }).collectAsState()
    val ecoMode by (theme?.ecoMode ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsState()

    var showLyrics by remember { mutableStateOf(false) }
    var glassEffect by remember { mutableStateOf(true) }
    var repeatOn by remember { mutableStateOf(false) }
    var shuffleOn by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var lyrics by remember { mutableStateOf<List<Pair<Long, String>>>(emptyList()) }
    var lyricsLoading by remember { mutableStateOf(false) }

    LaunchedEffect(state.title, state.artist, showLyrics) {
        if (showLyrics && state.title.isNotBlank()) {
            lyricsLoading = true
            lyrics = emptyList()
            lyrics = bridge.fetchLyrics(state.artist, state.title)
            lyricsLoading = false
        }
    }

    fun close() {
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    val duration = state.durationMs

    var smoothPositionMs by remember(state.positionMs, state.isPlaying, scrub) {
        mutableLongStateOf(state.positionMs)
    }
    LaunchedEffect(state.positionMs, state.isPlaying, scrub) {
        smoothPositionMs = state.positionMs
        if (state.isPlaying && scrub == null && duration > 0L) {
            var startNanos = -1L
            while (true) {
                withFrameNanos { now ->
                    if (startNanos < 0L) startNanos = now
                    val next = state.positionMs + (now - startNanos) / 1_000_000L
                    smoothPositionMs = next.coerceAtMost(duration)
                }
            }
        }
    }

    val effectivePos = scrub?.let { (it * duration).toLong() } ?: smoothPositionMs
    val shownProgress = if (duration > 0L) (effectivePos.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val panelAlpha = if (glassEffect) 0.11f else 0.06f

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DotifyDark,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = null,
        windowInsets = WindowInsets(0, 0, 0, 0)
    ) {
        Box(Modifier.fillMaxWidth().fillMaxHeight()) {
            val topGradAlpha = when (playerBgStyle) {
                1 -> 0.06f
                2 -> 0.52f
                4 -> 0.65f
                else -> if (glassEffect) 0.38f else 0.20f
            }
            val bottomGradColor = if (playerBgStyle == 4) lerp(DotifyDark, accentColor, 0.24f) else DotifyDark
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(accentColor.copy(alpha = topGradAlpha), DotifyDark, bottomGradColor)
                        )
                    )
            )
            val showBgArt = glassEffect && state.albumArt != null && playerBgStyle != 1 && playerBgStyle != 4
            if (showBgArt && state.albumArt != null) {
                val bgAlpha = if (playerBgStyle == 3) 0.42f else 0.26f
                Image(
                    bitmap = state.albumArt.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .alpha(bgAlpha)
                        .then(if (!ecoMode) Modifier.blur(24.dp) else Modifier)
                )
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlyphButton(Glyph.Down, Color.White.copy(alpha = 0.85f), onClick = ::close, buttonSize = 40.dp, iconSize = 22.dp)
                    if (showLyrics && coverInCover && isPro && state.title.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.10f))
                                .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(50))
                                .clickable { showLyrics = false }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (state.albumArt != null) {
                                Image(
                                    bitmap = state.albumArt.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(26.dp).clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(state.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(state.artist, color = Color.White.copy(alpha = 0.65f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(accentColor))
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    if (state.isPlaying) "Сейчас играет" else "На паузе",
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                    Spacer(Modifier.size(40.dp))
                }

                Spacer(Modifier.height(16.dp))

                val cardShape = if (playerStyle == 2) RoundedCornerShape(28.dp) else RoundedCornerShape(24.dp)
                val cardAspect = if (playerStyle == 2 && !showLyrics) 0.92f else 1f
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(cardAspect)
                        .shadow(24.dp, cardShape, clip = false, ambientColor = accentColor.copy(alpha = 0.35f))
                        .clip(cardShape)
                        .border(1.dp, Color.White.copy(alpha = 0.15f), cardShape)
                ) {
                    if (showLyrics) {
                        LyricsPanel(
                            lyrics = lyrics,
                            loading = lyricsLoading,
                            positionProvider = { effectivePos },
                            accent = accentColor,
                            onSeek = { bridge.seekTo(it) }
                        )
                    } else {
                        when (playerStyle) {
                            1 -> {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background(Brush.radialGradient(listOf(accentColor.copy(alpha = 0.30f), Color(0xFF0A0A10)))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    SpinningDisc(art = state.albumArt, playing = state.isPlaying, accent = accentColor, size = 230.dp)
                                }
                            }
                            else -> CoverArt(state = state, accent = accentColor)
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = state.title.ifBlank { "Ничего не играет" },
                        color = Color.White,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = state.artist,
                        color = DotifyGray,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (state.nextTrackHint.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Далее: ${state.nextTrackHint}",
                            color = DotifyGray.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                CustomSeekBar(
                    style = seekBarStyle,
                    seed = (state.title + state.artist).hashCode(),
                    progress = shownProgress,
                    isPlaying = state.isPlaying && !ecoMode,
                    accent = accentColor,
                    enabled = duration > 0L,
                    onScrubChange = { scrub = it },
                    onSeekCommit = { f -> if (duration > 0L) bridge.seekTo((f * duration).toLong()) },
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                )
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(effectivePos), color = DotifyGray, fontSize = 12.sp)
                    Text(formatTime(duration), color = DotifyGray, fontSize = 12.sp)
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    Modifier
                        .fillMaxWidth()
                        .glassPanel(RoundedCornerShape(40.dp), panelAlpha)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlyphButton(
                        Glyph.Repeat,
                        if (repeatOn) accentColor else Color.White.copy(alpha = 0.75f),
                        onClick = { repeatOn = !repeatOn; bridge.toggleRepeat() },
                        buttonSize = 46.dp, iconSize = 24.dp
                    )
                    GlyphButton(Glyph.Prev, Color.White, onClick = { bridge.skipPrevious() }, buttonSize = 52.dp, iconSize = 28.dp)
                    Box(
                        Modifier
                            .size(66.dp)
                            .shadow(18.dp, CircleShape, clip = false, ambientColor = accentColor, spotColor = accentColor)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable { bridge.togglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        GlyphIcon(
                            if (state.isPlaying) Glyph.Pause else Glyph.Play,
                            Color(0xFF0B0B10),
                            Modifier.size(32.dp)
                        )
                    }
                    GlyphButton(Glyph.Next, Color.White, onClick = { bridge.skipNext() }, buttonSize = 52.dp, iconSize = 28.dp)
                    GlyphButton(
                        Glyph.Shuffle,
                        if (shuffleOn) accentColor else Color.White.copy(alpha = 0.75f),
                        onClick = { shuffleOn = !shuffleOn; bridge.toggleShuffle() },
                        buttonSize = 46.dp, iconSize = 24.dp
                    )
                }

                Spacer(Modifier.height(14.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionPill(
                        label = "Лайк",
                        active = state.isLiked,
                        accent = accentColor,
                        modifier = Modifier.weight(1f),
                        onClick = { bridge.toggleLike() }
                    ) { tint ->
                        GlyphIcon(if (state.isLiked) Glyph.Heart else Glyph.HeartOutline, tint, Modifier.size(18.dp))
                    }
                    ActionPill(
                        label = "Текст",
                        active = showLyrics,
                        accent = accentColor,
                        modifier = Modifier.weight(1f),
                        onClick = { showLyrics = !showLyrics }
                    ) { tint ->
                        Text("T", color = tint, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    ActionPill(
                        label = "Стекло",
                        active = glassEffect,
                        accent = accentColor,
                        modifier = Modifier.weight(1f),
                        onClick = { glassEffect = !glassEffect }
                    ) { tint ->
                        GlyphIcon(Glyph.Sparkle, tint, Modifier.size(18.dp))
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ActionPill(
    label: String,
    active: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val shape = RoundedCornerShape(50)
    val tint by animateColorAsState(if (active) accent else Color.White.copy(alpha = 0.85f), label = "pillTint")
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .background(if (active) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f))
            .border(1.dp, if (active) accent.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.14f), shape)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon(tint)
        Spacer(Modifier.width(6.dp))
        Text(label, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun CoverArt(state: NowPlayingState, accent: Color) {
    val art = state.albumArt
    if (art != null) {
        Image(
            bitmap = art.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    } else {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.45f), Color(0xFF101018)),
                        radius = 700f
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            SpinningDisc(art = null, playing = state.isPlaying, accent = accent, size = 190.dp)
        }
    }
}

@Composable
private fun LyricsPanel(
    lyrics: List<Pair<Long, String>>,
    loading: Boolean,
    positionProvider: () -> Long,
    accent: Color,
    onSeek: (Long) -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.36f), Color(0xFF0A0A10)))),
        contentAlignment = Alignment.Center
    ) {
        when {
            loading -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(32.dp))
            lyrics.isEmpty() -> Text(
                "Текст не найден",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )
            else -> {
                val synced = remember(lyrics) { lyrics.first().first >= 0L }
                val currentIndex by remember(lyrics, synced) {
                    derivedStateOf {
                        if (synced) lyrics.indexOfLast { it.first <= positionProvider() + 140L } else -1
                    }
                }
                val listState = rememberLazyListState()
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val pad = (maxHeight / 2 - 26.dp).coerceAtLeast(0.dp)
                    LaunchedEffect(currentIndex) {
                        if (synced && currentIndex >= 0) {
                            listState.animateScrollToItem(currentIndex)
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = pad, bottom = pad)
                    ) {
                        itemsIndexed(lyrics) { index, line ->
                            val isCurrent = synced && index == currentIndex
                            val rawText = line.second.ifBlank { "♪" }
                            if (isCurrent) {
                                val nextStart = lyrics.getOrNull(index + 1)?.first ?: (line.first + 3500L)
                                val lineDur = (nextStart - line.first).coerceIn(500L, 9000L)
                                val litChars by remember(line.first, lineDur, rawText.length) {
                                    derivedStateOf {
                                        val frac = ((positionProvider() - line.first).toFloat() / lineDur.toFloat()).coerceIn(0f, 1f)
                                        (frac * rawText.length).toInt().coerceIn(0, rawText.length)
                                    }
                                }
                                val styledLine = remember(rawText, litChars, accent) {
                                    buildAnnotatedString {
                                        if (litChars > 0) {
                                            withStyle(
                                                SpanStyle(
                                                    color = Color.White,
                                                    shadow = Shadow(accent.copy(alpha = 0.85f), Offset.Zero, 18f)
                                                )
                                            ) {
                                                append(rawText.substring(0, litChars))
                                            }
                                        }
                                        if (litChars < rawText.length) {
                                            withStyle(SpanStyle(color = Color.White.copy(alpha = 0.42f))) {
                                                append(rawText.substring(litChars))
                                            }
                                        }
                                    }
                                }
                                Text(
                                    text = styledLine,
                                    fontSize = 23.sp,
                                    lineHeight = 29.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = synced) { onSeek(line.first) }
                                        .padding(vertical = 8.dp)
                                )
                            } else {
                                val lineAlpha = when {
                                    !synced -> 0.88f
                                    index < currentIndex -> 0.34f
                                    else -> 0.50f
                                }
                                Text(
                                    text = rawText,
                                    color = Color.White.copy(alpha = lineAlpha),
                                    fontSize = 20.sp,
                                    lineHeight = 26.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = synced) { onSeek(line.first) }
                                        .padding(vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomSeekBar(
    style: Int,
    seed: Int,
    progress: Float,
    isPlaying: Boolean,
    accent: Color,
    enabled: Boolean,
    onScrubChange: (Float?) -> Unit,
    onSeekCommit: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val barCount = 42
    val heights = remember(seed) {
        val rnd = Random(seed.toLong())
        FloatArray(barCount) { i ->
            val envelope = 0.72f + 0.28f * sin(i * 0.38f + (seed and 7)).toFloat()
            (envelope * (0.30f + 0.70f * rnd.nextFloat())).coerceIn(0.16f, 1f)
        }
    }
    val wavePhase = if (isPlaying && (style == 3 || style == 5 || style == 6)) {
        rememberInfiniteTransition(label = "waveLoop").animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
            label = "phase"
        ).value
    } else 0f

    var widthPx by remember { mutableFloatStateOf(1f) }
    var lastFraction by remember { mutableFloatStateOf(0f) }
    val currentOnScrub by rememberUpdatedState(onScrubChange)
    val currentOnCommit by rememberUpdatedState(onSeekCommit)
    val currentEnabled by rememberUpdatedState(enabled)

    fun fraction(x: Float) = (x / widthPx).coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1).toFloat() }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (!currentEnabled) return@detectTapGestures
                    currentOnCommit(fraction(offset.x))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        if (!currentEnabled) return@detectHorizontalDragGestures
                        lastFraction = fraction(offset.x)
                        currentOnScrub(lastFraction)
                    },
                    onHorizontalDrag = { change, _ ->
                        if (!currentEnabled) return@detectHorizontalDragGestures
                        change.consume()
                        lastFraction = fraction(change.position.x)
                        currentOnScrub(lastFraction)
                    },
                    onDragEnd = {
                        if (!currentEnabled) return@detectHorizontalDragGestures
                        currentOnCommit(lastFraction)
                        currentOnScrub(null)
                    },
                    onDragCancel = { currentOnScrub(null) }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val cy = h / 2f
        val px = (w * progress).coerceIn(0f, w)
        val inactiveColor = Color.White.copy(alpha = 0.22f)

        when (style) {
            0 -> {
                val stroke = 4.dp.toPx()
                drawLine(inactiveColor, Offset(0f, cy), Offset(w, cy), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(accent, Offset(0f, cy), Offset(px, cy), strokeWidth = stroke, cap = StrokeCap.Round)
                drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(px, cy))
            }
            1 -> {
                val stroke = 2.dp.toPx()
                drawLine(inactiveColor, Offset(0f, cy), Offset(w, cy), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(accent, Offset(0f, cy), Offset(px, cy), strokeWidth = stroke, cap = StrokeCap.Round)
                drawCircle(accent, radius = 5.dp.toPx(), center = Offset(px, cy))
            }
            2 -> {
                val stroke = 4.dp.toPx()
                drawLine(inactiveColor, Offset(0f, cy), Offset(w, cy), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(accent, Offset(0f, cy), Offset(px, cy), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(px, cy - 11.dp.toPx()), Offset(px, cy + 11.dp.toPx()), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
            3, 6 -> {
                val stroke = 3.dp.toPx()
                drawLine(inactiveColor, Offset(px, cy), Offset(w, cy), strokeWidth = stroke, cap = StrokeCap.Round)
                val amp = if (style == 6) 5.dp.toPx() else 4.dp.toPx()
                val freq = 0.085f
                val step = 4f
                var x = 0f
                var prev = Offset(0f, cy + sin(wavePhase) * amp)
                while (x <= px) {
                    val y = cy + sin(x * freq + wavePhase) * amp
                    val cur = Offset(x, y)
                    drawLine(accent, prev, cur, strokeWidth = stroke, cap = StrokeCap.Round)
                    prev = cur
                    x += step
                }
                if (style == 6) {
                    drawLine(Color.White, Offset(px, cy - 10.dp.toPx()), Offset(px, cy + 10.dp.toPx()), strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
                } else {
                    drawCircle(Color.White, radius = 5.5.dp.toPx(), center = Offset(px, cy))
                }
            }
            4 -> {
                val stroke = 5.dp.toPx()
                drawLine(inactiveColor, Offset(0f, cy), Offset(w, cy), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                if (px > 1f) {
                    drawLine(
                        brush = Brush.horizontalGradient(listOf(accent.copy(alpha = 0.35f), accent, Color.White)),
                        start = Offset(0f, cy),
                        end = Offset(px, cy),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                }
                drawCircle(accent.copy(alpha = 0.35f), radius = 11.dp.toPx(), center = Offset(px, cy))
                drawCircle(Color.White, radius = 6.dp.toPx(), center = Offset(px, cy))
            }
            else -> {
                val gap = w / barCount
                val barW = (gap * 0.56f).coerceIn(2.dp.toPx(), 5.dp.toPx())
                val pulseScale = if (isPlaying) 0.92f + 0.10f * sin(wavePhase) else 1f
                for (i in 0 until barCount) {
                    val frac = (i + 0.5f) / barCount
                    val active = frac <= progress
                    val barH = (h * 0.85f * heights[i] * (if (active) pulseScale else 1f)).coerceAtLeast(4.dp.toPx())
                    val x = i * gap + (gap - barW) / 2f
                    drawRoundRect(
                        color = if (active) accent else inactiveColor,
                        topLeft = Offset(x, cy - barH / 2f),
                        size = Size(barW, barH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f)
                    )
                }
            }
        }
    }
}
// 5. Dynamic Island: музыка + голос Jarvis
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Компактная капсула. Позиционирование (под вырез камеры) — на стороне вызывающего:
 * например Modifier.statusBarsPadding().padding(top = 4.dp) и Alignment.TopCenter.
 */
@Composable
fun DynamicIslandMusicOverlay(
    state: NowPlayingState,
    accentColor: Color,
    isJarvisListening: Boolean,
    modifier: Modifier = Modifier
) {
    val show = state.isPlaying || isJarvisListening

    AnimatedVisibility(
        visible = show,
        modifier = modifier,
        enter = fadeIn(tween(250)) + expandHorizontally(tween(350), expandFrom = Alignment.CenterHorizontally) +
                scaleIn(tween(300), initialScale = 0.8f),
        exit = fadeOut(tween(200)) + shrinkHorizontally(tween(300), shrinkTowards = Alignment.CenterHorizontally) +
                scaleOut(tween(250), targetScale = 0.8f)
    ) {
        val transition = rememberInfiniteTransition(label = "island")
        val phase by transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
            label = "phase"
        )
        val pulse by transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1000, easing = FastOutSlowInEasing)),
            label = "pulse"
        )
        val borderBrush = Brush.linearGradient(
            colors = listOf(accentColor, Color(0xFF00E5FF), Color(0xFFFF2BD6), accentColor),
            start = Offset(phase * 400f - 200f, 0f),
            end = Offset(phase * 400f + 200f, 80f),
            tileMode = TileMode.Mirror
        )

        Row(
            modifier = Modifier
                .shadow(10.dp, CircleShape, clip = false, ambientColor = accentColor, spotColor = accentColor)
                .height(38.dp)
                .widthIn(min = 120.dp, max = 260.dp)
                .clip(CircleShape)
                .background(Color.Black)
                .border(1.5.dp, borderBrush, CircleShape)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isJarvisListening) {
                Canvas(Modifier.size(22.dp)) {
                    val r = size.minDimension / 2f
                    drawCircle(
                        color = accentColor.copy(alpha = (1f - pulse) * 0.8f),
                        radius = r * (0.45f + 0.55f * pulse),
                        style = Stroke(width = 2.dp.toPx())
                    )
                    drawCircle(accentColor, r * 0.42f)
                }
            } else {
                SpinningDisc(art = state.albumArt, playing = state.isPlaying, accent = accentColor, size = 24.dp)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isJarvisListening) "Jarvis слушает…" else state.title,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.width(10.dp))
            EqualizerBars(playing = state.isPlaying, accent = accentColor, modifier = Modifier.size(width = 22.dp, height = 16.dp))
        }
    }
}

@Composable
private fun EqualizerBars(playing: Boolean, accent: Color, modifier: Modifier = Modifier) {
    val barValues: List<Float> = if (playing) {
        val transition = rememberInfiniteTransition(label = "eq")
        val specs = listOf(420 to 0.30f, 560 to 0.55f, 380 to 0.20f, 640 to 0.45f, 480 to 0.35f)
        specs.mapIndexed { i, (duration, min) ->
            transition.animateFloat(
                initialValue = min, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(duration, easing = LinearOutSlowInEasing), RepeatMode.Reverse),
                label = "eq$i"
            ).value
        }
    } else {
        listOf(0.2f, 0.2f, 0.2f, 0.2f, 0.2f)
    }
    Canvas(modifier) {
        val n = barValues.size
        val barW = size.width / (n + (n - 1) * 0.6f)
        val gap = barW * 0.6f
        for (i in 0 until n) {
            val f = barValues[i]
            val barH = size.height * f
            drawRoundRect(
                color = lerp(accent, Color.White, 0.25f + 0.1f * i),
                topLeft = Offset(i * (barW + gap), size.height - barH),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}
