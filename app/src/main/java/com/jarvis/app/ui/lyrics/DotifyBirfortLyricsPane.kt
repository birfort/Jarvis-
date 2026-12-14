package com.jarvis.app.ui.lyrics

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import com.jarvis.app.lyrics.SyncedLyricLine
import com.jarvis.app.ui.dotify.JarvisFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val FallbackViolet = Color(0xFFB57BFF)
private val FallbackTeal = Color(0xFF2DE2E6)

/** Пауза длиннее этого значения (вступление / проигрыш / аутро) показывается нотами. */
private const val INTERLUDE_GAP_MS = 3_500L
/** Пустая строка / «инструментал» короче этого порога нотами не рисуется (иначе мерцание). */
private const val INTERLUDE_MIN_MS = 1_500L
private const val LOOKAHEAD_MS = 55f
private const val DIM_UNFILLED = 0.42f

/**
 * Извлекает dominant & accent цвета из Bitmap обложки для ambient-подсветки Dotify.
 * Если обложка null — возвращает фирменную палитру (по умолчанию #3B1578 и неоновый фиолетовый).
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
                palette.getLightVibrantColor(
                    palette.getDominantColor(0xFFD946EF.toInt())
                )
            )
            Color(domInt) to Color(accInt)
        }
    }
    return colors
}

/** Режим подсветки активной строки: WORD — «По словам» (караоке-заливка), LINE — «По строкам». */
enum class LyricsHighlightMode { WORD, LINE }

