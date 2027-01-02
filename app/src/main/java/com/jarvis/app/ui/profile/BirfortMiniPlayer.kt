package com.jarvis.app.ui.profile

import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import com.jarvis.app.ui.theme.J
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.foundation.gestures.detectTapGestures
import com.jarvis.app.ui.seasonDrift
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.ui.dotify.DotifyMediaState
import com.jarvis.app.ui.dotify.MiniTransport
import com.jarvis.app.ui.dotify.SystemMediaBridge
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Собирает PlayerUiState из общего состояния плеера (SystemMediaBridge.state / встроенный плеер).
 * Позиция опрашивается каждые 500 мс, пока трек играет.
 */
@Composable
fun rememberPlayerUiState(media: DotifyMediaState, bridge: SystemMediaBridge?): PlayerUiState {
    var pos by remember { mutableLongStateOf(media.positionMs) }
    LaunchedEffect(media.title, media.artist, media.isPlaying, media.positionMs) {
        while (isActive) {
            pos = bridge?.currentPositionMs() ?: media.positionMs
            if (!media.isPlaying) break
            delay(500L)
        }
    }
    return remember(media.title, media.artist, media.art, media.isPlaying, media.isLiked, media.durationMs, pos) {
        PlayerUiState(
            title = media.title,
            artist = media.artist,
            art = media.art,
            isPlaying = media.isPlaying,
            isLiked = media.isLiked,
            positionMs = pos,
            durationMs = media.durationMs
        )
    }
}

/**
 * Мини-плеер, подключённый к общему состоянию: кнопки идут во встроенный транспорт (если он владеет UI)
 * либо в системную медиасессию через SystemMediaBridge.
 */
@Composable
fun BoundBirfortMiniPlayer(
    media: DotifyMediaState,
    bridge: SystemMediaBridge?,
    transport: MiniTransport?,
    accent: Color,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ui = rememberPlayerUiState(media, bridge)
    BirfortMiniPlayer(
        state = ui,
        accent = accent,
        onTogglePlay = { if (transport != null) transport.togglePlayPause() else bridge?.togglePlayPause() },
        onToggleLike = { if (transport != null) transport.toggleLike() else bridge?.toggleLike() },
        onExpand = onExpand,
        onNext = { if (transport != null) transport.next() else bridge?.next() },
        onPrevious = { if (transport != null) transport.previous() else bridge?.previous() },
        modifier = modifier
    )
}

/** Компактный плавающий мини-плеер в стиле glassmorphism: обложка, название, исполнитель, лайк, play/pause, тонкий прогресс. */
@Composable
fun BirfortMiniPlayer(
    state: PlayerUiState,
    accent: Color,
    onTogglePlay: () -> Unit,
    onToggleLike: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    onNext: () -> Unit = {},
    onPrevious: () -> Unit = {}
) {
    AnimatedVisibility(
        visible = state.hasTrack,
        enter = slideInVertically(tween(260)) { it } + fadeIn(tween(260)),
        exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(200)),
        modifier = modifier
    ) {
        Box {
            MiniBody(state, accent, onTogglePlay, onToggleLike, onExpand, onNext, onPrevious)
            com.jarvis.app.ui.BipPerch(Modifier.align(Alignment.TopEnd).offset(y = (-34).dp))
        }
    }
}

