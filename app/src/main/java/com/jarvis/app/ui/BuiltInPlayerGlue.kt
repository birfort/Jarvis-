package com.jarvis.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.app.ui.dotify.DotifyMediaState
import com.jarvis.app.ui.dotify.MiniTransport
import com.jarvis.app.ui.dotify.QueueTrackUi
import com.jarvis.app.ui.dotify.SystemMediaBridge
import com.jarvis.app.v101.JarvisBuiltInPlayer
import com.jarvis.app.v101.JarvisTrack
import com.jarvis.app.v101.JarvisV101
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Доступ к встроенному плееру из любого экрана (например, чтобы запустить трек из библиотеки). */
val LocalJarvisBuiltInPlayer = staticCompositionLocalOf<JarvisBuiltInPlayer?> { null }

/**
 * Один JarvisBuiltInPlayer (Media3 ExoPlayer + AudioFxEngine v10.1.0) на время жизни MainShell.
 * Ресурсы освобождаются и на ON_DESTROY, и при выходе из композиции (release() идемпотентен).
 */
@Composable
internal fun rememberJarvisBuiltInPlayer(): JarvisBuiltInPlayer {
    val appCtx = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember { JarvisBuiltInPlayer(appCtx, JarvisV101.cloud) }
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY) player.release()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.release()
        }
    }
    return player
}

/** Управление встроенным плеером из мини-плеера (кнопки и свайпы). */
internal class BuiltInTransport(
    private val app: Context,
    private val player: JarvisBuiltInPlayer,
    private val onLikeChanged: () -> Unit
) : MiniTransport {
    override fun next() = player.nextTrack()
    override fun previous() = player.prevTrack()
    override fun togglePlayPause() = player.togglePlayPause()
    override fun toggleLike() {
        val t = player.currentTrack.value
        SystemMediaBridge.setLikedTrack(app, t.artist, t.title, !isTrackLiked(app, t))
        onLikeChanged()
    }
}

private fun isTrackLiked(app: Context, t: JarvisTrack): Boolean =
    app.getSharedPreferences("dotify_likes", Context.MODE_PRIVATE)
        .getBoolean("like:${t.artist.lowercase()}|${t.title.lowercase()}", false)

/**
 * Состояние встроенного плеера в формате DotifyMediaState, чтобы GlassMiniPlayerPill и
 * DynamicIslandMusicOverlay работали без изменений. Позиция квантуется до секунды и подписка на неё
 * идёт только пока встроенный плеер владеет UI, чтобы MainShell не перекомпоновывался 10 раз в секунду.
 */
@Composable
internal fun rememberBuiltInMediaState(
    player: JarvisBuiltInPlayer,
    active: Boolean,
    likeTick: Int
): DotifyMediaState {
    val app = LocalContext.current.applicationContext
    val track by player.currentTrack.collectAsState()
    val queue by player.queue.collectAsState()
    val playing by player.isPlaying.collectAsState()
    val posFlow = remember(player, active) {
        if (active) player.positionMs.map { it / 1000L * 1000L }.distinctUntilChanged() else flowOf(0L)
    }
    val pos by posFlow.collectAsState(initial = 0L)
    val liked = remember(track.id, likeTick) { isTrackLiked(app, track) }

    val idx = queue.indexOfFirst { it.id == track.id }
    val next = if (queue.isEmpty()) null else queue[(idx + 1).coerceAtLeast(0) % queue.size]
    return DotifyMediaState(
        title = track.title,
        artist = track.artist,
        isPlaying = playing,
        isLiked = liked,
        positionMs = pos,
        durationMs = track.durationMs,
        packageName = app.packageName,
        nextTrackHint = next?.let { "${it.artist} - ${it.title}" }.orEmpty(),
        queue = queue.map { it.title },
        queueIndex = idx,
        queueItems = queue.mapIndexed { i, q ->
            QueueTrackUi(
                queueId = i.toLong(),
                title = q.title,
                artist = q.artist,
                explicit = q.isExplicit,
                durationMs = q.durationMs,
                art = null,
                isCurrent = q.id == track.id
            )
        },
        queueTitle = "Jarvis Player"
    )
}
