package com.jarvis.app.ui.dotify

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.KeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.jarvis.app.island.BirfortMediaListenerService
import com.jarvis.app.ui.LocalThemeController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import kotlin.math.abs

data class DotifyMediaState(
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false,
    val isLiked: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val packageName: String = "",
    val nextTrackHint: String = "",
    val art: android.graphics.Bitmap? = null,
    /** Названия треков очереди активной сессии (если плеер её отдаёт). */
    val queue: List<String> = emptyList(),
    val queueIndex: Int = -1,
    /** Полные элементы очереди (обложка, исполнитель, длительность) для шторки «Поиск / Плейлист». */
    val queueItems: List<QueueTrackUi> = emptyList(),
    val queueTitle: String = "",
    val repeatOn: Boolean = false,
    val shuffleOn: Boolean = false
)

data class QueueTrackUi(
    val queueId: Long,
    val title: String,
    val artist: String,
    val explicit: Boolean,
    val durationMs: Long,
    val art: android.graphics.Bitmap?,
    val isCurrent: Boolean
)

/**
 * Мост к системным медиасессиям. Единый источник правды для мини-плеера, острова и шторки «Сейчас играет».
 * Состояние общее для всех экземпляров (companion), поэтому уведомления из BirfortMediaListenerService
 * сразу доходят до UI. Живая сессия (MediaController) приоритетнее уведомления-фолбэка.
 */
class SystemMediaBridge(context: Context) {
    private val app = context.applicationContext
    private val sessionManager: MediaSessionManager? =
        app.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    private val listener = ComponentName(app, BirfortMediaListenerService::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val prefs = app.getSharedPreferences("dotify_likes", Context.MODE_PRIVATE)

    private var controller: MediaController? = null
    private var released = false
    private var speedVerifyRunnable: Runnable? = null

    val state: StateFlow<DotifyMediaState> = shared.asStateFlow()

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        attach(pick(list.orEmpty()))
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = pull()
        override fun onPlaybackStateChanged(state: PlaybackState?) = pull()
        override fun onQueueChanged(queue: MutableList<android.media.session.MediaSession.QueueItem>?) = pull()
        override fun onSessionDestroyed() = attach(pick(sessions()))
    }

    init {
        try {
            sessionManager?.addOnActiveSessionsChangedListener(sessionsChanged, listener, main)
        } catch (_: SecurityException) {
            // нет доступа к уведомлениям: работаем на фолбэке из уведомления
        } catch (_: Exception) {
        }
        attach(pick(sessions()))
        try { AudioFxEngine.init(app) } catch (_: Exception) {}
    }

    // ── локальные повтор / перемешивание ──
    private var endHandled = false
    private var shuffledIds: List<Long> = emptyList()

    private val ticker = object : Runnable {
        override fun run() {
            if (released) return
            try { checkTrackEnd() } catch (_: Exception) {}
            main.postDelayed(this, 500L)
        }
    }

    init {
        main.postDelayed(ticker, 500L)
    }

    private fun checkTrackEnd() {
        val st = shared.value
        if (!st.isPlaying || st.durationMs <= 0L) return
        val pos = currentPositionMs()
        if (pos < st.durationMs - 3000L) { endHandled = false; return }
        if (endHandled || pos < st.durationMs - 800L) return
        endHandled = true
        when {
            st.repeatOn -> seekTo(0L)
            st.shuffleOn -> skipRandom()
        }
    }

    private fun skipRandom(): Boolean {
        val c = controller ?: return false
        val items = shared.value.queueItems.filter { !it.isCurrent }
        if (items.isEmpty()) return false
        return try {
            c.transportControls.skipToQueueItem(items.random().queueId)
            true
        } catch (_: Exception) { false }
    }

    /** Повтор: локально (seekTo(0) в конце трека) + custom action источника, если он есть. */
    fun setRepeat(on: Boolean) {
        shared.value = shared.value.copy(repeatOn = on)
        endHandled = false
        sendCustomAction("repeat", "повтор", "loop")
    }

