package com.jarvis.app.ui.dotify

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val TAU: Float = (2.0 * PI).toFloat()

private enum class ArtKind { CASE, CAT, VOLTAGE, ECLIPSE, OBSIDIAN, FRAME, TITLE, SKIN, EMBLEM, EFFECT, DEFAULT }

private fun rarityColor(rarity: String): Color = when (rarity.trim().uppercase()) {
    "COMMON" -> Color(0xFF9AA3AF)
    "RARE" -> Color(0xFF3B9CFF)
    "EPIC" -> Color(0xFFA855F7)
    "MYTHIC" -> Color(0xFFFF3D81)
    "RELIC" -> Color(0xFFFFC53D)
    else -> Color(0xFF9AA3AF)
}

private fun resolveKind(itemKey: String, category: String): ArtKind {
    val k = itemKey.lowercase()
    val c = category.trim().uppercase()
    return when {
        k.contains("ночной вайб") || k.contains("night") || k.contains("case") -> ArtKind.CASE
        k.contains("zxc cat") -> ArtKind.CAT
        k.contains("bro voltage") -> ArtKind.VOLTAGE
        k.contains("eclipse duo") -> ArtKind.ECLIPSE
        k.contains("obsidian") -> ArtKind.OBSIDIAN
        k.contains("rainbow") || k.contains("cyber") || c == "FRAME" -> ArtKind.FRAME
        k.contains("znak") || k.contains("zlo") || c == "TITLE" -> ArtKind.TITLE
        c == "SKIN" -> ArtKind.SKIN
        c == "EMBLEM" -> ArtKind.EMBLEM
        c == "EFFECT" -> ArtKind.EFFECT
        else -> ArtKind.DEFAULT
    }
}

@Composable
fun ItemArtwork(
    itemKey: String,
    category: String,
    rarity: String,
    modifier: Modifier = Modifier
) {
    val rc = rarityColor(rarity)
    val kind = resolveKind(itemKey, category)
    val rainbow = itemKey.lowercase().contains("rainbow")

    val transition = rememberInfiniteTransition(label = "artwork")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing)),
        label = "phase"
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1800, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF15171C), Color(0xFF08090C))))
            .border(1.dp, rc.copy(alpha = 0.30f + 0.35f * pulse), shape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val s = size.minDimension
            val c = Offset(size.width / 2f, size.height / 2f)

            // подсветка по редкости
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(rc.copy(alpha = 0.16f + 0.10f * pulse), Color.Transparent),
                    center = c,
                    radius = s * 0.62f
                ),
                radius = s * 0.62f,
                center = c
            )

            when (kind) {
                ArtKind.CASE -> drawCaseArt(phase, pulse, rc)
                ArtKind.CAT -> drawCatArt(phase, pulse)
                ArtKind.VOLTAGE -> drawVoltageArt(phase, pulse)
                ArtKind.ECLIPSE -> drawEclipseArt(pulse, rc)
                ArtKind.OBSIDIAN -> drawObsidianArt(phase, pulse)
                ArtKind.FRAME -> drawFrameArt(phase, pulse, rc, rainbow)
                ArtKind.TITLE -> drawTitleArt(itemKey, phase, pulse, rc)
                ArtKind.SKIN -> drawSkinArt(phase, pulse, rc)
                ArtKind.EFFECT -> drawEffectArt(phase, pulse, rc)
                ArtKind.EMBLEM, ArtKind.DEFAULT -> drawEmblemArt(phase, pulse, rc)
            }
        }
    }
}

// ───────────────────────────── ХЕЛПЕРЫ ─────────────────────────────

private fun DrawScope.drawGlowCircle(center: Offset, radius: Float, color: Color, alpha: Float = 1f) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.35f), Color.Transparent),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}

private fun DrawScope.drawCenteredText(
    text: String,
    cx: Float,
    baselineY: Float,
    textSize: Float,
    color: Color,
    maxWidth: Float = Float.MAX_VALUE,
    glow: Boolean = false
) {
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            this.color = color.toArgb()
            this.textSize = textSize
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val w = paint.measureText(text)
        if (w > maxWidth && w > 0f) paint.textSize = textSize * maxWidth / w
        if (glow) paint.setShadowLayer(paint.textSize * 0.5f, 0f, 0f, color.toArgb())
        canvas.nativeCanvas.drawText(text, cx, baselineY, paint)
    }
}