/** Делает цвет обложки «неоновым»: насыщенность >= 0.55, яркость >= 0.9; серые обложки -> фирменный фиолетовый. */
private fun neonize(c: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    if (hsv[1] < 0.12f) return FallbackViolet
    hsv[1] = max(hsv[1], 0.55f)
    hsv[2] = max(hsv[2], 0.90f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private fun shiftHue(c: Color, degrees: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    hsv[0] = (hsv[0] + degrees + 360f) % 360f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

// ───────────────────────────── Модель элементов списка ─────────────────────────────

private sealed interface LyricItem { val startMs: Long }

private class LineItem(val index: Int, val line: SyncedLyricLine) : LyricItem {
    override val startMs: Long get() = line.startTimeMs
}

private class InterludeItem(override val startMs: Long, val endMs: Long) : LyricItem

private val INSTRUMENTAL_REGEX = Regex("""^[\s♪♫♬🎵🎶•·.\-–—_*#~…\[\]()]*$""")

private fun isInstrumentalText(text: String): Boolean {
    val s = text.trim()
    if (s.isEmpty() || INSTRUMENTAL_REGEX.matches(s)) return true
    val low = s.lowercase()
    return s.length <= 24 && (low.contains("instrumental") || low.contains("инструментал"))
}

/** Оценка момента, когда строка реально закончилась звучать (endTimeMs у LRC = начало следующей строки). */
private fun lineContentEndMs(line: SyncedLyricLine): Long {
    val w = line.words
    val est = if (!w.isNullOrEmpty()) w.last().startMs + 1_000L
    else line.startTimeMs + (line.text.length * 85L).coerceIn(1_800L, 6_500L)
    return est.coerceIn(line.startTimeMs + 250L, max(line.endTimeMs, line.startTimeMs + 250L))
}

/**
 * Строит список «строки + проигрыши»: вступление, паузы > 3.5 с между строками, пустые строки / «инструментал»
 * в таймкодах и аутро превращаются в [InterludeItem].
 */
private fun buildLyricItems(lines: List<SyncedLyricLine>, durationMs: Long): List<LyricItem> {
    val out = ArrayList<LyricItem>(lines.size + 8)
    fun addInterlude(start: Long, end: Long) {
        if (end - start < INTERLUDE_MIN_MS) return
        val last = out.lastOrNull()
        if (last is InterludeItem && start <= last.endMs + 500L) {
            out[out.lastIndex] = InterludeItem(last.startMs, max(last.endMs, end))
        } else {
            out.add(InterludeItem(start, end))
        }
    }
    var prevEnd = 0L
    lines.forEachIndexed { i, l ->
        if (isInstrumentalText(l.text)) {
            val s = if (l.startTimeMs - prevEnd >= INTERLUDE_GAP_MS) prevEnd else l.startTimeMs
            addInterlude(s, l.endTimeMs)
            prevEnd = max(prevEnd, l.endTimeMs)
        } else {
            if (l.startTimeMs - prevEnd >= INTERLUDE_GAP_MS) addInterlude(prevEnd, l.startTimeMs)
            out.add(LineItem(i, l))
            prevEnd = lineContentEndMs(l)
        }
    }
    if (durationMs > 0L && durationMs - prevEnd >= INTERLUDE_GAP_MS) addInterlude(prevEnd, durationMs)
    return out
}

private fun findActiveItem(items: List<LyricItem>, posMs: Float): Int {
    val target = posMs + LOOKAHEAD_MS
    var found = -1
    for (i in items.indices) {
        if (target >= items[i].startMs) found = i else break
    }
    return found
}

// ───────────────────────────── Покадровая позиция ─────────────────────────────

private class PositionAnchor(var posMs: Double, var realtimeNs: Long) {
    /** Невыбранная поправка к якорю (мс): применяется по долям каждый кадр — без скачков. */
    var pendingMs: Double = 0.0
}

/**
 * Позиция воспроизведения в мс (Float) с покадровой интерполяцией между тиками ExoPlayer (withFrameNanos).
 * Возвращается State: читать его нужно ТОЛЬКО в graphicsLayer/draw/derivedStateOf — тогда на каждом кадре
 * не происходит ни рекомпозиции, ни relayout. Расхождение с плеером сглаживается постепенно, жёсткий сброс — только при перемотке (> 900 мс).
 */
@Composable
private fun rememberFramePositionMs(
    trackKey: String,
    reportedPositionMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    offsetMs: Long
): State<Float> {
    val anchor = remember(trackKey) { PositionAnchor(reportedPositionMs.toDouble(), System.nanoTime()) }
    val out = remember(trackKey) { mutableFloatStateOf(max(0L, reportedPositionMs + offsetMs).toFloat()) }
    val speed by rememberUpdatedState(playbackSpeed)
    val offset by rememberUpdatedState(offsetMs)

    LaunchedEffect(trackKey, reportedPositionMs, isPlaying) {
        val now = System.nanoTime()
        if (!isPlaying) {
            anchor.posMs = reportedPositionMs.toDouble()
            anchor.pendingMs = 0.0
            anchor.realtimeNs = now
            return@LaunchedEffect
        }
        val predicted = anchor.posMs + anchor.pendingMs + (now - anchor.realtimeNs) / 1_000_000.0 * speed
        val diff = reportedPositionMs - predicted
        val ad = abs(diff)
        when {
            ad <= 120.0 -> Unit
            ad <= 900.0 -> anchor.pendingMs += diff * 0.3
            else -> {
                anchor.posMs = reportedPositionMs.toDouble()
                anchor.pendingMs = 0.0
                anchor.realtimeNs = now
            }
        }
    }

    LaunchedEffect(trackKey, isPlaying, if (isPlaying) 0L else reportedPositionMs, offsetMs) {
        if (!isPlaying) {
            out.floatValue = max(0.0, anchor.posMs + offset).toFloat()
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos { frameNs ->
                if (abs(anchor.pendingMs) > 0.5) {
                    val take = anchor.pendingMs * 0.2
                    anchor.pendingMs -= take
                    anchor.posMs += take
                }
                val elapsedMs = (frameNs - anchor.realtimeNs) / 1_000_000.0
                out.floatValue = max(0.0, anchor.posMs + elapsedMs * speed + offset).toFloat()
            }
        }
    }
    return out
}

// ───────────────────────────── Основной экран ─────────────────────────────

/**
 * Полноэкранный (full-bleed) прозрачный экран текста в стиле Dotify.
 *
 * Zero-Relayout: все слои строки имеют одинаковые шрифт, вес, размер и padding — активность меняет ТОЛЬКО
 * graphicsLayer (scale/alpha) и содержимое draw-фазы (маска заливки, свечение), поэтому ширина символов и
 * переносы не меняются и соседние слова не «прыгают».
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
    glowStyle: Int = 2,
    fontStyle: Int = 0,
    textAlign: Int = 0,
    inactiveAlpha: Float = 0.34f,
    onLongPress: (() -> Unit)? = null,
    onSeekTo: (Long) -> Unit,
    onReload: (() -> Unit)? = null,
    /** Построчный перевод (размер = lines.size); показывается под оригиналом при [showTranslation]. */
    translations: List<String>? = null,
    showTranslation: Boolean = false,
    modifier: Modifier = Modifier
) {
    val posState = rememberFramePositionMs(trackKey, reportedPositionMs, isPlaying, playbackSpeed, offsetMs)
    val items = remember(lines, durationMs) { buildLyricItems(lines, durationMs) }
    val activeItem by remember(items) {
        derivedStateOf { findActiveItem(items, posState.value) }
    }

    // Цвета свечения: акцент обложки (с фолбэком на неоновый фиолетовый/бирюзовый)
    val hasArt = artworkBitmap != null && !artworkBitmap.isRecycled
    val (_, paletteAccent) = rememberArtworkPaletteColors(artworkBitmap, defaultAccent = FallbackViolet)
    val accent = remember(accentArtworkColor, paletteAccent, hasArt) {
        neonize(accentArtworkColor ?: paletteAccent)
    }
    val accent2 = remember(accent, accentArtworkColor, hasArt) {
        if (!hasArt && accentArtworkColor == null) FallbackTeal else shiftHue(accent, 40f)
    }
    val accentAnim = animateColorAsState(accent, tween(600), label = "glow_accent")
    val accent2Anim = animateColorAsState(accent2, tween(600), label = "glow_accent2")

    // Шрифт текста
    val ctx = LocalContext.current
    val pixelFamily = remember(JarvisFonts.version) { JarvisFonts.familyFor(ctx, 2) }
    val textFamily = when (fontStyle) {
        1 -> FontFamily.Monospace
        2 -> pixelFamily ?: FontFamily.Monospace
        else -> customFontFamily
    }
    val textFontStyle = if (fontStyle == 3) FontStyle.Italic else FontStyle.Normal
    val fontSizeSp = LyricsPrefs.FONT_SIZES_SP[fontSizeStep.coerceIn(0, LyricsPrefs.FONT_SIZES_SP.size - 1)]
    val textCenter = textAlign == 1

    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val longPressCallback by rememberUpdatedState(onLongPress)
    val animDurationMs = LyricsPrefs.ANIM_DURATIONS_MS[animStyle.coerceIn(0, 2)]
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
        val density = androidx.compose.ui.platform.LocalDensity.current
        val viewportPx = with(density) { maxHeight.roundToPx() }

        // Возврат к синхронизации через 3 с после того, как пользователь отпустил список
        LaunchedEffect(userScrolling, touching) {
            if (userScrolling && !touching) {
                delay(3000L)
                userScrolling = false
            }
        }

        // Единый плавный автоскролл при смене активного элемента (строка или проигрыш).
        // В списке первым стоит спейсер, поэтому индекс элемента в списке = index + 1.
        LaunchedEffect(activeItem, userScrolling, trackKey, viewportPx, animDurationMs) {
            if (activeItem >= 0 && !userScrolling && viewportPx > 0) {
                centerLyricItem(listState, activeItem + 1, viewportPx, animDurationMs)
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
                    items = items,
                    key = { _, it ->
                        when (it) {
                            is LineItem -> "${trackKey}_l${it.index}_${it.startMs}"
                            is InterludeItem -> "${trackKey}_n${it.startMs}"
                        }
                    }
                ) { itemIndex, item ->
                    val active = activeItem
                    val isActive = itemIndex == active
                    val isPast = active >= 0 && itemIndex < active
                    val distance = if (active >= 0) abs(itemIndex - active) else 2
                    when (item) {
                        is LineItem -> DotifyLyricRow(
                            line = item.line,
                            isActive = isActive,
                            isPast = isPast,
                            distance = distance,
                            posState = posState,
                            highlightMode = highlightMode,
                            fontSizeSp = fontSizeSp,
                            alignStyle = alignStyle,
                            textCenter = textCenter,
                            fontFamily = textFamily,
                            fontStyle = textFontStyle,
                            glowStyle = glowStyle,
                            inactiveAlpha = inactiveAlpha,
                            accent = accent,
                            accentAnim = accentAnim,
                            accent2Anim = accent2Anim,
                            animDurationMs = animDurationMs,
                            translation = if (showTranslation) translations?.getOrNull(item.index) else null,
                            onClick = {
                                userScrolling = false
                                onSeekTo(item.line.startTimeMs)
                            }
                        )
                        is InterludeItem -> InterludeRow(
                            item = item,
                            isActive = isActive,
                            distance = distance,
                            posState = posState,
                            fontSizeSp = fontSizeSp,
                            textCenter = textCenter,
                            fontFamily = textFamily,
                            glowStyle = glowStyle,
                            inactiveAlpha = inactiveAlpha,
                            accent = accent,
                            accentAnim = accentAnim,
                            animDurationMs = animDurationMs,
                            onClick = {
                                userScrolling = false
                                onSeekTo(item.startMs)
                            }
                        )
                    }
                }
                item(key = "bottom_spacer") { Box(Modifier.height(maxHeight / 2)) }
            }
        }

        // Кнопки внизу — только при ручном скролле: возврат к синхронизации и обновление текста
        AnimatedVisibility(
            visible = userScrolling && (activeItem >= 0 || onReload != null),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activeItem >= 0) {
                    LyricsPill(text = "↻ ВЕРНУТЬ СИНХРОНИЗАЦИЮ") {
                        userScrolling = false
                        scope.launch { centerLyricItem(listState, activeItem + 1, viewportPx, animDurationMs) }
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

// ───────────────────────────── Прогресс заливки ─────────────────────────────

/**
 * Прогресс заливки активной строки 0..1. Есть пословные тайминги — идём по словам (непрерывно внутри слова),
 * иначе равномерно до начала следующей строки. Позиция — Float (мс), поэтому заливка идёт плавно кадр за кадром.
 */
private fun lineFillProgress(line: SyncedLyricLine, posMs: Float): Float {
    val words = line.words
    val total = line.text.length
    if (!words.isNullOrEmpty() && total > 0) {
        var lit = 0f
        for (i in words.indices) {
            val w = words[i]
            if (posMs < w.startMs) break
            val end = if (i + 1 < words.size) words[i + 1].startMs
            else min(line.endTimeMs, w.startMs + 1200L)
            val span = (end - w.startMs).coerceAtLeast(1L)
            val f = ((posMs - w.startMs) / span).coerceIn(0f, 1f)
            lit = w.charStart + (w.charEnd - w.charStart) * f
        }
        return (lit / total).coerceIn(0f, 1f)
    }
    val span = (line.endTimeMs - line.startTimeMs).coerceAtLeast(250L)
    return ((posMs - line.startTimeMs) / span).coerceIn(0f, 1f)
}

private fun activeWordIndex(line: SyncedLyricLine, posMs: Float): Int {
    val words = line.words ?: return -1
    var idx = -1
    for (i in words.indices) {
        if (posMs >= words[i].startMs) idx = i else break
    }
    return idx
}

private fun wordFraction(line: SyncedLyricLine, idx: Int, posMs: Float): Float {
    val words = line.words ?: return 0f
    val w = words.getOrNull(idx) ?: return 0f
    val end = if (idx + 1 < words.size) words[idx + 1].startMs else min(line.endTimeMs, w.startMs + 1200L)
    val span = (end - w.startMs).coerceAtLeast(1L)
    return ((posMs - w.startMs) / span).coerceIn(0f, 1f)
}

/** Держатель результата layout текста + кэш геометрии (не State: читается только в draw-фазе). */
private class LayoutHolder {
    var layout: TextLayoutResult? = null
    var frontLine = 0
    var frontX = 0f
    var wordIdx = -1
    var wordRect: Rect? = null
}

/** Положение «фронта» заливки: визуальная строка и X внутри неё. */
private fun computeFront(h: LayoutHolder, layout: TextLayoutResult, exactPos: Float, len: Int) {
    if (len <= 0) {
        h.frontLine = 0
        h.frontX = 0f
        return
    }
    val pos = exactPos.coerceIn(0f, len.toFloat())
    val i = floor(pos).toInt().coerceAtMost(len - 1)
    val frac = (pos - i).coerceIn(0f, 1f)
    val ln = layout.getLineForOffset(i)
    val x0 = layout.getHorizontalPosition(i, true)
    val sameLine = i + 1 == len || layout.getLineForOffset(i + 1) == ln
    val x1 = if (sameLine) layout.getHorizontalPosition(i + 1, true) else layout.getLineRight(ln)
    h.frontLine = ln
    h.frontX = x0 + (x1 - x0) * frac
}

// ───────────────────────────── Строка текста ─────────────────────────────

/**
 * Строка текста. Слои:
 *  1) базовый Text (приглушённый) — задаёт размер строки;
 *  2) верхний Text (яркий + Shadow) — тот же layout, виден только у активной строки: заливка слева направо маской
 *     DstIn, пульс активного слова и свечение рисуются в draw-фазе;
 *  3) drawBehind — радиальное многослойное свечение-ореол.
 * Активность меняет только graphicsLayer (scale/alpha) — fontSize/fontWeight/padding одинаковы всегда.
 */
@Composable
private fun DotifyLyricRow(
    line: SyncedLyricLine,
    isActive: Boolean,
    isPast: Boolean,
    distance: Int,
    posState: State<Float>,
    highlightMode: LyricsHighlightMode,
    fontSizeSp: Float,
    alignStyle: Int,
    textCenter: Boolean,
    fontFamily: FontFamily,
    fontStyle: FontStyle,
    glowStyle: Int,
    inactiveAlpha: Float,
    accent: Color,
    accentAnim: State<Color>,
    accent2Anim: State<Color>,
    animDurationMs: Int,
    translation: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fade = animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = tween(animDurationMs.coerceAtLeast(120), easing = FastOutSlowInEasing),
        label = "line_fade"
    )
    val restTarget = if (distance <= 1) inactiveAlpha else (inactiveAlpha * 0.6f).coerceAtLeast(0.12f)
    val rest = animateFloatAsState(restTarget, tween(260), label = "line_rest")

    val holder = remember { LayoutHolder() }
    val text = line.text
    val len = text.length
    val wordMode = highlightMode == LyricsHighlightMode.WORD

    val lineHeightSp = fontSizeSp * 33f / 26f
    val align = if (textCenter) TextAlign.Center else TextAlign.Start
    val baseStyle = TextStyle(
        color = Color.White,
        fontSize = fontSizeSp.sp,
        lineHeight = lineHeightSp.sp,
        textAlign = align,
        fontWeight = FontWeight.Bold, // фиксированный вес — ширина символов не меняется
        fontStyle = fontStyle,
        fontFamily = fontFamily,
        letterSpacing = (-0.3).sp,
        shadow = Shadow(color = Color.Black.copy(alpha = 0.45f), offset = Offset.Zero, blurRadius = 10f)
    )
    val topStyle = baseStyle.copy(
        color = if (glowStyle == 2) lerpColor(Color.White, accent, 0.18f) else Color.White,
        shadow = when (glowStyle) {
            1 -> Shadow(color = accent.copy(alpha = 0.55f), offset = Offset.Zero, blurRadius = 20f)
            2 -> Shadow(color = accent.copy(alpha = 0.95f), offset = Offset.Zero, blurRadius = 36f)
            else -> Shadow(color = Color.Black.copy(alpha = 0.65f), offset = Offset.Zero, blurRadius = 12f)
        }
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val f = fade.value
                val s = if (alignStyle == 2) 1f else 1f + 0.04f * f
                scaleX = s
                scaleY = s
                alpha = rest.value + (1f - rest.value) * f
                transformOrigin = if (textCenter || alignStyle == 1) TransformOrigin.Center else TransformOrigin(0f, 0.5f)
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            // одинаковый padding у всех строк — высота не зависит от активности
            .padding(horizontal = 24.dp, vertical = 10.dp)
    ) {
        val trText = translation?.trim()?.takeIf { it.isNotEmpty() && !it.equals(text.trim(), ignoreCase = true) }
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    // слой 3: радиальное многослойное свечение-ореол за текстом
                    .drawBehind {
                        val layout = holder.layout ?: return@drawBehind
                        val f = fade.value
                        if (glowStyle == 0 || f <= 0.01f) return@drawBehind
                        val neon = glowStyle == 2
                        val c1 = accentAnim.value
                        val c2 = accent2Anim.value
                        val wideA = f * (if (neon) 0.34f else 0.16f)
                        for (ln in 0 until layout.lineCount) {
                            val l = layout.getLineLeft(ln)
                            val r = layout.getLineRight(ln)
                            val t = layout.getLineTop(ln)
                            val b = layout.getLineBottom(ln)
                            val w = r - l
                            if (w <= 0f) continue
                            val cx = (l + r) / 2f
                            val cy = (t + b) / 2f
                            val ry = (b - t) * (if (neon) 1.05f else 0.85f)
                            val rx = w / 2f + ry
                            val c = Offset(cx, cy)
                            scale(scaleX = rx / ry, scaleY = 1f, pivot = c) {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        0f to c1.copy(alpha = wideA),
                                        1f to Color.Transparent,
                                        center = c,
                                        radius = ry
                                    ),
                                    radius = ry,
                                    center = c
                                )
                            }
                        }
                        // неон: тугой тёплый ореол у фронта заливки (бегёт вместе со словами)
                        if (neon && wordMode && len > 0) {
                            val prog = if (isPast) 1f else lineFillProgress(line, posState.value)
                            if (prog in 0.001f..0.999f) {
                                computeFront(holder, layout, prog * len, len)
                                val ln = holder.frontLine.coerceIn(0, layout.lineCount - 1)
                                val cy = (layout.getLineTop(ln) + layout.getLineBottom(ln)) / 2f
                                val rr = (layout.getLineBottom(ln) - layout.getLineTop(ln)) * 1.25f
                                val c = Offset(holder.frontX, cy)
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        0f to c2.copy(alpha = 0.50f * f),
                                        1f to Color.Transparent,
                                        center = c,
                                        radius = rr
                                    ),
                                    radius = rr,
                                    center = c
                                )
                            }
                        }
                    }
            ) {
                // слой 1: базовый (приглушённый) текст
                Text(
                    text = text,
                    style = baseStyle,
                    onTextLayout = {
                        holder.layout = it
                        holder.wordIdx = -1
                        holder.wordRect = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val f = fade.value
                            val activeDim = if (wordMode) DIM_UNFILLED else 0f
                            alpha = 1f - (1f - activeDim) * f
                        }
                )
                // слой 2: яркий текст — заливка/пульс/свечение только в draw-фазе (без relayout)
                if (distance <= 1) {
                    Text(
                        text = text,
                        style = topStyle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = fade.value
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                val layout = holder.layout
                                val pos = posState.value
                                if (layout == null || !wordMode || len <= 0) {
                                    drawContent()
                                    return@drawWithContent
                                }
                                val prog = when {
                                    isPast -> 1f
                                    isActive -> lineFillProgress(line, pos)
                                    else -> 0f
                                }

                                // пульс активного слова: scale вокруг центра слова, только draw
                                var pulsed = false
                                if (isActive && !line.words.isNullOrEmpty()) {
                                    val wi = activeWordIndex(line, pos)
                                    if (wi >= 0) {
                                        val frac = wordFraction(line, wi, pos)
                                        val s = 1f + 0.06f * sin(PI.toFloat() * frac)
                                        if (s > 1.002f) {
                                            if (holder.wordIdx != wi) {
                                                val w = line.words!![wi]
                                                val cs = w.charStart.coerceIn(0, len)
                                                val ce = w.charEnd.coerceIn(0, len)
                                                holder.wordRect = if (ce > cs) layout.getPathForRange(cs, ce).getBounds() else null
                                                holder.wordIdx = wi
                                            }
                                            val wr = holder.wordRect
                                            if (wr != null) {
                                                val pad = 2.dp.toPx()
                                                val padV = 4.dp.toPx()
                                                val l = wr.left - pad
                                                val t = wr.top - padV
                                                val r = wr.right + pad
                                                val b = wr.bottom + padV
                                                clipRect(l, t, r, b, ClipOp.Difference) {
                                                    this@drawWithContent.drawContent()
                                                }
                                                withTransform({
                                                    clipRect(l, t, r, b)
                                                    scale(s, s, Offset((l + r) / 2f, (t + b) / 2f))
                                                }) {
                                                    this@drawWithContent.drawContent()
                                                }
                                                pulsed = true
                                            }
                                        }
                                    }
                                }
                                if (!pulsed) drawContent()

                                // маска заливки: DstIn по визуальным строкам, мягкий край у фронта
                                if (prog < 0.999f) {
                                    computeFront(holder, layout, prog * len, len)
                                    val soft = (fontSizeSp.sp.toPx() * 0.6f).coerceAtLeast(8f)
                                    val lastLine = layout.lineCount - 1
                                    val bigW = size.width + 8000f
                                    for (ln in 0..lastLine) {
                                        if (ln < holder.frontLine) continue
                                        val top = if (ln == 0) -4000f else layout.getLineTop(ln)
                                        val bottom = if (ln == lastLine) size.height + 4000f else layout.getLineBottom(ln)
                                        if (ln == holder.frontLine) {
                                            val x = holder.frontX
                                            drawRect(
                                                brush = Brush.horizontalGradient(
                                                    colors = listOf(Color.Black, Color.Transparent),
                                                    startX = x - soft * 0.4f,
                                                    endX = x + soft * 0.6f
                                                ),
                                                topLeft = Offset(-4000f, top),
                                                size = Size(bigW, bottom - top),
                                                blendMode = BlendMode.DstIn
                                            )
                                        } else {
                                            drawRect(
                                                color = Color.Transparent,
                                                topLeft = Offset(-4000f, top),
                                                size = Size(bigW, bottom - top),
                                                blendMode = BlendMode.DstIn
                                            )
                                        }
                                    }
                                }
                            }
                    )
                }
            }
            if (trText != null) {
                val trSize = fontSizeSp * 0.62f
                Text(
                    text = trText,
                    style = TextStyle(
                        color = Color.White.copy(alpha = if (isActive) 0.78f else 0.5f),
                        fontSize = trSize.sp,
                        lineHeight = (trSize * 1.3f).sp,
                        textAlign = align,
                        fontWeight = FontWeight.Medium,
                        fontStyle = fontStyle,
                        fontFamily = fontFamily
                    ),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
            }
        }
    }
}

