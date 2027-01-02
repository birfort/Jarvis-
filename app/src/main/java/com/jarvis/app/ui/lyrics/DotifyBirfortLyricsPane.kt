package com.jarvis.app.ui.lyrics

import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.drawWithCache
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.GraphicsLayerScope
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
import com.jarvis.app.lyrics.LyricsClock
import com.jarvis.app.lyrics.LyricsTiming
import com.jarvis.app.lyrics.PlaybackAnchor
import com.jarvis.app.lyrics.LyricDisplayItem
import com.jarvis.app.lyrics.SyncedLyricLine
import com.jarvis.app.lyrics.buildLyricDisplayItems
import com.jarvis.app.lyrics.keepHyphenChunks
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import com.jarvis.app.ui.dotify.JarvisFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val FallbackViolet = Color(0xFFB57BFF)
private val FallbackTeal = Color(0xFF2DE2E6)

private const val LOOKAHEAD_MS = LyricsTiming.LOOKAHEAD_MS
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

/**
 * Индекс активного элемента: последний, чей startMs <= позиция + упреждение. Список отсортирован по startMs, поэтому
 * бинарный поиск: функция вызывается из derivedStateOf на КАЖДЫЙ кадр (60–120 раз в секунду), линейный проход по
 * сотне строк там был бы лишней работой.
 */
private fun findActiveItem(items: List<LyricDisplayItem>, posMs: Float): Int =
    LyricsTiming.indexAtOrBefore(items.size, (posMs + LOOKAHEAD_MS).toDouble()) { items[it].startMs }

// ───────────────────────────── Состояние строки без рекомпозиции ─────────────────────────────

/** Битовая маска «отношения строки к активной»: активна / уже спета / соседняя (±1). */
private const val REL_ACTIVE = 1
private const val REL_PAST = 2
private const val REL_NEAR = 4

private fun relationOf(itemIndex: Int, active: Int): Int {
    if (active < 0) return 0
    var r = 0
    if (itemIndex == active) r = r or REL_ACTIVE
    if (itemIndex < active) r = r or REL_PAST
    if (abs(itemIndex - active) <= 1) r = r or REL_NEAR
    return r
}

/**
 * Отношение конкретной строки к активной как State. derivedStateOf сообщает подписчикам только когда маска
 * ИЗМЕНИЛАСЬ: из десятка видимых строк при смене активной реагируют 3–4 (была активной, стала, вошла/вышла из «соседних»),
 * остальные не просыпаются вообще. Читать значение нужно только в graphicsLayer / draw / snapshotFlow, а не в теле
 * composable — иначе строка рекомпозируется.
 */
@Composable
private fun rememberRelation(itemIndex: Int, activeIndex: State<Int>): State<Int> =
    remember(itemIndex, activeIndex) { derivedStateOf { relationOf(itemIndex, activeIndex.value) } }

/** Две анимации строки: [fade] 0..1 — «активность», [rest] — прозрачность в покое. Читаются только в graphicsLayer / draw. */
private class RowAnim(val fade: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>, val rest: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>)

/**
 * Анимации строки на Animatable внутри LaunchedEffect: значения читаются в graphicsLayer, поэтому смена активной строки
 * не вызывает ни рекомпозиции, ни relayout, а только перерисовку слоя на GPU. Строка, появившаяся в списке уже активной
 * (скролл, первый показ), стартует с fade = 1 и не «въезжает» из нуля.
 */
@Composable
private fun rememberRowAnim(
    rel: State<Int>,
    animDurationMs: Int,
    restFor: (near: Boolean) -> Float
): RowAnim {
    val anim = remember {
        val r = rel.value
        RowAnim(
            Animatable(if (r and REL_ACTIVE != 0) 1f else 0f),
            Animatable(restFor(r and REL_NEAR != 0))
        )
    }
    LaunchedEffect(anim, animDurationMs) {
        snapshotFlow { rel.value and REL_ACTIVE != 0 }.distinctUntilChanged().collectLatest { active ->
            anim.fade.animateTo(
                if (active) 1f else 0f,
                tween(animDurationMs.coerceAtLeast(120), easing = FastOutSlowInEasing)
            )
        }
    }
    LaunchedEffect(anim, restFor) {
        snapshotFlow { rel.value and REL_NEAR != 0 }.distinctUntilChanged().collectLatest { near ->
            anim.rest.animateTo(restFor(near), tween(260))
        }
    }
    return anim
}

// ───────────────────────────── Покадровая позиция ─────────────────────────────