private fun starPath(cx: Float, cy: Float, outer: Float, inner: Float, points: Int = 5, rot: Float = -90f): Path {
    val path = Path()
    val n = points * 2
    for (i in 0 until n) {
        val r = if (i % 2 == 0) outer else inner
        val a = (rot + i * 360f / n) * (PI.toFloat() / 180f)
        val x = cx + cos(a) * r
        val y = cy + sin(a) * r
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

// ───────────────────────────── 1. КЕЙС / НОЧНОЙ ВАЙБ ─────────────────────────────

private fun DrawScope.drawCaseArt(phase: Float, pulse: Float, rc: Color) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f
    val cyan = Color(0xFF00E5FF)
    val mag = Color(0xFFFF2BD6)

    drawGlowCircle(Offset(cx, cy), s * 0.5f, cyan, 0.22f + 0.12f * pulse)

    val bw = s * 0.58f
    val bh = s * 0.40f
    val left = cx - bw / 2f
    val top = cy - bh / 2f + s * 0.07f

    // внешний контур редкости
    drawRoundRect(
        color = rc.copy(alpha = 0.35f),
        topLeft = Offset(left - s * 0.02f, top - s * 0.02f),
        size = Size(bw + s * 0.04f, bh + s * 0.04f),
        cornerRadius = CornerRadius(s * 0.06f),
        style = Stroke(s * 0.008f)
    )
    // корпус
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(Color(0xFF10202F), Color(0xFF060A12)),
            startY = top,
            endY = top + bh
        ),
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = CornerRadius(s * 0.05f)
    )
    drawRoundRect(
        color = cyan.copy(alpha = 0.9f),
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = CornerRadius(s * 0.05f),
        style = Stroke(s * 0.012f)
    )
    // линия крышки
    drawLine(
        color = cyan.copy(alpha = 0.6f),
        start = Offset(left, top + bh * 0.28f),
        end = Offset(left + bw, top + bh * 0.28f),
        strokeWidth = s * 0.008f
    )
    // боковые неоновые вставки
    drawLine(mag.copy(alpha = 0.8f), Offset(left + bw * 0.1f, top + bh * 0.85f), Offset(left + bw * 0.35f, top + bh * 0.85f), strokeWidth = s * 0.01f, cap = StrokeCap.Round)
    drawLine(mag.copy(alpha = 0.8f), Offset(left + bw * 0.65f, top + bh * 0.85f), Offset(left + bw * 0.9f, top + bh * 0.85f), strokeWidth = s * 0.01f, cap = StrokeCap.Round)

    // скан-линия
    val sy = top + bh * phase
    drawLine(
        color = cyan.copy(alpha = 0.35f),
        start = Offset(left + s * 0.01f, sy),
        end = Offset(left + bw - s * 0.01f, sy),
        strokeWidth = s * 0.01f
    )

    // энерго-ядро
    val core = Offset(cx, top + bh * 0.66f)
    val r = s * 0.075f * (0.85f + 0.30f * pulse)
    drawCircle(
        brush = Brush.radialGradient(
            listOf(cyan.copy(alpha = 0.9f), mag.copy(alpha = 0.35f), Color.Transparent),
            center = core,
            radius = r * 3.4f
        ),
        radius = r * 3.4f,
        center = core
    )
    drawCircle(Color.White.copy(alpha = 0.95f), r * 0.55f, core)
    drawCircle(cyan, r, core, style = Stroke(s * 0.008f))

    // голографический замок
    val holo = 0.55f + 0.35f * sin(phase * TAU * 2f)
    val lockW = s * 0.15f
    val lockH = s * 0.10f
    val lockTop = top - lockH * 0.45f
    drawArc(
        color = cyan.copy(alpha = holo),
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(cx - s * 0.055f, lockTop - s * 0.10f),
        size = Size(s * 0.11f, s * 0.14f),
        style = Stroke(s * 0.013f, cap = StrokeCap.Round)
    )
    drawRoundRect(
        color = Color(0xFF07202A).copy(alpha = 0.9f),
        topLeft = Offset(cx - lockW / 2f, lockTop),
        size = Size(lockW, lockH),
        cornerRadius = CornerRadius(s * 0.02f)
    )
    drawRoundRect(
        color = cyan.copy(alpha = holo),
        topLeft = Offset(cx - lockW / 2f, lockTop),
        size = Size(lockW, lockH),
        cornerRadius = CornerRadius(s * 0.02f),
        style = Stroke(s * 0.01f)
    )
    drawCircle(cyan.copy(alpha = holo), s * 0.012f, Offset(cx, lockTop + lockH * 0.42f))
    drawLine(cyan.copy(alpha = holo), Offset(cx, lockTop + lockH * 0.42f), Offset(cx, lockTop + lockH * 0.75f), strokeWidth = s * 0.008f)
}

