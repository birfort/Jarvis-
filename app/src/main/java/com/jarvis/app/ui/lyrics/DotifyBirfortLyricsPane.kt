package com.jarvis.app.ui.lyrics

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import com.jarvis.app.lyrics.SyncedLyricLine
import com.jarvis.app.lyrics.findActiveLyricIndex
import com.jarvis.app.lyrics.rememberSmoothPlaybackPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Извлекает dominant & accent цвета из Bitmap обложки для ambient-подсветки Dotify.
 * Если обложка null — возвращает фирменную палитру birfort (#3B1578 и #D946EF).
 */
@Composable
fun rememberArtworkPaletteColors(
    artworkBitmap: Bitmap?,
    defaultDominant: Color = Color(0xFF3B1578),
    defaultAccent: Color = Color(0xFFD946EF)
): Pair<Color, Color> {
    val colors by produceState(
        initialValue = defaultDominant to defaultAccent,
        key1 = artworkBitmap
    ) {
        if (artworkBitmap == null || artworkBitmap.isRecycled) {
            value = defaultDominant to defaultAccent
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            val palette = Palette.from(artworkBitmap).generate()
            val domInt = palette.getDarkVibrantColor(
                palette.getDominantColor(0xFF3B1578.toInt())
            )
            val accInt = palette.getVibrantColor(
                palette.getLightVibrantColor(0xFFD946EF.toInt())
            )
            Color(domInt) to Color(accInt)
        }
    }
    return colors
}

/** Режим подсветки активной строки: WORD — «По словам» (караоке-заливка), LINE — «По строкам». */
enum class LyricsHighlightMode { WORD, LINE }

/**
 * Полноэкранный (full-bleed) прозрачный экран текста в стиле Dotify.
 * Никакой карточки, рамки, подложки, бейджа «LYRICS // SYNC» и верхнего таймера: сквозь компонент виден
 * живой фон плеера. Строки идут на всю ширину, активная выделяется только заливкой текста, scale и
 * прозрачностью соседей — размеры и отступы всех строк одинаковые, поэтому вёрстка не «прыгает».
 *
 * Параметры dominantArtworkColor / accentArtworkColor / artworkBitmap оставлены для совместимости вызовов.
 */
@Composable
fun DotifyBirfortLyricsPane(
    trackKey: String,
    lines: List<SyncedLyricLine>,
    reportedPositionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float = 1f,
    artworkBitmap: Bitmap? = null,
    dominantArtworkColor: Color? = null,
    accentArtworkColor: Color? = null,
    customFontFamily: FontFamily = FontFamily.SansSerif,
    offsetMs: Long = 0L,
    highlightMode: LyricsHighlightMode = LyricsHighlightMode.WORD,
    fontSizeStep: Int = 1,
    alignStyle: Int = 0,
    animStyle: Int = 0,
    onLongPress: (() -> Unit)? = null,
    onSeekTo: (Long) -> Unit,
    onReload: (() -> Unit)? = null,
    /** Построчный перевод (размер = lines.size); показывается под оригиналом при [showTranslation]. */
    translations: List<String>? = null,
    showTranslation: Boolean = false,
    modifier: Modifier = Modifier
) {
    // позиция уже включает индивидуальное смещение трека: effectivePosMs = (smooth + offsetMs).coerceAtLeast(0)
    val effectivePosMs = rememberSmoothPlaybackPosition(
        trackKey = trackKey,
        reportedPositionMs = reportedPositionMs,
        isPlaying = isPlaying,
        playbackSpeed = playbackSpeed,
        offsetMs = offsetMs
    )

    val activeIndex by remember(lines, effectivePosMs) {
        derivedStateOf {
            findActiveLyricIndex(lines = lines, smoothPositionMs = effectivePosMs)
        }
    }

    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val longPressCallback by rememberUpdatedState(onLongPress)
    val scrollDurationMs = LyricsPrefs.ANIM_DURATIONS_MS[animStyle.coerceIn(0, 2)]
    val scope = rememberCoroutineScope()

    // Ручной скролл определяем по жесту пальца, а не по isScrollInProgress: иначе наш же автоскролл
    // считался бы «ручным» и отключал синхронизацию.
    var userScrolling by remember(trackKey) { mutableStateOf(false) }
    var touching by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touching = true
                val startY = down.position.y
                // 0 — отпустили до таймаута (тап), 1 — палец сдвинулся (скролл), 2 — долгое нажатие
                val phase = withTimeoutOrNull(420L) {
                    var r = 0
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        if ((ch.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            if (abs(ch.position.y - startY) > viewConfiguration.touchSlop) userScrolling = true
                            r = 1
                            break
                        }
                    }
                    r
                } ?: 2
                if (phase == 2) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    longPressCallback?.invoke()
                }
                if (phase != 0) {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        // после долгого нажатия гасим события, чтобы отпускание не вызвало тап-перемотку строки
                        if (phase == 2) ch.consume()
                        if (!ch.pressed) break
                        if (phase == 1 && abs(ch.position.y - startY) > viewConfiguration.touchSlop) userScrolling = true
                    }
                }
                touching = false
            }
        }
    ) {
        val density = LocalDensity.current
        val viewportPx = with(density) { maxHeight.roundToPx() }

        // Возврат к синхронизации через 3 с после того, как пользователь отпустил список
        LaunchedEffect(userScrolling, touching) {
            if (userScrolling && !touching) {
                delay(3000L)
                userScrolling = false
            }
        }

        // Единый плавный автоскролл при смене активной строки (без повторных скроллов из onSizeChanged).
        // В списке первым стоит спейсер, поэтому индекс строки в списке = index + 1.
        LaunchedEffect(activeIndex, userScrolling, trackKey, viewportPx, scrollDurationMs) {
            if (activeIndex >= 0 && !userScrolling && viewportPx > 0) {
                centerLyricItem(listState, activeIndex + 1, viewportPx, scrollDurationMs)
            }
        }

        if (lines.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Синхронизированный текст не найден",
                    color = Color.White.copy(alpha = 0.5f),
                    fontSize = 14.sp,
                    fontFamily = customFontFamily
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .drawVerticalEdgeFade()
            ) {
                item(key = "top_spacer") { Box(Modifier.height(maxHeight / 2)) }
                itemsIndexed(
                    items = lines,
                    key = { index, line -> "${trackKey}_${index}_${line.startTimeMs}" }
                ) { index, line ->
                    val isActive = index == activeIndex
                    val distance = if (activeIndex >= 0) abs(index - activeIndex) else 2

                    val progress = when {
                        isActive -> lineFillProgress(line, effectivePosMs)
                        index < activeIndex -> 1f
                        else -> 0f
                    }

                    DotifyLyricRow(
                        text = line.text,
                        isActive = isActive,
                        distance = distance,
                        progress = progress,
                        highlightMode = highlightMode,
                        fontSizeStep = fontSizeStep,
                        alignStyle = alignStyle,
                        fontFamily = customFontFamily,
                        translation = if (showTranslation) translations?.getOrNull(index) else null,
                        onClick = {
                            userScrolling = false
                            onSeekTo(line.startTimeMs)
                        }
                    )
                }
                item(key = "bottom_spacer") { Box(Modifier.height(maxHeight / 2)) }
            }
        }

        // Кнопки внизу — только при ручном скролле: возврат к синхронизации и обновление текста
        AnimatedVisibility(
            visible = userScrolling && (activeIndex >= 0 || onReload != null),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activeIndex >= 0) {
                    LyricsPill(text = "↻ ВЕРНУТЬ СИНХРОНИЗАЦИЮ") {
                        userScrolling = false
                        scope.launch { centerLyricItem(listState, activeIndex + 1, viewportPx, scrollDurationMs) }
                    }
                }
                if (onReload != null) {
                    LyricsPill(text = "↻ Обновить текст") { onReload() }
                }
            }
        }
    }
}

