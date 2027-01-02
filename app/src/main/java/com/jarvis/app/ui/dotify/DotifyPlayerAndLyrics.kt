package com.jarvis.app.ui.dotify

import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Download
import com.jarvis.app.island.IslandAi
import com.jarvis.app.JarvisApp
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Immutable
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subject
import com.jarvis.app.ui.theme.J
import com.jarvis.app.ui.WeatherLayer
import com.jarvis.app.island.Feature
import com.jarvis.app.ui.TierGate
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.QueueMusic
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
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import com.jarvis.app.cloud.Tier
import com.jarvis.app.island.DailyQuota
import com.jarvis.app.island.Lyrics
import com.jarvis.app.island.LyricsRepository
import com.jarvis.app.island.LyricsTranslator
import com.jarvis.app.island.TrackHistory
import com.jarvis.app.player.JarvisAudioPlayer
import com.jarvis.app.ui.LocalJarvisBuiltInPlayer
import com.jarvis.app.lyrics.LyricsClock
import com.jarvis.app.lyrics.LyricsOffsets
import com.jarvis.app.lyrics.lyricsTrackKey
import com.jarvis.app.lyrics.toSyncedLines
import com.jarvis.app.ui.lyrics.DotifyBirfortLyricsPane
import com.jarvis.app.ui.lyrics.DotifyLyricsControlSheet
import com.jarvis.app.ui.lyrics.LyricsPrefs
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
 * Единый набор органов управления для DotifyNowPlayingSheet: внешние плееры (SystemControls поверх
 * SystemMediaBridge) и встроенный Media3-плеер (BuiltInControls) выглядят и работают в одном экране.
 */
interface NowPlayingControls : MiniTransport {
    fun seekTo(ms: Long)
    fun currentPositionMs(): Long
    /**
     * Якорь позиции для синхронизации текста (см. LyricsClock). По умолчанию — «позиция только что получена»;
     * источники с настоящей меткой времени (ExoPlayer, MediaSession) переопределяют.
     */
    fun playbackAnchor(isPlaying: Boolean, speed: Float, durationMs: Long): com.jarvis.app.lyrics.PlaybackAnchor =
        com.jarvis.app.lyrics.PlaybackAnchor.reported(currentPositionMs(), isPlaying, speed, durationMs)
    fun setRepeat(on: Boolean)
    fun setShuffle(on: Boolean)
    fun flag(kind: String): Boolean
    fun toggleFlag(kind: String): Boolean
    fun openSource(): Boolean
    fun sourceIcon(): android.graphics.Bitmap?
    /** Кнопка офлайна есть только у встроенного плеера. */
    val supportsOfflineCache: Boolean get() = false
    fun offlineTrack(): com.jarvis.app.v101.JarvisTrack? = null
}

class SystemControls(private val bridge: SystemMediaBridge) : NowPlayingControls {
    override fun next() = bridge.next()
    override fun previous() = bridge.previous()
    override fun togglePlayPause() = bridge.togglePlayPause()
    override fun toggleLike() = bridge.toggleLike()
    override fun seekTo(ms: Long) = bridge.seekTo(ms)
    override fun currentPositionMs(): Long = bridge.currentPositionMs()
    override fun playbackAnchor(isPlaying: Boolean, speed: Float, durationMs: Long) =
        bridge.playbackAnchor(durationMs) ?: super.playbackAnchor(isPlaying, speed, durationMs)
    override fun setRepeat(on: Boolean) = bridge.setRepeat(on)
    override fun setShuffle(on: Boolean) = bridge.setShuffle(on)
    override fun flag(kind: String): Boolean = bridge.flag(kind)
    override fun toggleFlag(kind: String): Boolean = bridge.toggleFlag(kind)
    override fun openSource(): Boolean = bridge.openSource()
    override fun sourceIcon(): android.graphics.Bitmap? = bridge.sourceIcon()
}