// ───────────────────────────── 2. ZXC CAT ─────────────────────────────

private fun DrawScope.drawCatArt(phase: Float, pulse: Float) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f
    val violet = Color(0xFFB14CFF)
    val pink = Color(0xFFFF4FA3)
    val cyan = Color(0xFF00F0FF)
    val ink = Color(0xFF0B0612)

    // аура
    drawCircle(
        brush = Brush.radialGradient(
            listOf(violet.copy(alpha = 0.35f + 0.2f * pulse), pink.copy(alpha = 0.15f), Color.Transparent),
            center = Offset(cx, cy),
            radius = s * 0.56f
        ),
        radius = s * 0.56f,
        center = Offset(cx, cy)
    )

    // плечи
    val shoulders = Path().apply {
        moveTo(cx - s * 0.32f, cy + s * 0.42f)
        quadraticBezierTo(cx, cy + s * 0.10f, cx + s * 0.32f, cy + s * 0.42f)
        close()
    }
    drawPath(shoulders, ink)
    drawPath(shoulders, pink.copy(alpha = 0.8f), style = Stroke(s * 0.010f, join = StrokeJoin.Round))

    // голова с ушами
    val head = Path().apply {
        moveTo(cx - s * 0.23f, cy - s * 0.02f)
        lineTo(cx - s * 0.23f, cy - s * 0.30f)
        lineTo(cx - s * 0.09f, cy - s * 0.18f)
        quadraticBezierTo(cx, cy - s * 0.21f, cx + s * 0.09f, cy - s * 0.18f)
        lineTo(cx + s * 0.23f, cy - s * 0.30f)
        lineTo(cx + s * 0.23f, cy - s * 0.02f)
        quadraticBezierTo(cx + s * 0.20f, cy + s * 0.17f, cx, cy + s * 0.17f)
        quadraticBezierTo(cx - s * 0.20f, cy + s * 0.17f, cx - s * 0.23f, cy - s * 0.02f)
        close()
    }
    drawPath(head, ink)
    drawPath(head, violet.copy(alpha = 0.35f), style = Stroke(s * 0.035f, join = StrokeJoin.Round))
    drawPath(head, pink, style = Stroke(s * 0.012f, join = StrokeJoin.Round))

    // усы
    for (side in listOf(-1f, 1f)) {
        for (i in -1..1) {
            drawLine(
                color = pink.copy(alpha = 0.7f),
                start = Offset(cx + side * s * 0.12f, cy + s * 0.07f + i * s * 0.02f),
                end = Offset(cx + side * s * 0.34f, cy + s * 0.05f + i * s * 0.055f),
                strokeWidth = s * 0.006f,
                cap = StrokeCap.Round
            )
        }
    }

    // глитч-глаза
    val glitch = sin(phase * TAU * 7f) > 0.90f
    val dx = if (glitch) s * 0.022f else 0f
    val glow = 0.7f + 0.3f * pulse
    for (side in listOf(-1f, 1f)) {
        val ex = cx + side * s * 0.10f
        val ey = cy - s * 0.03f
        fun eye(offX: Float, color: Color, alpha: Float) {
            rotate(degrees = side * -14f, pivot = Offset(ex + offX, ey)) {
                val p = Path().apply {
                    moveTo(ex + offX - s * 0.06f, ey)
                    lineTo(ex + offX, ey - s * 0.032f)
                    lineTo(ex + offX + s * 0.06f, ey)
                    lineTo(ex + offX, ey + s * 0.032f)
                    close()
                }
                drawPath(p, color.copy(alpha = alpha))
            }
        }
        drawGlowCircle(Offset(ex, ey), s * 0.12f, cyan, 0.35f * glow)
        eye(-dx, cyan, glow)
        eye(dx, pink, 0.75f * glow)
        drawCircle(Color.White.copy(alpha = 0.95f), s * 0.012f, Offset(ex, ey))
    }
    // нос
    drawCircle(pink, s * 0.01f, Offset(cx, cy + s * 0.07f))
}

