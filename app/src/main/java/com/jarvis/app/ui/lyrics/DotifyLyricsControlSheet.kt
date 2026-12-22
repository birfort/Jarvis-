package com.jarvis.app.ui.lyrics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.cloud.Tier
import kotlin.math.abs
import kotlin.math.roundToInt

private val SheetBg = Color(0xFF121A15)
private val DarkText = Color(0xFF0E1410)
private const val OFFSET_RANGE_MS = LyricsPrefs.OFFSET_LIMIT_MS // ±1.5 с
private const val OFFSET_STEP_MS = 10L

private fun formatOffset(ms: Long): String = when {
    ms > 0 -> "+$ms мс"
    else -> "$ms мс"
}

/**
 * Нижняя шторка настроек текста песни (открывается долгим нажатием на текст).
 * Глобальные настройки пишутся в [LyricsPrefs], смещение — отдельно для каждого трека.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DotifyLyricsControlSheet(
    prefs: LyricsPrefs,
    trackKey: String,
    offsetMs: Long,
    onOffsetChange: (Long) -> Unit,
    onToggleTranslate: () -> Unit,
    onDismiss: () -> Unit,
    family: FontFamily? = null,
    tier: Tier = Tier.FREE,
    syncing: Boolean = false,
    onSyncLyrics: () -> Unit = {},
    showTranslation: Boolean = false,
    translating: Boolean = false
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val syncMode by prefs.syncMode.collectAsState()
    val fontStep by prefs.fontSizeStep.collectAsState()
    val alignStyle by prefs.alignStyle.collectAsState()
    val animStyle by prefs.animStyle.collectAsState()
    val glowStyle by prefs.glowStyle.collectAsState()
    val fontStyle by prefs.fontStyle.collectAsState()
    val textAlign by prefs.textAlign.collectAsState()
    val inactiveAlpha by prefs.inactiveAlpha.collectAsState()
    var styleExpanded by remember { mutableStateOf(false) }
    val ff = family ?: FontFamily.Default

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SheetBg,
        contentColor = Color.White,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.3f))
            )
        }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Блок 1 — режим подсветки
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ModePill("По словам", syncMode == LyricsHighlightMode.WORD, ff, Modifier.weight(1f)) {
                    prefs.setSyncMode(LyricsHighlightMode.WORD)
                }
                ModePill("По строкам", syncMode == LyricsHighlightMode.LINE, ff, Modifier.weight(1f)) {
                    prefs.setSyncMode(LyricsHighlightMode.LINE)
                }
            }

            // Блок 2 — размер шрифта
            CapsuleSlider(
                label = "Размер",
                valueText = LyricsPrefs.FONT_LABELS[fontStep],
                fillStart = 0f,
                fillEnd = (fontStep + 1) / LyricsPrefs.FONT_LABELS.size.toFloat(),
                family = ff,
                onFraction = { f ->
                    prefs.setFontSizeStep((f * LyricsPrefs.FONT_LABELS.size).toInt().coerceIn(0, LyricsPrefs.FONT_LABELS.lastIndex))
                }
            )

            // Блок 3 — стиль и анимация
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { styleExpanded = !styleExpanded }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Стиль и анимация", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = ff)
                        Text(
                            "${LyricsPrefs.ALIGN_LABELS[alignStyle]}, ${LyricsPrefs.ANIM_LABELS[animStyle]}, ${LyricsPrefs.GLOW_LABELS[glowStyle].substringBefore(' ')}",
                            color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, fontFamily = ff
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.rotate(if (styleExpanded) 90f else 0f)
                    )
                }
                AnimatedVisibility(visible = styleExpanded) {
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionCaption("Анимация строки", ff)
                        OptionRow(LyricsPrefs.ALIGN_LABELS, alignStyle, ff) { prefs.setAlignStyle(it) }
                        SectionCaption("Скорость анимации", ff)
                        OptionRow(LyricsPrefs.ANIM_LABELS, animStyle, ff) { prefs.setAnimStyle(it) }
                        SectionCaption("Свечение текста", ff)
                        OptionRow(LyricsPrefs.GLOW_LABELS, glowStyle, ff) { prefs.setGlowStyle(it) }
                        SectionCaption("Шрифт текста", ff)
                        OptionRow(LyricsPrefs.FONT_STYLE_LABELS, fontStyle, ff, perRow = 2) { prefs.setFontStyle(it) }
                        SectionCaption("Выравнивание", ff)
                        OptionRow(LyricsPrefs.TEXT_ALIGN_LABELS, textAlign, ff) { prefs.setTextAlign(it) }
                    }
                }
            }

            // Блок 4 — смещение (биполярный слайдер), хранится отдельно для каждого трека
            fun commit(v: Long) {
                prefs.setTrackOffsetMs(trackKey, v)
                onOffsetChange(v)
            }
            val frac = ((offsetMs + OFFSET_RANGE_MS).toFloat() / (2f * OFFSET_RANGE_MS)).coerceIn(0f, 1f)
            CapsuleSlider(
                label = "Смещение",
                valueText = formatOffset(offsetMs),
                fillStart = minOf(0.5f, frac),
                fillEnd = maxOf(0.5f, frac),
                family = ff,
                onFraction = { f ->
                    val raw = (f * 2f - 1f) * OFFSET_RANGE_MS
                    val snapped = (raw / OFFSET_STEP_MS).roundToInt() * OFFSET_STEP_MS
                    commit(snapped.coerceIn(-OFFSET_RANGE_MS, OFFSET_RANGE_MS))
                },
                onDoubleTap = { commit(com.jarvis.app.lyrics.LyricsOffsets.DEFAULT_LEAD_MS) }
            )

            // Блок 4б — контраст неактивных строк (прозрачность фонового текста 20%..70%)
            val alphaSpan = LyricsPrefs.INACTIVE_MAX - LyricsPrefs.INACTIVE_MIN
            CapsuleSlider(
                label = "Контраст неактивных строк",
                valueText = "${(inactiveAlpha * 100f).roundToInt()}%",
                fillStart = 0f,
                fillEnd = ((inactiveAlpha - LyricsPrefs.INACTIVE_MIN) / alphaSpan).coerceIn(0f, 1f),
                family = ff,
                onFraction = { f ->
                    val raw = LyricsPrefs.INACTIVE_MIN + f * alphaSpan
                    prefs.setInactiveAlpha((raw * 20f).roundToInt() / 20f) // шаг 5%
                },
                onDoubleTap = { prefs.setInactiveAlpha(0.34f) }
            )

            val isCore = tier.atLeast(Tier.CORE)

            // Блок 5 — умная автосинхронизация (CORE+); на FREE — бейдж CORE
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable(enabled = !syncing) { onSyncLyrics() }
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (syncing) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                } else {
                    Icon(Icons.Rounded.Sync, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    if (syncing) "Синхронизация…" else "Синхронизировать текст",
                    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = ff
                )
                if (!isCore) {
                    Spacer(Modifier.width(8.dp))
                    TierBadge("CORE", ff)
                }
            }

            // Блок 6 — перевод (CORE+); включённый режим подсвечен белым
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(if (showTranslation && isCore) Color.White else Color.White.copy(alpha = 0.08f))
                    .clickable(enabled = !translating) { onToggleTranslate() }
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                val fg = if (showTranslation && isCore) DarkText else Color.White
                if (translating) {
                    CircularProgressIndicator(color = fg, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                } else {
                    Icon(Icons.Rounded.Translate, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text("Перевод", color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = ff)
                Spacer(Modifier.width(8.dp))
                Text("💎", fontSize = 15.sp)
                if (!isCore) {
                    Spacer(Modifier.width(8.dp))
                    TierBadge("CORE", ff)
                }
            }
        }
    }
}

@Composable
private fun TierBadge(text: String, family: FontFamily) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = family)
    }
}

@Composable
private fun ModePill(
    text: String,
    active: Boolean,
    family: FontFamily,
    modifier: Modifier,
    fontSize: Int = 15,
    onClick: () -> Unit
) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (active) Color.White else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (active) DarkText else Color.White,
            fontSize = fontSize.sp, fontWeight = FontWeight.SemiBold, fontFamily = family,
            textAlign = TextAlign.Center, maxLines = 2
        )
    }
}

@Composable
private fun SectionCaption(text: String, family: FontFamily) {
    Text(
        text,
        color = Color.White.copy(alpha = 0.6f),
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        fontFamily = family,
        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
    )
}

@Composable
private fun OptionRow(
    options: List<String>,
    selected: Int,
    family: FontFamily,
    perRow: Int = options.size,
    onSelect: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.indices.chunked(perRow.coerceAtLeast(1)).forEach { rowIdx ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowIdx.forEach { i ->
                    ModePill(options[i], selected == i, family, Modifier.weight(1f), fontSize = 13) { onSelect(i) }
                }
                // добиваем неполный ряд, чтобы кнопки были одной ширины
                repeat(perRow - rowIdx.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * Капсульный слайдер 52 dp: полоса заполнения [fillStart]..[fillEnd] (доли ширины) перетаскивается пальцем,
 * тап ставит значение, двойной тап вызывает [onDoubleTap]. Подписи поверх заливки инвертируются в тёмный цвет.
 */
