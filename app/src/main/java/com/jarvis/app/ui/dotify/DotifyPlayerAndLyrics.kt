package com.jarvis.app.ui.dotify

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jarvis.app.cloud.Tier
import com.jarvis.app.island.DailyQuota
import com.jarvis.app.island.Lyrics
import com.jarvis.app.island.LyricsRepository
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Какие стили ползунка доступны тарифу: число из лимита берётся по порядку этого списка. */
val SEEK_STYLE_ORDER: List<Int> = listOf(0, 1, 5, 2, 3, 4, 6)

/** Порядок показа в выборе (как на референсе). */
val SEEK_STYLE_DISPLAY: List<Int> = listOf(0, 1, 2, 3, 4, 5, 6)

fun seekStyleLabel(id: Int): String = when (id) {
    0 -> "Классический"
    1 -> "Тонкий"
    2 -> "Плавный"
    3 -> "Волнистый"
    4 -> "Переливы"
    5 -> "Волновой"
    else -> "Живая волна"
}

fun seekStyleAllowed(id: Int, tier: Tier): Boolean {
    val idx = SEEK_STYLE_ORDER.indexOf(id)
    return idx in 0 until tier.limits.seekStyles
}

/** Минимальный тариф для стиля ползунка. */
fun seekStyleMinTier(id: Int): Tier = when {
    SEEK_STYLE_ORDER.indexOf(id) < Tier.FREE.limits.seekStyles -> Tier.FREE
    SEEK_STYLE_ORDER.indexOf(id) < Tier.CORE.limits.seekStyles -> Tier.CORE
    else -> Tier.APEX
}

private sealed class LyricsUi {
    object Loading : LyricsUi()
    object Empty : LyricsUi()
    object Limit : LyricsUi()
    data class Ready(val lyrics: Lyrics) : LyricsUi()
}

