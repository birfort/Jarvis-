package com.jarvis.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.data.UserPrefs
import com.jarvis.app.ui.theme.J
import com.jarvis.app.ui.theme.surfaceId
import kotlin.math.cos
import kotlin.math.sin

fun Color.al(alpha: Float): Color = copy(alpha = alpha.coerceIn(0f, 1f))

object Fx {
    var ambient by mutableStateOf("live")
    var fps by mutableIntStateOf(60)
    var haptics by mutableStateOf(true)
    var chatScale by mutableFloatStateOf(1f)

    fun load(prefs: UserPrefs) {
        ambient = prefs.ambient()
        fps = prefs.fps()
        haptics = prefs.haptics()
        chatScale = prefs.chatScale()
    }
}

fun Modifier.glass(shape: Shape, dark: Boolean, tint: Color = Color.Transparent, strength: Float = 1f): Modifier {
    val hi = if (dark) 0.22f else 0.70f
    val lo = if (dark) 0.05f else 0.35f
    val fill = Brush.linearGradient(
        listOf(Color.White.copy(alpha = hi * strength), Color.White.copy(alpha = lo * strength))
    )
    val rim = Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.60f else 0.95f),
            Color.White.copy(alpha = if (dark) 0.08f else 0.25f),
            Color.White.copy(alpha = if (dark) 0.30f else 0.60f)
        )
    )
    return this
        .clip(shape)
        .background(fill)
        .background(tint)
        .drawBehind {
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = if (dark) 0.14f * strength else 0.45f * strength), Color.Transparent),
                    endY = size.height * 0.45f
                ),
                size = Size(size.width, size.height * 0.45f)
            )
        }
        .border(1.dp, rim, shape)
}

@Composable
fun GlassCard(content: @Composable () -> Unit) {
    val j = J()
    val surface = surfaceId()
    val shape = RoundedCornerShape(if (surface == "neon") 14.dp else 24.dp)
    val mod = when (surface) {
        "glass" -> if (j.dark) Modifier.obsidian(shape) else Modifier.glass(shape, j.dark, j.accent.copy(alpha = 0.04f))
        "neon" -> Modifier.clip(shape).background(j.bg.copy(alpha = 0.35f)).border(1.dp, j.accent.copy(alpha = 0.75f), shape)
        else -> Modifier.clip(shape).background(j.card)
    }
    Box(Modifier.fillMaxWidth().vibeCard(if (surface == "neon") 14.dp else 24.dp).then(mod)) {
        CompositionLocalProvider(LocalContentColor provides j.text) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

@Composable
fun JButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors? = null,
    content: @Composable RowScope.() -> Unit
) {
    val j = J()
    val surface = surfaceId()
    val shape = RoundedCornerShape(if (surface == "neon") 12.dp else 26.dp)
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.5f, stiffness = 650f), label = "btn")
    val haptic = LocalHapticFeedback.current
    val brush = when (surface) {
        "neon" -> Brush.linearGradient(listOf(j.accent.copy(alpha = 0.14f), j.accent.copy(alpha = 0.14f)))
        "solid" -> Brush.linearGradient(listOf(j.accent, j.accent))
        else -> Brush.verticalGradient(listOf(j.accent.copy(alpha = 0.95f), j.accent.copy(alpha = 0.60f)))
    }
    val textColor = if (surface == "neon") j.accent else j.onAccent
    val rim = when (surface) {
        "neon" -> Brush.linearGradient(listOf(j.accent, j.accent))
        "glass" -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.40f)))
        else -> Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
    }
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .clip(shape)
            .background(brush)
            .border(1.dp, rim, shape)
            .clickable(interactionSource = src, indication = null, enabled = enabled) {
                if (Fx.haptics) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 22.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides textColor) {
            ProvideTextStyle(TextStyle(color = textColor, fontWeight = FontWeight.Medium, fontSize = 14.sp)) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    content = content
                )
            }
        }
    }
}