// ───────────────────────────── Ноты на паузах ─────────────────────────────

private val NOTE_GLYPHS = arrayOf("♪", "♫", "♪")

/**
 * Проигрыш / вступление / аутро / пустая строка: три ноты «♪ ♫ ♪». Нотки по очереди зажигаются по мере прогресса
 * паузы (каждая — своя треть) и пульсируют со сдвигом фазы; свечение акцентного цвета. Вся анимация — в graphicsLayer/draw.
 */
@Composable
private fun InterludeRow(
    item: InterludeItem,
    isActive: Boolean,
    distance: Int,
    posState: State<Float>,
    fontSizeSp: Float,
    textCenter: Boolean,
    fontFamily: FontFamily,
    glowStyle: Int,
    inactiveAlpha: Float,
    accent: Color,
    accentAnim: State<Color>,
    animDurationMs: Int,
    onClick: () -> Unit
) {
    val fade = animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = tween(animDurationMs.coerceAtLeast(120), easing = FastOutSlowInEasing),
        label = "interlude_fade"
    )
    val restTarget = (if (distance <= 1) inactiveAlpha else inactiveAlpha * 0.6f).coerceAtLeast(0.12f) * 0.8f
    val rest = animateFloatAsState(restTarget, tween(260), label = "interlude_rest")
    val noteSize = fontSizeSp * 1.15f
    val shadow = when (glowStyle) {
        1 -> Shadow(color = accent.copy(alpha = 0.55f), offset = Offset.Zero, blurRadius = 18f)
        2 -> Shadow(color = accent.copy(alpha = 0.95f), offset = Offset.Zero, blurRadius = 32f)
        else -> null
    }
    val span = (item.endMs - item.startMs).coerceAtLeast(1L).toFloat()

    Box(
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 24.dp, vertical = 10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (textCenter) Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally)
            else Arrangement.spacedBy(22.dp, Alignment.Start),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (k in 0 until 3) {
                Text(
                    text = NOTE_GLYPHS[k],
                    style = TextStyle(
                        color = Color.White,
                        fontSize = noteSize.sp,
                        lineHeight = (fontSizeSp * 33f / 26f).sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = fontFamily,
                        shadow = shadow
                    ),
                    modifier = Modifier
                        .graphicsLayer {
                            val f = fade.value
                            val pos = posState.value
                            val p = ((pos - item.startMs) / span).coerceIn(0f, 1f)
                            val seg = (p * 3f - k).coerceIn(0f, 1f)
                            val wave = 0.5f + 0.5f * sin(2f * PI.toFloat() * (pos / 1200f - k / 3f))
                            val lit = if (seg > 0f) 1f else 0.3f
                            val activeAlpha = 0.25f + 0.75f * (0.35f + 0.65f * seg) * (0.6f + 0.4f * wave)
                            alpha = rest.value + (activeAlpha - rest.value) * f
                            val s = 1f + f * (0.08f + 0.18f * wave * lit)
                            scaleX = s
                            scaleY = s
                        }
                        .drawBehind {
                            if (glowStyle == 0) return@drawBehind
                            val f = fade.value
                            if (f <= 0.01f) return@drawBehind
                            val pos = posState.value
                            val p = ((pos - item.startMs) / span).coerceIn(0f, 1f)
                            val seg = (p * 3f - k).coerceIn(0f, 1f)
                            val wave = 0.5f + 0.5f * sin(2f * PI.toFloat() * (pos / 1200f - k / 3f))
                            val a = f * seg * (0.25f + 0.40f * wave) * (if (glowStyle == 2) 1f else 0.5f)
                            if (a <= 0.01f) return@drawBehind
                            val r = noteSize.sp.toPx() * 1.1f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0f to accentAnim.value.copy(alpha = a),
                                    1f to Color.Transparent,
                                    center = center,
                                    radius = r
                                ),
                                radius = r,
                                center = center
                            )
                        }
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
