package com.jarvis.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jarvis.app.model.OrbMode
import com.jarvis.app.ui.theme.J
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private fun fieldColor(accent: Color, accent2: Color, bad: Color, mode: OrbMode, flow: String, t: Float, shift: Float): Color {
    if (mode == OrbMode.ERROR) return bad
    return when (flow) {
        "rainbow" -> Color.hsv(((t * 36f + shift * 70f) % 360f + 360f) % 360f, 0.70f, 1f)
        "gradient" -> lerp(accent, accent2, (0.5f + 0.5f * sin(t * 0.9f + shift * 2.2f)).coerceIn(0f, 1f))
        "load" -> when (mode) {
            OrbMode.LISTEN -> accent2
            OrbMode.THINK -> lerp(accent, accent2, 0.55f)
            OrbMode.ACT -> lerp(accent2, bad, 0.4f)
            else -> accent
        }
        else -> accent
    }
}

@Composable
fun FieldOrb(
    mode: OrbMode,
    level: Float,
    animate: Boolean,
    rich: Boolean,
    flow: String,
    shape: String,
    density: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val j = J()
    var tState by remember { mutableFloatStateOf(0.5f) }
    val fps = Fx.fps
    LaunchedEffect(animate, fps) {
        if (!animate) return@LaunchedEffect
        val minDt = 1_000_000_000L / fps
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L) last = now
                val dt = now - last
                if (dt >= minDt) {
                    tState += dt / 1_000_000_000f
                    last = now
                }
            }
        }
    }
    val desc = if (shape == "hex") "Соты. Нажмите, чтобы слушать." else "Поле точек. Нажмите, чтобы слушать."
    Canvas(
        modifier
            .size(264.dp)
            .semantics { contentDescription = desc }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) {
        val t = tState
        val cx = size.width / 2f
        val cy = size.height / 2f
        val base = min(size.width, size.height) / 2f
        val boost = if (mode == OrbMode.LISTEN) level.coerceIn(0f, 1f) else 0f
        val speed = when (mode) {
            OrbMode.THINK -> 2.0f
            OrbMode.ACT -> 2.6f
            OrbMode.SPEAK -> 1.5f
            OrbMode.LISTEN -> 1.3f
            else -> 1f
        }
        val k = when (density) {
            "fine" -> 0.050f
            "big" -> 0.095f
            else -> 0.066f
        }
        val sp = base * k * (if (rich) 1f else 1.35f)
        val tt = t * speed
        val c0x = cx + cos(tt * 0.9f) * base * 0.42f
        val c0y = cy + sin(tt * 0.7f) * base * 0.36f
        val c1x = cx + cos(tt * 0.6f + 2.1f) * base * 0.46f
        val c1y = cy + sin(tt * 1.1f + 1.3f) * base * 0.30f
        val c2x = cx + cos(tt * 1.3f + 4.0f) * base * 0.30f
        val c2y = cy + sin(tt * 0.8f + 3.2f) * base * 0.44f
        val sig = base * (0.40f + 0.22f * boost)
        val inv = 1f / (sig * sig)
        val maxR = base * 0.97f
        val rn = (maxR / (sp * 1.5f)).toInt() + 1
        val qn = (maxR / sp).toInt() + 2
        val path = Path()

        drawCircle(
            brush = Brush.radialGradient(
                listOf(j.accent.copy(alpha = 0.20f), Color.Transparent),
                center = Offset(cx, cy),
                radius = base
            ),
            radius = base,
            center = Offset(cx, cy)
        )

        for (r in -rn..rn) {
            for (q in -qn..qn) {
                val x: Float
                val y: Float
                if (shape == "hex") {
                    x = cx + sp * 1.732f * (q + r * 0.5f)
                    y = cy + sp * 1.5f * r
                } else {
                    x = cx + sp * 1.7f * q
                    y = cy + sp * 1.7f * r
                }
                val dxc = x - cx
                val dyc = y - cy
                val dist = sqrt(dxc * dxc + dyc * dyc) / maxR
                if (dist > 1f) continue
                val d0 = (x - c0x) * (x - c0x) + (y - c0y) * (y - c0y)
                val d1 = (x - c1x) * (x - c1x) + (y - c1y) * (y - c1y)
                val d2 = (x - c2x) * (x - c2x) + (y - c2y) * (y - c2y)
                var f = exp(-d0 * inv) + exp(-d1 * inv) + 0.8f * exp(-d2 * inv)
                if (mode == OrbMode.SPEAK) f += 0.22f * sin(dist * 10f - tt * 5f)
                if (mode == OrbMode.ACT) f += 0.15f * sin(tt * 4f + dist * 6f)
                f += boost * 0.5f * (1f - dist)
                val edge = 1f - dist * dist * dist * dist
                val s = (f * 0.85f).coerceIn(0f, 1f) * edge
                if (s < 0.06f) continue
                val shift = dxc / base * 0.7f + dyc / base * 0.5f
                val col = fieldColor(j.accent, j.accent2, j.bad, mode, flow, t, shift)
                val a = (0.35f + 0.65f * s).coerceIn(0f, 1f)
                if (shape == "hex") {
                    val hr = sp * (0.18f + 0.80f * s)
                    path.reset()
                    for (i in 0..5) {
                        val ang = 0.5235988f + 1.0471976f * i
                        val hx = x + hr * cos(ang)
                        val hy = y + hr * sin(ang)
                        if (i == 0) path.moveTo(hx, hy) else path.lineTo(hx, hy)
                    }
                    path.close()
                    drawPath(path, col.copy(alpha = a))
                } else {
                    drawCircle(col.copy(alpha = a), radius = sp * 0.85f * (0.20f + 0.80f * s), center = Offset(x, y))
                }
            }
        }
    }
}