/**
 * Покадровая позиция (мс, Float) поверх ЕДИНЫХ часов [LyricsClock] + пользовательское смещение трека.
 * Якоря плеера приходят снаружи (см. LyricsPane); здесь только чтение часов на каждом кадре. State читать нужно ТОЛЬКО
 * в graphicsLayer/draw/derivedStateOf/snapshotFlow: рекомпозиции и relayout на кадре нет. На паузе кадры не гоняются.
 */
@Composable
private fun rememberFramePositionMs(clock: LyricsClock, trackKey: String, offsetMs: Long): State<Float> {
    val out = remember(clock, trackKey) { mutableFloatStateOf(max(0.0, clock.positionMs() + offsetMs).toFloat()) }
    val offset by rememberUpdatedState(offsetMs)
    LaunchedEffect(clock, trackKey) {
        while (true) {
            if (clock.advancing) {
                withFrameNanos { _ ->
                    // кадр только будит цикл; якоря живут в elapsedRealtimeNanos, поэтому время берём из него же
                    out.floatValue = max(0.0, clock.positionMs(PlaybackAnchor.nowNs()) + offset).toFloat()
                }
            } else {
                out.floatValue = max(0.0, clock.positionMs() + offset).toFloat()
                delay(200L)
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
    /** Единые часы трека (см. LyricsClock): их кормит плеер якорями позиции. */
    clock: LyricsClock,
    durationMs: Long,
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
    /** Наклон для 2.5D-глубины; null — без параллакса. */
    parallax: LyricsParallaxState? = null,
    modifier: Modifier = Modifier
) {
    val posState = rememberFramePositionMs(clock, trackKey, offsetMs)
    val items = remember(lines, durationMs) { buildLyricDisplayItems(lines, durationMs) }
    // Индекс активного элемента — State<Int>. Он обновляется на каждом кадре внутри derivedStateOf, но ПОДПИСЧИКИ
    // просыпаются, только когда число реально изменилось (раз в несколько секунд). В теле этого composable значение
    // не читается: ни экран, ни LazyColumn не рекомпозируются от смены строки.
    val activeIndexState = remember(items) { derivedStateOf { findActiveItem(items, posState.value) } }
    val hasActive by remember(items) { derivedStateOf { activeIndexState.value >= 0 } }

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

        // Плавный автоскролл при смене активного элемента (строка или проигрыш). Чтение activeIndex вынесено
        // в отдельный composable без UI: рекомпозируется только он.
        LyricsAutoScroll(
            activeIndexState = activeIndexState,
            listState = listState,
            viewportPx = viewportPx,
            enabled = !userScrolling,
            trackKey = trackKey
        )

        if (items.isEmpty()) {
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
                item(key = "top_spacer", contentType = "spacer") { Box(Modifier.height(maxHeight / 2)) }
                itemsIndexed(
                    items = items,
                    // стабильные ключи: индекс + время начала + трек (уникальны и не меняются при смене активной строки)
                    key = { _, it ->
                        when (it) {
                            is LyricDisplayItem.Line -> "${trackKey}_l${it.sourceIndex}_${it.startMs}"
                            is LyricDisplayItem.Gap -> "${trackKey}_n${it.startMs}"
                        }
                    },
                    // contentType: LazyColumn переиспользует композиции только между строками одного вида
                    contentType = { _, it -> if (it is LyricDisplayItem.Line) CONTENT_LINE else CONTENT_INTERLUDE }
                ) { itemIndex, item ->
                    when (item) {
                        is LyricDisplayItem.Line -> DotifyLyricRow(
                            line = item.line,
                            parallax = parallax,
                            itemIndex = itemIndex,
                            activeIndex = activeIndexState,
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
                            translation = if (showTranslation) translations?.getOrNull(item.sourceIndex) else null,
                            onClick = {
                                userScrolling = false
                                onSeekTo(item.line.startTimeMs)
                            }
                        )
                        is LyricDisplayItem.Gap -> InterludeRow(
                            item = item,
                            parallax = parallax,
                            itemIndex = itemIndex,
                            activeIndex = activeIndexState,
                            posState = posState,
                            textCenter = textCenter,
                            glowStyle = glowStyle,
                            inactiveAlpha = inactiveAlpha,
                            accent = accent,
                            animDurationMs = animDurationMs,
                            onClick = {
                                userScrolling = false
                                onSeekTo(item.gapStartMs)
                            }
                        )
                    }
                }
                item(key = "bottom_spacer", contentType = "spacer") { Box(Modifier.height(maxHeight / 2)) }
            }
        }

        // Кнопки внизу — только при ручном скролле: возврат к синхронизации и обновление текста
        AnimatedVisibility(
            visible = userScrolling && (hasActive || onReload != null),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasActive) {
                    LyricsPill(text = "↻ ВЕРНУТЬ СИНХРОНИЗАЦИЮ") {
                        userScrolling = false
                    }
                }
                if (onReload != null) {
                    LyricsPill(text = "↻ Обновить текст") { onReload() }
                }
            }
        }
    }
}

