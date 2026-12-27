package com.jarvis.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jarvis.app.model.OrbMode
import com.jarvis.app.ui.theme.J
import com.jarvis.app.JarvisApp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.hypot
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun ReactorOrb(
    mode: OrbMode,
    level: Float,
    animate: Boolean,
    rich: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val j = J()
    val spin: Float
    val breath: Float
    if (animate) {
        val t = rememberInfiniteTransition(label = "orb")
        val s by t.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(if (rich) 4200 else 8000, easing = LinearEasing)),
            label = "spin"
        )
        val b by t.animateFloat(
            initialValue = 0.9f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(if (rich) 1700 else 3200), RepeatMode.Reverse),
            label = "breath"
        )
        spin = s
        breath = b
    } else {
        spin = 18f
        breath = 0.96f
    }
    val desc = when (mode) {
        OrbMode.IDLE -> "Орб, покой. Нажмите, чтобы слушать."
        OrbMode.LISTEN -> "Слушаю"
        OrbMode.THINK -> "Думаю"
        OrbMode.SPEAK -> "Говорю"
        OrbMode.ACT -> "Выполняю"
        OrbMode.ERROR -> "Ошибка"
    }
    Canvas(
        modifier
            .size(196.dp)
            .semantics { contentDescription = desc }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val base = min(size.width, size.height) / 2f
        val listenBoost = if (mode == OrbMode.LISTEN) level.coerceIn(0f, 1f) else 0f
        val speak = if (mode == OrbMode.SPEAK) 0.06f * sin(Math.toRadians(spin.toDouble() * 2)).toFloat() else 0f
        val scale = breath + listenBoost * 0.12f + speak
        val accent = if (mode == OrbMode.ERROR) j.bad else j.accent
        if (rich) {
            drawCircle(color = accent.al(0.08f * breath), radius = base * 0.98f, center = c)
        }
        drawCircle(
            color = accent.copy(alpha = 0.16f),
            radius = base * (0.78f * scale + listenBoost * 0.08f),
            center = c,
            style = Stroke(width = 2.dp.toPx())
        )
        val ticks = 12
        for (i in 0 until ticks) {
            val a = Math.toRadians((spin * 0.15f + i * (360f / ticks)).toDouble())
            val inner = base * 0.62f
            val outer = base * (0.70f + if (i % 3 == 0) 0.05f else 0f)
            val p1 = Offset(c.x + cos(a).toFloat() * inner, c.y + sin(a).toFloat() * inner)
            val p2 = Offset(c.x + cos(a).toFloat() * outer, c.y + sin(a).toFloat() * outer)
            drawLine(accent.copy(alpha = 0.75f), p1, p2, strokeWidth = if (i % 3 == 0) 3.dp.toPx() else 1.5.dp.toPx(), cap = StrokeCap.Round)
        }
        if (mode == OrbMode.THINK || mode == OrbMode.ACT) {
            val sweep = if (mode == OrbMode.ACT) 78f else 46f
            drawArc(
                color = accent,
                startAngle = spin,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(c.x - base * 0.5f, c.y - base * 0.5f),
                size = Size(base, base),
                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = j.accent2.copy(alpha = 0.8f),
                startAngle = spin + 140f,
                sweepAngle = 28f,
                useCenter = false,
                topLeft = Offset(c.x - base * 0.36f, c.y - base * 0.36f),
                size = Size(base * 0.72f, base * 0.72f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        drawCircle(color = j.card, radius = base * 0.34f * scale, center = c)
        drawCircle(
            color = accent.copy(alpha = if (mode == OrbMode.ERROR) 0.85f else 0.9f),
            radius = base * (0.16f + listenBoost * 0.08f) * (if (mode == OrbMode.SPEAK) breath else 1f),
            center = c
        )
        drawCircle(
            color = j.bg.copy(alpha = 0.35f),
            radius = base * 0.06f,
            center = c
        )
    }
}


@Composable
fun JarvisOrbHost(
    mode: OrbMode,
    level: Float,
    animate: Boolean,
    rich: Boolean,
    style: String,
    pixel: String,
    flow: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (style) {
        "live_ring" -> {
            val app = LocalContext.current.applicationContext as? JarvisApp
            LiveRingOrb(mode, level, animate, rich, app?.v6?.mood()?.id ?: "auto", onClick, modifier)
        }
        "reactor" -> ReactorOrb(mode, level, animate, rich, onClick, modifier)
        "sphere" -> SphereOrb(mode, level, animate, rich, onClick, modifier)
        "pixel" -> PixelOrb(mode, level, animate, rich, onClick, modifier, pixel)
        "wave" -> WaveOrb(mode, level, animate, rich, flow, onClick, modifier)
        else -> FieldOrb(mode, level, animate, rich, flow, if (style == "dots") "dot" else "hex", pixel, onClick, modifier)
    }
}

@Composable
fun SphereOrb(
    mode: OrbMode,
    level: Float,
    animate: Boolean,
    rich: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val j = J()
    val phase: Float
    if (animate) {
        val t = rememberInfiniteTransition(label = "sphere")
        val p by t.animateFloat(
            initialValue = 0f,
            targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(tween(if (rich) 9000 else 16000, easing = LinearEasing)),
            label = "phase"
        )
        phase = p
    } else {
        phase = 0.6f
    }
    val desc = when (mode) {
        OrbMode.IDLE -> "Сфера, покой. Нажмите, чтобы слушать."
        OrbMode.LISTEN -> "Слушаю"
        OrbMode.THINK -> "Думаю"
        OrbMode.SPEAK -> "Говорю"
        OrbMode.ACT -> "Выполняю"
        OrbMode.ERROR -> "Ошибка"
    }
    Canvas(
        modifier
            .size(232.dp)
            .semantics { contentDescription = desc }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val base = min(size.width, size.height) / 2f
        val accent = if (mode == OrbMode.ERROR) j.bad else j.accent
        val boost = if (mode == OrbMode.LISTEN) level.coerceIn(0f, 1f) else 0f
        val speed = when (mode) {
            OrbMode.THINK -> 2.4f
            OrbMode.ACT -> 3.2f
            OrbMode.LISTEN -> 1.4f
            OrbMode.SPEAK -> 1.6f
            else -> 1f
        }
        val wob = when (mode) {
            OrbMode.LISTEN -> 0.05f + boost * 0.16f
            OrbMode.SPEAK -> 0.10f
            OrbMode.THINK -> 0.07f
            OrbMode.ACT -> 0.08f
            OrbMode.ERROR -> 0.12f
            else -> 0.035f
        }
        val rot = phase * speed
        val tilt = 0.45f
        val cosT = cos(tilt)
        val sinT = sin(tilt)
        val r0 = base * 0.78f
        val rings = if (rich) 11 else 8
        val meridians = if (rich) 18 else 12
        val segs = if (rich) 56 else 36
        val pi = 3.1415927f
        val xs = FloatArray(segs + 1)
        val ys = FloatArray(segs + 1)
        val zs = FloatArray(segs + 1)
        val stroke = 1.2.dp.toPx()

        drawCircle(color = accent.copy(alpha = 0.07f), radius = base * 0.96f, center = Offset(cx, cy))

        fun project(idx: Int, lat: Float, lon: Float) {
            val wave = 1f + wob * sin(3f * lon + phase * 3f) * cos(2f * lat + phase * 2f)
            val r = r0 * wave * (1f + boost * 0.12f)
            val cl = cos(lat)
            val x = r * cl * cos(lon + rot)
            val y = r * sin(lat)
            val z = r * cl * sin(lon + rot)
            xs[idx] = cx + x
            ys[idx] = cy + (y * cosT - z * sinT)
            zs[idx] = (y * sinT + z * cosT) / r0
        }

        fun strip() {
            for (k in 0 until segs) {
                val depth = (zs[k] + zs[k + 1]) / 2f
                val a = (0.16f + 0.6f * ((depth + 1f) / 2f)).coerceIn(0.08f, 0.9f)
                drawLine(
                    color = accent.copy(alpha = a),
                    start = Offset(xs[k], ys[k]),
                    end = Offset(xs[k + 1], ys[k + 1]),
                    strokeWidth = stroke
                )
            }
        }

        for (i in 1 until rings) {
            val lat = -pi / 2f + pi * i / rings
            for (k in 0..segs) project(k, lat, 2f * pi * k / segs)
            strip()
        }
        for (m in 0 until meridians) {
            val lon = 2f * pi * m / meridians
            for (k in 0..segs) project(k, -pi / 2f + pi * k / segs, lon)
            strip()
        }
        if (mode == OrbMode.THINK || mode == OrbMode.ACT) {
            val sweep = if (mode == OrbMode.ACT) 80f else 50f
            drawArc(
                color = accent,
                startAngle = rot * 57.29578f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(cx - base * 0.93f, cy - base * 0.93f),
                size = Size(base * 1.86f, base * 1.86f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        drawCircle(color = accent.copy(alpha = 0.9f), radius = base * (0.04f + boost * 0.05f), center = Offset(cx, cy))
    }
}

@Composable
fun PixelOrb(
    mode: OrbMode,
    level: Float,
    animate: Boolean,
    rich: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pixel: String = "normal"
) {
    val j = J()
    val phase: Float
    if (animate) {
        val t = rememberInfiniteTransition(label = "pixel")
        val p by t.animateFloat(
            initialValue = 0f,
            targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(tween(if (rich) 11000 else 18000, easing = LinearEasing)),
            label = "phase"
        )
        phase = p
    } else {
        phase = 0.8f
    }
    val desc = when (mode) {
        OrbMode.IDLE -> "Пиксельная сфера, покой. Нажмите, чтобы слушать."
        OrbMode.LISTEN -> "Слушаю"
        OrbMode.THINK -> "Думаю"
        OrbMode.SPEAK -> "Говорю"
        OrbMode.ACT -> "Выполняю"
        OrbMode.ERROR -> "Ошибка"
    }
    Canvas(
        modifier
            .size(232.dp)
            .semantics { contentDescription = desc }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val base = min(size.width, size.height) / 2f
        val accent = if (mode == OrbMode.ERROR) j.bad else j.accent
        val boost = if (mode == OrbMode.LISTEN) level.coerceIn(0f, 1f) else 0f
        val speed = when (mode) {
            OrbMode.THINK -> 2.2f
            OrbMode.ACT -> 3.0f
            OrbMode.LISTEN -> 1.3f
            OrbMode.SPEAK -> 1.5f
            else -> 1f
        }
        val cell = when (pixel) {
            "fine" -> 4.5.dp.toPx()
            "big" -> 9.dp.toPx()
            else -> 6.dp.toPx()
        }
        val radius = base * 0.9f * (1f + boost * 0.08f)
        val rot = phase * speed
        val sinR = sin(rot)
        val cosR = cos(rot)
        val n = (radius / cell).toInt() + 1
        for (gy in -n..n) {
            for (gx in -n..n) {
                val px = gx * cell
                val py = gy * cell
                val nx = px / radius
                val ny = py / radius
                val d2 = nx * nx + ny * ny
                if (d2 > 1f) continue
                val nz = sqrt(1f - d2)
                val ox = nx * cosR + nz * sinR
                val oz = -nx * sinR + nz * cosR
                val lat = asin(ny)
                val lon = atan2(oz, ox)
                val tex = 0.5f + 0.5f * sin(3f * lon + 2f * lat + phase * 2f) * cos(2f * lon - lat)
                val light = (-0.40f * nx - 0.50f * ny + 0.76f * nz).coerceIn(0f, 1f)
                val band = if (mode == OrbMode.SPEAK) 0.14f * sin(9f * ny - phase * 6f) else 0f
                var b = light * (0.30f + 0.70f * tex) + band * light + boost * 0.25f * light
                b = b.coerceIn(0f, 1f)
                if (b < 0.07f) continue
                val s = cell * (0.25f + 0.75f * b)
                drawRect(
                    color = accent.copy(alpha = 0.35f + 0.65f * b),
                    topLeft = Offset(cx + px - s / 2f, cy + py - s / 2f),
                    size = Size(s, s)
                )
            }
        }
        if (mode == OrbMode.THINK || mode == OrbMode.ACT) {
            val steps = 28
            val stepAngle = if (mode == OrbMode.ACT) 0.05f else 0.032f
            for (i in 0 until steps) {
                val a = rot * 3f + i * stepAngle
                val rx = cx + cos(a) * base * 0.97f
                val ry = cy + sin(a) * base * 0.97f
                drawRect(
                    color = accent.copy(alpha = 1f - i / steps.toFloat()),
                    topLeft = Offset(rx - cell / 2f, ry - cell / 2f),
                    size = Size(cell, cell)
                )
            }
        }
    }
}

private fun flowColor(accent: Color, accent2: Color, bad: Color, mode: OrbMode, flow: String, phase: Float, shift: Float): Color {
    if (mode == OrbMode.ERROR) return bad
    return when (flow) {
        "rainbow" -> Color.hsv(((phase * 40f + shift * 28f) % 360f + 360f) % 360f, 0.72f, 1f)
        "gradient" -> androidx.compose.ui.graphics.lerp(accent, accent2, (0.5f + 0.5f * sin(phase + shift)).coerceIn(0f, 1f))
        "load" -> when (mode) {
            OrbMode.LISTEN -> accent2
            OrbMode.THINK -> androidx.compose.ui.graphics.lerp(accent, accent2, 0.55f)
            OrbMode.SPEAK -> accent
            OrbMode.ACT -> androidx.compose.ui.graphics.lerp(accent2, bad, 0.35f)
            else -> accent
        }
        else -> accent
    }
}

@Composable
fun HexOrb(
    mode: OrbMode,
    level: Float,
    animate: Boolean,
    rich: Boolean,
    flow: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val j = J()
    val phase = if (animate) {
        val t = rememberInfiniteTransition(label = "hex")
        val p by t.animateFloat(
            initialValue = 0f,
            targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(tween(if (rich) 7000 else 12000, easing = LinearEasing)),
            label = "phase"
        )
        p
    } else 0.4f
    Canvas(
        modifier
            .size(240.dp)
            .semantics { contentDescription = "Поле шестиугольников. Нажмите, чтобы слушать." }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val base = min(size.width, size.height) / 2f
        val boost = if (mode == OrbMode.LISTEN) level.coerceIn(0f, 1f) else 0f
        val speed = when (mode) {
            OrbMode.THINK -> 2.1f
            OrbMode.ACT -> 2.6f
            OrbMode.SPEAK -> 1.5f
            OrbMode.LISTEN -> 1.25f
            else -> 1f
        }
        val rings = if (rich) 5 else 4
        val R = base * (if (rich) 0.145f else 0.17f)
        val path = Path()
        for (q in -rings..rings) {
            for (r in -rings..rings) {
                val s = -q - r
                if (maxOf(abs(q), abs(r), abs(s)) > rings) continue
                val x = cx + R * 1.732f * (q + r / 2f)
                val y = cy + R * 1.5f * r
                val dist = hypot(x - cx, y - cy) / (base * 0.92f)
                if (dist > 1f) continue
                val wave = 0.5f + 0.5f * sin(dist * 7.5f - phase * speed + q * 0.35f)
                val speak = if (mode == OrbMode.SPEAK) 0.18f * sin(phase * 3f + dist * 6f) else 0f
                val a = (0.12f + 0.78f * wave + speak + boost * (1f - dist)).coerceIn(0.04f, 1f)
                val col = flowColor(j.accent, j.accent2, j.bad, mode, flow, phase, q * 0.15f + r * 0.08f)
                val hr = R * (0.34f + 0.62f * a)
                path.reset()
                for (i in 0..5) {
                    val ang = (0.5235988f + 1.0471976f * i)
                    val hx = x + hr * cos(ang)
                    val hy = y + hr * sin(ang)
                    if (i == 0) path.moveTo(hx, hy) else path.lineTo(hx, hy)
                }
                path.close()
                drawPath(path, col.al(a))
            }
        }
    }
}

@Composable
fun WaveOrb(
    mode: OrbMode,
    level: Float,
    animate: Boolean,
    rich: Boolean,
    flow: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val j = J()
    val phase = if (animate) {
        val t = rememberInfiniteTransition(label = "wave")
        val p by t.animateFloat(
            initialValue = 0f,
            targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(tween(if (rich) 9000 else 15000, easing = LinearEasing)),
            label = "phase"
        )
        p
    } else 1f
    Canvas(
        modifier
            .size(240.dp)
            .semantics { contentDescription = "Цветовая волна. Нажмите, чтобы слушать." }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val base = min(size.width, size.height) / 2f
        val boost = if (mode == OrbMode.LISTEN) level.coerceIn(0f, 1f) else 0f
        val speed = when (mode) {
            OrbMode.THINK -> 1.8f
            OrbMode.ACT -> 2.2f
            OrbMode.SPEAK -> 1.4f
            else -> 1f
        }
        val p = phase * speed
        val blobs = if (rich) 4 else 3
        for (i in 0 until blobs) {
            val ang = p + i * 1.7f
            val rad = base * (0.18f + 0.12f * i + boost * 0.08f)
            val ox = cx + cos(ang) * base * 0.28f
            val oy = cy + sin(ang * 0.85f) * base * 0.22f
            val col = flowColor(j.accent, j.accent2, j.bad, mode, flow, p, i.toFloat())
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(col.copy(alpha = 0.85f), col.copy(alpha = 0.05f), Color.Transparent),
                    center = Offset(ox, oy),
                    radius = rad * 2.4f
                ),
                radius = rad * 2.4f,
                center = Offset(ox, oy)
            )
        }
        val count = if (rich) 10 else 7
        val path = Path()
        val hr = base * 0.07f
        for (i in 0 until count) {
            val ang = p * 0.6f + i * 6.2831855f / count
            val ring = base * (0.62f + 0.06f * sin(p + i))
            val x = cx + cos(ang) * ring
            val y = cy + sin(ang) * ring
            val col = flowColor(j.accent2, j.accent, j.bad, mode, flow, p, i.toFloat())
            path.reset()
            for (k in 0..5) {
                val a = ang + 1.0471976f * k
                val hx = x + hr * cos(a)
                val hy = y + hr * sin(a)
                if (k == 0) path.moveTo(hx, hy) else path.lineTo(hx, hy)
            }
            path.close()
            drawPath(path, col.copy(alpha = 0.8f))
        }
    }
}

private const val RING_PARTICLES = 156
private const val TWO_PI = 6.2831855f

/** Кольцо светящихся частиц живого диалога. Все массивы и цвета готовятся заранее. */
@Composable
fun LiveRingOrb(
    mode: OrbMode,
    level: Float,
    animate: Boolean,
    rich: Boolean,
    moodId: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val j = J()
    val count = if (rich) RING_PARTICLES else 120
    val angles = remember(count) { FloatArray(count) { it * TWO_PI / count } }
    val phases = remember(count) { FloatArray(count) { (it * 2.3999632f) % TWO_PI } }
    val radii = remember(count) { FloatArray(count) { ((it * 37) % 17) / 16f - 0.5f } }
    val hot = moodId == "debate" || moodId == "roast"
    val palette = remember(count, hot, j.accent, j.accent2) {
        val a = if (hot) Color(0xFFFF2D55) else j.accent
        val b = if (hot) Color(0xFFFF9F1C) else j.accent2
        // туда и обратно, чтобы на стыке кольца не было шва
        List(count) { lerp(a, b, 1f - abs(1f - 2f * it / count)) }
    }

    val time = remember { mutableFloatStateOf(0.6f) }
    val spin = remember { mutableFloatStateOf(0f) }
    val smooth = remember { mutableFloatStateOf(0f) }
    val modeNow by rememberUpdatedState(mode)
    val levelNow by rememberUpdatedState(level)
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                // не чаще Fx.fps; запас 2 мс на дрожание vsync
                if (last != 0L && now - last < 1_000_000_000L / Fx.fps.coerceAtLeast(1) - 2_000_000L) return@withFrameNanos
                val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = now
                val speed = when (modeNow) {
                    OrbMode.THINK, OrbMode.ACT -> 2.4f
                    OrbMode.SPEAK -> 0.45f
                    OrbMode.LISTEN -> 0.3f
                    else -> 0.14f
                }
                time.floatValue = (time.floatValue + dt) % (TWO_PI * 50f)
                spin.floatValue = (spin.floatValue + dt * speed) % TWO_PI
                smooth.floatValue += (levelNow.coerceIn(0f, 1f) - smooth.floatValue) * (dt * 12f).coerceAtMost(1f)
            }
        }
    }

    val desc = when (mode) {
        OrbMode.IDLE -> "Кольцо, покой. Нажмите, чтобы продолжить."
        OrbMode.LISTEN -> "Слушаю"
        OrbMode.THINK -> "Думаю"
        OrbMode.SPEAK -> "Говорю. Нажмите, чтобы перебить."
        OrbMode.ACT -> "Выполняю"
        OrbMode.ERROR -> "Ошибка"
    }
    Canvas(
        modifier
            .size(196.dp)
            .semantics { contentDescription = desc }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        val t = time.floatValue
        val turn = spin.floatValue
        val v = if (animate) smooth.floatValue else level.coerceIn(0f, 1f)
        val cx = size.width / 2f
        val cy = size.height / 2f
        val base = min(size.width, size.height) / 2f
        val ring = base * 0.66f
        val dot = base * 0.017f
        val error = mode == OrbMode.ERROR
        val flash = if (error) 0.65f + 0.35f * sin(t * 7f) else 1f

        drawCircle(
            color = if (error) j.bad else palette[count / 4],
            radius = ring * (0.78f + v * 0.12f),
            center = Offset(cx, cy),
            alpha = if (error) 0.18f * flash else 0.05f + v * 0.09f
        )
        if (mode == OrbMode.SPEAK) {
            // волны расходятся от кольца вместе с голосом
            for (k in 0 until 3) {
                val p = (t * 0.6f + k / 3f) % 1f
                drawCircle(
                    color = palette[count / 3],
                    radius = ring + base * 0.3f * p,
                    center = Offset(cx, cy),
                    alpha = (1f - p) * (0.08f + v * 0.3f),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }
        val scan = (turn * 1.7f) % TWO_PI
        for (i in 0 until count) {
            val a = angles[i] + turn
            var shift = radii[i] * base * 0.09f + sin(t * 1.6f + phases[i]) * base * 0.018f
            var size01 = 1f + radii[i] * 0.6f
            var alpha = 0.72f
            when (mode) {
                OrbMode.LISTEN -> {
                    shift += sin(t * 2.1f) * base * 0.02f
                    shift += v * base * 0.2f * abs(sin(angles[i] * 5f + t * 4f + phases[i] * 0.3f))
                    alpha = 0.7f + v * 0.3f
                }
                OrbMode.THINK, OrbMode.ACT -> {
                    shift += sin(angles[i] * 3f - t * 5f) * base * 0.06f
                    var d = abs(angles[i] - scan)
                    if (d > TWO_PI / 2f) d = TWO_PI - d
                    val beam = (1f - d / 0.9f).coerceAtLeast(0f)
                    size01 += beam * 1.3f
                    alpha = 0.4f + beam * 0.6f
                }
                OrbMode.SPEAK -> {
                    shift += v * base * (0.11f + 0.09f * sin(angles[i] * 4f - t * 8f))
                    size01 += v * 0.8f
                    alpha = 0.75f + v * 0.25f
                }
                OrbMode.ERROR -> alpha = flash
                OrbMode.IDLE -> alpha = 0.55f
            }
            val r = ring + shift
            val center = Offset(cx + cos(a) * r, cy + sin(a) * r)
            val color = if (error) j.bad else palette[i]
            val radius = dot * size01
            drawCircle(color = color, radius = radius * 3.2f, center = center, alpha = alpha * 0.12f)
            drawCircle(color = color, radius = radius, center = center, alpha = alpha.coerceIn(0f, 1f))
        }
    }
}