@Composable
private fun CapsuleSlider(
    label: String,
    valueText: String,
    fillStart: Float,
    fillEnd: Float,
    family: FontFamily,
    onFraction: (Float) -> Unit,
    onDoubleTap: (() -> Unit)? = null
) {
    val onFrac by rememberUpdatedState(onFraction)
    val onDouble by rememberUpdatedState(onDoubleTap)
    var widthPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current

    Box(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { onDouble?.invoke() },
                    onTap = { o -> onFrac((o.x / size.width).coerceIn(0f, 1f)) }
                )
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> onFrac((o.x / size.width).coerceIn(0f, 1f)) }
                ) { change, _ ->
                    change.consume()
                    onFrac((change.position.x / size.width).coerceIn(0f, 1f))
                }
            }
    ) {
        Box(
            Modifier
                .offset { IntOffset((fillStart * widthPx).roundToInt(), 0) }
                .width(with(density) { ((fillEnd - fillStart).coerceAtLeast(0f) * widthPx).toDp() })
                .fillMaxHeight()
                .background(Color.White)
        )
        SliderLabels(label, valueText, family, Color.White, Modifier.fillMaxSize())
        SliderLabels(
            label, valueText, family, DarkText,
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    clipRect(left = fillStart * size.width, right = fillEnd * size.width) {
                        this@drawWithContent.drawContent()
                    }
                }
        )
    }
}

@Composable
private fun SliderLabels(label: String, value: String, family: FontFamily, color: Color, modifier: Modifier) {
    Row(
        modifier.padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = family, modifier = Modifier.weight(1f))
        Text(value, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = family)
    }
}