private const val CONTENT_LINE = 0
private const val CONTENT_INTERLUDE = 1

/**
 * Автоскролл к активной строке. Это НЕ анимация «на каждую смену строки», а следящий контур: каждый кадр список
 * проходит долю остатка до центра активной строки (экспоненциальное сглаживание, постоянная [FOLLOW_TAU_MS]).
 * Смена строки просто меняет цель, ничего не перезапускается и не обрывается — поэтому нет рывков при быстрых строках
 * и нет «двойного» движения (грубая оценка + доводка), как было у animateScrollToItem. Чтение activeIndex — через
 * snapshotFlow внутри эффекта: composable ничего не рекомпозирует. Спейсер сверху занимает индекс 0, поэтому
 * индекс в списке = индекс элемента + 1.
 */
@Composable
private fun LyricsAutoScroll(
    activeIndexState: State<Int>,
    listState: LazyListState,
    viewportPx: Int,
    enabled: Boolean,
    trackKey: String
) {
    LaunchedEffect(activeIndexState, listState, viewportPx, enabled, trackKey) {
        if (!enabled || viewportPx <= 0) return@LaunchedEffect
        snapshotFlow { activeIndexState.value }.collectLatest { idx ->
            if (idx >= 0) followLyricItem(listState, idx + 1, viewportPx)
        }
    }
}

private const val FOLLOW_TAU_MS = 130f