/**
 * Полноэкранный плеер «Сейчас играет»: ⌄ / капсула очереди / ⋮, обложка (Стандартный · Пластинка · Большой,
 * «обложка в обложке»), заголовок, ползунок (7 стилей + свой бегунок), стеклянная капсула управления,
 * реакции, источник, «T» (текст) и быстрые настройки. Тариф влияет только на лимиты.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DotifyNowPlayingSheet(
    state: DotifyMediaState,
    bridge: SystemMediaBridge,
    accentColor: Color,
    theme: ThemeController,
    tier: Tier,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val ps = theme.player
    val preset by theme.currentPreset.collectAsState()
    val borderAlpha by theme.borderAlpha.collectAsState()
    val playerStyle by theme.playerStyle.collectAsState()
    val bgStyle by theme.playerBgStyle.collectAsState()
    val seekStyle by theme.seekBarStyle.collectAsState()
    val coverInCover by theme.coverInCover.collectAsState()
    val titlePos by ps.titlePos.flow.collectAsState()
    val playShape by ps.playShape.flow.collectAsState()
    val dblAct by ps.tapDouble.flow.collectAsState()
    val triAct by ps.tapTriple.flow.collectAsState()
    val swL by ps.swipe(GestureSurface.PLAYER, true).flow.collectAsState()
    val swR by ps.swipe(GestureSurface.PLAYER, false).flow.collectAsState()
    val family = rememberFontFamily(theme)
    val thumbImg = rememberThumbImage(ps, tier.atLeast(Tier.APEX))
    val edge = preset.glassBorder.copy(alpha = borderAlpha.coerceAtLeast(0.14f))

    // тариф мог упасть — не показываем стиль, который больше не положен
    val effSeek = if (seekStyleAllowed(seekStyle, tier)) seekStyle else 0
    val effPlayerStyle = if (playerStyle == 2 && !tier.atLeast(Tier.CORE)) 0 else playerStyle
    val effBg = if ((bgStyle == 3 || bgStyle == 4) && !tier.atLeast(Tier.CORE)) 0 else bgStyle

    var page by remember { mutableIntStateOf(0) } // 0 — плеер, 1 — текст
    var position by remember { mutableLongStateOf(state.positionMs) }
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableStateOf(0f) }
    var showQueue by remember { mutableStateOf(false) }
    var showQuick by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var repeatOn by remember { mutableStateOf(false) }
    var shuffleOn by remember { mutableStateOf(false) }
    val trackKey = state.artist + "|" + state.title
    var disliked by remember(trackKey) { mutableStateOf(bridge.flag("dis")) }
    var listened by remember(trackKey) { mutableStateOf(bridge.flag("done")) }
    val srcIcon = remember(state.packageName) { bridge.sourceIcon() }

    LaunchedEffect(state.title, state.artist, state.isPlaying, state.durationMs, page) {
        while (true) {
            if (!dragging) position = bridge.currentPositionMs()
            delay(if (page == 1) 120L else 400L)
        }
    }

    val spin = rememberInfiniteTransition(label = "cover")
    val angle by spin.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart),
        label = "angle"
    )

    val avg = remember(state.art) { state.art?.let { averageColor(it) } ?: Color.Unspecified }
    val tintBase = if (effBg == 4 && avg != Color.Unspecified) avg else accentColor

    val runAction: (Int) -> Unit = { a ->
        performGesture(
            a, bridge,
            onLyrics = { page = if (page == 1) 0 else 1 },
            onQueue = { showQueue = true }
        )
    }
    val runActionState by rememberUpdatedState(runAction)

    // тап / двойной / тройной по обложке
    var tapCount by remember { mutableIntStateOf(0) }
    var tapStamp by remember { mutableLongStateOf(0L) }
    LaunchedEffect(tapStamp) {
        if (tapCount > 0) {
            delay(280L)
            val c = tapCount
            tapCount = 0
            if (c >= 3) runActionState(triAct) else if (c == 2) runActionState(dblAct)
        }
    }
    val coverGestures = Modifier
        .dotifySwipe(onLeft = { runActionState(swL) }, onRight = { runActionState(swR) })
        .pointerInput(Unit) {
            detectTapGestures(onTap = {
                tapCount += 1
                tapStamp = System.nanoTime()
            })
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color(0xFF0C0F16))) {
            // ---- фон плеера ----
            when (effBg) {
                0 -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.22f), Color(0xFF0C0F16)))))
                2 -> Box(Modifier.fillMaxSize().background(accentColor.copy(alpha = 0.14f)))
                3 -> state.art?.let {
                    Image(
                        bitmap = it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().blur(32.dp).graphicsLayer { alpha = 0.45f }
                    )
                } ?: Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.22f), Color(0xFF0C0F16)))))
                4 -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tintBase.copy(alpha = 0.42f), Color(0xFF0C0F16)))))
                else -> Unit // 1 — «Нет»
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // ---- верхняя панель ----
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Свернуть", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    val cap = RoundedCornerShape(50)
                    Row(
                        Modifier.clip(cap).background(Color.White.copy(alpha = 0.10f)).border(1.dp, edge, cap)
                            .clickable { showQueue = true }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
                        PText("Плейлист", size = 17.sp, weight = FontWeight.Bold, family = family, maxLines = 1)
                        Box(Modifier.size(26.dp).clip(CircleShape).background(accentColor), contentAlignment = Alignment.Center) {
                            PText(maxOf(1, state.queue.size).toString(), size = 13.sp, color = Color.Black, weight = FontWeight.Bold, family = family)
                        }
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Меню", tint = Color.White)
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(text = { PText("Открыть источник", color = Color.Unspecified, family = family) }, onClick = {
                                showMenu = false
                                if (!bridge.openSource()) Toast.makeText(ctx, "Не удалось открыть источник", Toast.LENGTH_SHORT).show()
                            })
                            DropdownMenuItem(text = { PText("Поделиться треком", color = Color.Unspecified, family = family) }, onClick = {
                                showMenu = false
                                try {
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, if (state.artist.isBlank()) state.title else "${state.artist} — ${state.title}")
                                    }
                                    ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                } catch (_: Exception) {
                                }
                            })
                            DropdownMenuItem(text = { PText("Настройки плеера", color = Color.Unspecified, family = family) }, onClick = {
                                showMenu = false; showQuick = true
                            })
                            DropdownMenuItem(text = { PText("Свернуть", color = Color.Unspecified, family = family) }, onClick = {
                                showMenu = false; onDismiss()
                            })
                        }
                    }
                }

                // ---- центральный блок ----
                if (page == 0) {
                    if (titlePos == 2) TrackTitle(state, 0, family)
                    BoxWithConstraints(Modifier.fillMaxWidth().then(coverGestures), contentAlignment = Alignment.Center) {
                        CoverArea(state, effPlayerStyle, coverInCover, accentColor, edge, angle, maxWidth)
                    }
                    if (titlePos != 2) TrackTitle(state, titlePos, family)
                } else {
                    if (coverInCover) MiniCapsule(state, accentColor, edge, family)
                    LyricsPane(
                        state = state, position = position, accent = accentColor,
                        family = family, tier = tier,
                        onSeek = { ms -> bridge.seekTo(ms); position = ms }
                    )
                }

                // ---- ползунок + время + «Далее» ----
                val frac = if (state.durationMs > 0L) {
                    if (dragging) dragFrac else (position.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
                JarvisSeekBar(
                    style = effSeek, fraction = frac, accent = accentColor, playing = state.isPlaying, thumb = thumbImg,
                    interactive = state.durationMs > 0L,
                    onDrag = { dragging = true; dragFrac = it },
                    onCommit = { f ->
                        if (state.durationMs > 0L) {
                            val target = (f * state.durationMs).toLong()
                            bridge.seekTo(target)
                            position = target
                        }
                        dragging = false
                    }
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PText(
                        fmtTime(if (dragging) (dragFrac * state.durationMs).toLong() else position),
                        size = 14.sp, color = Color.White.copy(alpha = 0.7f), family = family
                    )
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (state.nextTrackHint.isNotBlank()) {
                            val pill = RoundedCornerShape(50)
                            Row(
                                Modifier.widthIn(max = 230.dp).clip(pill).background(Color.White.copy(alpha = 0.10f))
                                    .border(1.dp, edge, pill).clickable { bridge.next() }
                                    .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(24.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                                    val a = state.art
                                    if (a != null) Image(a.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    else Icon(Icons.Rounded.MusicNote, null, tint = accentColor, modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                PText("Далее: ${state.nextTrackHint}", size = 14.sp, family = family, maxLines = 1)
                            }
                        }
                    }
                    PText(fmtTime(state.durationMs), size = 14.sp, color = Color.White.copy(alpha = 0.7f), family = family)
                }

                // ---- стеклянная капсула управления ----
                val ctlShape = RoundedCornerShape(44.dp)
                Row(
                    Modifier.fillMaxWidth().clip(ctlShape).background(Color.White.copy(alpha = 0.10f)).border(1.dp, edge, ctlShape)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { repeatOn = !repeatOn; bridge.sendCustomAction("repeat", "повтор") }) {
                        Icon(Icons.Rounded.Repeat, "Повтор", tint = if (repeatOn) accentColor else Color.White.copy(alpha = 0.55f), modifier = Modifier.size(28.dp))
                    }
                    IconButton(onClick = { bridge.previous() }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, "Назад", tint = Color.White, modifier = Modifier.size(38.dp))
                    }
                    PlayButton(state.isPlaying, playShape, accentColor) { bridge.togglePlayPause() }
                    IconButton(onClick = { bridge.next() }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Rounded.SkipNext, "Вперёд", tint = Color.White, modifier = Modifier.size(38.dp))
                    }
                    IconButton(onClick = { shuffleOn = !shuffleOn; bridge.sendCustomAction("shuffle", "перемеш") }) {
                        Icon(Icons.Rounded.Shuffle, "Перемешать", tint = if (shuffleOn) accentColor else Color.White.copy(alpha = 0.55f), modifier = Modifier.size(28.dp))
                    }
                }

                // ---- нижняя панель действий ----
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    val capShape = RoundedCornerShape(50)
                    Row(
                        Modifier.clip(capShape).background(Color.White.copy(alpha = 0.10f)).border(1.dp, edge, capShape).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { bridge.toggleLike() }) {
                            Icon(
                                if (state.isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Нравится",
                                tint = if (state.isLiked) accentColor else Color.White.copy(alpha = 0.75f), modifier = Modifier.size(26.dp)
                            )
                        }
                        IconButton(onClick = { disliked = bridge.toggleFlag("dis") }) {
                            Icon(Icons.Rounded.HeartBroken, "Не нравится", tint = if (disliked) Color(0xFFFF5C7A) else Color.White.copy(alpha = 0.75f), modifier = Modifier.size(26.dp))
                        }
                        IconButton(onClick = { listened = bridge.toggleFlag("done") }) {
                            Icon(Icons.Rounded.DoneAll, "Прослушано", tint = if (listened) accentColor else Color.White.copy(alpha = 0.75f), modifier = Modifier.size(26.dp))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)).border(1.dp, edge, CircleShape)
                                .clickable {
                                    if (!bridge.openSource()) Toast.makeText(ctx, "Источник недоступен", Toast.LENGTH_SHORT).show()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (srcIcon != null) Image(srcIcon.asImageBitmap(), "Источник", modifier = Modifier.size(30.dp).clip(CircleShape))
                            else Icon(Icons.Rounded.OpenInNew, "Источник", tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        Row(
                            Modifier.clip(capShape).background(Color.White.copy(alpha = 0.10f)).border(1.dp, edge, capShape).padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { page = if (page == 1) 0 else 1 }) {
                                PText("T", size = 26.sp, color = if (page == 1) accentColor else Color.White, weight = FontWeight.Bold, family = family)
                            }
                            IconButton(onClick = { showQuick = true }) {
                                Icon(Icons.Rounded.Tune, "Настройки плеера", tint = accentColor, modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showQueue) QueueSheet(state, theme, accentColor, family, bridge) { showQueue = false }
    if (showQuick) QuickPlayerSheet(theme, tier, accentColor, family) { showQuick = false }
}

// ============================ БЛОКИ ПЛЕЕРА ============================

@Composable
private fun TrackTitle(state: DotifyMediaState, pos: Int, family: FontFamily?) {
    val start = pos == 1
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (start) Alignment.Start else Alignment.CenterHorizontally
    ) {
        PText(
            state.title.ifBlank { "Ничего не играет" }, size = 30.sp, weight = FontWeight.Bold, family = family,
            maxLines = 2, align = if (start) TextAlign.Start else TextAlign.Center, lineHeight = 36.sp
        )
        if (state.artist.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (start) Arrangement.Start else Arrangement.Center
            ) {
                Box(Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.28f)), contentAlignment = Alignment.Center) {
                    PText("E", size = 13.sp, color = Color.White, weight = FontWeight.Bold, family = family)
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    val a = state.art
                    if (a != null) Image(a.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(8.dp))
                PText(state.artist, size = 20.sp, color = Color.White.copy(alpha = 0.85f), family = family, maxLines = 1)
            }
        }
    }
}

@Composable
private fun CoverArea(
    state: DotifyMediaState, style: Int, inCover: Boolean, accent: Color, edge: Color, angle: Float,
    width: androidx.compose.ui.unit.Dp
) {
    val art = state.art
    when (style) {
        1 -> { // пластинка
            val d = width * 0.82f
            Box(
                modifier = Modifier
                    .size(d)
                    .graphicsLayer { rotationZ = if (state.isPlaying) angle else 0f }
                    .clip(CircleShape)
                    .background(Brush.sweepGradient(listOf(accent.copy(alpha = 0.55f), Color(0xFF141A26), accent.copy(alpha = 0.25f), Color(0xFF141A26), accent.copy(alpha = 0.55f))))
                    .border(1.dp, edge, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(d * 0.76f).clip(CircleShape))
                Box(
                    Modifier.size(if (art != null) 28.dp else 64.dp).clip(CircleShape).background(Color(0xFF0C0F16)).border(1.dp, accent.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (art == null) Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(26.dp))
                }
            }
        }
        2 -> { // большой
            val shape = RoundedCornerShape(30.dp)
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(Color(0xFF141A26)).border(1.dp, edge, shape),
                contentAlignment = Alignment.Center
            ) {
                if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(72.dp))
            }
        }
        else -> { // стандартный; «обложка в обложке» — размытая рамка вокруг чёткой обложки
            val outer = RoundedCornerShape(30.dp)
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(outer).background(Color(0xFF141A26)).border(1.dp, edge, outer),
                contentAlignment = Alignment.Center
            ) {
                if (inCover) {
                    if (art != null) {
                        Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(18.dp))
                    }
                    Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.32f)))
                    val inner = RoundedCornerShape(22.dp)
                    Box(Modifier.fillMaxSize(0.72f).clip(inner).background(Color(0xFF1A2030)), contentAlignment = Alignment.Center) {
                        if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(56.dp))
                    }
                } else {
                    if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(64.dp))
                }
            }
        }
    }
}

@Composable
private fun PlayButton(playing: Boolean, shape: Int, accent: Color, onClick: () -> Unit) {
    val icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    when (shape) {
        1, 2, 3 -> {
            val sh = when (shape) { 1 -> CircleShape; 2 -> RoundedCornerShape(22.dp); else -> RoundedCornerShape(50) }
            val w = if (shape == 3) 92.dp else 64.dp
            Box(Modifier.width(w).height(64.dp).clip(sh).background(accent).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
                Icon(icon, if (playing) "Пауза" else "Играть", tint = Color.Black, modifier = Modifier.size(38.dp))
            }
        }
        else -> Box(Modifier.size(68.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, if (playing) "Пауза" else "Играть", tint = Color.White, modifier = Modifier.size(60.dp))
        }
    }
}

@Composable
private fun MiniCapsule(state: DotifyMediaState, accent: Color, edge: Color, family: FontFamily?) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.clip(shape).background(Color.White.copy(alpha = 0.07f)).border(1.dp, edge, shape).padding(start = 5.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            val a = state.art
            if (a != null) Image(a.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(8.dp))
        PText(
            if (state.artist.isNotBlank()) "${state.artist} — ${state.title}" else state.title,
            size = 13.sp, family = family, maxLines = 1
        )
    }
}

// ============================ ОЧЕРЕДЬ И БЫСТРЫЕ НАСТРОЙКИ ============================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(
    state: DotifyMediaState, theme: ThemeController, accent: Color, family: FontFamily?,
    bridge: SystemMediaBridge, onDismiss: () -> Unit
) {
    val ps = theme.player
    val style by ps.queueStyle.flow.collectAsState()
    val swL by ps.swipe(GestureSurface.QUEUE, true).flow.collectAsState()
    val swR by ps.swipe(GestureSurface.QUEUE, false).flow.collectAsState()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val items = if (state.queue.isNotEmpty()) state.queue
    else listOfNotNull(state.title.takeIf { it.isNotBlank() }, state.nextTrackHint.takeIf { it.isNotBlank() })
    val current = if (state.queue.isNotEmpty()) state.queueIndex else 0

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Color(0xFF10141C), contentColor = Color.White) {
        Column(
            Modifier.fillMaxWidth().dotifySwipe(
                onLeft = { performGesture(swL, bridge) },
                onRight = { performGesture(swR, bridge) }
            ).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (style == 1) 4.dp else 8.dp)
        ) {
            PText("Очередь", size = 22.sp, weight = FontWeight.Bold, family = family)
            if (state.queue.isEmpty()) {
                PText("Плеер-источник не отдаёт полную очередь — показаны текущий и следующий треки.", size = 12.sp, color = Color.White.copy(alpha = 0.55f), family = family)
            }
            LazyColumn(Modifier.fillMaxWidth().height(380.dp), verticalArrangement = Arrangement.spacedBy(if (style == 1) 2.dp else 8.dp)) {
                itemsIndexed(items) { i, t ->
                    val cur = i == current
                    val rowShape = RoundedCornerShape(if (style == 2) 16.dp else 10.dp)
                    Row(
                        Modifier.fillMaxWidth().clip(rowShape)
                            .background(if (style == 2) Color.White.copy(alpha = if (cur) 0.14f else 0.06f) else Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = if (style == 1) 4.dp else 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (style != 1) {
                            if (cur) Icon(Icons.Rounded.GraphicEq, null, tint = accent, modifier = Modifier.size(22.dp))
                            else PText("${i + 1}", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family, modifier = Modifier.width(22.dp))
                            Spacer(Modifier.width(12.dp))
                        }
                        PText(
                            t.ifBlank { "—" }, size = if (style == 1) 14.sp else 16.sp,
                            color = if (cur) accent else Color.White, weight = if (cur) FontWeight.Bold else null,
                            family = family, maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Универсальный ряд чипов выбора. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoiceChips(
    labels: List<String>, selected: Int, accent: Color, family: FontFamily?,
    tier: Tier, mins: List<Tier>, onPick: (Int) -> Unit
) {
    val ctx = LocalContext.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        labels.forEachIndexed { i, label ->
            val min = mins.getOrElse(i) { Tier.FREE }
            val ok = tier.atLeast(min)
            val sel = i == selected
            val shape = RoundedCornerShape(50)
            Box(
                Modifier.clip(shape)
                    .background(if (sel) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f))
                    .border(1.dp, if (sel) accent else Color.White.copy(alpha = 0.12f), shape)
                    .clickable {
                        if (ok) onPick(i) else Toast.makeText(ctx, "«$label» — с тарифа ${min.label}", Toast.LENGTH_SHORT).show()
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                PText(
                    if (ok) label else "$label · ${min.label}", size = 13.sp, family = family,
                    color = if (!ok) Color.White.copy(alpha = 0.45f) else if (sel) accent else Color.White
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickPlayerSheet(theme: ThemeController, tier: Tier, accent: Color, family: FontFamily?, onDismiss: () -> Unit) {
    val ps = theme.player
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val playerStyle by theme.playerStyle.collectAsState()
    val seek by theme.seekBarStyle.collectAsState()
    val cic by theme.coverInCover.collectAsState()
    val titlePos by ps.titlePos.flow.collectAsState()
    val playShape by ps.playShape.flow.collectAsState()
    var showSeek by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Color(0xFF10141C), contentColor = Color.White) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PText("Быстрые настройки плеера", size = 20.sp, weight = FontWeight.Bold, family = family)
            PText("Вид", size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family)
            ChoiceChips(listOf("Стандартный", "Пластинка", "Большой"), playerStyle, accent, family, tier, listOf(Tier.FREE, Tier.FREE, Tier.CORE)) { theme.setPlayerStyle(it) }
            PText("Заголовок", size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family)
            ChoiceChips(listOf("По центру", "Слева", "Над обложкой"), titlePos, accent, family, tier, emptyList()) { ps.titlePos.value = it }
            PText("Кнопка воспроизведения", size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family)
            ChoiceChips(listOf("Значок", "Круг", "Квадрат", "Капсула"), playShape, accent, family, tier, emptyList()) { ps.playShape.value = it }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PText("Обложка в обложке", size = 15.sp, family = family, modifier = Modifier.weight(1f))
                Switch(checked = cic, onCheckedChange = { theme.setCoverInCover(it) }, colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = accent))
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.07f)).clickable { showSeek = true }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PText("Ползунок", size = 15.sp, family = family, modifier = Modifier.weight(1f))
                PText(seekStyleLabel(seek), size = 14.sp, color = accent, family = family)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (showSeek) SeekStylePickerSheet(theme, tier, accent) { showSeek = false }
}

/** Выбор ползунка: 7 визуальных шкал, недоступные тарифу помечены. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeekStylePickerSheet(theme: ThemeController, tier: Tier, accent: Color, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val family = rememberFontFamily(theme)
    val current by theme.seekBarStyle.collectAsState()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Color(0xFF0F1A16), contentColor = Color.White) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SEEK_STYLE_DISPLAY.forEach { id ->
                val ok = seekStyleAllowed(id, tier)
                val min = seekStyleMinTier(id)
                val shape = RoundedCornerShape(22.dp)
                Column(
                    Modifier.fillMaxWidth().clip(shape)
                        .background(Color.White.copy(alpha = if (current == id) 0.12f else 0.06f))
                        .border(1.dp, if (current == id) accent else Color.Transparent, shape)
                        .clickable {
                            if (ok) { theme.setSeekBarStyle(id); onDismiss() }
                            else Toast.makeText(ctx, "«${seekStyleLabel(id)}» — с тарифа ${min.label}", Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.graphicsLayer { alpha = if (ok) 1f else 0.4f }) {
                        JarvisSeekBar(style = id, fraction = 0.42f, accent = Color.White, playing = true, thumb = null, interactive = false)
                    }
                    PText(
                        if (ok) seekStyleLabel(id) else "${seekStyleLabel(id)} · ${min.label}",
                        size = 14.sp, family = family,
                        color = if (current == id) Color.White else Color.White.copy(alpha = if (ok) 0.8f else 0.45f)
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ============================ ТЕКСТ ПЕСНИ ============================

@Composable
private fun LyricsPane(
    state: DotifyMediaState,
    position: Long,
    accent: Color,
    family: FontFamily?,
    tier: Tier,
    onSeek: (Long) -> Unit
) {
    val ctx = LocalContext.current

    val ui by produceState<LyricsUi>(LyricsUi.Loading, state.title, state.artist, state.durationMs) {
        if (state.title.isBlank()) { value = LyricsUi.Empty; return@produceState }
        value = LyricsUi.Loading
        val cached = LyricsRepository.cached(state.artist, state.title)
        if (cached == null && !DailyQuota.tryConsume(ctx, "lyrics", tier.limits.lyricsPerDay)) {
            value = LyricsUi.Limit
            return@produceState
        }
        val res = try {
            cached ?: LyricsRepository.resolve(state.artist, state.title, state.durationMs)
        } catch (_: Exception) {
            null
        }
        value = res?.lyrics?.takeIf { it.lines.isNotEmpty() }?.let { LyricsUi.Ready(it) } ?: LyricsUi.Empty
    }

    Box(Modifier.fillMaxWidth().height(340.dp), contentAlignment = Alignment.Center) {
        when (val u = ui) {
            LyricsUi.Loading -> CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            LyricsUi.Empty -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PText(state.title.ifBlank { "—" }, size = 26.sp, weight = FontWeight.Bold, family = family, align = TextAlign.Center, maxLines = 2)
                PText(state.artist, size = 17.sp, color = Color.White.copy(alpha = 0.7f), family = family, align = TextAlign.Center, maxLines = 1)
                Spacer(Modifier.height(10.dp))
                PText("Текст не найден", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family)
            }
            LyricsUi.Limit -> PText(
                "Лимит текстов на сегодня исчерпан (${tier.label}: ${tier.limits.lyricsPerDay}/день)",
                size = 14.sp, color = Color.White.copy(alpha = 0.6f), align = TextAlign.Center, family = family
            )
            is LyricsUi.Ready -> LyricsList(u.lyrics, position, accent, family, onSeek)
        }
    }
}

@Composable
private fun LyricsList(
    lyrics: Lyrics,
    position: Long,
    accent: Color,
    family: FontFamily?,
    onSeek: (Long) -> Unit
) {
    val listState = rememberLazyListState()
    val active = lyrics.activeIndex(position)

    LaunchedEffect(active) {
        if (active >= 0) {
            try { listState.animateScrollToItem((active - 2).coerceAtLeast(0)) } catch (_: Exception) {}
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(lyrics.lines) { i, line ->
            val isActive = i == active
            val text = line.text.ifBlank { "♪" }
            val styled = if (isActive) {
                val lit = lyrics.litChars(i, position).toInt().coerceIn(0, text.length)
                buildAnnotatedString {
                    withStyle(SpanStyle(color = accent)) { append(text.substring(0, lit)) }
                    withStyle(SpanStyle(color = Color.White.copy(alpha = 0.92f))) { append(text.substring(lit)) }
                }
            } else {
                buildAnnotatedString { append(text) }
            }
            Text(
                text = styled,
                color = if (isActive) Color.White else Color.White.copy(alpha = if (i < active) 0.35f else 0.5f),
                fontSize = if (isActive) 22.sp else 18.sp,
                lineHeight = if (isActive) 32.sp else 26.sp, // запас по высоте для кириллицы в пиксельном шрифте
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                fontFamily = family,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Clip,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .then(if (!lyrics.virtual && line.timeMs >= 0) Modifier.clickable { onSeek(line.timeMs) } else Modifier)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        item { Spacer(Modifier.height(120.dp)) }
    }
}

// ============================ ПОЛЗУНОК ============================

/**
 * 7 стилей: 0 классический, 1 тонкий, 2 плавный, 3 волнистый, 4 переливы, 5 волновой (бары эквалайзера),
 * 6 живая волна. [thumb] — свой бегунок/курсор (PNG из библиотеки, APEX), рисуется вместо точки.
 */