// ───────────────────────────── 3. BRO VOLTAGE ─────────────────────────────

private fun DrawScope.drawBolt(a: Offset, b: Offset, seed: Int, amp: Float, color: Color, w: Float) {
    val rnd = Random(seed)
    val n = 8
    val path = Path().apply {
        moveTo(a.x, a.y)
        for (i in 1 until n) {
            val f = i / n.toFloat()
            lineTo(
                a.x + (b.x - a.x) * f,
                a.y + (b.y - a.y) * f + (rnd.nextFloat() * 2f - 1f) * amp
            )
        }
        lineTo(b.x, b.y)
    }
    drawPath(path, color.copy(alpha = 0.25f), style = Stroke(w * 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawVoltageArt(phase: Float, pulse: Float) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f
    val a = Offset(cx - s * 0.27f, cy)
    val b = Offset(cx + s * 0.27f, cy)
    val yellow = Color(0xFFFFE94D)
    val cyan = Color(0xFF00E5FF)
    val step = (phase * 12f).toInt()

    drawBolt(a, b, seed = step * 31 + 1, amp = s * 0.12f, color = cyan, w = s * 0.012f)
    drawBolt(a, b, seed = step * 17 + 5, amp = s * 0.09f, color = yellow, w = s * 0.008f)
    drawBolt(a, b, seed = step * 13 + 9, amp = s * 0.15f, color = Color.White.copy(alpha = 0.7f), w = s * 0.005f)

    val r = s * 0.095f * (0.9f + 0.2f * pulse)
    for ((center, col) in listOf(a to cyan, b to yellow)) {
        drawGlowCircle(center, r * 3f, col, 0.55f)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White, col, col.copy(alpha = 0.6f)),
                center = center,
                radius = r
            ),
            radius = r,
            center = center
        )
        drawCircle(Color.White.copy(alpha = 0.9f), r, center, style = Stroke(s * 0.007f))
    }
}

// ───────────────────────────── 4. ECLIPSE DUO ─────────────────────────────

private fun DrawScope.drawEclipseArt(pulse: Float, rc: Color) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f
    val r = s * 0.19f
    val d = s * 0.25f * (1f - pulse)
    val k = pulse * pulse
    val sunC = Offset(cx - d, cy)
    val moonC = Offset(cx + d, cy)
    val warm = Color(0xFFFFB86B)

    // корона
    drawCircle(
        brush = Brush.radialGradient(
            listOf(rc.copy(alpha = 0.10f + 0.80f * k), warm.copy(alpha = 0.35f * k), Color.Transparent),
            center = Offset(cx, cy),
            radius = s * 0.48f
        ),
        radius = s * 0.48f,
        center = Offset(cx, cy)
    )

    // солнце
    drawCircle(
        brush = Brush.radialGradient(listOf(Color.White, rc.copy(alpha = 0.9f)), center = sunC, radius = r),
        radius = r,
        center = sunC
    )
    drawCircle(rc, r * 1.12f, sunC, style = Stroke(s * 0.012f))

    // луна
    drawCircle(Color(0xFF050507), r * 0.98f, moonC)
    drawCircle(Color(0xFFD7DAE0), r * 1.12f, moonC, style = Stroke(s * 0.012f))

    // лучи короны при совпадении
    if (k > 0.35f) {
        val rays = 18
        for (i in 0 until rays) {
            val a = i * TAU / rays
            val inner = r * 1.18f
            val outer = r * (1.30f + 0.28f * ((i % 3) / 2f)) * (0.85f + 0.15f * k)
            drawLine(
                color = Color.White.copy(alpha = k * 0.85f),
                start = Offset(cx + cos(a) * inner, cy + sin(a) * inner),
                end = Offset(cx + cos(a) * outer, cy + sin(a) * outer),
                strokeWidth = s * 0.006f,
                cap = StrokeCap.Round
            )
        }
    }
}

// ───────────────────────────── 5. OBSIDIAN ─────────────────────────────