@Composable
private fun MiniBody(
    state: PlayerUiState,
    accent: Color,
    onTogglePlay: () -> Unit,
    onToggleLike: () -> Unit,
    onExpand: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    val (playing, flipPlaying) = com.jarvis.app.ui.dotify.rememberOptimistic(state.isPlaying, Unit)
    val (liked, flipLiked) = com.jarvis.app.ui.dotify.rememberOptimistic(state.isLiked, state.artist + "|" + state.title)
    val eco = com.jarvis.app.ui.Vibe.eco
    val buffering by com.jarvis.app.player.JarvisAudioPlayer.isBuffering.collectAsState()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val colors = J()
    val glass = androidx.compose.ui.graphics.lerp(colors.card, Color.Black, if (colors.dark) 0.3f else 0.85f)
    var beat by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(state.isPlaying, eco) {
        beat = 0f
        if (state.isPlaying && !eco) while (true) androidx.compose.runtime.withFrameNanos {
            beat = com.jarvis.app.player.AudioEnergyBus.beatPulse
        }
    }
    val frac by animateFloatAsState(state.progress, tween(450, easing = LinearEasing), label = "miniProgress")
    val nextCb by rememberUpdatedState(onNext)
    val prevCb by rememberUpdatedState(onPrevious)
    val likeTint by animateColorAsState(if (liked) accent else Color.White.copy(alpha = 0.7f), tween(200), label = "likeTint")
    val likeScale by animateFloatAsState(
        if (liked) 1.15f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "likeScale"
    )
    val onAccent = if (accent.luminance() > 0.5f) Color(0xFF121015) else Color.White

    // средний цвет обложки; hardware-битмап может не читаться, тогда берём акцент
    val tint = remember(state.art, accent) {
        state.art?.let { art ->
            runCatching { Color(android.graphics.Bitmap.createScaledBitmap(art, 1, 1, true).getPixel(0, 0)).copy(alpha = 1f) }.getOrNull()
        } ?: accent
    }
    val glow by animateColorAsState(androidx.compose.ui.graphics.lerp(tint, accent, 0.5f), tween(700), label = "miniGlow")

    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .height(64.dp)
                .drawBehind {
                    for (i in 1..3) {
                        val g = i * 2.dp.toPx()
                        drawRoundRect(
                            glow.copy(alpha = 0.10f / i),
                            topLeft = androidx.compose.ui.geometry.Offset(-g, -g),
                            size = androidx.compose.ui.geometry.Size(size.width + 2 * g, size.height + 2 * g),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f + g)
                        )
                    }
                }
                .seasonDrift(cornerRadiusDp = 32.dp, driftHeightDp = 7.dp)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(glass.copy(alpha = 0.82f), glass.copy(alpha = 0.94f))))
                .background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.14f), tint.copy(alpha = 0.04f))))
                .border(1.dp, Brush.verticalGradient(listOf(glow.copy(alpha = 0.7f), Color.White.copy(alpha = 0.06f))), shape)
                .pointerInput(Unit) {
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = {
                            if (total <= -80f) nextCb() else if (total >= 80f) prevCb()
                            total = 0f
                        },
                        onDragCancel = { total = 0f }
                    ) { _, dx -> total += dx }
                }
                .clickable(onClick = onExpand)
        ) {
            Row(
                Modifier.fillMaxSize().padding(start = 9.dp, end = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(46.dp)
                        .graphicsLayer { val k = 1f + 0.08f * beat; scaleX = k; scaleY = k }
                        .clip(CircleShape).background(accent.copy(alpha = 0.20f)),
                    contentAlignment = Alignment.Center
                ) {
                    val art = state.art
                    if (art != null) {
                        val img = remember(art) { art.asImageBitmap() }
                        Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    Text(state.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.artist.isNotBlank()) {
                        Text(state.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                com.jarvis.app.ui.listen.RoomBadge(accent)
                CassetteHold(accent)
                IconButton(onClick = { flipLiked(); onToggleLike() }, modifier = Modifier.size(42.dp)) {
                    Icon(
                        if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Лайк",
                        tint = likeTint,
                        modifier = Modifier.size(24.dp).scale(likeScale)
                    )
                }
                Spacer(Modifier.width(2.dp))
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(accent).clickable {
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        flipPlaying(); onTogglePlay()
                    },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "Пауза" else "Играть",
                        tint = onAccent,
                        modifier = Modifier.size(26.dp)
                    )
                    if (buffering) androidx.compose.material3.CircularProgressIndicator(
                        Modifier.size(38.dp), color = onAccent.copy(alpha = 0.7f), strokeWidth = 2.dp
                    )
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 22.dp, bottom = 3.dp)
                    .height(4.dp)
            ) {
                val bar = Modifier.align(Alignment.CenterStart).fillMaxWidth().clip(RoundedCornerShape(50))
                Box(bar.height(2.dp).background(Color.White.copy(alpha = 0.10f)))
                val done = Modifier.align(Alignment.CenterStart).fillMaxWidth(frac).clip(RoundedCornerShape(50))
                Box(done.height(4.dp).background(glow.copy(alpha = 0.25f)))
                Box(done.height(2.dp).background(glow))
                if (buffering) androidx.compose.material3.LinearProgressIndicator(
                    bar.height(2.dp), color = glow.copy(alpha = 0.6f), trackColor = Color.Transparent
                )
            }
        }
    }
}

/** Держишь — slowed, отпустил или ушёл с экрана — как было. */
@Composable
private fun CassetteHold(accent: Color) {
    val player = com.jarvis.app.player.JarvisAudioPlayer
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { player.setCassette(false) } }
    Box(
        Modifier.size(34.dp).pointerInput(Unit) {
            detectTapGestures(onPress = {
                player.setCassette(true)
                try {
                    tryAwaitRelease()
                } finally {
                    player.setCassette(false)
                }
            })
        },
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.Rounded.Speed,
            contentDescription = "Slowed: удерживай", tint = accent
        )
    }
}