/**
 * Полноэкранный плеер «Сейчас играет»: ⌄ / капсула очереди / ⋮, обложка (Стандартный · Пластинка · Большой,
 * «обложка в обложке»), заголовок, ползунок (7 стилей + свой бегунок), стеклянная капсула управления,
 * реакции, источник, «T» (текст) и быстрые настройки. Тариф влияет только на лимиты.
 * Фон — DotifyAmbientBackground (переливы обложки + лепестки); экран без прокрутки, центр берёт остаток по weight.
 * [controls] — общий адаптер: null = внешний плеер через [bridge], иначе, например, встроенный Jarvis Player.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DotifyNowPlayingSheet(
    state: DotifyMediaState,
    bridge: SystemMediaBridge,
    accentColor: Color,
    theme: ThemeController,
    tier: Tier,
    controls: NowPlayingControls? = null,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val ctl = remember(bridge, controls) { controls ?: SystemControls(bridge) }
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
    var showWave by remember { mutableStateOf(false) } // выбор стиля ползунка, открывается из ⋮
    var showSound by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    val parallaxOn by ps.lyricsParallax.flow.collectAsState()
    // датчик работает только на странице текста
    val parallax = com.jarvis.app.ui.lyrics.rememberLyricsParallax(enabled = parallaxOn == 1 && page == 1)
    val trackKey = lyricsTrackKey(state.artist, state.title)
    val (shownPlaying, flipPlaying) = rememberOptimistic(state.isPlaying, Unit)
    val (shownLiked, flipLiked) = rememberOptimistic(state.isLiked, trackKey)
    val (shownRepeat, flipRepeat) = rememberOptimistic(state.repeatOn, Unit)
    val (shownShuffle, flipShuffle) = rememberOptimistic(state.shuffleOn, Unit)
    var disliked by remember(trackKey) { mutableStateOf(ctl.flag("dis")) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun tick() = haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    val builtInBuffering by com.jarvis.app.player.JarvisAudioPlayer.isBuffering.collectAsState()
    val buffering = ctl.supportsOfflineCache && builtInBuffering
    val srcIcon = remember(state.packageName) { ctl.sourceIcon() }

    LaunchedEffect(state.title, state.artist, state.isPlaying, state.durationMs, page) {
        while (true) {
            if (!dragging) position = ctl.currentPositionMs()
            delay(if (page == 1) 250L else 400L)
        }
    }

    val spin = rememberInfiniteTransition(label = "cover")
    val angle = spin.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart),
        label = "angle"
    )

    val runAction: (Int) -> Unit = { a ->
        performGesture(
            a, bridge,
            onLyrics = { page = if (page == 1) 0 else 1 },
            onQueue = { queueInitialTab = 0; showQueue = true },
            transport = ctl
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
        .coverSwipe(onLeft = { runActionState(swL) }, onRight = { runActionState(swR) })
        .pointerInput(Unit) {
            detectTapGestures(onTap = {
                tapCount += 1
                tapStamp = System.nanoTime()
            })
        }

    BackHandler(onBack = onDismiss)

    Box(Modifier.fillMaxSize().zIndex(30f).background(androidx.compose.ui.graphics.lerp(J().bg, Color.Black, if (J().dark) 0.4f else 0.92f))) {
        // ---- живой фон: переливы обложки + лепестки (стиль «Нет» оставляет ровный тёмный фон) ----
        if (effBg != 1) {
            // фон едет против текста; лёгкий запас масштаба прячет края
            DotifyAmbientBackground(state.art, theme, Modifier.fillMaxSize().graphicsLayer {
                val s = 1f + 0.08f * parallax.amount.floatValue
                scaleX = s
                scaleY = s
                translationX = -parallax.tiltX.floatValue * 14.dp.toPx()
                translationY = -parallax.tiltY.floatValue * 8.dp.toPx()
            })
            WeatherLayer(false, Modifier.fillMaxSize(), strength = if (page == 1) 0.6f else 1f)
            // на странице текста затемняем фон: яркие лепестки не должны перекрывать белые буквы
            if (page == 1) {
                Box(Modifier.fillMaxSize().background(Color(0xFF080A0F).copy(alpha = 0.48f)))
            }
        }

        // Без внешнего скролла: верх и низ имеют фиксированную высоту, центр забирает остаток по weight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 560.dp)
                .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 700) 2.dp else 6.dp)
        ) {
            // ---- верхняя панель: ⌄ · «Плейлист [N]» (в режиме текста — мини-капсула трека) · ⋮ ----
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Свернуть", tint = Color.White, modifier = Modifier.size(32.dp))
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (page == 1) {
                        MiniCapsule(state, accentColor, edge, family)
                    } else {
                        val cap = RoundedCornerShape(50)
                        Row(
                            Modifier.clip(cap).background(Color.White.copy(alpha = 0.10f)).border(1.dp, edge, cap)
                                .clickable { queueInitialTab = 0; showQueue = true }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.QueueMusic, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
                            PText(state.queueTitle.ifBlank { "Плеер" }, size = 17.sp, weight = FontWeight.Bold, family = family, maxLines = 1, modifier = Modifier.widthIn(max = 130.dp))
                            Box(Modifier.size(26.dp).clip(CircleShape).background(accentColor), contentAlignment = Alignment.Center) {
                                PText(maxOf(1, state.queueItems.size, state.queue.size).toString(), size = 13.sp, color = Color.Black, weight = FontWeight.Bold, family = family)
                            }
                        }
                    }
                }
                com.jarvis.app.ui.listen.RoomEntryButton(accentColor)
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Меню", tint = Color.White)
                    }
                    if (showMenu) com.jarvis.app.ui.TrackSheet(
                        track = com.jarvis.app.ui.waveSeedTrack(state.artist, state.title),
                        onDismiss = { showMenu = false },
                        onArtist = onDismiss,
                        extra = listOf(
                            "Библиотека и история" to { queueInitialTab = 1; showQueue = true },
                            "Открыть источник" to {
                                if (!ctl.openSource()) Toast.makeText(ctx, "Не удалось открыть источник", Toast.LENGTH_SHORT).show()
                            },
                            "Итоги года ${YearRecapStore.targetYear()}" to { YearRecapController.open() },
                            "Параллакс текста: ${if (parallaxOn == 1) "вкл" else "выкл"}" to { ps.lyricsParallax.value = 1 - parallaxOn },
                            "Оформление плеера" to { showQuick = true },
                            "Стиль ползунка" to { showWave = true },
                            "Свернуть" to { onDismiss() }
                        )
                    )
                }
            }

            // ---- центральная зона: забирает всё свободное место (weight), ничего не прокручивается ----
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (page == 1) {
                    LyricsPane(
                        parallax = parallax,
                        state = state,
                        anchorProvider = {
                            ctl.playbackAnchor(
                                state.isPlaying,
                                if (state.packageName == ctx.packageName) soundSettings.speed else 1f,
                                state.durationMs
                            )
                        },
                        accent = accentColor,
                        family = family, tier = tier,
                        onSeek = { ms -> ctl.seekTo(ms); position = ms },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    val vinyl = effPlayerStyle == 1
                    val titleOnTop = vinyl || titlePos == 2
                    val titleAlign = if (titlePos == 1) 1 else 0
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
                    ) {
                        if (titleOnTop) TrackTitle(state, titleAlign, family)
                        // обложка/пластинка вписывается в остаток высоты: сторона = min(ширина, высота)
                        BoxWithConstraints(
                            Modifier.weight(1f).fillMaxWidth().then(coverGestures),
                            contentAlignment = Alignment.Center
                        ) {
                            val side = minOf(maxWidth, maxHeight)
                            val (_, glow) = com.jarvis.app.ui.lyrics.rememberArtworkPaletteColors(state.art, defaultAccent = accentColor)
                            val glowColor by androidx.compose.animation.animateColorAsState(glow, tween(700), label = "coverGlow")
                            val scale by androidx.compose.animation.core.animateFloatAsState(
                                if (state.isPlaying) 1f else 0.91f,
                                androidx.compose.animation.core.spring(dampingRatio = 0.7f), label = "coverScale"
                            )
                            Box(
                                Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.drawBehind {
                                    val r = size.maxDimension * 0.68f
                                    drawCircle(Brush.radialGradient(listOf(glowColor.copy(alpha = 0.5f), Color.Transparent), radius = r), r)
                                }
                            ) {
                                CoverArea(state, effPlayerStyle, coverInCover, accentColor, Color.White.copy(alpha = 0.08f), { angle.value }, side * 0.92f)
                            }
                        }
                        if (!titleOnTop) TrackTitle(state, titleAlign, family)
                    }
                }
            }

            // ---- ползунок + время + «Далее» ----
            // на экране текста цвет ползунка берётся из обложки и меняется плавно
            val (_, coverAccent) = com.jarvis.app.ui.lyrics.rememberArtworkPaletteColors(state.art, defaultAccent = accentColor)
            val lyricsSeekColor by androidx.compose.animation.animateColorAsState(
                coverAccent, androidx.compose.animation.core.tween(600), label = "lyrics_seek"
            )
            val frac = if (state.durationMs > 0L) {
                if (dragging) dragFrac else (position.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f
            if (dragging) Box(
                Modifier.fillMaxWidth(),
                contentAlignment = androidx.compose.ui.BiasAlignment(dragFrac * 2f - 1f, 0f)
            ) { TimeText(fmtTime((dragFrac * state.durationMs).toLong()), accentColor) }
            if (buffering) androidx.compose.material3.LinearProgressIndicator(
                Modifier.fillMaxWidth().height(2.dp), color = accentColor.copy(alpha = 0.7f), trackColor = Color.Transparent
            )
            JarvisSeekBar(
                style = effSeek, fraction = frac, accent = if (page == 1) lyricsSeekColor else accentColor, playing = state.isPlaying, thumb = thumbImg,
                interactive = state.durationMs > 0L,
                onDrag = { dragging = true; dragFrac = it },
                onCommit = { f ->
                    if (state.durationMs > 0L) {
                        val target = (f * state.durationMs).toLong()
                        ctl.seekTo(target)
                        position = target
                    }
                    dragging = false
                }
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TimeText(
                    fmtTime(if (dragging) (dragFrac * state.durationMs).toLong() else position),
                    if (dragging) accentColor else Color.White.copy(alpha = 0.7f)
                )
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    val pill = RoundedCornerShape(50)
                    val curIdx = state.queueItems.indexOfFirst { it.isCurrent }
                    val nextItem = if (state.shuffleOn) state.queueItems.firstOrNull { "${it.artist} - ${it.title}" == state.nextTrackHint }
                    else if (curIdx >= 0) state.queueItems.getOrNull(curIdx + 1) else null
                    val nextArt = rememberTrackArtwork(nextItem?.artist.orEmpty(), nextItem?.title.orEmpty(), nextItem?.art)
                    Row(
                        Modifier.padding(horizontal = 34.dp).widthIn(max = 190.dp).clip(pill).background(Color.White.copy(alpha = 0.10f))
                            .border(1.dp, edge, pill).clickable { queueInitialTab = 0; showQueue = true }
                            .padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(24.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                            if (nextArt != null) Image(nextArt.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else Icon(Icons.Rounded.QueueMusic, null, tint = accentColor, modifier = Modifier.size(14.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        PText(
                            if (state.nextTrackHint.isNotBlank()) "Далее: ${state.nextTrackHint}" else "Очередь",
                            size = 14.sp, family = family, maxLines = 1
                        )
                    }
                    if (state.title.isNotBlank()) IconButton(
                        onClick = {
                            com.jarvis.app.player.JarvisAudioPlayer.startWave(
                                com.jarvis.app.player.WaveMood.ALL,
                                seedTrack = com.jarvis.app.ui.waveSeedTrack(state.artist, state.title),
                                ctx = ctx.applicationContext
                            )
                        },
                        modifier = Modifier.align(Alignment.CenterEnd).size(32.dp)
                    ) { Icon(Icons.Rounded.Waves, "Волна по треку", tint = accentColor, modifier = Modifier.size(20.dp)) }
                }
                TimeText(fmtTime(state.durationMs), Color.White.copy(alpha = 0.7f))
            }

            // ---- большая стеклянная капсула управления ----
            val ctlShape = RoundedCornerShape(44.dp)
            Row(
                Modifier.fillMaxWidth().clip(ctlShape).background(Color.White.copy(alpha = 0.10f)).border(1.dp, edge, ctlShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { flipRepeat(); ctl.setRepeat(!shownRepeat) }, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Rounded.Repeat, "Повтор", tint = if (shownRepeat) accentColor else Color.White.copy(alpha = 0.55f), modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = { tick(); ctl.previous() }, modifier = Modifier.size(46.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Назад", tint = Color.White, modifier = Modifier.size(34.dp))
                }
                Box(contentAlignment = Alignment.Center) {
                    PlayButton(shownPlaying, playShape, accentColor) { tick(); flipPlaying(); ctl.togglePlayPause() }
                    if (buffering) androidx.compose.material3.CircularProgressIndicator(
                        Modifier.size(54.dp), color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.dp
                    )
                }
                IconButton(onClick = { tick(); ctl.next() }, modifier = Modifier.size(46.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Вперёд", tint = Color.White, modifier = Modifier.size(34.dp))
                }
                IconButton(onClick = { flipShuffle(); ctl.setShuffle(!shownShuffle) }, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Rounded.Shuffle, "Перемешать", tint = if (shownShuffle) accentColor else Color.White.copy(alpha = 0.55f), modifier = Modifier.size(24.dp))
                }
            }

            // ---- лайк / дизлайк / прослушано · источник, ниже полоска вкладок ----
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val capShape = RoundedCornerShape(50)
                Row(
                    Modifier.clip(capShape).background(Color.White.copy(alpha = 0.10f)).border(1.dp, edge, capShape).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { flipLiked(); ctl.toggleLike() }, modifier = Modifier.size(42.dp)) {
                        Icon(
                            if (shownLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Нравится",
                            tint = if (shownLiked) accentColor else Color.White.copy(alpha = 0.75f), modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = { disliked = ctl.toggleFlag("dis") }, modifier = Modifier.size(42.dp)) {
                        Icon(Icons.Rounded.HeartBroken, "Не нравится", tint = if (disliked) Color(0xFFFF5C7A) else Color.White.copy(alpha = 0.75f), modifier = Modifier.size(22.dp))
                    }
                    if (ctl.supportsOfflineCache) ctl.offlineTrack()?.let { OfflineButton(it) }
                }
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)).border(1.dp, edge, CircleShape)
                            .clickable {
                                if (!ctl.openSource()) Toast.makeText(ctx, "Источник недоступен", Toast.LENGTH_SHORT).show()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (srcIcon != null) Image(srcIcon.asImageBitmap(), "Источник", modifier = Modifier.size(26.dp).clip(CircleShape))
                        else Icon(Icons.Rounded.OpenInNew, "Источник", tint = Color.White, modifier = Modifier.size(22.dp))
                    }
            }
            PlayerTabStrip(
                listOf(
                    PlayerTab("Очередь", Icons.Rounded.QueueMusic, showQueue) { queueInitialTab = 0; showQueue = true },
                    PlayerTab("Текст", Icons.Rounded.Subject, page == 1) { page = if (page == 1) 0 else 1 },
                    PlayerTab("Эквалайзер", Icons.Rounded.Tune, soundSettings.isActive) { showSound = true },
                    PlayerTab("Поделиться", Icons.Rounded.Share, false) { shareTrackText(ctx, state.artist, state.title) }
                ),
                accentColor
            )
        }
    }

    if (showQueue) {
        // позиция воспроизведения в шторку не попадает; очередь обновляется только когда реально изменилась
        val queueSignature = state.queueItems.map { listOf(it.queueId, it.title, it.artist, it.durationMs, it.isCurrent, it.art != null) }
        val stableQueue = remember(queueSignature) { state.queueItems }
        TrackListSheet(
            state = TrackSheetData(state.title, state.artist, state.art, state.isLiked, state.packageName, state.durationMs, stableQueue),
            accent = accentColor,
            family = family,
            bridge = bridge,
            initialTab = queueInitialTab,
            onShowLyrics = { page = 1 },
            onDismiss = { showQueue = false }
        )
    }
    if (showWave) SeekStylePickerSheet(theme, tier, accentColor) { showWave = false }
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
        val titleText = state.title.ifBlank { "Ничего не играет" }
        // длинные названия уменьшаем, но всегда одна строка — заголовок не выдавливает нижние панели
        val titleSize = when {
            titleText.length <= 18 -> 28.sp
            titleText.length <= 28 -> 24.sp
            else -> 20.sp
        }
        PText(
            titleText, size = titleSize, weight = FontWeight.Bold, family = family,
            maxLines = 1, align = if (start) TextAlign.Start else TextAlign.Center, lineHeight = titleSize * 1.2f,
            modifier = Modifier.marqueeFade()
        )
        if (state.artist.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (start) Arrangement.Start else Arrangement.Center
            ) {
                // раньше «E» рисовалась всегда; теперь только у explicit-трека
                val playing by com.jarvis.app.player.JarvisAudioPlayer.currentTrack.collectAsState()
                val note by com.jarvis.app.player.JarvisAudioPlayer.sourceNote.collectAsState()
                val same = playing.title == state.title && playing.artist == state.artist
                if (same && playing.isExplicit) {
                    com.jarvis.app.ui.catalog.ExplicitBadge()
                    Spacer(Modifier.width(8.dp))
                }
                Box(Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    val a = state.art
                    if (a != null) Image(a.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(8.dp))
                PText(
                    state.artist, size = 18.sp, color = Color.White.copy(alpha = 0.65f), family = family, maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false).clickable { com.jarvis.app.ui.catalog.ArtistNav.open(state.artist) }
                )
                if (same && note in listOf("YouTube", "SoundCloud", "Audius")) {
                    Spacer(Modifier.width(8.dp))
                    PText(if (note == "YouTube") "YT" else note, size = 11.sp, color = Color.White.copy(alpha = 0.5f), family = family, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun CoverArea(
    state: DotifyMediaState, style: Int, inCover: Boolean, accent: Color, edge: Color, angle: () -> Float,
    side: androidx.compose.ui.unit.Dp
) {
    val art = state.art
    when (style) {
        1 -> { // пластинка: вращающийся диск + неподвижный перелив-блик поверх
            val d = side * 0.94f
            Box(Modifier.size(d), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = if (state.isPlaying) angle() else 0f }
                        .clip(CircleShape)
                        .background(
                            Brush.sweepGradient(
                                listOf(
                                    accent.copy(alpha = 0.55f), Color(0xFF141A26), accent.copy(alpha = 0.25f),
                                    Color(0xFF141A26), accent.copy(alpha = 0.55f)
                                )
                            )
                        )
                        .border(1.dp, edge, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val r = size.minDimension / 2f
                        var k = 0.46f
                        while (k < 0.98f) {
                            drawCircle(Color.White.copy(alpha = 0.05f), radius = r * k, style = Stroke(width = 1f))
                            k += 0.045f
                        }
                    }
                    Box(
                        Modifier.fillMaxSize(0.40f).clip(CircleShape).background(accent.copy(alpha = 0.25f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(32.dp))
                    }
                    Box(
                        Modifier.size(14.dp).clip(CircleShape).background(Color(0xFF0C0F16)).border(1.dp, accent.copy(alpha = 0.6f), CircleShape)
                    )
                }
                // перелив: световые сектора не вращаются вместе с диском, поэтому пластинка «блестит»
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.sweepGradient(
                            0f to Color.Transparent,
                            0.10f to Color.White.copy(alpha = 0.20f),
                            0.22f to Color.Transparent,
                            0.58f to Color.Transparent,
                            0.70f to accent.copy(alpha = 0.22f),
                            0.84f to Color.Transparent,
                            1f to Color.Transparent
                        ),
                        radius = size.minDimension / 2f
                    )
                }
            }
        }
        else -> { // стандартный и большой: одна чистая обложка с цветной тенью
            val shape = RoundedCornerShape(24.dp)
            Box(
                Modifier.size(side)
                    .shadow(20.dp, shape, ambientColor = accent, spotColor = accent)
                    .clip(shape).background(Color(0xFF141A26)),
                contentAlignment = Alignment.Center
            ) {
                if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(64.dp))
            }
        }
    }
}

/** Один переключатель тарифной проверки офлайна. */
private const val OFFLINE_GATE = true