@Composable
fun JOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors? = null,
    content: @Composable RowScope.() -> Unit
) {
    val j = J()
    val surface = surfaceId()
    val shape = RoundedCornerShape(if (surface == "neon") 12.dp else 24.dp)
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.5f, stiffness = 650f), label = "obtn")
    val haptic = LocalHapticFeedback.current
    val textColor = if (surface == "neon") j.accent else j.text
    val base = when (surface) {
        "glass" -> Modifier.glass(shape, j.dark, Color.Transparent, 0.8f)
        "neon" -> Modifier.clip(shape).border(1.dp, j.accent.copy(alpha = 0.8f), shape)
        else -> Modifier.clip(shape).border(1.dp, j.muted.copy(alpha = 0.5f), shape)
    }
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .then(base)
            .clickable(interactionSource = src, indication = null, enabled = enabled) {
                if (Fx.haptics) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides textColor) {
            ProvideTextStyle(TextStyle(color = textColor, fontWeight = FontWeight.Medium, fontSize = 14.sp)) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    content = content
                )
            }
        }
    }
}

class NavEntry(val id: Int, val label: String, val icon: ImageVector)

/**
 * Компактная нижняя панель для 5–7 вкладок на узких экранах (360dp):
 * иконка у всех, подпись только у активной вкладки; активная получает больше ширины.
 * Высота у всех пунктов одинаковая (≥48dp), поэтому панель не «прыгает» при переключении.
 */
@Composable
fun GlassNav(entries: List<NavEntry>, selected: Int, onSelect: (Int) -> Unit) {
    val j = J()
    val shape = RoundedCornerShape(30.dp)
    val haptic = LocalHapticFeedback.current
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().glass(shape, j.dark, j.bg2.copy(alpha = 0.55f), 1.15f).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            entries.forEach { e ->
                val on = e.id == selected
                val a0 by animateFloatAsState(if (on) 1f else 0f, tween(200), label = "navsel")
                val a = a0.coerceIn(0f, 1f)
                val tint = lerp(j.muted, j.accent, a)
                Column(
                    Modifier
                        .weight(1f + 0.9f * a)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(j.accent.al(0.20f * a))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            if (Fx.haptics) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(e.id)
                        }
                        .padding(horizontal = 2.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(e.icon, contentDescription = e.label, tint = tint, modifier = Modifier.size(22.dp))
                    if (a > 0.05f) {
                        Text(
                            e.label,
                            fontSize = 10.sp,
                            color = tint,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                            modifier = Modifier.graphicsLayer { alpha = a }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AmbientBackground() {
    val j = J()
    val live = Fx.ambient == "live"
    val off = Fx.ambient == "off"
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(live) {
        if (!live) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L) last = now
                val dt = now - last
                if (dt >= 42_000_000L) {
                    t += dt / 1_000_000_000f
                    last = now
                }
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(j.bg, j.bg2)))
        if (off) return@Canvas
        val tt = if (live) t else 1.3f
        val w = size.width
        val h = size.height
        val a = if (j.dark) 0.30f else 0.22f
        val r = maxOf(w, h) * 0.55f
        val c0 = Offset(w * (0.25f + 0.18f * cos(tt * 0.11f)), h * (0.22f + 0.12f * sin(tt * 0.13f)))
        val c1 = Offset(w * (0.78f + 0.14f * cos(tt * 0.09f + 1.7f)), h * (0.48f + 0.16f * sin(tt * 0.12f + 0.6f)))
        val c2 = Offset(w * (0.40f + 0.20f * cos(tt * 0.08f + 3.1f)), h * (0.82f + 0.10f * sin(tt * 0.10f + 2.2f)))
        val mid = lerp(j.accent, j.accent2, 0.5f)
        drawCircle(Brush.radialGradient(listOf(j.accent.copy(alpha = a), Color.Transparent), center = c0, radius = r), radius = r, center = c0)
        drawCircle(Brush.radialGradient(listOf(j.accent2.copy(alpha = a), Color.Transparent), center = c1, radius = r), radius = r, center = c1)
        drawCircle(Brush.radialGradient(listOf(mid.copy(alpha = a * 0.9f), Color.Transparent), center = c2, radius = r), radius = r, center = c2)
    }
}
