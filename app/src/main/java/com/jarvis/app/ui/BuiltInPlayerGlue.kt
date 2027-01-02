package com.jarvis.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.app.player.JarvisArtwork
import com.jarvis.app.ui.dotify.DotifyMediaState
import com.jarvis.app.ui.dotify.MiniTransport
import com.jarvis.app.ui.dotify.NowPlayingControls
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
        val liked = !isTrackLiked(app, t)
        SystemMediaBridge.setLikedTrack(app, t.artist, t.title, liked)
        if (liked) com.jarvis.app.ui.profile.XpStore.onLike(app, t.artist, t.title)
        onLikeChanged()
    }
}

/**
 * Органы управления встроенного плеера для единого DotifyNowPlayingSheet: тот же интерфейс, что и у
 * SystemControls, поэтому один экран «Сейчас играет» работает и с внешними плеерами, и со встроенным.
 */
internal class BuiltInControls(
    private val app: Context,
    private val player: JarvisBuiltInPlayer,
    private val onLikeChanged: () -> Unit
) : NowPlayingControls {
    private val flagPrefs get() = app.getSharedPreferences("dotify_likes", Context.MODE_PRIVATE)

    private fun flagKey(kind: String): String {
        val t = player.currentTrack.value
        return "$kind:like:${t.artist.lowercase()}|${t.title.lowercase()}"
    }

    override val supportsOfflineCache: Boolean get() = true
    override fun offlineTrack(): JarvisTrack = player.currentTrack.value
    override fun next() = player.nextTrack()
    override fun previous() = player.prevTrack()
    override fun togglePlayPause() = player.togglePlayPause()
    override fun toggleLike() {
        val t = player.currentTrack.value
        val liked = !isTrackLiked(app, t)
        SystemMediaBridge.setLikedTrack(app, t.artist, t.title, liked)
        if (liked) com.jarvis.app.ui.profile.XpStore.onLike(app, t.artist, t.title)
        onLikeChanged()
    }
    override fun seekTo(ms: Long) = player.seekTo(ms)
    override fun currentPositionMs(): Long = player.positionMs.value
    override fun playbackAnchor(isPlaying: Boolean, speed: Float, durationMs: Long) =
        player.playbackAnchor() ?: super.playbackAnchor(isPlaying, speed, durationMs)
    override fun setRepeat(on: Boolean) = player.setRepeat(on)
    override fun setShuffle(on: Boolean) = player.setShuffle(on)
    override fun flag(kind: String): Boolean = try { flagPrefs.getBoolean(flagKey(kind), false) } catch (_: Exception) { false }
    override fun toggleFlag(kind: String): Boolean {
        val v = !flag(kind)
        try { flagPrefs.edit().putBoolean(flagKey(kind), v).apply() } catch (_: Exception) {}
        val t = player.currentTrack.value
        com.jarvis.app.music.LibrarySync.onLegacyFlag(app, t.artist, t.title, kind, v)
        return v
    }
    override fun openSource(): Boolean {
        android.widget.Toast.makeText(app, "Birfort Плеер", android.widget.Toast.LENGTH_SHORT).show()
        return true
    }
    override fun sourceIcon(): android.graphics.Bitmap? = try {
        app.packageManager.getApplicationIcon(app.packageName).toBitmap(96, 96)
    } catch (_: Exception) {
        null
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
    val repeat by player.repeatOn.collectAsState()
    val shuffle by player.shuffleOn.collectAsState()
    val posFlow = remember(player, active) {
        if (active) player.positionMs.map { it / 1000L * 1000L }.distinctUntilChanged() else flowOf(0L)
    }
    val pos by posFlow.collectAsState(initial = 0L)
    val liked = remember(track.id, likeTick) { isTrackLiked(app, track) }
    // Обложка текущего трека для мини-плеера, большого плеера и Dynamic Island: из общего кэша мгновенно, иначе грузится
    // (URL каталога → iTunes/Deezer) и состояние обновляется само. Раньше art всегда был null, и висела нота.
    val art by produceState(
        initialValue = JarvisArtwork.peek(track.artworkUrl, track.artist, track.title),
        track.id, track.artworkUrl, track.artist, track.title
    ) {
        value = JarvisArtwork.peek(track.artworkUrl, track.artist, track.title)
            ?: JarvisArtwork.load(app, track.artworkUrl, track.artist, track.title)
    }

    val idx = queue.indexOfFirst { it.id == track.id }
    val next = queue.getOrNull(com.jarvis.app.player.JarvisAudioPlayer.upNextIndex())
    val items = remember(queue, track.id) {
        queue.mapIndexed { i, q ->
            QueueTrackUi(
                queueId = i.toLong(),
                title = q.title,
                artist = q.artist,
                explicit = q.isExplicit,
                durationMs = q.durationMs,
                art = null,
                isCurrent = q.id == track.id
            )
        }
    }
    val titles = remember(queue) { queue.map { it.title } }
    return DotifyMediaState(
        title = track.title,
        artist = track.artist,
        isPlaying = playing,
        isLiked = liked,
        positionMs = pos,
        durationMs = track.durationMs,
        packageName = app.packageName,
        art = art,
        nextTrackHint = next?.let { "${it.artist} - ${it.title}" }.orEmpty(),
        queue = titles,
        queueIndex = idx,
        queueItems = items,
        queueTitle = "Birfort Плеер",
        repeatOn = repeat,
        shuffleOn = shuffle
    )
}