    /** Перемешивание: реальная перестановка локальной очереди + custom action источника. */
    fun setShuffle(on: Boolean) {
        shuffledIds = if (on) shared.value.queueItems.map { it.queueId }.shuffled() else emptyList()
        shared.value = shared.value.copy(shuffleOn = on)
        pull()
        sendCustomAction("shuffle", "перемеш", "random")
    }

    fun skipToQueueItem(queueId: Long): Boolean {
        val c = controller ?: return false
        return try { c.transportControls.skipToQueueItem(queueId); true } catch (_: Exception) { false }
    }

    /** true, если сейчас играет встроенный плеер Jarvis (его скорость ведёт сам ExoPlayer). */
    private fun builtInIsSource(): Boolean {
        val pkg = shared.value.packageName
        return pkg.isNotBlank() && pkg == app.packageName
    }

    /**
     * Заявляет ли активная сессия поддержку смены скорости (ACTION_SET_PLAYBACK_SPEED, API 29+).
     * null — неизвестно (нет сессии / старый Android): тогда решает проверка фактической скорости.
     */
    fun sourceAdvertisesSpeed(): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val ps = controller?.playbackState ?: return null
        return (ps.actions and PlaybackState.ACTION_SET_PLAYBACK_SPEED) != 0L
    }

    /**
     * Скорость воспроизведения.
     * 1) Встроенный плеер: скорость и тон применяет JarvisBuiltInPlayer через PlaybackParameters(speed, pitch)
     *    по общему SoundSettings, поэтому внешняя сессия не трогается и предупреждения нет.
     * 2) Внешний плеер: TransportControls.setPlaybackSpeed (API 29+) / custom action, затем честная проверка
     *    фактической скорости в PlaybackState. Если источник игнорирует смену скорости, показываем статус
     *    «Плеер-источник не поддерживает смену скорости».
     */
    fun setSpeed(speed: Float): Boolean {
        speedVerifyRunnable?.let { main.removeCallbacks(it) }
        speedVerifyRunnable = null

        if (builtInIsSource()) {
            AudioFxEngine.setSpeedStatus(null)
            return true
        }

        if (abs(speed - 1.0f) <= 0.001f) {
            AudioFxEngine.setSpeedStatus(null)
            val c = controller ?: return false
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.transportControls.setPlaybackSpeed(1.0f)
                } else {
                    sendCustomAction("speed", "скорост")
                }
                true
            } catch (_: Throwable) {
                sendCustomAction("speed", "скорост")
            }
        }

        val c = controller
        if (c == null) {
            AudioFxEngine.setSpeedStatus(SPEED_UNSUPPORTED_MSG)
            return false
        }

        // Источник не заявляет ACTION_SET_PLAYBACK_SPEED — сразу честно говорим об этом в шторке звука
        val supportsSpeed = ((c.playbackState?.actions ?: 0L) and PlaybackState.ACTION_SET_PLAYBACK_SPEED) != 0L
        if (abs(speed - 1.0f) > 0.001f && !supportsSpeed) {
            AudioFxEngine.setSpeedStatus(SPEED_UNSUPPORTED_MSG)
        }

        val dispatched = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.transportControls.setPlaybackSpeed(speed)
                true
            } else {
                sendCustomAction("speed", "скорост")
            }
        } catch (_: Throwable) {
            sendCustomAction("speed", "скорост")
        }

        if (!dispatched) {
            AudioFxEngine.setSpeedStatus(SPEED_UNSUPPORTED_MSG)
            return false
        }

        // Проверяем через 700 мс, принял ли внешний плеер новую скорость в PlaybackState
        val check = Runnable {
            val ps = controller?.playbackState
            val actualSpeed = ps?.playbackSpeed ?: 0f
            val playing = ps?.state == PlaybackState.STATE_PLAYING
            val ignored = ps == null ||
                (playing && abs(actualSpeed - speed) > 0.08f) ||
                (!playing && abs(actualSpeed - 1.0f) <= 0.01f && abs(speed - 1.0f) > 0.05f)
            if (ignored && sourceAdvertisesSpeed() != true) {
                AudioFxEngine.setSpeedStatus(SPEED_UNSUPPORTED_MSG)
            } else if (ignored) {
                // источник заявил поддержку, но ещё не отразил скорость — перепроверим один раз позже
                main.postDelayed({
                    val a = controller?.playbackState?.playbackSpeed ?: 0f
                    AudioFxEngine.setSpeedStatus(
                        if (abs(a - speed) > 0.08f) SPEED_UNSUPPORTED_MSG else null
                    )
                }, 900L)
            } else {
                AudioFxEngine.setSpeedStatus(null)
            }
        }
        speedVerifyRunnable = check
        main.postDelayed(check, 700L)
        return true
    }

    /** После смены трека/сессии внешний плеер обычно сбрасывает скорость — отправляем её заново. */
    private fun reassertSpeed() {
        if (released || builtInIsSource()) return
        val sp = AudioFxEngine.settings().speed
        if (abs(sp - 1.0f) > 0.001f) setSpeed(sp)
    }

    /**
     * Запускает трек из Библиотеки / Истории.
     * 1) Ищет трек в текущей очереди (queueItems) и вызывает skipToQueueItem.
     * 2) Если в очереди нет — отправляет Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) с
     *    SearchManager.QUERY = "$artist $title", EXTRA_MEDIA_TITLE и EXTRA_MEDIA_ARTIST активному плееру
     *    (shared.value.packageName); при отсутствии пакета — системному поиску музыки (без setPackage).
     * 3) Запасной путь: TransportControls.playFromSearch у активной сессии.
     * Возвращает true, если запуск был отправлен.
     */
    fun playTrackByQuery(artist: String, title: String): Boolean {
        val a = artist.trim()
        val t = title.trim()
        if (t.isEmpty()) return false

        fun norm(x: String) = x.trim().lowercase()
        val nt = norm(t)
        val na = norm(a)
        val items = shared.value.queueItems
        val hit = items.firstOrNull {
            norm(it.title) == nt && (na.isEmpty() || norm(it.artist).let { x -> x.isEmpty() || x.contains(na) || na.contains(x) })
        } ?: items.firstOrNull { norm(it.title) == nt }
        if (hit != null && hit.queueId >= 0) {
            if (hit.isCurrent) {
                // уже текущий трек: просто убеждаемся, что он играет
                if (!shared.value.isPlaying) togglePlayPause()
                return true
            }
            if (skipToQueueItem(hit.queueId)) return true
        }

        val query = listOf(a, t).filter { it.isNotEmpty() }.joinToString(" ")
        fun searchIntent(pkg: String?) = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(SearchManager.QUERY, query)
            putExtra(MediaStore.EXTRA_MEDIA_TITLE, t)
            if (a.isNotEmpty()) putExtra(MediaStore.EXTRA_MEDIA_ARTIST, a)
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/audio")
            if (!pkg.isNullOrBlank()) setPackage(pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val pkg = shared.value.packageName.takeIf { it.isNotBlank() && it != app.packageName }
        if (pkg != null) {
            try {
                app.startActivity(searchIntent(pkg))
                return true
            } catch (_: Exception) {
            }
        }
        // запасной путь через сессию: многие плееры понимают playFromSearch без запуска Activity
        val c = controller
        if (c != null && pkg != null) {
            try {
                c.transportControls.playFromSearch(query, Bundle().apply {
                    putString(MediaStore.EXTRA_MEDIA_TITLE, t)
                    if (a.isNotEmpty()) putString(MediaStore.EXTRA_MEDIA_ARTIST, a)
                })
                return true
            } catch (_: Exception) {
            }
        }
        // нет активного плеера (или он не принял запрос): системный поиск музыки
        return try {
            app.startActivity(searchIntent(null))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun sessions(): List<MediaController> = try {
        sessionManager?.getActiveSessions(listener).orEmpty()
    } catch (_: SecurityException) {
        emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private fun pick(list: List<MediaController>): MediaController? =
        list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()

    private fun attach(next: MediaController?) {
        if (released) return
        if (next?.sessionToken == controller?.sessionToken && next != null) {
            pull()
            return
        }
        try {
            controller?.unregisterCallback(callback)
        } catch (_: Exception) {
        }
        controller = next
        live = next != null
        if (next != null) main.postDelayed({ reassertSpeed() }, 800L)
        if (next == null) {
            // сессия исчезла: не оставляем «вечно играющий» трек
            shared.value = shared.value.copy(isPlaying = false)
        }
        if (next != null) {
            try {
                next.registerCallback(callback, main)
            } catch (_: Exception) {
            }
        }
        pull()
    }

    private fun pull() {
        val c = controller ?: return
        val md = c.metadata
        val ps = c.playbackState
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        if (title.isBlank() && ps == null) return
        val artist = (md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
        val old = shared.value
        val sameTrack = old.title == title && old.artist == artist
        var queueTitles: List<String> = emptyList()
        var queueIdx = -1
        val hint = try {
            val q = c.queue.orEmpty()
            val activeId = ps?.activeQueueItemId ?: -1L
            val idx = q.indexOfFirst { it.queueId == activeId }
            queueTitles = q.map { it.description?.title?.toString().orEmpty() }
            queueIdx = idx
            if (idx >= 0 && idx + 1 < q.size) q[idx + 1].description?.title?.toString().orEmpty() else ""
        } catch (_: Exception) {
            ""
        }
        var items: List<QueueTrackUi> = emptyList()
        var qTitle = ""
        try {
            qTitle = c.queueTitle?.toString().orEmpty()
            val activeId = ps?.activeQueueItemId ?: -1L
            var list = c.queue.orEmpty().map { qi ->
                val d = qi.description
                val ex = d?.extras
                QueueTrackUi(
                    queueId = qi.queueId,
                    title = d?.title?.toString().orEmpty(),
                    artist = d?.subtitle?.toString().orEmpty(),
                    explicit = ex?.getBoolean("explicit", false) == true || ex?.getBoolean("is_explicit", false) == true,
                    durationMs = ex?.getLong("android.media.metadata.DURATION", 0L) ?: 0L,
                    art = d?.iconBitmap,
                    isCurrent = qi.queueId == activeId
                )
            }
            if (old.shuffleOn && shuffledIds.isNotEmpty()) {
                val pos = shuffledIds.withIndex().associate { it.value to it.index }
                val cur = list.filter { it.isCurrent }
                list = cur + (list - cur.toSet()).sortedBy { pos[it.queueId] ?: Int.MAX_VALUE }
            }
            items = list
        } catch (_: Exception) {}
        if (!sameTrack) {
            try { AudioFxEngine.onTrackChanged(app, "$artist|$title".lowercase()) } catch (_: Exception) {}
            // внешний плеер при смене трека сбрасывает скорость: повторяем её чуть позже
            main.postDelayed({ reassertSpeed() }, 800L)
        }
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val isLikedNow = if (sameTrack) old.isLiked else likedKey(artist, title).let { prefs.getBoolean(it, false) }
        if (isLikedNow && title.isNotBlank()) {
            saveLikeMeta(artist, title)
        }
        shared.value = old.copy(
            art = art ?: if (sameTrack) old.art else null,
            title = title.ifBlank { old.title },
            artist = if (title.isBlank()) old.artist else artist,
            isPlaying = ps?.state == PlaybackState.STATE_PLAYING,
            isLiked = isLikedNow,
            positionMs = ps?.position?.coerceAtLeast(0L) ?: 0L,
            durationMs = md?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L,
            packageName = c.packageName.orEmpty(),
            nextTrackHint = hint,
            queue = queueTitles,
            queueIndex = queueIdx,
            queueItems = items,
            queueTitle = qTitle
        )
    }

    /** Текущая позиция с экстраполяцией между обновлениями плеера. */
    fun currentPositionMs(): Long {
        val ps = controller?.playbackState ?: return shared.value.positionMs
        if (ps.state != PlaybackState.STATE_PLAYING) return ps.position.coerceAtLeast(0L)
        val elapsed = SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime
        val speed = if (ps.playbackSpeed > 0f) ps.playbackSpeed else 1f
        val pos = ps.position + (elapsed * speed).toLong()
        val dur = shared.value.durationMs
        return if (dur > 0L) pos.coerceIn(0L, dur) else pos.coerceAtLeast(0L)
    }

    fun togglePlayPause() {
        val playing = shared.value.isPlaying
        val c = controller
        if (c != null) {
            try {
                if (playing) c.transportControls.pause() else c.transportControls.play()
                return
            } catch (_: Exception) {
            }
        }
        sendKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        shared.value = shared.value.copy(isPlaying = !playing)
    }

    fun next() {
        if (shared.value.shuffleOn && skipRandom()) return
        val c = controller
        if (c != null) {
            try {
                c.transportControls.skipToNext()
                return
            } catch (_: Exception) {
            }
        }
        sendKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    fun previous() {
        val c = controller
        if (c != null) {
            try {
                c.transportControls.skipToPrevious()
                return
            } catch (_: Exception) {
            }
        }
        sendKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    fun seekTo(ms: Long) {
        try {
            controller?.transportControls?.seekTo(ms.coerceAtLeast(0L))
        } catch (_: Exception) {
        }
    }

    fun toggleLike() {
        val cur = shared.value
        if (cur.title.isBlank()) return
        val liked = !cur.isLiked
        shared.value = cur.copy(isLiked = liked)
        setLikedTrack(app, cur.artist, cur.title, liked)
    }

    private fun saveLikeMeta(artist: String, title: String) {
        val metaKey = "meta:${artist.lowercase()}|${title.lowercase()}"
        if (prefs.contains(metaKey)) return
        try {
            val json = JSONObject()
                .put("title", title)
                .put("artist", artist)
                .put("ts", System.currentTimeMillis())
                .toString()
            prefs.edit().putString(metaKey, json).apply()
        } catch (_: Exception) {
        }
    }

    /** Реакции «не нравится» / «прослушано» (локально, на трек). kind: "dis" | "done". */
    fun flag(kind: String): Boolean {
        val cur = shared.value
        if (cur.title.isBlank()) return false
        return try { prefs.getBoolean("$kind:${likedKey(cur.artist, cur.title)}", false) } catch (_: Exception) { false }
    }

    fun toggleFlag(kind: String): Boolean {
        val cur = shared.value
        if (cur.title.isBlank()) return false
        val v = !flag(kind)
        try { prefs.edit().putBoolean("$kind:${likedKey(cur.artist, cur.title)}", v).apply() } catch (_: Exception) {}
        return v
    }

    /**
     * Повтор / перемешивание: стандартного API у MediaController нет, поэтому ищем custom action сессии
     * по ключевому слову (shuffle / repeat / перемеш / повтор). true — действие найдено и отправлено.
     */
    fun sendCustomAction(vararg keywords: String): Boolean {
        val c = controller ?: return false
        return try {
            val acts = c.playbackState?.customActions.orEmpty()
            val hit = acts.firstOrNull { a ->
                val t = (a.name?.toString().orEmpty() + " " + a.action).lowercase()
                keywords.any { t.contains(it.lowercase()) }
            } ?: return false
            c.transportControls.sendCustomAction(hit, null)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Открывает приложение-источник (Spotify, Яндекс Музыка и т.д.). */
    fun openSource(): Boolean {
        val pkg = shared.value.packageName
        if (pkg.isBlank()) return false
        return try {
            val intent = app.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Иконка приложения-источника. */
    fun sourceIcon(): android.graphics.Bitmap? {
        val pkg = shared.value.packageName
        if (pkg.isBlank()) return null
        return try {
            app.packageManager.getApplicationIcon(pkg).toBitmap(96, 96)
        } catch (_: Exception) {
            null
        }
    }

    fun release() {
        released = true
        main.removeCallbacksAndMessages(null)
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsChanged)
        } catch (_: Exception) {
        }
        try {
            controller?.unregisterCallback(callback)
        } catch (_: Exception) {
        }
        controller = null
        live = false
    }

    private fun sendKey(code: Int) {
        try {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        } catch (_: Exception) {
        }
    }

    private fun likedKey(artist: String, title: String) = "like:${artist.lowercase()}|${title.lowercase()}"

    companion object {
        private const val SPEED_UNSUPPORTED_MSG =
            "Внешний плеер не меняет скорость — работает во встроенном плеере"

        private val shared = MutableStateFlow(DotifyMediaState())

        @Volatile
        private var live = false

        /** Синхронно обновляет статус лайка в SharedPreferences("dotify_likes") и в текущем состоянии. */
        fun setLikedTrack(context: Context, artist: String, title: String, liked: Boolean) {
            val prefs = context.applicationContext.getSharedPreferences("dotify_likes", Context.MODE_PRIVATE)
            val norm = "${artist.lowercase()}|${title.lowercase()}"
            val likeKey = "like:$norm"
            val metaKey = "meta:$norm"
            try {
                val ed = prefs.edit()
                if (liked) {
                    ed.putBoolean(likeKey, true)
                    val json = JSONObject()
                        .put("title", title)
                        .put("artist", artist)
                        .put("ts", System.currentTimeMillis())
                        .toString()
                    ed.putString(metaKey, json)
                } else {
                    ed.remove(likeKey)
                    ed.remove(metaKey)
                }
                ed.apply()
            } catch (_: Exception) {
            }
            val cur = shared.value
            if (cur.artist.equals(artist, ignoreCase = true) && cur.title.equals(title, ignoreCase = true)) {
                shared.value = cur.copy(isLiked = liked)
            }
        }

        /** Фолбэк из уведомления плеера. Игнорируется, пока есть живая медиасессия. */
        fun saveFallback(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean = true
        ) {
            if (title.isBlank() || live) return
            val old = shared.value
            val prefs = context.applicationContext.getSharedPreferences("dotify_likes", Context.MODE_PRIVATE)
            val liked = prefs.getBoolean("like:${artist.lowercase()}|${title.lowercase()}", false)
            shared.value = old.copy(
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                isLiked = liked,
                art = if (old.title == title && old.artist == artist) old.art else null
            )
        }
    }
}

/**
 * Мини-плеер. Читает настройки из ThemeController.player (через LocalThemeController):
 * стиль (капсула / стандартный / минимализм / колода), фон, форма обложки, скругление, индикатор прогресса,
 * свайпы влево/вправо. Подпись и шрифт — из темы (в т.ч. Minecraft .ttf).
 */
@Composable
fun GlassMiniPlayerPill(
    state: DotifyMediaState,
    accentColor: Color,
    glassBg: Color,
    borderColor: Color,
    onTogglePlay: () -> Unit,
    onToggleLike: () -> Unit,
    onExpandClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    bridge: SystemMediaBridge? = null,
    transport: MiniTransport? = null
) {
    if (state.title.isBlank()) return

    val theme = LocalThemeController.current
    val ps = theme?.player
    val style = ps?.miniStyle.asValue(0)
    val bgMode = ps?.miniBg.asValue(0)
    val coverShapeMode = ps?.miniCover.asValue(0)
    val cornerMode = ps?.miniCorner.asValue(0)
    val progressMode = ps?.miniProgress.asValue(0)
    val swipeL = ps?.swipe(GestureSurface.MINI, true).asValue(GestureAction.NEXT)
    val swipeR = ps?.swipe(GestureSurface.MINI, false).asValue(GestureAction.PREV)
    val family = if (theme != null) rememberFontFamily(theme) else null

    var pos by remember { mutableLongStateOf(state.positionMs) }
    LaunchedEffect(state.title, state.isPlaying, state.positionMs) {
        while (true) {
            pos = bridge?.currentPositionMs() ?: state.positionMs
            delay(500L)
        }
    }
    val frac = if (state.durationMs > 0L) (pos.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val avg = remember(state.art) { state.art?.let { averageColor(it) } ?: Color.Unspecified }
    val bg = when (bgMode) {
        0 -> if (avg != Color.Unspecified) lerp(Color(0xFF101418), avg, 0.55f).copy(alpha = 0.92f) else glassBg
        1 -> glassBg
        2 -> accentColor.copy(alpha = 0.28f)
        else -> Color.Transparent
    }
    val shape: Shape = when (cornerMode) {
        1 -> RoundedCornerShape(16.dp)
        2 -> RoundedCornerShape(6.dp)
        else -> when (style) {
            1 -> RoundedCornerShape(20.dp)
            3 -> RoundedCornerShape(14.dp)
            else -> RoundedCornerShape(50)
        }
    }
    val coverShape: Shape = if (coverShapeMode == 0) CircleShape else RoundedCornerShape(10.dp)
    val height = if (style == 2) 46.dp else 58.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(top = if (style == 3) 10.dp else 6.dp, bottom = 6.dp)
    ) {
        if (style == 3) { // «колода»: подложки выглядывают сверху
            listOf(2, 1).forEach { k ->
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .offset(y = (-4 * k).dp)
                        .fillMaxWidth(1f - 0.06f * k)
                        .height(height)
                        .clip(shape)
                        .background(bg.copy(alpha = (bg.alpha * (0.55f - 0.15f * k)).coerceIn(0f, 1f)))
                        .border(1.dp, borderColor.copy(alpha = borderColor.alpha * 0.7f), shape)
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .clip(shape)
                .background(bg)
                .then(if (style == 2) Modifier else Modifier.border(1.dp, borderColor, shape))
                .dotifySwipe(
                    onLeft = { performGesture(swipeL, bridge, onExpandClick, onExpandClick, onExpandClick, transport) },
                    onRight = { performGesture(swipeR, bridge, onExpandClick, onExpandClick, onExpandClick, transport) }
                )
                .clickable { onExpandClick() }
        ) {
            if (progressMode == 0) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(accentColor.copy(alpha = 0.22f)))
            }
            Row(
                Modifier.fillMaxSize().padding(start = if (style == 3) 18.dp else 8.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (style != 3) {
                    val csize = if (style == 2) 34.dp else 42.dp
                    Box(
                        Modifier.size(csize).clip(coverShape).background(accentColor.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        val a = state.art
                        if (a != null) {
                            Image(a.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(Icons.Rounded.MusicNote, null, tint = accentColor, modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    PText(state.title, size = 13.sp, weight = FontWeight.SemiBold, family = family, maxLines = 1)
                    if (state.artist.isNotBlank()) {
                        PText(state.artist, size = 11.sp, color = Color.White.copy(alpha = 0.7f), family = family, maxLines = 1)
                    }
                }
                if (style != 2) {
                    IconButton(onClick = onToggleLike, modifier = Modifier.size(36.dp)) {
                        Icon(
                            if (state.isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null,
                            tint = if (state.isLiked) accentColor else Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                IconButton(onClick = onTogglePlay, modifier = Modifier.size(38.dp)) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null,
                        tint = if (style == 3 || bgMode == 2) Color.White else accentColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            if (progressMode == 1) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(frac).height(2.dp).background(accentColor))
            }
        }
    }
}

@Composable
fun DynamicIslandMusicOverlay(
    state: DotifyMediaState,
    accentColor: Color,
    isJarvisListening: Boolean,
    modifier: Modifier = Modifier
) {
    val active = isJarvisListening || state.title.isNotBlank()
    if (!active) return

    val pillShape = RoundedCornerShape(999.dp)
    Surface(
        modifier = modifier.padding(top = 6.dp),
        shape = pillShape,
        color = Color(0xFF0B0D12).copy(alpha = 0.92f),
        tonalElevation = 6.dp
    ) {
        Row(
            modifier = Modifier
                .border(1.dp, accentColor.copy(alpha = 0.45f), pillShape)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = when {
                    isJarvisListening -> "JARVIS • Слушаю..."
                    state.title.isNotBlank() -> if (state.artist.isNotBlank()) "${state.artist} — ${state.title}" else state.title
                    else -> "JARVIS"
                },
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