@Composable
fun JarvisSeekBar(
    style: Int,
    fraction: Float,
    accent: Color,
    playing: Boolean,
    thumb: ImageBitmap? = null,
    interactive: Boolean = true,
    onDrag: (Float) -> Unit = {},
    onCommit: (Float) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val dragState by rememberUpdatedState(onDrag)
    val commitState by rememberUpdatedState(onCommit)
    val inactive = Color.White.copy(alpha = 0.22f)
    val phaseAnim = rememberInfiniteTransition(label = "seek")
    val phase by phaseAnim.animateFloat(
        initialValue = 0f, targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )
    var widthPx by remember { mutableStateOf(1f) }
    var last by remember { mutableStateOf(fraction) }

    val base = when (style) { 1 -> 24.dp; 5 -> 40.dp; 3, 6 -> 34.dp; else -> 30.dp }
    val h = if (thumb != null && base < 36.dp) 36.dp else base

    Canvas(
        modifier
            .fillMaxWidth()
            .height(h)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .then(
                if (interactive) Modifier
                    .pointerInput(Unit) {
                        detectTapGestures { o ->
                            val f = (o.x / widthPx).coerceIn(0f, 1f)
                            dragState(f); commitState(f)
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { o -> last = (o.x / widthPx).coerceIn(0f, 1f); dragState(last) },
                            onDragEnd = { commitState(last) },
                            onDragCancel = { commitState(last) }
                        ) { change, _ ->
                            change.consume()
                            last = (change.position.x / widthPx).coerceIn(0f, 1f)
                            dragState(last)
                        }
                    }
                else Modifier
            )
    ) {
        val w = size.width
        val cy = size.height / 2f
        val x = w * fraction.coerceIn(0f, 1f)

        fun line(thick: Float, color: Color, from: Float, to: Float) =
            drawLine(color, Offset(from, cy), Offset(to, cy), strokeWidth = thick, cap = StrokeCap.Round)

        /** Бегунок: своя картинка или круг радиуса r (r = 0 — без точки, но с картинкой). */
        fun DrawScope.knob(px: Float, py: Float, r: Float, color: Color) {
            if (thumb != null) {
                val s = 30.dp.toPx().toInt()
                drawImage(thumb, dstOffset = IntOffset((px - s / 2f).toInt(), (py - s / 2f).toInt()), dstSize = IntSize(s, s))
            } else if (r > 0f) {
                drawCircle(color, r, Offset(px, py))
            }
        }

        when (style) {
            1 -> { // тонкий
                line(2.dp.toPx(), inactive, 0f, w)
                line(2.dp.toPx(), accent, 0f, x)
                if (thumb != null) knob(x, cy, 0f, accent)
                else drawLine(accent, Offset(x, cy - 9.dp.toPx()), Offset(x, cy + 9.dp.toPx()), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
            2 -> { // плавный
                line(8.dp.toPx(), inactive, 0f, w)
                line(8.dp.toPx(), accent, 0f, x)
                knob(x, cy, 7.dp.toPx(), accent)
            }
            4 -> { // переливы
                line(8.dp.toPx(), inactive, 0f, w)
                val shift = (phase / (2 * PI).toFloat()) * w
                drawLine(
                    Brush.horizontalGradient(
                        listOf(accent.copy(alpha = 0.5f), Color.White.copy(alpha = 0.9f), accent),
                        startX = shift - w, endX = shift
                    ),
                    Offset(0f, cy), Offset(x, cy), strokeWidth = 8.dp.toPx(), cap = StrokeCap.Round
                )
                knob(x, cy, 6.dp.toPx(), Color.White)
            }
            3, 6 -> { // волнистый / живая волна
                val live = style == 6 && playing
                val amp = if (live) 7.dp.toPx() else 5.dp.toPx()
                val ph = if (live) phase else 0f
                fun wave(to: Float, color: Color) {
                    val p = Path()
                    var px = 0f
                    p.moveTo(0f, cy)
                    while (px <= to) {
                        p.lineTo(px, cy + (amp * sin(px / 16.dp.toPx() * 2f + ph)))
                        px += 3f
                    }
                    drawPath(p, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                }
                if (style == 6) { // «живая волна»: волна до бегунка, дальше ровная линия
                    line(3.dp.toPx(), inactive, x, w)
                    wave(x, accent)
                    knob(x, cy, 0f, accent)
                    if (thumb == null) drawLine(accent, Offset(x, cy - 10.dp.toPx()), Offset(x, cy + 10.dp.toPx()), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                } else {
                    wave(w, inactive)
                    wave(x, accent)
                    knob(x, cy + amp * sin(x / 16.dp.toPx() * 2f + ph), 6.dp.toPx(), accent)
                }
            }
            5 -> { // волновой: вертикальные бары
                val bar = 3.dp.toPx()
                val gap = 3.dp.toPx()
                val n = (w / (bar + gap)).toInt().coerceAtLeast(1)
                for (i in 0 until n) {
                    val bx = i * (bar + gap) + bar / 2f
                    val k = 0.35f + 0.65f * abs(sin(i * 0.55f) * 0.6f + sin(i * 1.7f) * 0.4f)
                    val hh = (8.dp.toPx() + (size.height - 14.dp.toPx()) * k) / 2f
                    drawLine(if (bx <= x) accent else inactive, Offset(bx, cy - hh), Offset(bx, cy + hh), strokeWidth = bar, cap = StrokeCap.Round)
                }
                if (thumb != null) knob(x, cy, 0f, accent)
            }
            else -> { // 0 классический
                line(4.dp.toPx(), inactive, 0f, w)
                line(4.dp.toPx(), accent, 0f, x)
                knob(x, cy, 8.dp.toPx(), accent)
            }
        }
    }
}