/** Ведёт центр элемента [itemIndex] к центру вьюпорта; завершается, когда остаток меньше пикселя. */
private suspend fun followLyricItem(listState: LazyListState, itemIndex: Int, viewportPx: Int) {
    // цели нет на экране (перемотка, возврат после ручного скролла): одна плавная доводка до элемента, дальше — следящий контур
    if (listState.layoutInfo.visibleItemsInfo.none { it.index == itemIndex }) {
        val visible = listState.layoutInfo.visibleItemsInfo
        val size = visible.filter { it.index != 0 && it.key != "bottom_spacer" }.map { it.size }
            .takeIf { it.isNotEmpty() }?.average()?.toInt() ?: (viewportPx / 6)
        listState.animateScrollToItem(itemIndex, scrollOffset = size / 2 - viewportPx / 2)
    }
    var lastNs = withFrameNanos { it }
    while (true) {
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == itemIndex } ?: return
        val delta = (item.offset + item.size / 2f) - viewportPx / 2f
        if (abs(delta) < 0.6f) return
        val nowNs = withFrameNanos { it }
        val dtMs = ((nowNs - lastNs) / 1_000_000f).coerceIn(1f, 50f)
        lastNs = nowNs
        listState.scrollBy(delta * (1f - exp(-dtMs / FOLLOW_TAU_MS)))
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
            else min(line.endTimeMs, if (w.endMs > w.startMs) w.endMs else w.startMs + 1200L)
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
    val end = if (idx + 1 < words.size) words[idx + 1].startMs else min(line.endTimeMs, if (w.endMs > w.startMs) w.endMs else w.startMs + 1200L)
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

    // кисти создаются один раз и переиспользуются: прозрачность — через alpha, положение — через translate
    private var haloKey: TextLayoutResult? = null
    private var haloColor = Color.Unspecified
    private var halos: Array<Brush?> = emptyArray()
    private var haloNeon = false
    private var frontColor = Color.Unspecified
    private var frontRadius = 0f
    private var frontBrush: Brush? = null
    private var maskSoft = 0f
    private var maskBrush: Brush? = null

    fun halo(layout: TextLayoutResult, line: Int, neon: Boolean, color: Color, center: Offset, radius: Float): Brush {
        if (haloKey !== layout || haloColor != color || haloNeon != neon) {
            haloNeon = neon
            haloKey = layout
            haloColor = color
            halos = arrayOfNulls(layout.lineCount)
        }
        return halos[line] ?: Brush.radialGradient(0f to color, 1f to Color.Transparent, center = center, radius = radius)
            .also { halos[line] = it }
    }

    fun front(color: Color, radius: Float): Brush {
        if (frontColor != color || frontRadius != radius) {
            frontColor = color
            frontRadius = radius
            frontBrush = Brush.radialGradient(0f to color, 1f to Color.Transparent, center = Offset.Zero, radius = radius)
        }
        return frontBrush!!
    }

    fun mask(soft: Float): Brush {
        if (maskSoft != soft) {
            maskSoft = soft
            maskBrush = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = 0f, endX = soft)
        }
        return maskBrush!!
    }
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
    parallax: LyricsParallaxState?,
    itemIndex: Int,
    activeIndex: State<Int>,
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
    // Отношение к активной строке и анимации живут вне композиции: смена активной строки не рекомпозирует эту функцию
    val rel = rememberRelation(itemIndex, activeIndex)
    val restFor = remember(inactiveAlpha) {
        { near: Boolean -> if (near) inactiveAlpha else (inactiveAlpha * 0.6f).coerceAtLeast(0.12f) }
    }
    val anim = rememberRowAnim(rel, animDurationMs, restFor)
    val fade = anim.fade
    val rest = anim.rest

    val holder = remember { LayoutHolder() }
    // та же длина, что у line.text: индексы слов не меняются
    val text = remember(line.text) { keepHyphenChunks(line.text) }
    val len = text.length
    val wordMode = highlightMode == LyricsHighlightMode.WORD

    val lineHeightSp = fontSizeSp * 33f / 26f
    val align = if (textCenter) TextAlign.Center else TextAlign.Start
    // Базовый (неактивный) слой БЕЗ тени с размытием: блюр-тень на каждой из десятков видимых строк тяжёлая для GPU,
    // а свечение нужно только активной — оно у верхнего слоя и в drawBehind.
    val baseStyle = remember(fontSizeSp, lineHeightSp, align, fontStyle, fontFamily) {
        TextStyle(
            color = Color.White,
            fontSize = fontSizeSp.sp,
            lineHeight = lineHeightSp.sp,
            textAlign = align,
            fontWeight = FontWeight.Bold, // фиксированный вес — ширина символов не меняется
            fontStyle = fontStyle,
            fontFamily = fontFamily,
            letterSpacing = (-0.3).sp,
            lineBreak = LineBreak.Heading,
            hyphens = Hyphens.None,
            // не обрезаем верх первой и низ последней строки в Offscreen-слое заливки
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
        )
    }
    val topStyle = remember(baseStyle, glowStyle, accent) {
        baseStyle.copy(
            color = if (glowStyle == 2) lerpColor(Color.White, accent, 0.18f) else Color.White,
            shadow = when (glowStyle) {
                1 -> Shadow(color = accent.copy(alpha = 0.55f), offset = Offset.Zero, blurRadius = 20f)
                2 -> Shadow(color = accent.copy(alpha = 0.95f), offset = Offset.Zero, blurRadius = 36f)
                else -> Shadow(color = Color.Black.copy(alpha = 0.65f), offset = Offset.Zero, blurRadius = 12f)
            }
        )
    }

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
                applyParallax(parallax, itemIndex, activeIndex, f)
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
                                    brush = holder.halo(layout, ln, neon, c1, c, ry),
                                    radius = ry,
                                    center = c,
                                    alpha = wideA
                                )
                            }
                        }
                        // неон: тугой тёплый ореол у фронта заливки (бегёт вместе со словами)
                        if (neon && wordMode && len > 0) {
                            val prog = if (rel.value and REL_PAST != 0) 1f else lineFillProgress(line, posState.value)
                            if (prog in 0.001f..0.999f) {
                                computeFront(holder, layout, prog * len, len)
                                val ln = holder.frontLine.coerceIn(0, layout.lineCount - 1)
                                val cy = (layout.getLineTop(ln) + layout.getLineBottom(ln)) / 2f
                                val rr = (layout.getLineBottom(ln) - layout.getLineTop(ln)) * 1.25f
                                translate(holder.frontX, cy) {
                                    drawCircle(brush = holder.front(c2, rr), radius = rr, center = Offset.Zero, alpha = 0.50f * f)
                                }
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
                // слой 2: яркий текст — заливка/пульс/свечение только в draw-фазе (без relayout).
                // Слой composed ВСЕГДА (раньше появлялся при distance <= 1: на каждой смене строки в композицию входил
                // новый Text с замером текста — это и давало подлагивание). Скрытый слой ничего не стоит: alpha = 0,
                // Offscreen включается только пока fade > 0, а draw выходит до чтения позиции (нет подписки на кадры).
                run {
                    Text(
                        text = text,
                        style = topStyle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val f = fade.value
                                alpha = f
                                compositingStrategy = if (f > 0.001f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                            }
                            .drawWithContent {
                                if (fade.value <= 0.001f) return@drawWithContent
                                val layout = holder.layout
                                val pos = posState.value
                                val relNow = rel.value
                                val isPast = relNow and REL_PAST != 0
                                val isActive = relNow and REL_ACTIVE != 0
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
                                            // кисть лежит в [0, soft]; сдвигаем её к фронту, края прямоугольника компенсируем
                                            val shift = holder.frontX - soft * 0.4f
                                            translate(left = shift) {
                                                drawRect(
                                                    brush = holder.mask(soft),
                                                    topLeft = Offset(-4000f - shift, top),
                                                    size = Size(bigW, bottom - top),
                                                    blendMode = BlendMode.DstIn
                                                )
                                            }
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
                        color = Color.White,
                        fontSize = trSize.sp,
                        lineHeight = (trSize * 1.3f).sp,
                        textAlign = align,
                        fontWeight = FontWeight.Medium,
                        fontStyle = fontStyle,
                        fontFamily = fontFamily
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .graphicsLayer { alpha = 0.5f + 0.28f * fade.value }
                )
            }
        }
    }
}