/**
 * Плавно доводит центр элемента списка до viewportPx / 2 по его РЕАЛЬНОМУ offset и size.
 * Если элемент вне экрана — сначала мгновенный scrollToItem, затем плавная доводка по фактической высоте.
 */
private suspend fun centerLyricItem(listState: LazyListState, itemIndex: Int, viewportPx: Int, durationMs: Int = 420) {
    var info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == itemIndex }
    if (info == null) {
        listState.scrollToItem(itemIndex, -(viewportPx / 2))
        info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == itemIndex } ?: return
    }
    val delta = (info.offset + info.size / 2f) - viewportPx / 2f
    if (abs(delta) < 1f) return
    var last = 0f
    listState.scroll {
        animate(
            initialValue = 0f,
            targetValue = delta,
            animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing)
        ) { value, _ ->
            scrollBy(value - last)
            last = value
        }
    }
}

@Composable
private fun LyricsPill(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(Color(0xFF13111C).copy(alpha = 0.82f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 0.8.sp
        )
    }
}

/**
 * Прогресс заливки активной строки 0..1. Есть пословные тайминги — идём по словам (как Lyrics.litChars),
 * иначе равномерно до начала следующей строки.
 */
private fun lineFillProgress(line: SyncedLyricLine, posMs: Long): Float {
    val words = line.words
    val total = line.text.length
    if (!words.isNullOrEmpty() && total > 0) {
        var lit = 0f
        for (i in words.indices) {
            val w = words[i]
            if (posMs < w.startMs) break
            val end = if (i + 1 < words.size) words[i + 1].startMs
            else minOf(line.endTimeMs, w.startMs + 1200L)
            val span = (end - w.startMs).coerceAtLeast(1L)
            val f = ((posMs - w.startMs).toFloat() / span).coerceIn(0f, 1f)
            lit = w.charStart + (w.charEnd - w.charStart) * f
        }
        return (lit / total).coerceIn(0f, 1f)
    }
    // без пословных таймингов плавно заливаем строку до начала следующей
    val span = (line.endTimeMs - line.startTimeMs).coerceAtLeast(250L)
    return ((posMs - line.startTimeMs).toFloat() / span).coerceIn(0f, 1f)
}