@Composable
private fun OfflineButton(t: com.jarvis.app.v101.JarvisTrack) {
    val ctx = LocalContext.current
    val uri = t.streamUri ?: return
    if (!com.jarvis.app.player.StreamResolver.isResolveUri(uri)) return
    val music = remember(t.id, t.title, t.artist) {
        val source = com.jarvis.app.music.MusicSource.values().firstOrNull { it.name == t.id.substringBefore(':') }
        com.jarvis.app.music.MusicTrack(
            source ?: com.jarvis.app.music.MusicSource.LOCAL,
            if (source != null) t.id.substringAfter(':') else t.id,
            t.title, t.artist, coverUrl = t.artworkUrl, durationMs = t.durationMs, isExplicit = t.isExplicit
        )
    }
    val flow = remember(music.id) { com.jarvis.app.player.OfflineDownloads.badgeStateFlow(ctx.applicationContext, music) }
    // key: при смене трека не показываем значок предыдущего
    val state = androidx.compose.runtime.key(music.id) {
        val s by flow.collectAsState(initial = com.jarvis.app.player.CacheBadgeState.None)
        s
    }
    IconButton(
        onClick = {
            val app = ctx.applicationContext
            when (state) {
                is com.jarvis.app.player.CacheBadgeState.Downloading -> com.jarvis.app.player.OfflineDownloads.cancel(music)
                com.jarvis.app.player.CacheBadgeState.OfflineDone -> com.jarvis.app.player.OfflineDownloads.remove(app, music)
                else -> if (!OFFLINE_GATE || com.jarvis.app.ui.TierGate.check(com.jarvis.app.island.Feature.OFFLINE_DOWNLOAD))
                    com.jarvis.app.player.OfflineDownloads.download(app, music)
            }
        },
        modifier = Modifier.size(42.dp)
    ) {
        val m = Modifier.size(22.dp)
        when (state) {
            com.jarvis.app.player.CacheBadgeState.None ->
                Icon(Icons.Rounded.Download, "Сохранить в кэш/офлайн", tint = Color.White.copy(alpha = 0.72f), modifier = m)
            com.jarvis.app.player.CacheBadgeState.LruCached ->
                Icon(Icons.Rounded.Done, "Есть во временном кэше. Нажми, чтобы закрепить офлайн", tint = Color(0xFFB7F7CF).copy(alpha = 0.9f), modifier = m)
            is com.jarvis.app.player.CacheBadgeState.Downloading ->
                if (state.progress < 0f) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                else androidx.compose.material3.CircularProgressIndicator(progress = { state.progress }, modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
            com.jarvis.app.player.CacheBadgeState.OfflineDone ->
                Icon(Icons.Rounded.DoneAll, "Скачано в офлайн", tint = Color(0xFF22C55E), modifier = m)
        }
    }
}

@Composable
private fun PlayButton(playing: Boolean, shape: Int, accent: Color, onClick: () -> Unit) {
    val icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    when (shape) {
        1, 2, 3 -> {
            val sh = when (shape) { 1 -> CircleShape; 2 -> RoundedCornerShape(22.dp); else -> RoundedCornerShape(50) }
            val w = if (shape == 3) 86.dp else 58.dp
            Box(Modifier.width(w).height(58.dp).clip(sh).background(accent).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
                Icon(icon, if (playing) "Пауза" else "Играть", tint = Color.Black, modifier = Modifier.size(34.dp))
            }
        }
        else -> GlassPlayButton(playing, onClick)
    }
}

@Composable
private fun MiniCapsule(state: DotifyMediaState, accent: Color, edge: Color, family: FontFamily?) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.widthIn(max = 320.dp).clip(shape).background(Color.White.copy(alpha = 0.08f)).border(1.dp, edge, shape)
            .padding(start = 5.dp, end = 16.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            val a = state.art
            if (a != null) Image(a.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f, fill = false)) {
            PText(state.title.ifBlank { "—" }, size = 15.sp, weight = FontWeight.Bold, family = family, maxLines = 1)
            if (state.artist.isNotBlank()) {
                PText(state.artist, size = 12.sp, color = Color.White.copy(alpha = 0.65f), family = family, maxLines = 1)
            }
        }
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

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Color(0xF5111316), contentColor = Color.White) {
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
                itemsIndexed(items, key = { i, t -> "$i:${t.hashCode()}" }, contentType = { _, _ -> "track_row" }) { i, t ->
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

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Color(0xF5111316), contentColor = Color.White) {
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
    parallax: com.jarvis.app.ui.lyrics.LyricsParallaxState,
    state: DotifyMediaState,
    /** Свежий якорь позиции трека: вызывается с главного потока, дешёвый (см. LyricsClock). */
    anchorProvider: () -> com.jarvis.app.lyrics.PlaybackAnchor,
    accent: Color,
    family: FontFamily?,
    tier: Tier,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val prefs = remember { LyricsPrefs.get(ctx) }
    val highlightMode by prefs.syncMode.collectAsState()
    val fontSizeStep by prefs.fontSizeStep.collectAsState()
    val alignStyle by prefs.alignStyle.collectAsState()
    val animStyle by prefs.animStyle.collectAsState()
    val glowStyle by prefs.glowStyle.collectAsState()
    val lyricsFontStyle by prefs.fontStyle.collectAsState()
    val lyricsTextAlign by prefs.textAlign.collectAsState()
    val inactiveAlpha by prefs.inactiveAlpha.collectAsState()
    val lyricsKey = lyricsTrackKey(state.artist, state.title)
    val offsetRevision by com.jarvis.app.lyrics.LyricsOffsets.revision.collectAsState()
    var offsetMs by remember(lyricsKey, offsetRevision) { mutableLongStateOf(prefs.getTrackOffsetMs(lyricsKey)) }
    // ЕДИНЫЕ часы текста: свои на каждый трек (старый снимок позиции чужого трека не доживёт до нового)
    val provider by rememberUpdatedState(anchorProvider)
    val clock = remember(lyricsKey) { LyricsClock().also { it.submit(anchorProvider()) } }
    var seekPulse by remember { mutableIntStateOf(0) }
    // Якорь обновляется каждые 200 мс и сразу — при паузе/старте и перемотке. Это НЕ State: рекомпозиции нет.
    LaunchedEffect(clock, state.isPlaying, seekPulse) {
        while (true) {
            clock.submit(provider())
            delay(200L)
        }
    }
    var showControls by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }
    val reload = {
        LyricsRepository.invalidate(state.artist, state.title)
        reloadTick += 1
    }

    // Умная автосинхронизация (CORE+) и перевод (CORE+)
    val isCore = tier.atLeast(Tier.CORE)
    var syncing by remember { mutableStateOf(false) }
    var syncTick by remember { mutableIntStateOf(0) }
    val forceSync = remember { booleanArrayOf(false) }
    val requestSync = {
        if (!isCore) {
            Toast.makeText(ctx, "Умная автосинхронизация доступна с тарифа CORE", Toast.LENGTH_SHORT).show()
        } else if (!syncing) {
            forceSync[0] = true
            syncTick += 1
        }
    }

    val ui by produceState<LyricsUi>(LyricsUi.Loading, state.title, state.artist, state.durationMs, reloadTick, syncTick, isCore) {
        if (state.title.isBlank()) { value = LyricsUi.Empty; return@produceState }
        val force = forceSync[0]
        forceSync[0] = false
        // при принудительном пересчёте оставляем текущий текст на экране
        if (!force) value = LyricsUi.Loading
        val persisted = if (isCore && !force) LyricsRepository.loadSynced(ctx, state.artist, state.title) else null
        val cached = persisted ?: if (force) null else LyricsRepository.cached(state.artist, state.title)
        if (!force && cached == null && !DailyQuota.tryConsume(ctx, "lyrics", tier.limits.lyricsPerDay)) {
            value = LyricsUi.Limit
            return@produceState
        }
        val res = if (force) null else try {
            cached ?: LyricsRepository.resolve(state.artist, state.title, state.durationMs)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val base = res?.lyrics?.takeIf { it.lines.isNotEmpty() }
        if (base != null) value = LyricsUi.Ready(base)
        else if (!force) { value = LyricsUi.Empty; return@produceState }
        // тексты без таймкодов на CORE/APEX синхронизируются автоматически (результат кэшируется на диск)
        if (isCore && (force || base?.virtual == true)) {
            syncing = true
            try {
                val up = try {
                    LyricsRepository.resolveSmart(ctx, state.artist, state.title, state.durationMs, tier, force)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                up?.lyrics?.takeIf { it.lines.isNotEmpty() }?.let { value = LyricsUi.Ready(it) }
                if (force) {
                    val msg = if (up?.lyrics?.autoSynced == true) "Текст синхронизирован" else "Не удалось улучшить синхронизацию"
                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                }
            } finally {
                syncing = false
            }
        }
    }

    var showTranslation by remember(lyricsKey) { mutableStateOf(false) }
    var translating by remember(lyricsKey) { mutableStateOf(false) }
    var translation by remember(lyricsKey) { mutableStateOf<List<String>?>(null) }
    val readyLyrics = (ui as? LyricsUi.Ready)?.lyrics
    LaunchedEffect(readyLyrics, showTranslation, lyricsKey) {
        translation = null
        if (!showTranslation || readyLyrics == null) return@LaunchedEffect
        val texts = readyLyrics.lines.map { it.text }
        LyricsTranslator.cached(ctx, lyricsKey, texts)?.let { translation = it; return@LaunchedEffect }
        if (!isCore) { showTranslation = false; return@LaunchedEffect }
        val ownKey = (ctx.applicationContext as? JarvisApp)?.let { IslandAi.hasKey(it) } == true
        if (!ownKey && !DailyQuota.tryConsume(ctx, "lyrics_ai", tier.limits.aiRequestsPerDay)) {
            Toast.makeText(ctx, "Лимит запросов на сегодня исчерпан (${tier.label}: ${tier.limits.aiRequestsPerDay}/день)", Toast.LENGTH_SHORT).show()
            showTranslation = false
            return@LaunchedEffect
        }
        translating = true
        try {
            val res = LyricsTranslator.translate(ctx, lyricsKey, texts)
            if (res == null) {
                Toast.makeText(ctx, "Не удалось перевести текст", Toast.LENGTH_SHORT).show()
                showTranslation = false
            } else {
                translation = res
            }
        } finally {
            translating = false
        }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        when (val u = ui) {
            LyricsUi.Loading -> CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            LyricsUi.Empty -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PText(state.title.ifBlank { "—" }, size = 26.sp, weight = FontWeight.Bold, family = family, align = TextAlign.Center, maxLines = 2)
                PText(state.artist, size = 17.sp, color = Color.White.copy(alpha = 0.7f), family = family, align = TextAlign.Center, maxLines = 1)
                Spacer(Modifier.height(10.dp))
                PText("Текст не найден", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family)
                Spacer(Modifier.height(4.dp))
                ReloadLyricsChip(family) { reload() }
            }
            LyricsUi.Limit -> PText(
                "Лимит текстов на сегодня исчерпан (${tier.label}: ${tier.limits.lyricsPerDay}/день)",
                size = 14.sp, color = Color.White.copy(alpha = 0.6f), align = TextAlign.Center, family = family
            )
            is LyricsUi.Ready -> {
                val synced = remember(u.lyrics, state.durationMs) { u.lyrics.toSyncedLines(state.durationMs) }
                DotifyBirfortLyricsPane(
                    trackKey = lyricsKey,
                    offsetMs = offsetMs,
                    highlightMode = highlightMode,
                    fontSizeStep = fontSizeStep,
                    alignStyle = alignStyle,
                    animStyle = animStyle,
                    glowStyle = glowStyle,
                    fontStyle = lyricsFontStyle,
                    textAlign = lyricsTextAlign,
                    inactiveAlpha = inactiveAlpha,
                    onLongPress = { showControls = true },
                    lines = synced,
                    parallax = parallax,
                    clock = clock,
                    durationMs = state.durationMs,
                    artworkBitmap = state.art,
                    customFontFamily = family ?: FontFamily.SansSerif,
                    onSeekTo = { ms -> onSeek(ms); seekPulse++ },
                    onReload = { reload() },
                    translations = translation,
                    showTranslation = showTranslation && translation != null,
                    modifier = Modifier.fillMaxSize()
                )
                if (showControls) {
                    DotifyLyricsControlSheet(
                        prefs = prefs,
                        trackKey = lyricsKey,
                        offsetMs = offsetMs,
                        onOffsetChange = { offsetMs = it },
                        onToggleTranslate = {
                            if (!isCore) {
                                Toast.makeText(ctx, "Перевод текста доступен с тарифа CORE", Toast.LENGTH_SHORT).show()
                            } else {
                                showTranslation = !showTranslation
                            }
                        },
                        onDismiss = { showControls = false },
                        family = family,
                        tier = tier,
                        syncing = syncing,
                        onSyncLyrics = { requestSync() },
                        showTranslation = showTranslation,
                        translating = translating
                    )
                }
                if (u.lyrics.virtual == true || syncing) {
                    Row(
                        Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (u.lyrics.virtual == true) {
                            Box(
                                Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                PText("Текст без таймингов", size = 11.sp, color = Color.White.copy(alpha = 0.75f), family = family, maxLines = 1)
                            }
                        }
                        if (syncing) {
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CircularProgressIndicator(color = accent, strokeWidth = 1.5.dp, modifier = Modifier.size(12.dp))
                                PText("Синхронизация…", size = 11.sp, color = Color.White.copy(alpha = 0.85f), family = family, maxLines = 1)
                            }
                        } else {
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))
                                    .clickable { requestSync() }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PText("Синхронизировать текст", size = 11.sp, weight = FontWeight.SemiBold, family = family, maxLines = 1)
                                if (!isCore) {
                                    Box(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.22f)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                        PText("CORE", size = 10.sp, weight = FontWeight.Bold, family = family, maxLines = 1)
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

@Composable
private fun ReloadLyricsChip(family: FontFamily?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.clip(shape).background(Color.White.copy(alpha = 0.10f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        PText("↻ Обновить текст", size = 12.sp, weight = FontWeight.SemiBold, family = family, maxLines = 1)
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
    var touching by remember { mutableStateOf(false) }
    val thick by androidx.compose.animation.core.animateDpAsState(if (touching) 9.dp else 3.dp, label = "seekThick")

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
                            onDragStart = { o -> touching = true; last = (o.x / widthPx).coerceIn(0f, 1f); dragState(last) },
                            onDragEnd = { touching = false; commitState(last) },
                            onDragCancel = { touching = false; commitState(last) }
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
                line(thick.toPx(), inactive, 0f, w)
                line(thick.toPx(), accent, 0f, x)
                knob(x, cy, thick.toPx() / 2f + 4.dp.toPx(), accent)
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

/**
 * Запускает трек из Библиотеки / Истории / очереди внутри приложения: если трек уже есть в очереди встроенного плеера —
 * играет его, иначе поток ищется по «Артист — Название» (см. JarvisAudioPlayer.playByQuery).
 * Никаких внешних Intent и системного окна «Открыть с помощью».
 */
internal fun playTrackSmart(ctx: Context, artist: String, title: String): Boolean {
    if (title.isBlank()) return false
    JarvisAudioPlayer.playByQuery(ctx.applicationContext, artist, title)
    Toast.makeText(
        ctx,
        "Запускаю: ${if (artist.isBlank()) title else "$artist — $title"}",
        Toast.LENGTH_SHORT
    ).show()
    return true
}

private fun trackLine(artist: String, title: String) = if (artist.isBlank()) title else "$artist — $title"

private fun shareTrackText(ctx: Context, artist: String, title: String) {
    try {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, trackLine(artist, title))
        }
        ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}

private fun copyTrackText(ctx: Context, artist: String, title: String) {
    try {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("track", trackLine(artist, title)))
        Toast.makeText(ctx, "Скопировано", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
    }
}

/** Меню ⋮ у трека в Библиотеке/Истории: «Играть», «Поделиться», «Копировать». */
@Composable
private fun TrackRowMenu(
    artist: String,
    title: String,
    family: FontFamily?,
    onPlay: () -> Unit
) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Rounded.MoreVert, "Меню трека", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(22.dp))
        }
        if (open) com.jarvis.app.ui.TrackSheet(
            track = com.jarvis.app.ui.waveSeedTrack(artist, title),
            onDismiss = { open = false },
            extra = listOf("Играть" to { onPlay() }, "Копировать" to { copyTrackText(ctx, artist, title) })
        )
    }
}

/** Только то, что нужно шторке списков: без positionMs, иначе список перерисовывается вместе с прогрессом. */
@Immutable
private data class TrackSheetData(
    val title: String,
    val artist: String,
    val art: android.graphics.Bitmap?,
    val isLiked: Boolean,
    val packageName: String,
    val durationMs: Long,
    val queueItems: List<QueueTrackUi>
)

/** Стабильные ключи строк очереди; повторы одного трека различаются номером. */
private fun queueKeysOf(list: List<QueueTrackUi>): List<String> {
    val seen = HashMap<String, Int>()
    return list.map { q ->
        val base = "${q.artist}|${q.title}"
        "$base#${seen.merge(base, 1, Int::plus)}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackListSheet(
    state: TrackSheetData,
    accent: Color,
    family: FontFamily?,
    bridge: SystemMediaBridge,
    initialTab: Int = 0,
    onShowLyrics: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val builtIn = LocalJarvisBuiltInPlayer.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var query by remember { mutableStateOf("") }
    var libTick by remember { mutableIntStateOf(0) }
    var histTick by remember { mutableIntStateOf(0) }
    val srcIcon = remember(state.packageName) { bridge.sourceIcon() }
    // очередь встроенного плеера: queueId = индекс в его очереди; внешняя очередь — через MediaSession
    val ownQueue = builtIn != null && state.packageName == ctx.packageName
    val skipTo: (QueueTrackUi) -> Boolean = { t ->
        if (ownQueue && builtIn != null) {
            val tr = builtIn.queue.value.getOrNull(t.queueId.toInt())
            if (tr != null) { builtIn.playTrack(tr); true } else false
        } else bridge.skipToQueueItem(t.queueId)
    }

    // если источник не отдал очередь — показываем хотя бы текущий трек
    val baseQueue = if (state.queueItems.isNotEmpty()) state.queueItems else listOf(
        QueueTrackUi(-1L, state.title, state.artist, false, state.durationMs, state.art, true)
    )
    val qLower = query.trim().lowercase()

    // первая очередь готова сразу, чтобы шторка открылась уже на текущем треке; фильтрация — вне главного потока
    val firstQueue = remember { baseQueue to queueKeysOf(baseQueue) }
    val queue by produceState(initialValue = firstQueue, baseQueue, qLower) {
        if (qLower.isNotEmpty()) delay(260L)
        value = withContext(Dispatchers.Default) {
            val list = if (qLower.isEmpty()) baseQueue
            else baseQueue.filter { it.title.lowercase().contains(qLower) || it.artist.lowercase().contains(qLower) }
            list to queueKeysOf(list)
        }
    }
    val queueList = queue.first
    val queueKeys = queue.second

    // ── прокрутка к играющему треку ──
    val activeIndex = remember(queueList) { queueList.indexOfFirst { it.isCurrent } }
    val activeKey = queueList.getOrNull(activeIndex)?.let { "${it.queueId}|${it.artist}|${it.title}" }
    val queueListState = rememberLazyListState((activeIndex - 1).coerceAtLeast(0))
    val scrollScope = rememberCoroutineScope()
    var follow by remember { mutableStateOf(true) }
    var positioned by remember { mutableStateOf(false) }
    val dragged by queueListState.interactionSource.collectIsDraggedAsState()
    val activeVisible by remember(activeIndex) {
        derivedStateOf { queueListState.layoutInfo.visibleItemsInfo.any { it.index == activeIndex } }
    }
    val farFromActive by remember(activeIndex) {
        derivedStateOf {
            val visible = queueListState.layoutInfo.visibleItemsInfo
            activeIndex >= 0 && visible.isNotEmpty() &&
                (activeIndex < visible.first().index - 2 || activeIndex > visible.last().index + 2)
        }
    }
    // палец на списке — автоскролл выключен; вернулся к текущему треку — снова включён
    LaunchedEffect(dragged, queueListState.isScrollInProgress) {
        if (dragged) follow = false
        else if (!queueListState.isScrollInProgress && activeVisible) follow = true
    }
    LaunchedEffect(activeKey, tab, qLower) {
        if (qLower.isNotEmpty()) {
            positioned = false
            follow = true
            return@LaunchedEffect
        }
        if (tab != 0 || activeIndex < 0) return@LaunchedEffect
        val target = (activeIndex - 1).coerceAtLeast(0)
        if (!positioned) {
            queueListState.scrollToItem(target)
            positioned = true
        } else if (follow) {
            queueListState.animateScrollToItem(target)
        }
    }

    val likedAll by produceState<List<LikedTrackEntry>?>(initialValue = null, libTick, state.isLiked) {
        value = withContext(Dispatchers.Default) { loadLikedTracks(ctx) }
    }
    val historyAll by produceState<List<TrackHistory.Entry>?>(initialValue = null, histTick) {
        value = withContext(Dispatchers.Default) { TrackHistory.all(ctx) }
    }
    val likedFiltered by produceState<List<LikedTrackEntry>?>(initialValue = null, likedAll, qLower) {
        if (qLower.isNotEmpty()) delay(260L)
        value = withContext(Dispatchers.Default) {
            likedAll?.filter { qLower.isEmpty() || it.title.lowercase().contains(qLower) || it.artist.lowercase().contains(qLower) }
        }
    }
    val historyFiltered by produceState<List<TrackHistory.Entry>?>(initialValue = null, historyAll, qLower) {
        if (qLower.isNotEmpty()) delay(260L)
        value = withContext(Dispatchers.Default) {
            historyAll?.filter { qLower.isEmpty() || it.title.lowercase().contains(qLower) || it.artist.lowercase().contains(qLower) }
        }
    }
    val likedList = likedFiltered.orEmpty()
    val historyList = historyFiltered.orEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = Color(0xF5111316),
        contentColor = Color.White
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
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
                    Box(Modifier.fillMaxWidth().height(500.dp)) {
                    LazyColumn(Modifier.fillMaxSize(), state = queueListState) {
                        itemsIndexed(queueList, key = { i, _ -> queueKeys[i] }, contentType = { _, _ -> "track_row" }) { _, t ->
                            var menu by remember { mutableStateOf(false) }
                            val weight = remember(t.artist) { TasteStatsTracker.getWeight(ctx, t.artist) }
                            val dim = weight == TasteWeight.NONE
                            val glass = RoundedCornerShape(14.dp)
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = 8.dp)
                                    .clip(glass)
                                    .background(if (t.isCurrent) accent.copy(alpha = 0.14f) else Color.Transparent)
                                    .border(1.dp, if (t.isCurrent) accent.copy(alpha = 0.35f) else Color.Transparent, glass)
                                    .clickable {
                                        if (t.isCurrent || t.queueId < 0) onDismiss()
                                        else if (!skipTo(t)) { if (ownQueue && builtIn != null) builtIn.nextTrack() else bridge.next() }
                                        if (!t.isCurrent && t.queueId >= 0) onDismiss()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.10f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val art = rememberTrackArtwork(t.artist, t.title, t.art ?: if (t.isCurrent) state.art else null)
                                    if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    else Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (t.isCurrent) {
                                            Icon(Icons.Rounded.GraphicEq, null, tint = accent, modifier = Modifier.size(16.dp))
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
                                    val dur = if (t.durationMs > 0) t.durationMs else if (t.isCurrent) state.durationMs else 0L
                                    if (dur > 0) Text(qFmt(dur), color = Color.White, maxLines = 1, style = TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"))
                                }
                                Box {
                                    IconButton(onClick = { menu = true }) {
                                        Icon(Icons.Rounded.MoreVert, "Меню трека", tint = Color.White.copy(alpha = 0.7f))
                                    }
                                    if (menu) com.jarvis.app.ui.TrackSheet(
                                        track = com.jarvis.app.ui.waveSeedTrack(t.artist, t.title),
                                        onDismiss = { menu = false },
                                        onArtist = onDismiss,
                                        extra = listOf(
                                            "Играть сейчас" to { if (!t.isCurrent && t.queueId >= 0) skipTo(t); onDismiss() },
                                            "Показать текст" to { if (!t.isCurrent && t.queueId >= 0) skipTo(t); onShowLyrics(); onDismiss() },
                                            "Открыть в источнике" to {
                                                if (!bridge.openSource()) Toast.makeText(ctx, "Не удалось открыть источник", Toast.LENGTH_SHORT).show()
                                            }
                                        )
                                    )
                                }
                            }
                        }
                    }
                    if (farFromActive && !follow && qLower.isEmpty()) {
                        Box(
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                                .clip(RoundedCornerShape(50))
                                .background(accent)
                                .clickable {
                                    scrollScope.launch {
                                        queueListState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
                                        follow = true
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            PText("К текущему", size = 12.sp, weight = FontWeight.Bold, color = Color(0xFF04140D), family = family)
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
                    if (likedFiltered == null) {
                        Spacer(Modifier.height(500.dp))
                    } else if (likedList.isEmpty()) {
                        Box(Modifier.fillMaxWidth().height(340.dp), contentAlignment = Alignment.Center) {
                            PText("В библиотеке пока пусто — нажми ♥ на понравившемся треке", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family, align = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().height(500.dp)) {
                            itemsIndexed(likedList, key = { i, t -> "${t.artist}|${t.title}#$i" }, contentType = { _, _ -> "track_row" }) { _, item ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            playTrackSmart(ctx, item.artist, item.title)
                                            onDismiss()
                                        }
                                        .padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val cover = rememberTrackArtwork(item.artist, item.title)
                                        if (cover != null) Image(cover.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        else Icon(Icons.Rounded.Favorite, null, tint = accent, modifier = Modifier.size(20.dp))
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
                                    TrackRowMenu(item.artist, item.title, family) {
                                        playTrackSmart(ctx, item.artist, item.title)
                                        onDismiss()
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
                    if (historyFiltered == null) {
                        Spacer(Modifier.height(500.dp))
                    } else if (historyList.isEmpty()) {
                        Box(Modifier.fillMaxWidth().height(340.dp), contentAlignment = Alignment.Center) {
                            PText("История прослушиваний пуста", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family)
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().height(500.dp)) {
                            itemsIndexed(historyList, key = { i, e -> "${e.time}_${e.title}#$i" }, contentType = { _, _ -> "track_row" }) { _, e ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            playTrackSmart(ctx, e.artist, e.title)
                                            onDismiss()
                                        }
                                        .padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.09f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val cover = rememberTrackArtwork(e.artist, e.title)
                                        if (cover != null) Image(cover.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        else Icon(Icons.Rounded.History, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        PText(e.title.ifBlank { "—" }, size = 16.sp, weight = FontWeight.SemiBold, family = family, maxLines = 1)
                                        if (e.artist.isNotBlank()) {
                                            PText(e.artist, size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family, maxLines = 1)
                                        }
                                    }
                                    val tStr = remember(e.time) { fmtHistoryTime(e.time) }
                                    if (tStr.isNotBlank()) {
                                        PText(tStr, size = 11.sp, color = Color.White.copy(alpha = 0.45f), family = family)
                                    }
                                    TrackRowMenu(e.artist, e.title, family) {
                                        playTrackSmart(ctx, e.artist, e.title)
                                        onDismiss()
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
    bridge: SystemMediaBridge? = null,
    onPlayTrack: ((artist: String, title: String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    // клик по треку: свой обработчик (onPlayTrack) или встроенный плеер
    val playTrack: (String, String) -> Unit = { artist, title ->
        if (onPlayTrack != null) onPlayTrack(artist, title)
        else playTrackSmart(ctx, artist, title)
        onDismiss()
    }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by remember { mutableIntStateOf(0) } // 0 — Библиотека, 1 — История
    var libTick by remember { mutableIntStateOf(0) }
    var histTick by remember { mutableIntStateOf(0) }

    val likedLoaded by produceState<List<LikedTrackEntry>?>(initialValue = null, libTick) {
        value = withContext(Dispatchers.Default) { loadLikedTracks(ctx) }
    }
    val historyLoaded by produceState<List<TrackHistory.Entry>?>(initialValue = null, histTick) {
        value = withContext(Dispatchers.Default) { TrackHistory.all(ctx) }
    }
    val likedList = likedLoaded.orEmpty()
    val historyList = historyLoaded.orEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = Color(0xF5111316),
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
                if (likedLoaded == null) {
                    Spacer(Modifier.height(420.dp))
                } else if (likedList.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                        PText("Нет лайкнутых треков", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family)
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                        itemsIndexed(likedList, key = { i, t -> "${t.artist}|${t.title}#$i" }, contentType = { _, _ -> "track_row" }) { _, item ->
                            Row(
                                Modifier.fillMaxWidth().clickable { playTrack(item.artist, item.title) }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val cover = rememberTrackArtwork(item.artist, item.title)
                                    if (cover != null) Image(cover.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    else Icon(Icons.Rounded.Favorite, null, tint = accent, modifier = Modifier.size(18.dp))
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
                                TrackRowMenu(item.artist, item.title, family) { playTrack(item.artist, item.title) }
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
                if (historyLoaded == null) {
                    Spacer(Modifier.height(420.dp))
                } else if (historyList.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                        PText("История прослушиваний пуста", size = 14.sp, color = Color.White.copy(alpha = 0.5f), family = family)
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                        itemsIndexed(historyList, key = { i, e -> "${e.time}_${e.title}#$i" }, contentType = { _, _ -> "track_row" }) { _, e ->
                            Row(
                                Modifier.fillMaxWidth().clickable { playTrack(e.artist, e.title) }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val cover = rememberTrackArtwork(e.artist, e.title)
                                    if (cover != null) Image(cover.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    else Icon(Icons.Rounded.History, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    PText(e.title.ifBlank { "—" }, size = 15.sp, weight = FontWeight.SemiBold, family = family, maxLines = 1)
                                    if (e.artist.isNotBlank()) {
                                        PText(e.artist, size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family, maxLines = 1)
                                    }
                                }
                                val tStr = remember(e.time) { fmtHistoryTime(e.time) }
                                if (tStr.isNotBlank()) {
                                    PText(tStr, size = 11.sp, color = Color.White.copy(alpha = 0.45f), family = family)
                                }
                                TrackRowMenu(e.artist, e.title, family) { playTrack(e.artist, e.title) }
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
private fun ReverbBar(value: Int, onChange: (Int) -> Unit, family: FontFamily?, label: String = "Реверб") {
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
            PText(label, size = 18.sp, family = family, color = if (frac > 0.22f) Color(0xFF10141C) else Color.White, modifier = Modifier.weight(1f))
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

    // Всегда меняем актуальные настройки движка (не копию из композиции), чтобы EQ/8D/16D/реверб
    // никогда не откатывали выбранную скорость. Скорость внешнему плееру отправляем только при её смене.
    fun update(n: SoundSettings, speedChanged: Boolean = false) {
        AudioFxEngine.apply(n)
        if (speedChanged) bridge.setSpeed(n.speed)
    }
    fun cur(): SoundSettings = AudioFxEngine.settings()

    val builtIn = linkedMapOf(
        "Нейтральный" to List(6) { 0 },
        "Басы" to listOf(8, 6, 2, 0, 0, 0),
        "Высокие" to listOf(0, 0, 0, 2, 6, 8),
        "Вокал" to listOf(-3, -1, 3, 5, 3, 0),
        "Ночь" to listOf(-4, -2, 1, 2, -1, -4),
        "Электроника" to listOf(6, 4, -1, 0, 3, 5),
        "Рок" to listOf(5, 3, -2, -1, 3, 5),
        "Тёплый" to listOf(4, 5, 2, -1, -4, -6)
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
                listOf("Медленно" to 0.85f, "Обычная" to 1.0f, "Быстро" to 1.2f).forEach { (label, v) ->
                    val isDefault = abs(v - 1.0f) < 0.001f
                    SoundChip(
                        label = label,
                        selected = !customSpeed && abs(s.speed - v) < 0.001f,
                        family = family,
                        modifier = Modifier.weight(1f),
                        activeColor = if (isDefault) Color(0xFFEFFBF5) else accent
                    ) {
                        customSpeed = false
                        update(cur().withSpeed(v), true)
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
                        // при перетаскивании применяем скорость сразу во встроенном плеере,
                        // а при клике/отпускании гарантированно шлём её и внешнему плееру
                        onValueChange = { update(cur().withSpeed(it)) },
                        onValueChangeFinished = { update(cur().withSpeed(cur().speed), true) },
                        valueRange = 0.5f..2.0f,
                        colors = androidx.compose.material3.SliderDefaults.colors(
                            thumbColor = Color.White, activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.15f)
                        ),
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
                    ) { update(cur().copy(eq = vals)) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (i in 0 until 6) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PText(dbText(s.eq[i]), size = 17.sp, weight = FontWeight.Bold, family = family)
                        EqBandSlider(
                            value = s.eq[i],
                            onChange = { v -> val c = cur(); if (v != c.eq[i]) update(c.copy(eq = c.eq.toMutableList().also { it[i] = v })) },
                            accent = accent,
                            modifier = Modifier.width(54.dp).height(220.dp)
                        )
                        PText(EqFreqLabels[i], size = 13.sp, color = Color.White.copy(alpha = 0.6f), family = family)
                    }
                }
            }

            val external by com.jarvis.app.player.JarvisAudioPlayer.externalEq.collectAsState()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PText("Системный / сторонний эквалайзер", size = 15.sp, family = family, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = external, onCheckedChange = { com.jarvis.app.player.JarvisAudioPlayer.setExternalEq(it) })
            }
            if (external) TextButton(onClick = {
                if (!com.jarvis.app.player.JarvisAudioPlayer.openSystemEqualizer(ctx)) {
                    Toast.makeText(ctx, "Панель эквалайзера не найдена", Toast.LENGTH_SHORT).show()
                }
            }) { Text("Открыть эквалайзер", color = accent) }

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
                    ) {
                        // 8D/16D — с тарифа CORE; без него открываем плашку тарифов вместо молчаливого отказа
                        if (i == 0 || TierGate.check(Feature.SPATIAL_AUDIO)) update(cur().copy(space = i))
                    }
                }
            }
            ReverbBar(s.reverb, { update(cur().copy(reverb = it)) }, family)
            ReverbBar(s.bass, { update(cur().copy(bass = it)) }, family, "Бас")
            if (s.space != 0) {
                // скорость вращения 8D/16D: 0 в настройках — «по режиму» (8D 0.16 Гц, 16D 0.38 Гц)
                val autoHz = if (s.space == 2) 0.38f else 0.16f
                val shownHz = if (s.spin > 0f) s.spin else autoHz
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PText("Вращение", size = 16.sp, family = family)
                    Slider(
                        value = shownHz.coerceIn(0.05f, 1.0f),
                        onValueChange = { update(cur().copy(spin = it)) },
                        valueRange = 0.05f..1.0f,
                        colors = androidx.compose.material3.SliderDefaults.colors(
                            thumbColor = Color.White, activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.15f)
                        ),
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                    )
                    PText("%.2f Гц".format(shownHz), size = 15.sp, family = family)
                }
            }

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