// ───────────────────────────── Нота на паузах ─────────────────────────────

/**
 * Проигрыш / вступление / аутро: векторная нота заливается снизу вверх по мере паузы.
 * Прогресс и «дыхание» считаются из позиции трека, поэтому на паузе плеера всё замирает.
 */
@Composable
private fun InterludeRow(
    item: LyricDisplayItem.Gap,
    parallax: LyricsParallaxState?,
    itemIndex: Int,
    activeIndex: State<Int>,
    posState: State<Float>,
    textCenter: Boolean,
    glowStyle: Int,
    inactiveAlpha: Float,
    accent: Color,
    animDurationMs: Int,
    onClick: () -> Unit
) {
    val rel = rememberRelation(itemIndex, activeIndex)
    val restFor = remember(inactiveAlpha) {
        // база ноты сама полупрозрачная (0.2), поэтому слой в покое ярче, чем у текста
        { near: Boolean -> (if (near) inactiveAlpha * 2.5f else inactiveAlpha * 1.8f).coerceIn(0.35f, 1f) }
    }
    val anim = rememberRowAnim(rel, animDurationMs, restFor)
    val fade = anim.fade
    val rest = anim.rest
    val span = (item.gapEndMs - item.gapStartMs).coerceAtLeast(1L).toFloat()
    // неактивная нота не подписывается на покадровую позицию
    val progress = {
        if (fade.value <= 0.001f) 0f else ((posState.value - item.gapStartMs) / span).coerceIn(0f, 1f)
    }

    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { applyParallax(parallax, itemIndex, activeIndex, fade.value) }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = if (textCenter) Alignment.Center else Alignment.CenterStart
    ) {
        LiquidNote(
            progress = progress,
            glow = {
                if (glowStyle == 0) 0f
                else fade.value * progress() * (if (glowStyle == 2) 0.28f else 0.16f)
            },
            glowColor = accent,
            modifier = Modifier.graphicsLayer {
                val f = fade.value
                alpha = rest.value + (1f - rest.value) * f
                if (f > 0.001f) {
                    val phase = (posState.value - item.gapStartMs) / 2400f
                    val s = 1f + 0.05f * f * sin(2f * PI.toFloat() * phase)
                    scaleX = s
                    scaleY = s
                }
            }
        )
    }
}

/** Глубина слоя: активная строка 1.0, соседние (1–2) 0.65, дальние 0.35. Поворот только у активной. */
private fun GraphicsLayerScope.applyParallax(
    parallax: LyricsParallaxState?,
    itemIndex: Int,
    activeIndex: State<Int>,
    fade: Float
) {
    if (parallax == null) return
    val x = parallax.tiltX.floatValue
    val y = parallax.tiltY.floatValue
    val rest = if (abs(itemIndex - activeIndex.value.coerceAtLeast(0)) <= 2) 0.65f else 0.35f
    val depth = rest + (1f - rest) * fade
    translationX = x * 10.dp.toPx() * depth
    translationY = y * 5.dp.toPx() * depth
    rotationY = x * 2.2f * fade
    rotationX = -y * 1.4f * fade
    cameraDistance = 14f * density
}

private fun Modifier.drawVerticalEdgeFade(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val brush = Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.08f to Color.Black,
            0.90f to Color.Black,
            1.0f to Color.Transparent,
            endY = size.height
        )
        onDrawWithContent {
            drawContent()
            drawRect(brush = brush, blendMode = BlendMode.DstIn)
        }
    }