private fun DrawScope.drawObsidianArt(phase: Float, pulse: Float) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f - s * 0.03f

    drawGlowCircle(Offset(cx, cy), s * 0.48f, Color.White, 0.10f + 0.08f * pulse)

    val pts = listOf(
        Offset(cx, cy - s * 0.36f),
        Offset(cx + s * 0.26f, cy - s * 0.10f),
        Offset(cx + s * 0.20f, cy + s * 0.22f),
        Offset(cx, cy + s * 0.36f),
        Offset(cx - s * 0.20f, cy + s * 0.22f),
        Offset(cx - s * 0.26f, cy - s * 0.10f)
    )
    val center = Offset(cx, cy - s * 0.02f)
    val facets = listOf(
        Color(0xFF050505), Color(0xFF2A2A2E), Color(0xFF0E0E10),
        Color(0xFF3A3A40), Color(0xFF18181B), Color(0xFF4A4A52)
    )

    for (i in pts.indices) {
        val a = pts[i]
        val b = pts[(i + 1) % pts.size]
        val p = Path().apply {
            moveTo(center.x, center.y)
            lineTo(a.x, a.y)
            lineTo(b.x, b.y)
            close()
        }
        drawPath(p, facets[i])
    }

    // подвижный блик по граням
    val f6 = phase * pts.size
    val idx = f6.toInt() % pts.size
    val frac = f6 - f6.toInt()
    val glintAlpha = sin(frac * PI.toFloat()) * 0.38f
    run {
        val a = pts[idx]
        val b = pts[(idx + 1) % pts.size]
        val p = Path().apply {
            moveTo(center.x, center.y)
            lineTo(a.x, a.y)
            lineTo(b.x, b.y)
            close()
        }
        drawPath(p, Color.White.copy(alpha = glintAlpha))
    }

    // рёбра
    for (pt in pts) {
        drawLine(Color.White.copy(alpha = 0.45f), center, pt, strokeWidth = s * 0.006f)
    }
    val outline = Path().apply {
        moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
        close()
    }
    drawPath(outline, Color.White.copy(alpha = 0.85f), style = Stroke(s * 0.010f, join = StrokeJoin.Miter))

    // острый блик-звезда
    val g = pts[1]
    val gl = s * (0.05f + 0.05f * pulse)
    drawLine(Color.White, Offset(g.x - gl, g.y), Offset(g.x + gl, g.y), strokeWidth = s * 0.006f, cap = StrokeCap.Round)
    drawLine(Color.White, Offset(g.x, g.y - gl), Offset(g.x, g.y + gl), strokeWidth = s * 0.006f, cap = StrokeCap.Round)

    // метка #00
    drawCenteredText(
        text = "#00",
        cx = size.width / 2f,
        baselineY = size.height / 2f + s * 0.45f,
        textSize = s * 0.085f,
        color = Color.White.copy(alpha = 0.9f)
    )
}

// ───────────────────────────── 6. РАМКИ (RAINBOW / CYBER / FRAME) ─────────────────────────────

private fun DrawScope.drawFrameArt(phase: Float, pulse: Float, rc: Color, rainbow: Boolean) {
    val s = size.minDimension
    val c = Offset(size.width / 2f, size.height / 2f)
    val r = s * 0.32f
    val w = s * 0.07f

    // заглушка-аватар внутри рамки
    drawCircle(Color(0xFF0D0E12), r - w * 0.6f, c)
    drawCircle(Color.White.copy(alpha = 0.18f), s * 0.07f, Offset(c.x, c.y - s * 0.05f))
    val body = Path().apply {
        moveTo(c.x - s * 0.15f, c.y + r - w * 0.7f)
        quadraticBezierTo(c.x, c.y - s * 0.02f, c.x + s * 0.15f, c.y + r - w * 0.7f)
        close()
    }
    clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(c.x - r + w, c.y - r + w, c.x + r - w, c.y + r - w)) }) {
        drawPath(body, Color.White.copy(alpha = 0.14f))
    }

    if (rainbow) {
        val colors = listOf(
            Color(0xFFFF3B3B), Color(0xFFFF9F1C), Color(0xFFFFE94D), Color(0xFF3DFF7A),
            Color(0xFF00E5FF), Color(0xFF3B6BFF), Color(0xFFD14BFF), Color(0xFFFF3B3B)
        )
        rotate(degrees = phase * 360f, pivot = c) {
            drawCircle(Brush.sweepGradient(colors, center = c), r, c, alpha = 0.28f, style = Stroke(w * 1.9f))
            drawCircle(Brush.sweepGradient(colors, center = c), r, c, style = Stroke(w))
        }
    } else {
        val cyan = Color(0xFF00E5FF)
        val mag = Color(0xFFFF2BD6)
        drawCircle(cyan.copy(alpha = 0.12f + 0.12f * pulse), r, c, style = Stroke(w * 1.9f))
        drawCircle(
            color = cyan.copy(alpha = 0.30f),
            radius = r,
            center = c,
            style = Stroke(
                w * 0.6f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(s * 0.035f, s * 0.035f), phase * s * 0.07f)
            )
        )
        rotate(degrees = phase * 360f, pivot = c) {
            drawArc(
                color = cyan, startAngle = 0f, sweepAngle = 110f, useCenter = false,
                topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2f, r * 2f),
                style = Stroke(w, cap = StrokeCap.Round)
            )
            drawArc(
                color = mag, startAngle = 180f, sweepAngle = 110f, useCenter = false,
                topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2f, r * 2f),
                style = Stroke(w, cap = StrokeCap.Round)
            )
        }
    }
    // тонкий акцент редкости снаружи
    drawCircle(rc.copy(alpha = 0.55f), r + w * 1.25f, c, style = Stroke(s * 0.006f))
}

