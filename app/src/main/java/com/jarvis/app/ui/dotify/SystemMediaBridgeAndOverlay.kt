package com.jarvis.app.ui.dotify

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.island.BirfortMediaListenerService
import androidx.compose.foundation.Image
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import com.jarvis.app.ui.LocalThemeController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    val queueIndex: Int = -1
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
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        shared.value = old.copy(
            art = art ?: if (sameTrack) old.art else null,
            title = title.ifBlank { old.title },
            artist = if (title.isBlank()) old.artist else artist,
            isPlaying = ps?.state == PlaybackState.STATE_PLAYING,
            isLiked = if (sameTrack) old.isLiked else likedKey(artist, title).let { prefs.getBoolean(it, false) },
            positionMs = ps?.position?.coerceAtLeast(0L) ?: 0L,
            durationMs = md?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L,
            packageName = c.packageName.orEmpty(),
            nextTrackHint = hint,
            queue = queueTitles,
            queueIndex = queueIdx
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
        try {
            prefs.edit().putBoolean(likedKey(cur.artist, cur.title), liked).apply()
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
        private val shared = MutableStateFlow(DotifyMediaState())

        @Volatile
        private var live = false

        /** Фолбэк из уведомления плеера. Игнорируется, пока есть живая медиасессия. */
        fun saveFallback(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean = true
        ) {
            if (title.isBlank() || live) return
            val old = shared.value
            shared.value = old.copy(
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                isLiked = if (old.title == title && old.artist == artist) old.isLiked else false,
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
    bridge: SystemMediaBridge? = null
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
                    onLeft = { performGesture(swipeL, bridge, onExpandClick, onExpandClick, onExpandClick) },
                    onRight = { performGesture(swipeR, bridge, onExpandClick, onExpandClick, onExpandClick) }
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
