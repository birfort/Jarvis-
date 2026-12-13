package com.jarvis.app.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Параметры начертания ника для выбранного шрифта. Шрифты системные, без внешних зависимостей. */
private data class NickFace(
    val family: FontFamily,
    val weight: FontWeight,
    val style: FontStyle,
    val spacing: TextUnit,
    /** Рукописный шрифт визуально мельче — слегка увеличиваем. */
    val scale: Float
)

private fun NickFont.face(): NickFace = when (this) {
    NickFont.DEFAULT -> NickFace(FontFamily.SansSerif, FontWeight.Bold, FontStyle.Normal, 0.sp, 1f)
    NickFont.HANDWRITTEN -> NickFace(FontFamily.Cursive, FontWeight.Medium, FontStyle.Normal, 0.sp, 1.18f)
    NickFont.GRAFFITI -> NickFace(FontFamily.SansSerif, FontWeight.Black, FontStyle.Italic, 1.sp, 1f)
    NickFont.PIXEL -> NickFace(FontFamily.Monospace, FontWeight.Bold, FontStyle.Normal, 0.5.sp, 0.94f)
}

/**
 * Ник с выбранными шрифтом и эффектом. Один и тот же код рисует ник в Live Preview, на карточках выбора
 * и в основном профиле, поэтому внешний вид везде совпадает.
 */
@Composable
fun NickText(
    text: String,
    font: NickFont,
    effect: NickEffect,
    accent: Color,
    size: TextUnit,
    modifier: Modifier = Modifier,
    maxLines: Int = 1
) {
    val face = font.face()
    val fs = (size.value * face.scale).sp
    fun style(base: TextStyle) = base.copy(
        fontSize = fs,
        fontFamily = face.family,
        fontWeight = face.weight,
        fontStyle = face.style,
        letterSpacing = face.spacing
    )

    when (effect) {
        NickEffect.NONE -> Text1(text, style(TextStyle(color = Color.White)), maxLines, modifier)

        NickEffect.FLOW -> {
            val t = rememberInfiniteTransition(label = "nickFlow")
            val phase by t.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart),
                label = "nickFlowPhase"
            )
            val period = 420f
            val x = phase * period
            val light = lerp(accent, Color.White, 0.65f)
            val brush = Brush.linearGradient(
                colors = listOf(accent, light, accent),
                start = Offset(x, 0f),
                end = Offset(x + period / 2f, 0f),
                tileMode = TileMode.Mirror
            )
            Text1(text, style(TextStyle(brush = brush)), maxLines, modifier)
        }

        NickEffect.NEON -> {
            val core = lerp(accent, Color.White, 0.72f)
            Text1(
                text,
                style(TextStyle(color = core, shadow = Shadow(color = accent, offset = Offset.Zero, blurRadius = 34f))),
                maxLines,
                modifier
            )
        }

        NickEffect.GLITCH -> {
            val t = rememberInfiniteTransition(label = "nickGlitch")
            val jitter by t.animateFloat(
                initialValue = 1f,
                targetValue = 2.6f,
                animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
                label = "nickGlitchJitter"
            )
            val cyan = Color(0xFF00F0FF)
            val magenta = Color(0xFFFF2E93)
            val yellow = Color(0xFFFFE600)
            val brush = Brush.horizontalGradient(listOf(magenta, yellow, cyan, magenta))
            Box(modifier) {
                Text1(text, style(TextStyle(color = cyan.copy(alpha = 0.85f))), maxLines, Modifier.offset(x = (-jitter).dp))
                Text1(text, style(TextStyle(color = magenta.copy(alpha = 0.85f))), maxLines, Modifier.offset(x = jitter.dp))
                Text1(text, style(TextStyle(brush = brush)), maxLines, Modifier)
            }
        }
    }
}

@Composable
private fun Text1(text: String, style: TextStyle, maxLines: Int, modifier: Modifier) {
    androidx.compose.material3.Text(
        text = text,
        style = style,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}
