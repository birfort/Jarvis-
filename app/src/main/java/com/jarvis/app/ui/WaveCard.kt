package com.jarvis.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jarvis.app.player.AudioEnergyBus
import com.jarvis.app.player.JarvisAudioPlayer
import com.jarvis.app.player.WaveEngine
import com.jarvis.app.player.WaveMood
import com.jarvis.app.ui.dotify.rememberOptimistic
import com.jarvis.app.ui.theme.J
import kotlin.math.PI
import kotlin.math.sin

private fun waveColors(mood: WaveMood): Pair<Color, Color> = when (mood) {
    WaveMood.ALL -> Color(0xFF8B5CF6) to Color(0xFF22D3EE)
    WaveMood.CHILL -> Color(0xFF34D399) to Color(0xFF60A5FA)
    WaveMood.DRIVE -> Color(0xFFF97316) to Color(0xFFF43F5E)
    WaveMood.DARK -> Color(0xFF4C1D95) to Color(0xFFBE123C)
    WaveMood.FAMILIAR -> Color(0xFFEC4899) to Color(0xFFFBBF24)
    WaveMood.NEW -> Color(0xFF06B6D4) to Color(0xFFA3E635)
}

private fun skippedText(n: Int): String {
    val one = n % 10 == 1 && n % 100 != 11
    val few = n % 10 in 2..4 && n % 100 !in 12..14
    return when {
        one -> "Пропущен $n недоступный трек"
        few -> "Пропущено $n недоступных трека"
        else -> "Пропущено $n недоступных треков"
    }
}

/** Карточка запуска «Моей волны». */
@Composable
fun WaveCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    remember(context) {
        Vibe.init(context)
        WaveEngine.init(context)
    }
    val active by JarvisAudioPlayer.isWaveActive.collectAsState()
    val loading by JarvisAudioPlayer.waveLoading.collectAsState()
    val skipped by JarvisAudioPlayer.waveSkipped.collectAsState()
    val isPlaying by JarvisAudioPlayer.isPlaying.collectAsState()
    var mood by remember { mutableStateOf(WaveEngine.mood) }
    val (playing, flip) = rememberOptimistic(active && isPlaying, Unit)
    val haptic = LocalHapticFeedback.current

    val colors = waveColors(mood)
    val first by animateColorAsState(colors.first, tween(700), label = "waveA")
    val second by animateColorAsState(colors.second, tween(700), label = "waveB")
    val theme = J()
    val surface = lerp(theme.card, Color.Black, if (theme.dark) 0.35f else 0.85f)
    val shape = RoundedCornerShape(24.dp)

    Column(
        modifier.fillMaxWidth().vibeCard(24.dp).clip(shape).background(surface.copy(alpha = 0.9f))
            .border(1.dp, Color.White.copy(alpha = 0.1f), shape).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(130.dp), contentAlignment = Alignment.Center) {
            WaveCanvas(first, second, Modifier.fillMaxSize())
            val button = RoundedCornerShape(50)
            Row(
                Modifier.clip(button).background(Color.Black.copy(alpha = 0.45f))
                    .border(1.dp, Color.White.copy(alpha = 0.3f), button)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        when {
                            loading -> JarvisAudioPlayer.stopWave()
                            active -> {
                                flip()
                                JarvisAudioPlayer.togglePlayPause()
                            }
                            else -> {
                                flip()
                                JarvisAudioPlayer.startWave(mood, ctx = context.applicationContext)
                            }
                        }
                    }
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                else Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (playing) "Пауза" else "Запустить", tint = Color.White, modifier = Modifier.size(26.dp)
                )
                Text("Моя волна", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(WaveMood.values().toList(), key = { it.name }) { m ->
                val selected = m == mood
                val chip by animateColorAsState(
                    if (selected) waveColors(m).first else Color.White.copy(alpha = 0.08f), tween(400), label = "chip"
                )
                Text(
                    m.label, color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(chip)
                        .clickable {
                            if (selected) return@clickable
                            mood = m
                            WaveEngine.setMood(m)
                            if (active) JarvisAudioPlayer.startWave(m, ctx = context.applicationContext)
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
        Text(
            when {
                loading -> "Подбираю под твои лайки…"
                active && skipped > 0 -> skippedText(skipped)
                active -> "Без повторов"
                else -> "Подберу под твои лайки и историю"
            },
            color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, textAlign = TextAlign.Center
        )
        if (active) Text(
            "Выключить волну", color = second, fontSize = 12.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { JarvisAudioPlayer.stopWave() }
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun WaveCanvas(first: Color, second: Color, modifier: Modifier) {
    val owner = LocalLifecycleOwner.current
    val eco = Vibe.eco
    var time by remember { mutableFloatStateOf(0f) }
    var energy by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(owner, eco) {
        energy = 0f
        if (eco) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = 0L
            while (true) withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = now
                val target = if (JarvisAudioPlayer.isPlayingNow())
                    (AudioEnergyBus.beatPulse * 0.6f + AudioEnergyBus.bass * 0.4f).coerceIn(0f, 1f) else 0f
                energy += (target - energy) * (dt * 10f).coerceAtMost(1f)
                time += dt * (0.6f + energy)
            }
        }
    }
    Canvas(modifier) {
        drawRect(Brush.horizontalGradient(listOf(first.copy(alpha = 0.22f), second.copy(alpha = 0.22f))))
        if (eco) return@Canvas
        val w = size.width
        val h = size.height
        for (layer in 0 until 3) {
            val amp = h * (0.09f + 0.04f * layer) * (1f + energy * 1.2f)
            val base = h * (0.52f + 0.1f * layer)
            val path = Path()
            path.moveTo(0f, h)
            val steps = 40
            for (i in 0..steps) {
                val x = w * i / steps
                val a = 2f * PI.toFloat() * (i.toFloat() / steps) * (1f + layer * 0.35f)
                path.lineTo(x, base + amp * sin(a + time * (1.4f + layer * 0.5f) + layer * 2f))
            }
            path.lineTo(w, h)
            path.close()
            drawPath(path, Brush.horizontalGradient(listOf(first, second)), alpha = 0.4f - 0.08f * layer)
        }
    }
}
