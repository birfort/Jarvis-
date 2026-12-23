package com.jarvis.app.ui.lyrics

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val NOTE_W = 92f
private const val NOTE_H = 100f
private const val NOTE_TOP = 5f
private const val NOTE_BOTTOM = 96f
private const val BASE_ALPHA = 0.20f

/** Сдвоенная восьмушка в поле 92×100: две головки под углом -22°, два штиля и изогнутое ребро. */
private fun beamedNotePath(): Path {
    fun head(cx: Float, cy: Float): Path {
        val rx = 17f
        val ry = 12.5f
        val kx = rx * 0.5523f
        val ky = ry * 0.5523f
        val p = Path().apply {
            moveTo(-rx, 0f)
            cubicTo(-rx, -ky, -kx, -ry, 0f, -ry)
            cubicTo(kx, -ry, rx, -ky, rx, 0f)
            cubicTo(rx, ky, kx, ry, 0f, ry)
            cubicTo(-kx, ry, -rx, ky, -rx, 0f)
            close()
        }
        p.transform(Matrix().apply { translate(cx, cy); rotateZ(-22f) })
        return p
    }
    val stems = listOf(
        Path().apply { addRect(Rect(28.6f, 23f, 35.3f, 80f)) },
        Path().apply { addRect(Rect(82.6f, 12f, 89.3f, 70f)) }
    )
    val beam = Path().apply {
        moveTo(28.6f, 24f)
        cubicTo(28.6f, 20f, 30.8f, 17.6f, 34.5f, 17f)
        cubicTo(52f, 14.4f, 68f, 9.4f, 82f, 5.8f)
        cubicTo(86.2f, 4.8f, 89.3f, 7.4f, 89.3f, 11.8f)
        lineTo(89.3f, 22f)
        cubicTo(70f, 23.8f, 52f, 29f, 28.6f, 33.5f)
        close()
    }
    // объединяем в один контур: на полупрозрачной базе не видно стыков
    return (stems + beam + head(19f, 82f) + head(73f, 72f)).reduce { acc, part ->
        Path().apply { op(acc, part, PathOperation.Union) }
    }
}

/**
 * Нота с «жидкой» заливкой снизу вверх. [progress] читается только в фазе рисования (без рекомпозиции).
 * Offscreen-слой + SrcIn: градиент виден строго по форме ноты.
 */
@Composable
internal fun LiquidNote(
    progress: () -> Float,
    glow: () -> Float,
    glowColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 30.dp
) {
    Box(
        modifier
            .size(width = height * (NOTE_W / NOTE_H), height = height)
            .drawWithCache {
                val radius = size.height * 1.15f
                val brush = Brush.radialGradient(
                    colors = listOf(glowColor.copy(alpha = 1f), Color.Transparent),
                    center = center(size.width, size.height),
                    radius = radius
                )
                onDrawBehind {
                    val a = glow().coerceIn(0f, 0.28f)
                    if (a > 0.005f) drawCircle(brush, radius, center(size.width, size.height), alpha = a)
                }
            }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val k = size.height / NOTE_H
                    val path = beamedNotePath().apply { transform(Matrix().apply { scale(k, k) }) }
                    val band = 7.dp.toPx()
                    // p=0 — кромка целиком под нотой, p=1 — целиком над ней
                    val from = NOTE_BOTTOM * k + band / 2f
                    val to = NOTE_TOP * k - band / 2f
                    onDrawBehind {
                        drawPath(path, Color.White)
                        val level = from + (to - from) * progress().coerceIn(0f, 1f)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.White.copy(alpha = BASE_ALPHA),
                                0.55f to Color.White.copy(alpha = 0.72f),
                                1f to Color.White,
                                startY = level - band / 2f,
                                endY = level + band / 2f
                            ),
                            blendMode = BlendMode.SrcIn
                        )
                    }
                }
        )
    }
}

private fun center(w: Float, h: Float) = androidx.compose.ui.geometry.Offset(w / 2f, h / 2f)
