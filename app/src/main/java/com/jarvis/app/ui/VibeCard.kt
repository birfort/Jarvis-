package com.jarvis.app.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp

/** Контур карточки: пульс под бит (пепел / фазы), RGB-сдвиг и дрожь (VHS). Только фаза draw. */
fun Modifier.vibeCard(corner: Dp): Modifier = drawWithContent {
    translate(left = Vibe.jitter * density) { this@drawWithContent.drawContent() }
    if (Vibe.eco) return@drawWithContent
    val r = CornerRadius(corner.toPx())
    val line = Stroke(1.5f * density)
    if (Vibe.preset == "vhs_1998") {
        val s = 1.5f * density
        translate(left = -s) { drawRoundRect(Color(0xFFFF2D55), cornerRadius = r, alpha = 0.35f, style = line) }
        translate(left = s) { drawRoundRect(Color(0xFF00E5FF), cornerRadius = r, alpha = 0.35f, style = line) }
    }
    val beat = Vibe.pulse
    if (beat > 0f) drawRoundRect(Color(0xFFC81E3A), cornerRadius = r, alpha = beat * 0.7f, style = line)
}
