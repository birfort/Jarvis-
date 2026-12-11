package com.jarvis.app.ui.dotify

import android.content.Context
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.jarvis.app.island.TrackHistory
import com.jarvis.app.lyrics.toSyncedLines
import com.jarvis.app.ui.lyrics.DotifyBirfortLyricsPane
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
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
    val soundSettings by AudioFxEngine.settingsFlow.collectAsState()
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
    var queueInitialTab by remember { mutableIntStateOf(0) }
    var showQuick by remember { mutableStateOf(false) }
    var showSound by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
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
            onQueue = { queueInitialTab = 0; showQueue = true }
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
                            .clickable { queueInitialTab = 0; showQueue = true }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
                        PText(state.queueTitle.ifBlank { "Поиск" }, size = 17.sp, weight = FontWeight.Bold, family = family, maxLines = 1, modifier = Modifier.widthIn(max = 150.dp))
                        Box(Modifier.size(26.dp).clip(CircleShape).background(accentColor), contentAlignment = Alignment.Center) {
                            PText(maxOf(1, state.queueItems.size, state.queue.size).toString(), size = 13.sp, color = Color.Black, weight = FontWeight.Bold, family = family)
                        }
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Меню", tint = Color.White)
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(text = { PText("Библиотека и история", color = Color.Unspecified, family = family) }, onClick = {
                                showMenu = false; queueInitialTab = 1; showQueue = true
                            })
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
                            DropdownMenuItem(text = { PText("Оформление плеера", color = Color.Unspecified, family = family) }, onClick = {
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
                    IconButton(onClick = { bridge.setRepeat(!state.repeatOn) }) {
                        Icon(Icons.Rounded.Repeat, "Повтор", tint = if (state.repeatOn) accentColor else Color.White.copy(alpha = 0.55f), modifier = Modifier.size(28.dp))
                    }
                    IconButton(onClick = { bridge.previous() }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, "Назад", tint = Color.White, modifier = Modifier.size(38.dp))
                    }
                    PlayButton(state.isPlaying, playShape, accentColor) { bridge.togglePlayPause() }
                    IconButton(onClick = { bridge.next() }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Rounded.SkipNext, "Вперёд", tint = Color.White, modifier = Modifier.size(38.dp))
                    }
                    IconButton(onClick = { bridge.setShuffle(!state.shuffleOn) }) {
                        Icon(Icons.Rounded.Shuffle, "Перемешать", tint = if (state.shuffleOn) accentColor else Color.White.copy(alpha = 0.55f), modifier = Modifier.size(28.dp))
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
                            IconButton(onClick = { showSound = true }) {
                                Icon(
                                    Icons.Rounded.Tune,
                                    "Настройки звука",
                                    tint = if (soundSettings.isActive) accentColor else Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showQueue) {
        TrackListSheet(
            state = state,
            accent = accentColor,
            family = family,
            bridge = bridge,
            initialTab = queueInitialTab,
            onShowLyrics = { page = 1 },
            onDismiss = { showQueue = false }
        )
    }
    if (showSound) SoundSheet(state, bridge, accentColor, family) { showSound = false }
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
            is LyricsUi.Ready -> {
                val synced = remember(u.lyrics, state.durationMs) { u.lyrics.toSyncedLines(state.durationMs) }
                DotifyBirfortLyricsPane(
                    trackKey = "${state.title}_${state.artist}",
                    lines = synced,
                    reportedPositionMs = position,
                    durationMs = state.durationMs,
                    isPlaying = state.isPlaying,
                    artworkBitmap = state.art,
                    customFontFamily = family ?: FontFamily.SansSerif,
                    onSeekTo = onSeek,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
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

// ============================ ШТОРКА «ОЧЕРЕДЬ / БИБЛИОТЕКА / ИСТОРИЯ» ============================

internal data class LikedTrackEntry(
    val title: String,
    val artist: String,
    val timestamp: Long
)

internal fun loadLikedTracks(ctx: Context): List<LikedTrackEntry> {
    val prefs = ctx.applicationContext.getSharedPreferences("dotify_likes", Context.MODE_PRIVATE)
    val all = try { prefs.all } catch (_: Exception) { emptyMap<String, Any?>() }
    val out = ArrayList<LikedTrackEntry>()
    for ((key, value) in all) {
        if (!key.startsWith("like:") || value != true) continue
        val raw = key.removePrefix("like:")
        val metaRaw = all["meta:$raw"] as? String
        if (!metaRaw.isNullOrBlank()) {
            try {
                val o = JSONObject(metaRaw)
                val t = o.optString("title")
                val a = o.optString("artist")
                val ts = o.optLong("ts", 0L)
                if (t.isNotBlank()) {
                    out.add(LikedTrackEntry(t, a, ts))
                    continue
                }
            } catch (_: Exception) {
            }
        }
        val sep = raw.indexOf('|')
        val artistPart = if (sep >= 0) raw.substring(0, sep) else ""
        val titlePart = if (sep >= 0) raw.substring(sep + 1) else raw
        fun cap(s: String): String = s.trim().split(' ').filter { it.isNotEmpty() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
        val t = cap(titlePart)
        val a = cap(artistPart)
        if (t.isNotBlank()) out.add(LikedTrackEntry(t, a, 0L))
    }
    return out.sortedByDescending { it.timestamp }
}

private fun qFmt(ms: Long): String {
    val t = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(t / 60, t % 60)
}

private fun fmtHistoryTime(ts: Long): String {
    if (ts <= 0L) return ""
    return try {
        SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(ts))
    } catch (_: Exception) {
        ""
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackListSheet(
    state: DotifyMediaState,
    accent: Color,
    family: FontFamily?,
    bridge: SystemMediaBridge,
    initialTab: Int = 0,
    onShowLyrics: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var query by remember { mutableStateOf("") }
    var libTick by remember { mutableIntStateOf(0) }
    var histTick by remember { mutableIntStateOf(0) }
    val srcIcon = remember(state.packageName) { bridge.sourceIcon() }

    // если источник не отдал очередь — показываем хотя бы текущий трек
    val baseQueue = if (state.queueItems.isNotEmpty()) state.queueItems else listOf(
        QueueTrackUi(-1L, state.title, state.artist, false, state.durationMs, state.art, true)
    )
    val qLower = query.trim().lowercase()

    val queueList = remember(baseQueue, qLower) {
        if (qLower.isEmpty()) baseQueue
        else baseQueue.filter { it.title.lowercase().contains(qLower) || it.artist.lowercase().contains(qLower) }
    }
    val likedList = remember(libTick, state.isLiked, qLower) {
        val all = loadLikedTracks(ctx)
        if (qLower.isEmpty()) all
        else all.filter { it.title.lowercase().contains(qLower) || it.artist.lowercase().contains(qLower) }
    }
    val historyList = remember(histTick, qLower) {
        val all = TrackHistory.all(ctx)
        if (qLower.isEmpty()) all
        else all.filter { it.title.lowercase().contains(qLower) || it.artist.lowercase().contains(qLower) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = Color(0xEA0B1210),
        contentColor = Color.White
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            // 3-вкладочный переключатель: Очередь | Библиотека | История
            Row(
                Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("Очередь", "Библиотека", "История").forEachIndexed { idx, label ->
                    val sel = tab == idx
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) accent else Color.Transparent)
                            .clickable { tab = idx }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        PText(
                            label,
                            size = 13.sp,
                            weight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) Color(0xFF04140D) else Color.White.copy(alpha = 0.78f),
                            family = family,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // быстрый поиск / фильтрация по трекам
            val fShape = RoundedCornerShape(50)
            Row(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(fShape)
                    .background(Color.White.copy(alpha = 0.09f)).padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.Search, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(20.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) PText("Поиск по трекам", color = Color.White.copy(alpha = 0.4f), family = family, size = 15.sp)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it.take(60) },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 15.sp, fontFamily = family),
                        cursorBrush = SolidColor(accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            when (tab) {
                0 -> {
                    if (state.queueItems.isEmpty()) {
                        PText(
                            "Плеер-источник не отдаёт очередь — показан текущий трек.",
                            size = 12.sp, color = Color.White.copy(alpha = 0.5f), family = family,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                        )
                    }
                    LazyColumn(Modifier.fillMaxWidth().height(500.dp)) {
                        itemsIndexed(queueList, key = { i, t -> "${t.queueId}#$i" }) { _, t ->
                            var menu by remember { mutableStateOf(false) }
                            val weight = remember(t.artist) { TasteStatsTracker.getWeight(ctx, t.artist) }
                            val dim = weight == TasteWeight.NONE
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        if (t.isCurrent || t.queueId < 0) onDismiss()
                                        else if (!bridge.skipToQueueItem(t.queueId)) bridge.next()
                                        if (!t.isCurrent && t.queueId >= 0) onDismiss()
                                    }
                                    .padding(horizontal = 20.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.10f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val art = t.art ?: if (t.isCurrent) state.art else null
                                    if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    else Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (t.isCurrent) {
                                            Icon(Icons.Rounded.Download, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        PText(
                                            t.title.ifBlank { "—" }, size = 16.sp, family = family, maxLines = 1,
                                            color = (if (t.isCurrent) accent else Color.White).copy(alpha = if (dim) 0.4f else 1f),
                                            weight = if (t.isCurrent) FontWeight.Bold else null
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (t.explicit) {
                                            Box(
                                                Modifier.size(15.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.55f)),
                                                contentAlignment = Alignment.Center
                                            ) { PText("E", size = 10.sp, color = Color.Black, weight = FontWeight.Bold, family = family) }
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        PText(
                                            t.artist + if (weight == TasteWeight.MORE) "  ↑" else if (dim) "  · Нет" else "",
                                            size = 14.sp, color = Color.White.copy(alpha = if (dim) 0.3f else 0.6f), family = family, maxLines = 1
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Row(
                                    Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.10f))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (srcIcon != null) Image(srcIcon.asImageBitmap(), null, modifier = Modifier.size(16.dp).clip(CircleShape))
                                    else Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    val dur = if (t.durationMs > 0) t.durationMs else if (t.isCurrent) state.durationMs else 0L
                                    PText(if (dur > 0) qFmt(dur) else "—:—", size = 13.sp, family = family, maxLines = 1)
                                }
                                Box {
                                    IconButton(onClick = { menu = true }) {
                                        Icon(Icons.Rounded.MoreVert, "Меню трека", tint = Color.White.copy(alpha = 0.7f))
                                    }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        DropdownMenuItem(text = { PText("Играть сейчас", color = Color.Unspecified, family = family) }, onClick = {
                                            menu = false
                                            if (!t.isCurrent && t.queueId >= 0) bridge.skipToQueueItem(t.queueId)
                                            onDismiss()
                                        })
                                        DropdownMenuItem(text = { PText("Показать текст", color = Color.Unspecified, family = family) }, onClick = {
                                            menu = false
                                            if (!t.isCurrent && t.queueId >= 0) bridge.skipToQueueItem(t.queueId)
                                            onShowLyrics()
                                            onDismiss()
                                        })
                                        DropdownMenuItem(text = { PText("Открыть в источнике", color = Color.Unspecified, family = family) }, onClick = {
                                            menu = false
                                            if (!bridge.openSource()) Toast.makeText(ctx, "Не удалось открыть источник", Toast.LENGTH_SHORT).show()
                                        })
                                        DropdownMenuItem(text = { PText("Поделиться", color = Color.Unspecified, family = family) }, onClick = {
                                            menu = false
                                            try {
                                                val send = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_TEXT, if (t.artist.isBlank()) t.title else "${t.artist} — ${t.title}")
                                                }
                                                ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            } catch (_: Exception) {
                                            }
                                        })
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PText("Лайкнутые треки: ${likedList.size}", size = 12.sp, color = Color.White.copy(alpha = 0.55f), family = family)
                    }
                    if (likedList.isEmpty()) {
                        Box(Modifier.fillMaxWidth().height(340.dp), contentAlignment = Alignment.Center) {
                            PText("В библиотеке пока пусто — нажми ♥ на понравившемся треке", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family, align = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().height(500.dp)) {
                            itemsIndexed(likedList, key = { i, t -> "${t.artist}|${t.title}#$i" }) { _, item ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            try {
                                                val send = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_TEXT, if (item.artist.isBlank()) item.title else "${item.artist} — ${item.title}")
                                                }
                                                ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            } catch (_: Exception) {
                                            }
                                        }
                                        .padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Favorite, null, tint = accent, modifier = Modifier.size(20.dp))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        PText(item.title, size = 16.sp, weight = FontWeight.SemiBold, family = family, maxLines = 1)
                                        if (item.artist.isNotBlank()) {
                                            PText(item.artist, size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family, maxLines = 1)
                                        }
                                    }
                                    IconButton(onClick = {
                                        SystemMediaBridge.setLikedTrack(ctx, item.artist, item.title, false)
                                        libTick++
                                    }) {
                                        Icon(Icons.Rounded.Favorite, "Убрать из библиотеки", tint = accent, modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PText("Прослушано: ${historyList.size}", size = 12.sp, color = Color.White.copy(alpha = 0.55f), family = family)
                        if (historyList.isNotEmpty()) {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable {
                                        TrackHistory.clear(ctx)
                                        histTick++
                                        Toast.makeText(ctx, "История очищена", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFF6B81), modifier = Modifier.size(16.dp))
                                PText("Очистить историю", size = 12.sp, color = Color(0xFFFF6B81), family = family)
                            }
                        }
                    }
                    if (historyList.isEmpty()) {
                        Box(Modifier.fillMaxWidth().height(340.dp), contentAlignment = Alignment.Center) {
                            PText("История прослушиваний пуста", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family)
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().height(500.dp)) {
                            itemsIndexed(historyList, key = { i, e -> "${e.time}_${e.title}#$i" }) { _, e ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            try {
                                                val send = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_TEXT, if (e.artist.isBlank()) e.title else "${e.artist} — ${e.title}")
                                                }
                                                ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            } catch (_: Exception) {
                                            }
                                        }
                                        .padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.09f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.History, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        PText(e.title.ifBlank { "—" }, size = 16.sp, weight = FontWeight.SemiBold, family = family, maxLines = 1)
                                        if (e.artist.isNotBlank()) {
                                            PText(e.artist, size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family, maxLines = 1)
                                        }
                                    }
                                    val tStr = fmtHistoryTime(e.time)
                                    if (tStr.isNotBlank()) {
                                        PText(tStr, size = 11.sp, color = Color.White.copy(alpha = 0.45f), family = family)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Отдельная шторка «Библиотека и история» для вызова из карточки профиля. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryHistorySheet(
    accent: Color,
    family: FontFamily?,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by remember { mutableIntStateOf(0) } // 0 — Библиотека, 1 — История
    var libTick by remember { mutableIntStateOf(0) }
    var histTick by remember { mutableIntStateOf(0) }

    val likedList = remember(libTick) { loadLikedTracks(ctx) }
    val historyList = remember(histTick) { TrackHistory.all(ctx) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = Color(0xFF10141C),
        contentColor = Color.White
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp)) {
            PText("Библиотека и история", size = 20.sp, weight = FontWeight.Bold, family = family)
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("Библиотека (${likedList.size})", "История (${historyList.size})").forEachIndexed { idx, label ->
                    val sel = tab == idx
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) accent else Color.Transparent)
                            .clickable { tab = idx }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        PText(
                            label,
                            size = 13.sp,
                            weight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) Color(0xFF04140D) else Color.White.copy(alpha = 0.78f),
                            family = family
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            if (tab == 0) {
                if (likedList.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                        PText("Нет лайкнутых треков", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family)
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                        itemsIndexed(likedList, key = { i, t -> "${t.artist}|${t.title}#$i" }) { _, item ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Favorite, null, tint = accent, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    PText(item.title, size = 15.sp, weight = FontWeight.SemiBold, family = family, maxLines = 1)
                                    if (item.artist.isNotBlank()) {
                                        PText(item.artist, size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family, maxLines = 1)
                                    }
                                }
                                IconButton(onClick = {
                                    SystemMediaBridge.setLikedTrack(ctx, item.artist, item.title, false)
                                    libTick++
                                }) {
                                    Icon(Icons.Rounded.Favorite, "Убрать", tint = accent, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            } else {
                if (historyList.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = {
                            TrackHistory.clear(ctx)
                            histTick++
                            Toast.makeText(ctx, "История очищена", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Очистить историю", color = Color(0xFFFF6B81), fontSize = 13.sp)
                        }
                    }
                }
                if (historyList.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                        PText("История прослушиваний пуста", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family)
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                        itemsIndexed(historyList, key = { i, e -> "${e.time}_${e.title}#$i" }) { _, e ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.History, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    PText(e.title.ifBlank { "—" }, size = 15.sp, weight = FontWeight.SemiBold, family = family, maxLines = 1)
                                    if (e.artist.isNotBlank()) {
                                        PText(e.artist, size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family, maxLines = 1)
                                    }
                                }
                                val tStr = fmtHistoryTime(e.time)
                                if (tStr.isNotBlank()) {
                                    PText(tStr, size = 11.sp, color = Color.White.copy(alpha = 0.45f), family = family)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

// ============================ ШТОРКА ЗВУКА ============================

private val EqFreqLabels = listOf("60", "150", "400", "1k", "2.4k", "15k")

private fun dbText(v: Int) = if (v > 0) "+$v" else "$v"

/** Вертикальный капсульный ползунок: перехватывает вертикальный драг, шторка не закрывается и не скроллится. */
@Composable
private fun EqBandSlider(value: Int, onChange: (Int) -> Unit, accent: Color, modifier: Modifier = Modifier) {
    val cb = rememberUpdatedState(onChange)
    Box(
        modifier
            .clip(RoundedCornerShape(27.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .drawBehind {
                val mid = size.height / 2f
                val vy = size.height * (1f - (value + 12) / 24f)
                drawRect(
                    Color(0xFFD9E3DD).copy(alpha = 0.92f),
                    Offset(0f, minOf(mid, vy)),
                    androidx.compose.ui.geometry.Size(size.width, kotlin.math.abs(vy - mid))
                )
                drawLine(
                    Color.Black.copy(alpha = 0.45f),
                    Offset(size.width * 0.3f, mid), Offset(size.width * 0.7f, mid), strokeWidth = 3f
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    fun at(y: Float) {
                        val f = 1f - (y / size.height.toFloat()).coerceIn(0f, 1f)
                        cb.value((f * 24f - 12f).roundToInt().coerceIn(-12, 12))
                    }
                    at(down.position.y)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        at(ch.position.y)
                        ch.consume()
                    }
                }
            }
    )
}

@Composable
private fun ReverbBar(value: Int, onChange: (Int) -> Unit, family: FontFamily?) {
    val cb = rememberUpdatedState(onChange)
    val frac = value / 100f
    Box(
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    fun at(x: Float) {
                        cb.value(((x / size.width.toFloat()).coerceIn(0f, 1f) * 100f).roundToInt())
                    }
                    at(down.position.x)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        at(ch.position.x)
                        ch.consume()
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(Modifier.fillMaxWidth(frac.coerceIn(0.001f, 1f)).fillMaxHeight().clip(RoundedCornerShape(26.dp)).background(Color(0xFFE0E0E8)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            PText("Реверб", size = 18.sp, family = family, color = if (frac > 0.22f) Color(0xFF10141C) else Color.White, modifier = Modifier.weight(1f))
            PText("$value%", size = 18.sp, family = family, color = if (frac > 0.9f) Color(0xFF10141C) else Color.White.copy(alpha = 0.85f))
        }
    }
}

@Composable
private fun SoundChip(
    label: String,
    selected: Boolean,
    family: FontFamily?,
    modifier: Modifier = Modifier,
    activeColor: Color = Color(0xFFEFFBF5),
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier.clip(shape)
            .background(if (selected) activeColor else Color.White.copy(alpha = 0.09f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading?.invoke()
        PText(
            label,
            size = 15.sp,
            family = family,
            maxLines = 1,
            color = if (selected) Color(0xFF10141C) else Color.White.copy(alpha = 0.85f),
            weight = if (selected) FontWeight.SemiBold else null
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SoundSheet(
    state: DotifyMediaState,
    bridge: SystemMediaBridge,
    accent: Color,
    family: FontFamily?,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val trackKey = "${state.artist}|${state.title}".lowercase()
    val s by AudioFxEngine.settingsFlow.collectAsState()
    var presets by remember { mutableStateOf(AudioFxEngine.loadPresets(ctx)) }
    var customSpeed by remember { mutableStateOf(abs(s.speed - 1.0f) > 0.001f && abs(s.speed - 0.85f) > 0.001f && abs(s.speed - 1.2f) > 0.001f) }
    var saved by remember { mutableStateOf(false) }
    var addDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    val status by AudioFxEngine.status.collectAsState()

    LaunchedEffect(saved) {
        if (saved) {
            delay(1800)
            saved = false
        }
    }

    fun update(n: SoundSettings, speedChanged: Boolean = false) {
        AudioFxEngine.apply(n)
        if (speedChanged) bridge.setSpeed(n.speed)
    }

    val builtIn = linkedMapOf(
        "Нейтральный" to List(6) { 0 },
        "Басы" to listOf(8, 6, 2, 0, 0, 0),
        "Высокие" to listOf(0, 0, 0, 2, 6, 8)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = Color(0xF2101612),
        contentColor = Color.White
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---- скорость + кнопка Сбросить ----
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PText("Скорость", size = 20.sp, weight = FontWeight.Bold, family = family, modifier = Modifier.weight(1f))
                if (s.isActive) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(accent.copy(alpha = 0.18f))
                            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .clickable {
                                val hadSpeed = abs(s.speed - 1.0f) > 0.001f
                                customSpeed = false
                                AudioFxEngine.reset()
                                if (hadSpeed) bridge.setSpeed(1.0f)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = "Сбросить", tint = accent, modifier = Modifier.size(16.dp))
                        PText("Сбросить", size = 13.sp, color = accent, weight = FontWeight.SemiBold, family = family)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Slowed" to 0.85f, "Default" to 1.0f, "Speed" to 1.2f).forEach { (label, v) ->
                    val isDefault = abs(v - 1.0f) < 0.001f
                    SoundChip(
                        label = label,
                        selected = !customSpeed && abs(s.speed - v) < 0.001f,
                        family = family,
                        modifier = Modifier.weight(1f),
                        activeColor = if (isDefault) Color(0xFFEFFBF5) else accent
                    ) {
                        customSpeed = false
                        update(s.copy(speed = v), true)
                    }
                }
                SoundChip(
                    label = "Своя 💎",
                    selected = customSpeed,
                    family = family,
                    modifier = Modifier.weight(1f),
                    activeColor = accent
                ) { customSpeed = true }
            }
            if (customSpeed) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = s.speed,
                        onValueChange = { update(s.copy(speed = (it * 100f).roundToInt() / 100f)) },
                        onValueChangeFinished = { bridge.setSpeed(s.speed) },
                        valueRange = 0.5f..2.0f,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    PText("%.2fx".format(s.speed), size = 15.sp, family = family)
                }
            }

            // ---- эквалайзер ----
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PText("Эквалайзер", size = 20.sp, weight = FontWeight.Bold, family = family, modifier = Modifier.weight(1f))
                IconButton(onClick = { newName = ""; addDialog = true }) {
                    Icon(Icons.Rounded.Add, "Сохранить пресет", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (builtIn + presets).forEach { (name, vals) ->
                    val isNeutral = name == "Нейтральный" && vals.all { it == 0 }
                    SoundChip(
                        label = name,
                        selected = s.eq == vals,
                        family = family,
                        activeColor = if (isNeutral) Color(0xFFEFFBF5) else accent
                    ) { update(s.copy(eq = vals)) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (i in 0 until 6) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PText(dbText(s.eq[i]), size = 17.sp, weight = FontWeight.Bold, family = family)
                        EqBandSlider(
                            value = s.eq[i],
                            onChange = { v -> if (v != s.eq[i]) update(s.copy(eq = s.eq.toMutableList().also { it[i] = v })) },
                            accent = accent,
                            modifier = Modifier.width(54.dp).height(220.dp)
                        )
                        PText(EqFreqLabels[i], size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family)
                    }
                }
            }

            // ---- пространство ----
            PText("Пространство", size = 20.sp, weight = FontWeight.Bold, family = family)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Обычный", "8D", "16D").forEachIndexed { i, label ->
                    SoundChip(
                        label = label,
                        selected = s.space == i,
                        family = family,
                        modifier = Modifier.weight(if (i == 0) 1.6f else 1f),
                        activeColor = if (i == 0) Color(0xFFEFFBF5) else accent
                    ) { update(s.copy(space = i)) }
                }
            }
            ReverbBar(s.reverb, { update(s.copy(reverb = it)) }, family)

            // ---- запомнить ----
            val rShape = RoundedCornerShape(28.dp)
            Row(
                Modifier.fillMaxWidth().clip(rShape)
                    .background(if (saved) accent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.10f))
                    .clickable {
                        AudioFxEngine.remember(ctx, trackKey, s)
                        saved = true
                        Toast.makeText(ctx, "Звук сохранён для трека и как профиль по умолчанию", Toast.LENGTH_SHORT).show()
                    }
                    .padding(vertical = 18.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (saved) Icons.Rounded.Check else Icons.Rounded.BookmarkBorder, null,
                    tint = if (saved) Color(0xFF04140D) else Color.White, modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(10.dp))
                PText(
                    if (saved) "Сохранено" else "Запомнить", size = 20.sp, family = family,
                    color = if (saved) Color(0xFF04140D) else Color.White
                )
            }
            if (status.isNotBlank()) {
                PText(status, size = 11.sp, color = Color.White.copy(alpha = 0.55f), family = family, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (addDialog) {
        AlertDialog(
            onDismissRequest = { addDialog = false },
            containerColor = Color(0xFF111614),
            title = { Text("Свой пресет", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it.take(16) }, singleLine = true,
                    label = { Text("Название") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        AudioFxEngine.savePreset(ctx, newName, s.eq)
                        presets = AudioFxEngine.loadPresets(ctx)
                    }
                    addDialog = false
                }) { Text("Сохранить", color = accent) }
            },
            dismissButton = { TextButton(onClick = { addDialog = false }) { Text("Отмена") } }
        )
    }
}
