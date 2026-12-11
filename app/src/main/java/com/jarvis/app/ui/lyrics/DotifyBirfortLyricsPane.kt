package com.jarvis.app.ui.lyrics

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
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

@Composable
fun DotifyBirfortLyricsPane(
    trackKey: String,
    lines: List<SyncedLyricLine>,
    reportedPositionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    artworkBitmap: Bitmap? = null,
    dominantArtworkColor: Color? = null,
    accentArtworkColor: Color? = null,
    customFontFamily: FontFamily = FontFamily.SansSerif,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val (extractedDom, extractedAcc) = rememberArtworkPaletteColors(artworkBitmap)
    val finalDominant = dominantArtworkColor ?: extractedDom
    val finalAccent = accentArtworkColor ?: extractedAcc

    val smoothPositionMs = rememberSmoothPlaybackPosition(
        trackKey = trackKey,
        reportedPositionMs = reportedPositionMs,
        isPlaying = isPlaying
    )

    val activeIndex by remember(lines, smoothPositionMs) {
        derivedStateOf {
            findActiveLyricIndex(lines = lines, smoothPositionMs = smoothPositionMs)
        }
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var userScrolling by remember { mutableStateOf(false) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            userScrolling = true
        } else if (userScrolling) {
            delay(2500L)
            userScrolling = false
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "birfort_lyrics_glow")
    val glowAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_alpha"
    )

    val cardShape = RoundedCornerShape(28.dp)
    val obsidianSurface = Color(0xFF07070B)
    val birfortViolet = Color(0xFFA855F7)

    BoxWithConstraints(
        modifier = modifier
            .clip(cardShape)
            .background(obsidianSurface)
            .drawBehind {
                drawDotifyBirfortBackdrop(
                    dominant = finalDominant,
                    accent = finalAccent,
                    birfortViolet = birfortViolet,
                    pulse = glowAlpha
                )
            }
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.16f),
                        birfortViolet.copy(alpha = 0.35f),
                        finalAccent.copy(alpha = 0.18f),
                        Color.White.copy(alpha = 0.05f)
                    )
                ),
                shape = cardShape
            )
    ) {
        val density = LocalDensity.current
        val paneMaxHeight = maxHeight
        val centerOffsetPx = with(density) { (paneMaxHeight * 0.35f).roundToPx() }

        // Автоскролл срабатывает ТОЛЬКО при смене активной строки (0 дёрганий)
        LaunchedEffect(activeIndex, userScrolling, trackKey) {
            if (activeIndex >= 0 && !userScrolling) {
                listState.animateScrollToItem(
                    index = activeIndex,
                    scrollOffset = -centerOffsetPx
                )
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Аккуратный стеклянный HUD-хедер
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(0.5.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (isPlaying) finalAccent.copy(alpha = glowAlpha)
                                else Color.White.copy(alpha = 0.35f)
                            )
                    )
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(
                        text = if (isPlaying) "LYRICS // SYNC" else "LYRICS // PAUSE",
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.1.sp
                    )
                }

                Text(
                    text = "${formatTimeMs(smoothPositionMs)} / ${formatTimeMs(durationMs)}",
                    color = Color.White.copy(alpha = 0.48f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                if (lines.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Синхронизированный текст не найден",
                            color = Color.White.copy(alpha = 0.42f),
                            fontSize = 14.sp,
                            fontFamily = customFontFamily
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .drawVerticalEdgeFade(),
                        contentPadding = PaddingValues(
                            start = 22.dp,
                            end = 22.dp,
                            top = 20.dp,
                            bottom = paneMaxHeight * 0.46f
                        ),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        itemsIndexed(
                            items = lines,
                            key = { index, line -> "${trackKey}_${index}_${line.startTimeMs}" }
                        ) { index, line ->
                            val isActive = index == activeIndex
                            val distance = if (activeIndex >= 0) abs(index - activeIndex) else 1

                            val progress = when {
                                isActive -> {
                                    val span = (line.endTimeMs - line.startTimeMs).coerceAtLeast(250L)
                                    ((smoothPositionMs - line.startTimeMs).toFloat() / span).coerceIn(0f, 1f)
                                }
                                index < activeIndex -> 1f
                                else -> 0f
                            }

                            DotifyLyricRow(
                                text = line.text,
                                isActive = isActive,
                                distance = distance,
                                progress = progress,
                                accentColor = finalAccent,
                                birfortNeon = birfortViolet,
                                fontFamily = customFontFamily,
                                onClick = {
                                    userScrolling = false
                                    onSeekTo(line.startTimeMs)
                                }
                            )
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = userScrolling && activeIndex >= 0,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFF13111C).copy(alpha = 0.90f))
                            .border(1.dp, birfortViolet.copy(alpha = 0.50f), CircleShape)
                            .clickable {
                                userScrolling = false
                                scope.launch {
                                    listState.animateScrollToItem(
                                        index = activeIndex,
                                        scrollOffset = -centerOffsetPx
                                    )
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "↻ ВЕРНУТЬ СИНХРОНИЗАЦИЮ",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 0.8.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DotifyLyricRow(
    text: String,
    isActive: Boolean,
    distance: Int,
    progress: Float,
    accentColor: Color,
    birfortNeon: Color,
    fontFamily: FontFamily,
    onClick: () -> Unit
) {
    // GPU-масштабирование без пересчёта высоты текста (0 Layout Thrashing)
    val scale by animateFloatAsState(
        targetValue = if (isActive) 1.05f else 0.96f,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 340f),
        label = "line_scale"
    )

    val targetAlpha = when {
        isActive -> 1.0f
        distance == 1 -> 0.45f
        distance == 2 -> 0.28f
        else -> 0.16f
    }
    val alpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(240),
        label = "line_alpha"
    )

    val blurRadius = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isActive) {
        (distance * 0.6f).coerceAtMost(2.0f).dp
    } else {
        0.dp
    }

    val fillBrush = remember(progress, accentColor, birfortNeon) {
        val stop = progress.coerceIn(0.02f, 0.98f)
        Brush.horizontalGradient(
            0.0f to Color.White,
            stop to Color.White,
            (stop + 0.08f).coerceAtMost(1f) to Color.White.copy(alpha = 0.40f),
            1.0f to Color.White.copy(alpha = 0.34f)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .then(if (blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier)
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .then(
                if (isActive) {
                    Modifier
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    birfortNeon.copy(alpha = 0.14f),
                                    accentColor.copy(alpha = 0.05f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                } else {
                    Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                }
            )
    ) {
        Text(
            text = text.ifBlank { "•••" },
            style = if (isActive) {
                TextStyle(
                    brush = fillBrush,
                    fontSize = 23.sp,
                    lineHeight = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = fontFamily,
                    letterSpacing = (-0.3).sp
                )
            } else {
                TextStyle(
                    color = Color.White,
                    fontSize = 23.sp,
                    lineHeight = 30.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = fontFamily,
                    letterSpacing = (-0.3).sp
                )
            }
        )
    }
}

private fun DrawScope.drawDotifyBirfortBackdrop(
    dominant: Color,
    accent: Color,
    birfortViolet: Color,
    pulse: Float
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(dominant.copy(alpha = 0.42f), Color.Transparent),
            center = Offset(size.width * 0.2f, size.height * 0.15f),
            radius = size.maxDimension * 0.75f
        ),
        radius = size.maxDimension * 0.75f,
        center = Offset(size.width * 0.2f, size.height * 0.15f)
    )

    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                birfortViolet.copy(alpha = 0.22f * pulse),
                accent.copy(alpha = 0.11f),
                Color.Transparent
            ),
            center = Offset(size.width * 0.85f, size.height * 0.82f),
            radius = size.maxDimension * 0.65f
        ),
        radius = size.maxDimension * 0.65f,
        center = Offset(size.width * 0.85f, size.height * 0.82f)
    )
}

private fun Modifier.drawVerticalEdgeFade(): Modifier = this.graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.07f to Color.Black,
            0.88f to Color.Black,
            1.0f to Color.Transparent
        ),
        blendMode = BlendMode.DstIn
    )
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L)) / 1000L
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%02d:%02d".format(min, sec)
}
