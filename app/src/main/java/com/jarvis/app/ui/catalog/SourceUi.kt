package com.jarvis.app.ui.catalog

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.music.MusicConfig
import com.jarvis.app.music.MusicSource
import com.jarvis.app.ui.al
import com.jarvis.app.ui.glass
import com.jarvis.app.ui.theme.J
import kotlin.math.cos
import kotlin.math.sin

fun MusicSource.shortLabel(): String = when (this) {
    MusicSource.YOUTUBE -> "YouTube"
    MusicSource.SOUNDCLOUD -> "SoundCloud"
    MusicSource.SPOTIFY -> "Spotify"
    MusicSource.DEEZER -> "Deezer"
    MusicSource.YANDEX -> "Yandex"
    MusicSource.VK -> "VK"
}

/** Иконка источника, нарисованная кодом: никаких ассетов и лишних зависимостей. */
@Composable
fun SourceIcon(source: MusicSource, size: Dp, modifier: Modifier = Modifier) {
    if (source == MusicSource.VK) {
        Box(
            modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(Color(0xFF0077FF)),
            contentAlignment = Alignment.Center
        ) {
            Text("VK", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.44f).sp, maxLines = 1)
        }
        return
    }
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        when (source) {
            MusicSource.YOUTUBE -> {
                drawRoundRect(Color(0xFFFF0000), Offset(0f, 4.5f * u), Size(24f * u, 15f * u), CornerRadius(4.5f * u))
                val p = Path().apply {
                    moveTo(9.6f * u, 8.8f * u); lineTo(9.6f * u, 15.2f * u); lineTo(15.4f * u, 12f * u); close()
                }
                drawPath(p, Color.White)
            }
            MusicSource.SOUNDCLOUD -> {
                val c = Color(0xFFFF7700)
                drawCircle(c, 5f * u, Offset(15.2f * u, 12.2f * u))
                drawCircle(c, 3.4f * u, Offset(10.6f * u, 14.4f * u))
                drawRoundRect(c, Offset(7.4f * u, 13.2f * u), Size(14.4f * u, 5.2f * u), CornerRadius(2.6f * u))
                for (i in 0..2) drawLine(c, Offset((2.6f + i * 1.6f) * u, (12f - i * 0.4f) * u), Offset((2.6f + i * 1.6f) * u, 18.2f * u), 1.1f * u, StrokeCap.Round)
            }
            MusicSource.SPOTIFY -> {
                drawCircle(Color(0xFF1ED760), 12f * u, Offset(12f * u, 12f * u))
                val k = Color(0xFF0B0E10)
                fun arc(y0: Float, bend: Float, x0: Float, x1: Float, w: Float) {
                    val p = Path().apply { moveTo(x0 * u, y0 * u); quadraticTo(12f * u, (y0 - bend) * u, x1 * u, (y0 + 1.2f) * u) }
                    drawPath(p, k, style = Stroke(w * u, cap = StrokeCap.Round))
                }
                arc(9.2f, 3.2f, 6.2f, 17.8f, 2.2f)
                arc(12.6f, 2.4f, 7f, 16.9f, 1.8f)
                arc(15.7f, 1.6f, 7.9f, 15.9f, 1.5f)
            }
            MusicSource.DEEZER -> {
                drawCircle(Color(0xFFA238FF), 12f * u, Offset(12f * u, 12f * u))
                for (i in 0..2) drawLine(Color.White, Offset(6.6f * u, (8.4f + i * 3.6f) * u), Offset(17.4f * u, (8.4f + i * 3.6f) * u), 1.9f * u, StrokeCap.Round)
            }
            MusicSource.YANDEX -> star(Color(0xFFFFD21E), 12f * u, 5.2f * u, 10)
            MusicSource.VK -> Unit
        }
    }
}

private fun DrawScope.star(color: Color, outer: Float, inner: Float, points: Int) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val p = Path()
    for (i in 0 until points * 2) {
        val r = if (i % 2 == 0) outer else inner
        val a = Math.PI * i / points - Math.PI / 2
        val x = cx + (r * cos(a)).toFloat()
        val y = cy + (r * sin(a)).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    drawPath(p, color)
}

/** Капсула справа от строки поиска: 1 иконка или 2 иконки рядом в одной стеклянной пилюле. */
@Composable
fun SourceCapsule(sources: List<MusicSource>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val j = J()
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .animateContentSize()
            .height(52.dp)
            .glass(shape, dark = true, tint = j.accent.al(0.06f), strength = 0.45f)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp)
            .semantics { contentDescription = "Источники: " + sources.joinToString { it.shortLabel() } },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        sources.forEach { s -> key(s) { SourceIcon(s, 26.dp) } }
    }
}

/** Логика выбора: 1..2 источника. Третий выбранный вытесняет самый старый, единственный нельзя снять. */
internal fun toggleSource(cur: List<MusicSource>, s: MusicSource): List<MusicSource> = when {
    s in cur -> if (cur.size > 1) cur - s else cur
    cur.size < MusicConfig.MAX_ACTIVE -> cur + s
    else -> listOf(cur.last(), s)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcePickerSheet(
    selected: List<MusicSource>,
    onChange: (List<MusicSource>) -> Unit,
    onDismiss: () -> Unit
) {
    val j = J()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = Color(0xFF0B0E10).copy(alpha = 0.97f),
        scrimColor = Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CText("Источники", size = 20.sp, weight = FontWeight.Bold)
            CText("Выбери один или два: выдача объединится", size = 12.sp, color = j.muted)
            Spacer(Modifier.height(6.dp))
            MusicSource.values().forEach { s ->
                val on = s in selected
                val shape = RoundedCornerShape(18.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (on) j.accent.al(0.12f) else Color.White.copy(alpha = 0.04f))
                        .border(1.dp, if (on) j.accent.al(0.55f) else Color.White.copy(alpha = 0.08f), shape)
                        .clickable { onChange(toggleSource(selected, s)) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SourceIcon(s, 30.dp)
                    Spacer(Modifier.size(16.dp))
                    CText(s.shortLabel(), size = 17.sp, modifier = Modifier.weight(1f))
                    if (on) Icon(Icons.Rounded.Check, contentDescription = "Выбрано", tint = j.accent, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}
