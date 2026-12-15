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

private enum class ArtKind { FAME, CASE, CAT, VOLTAGE, ECLIPSE, OBSIDIAN, FRAME, TITLE, SKIN, EMBLEM, EFFECT, DEFAULT }

internal fun rarityColor(rarity: String): Color = when (rarity.trim().uppercase()) {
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
        k.startsWith("fame:") -> ArtKind.FAME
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
                ArtKind.FAME -> drawFameArt(itemKey.lowercase().removePrefix("fame:"), phase, pulse, rc)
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

// ───────────────────────────── НАГРАДЫ ФЕЙМА: УНИКАЛЬНЫЕ ОТРИСОВКИ ─────────────────────────────

private fun mixColor(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * k,
        green = a.green + (b.green - a.green) * k,
        blue = a.blue + (b.blue - a.blue) * k,
        alpha = 1f
    )
}

private fun DrawScope.drawFameArt(id: String, phase: Float, pulse: Float, rc: Color) {
    when (id) {
        "kishlak" -> drawKishlakArt(phase, pulse)
        "sleep_phase" -> drawSleepPhaseArt(phase, pulse)
        "lesopolosa" -> drawForestArt(phase, pulse)
        "lazzy2wice" -> drawSepiaArt(phase, pulse)
        "ddlion" -> drawMirrorArt(phase, pulse)
        "triplesixdelete" -> drawCyberCatArt(phase, pulse)
        "itai_maid" -> drawFirmamentArt(phase, pulse)
        "letov" -> drawTrainGoneArt(phase, pulse)
        "total_3500" -> drawVoidArt(phase, pulse)
        "total_8000" -> drawApexCrownArt(phase, pulse)
        else -> drawEmblemArt(phase, pulse, rc)
    }
}