/**
 * Строка текста. Активная и неактивные строки имеют ОДИНАКОВЫЕ шрифт, вес, padding и высоту:
 * отличаются только заливка (draw), scale (graphicsLayer) и прозрачность — layout не меняется.
 */
@Composable
private fun DotifyLyricRow(
    text: String,
    isActive: Boolean,
    distance: Int,
    progress: Float,
    highlightMode: LyricsHighlightMode,
    fontSizeStep: Int,
    alignStyle: Int,
    fontFamily: FontFamily,
    modifier: Modifier = Modifier,
    translation: String? = null,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (isActive && alignStyle != 2) 1.04f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 220f),
        label = "line_scale"
    )
    val targetAlpha = when {
        isActive -> 1.0f
        distance == 1 -> 0.34f
        else -> 0.18f
    }
    val alpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(260),
        label = "line_alpha"
    )

    val fontSizeSp = LyricsPrefs.FONT_SIZES_SP[fontSizeStep.coerceIn(0, 4)]
    val baseStyle = TextStyle(
        color = Color.White,
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * 33f / 26f).sp,
        textAlign = if (alignStyle == 1) TextAlign.Center else TextAlign.Start,
        fontWeight = FontWeight.Bold,
        fontFamily = fontFamily,
        letterSpacing = (-0.3).sp,
        // мягкая тень поверх живого фона — буквы читаются на ярких лепестках
        shadow = if (isActive) Shadow(color = Color.Black.copy(alpha = 0.65f), offset = Offset.Zero, blurRadius = 12f) else null
    )
    val style = baseStyle
    val displayText = text.ifBlank { "•••" }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
                transformOrigin = if (alignStyle == 1) TransformOrigin.Center else TransformOrigin(0f, 0.5f)
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            // одинаковый padding у всех строк — высота не зависит от активности
            .padding(horizontal = 24.dp, vertical = 10.dp)
    ) {
        // перевод показываем, только если он отличается от оригинала
        val trText = translation?.trim()?.takeIf { it.isNotEmpty() && !it.equals(text.trim(), ignoreCase = true) }
        // Column внутри карточки строки: высота растёт вместе с переводом, автоскролл центрирует всю карточку
        Column(Modifier.fillMaxWidth()) {
        if (isActive && highlightMode == LyricsHighlightMode.WORD) {
            // посимвольная заливка: идёт строго по буквам, слева направо, по всем визуальным строкам
            val annotated = remember(displayText, progress) {
                val dim = 0.42f
                val exactPos = progress.coerceIn(0f, 1f) * displayText.length
                val filled = kotlin.math.floor(exactPos).toInt()
                val frac = exactPos - filled
                buildAnnotatedString {
                    displayText.forEachIndexed { i, ch ->
                        val a = when {
                            i < filled -> 1f
                            i == filled -> dim + (1f - dim) * frac
                            i == filled + 1 -> dim + (0.7f - dim) * frac
                            else -> dim
                        }
                        val c = if (a >= 1f) Color.White else Color.White.copy(alpha = a)
                        withStyle(SpanStyle(color = c)) { append(ch) }
                    }
                }
            }
            Text(text = annotated, style = style, modifier = Modifier.fillMaxWidth())
        } else {
            // LINE: активная строка целиком чистым белым (alpha = 1f), соседи затухают через alpha слоя
            Text(text = displayText, style = style.copy(color = Color.White), modifier = Modifier.fillMaxWidth())
        }
        if (trText != null) {
            val trSize = fontSizeSp * 0.62f
            Text(
                text = trText,
                style = TextStyle(
                    color = Color.White.copy(alpha = if (isActive) 0.78f else 0.35f),
                    fontSize = trSize.sp,
                    lineHeight = (trSize * 1.3f).sp,
                    textAlign = if (alignStyle == 1) TextAlign.Center else TextAlign.Start,
                    fontWeight = FontWeight.Medium,
                    fontFamily = fontFamily
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
        }
        }
    }
}

private fun Modifier.drawVerticalEdgeFade(): Modifier = this.graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.08f to Color.Black,
            0.90f to Color.Black,
            1.0f to Color.Transparent
        ),
        blendMode = BlendMode.DstIn
    )
}
