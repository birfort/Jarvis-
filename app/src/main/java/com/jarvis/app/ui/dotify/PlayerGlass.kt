package com.jarvis.app.ui.dotify

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.ui.Vibe
import com.jarvis.app.ui.theme.J
import kotlinx.coroutines.launch

/** Бегущая строка с мягким затуханием краёв; в eco остаётся обычное многоточие. */
internal fun Modifier.marqueeFade(): Modifier = if (Vibe.eco) this else this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Transparent, 0.05f to Color.Black, 0.95f to Color.Black, 1f to Color.Transparent
            ),
            blendMode = BlendMode.DstIn
        )
    }
    .basicMarquee(iterations = Int.MAX_VALUE)

/** Свайп по обложке: она едет за пальцем и бледнеет, затем выполняет назначенный жест. */
@Composable
internal fun Modifier.coverSwipe(onLeft: () -> Unit, onRight: () -> Unit): Modifier {
    val left by rememberUpdatedState(onLeft)
    val right by rememberUpdatedState(onRight)
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    return this
        .pointerInput(Unit) {
            var dx = 0f
            val threshold = 72.dp.toPx()
            fun back() { scope.launch { x.animateTo(0f, spring(dampingRatio = 0.7f)) } }
            detectHorizontalDragGestures(
                onDragStart = { dx = 0f },
                onDragEnd = {
                    if (dx <= -threshold) left() else if (dx >= threshold) right()
                    back()
                },
                onDragCancel = { back() }
            ) { change, amount ->
                change.consume()
                dx += amount
                scope.launch { x.snapTo(dx * 0.5f) }
            }
        }
        .graphicsLayer {
            translationX = x.value
            rotationZ = x.value / size.width.coerceAtLeast(1f) * 5f
            alpha = (1f - kotlin.math.abs(x.value) / size.width.coerceAtLeast(1f)).coerceIn(0.4f, 1f)
        }
}

@Composable
internal fun GlassPlayButton(playing: Boolean, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.6f), label = "playPress")
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.size(width = 80.dp, height = 58.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.92f))
            .border(1.dp, J().accent.copy(alpha = 0.5f), RoundedCornerShape(50))
            .clickable(interactionSource = press, indication = null) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = playing,
            transitionSpec = { (scaleIn(initialScale = 0.5f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.5f) + fadeOut()) },
            label = "playIcon"
        ) { on ->
            Icon(
                if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (on) "Пауза" else "Играть", tint = Color.Black, modifier = Modifier.size(36.dp)
            )
        }
    }
}

/** Цифры одинаковой ширины, чтобы время не прыгало. */
@Composable
internal fun TimeText(text: String, color: Color) =
    Text(text, color = color, fontSize = 13.sp, style = TextStyle(fontFeatureSettings = "tnum"))

internal data class PlayerTab(val label: String, val icon: ImageVector, val active: Boolean, val onClick: () -> Unit)

@Composable
internal fun PlayerTabStrip(tabs: List<PlayerTab>, accent: Color) {
    // на низких экранах подписи прячем: место нужнее обложке
    val labels = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 700
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape).padding(4.dp)
    ) {
        tabs.forEach { t ->
            val tint = if (t.active) accent else Color.White.copy(alpha = 0.7f)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                    .background(if (t.active) accent.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable(onClick = t.onClick).padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(t.icon, t.label, tint = tint, modifier = Modifier.size(20.dp))
                if (labels) Text(t.label, color = tint, fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}

/** Значение меняется по тапу сразу; событие плеера подтверждает его, а без ответа за 2 с откатывается. */
@Composable
internal fun rememberOptimistic(actual: Boolean, key: Any?): Pair<Boolean, () -> Unit> {
    var guess by remember(key) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(actual) { guess = null }
    LaunchedEffect(guess) {
        if (guess != null) {
            kotlinx.coroutines.delay(2_000)
            guess = null
        }
    }
    return (guess ?: actual) to { guess = !(guess ?: actual) }
}