// ── Кишлак · Титул «11:11»: тёмно-неоновая готика, глитч-цифры, разряды ──
private fun DrawScope.drawKishlakArt(phase: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    val s = size.minDimension
    val cx = w / 2f
    val violet = Color(0xFFB388FF)
    val magenta = Color(0xFFFF2BD6)
    val cyan = Color(0xFF00E5FF)

    drawRect(Brush.verticalGradient(listOf(Color(0xFF0B0614), Color(0xFF1A0A2E), Color(0xFF05030A))))

    // готическая стрельчатая арка
    val archW = s * 0.64f
    val archBottom = h * 0.94f
    val arch = Path().apply {
        moveTo(cx - archW / 2f, archBottom)
        lineTo(cx - archW / 2f, h * 0.44f)
        quadraticBezierTo(cx - archW / 2f, h * 0.20f, cx, h * 0.07f)
        quadraticBezierTo(cx + archW / 2f, h * 0.20f, cx + archW / 2f, h * 0.44f)
        lineTo(cx + archW / 2f, archBottom)
    }
    drawPath(arch, violet.copy(alpha = 0.16f + 0.14f * pulse), style = Stroke(s * 0.055f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(arch, violet.copy(alpha = 0.9f), style = Stroke(s * 0.012f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    // внутренняя арка и перемычка
    val inner = Path().apply {
        moveTo(cx - archW * 0.36f, archBottom)
        lineTo(cx - archW * 0.36f, h * 0.46f)
        quadraticBezierTo(cx - archW * 0.36f, h * 0.27f, cx, h * 0.17f)
        quadraticBezierTo(cx + archW * 0.36f, h * 0.27f, cx + archW * 0.36f, h * 0.46f)
        lineTo(cx + archW * 0.36f, archBottom)
    }
    drawPath(inner, violet.copy(alpha = 0.35f), style = Stroke(s * 0.006f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawLine(violet.copy(alpha = 0.25f), Offset(cx, h * 0.17f), Offset(cx, h * 0.34f), strokeWidth = s * 0.006f)

    // электрические разряды по краям арки
    val step = (phase * 10f).toInt()
    val boltOn = step % 3 != 0
    drawBolt(
        Offset(cx - archW / 2f, h * 0.50f), Offset(cx - archW * 0.12f, h * 0.58f), step * 7 + 1,
        s * 0.035f, cyan.copy(alpha = if (boltOn) 0.95f else 0.25f), s * 0.008f
    )
    drawBolt(
        Offset(cx + archW / 2f, h * 0.66f), Offset(cx + archW * 0.14f, h * 0.60f), step * 5 + 3,
        s * 0.035f, magenta.copy(alpha = if (boltOn) 0.25f else 0.9f), s * 0.008f
    )

    // «11:11» с микро-глитчем
    val glitch = (phase * 6f) % 1f < 0.10f
    val dx = if (glitch) s * 0.022f else s * 0.004f
    val ty = h * 0.60f
    val ts = s * 0.27f
    val mw = s * 0.74f
    drawCenteredText("11:11", cx - dx, ty, ts, magenta.copy(alpha = 0.55f), maxWidth = mw)
    drawCenteredText("11:11", cx + dx, ty, ts, cyan.copy(alpha = 0.55f), maxWidth = mw)
    drawCenteredText("11:11", cx, ty, ts, Color(0xFFF1E6FF), maxWidth = mw, glow = true)
    if (glitch) {
        // горизонтальный срез кадра
        drawRect(Color.White.copy(alpha = 0.18f), Offset(cx - mw / 2f, ty - ts * 0.55f), Size(mw, ts * 0.10f))
        drawRect(magenta.copy(alpha = 0.22f), Offset(cx - mw / 2f + dx * 2f, ty - ts * 0.25f), Size(mw * 0.6f, ts * 0.08f))
    }
    // сканлайны
    var y = 0f
    while (y < h) {
        drawLine(Color.Black.copy(alpha = 0.18f), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        y += s * 0.025f
    }
}

// ── Автостопом по фазе сна · Аура «Эхо 51»: ночной маяк и радиоволны ──
private fun DrawScope.drawSleepPhaseArt(phase: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    val s = size.minDimension
    val cx = w / 2f
    val lamp = Offset(cx, h * 0.40f)
    val mint = Color(0xFF7CFFE0)

    drawRect(Brush.verticalGradient(listOf(Color(0xFF040612), Color(0xFF0A1633), Color(0xFF0E2A3A))))
    // море
    drawRect(Color(0xFF061018), Offset(0f, h * 0.84f), Size(w, h * 0.16f))
    for (i in 0 until 4) {
        val wy = h * (0.87f + 0.03f * i)
        val sh = sin((phase + i * 0.2f) * TAU) * s * 0.02f
        drawLine(mint.copy(alpha = 0.10f), Offset(w * 0.1f + sh, wy), Offset(w * 0.9f + sh, wy), strokeWidth = s * 0.004f)
    }

    // концентрические радиоволны (эхо)
    for (k in 0 until 4) {
        val f = (phase + k * 0.25f) % 1f
        drawCircle(
            mint.copy(alpha = (1f - f) * 0.55f),
            radius = s * (0.07f + 0.66f * f),
            center = lamp,
            style = Stroke(s * 0.006f + s * 0.010f * (1f - f))
        )
    }

    // вращающийся луч
    rotate(phase * 360f, lamp) {
        val beam = Path().apply {
            moveTo(lamp.x, lamp.y)
            lineTo(lamp.x + s * 0.95f, lamp.y - s * 0.11f)
            lineTo(lamp.x + s * 0.95f, lamp.y + s * 0.11f)
            close()
        }
        drawPath(
            beam,
            Brush.horizontalGradient(
                listOf(Color(0xFFFFF3B0).copy(alpha = 0.60f), Color.Transparent),
                startX = lamp.x,
                endX = lamp.x + s * 0.95f
            )
        )
    }

    // башня
    val base = h * 0.88f
    val tower = Path().apply {
        moveTo(cx - s * 0.05f, lamp.y + s * 0.06f)
        lineTo(cx + s * 0.05f, lamp.y + s * 0.06f)
        lineTo(cx + s * 0.085f, base)
        lineTo(cx - s * 0.085f, base)
        close()
    }
    drawPath(tower, Color(0xFF0B0F1A))
    clipPath(tower) {
        for (i in 0 until 3) {
            val by = lamp.y + s * (0.16f + 0.17f * i)
            drawRect(Color(0xFFE9EEF7).copy(alpha = 0.55f), Offset(cx - s * 0.1f, by), Size(s * 0.2f, s * 0.05f))
        }
    }
    // фонарная комната и крыша
    drawRect(Color(0xFF0B0F1A), Offset(cx - s * 0.065f, lamp.y - s * 0.05f), Size(s * 0.13f, s * 0.11f))
    val roof = Path().apply {
        moveTo(cx - s * 0.085f, lamp.y - s * 0.05f)
        lineTo(cx, lamp.y - s * 0.13f)
        lineTo(cx + s * 0.085f, lamp.y - s * 0.05f)
        close()
    }
    drawPath(roof, Color(0xFF0B0F1A))
    drawGlowCircle(lamp, s * 0.17f, Color(0xFFFFF3B0), 0.65f + 0.30f * pulse)
    drawCircle(Color(0xFFFFFBE0), s * 0.028f, lamp)

    drawCenteredText("ЭХО 51", cx, h * 0.965f, s * 0.07f, mint.copy(alpha = 0.55f + 0.35f * pulse), maxWidth = s * 0.7f, glow = true)
}

// ── ЛЕСОПОЛОСА · Рамка «Лес»: ночной хвойный лес, туман, лунный свет ──
private fun DrawScope.drawPine(cx: Float, baseY: Float, tw: Float, th: Float, color: Color) {
    val path = Path()
    val tiers = 3
    for (t in 0 until tiers) {
        val apex = baseY - th + t * th * 0.26f
        val bottom = apex + th * 0.46f
        val hw = tw * (0.5f + 0.24f * t)
        path.moveTo(cx, apex)
        path.lineTo(cx + hw, bottom)
        path.lineTo(cx - hw, bottom)
        path.close()
    }
    path.addRect(androidx.compose.ui.geometry.Rect(cx - tw * 0.06f, baseY - th * 0.12f, cx + tw * 0.06f, baseY))
    drawPath(path, color)
}

private fun DrawScope.drawForestArt(phase: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    val s = size.minDimension
    val moonLight = Color(0xFFBFE3FF)

    drawRect(Brush.verticalGradient(listOf(Color(0xFF08101E), Color(0xFF14283C), Color(0xFF0B1A1A))))
    // луна
    val moon = Offset(w * 0.72f, h * 0.24f)
    drawGlowCircle(moon, s * 0.45f, moonLight, 0.30f + 0.10f * pulse)
    drawCircle(Color(0xFFEAF6FF), s * 0.075f, moon)
    drawCircle(Color(0xFFB9D3E6).copy(alpha = 0.6f), s * 0.016f, Offset(moon.x - s * 0.02f, moon.y + s * 0.012f))
    // звёзды
    val rs = Random(11)
    repeat(18) { i ->
        val tw = 0.3f + 0.5f * (0.5f + 0.5f * sin(phase * TAU + i))
        drawCircle(Color.White.copy(alpha = tw), s * 0.004f, Offset(rs.nextFloat() * w, rs.nextFloat() * h * 0.45f))
    }

    val far = Color(0xFF16303A)
    val near = Color(0xFF03090B)
    for (l in 0 until 3) {
        val depth = l / 2f
        val baseY = h * (0.66f + 0.13f * depth)
        val tone = mixColor(far, near, depth)
        val n = 6 + l * 2
        val th = s * (0.28f + 0.18f * depth)
        val tw = s * (0.15f + 0.05f * depth)
        val sway = sin(phase * TAU + l) * s * 0.004f * (0.5f + depth)
        for (i in -1..n) {
            val rnd = Random(l * 100 + i + 7)
            val x = (i + 0.5f + (l * 0.37f) % 1f) * (w / n) + sway
            drawPine(x, baseY, tw * (0.85f + 0.3f * rnd.nextFloat()), th * (0.75f + 0.5f * rnd.nextFloat()), tone)
        }
        drawRect(tone, Offset(0f, baseY), Size(w, h - baseY))
        // слоистый туман
        val fx = (phase + l * 0.33f) % 1f
        drawOval(
            Color(0xFFBFD8E6).copy(alpha = 0.07f + 0.05f * pulse),
            Offset(-w * 0.35f + fx * w * 0.7f, baseY - s * 0.07f),
            Size(w * 0.95f, s * 0.13f)
        )
        drawRect(
            Brush.verticalGradient(
                listOf(Color.Transparent, Color(0xFFBFD8E6).copy(alpha = 0.10f), Color.Transparent),
                startY = baseY - s * 0.10f,
                endY = baseY + s * 0.04f
            ),
            Offset(0f, baseY - s * 0.10f),
            Size(w, s * 0.14f)
        )
    }
    // рамка, подсвеченная луной
    drawRoundRect(
        moonLight.copy(alpha = 0.30f + 0.22f * pulse),
        topLeft = Offset(s * 0.03f, s * 0.03f),
        size = Size(w - s * 0.06f, h - s * 0.06f),
        cornerRadius = CornerRadius(s * 0.06f),
        style = Stroke(s * 0.012f)
    )
}

// ── LAZZY2WICE · Эффект «Сепия сетчатки»: тёплый плёночный кадр, виньетка, блик зрачка ──
private fun DrawScope.drawSepiaArt(phase: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    val s = size.minDimension
    val cx = w / 2f
    val cy = h / 2f
    val dark = Color(0xFF2B1A0E)
    val cream = Color(0xFFF1DDB5)

    drawRect(Brush.radialGradient(listOf(Color(0xFF7A5230), dark), center = Offset(cx, cy), radius = s * 0.8f))
    // фотокарточка
    val fw = s * 0.76f
    drawRect(cream.copy(alpha = 0.93f), Offset(cx - fw / 2f, cy - fw / 2f), Size(fw, fw))
    val iw = fw * 0.90f
    drawRect(
        Brush.radialGradient(listOf(Color(0xFFC9A06A), Color(0xFF6B4423)), center = Offset(cx, cy), radius = iw * 0.7f),
        Offset(cx - iw / 2f, cy - iw / 2f),
        Size(iw, iw)
    )
    // глаз
    val eyeW = iw * 0.82f
    val eyeH = iw * 0.36f
    val eye = Path().apply {
        moveTo(cx - eyeW / 2f, cy)
        quadraticBezierTo(cx, cy - eyeH * 1.6f, cx + eyeW / 2f, cy)
        quadraticBezierTo(cx, cy + eyeH * 1.6f, cx - eyeW / 2f, cy)
        close()
    }
    drawPath(eye, Color(0xFFF3E2C0))
    clipPath(eye) {
        val look = sin(phase * TAU) * eyeW * 0.05f
        val ic = Offset(cx + look, cy)
        val ir = eyeH * 1.05f
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFFD9A55B), Color(0xFF7A4A1E), Color(0xFF2B1A0E)), center = ic, radius = ir),
            ir,
            ic
        )
        for (i in 0 until 28) {
            val a = i * TAU / 28f
            drawLine(
                Color(0xFF3B2210).copy(alpha = 0.45f),
                Offset(ic.x + cos(a) * ir * 0.35f, ic.y + sin(a) * ir * 0.35f),
                Offset(ic.x + cos(a) * ir * 0.95f, ic.y + sin(a) * ir * 0.95f),
                strokeWidth = s * 0.003f
            )
        }
        drawCircle(Color(0xFF0B0603), ir * (0.34f + 0.08f * pulse), ic)
        // оптический блик зрачка
        val fl = Offset(ic.x - ir * 0.38f, ic.y - ir * 0.38f)
        drawGlowCircle(fl, ir * 0.6f, Color.White, 0.55f + 0.25f * pulse)
        drawCircle(Color.White.copy(alpha = 0.92f), ir * 0.10f, fl)
        drawLine(
            Color.White.copy(alpha = 0.30f + 0.25f * pulse),
            Offset(cx - eyeW * 0.5f, fl.y),
            Offset(cx + eyeW * 0.5f, fl.y),
            strokeWidth = s * 0.004f
        )
        // призрачные шестиугольные блики
        for (k in 1..3) {
            val gp = Offset(ic.x + ir * 0.55f * k * 0.5f, ic.y + ir * 0.5f * k * 0.5f)
            drawCircle(Color(0xFFFFE2B0).copy(alpha = 0.12f + 0.06f * pulse), ir * 0.10f * k, gp)
        }
    }
    drawPath(eye, dark, style = Stroke(s * 0.012f, join = StrokeJoin.Round))
    // плёночное зерно
    val rnd = Random((phase * 12f).toInt() + 5)
    repeat(90) {
        drawCircle(
            Color.White.copy(alpha = 0.08f + 0.10f * rnd.nextFloat()),
            s * 0.004f,
            Offset(rnd.nextFloat() * w, rnd.nextFloat() * h)
        )
    }
    // виньетка и тёплый тон
    drawRect(
        Brush.radialGradient(
            listOf(Color.Transparent, Color(0xFF1A0E06).copy(alpha = 0.88f)),
            center = Offset(cx, cy),
            radius = s * 0.75f
        )
    )
    drawRect(Color(0xFFFFB566).copy(alpha = 0.08f))
}

// ── ddlion · Скин «Зеркало 2»: треснувшее неоново-хромовое зеркало, двойное отражение ──
private fun DrawScope.drawMeanLion(cx: Float, cy: Float, s: Float, color: Color) {
    val r = s * 0.11f
    for (i in 0 until 14) {
        val a = i * TAU / 14f
        val p = Path().apply {
            moveTo(cx + cos(a - 0.16f) * r, cy + sin(a - 0.16f) * r)
            lineTo(cx + cos(a) * r * 1.9f, cy + sin(a) * r * 1.9f)
            lineTo(cx + cos(a + 0.16f) * r, cy + sin(a + 0.16f) * r)
            close()
        }
        drawPath(p, color)
    }
    drawCircle(color, r, Offset(cx, cy))
    drawCircle(Color.Black.copy(alpha = 0.55f), r * 0.13f, Offset(cx - r * 0.35f, cy - r * 0.1f))
    drawCircle(Color.Black.copy(alpha = 0.55f), r * 0.13f, Offset(cx + r * 0.35f, cy - r * 0.1f))
}

private fun DrawScope.drawMirrorArt(phase: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    val s = size.minDimension
    val cx = w / 2f
    val cy = h / 2f
    val cyan = Color(0xFF00E5FF)
    val mag = Color(0xFFFF2BD6)
    val mw = s * 0.62f
    val mh = s * 0.84f

    drawRect(Brush.verticalGradient(listOf(Color(0xFF0B1018), Color(0xFF05070C))))
    val mirror = Path().apply {
        addRoundRect(RoundRect(cx - mw / 2f, cy - mh / 2f, cx + mw / 2f, cy + mh / 2f, CornerRadius(mw * 0.5f)))
    }
    drawPath(mirror, cyan.copy(alpha = 0.12f + 0.12f * pulse), style = Stroke(s * 0.06f))
    drawPath(
        mirror,
        Brush.linearGradient(
            listOf(Color(0xFF2A3440), Color(0xFFCFE8F2), Color(0xFF55657A), Color(0xFFE8F6FF), Color(0xFF1B2330)),
            start = Offset(cx - mw / 2f, cy - mh / 2f),
            end = Offset(cx + mw / 2f, cy + mh / 2f)
        )
    )
    clipPath(mirror) {
        // двойное отражение
        val off = s * 0.03f * sin(phase * TAU)
        drawMeanLion(cx - off, cy + s * 0.02f, s, cyan.copy(alpha = 0.60f))
        drawMeanLion(cx + off, cy + s * 0.02f, s, mag.copy(alpha = 0.60f))
        // трещины от точки удара
        val ip = Offset(cx + mw * 0.08f, cy - mh * 0.05f)
        val rnd = Random(77)
        for (i in 0 until 9) {
            val a = i * TAU / 9f + rnd.nextFloat() * 0.4f
            var p = ip
            val path = Path()
            path.moveTo(ip.x, ip.y)
            var len = 0f
            val maxLen = s * (0.25f + 0.40f * rnd.nextFloat())
            while (len < maxLen) {
                val stp = s * 0.05f
                val da = (rnd.nextFloat() - 0.5f) * 0.5f
                p = Offset(p.x + cos(a + da) * stp, p.y + sin(a + da) * stp)
                path.lineTo(p.x, p.y)
                len += stp
            }
            drawPath(path, cyan.copy(alpha = 0.35f), style = Stroke(s * 0.016f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, Color.White.copy(alpha = 0.88f), style = Stroke(s * 0.005f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        // скользящий блик
        val gx = ((phase * 1.0f) % 1f) * (mw * 2.2f) - mw * 0.6f
        drawLine(
            Color.White.copy(alpha = 0.22f),
            Offset(cx - mw / 2f + gx, cy - mh / 2f),
            Offset(cx - mw / 2f + gx - mh * 0.35f, cy + mh / 2f),
            strokeWidth = s * 0.05f
        )
    }
    drawPath(mirror, Color.White.copy(alpha = 0.85f), style = Stroke(s * 0.012f))
}

// ── triplesixdelete · Эмблема «zxc cat»: кибер-кот, неоновые глаза, глитч-контур ──
private fun DrawScope.drawCyberCatArt(phase: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    val s = size.minDimension
    val cx = w / 2f
    val cy = h * 0.50f
    val neon = Color(0xFF39FF9C)
    val mag = Color(0xFFFF2BD6)
    val cyan = Color(0xFF00E5FF)
    val hw = s * 0.30f
    val hh = s * 0.24f
    val glitch = (phase * 5f) % 1f < 0.12f
    val gx = if (glitch) s * 0.028f else s * 0.006f

    fun head(dx: Float): Path = Path().apply {
        moveTo(cx + dx - hw, cy - hh * 0.3f)
        lineTo(cx + dx - hw * 0.95f, cy - hh * 1.45f)
        lineTo(cx + dx - hw * 0.35f, cy - hh * 0.78f)
        quadraticBezierTo(cx + dx, cy - hh * 0.95f, cx + dx + hw * 0.35f, cy - hh * 0.78f)
        lineTo(cx + dx + hw * 0.95f, cy - hh * 1.45f)
        lineTo(cx + dx + hw, cy - hh * 0.3f)
        quadraticBezierTo(cx + dx + hw * 1.02f, cy + hh * 1.0f, cx + dx, cy + hh * 1.05f)
        quadraticBezierTo(cx + dx - hw * 1.02f, cy + hh * 1.0f, cx + dx - hw, cy - hh * 0.3f)
        close()
    }

    drawRect(Brush.verticalGradient(listOf(Color(0xFF070B10), Color(0xFF0B1218))))
    drawGlowCircle(Offset(cx, cy), s * 0.5f, neon, 0.12f + 0.08f * pulse)

    drawPath(head(-gx), mag.copy(alpha = 0.75f), style = Stroke(s * 0.014f, join = StrokeJoin.Round))
    drawPath(head(gx), cyan.copy(alpha = 0.75f), style = Stroke(s * 0.014f, join = StrokeJoin.Round))
    drawPath(head(0f), Color(0xFF0B0F14))
    drawPath(head(0f), neon, style = Stroke(s * 0.012f, join = StrokeJoin.Round))

    // глаза
    val eyeY = cy - hh * 0.05f
    for (side in listOf(-1f, 1f)) {
        val ex = cx + side * hw * 0.42f
        drawGlowCircle(Offset(ex, eyeY), s * 0.10f, neon, 0.55f + 0.35f * pulse)
        val eye = Path().apply {
            moveTo(ex - s * 0.065f, eyeY)
            quadraticBezierTo(ex, eyeY - s * 0.05f, ex + s * 0.065f, eyeY)
            quadraticBezierTo(ex, eyeY + s * 0.05f, ex - s * 0.065f, eyeY)
            close()
        }
        drawPath(eye, neon)
        drawOval(
            Color(0xFF021208),
            Offset(ex - s * (0.008f + 0.006f * pulse), eyeY - s * 0.045f),
            Size(s * (0.016f + 0.012f * pulse), s * 0.09f)
        )
    }
    // нос и пасть «w»
    val nose = Path().apply {
        moveTo(cx - s * 0.022f, cy + hh * 0.38f)
        lineTo(cx + s * 0.022f, cy + hh * 0.38f)
        lineTo(cx, cy + hh * 0.52f)
        close()
    }
    drawPath(nose, mag)
    val mouth = Path().apply {
        moveTo(cx, cy + hh * 0.52f)
        quadraticBezierTo(cx - s * 0.03f, cy + hh * 0.78f, cx - s * 0.07f, cy + hh * 0.64f)
        moveTo(cx, cy + hh * 0.52f)
        quadraticBezierTo(cx + s * 0.03f, cy + hh * 0.78f, cx + s * 0.07f, cy + hh * 0.64f)
    }
    drawPath(mouth, neon, style = Stroke(s * 0.008f, cap = StrokeCap.Round))
    // усы
    for (i in 0 until 3) {
        val dy = (i - 1) * s * 0.035f
        drawLine(neon.copy(alpha = 0.6f), Offset(cx - hw * 0.55f, cy + hh * 0.5f + dy), Offset(cx - hw * 1.25f, cy + hh * 0.42f + dy * 1.8f), strokeWidth = s * 0.005f)
        drawLine(neon.copy(alpha = 0.6f), Offset(cx + hw * 0.55f, cy + hh * 0.5f + dy), Offset(cx + hw * 1.25f, cy + hh * 0.42f + dy * 1.8f), strokeWidth = s * 0.005f)
    }
    if (glitch) {
        drawRect(mag.copy(alpha = 0.30f), Offset(cx - hw * 1.3f + gx * 2f, cy - hh * 0.2f), Size(hw * 2.6f, hh * 0.18f))
        drawRect(cyan.copy(alpha = 0.22f), Offset(cx - hw * 1.3f - gx * 2f, cy + hh * 0.55f), Size(hw * 2.6f, hh * 0.10f))
    }
    drawCenteredText("zxc", cx, h * 0.93f, s * 0.09f, neon.copy(alpha = 0.8f), glow = true)
}

// ── Itai The Maid · Титул «Firmamentum»: небосвод, созвездия, мерцающие звёзды ──
private fun DrawScope.drawFirmamentArt(phase: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    val s = size.minDimension
    val cx = w / 2f
    val sky = Color(0xFF8FB8FF)

    drawRect(Brush.verticalGradient(listOf(Color(0xFF050818), Color(0xFF0E1B45), Color(0xFF1B2A6B))))
    drawLine(sky.copy(alpha = 0.07f), Offset(-s * 0.1f, h * 0.85f), Offset(w * 1.1f, h * 0.15f), strokeWidth = s * 0.24f)

    val rnd = Random(2024)
    repeat(70) { i ->
        val x = rnd.nextFloat() * w
        val y = rnd.nextFloat() * h
        val r = s * (0.003f + 0.007f * rnd.nextFloat())
        val tw = 0.35f + 0.65f * (0.5f + 0.5f * sin(phase * TAU * (1 + i % 3) + i))
        drawCircle(Color.White.copy(alpha = tw), r, Offset(x, y))
        if (r > s * 0.007f) drawGlowCircle(Offset(x, y), r * 5f, Color(0xFFBFD4FF), tw * 0.35f)
    }

    // созвездие
    val pts = listOf(
        Offset(w * 0.18f, h * 0.30f), Offset(w * 0.34f, h * 0.20f), Offset(w * 0.50f, h * 0.34f),
        Offset(w * 0.64f, h * 0.22f), Offset(w * 0.80f, h * 0.36f), Offset(w * 0.68f, h * 0.56f),
        Offset(w * 0.42f, h * 0.62f)
    )
    for (i in 0 until pts.size - 1) {
        drawLine(Color(0xFFBFD4FF).copy(alpha = 0.32f + 0.18f * pulse), pts[i], pts[i + 1], strokeWidth = s * 0.004f)
    }
    drawLine(Color(0xFFBFD4FF).copy(alpha = 0.22f), pts[2], pts[5], strokeWidth = s * 0.003f)
    pts.forEachIndexed { i, p ->
        val tw = 0.5f + 0.5f * sin(phase * TAU * 2f + i * 1.3f)
        drawGlowCircle(p, s * 0.05f, Color(0xFFDDE8FF), 0.4f + 0.3f * tw)
        drawCircle(Color.White, s * 0.01f, p)
        drawCircle(Color(0xFFBFD4FF).copy(alpha = 0.4f * tw), s * (0.02f + 0.02f * tw), p, style = Stroke(s * 0.003f))
    }
    // дуга небесного экватора
    rotate(phase * 360f * 0.1f, Offset(cx, h * 1.1f)) {
        drawArc(
            Color(0xFF8FB8FF).copy(alpha = 0.22f), 200f, 140f, false,
            Offset(cx - s * 0.7f, h * 1.1f - s * 0.7f), Size(s * 1.4f, s * 1.4f), style = Stroke(s * 0.004f)
        )
    }
    // падающая звезда
    val t = (phase * 1.0f) % 1f
    if (t < 0.28f) {
        val f = t / 0.28f
        val head = Offset(w * 0.92f - f * w * 0.40f, h * 0.06f + f * h * 0.30f)
        val tail = Offset(head.x + w * 0.14f, head.y - h * 0.10f)
        drawLine(Color.White.copy(alpha = (1f - f) * 0.9f), tail, head, strokeWidth = s * 0.006f, cap = StrokeCap.Round)
        drawGlowCircle(head, s * 0.03f, Color.White, 1f - f)
    }
    drawCenteredText("FIRMAMENTUM", cx, h * 0.91f, s * 0.075f, Color.White.copy(alpha = 0.88f), maxWidth = s * 0.82f, glow = true)
}

// ── Егор Летов · Реликвия «Поезд ушёл»: рельсы в перспективу, шум, искры ──
private fun DrawScope.drawTrainGoneArt(phase: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    val s = size.minDimension
    val cx = w / 2f
    val hy = h * 0.42f
    val vp = Offset(cx, hy)
    val gap = w * 0.28f

    drawRect(Brush.verticalGradient(listOf(Color(0xFF14100E), Color(0xFF3A2314), Color(0xFF7A4520)), startY = 0f, endY = hy), Offset.Zero, Size(w, hy))
    drawRect(Brush.verticalGradient(listOf(Color(0xFF1A1512), Color(0xFF070605)), startY = hy, endY = h), Offset(0f, hy), Size(w, h - hy))
    drawGlowCircle(vp, s * 0.55f, Color(0xFFFF8A3D), 0.32f + 0.10f * pulse)

    // шпалы убегают к горизонту
    for (i in 0 until 9) {
        val d = (((i / 9f) - phase) % 1f + 1f) % 1f
        val frac = d * d
        val y = hy + (h - hy) * frac
        val half = gap * frac * 1.35f
        drawLine(
            Color(0xFF4B3A2A).copy(alpha = 0.35f + 0.65f * frac),
            Offset(cx - half, y), Offset(cx + half, y),
            strokeWidth = s * 0.004f + s * 0.032f * frac
        )
    }
    // рельсы
    for (side in listOf(-1f, 1f)) {
        val bottom = Offset(cx + side * gap, h)
        drawLine(Color(0xFF8E877D), vp, bottom, strokeWidth = s * 0.022f)
        drawLine(Color(0xFFE2DAC9).copy(alpha = 0.75f), vp, Offset(bottom.x - side * s * 0.01f, bottom.y), strokeWidth = s * 0.006f)
    }
    // искры
    val rnd = Random(404)
    repeat(14) { i ->
        val f = 0.2f + 0.75f * ((i * 0.37f) % 1f)
        val side = if (i % 2 == 0) -1f else 1f
        val t = (phase * 1.3f + i * 0.071f) % 1f
        val sx = cx + side * gap * f + (rnd.nextFloat() - 0.5f) * s * 0.04f
        val sy = hy + (h - hy) * f - t * s * 0.20f
        drawCircle(Color(0xFFFFB347).copy(alpha = (1f - t) * 0.95f), s * 0.006f + s * 0.006f * f, Offset(sx, sy))
    }
    // индустриальный шум
    val nr = Random((phase * 10f).toInt() + 3)
    repeat(60) {
        drawCircle(Color.White.copy(alpha = 0.04f + 0.06f * nr.nextFloat()), s * 0.003f, Offset(nr.nextFloat() * w, nr.nextFloat() * h))
    }
    // габаритный огонь ушедшего поезда
    drawGlowCircle(vp, s * 0.07f * (0.8f + 0.4f * pulse), Color(0xFFFF2A2A), 0.9f)
    drawCircle(Color(0xFFFFB0A0), s * 0.008f, vp)
}

// ── Общий счётчик 3500 · Титул «993 // VOID»: разлом пустоты ──
private fun DrawScope.drawVoidArt(phase: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    val s = size.minDimension
    val cx = w / 2f
    val cy = h / 2f
    val violet = Color(0xFFB04CFF)

    drawRect(Brush.radialGradient(listOf(Color(0xFF1A0833), Color(0xFF05020C)), center = Offset(cx, cy), radius = s * 0.85f))

    val rnd = Random(993)
    val n = 9
    val centers = ArrayList<Offset>()
    for (i in 0..n) {
        val f = i / n.toFloat()
        centers.add(Offset(cx + (rnd.nextFloat() - 0.5f) * s * 0.16f + (f - 0.5f) * s * 0.10f, h * 0.03f + f * h * 0.94f))
    }
    val widths = FloatArray(n + 1) { i ->
        val f = i / n.toFloat()
        s * 0.075f * sin(PI.toFloat() * f) * (0.85f + 0.25f * pulse) + s * 0.004f
    }
    val rift = Path().apply {
        moveTo(centers[0].x - widths[0], centers[0].y)
        for (i in 1..n) lineTo(centers[i].x - widths[i], centers[i].y)
        for (i in n downTo 0) lineTo(centers[i].x + widths[i], centers[i].y)
        close()
    }
    drawPath(rift, Color.Black)
    clipPath(rift) {
        for (k in 0 until 4) {
            drawArc(
                Color(0xFF7A2CFF).copy(alpha = 0.40f), phase * 360f + k * 90f, 70f, false,
                Offset(cx - s * 0.3f, cy - s * 0.3f), Size(s * 0.6f, s * 0.6f), style = Stroke(s * 0.022f)
            )
        }
    }
    drawPath(rift, violet.copy(alpha = 0.16f + 0.14f * pulse), style = Stroke(s * 0.05f, join = StrokeJoin.Round))
    drawPath(rift, violet.copy(alpha = 0.95f), style = Stroke(s * 0.008f, join = StrokeJoin.Round))

    // частицы, втягиваемые в разлом
    repeat(16) { i ->
        val a = i * TAU / 16f + 0.4f
        val f = 1f - ((phase + i / 16f) % 1f)
        val r = f * s * 0.5f
        drawCircle(violet.copy(alpha = (1f - f) * 0.9f), s * 0.006f, Offset(cx + cos(a) * r, cy + sin(a) * r * 1.2f))
    }
    // неоновая гравировка
    drawCenteredText("993", cx, cy + s * 0.10f, s * 0.30f, Color(0xFFE9D5FF).copy(alpha = 0.92f), maxWidth = s * 0.7f, glow = true)
    drawCenteredText("// VOID", cx, h * 0.93f, s * 0.08f, violet, maxWidth = s * 0.7f, glow = true)
}

// ── Общий счётчик 8000 · Корона «APEX RELIC» ──
private fun DrawScope.drawApexCrownArt(phase: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    val s = size.minDimension
    val cx = w / 2f
    val cy = h * 0.48f
    val gold = Color(0xFFFFC53D)
    val gold2 = Color(0xFFFFE9A0)
    val neon = Color(0xFFFF9F1C)

    drawRect(Brush.verticalGradient(listOf(Color(0xFF1A1206), Color(0xFF0A0703))))
    rotate(phase * 360f, Offset(cx, cy)) {
        for (i in 0 until 12) {
            val a = i * TAU / 12f
            drawLine(
                gold.copy(alpha = 0.08f + 0.07f * pulse), Offset(cx, cy),
                Offset(cx + cos(a) * s * 0.75f, cy + sin(a) * s * 0.75f), strokeWidth = s * 0.03f
            )
        }
    }
    drawGlowCircle(Offset(cx, cy), s * 0.55f, neon, 0.25f + 0.12f * pulse)

    val bw = s * 0.60f
    val baseY = cy + s * 0.20f
    val topY = cy - s * 0.26f
    val crown = Path().apply {
        moveTo(cx - bw / 2f, baseY)
        lineTo(cx - bw / 2f, cy - s * 0.10f)
        lineTo(cx - bw * 0.25f, cy + s * 0.02f)
        lineTo(cx, topY)
        lineTo(cx + bw * 0.25f, cy + s * 0.02f)
        lineTo(cx + bw / 2f, cy - s * 0.10f)
        lineTo(cx + bw / 2f, baseY)
        close()
    }
    drawPath(crown, gold.copy(alpha = 0.22f + 0.12f * pulse), style = Stroke(s * 0.05f, join = StrokeJoin.Round))
    drawPath(
        crown,
        Brush.verticalGradient(listOf(gold2, gold, Color(0xFF9A6A10)), startY = topY, endY = baseY)
    )
    drawPath(crown, gold2, style = Stroke(s * 0.008f, join = StrokeJoin.Round))
    // обод
    drawRect(Color(0xFF7A520B), Offset(cx - bw / 2f, baseY - s * 0.06f), Size(bw, s * 0.06f))
    for (i in 0 until 5) {
        drawCircle(Color(0xFF00E5FF).copy(alpha = 0.85f), s * 0.012f, Offset(cx - bw * 0.4f + i * bw * 0.2f, baseY - s * 0.03f))
    }
    // самоцветы на зубцах
    val gemR = s * 0.03f * (1f + 0.25f * pulse)
    val tips = listOf(
        Offset(cx - bw / 2f, cy - s * 0.10f) to Color(0xFF00E5FF),
        Offset(cx, topY) to Color(0xFFFF2BD6),
        Offset(cx + bw / 2f, cy - s * 0.10f) to Color(0xFF00E5FF)
    )
    tips.forEach { (p, c) ->
        drawGlowCircle(p, gemR * 3.2f, c, 0.65f)
        drawCircle(c, gemR, p)
        drawCircle(Color.White.copy(alpha = 0.8f), gemR * 0.35f, Offset(p.x - gemR * 0.3f, p.y - gemR * 0.3f))
    }
    // парящие частицы
    repeat(18) { i ->
        val t = (phase + i * 0.057f) % 1f
        val x = cx + ((i % 9) - 4) * bw * 0.12f + sin(phase * TAU + i) * s * 0.02f
        val y = baseY - t * s * 0.85f
        drawCircle(gold.copy(alpha = (1f - t) * 0.9f), s * 0.006f + s * 0.004f * ((i % 3) / 2f), Offset(x, y))
    }
    drawCenteredText("APEX RELIC", cx, h * 0.94f, s * 0.075f, gold2, maxWidth = s * 0.82f, glow = true)
}
