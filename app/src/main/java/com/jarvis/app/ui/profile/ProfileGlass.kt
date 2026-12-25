package com.jarvis.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape

/** Приглушённый текст на тёмных карточках профиля. */
internal val ProfileMuted = Color(0xFF9A93A3)

/** Тонкая светлая линия-разделитель внутри карточек. */
internal val ProfileHairline = Color.White.copy(alpha = 0.08f)

/**
 * Glassmorphism-панель в тёмно-неоновом стиле: полупрозрачная тёмная подложка, светлый «стеклянный»
 * градиент сверху вниз и неоновая градиентная рамка в акцентном цвете профиля.
 */
internal fun Modifier.glassPanel(accent: Color, shape: Shape): Modifier = this
    .clip(shape)
    .background(Color(0xFF111519).copy(alpha = 0.84f))
    .border(
        1.dp,
        Brush.verticalGradient(listOf(accent.copy(alpha = 0.40f), Color.White.copy(alpha = 0.03f))),
        shape
    )