// ───────────────────────────── 7. ТИТУЛЫ (ZNAK / ZLO / TITLE) ─────────────────────────────

private fun DrawScope.drawTitleArt(itemKey: String, phase: Float, pulse: Float, rc: Color) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f
    val low = itemKey.lowercase()
    val neon = when {
        low.contains("znak") -> Color(0xFFFF1FA2)
        low.contains("zlo") -> Color(0xFFE53935)
        else -> rc
    }
    val pw = s * 0.84f
    val ph = s * 0.26f
    val left = cx - pw / 2f
    val top = cy - ph / 2f
    val corner = CornerRadius(ph * 0.28f)

    // внешнее свечение
    drawRoundRect(
        color = neon.copy(alpha = 0.12f + 0.16f * pulse),
        topLeft = Offset(left - s * 0.03f, top - s * 0.03f),
        size = Size(pw + s * 0.06f, ph + s * 0.06f),
        cornerRadius = CornerRadius(ph * 0.36f)
    )
    // тело плашки — градиент со свечением по центру
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(Color(0xFF0A0A0E), neon.copy(alpha = 0.55f + 0.2f * pulse), Color(0xFF0A0A0E)),
            startX = left,
            endX = left + pw
        ),
        topLeft = Offset(left, top),
        size = Size(pw, ph),
        cornerRadius = corner
    )
    // блик, пробегающий по плашке
    val clip = Path().apply {
        addRoundRect(RoundRect(left, top, left + pw, top + ph, corner))
    }
    clipPath(clip) {
        val x = left - pw * 0.2f + (pw * 1.4f) * phase
        drawRect(
            brush = Brush.horizontalGradient(
                listOf(Color.Transparent, Color.White.copy(alpha = 0.32f), Color.Transparent),
                startX = x - pw * 0.15f,
                endX = x + pw * 0.15f
            ),
            topLeft = Offset(left, top),
            size = Size(pw, ph)
        )
    }
    drawRoundRect(
        color = neon,
        topLeft = Offset(left, top),
        size = Size(pw, ph),
        cornerRadius = corner,
        style = Stroke(s * 0.010f)
    )
    drawCenteredText(
        text = itemKey.uppercase(),
        cx = cx,
        baselineY = cy + ph * 0.19f,
        textSize = ph * 0.58f,
        color = Color.White,
        maxWidth = pw * 0.82f,
        glow = true
    )
}

// ───────────────────────────── 8. СКИН ─────────────────────────────

