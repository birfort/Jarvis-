package com.jarvis.app.ui.dotify

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val GRID = 32

/** Яркость точек обложки (GRID×GRID) и фирменный тёмный цвет слайда. */
internal class RecapDots(val levels: FloatArray, val tone: Color)

@Composable
internal fun rememberRecapDots(bmp: Bitmap?): RecapDots? {
    val dots by produceState<RecapDots?>(null, bmp) {
        value = if (bmp == null || bmp.isRecycled) null else withContext(Dispatchers.Default) {
            runCatching {
                // аппаратный битмап нельзя читать по пикселям
                val soft = bmp.copy(Bitmap.Config.ARGB_8888, false)
                val small = Bitmap.createScaledBitmap(soft, GRID, GRID, true)
                val px = IntArray(GRID * GRID)
                small.getPixels(px, 0, GRID, 0, 0, GRID, GRID)
                val hsv = FloatArray(3)
                var x = 0.0
                var y = 0.0
                var weight = 0f
                val levels = FloatArray(px.size) { i ->
                    android.graphics.Color.colorToHSV(px[i], hsv)
                    val w = hsv[1] * hsv[2]
                    x += kotlin.math.cos(Math.toRadians(hsv[0].toDouble())) * w
                    y += kotlin.math.sin(Math.toRadians(hsv[0].toDouble())) * w
                    weight += w
                    hsv[2]
                }
                val hue = ((Math.toDegrees(kotlin.math.atan2(y, x)) + 360) % 360).toFloat()
                // чёрно-белая обложка остаётся графитово-синей
                val tone = if (weight / px.size < 0.05f) Color(0xFF26324A)
                else Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.65f, 0.42f)))
                RecapDots(levels, tone)
            }.getOrNull()
        }
    }
    return dots
}

/** Halftone: радиус точки зависит от яркости обложки. */
@Composable
internal fun HalftoneArt(dots: RecapDots?, modifier: Modifier) {
    Canvas(modifier) {
        val d = dots ?: return@Canvas
        val cell = minOf(size.width, size.height) / GRID
        val left = (size.width - cell * GRID) / 2f
        val top = (size.height - cell * GRID) / 2f
        for (i in d.levels.indices) {
            val v = d.levels[i]
            drawCircle(
                Color.White.copy(alpha = 0.25f + 0.55f * v),
                radius = cell * (0.10f + 0.36f * v),
                center = Offset(left + cell * (i % GRID + 0.5f), top + cell * (i / GRID + 0.5f))
            )
        }
    }
}

/** Радиальная спираль из точек для слайда рекордов. */
@Composable
internal fun DotSpiral(modifier: Modifier) {
    Canvas(modifier) {
        val max = minOf(size.width, size.height) / 2f
        for (i in 1..220) {
            val t = i / 220f
            val a = i * 2.39996f
            val r = max * 0.94f * kotlin.math.sqrt(t)
            drawCircle(
                Color.White.copy(alpha = 0.25f + 0.65f * t),
                radius = max * (0.008f + 0.028f * t),
                center = center + Offset(kotlin.math.cos(a) * r, kotlin.math.sin(a) * r)
            )
        }
    }
}

/** Обложка с подписью поверх затемнения. Без обложки остаётся тёмная карточка. */
@Composable
internal fun RecapCard(artist: String, title: String, head: String, sub: String, modifier: Modifier) {
    val art = rememberTrackArtwork(artist, title, null)
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.08f))) {
        if (art != null && !art.isRecycled) {
            Image(art.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(head, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1)
        }
    }
}