private fun DrawScope.drawSkinArt(phase: Float, pulse: Float, rc: Color) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f

    // «зеркальная» панель
    val pw = s * 0.52f
    val ph = s * 0.68f
    val left = cx - pw / 2f
    val top = cy - ph / 2f
    val corner = CornerRadius(s * 0.07f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(rc.copy(alpha = 0.30f), Color(0xFF0B0C10)),
            startY = top,
            endY = top + ph
        ),
        topLeft = Offset(left, top),
        size = Size(pw, ph),
        cornerRadius = corner
    )
    // силуэт
    val head = Offset(cx, cy - s * 0.10f)
    drawCircle(rc.copy(alpha = 0.85f), s * 0.095f, head)
    val shoulders = Path().apply {
        moveTo(cx - s * 0.19f, cy + s * 0.31f)
        quadraticBezierTo(cx, cy - s * 0.02f, cx + s * 0.19f, cy + s * 0.31f)
        close()
    }
    clipPath(Path().apply { addRoundRect(RoundRect(left, top, left + pw, top + ph, corner)) }) {
        drawPath(shoulders, rc.copy(alpha = 0.65f))
        // диагональный блик
        val x = left - pw + (pw * 2.4f) * phase
        rotate(degrees = 20f, pivot = Offset(cx, cy)) {
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.30f), Color.Transparent),
                    startX = x - pw * 0.2f,
                    endX = x + pw * 0.2f
                ),
                topLeft = Offset(left - pw, top - ph * 0.2f),
                size = Size(pw * 3f, ph * 1.4f)
            )
        }
    }
    drawRoundRect(
        color = rc.copy(alpha = 0.55f + 0.35f * pulse),
        topLeft = Offset(left, top),
        size = Size(pw, ph),
        cornerRadius = corner,
        style = Stroke(s * 0.010f)
    )
}

// ───────────────────────────── 9. ЭФФЕКТ ─────────────────────────────

private fun DrawScope.drawEffectArt(phase: Float, pulse: Float, rc: Color) {
    val s = size.minDimension
    val c = Offset(size.width / 2f, size.height / 2f)

    drawGlowCircle(c, s * 0.34f, rc, 0.55f + 0.25f * pulse)
    drawCircle(Color.White.copy(alpha = 0.95f), s * 0.045f * (0.9f + 0.3f * pulse), c)

    val orbits = listOf(0.15f, 0.23f, 0.31f)
    for ((oi, rad) in orbits.withIndex()) {
        drawCircle(rc.copy(alpha = 0.18f), s * rad, c, style = Stroke(s * 0.005f))
        val count = 2 + oi
        val dir = if (oi % 2 == 0) 1f else -1f
        for (i in 0 until count) {
            val a = dir * phase * TAU * (oi + 1) + i * TAU / count
            val p = Offset(c.x + cos(a) * s * rad, c.y + sin(a) * s * rad)
            drawGlowCircle(p, s * 0.05f, rc, 0.8f)
            drawCircle(Color.White, s * 0.012f, p)
        }
    }
}

// ───────────────────────────── 10. ЭМБЛЕМА / ДЕФОЛТ ─────────────────────────────

private fun DrawScope.drawEmblemArt(phase: Float, pulse: Float, rc: Color) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f

    drawGlowCircle(Offset(cx, cy), s * 0.42f, rc, 0.30f + 0.20f * pulse)

    val w = s * 0.46f
    val h = s * 0.56f
    val left = cx - w / 2f
    val top = cy - h / 2f
    val shield = Path().apply {
        moveTo(cx, top)
        lineTo(left + w, top + h * 0.14f)
        lineTo(left + w, top + h * 0.55f)
        quadraticBezierTo(left + w, top + h * 0.86f, cx, top + h)
        quadraticBezierTo(left, top + h * 0.86f, left, top + h * 0.55f)
        lineTo(left, top + h * 0.14f)
        close()
    }
    drawPath(
        shield,
        Brush.verticalGradient(listOf(rc.copy(alpha = 0.40f), Color(0xFF0B0C10)), startY = top, endY = top + h)
    )
    drawPath(shield, rc.copy(alpha = 0.30f), style = Stroke(s * 0.030f, join = StrokeJoin.Round))
    drawPath(shield, rc, style = Stroke(s * 0.011f, join = StrokeJoin.Round))

    // звезда в центре с вращающимся ореолом
    val sc = Offset(cx, cy - s * 0.01f)
    rotate(degrees = phase * 360f, pivot = sc) {
        drawCircle(
            color = rc.copy(alpha = 0.55f),
            radius = s * 0.13f,
            center = sc,
            style = Stroke(
                s * 0.006f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(s * 0.02f, s * 0.02f))
            )
        )
    }
    val star = starPath(sc.x, sc.y, s * 0.095f * (0.92f + 0.12f * pulse), s * 0.04f)
    drawPath(star, Color.White.copy(alpha = 0.95f))
    drawPath(star, rc, style = Stroke(s * 0.006f, join = StrokeJoin.Round))
}
