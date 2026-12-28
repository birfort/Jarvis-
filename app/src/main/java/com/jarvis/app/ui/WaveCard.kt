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
import androidx.compose.ui.graphics.Color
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
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.abs
import com.jarvis.app.ui.dotify.SystemMediaBridge
import com.jarvis.app.player.waveLimit
import com.jarvis.app.player.requiredTier
import com.jarvis.app.player.allowedFor
import com.jarvis.app.cloud.Tier
import com.jarvis.app.island.Feature
import com.jarvis.app.island.Entitlements
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite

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

/** Карточка «Моей волны»: dot-matrix поле, управление, быстрый запуск и настроения по тарифу. */
@Composable
fun WaveCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext
    remember(context) {
        Vibe.init(context)
        WaveEngine.init(context)
    }
    val tier by Entitlements.tierFlow.collectAsState()
    val active by JarvisAudioPlayer.isWaveActive.collectAsState()
    val loading by JarvisAudioPlayer.waveLoading.collectAsState()
    val skipped by JarvisAudioPlayer.waveSkipped.collectAsState()
    val limitReached by JarvisAudioPlayer.waveLimitReached.collectAsState()
    val isPlaying by JarvisAudioPlayer.isPlaying.collectAsState()
    val track by JarvisAudioPlayer.currentTrack.collectAsState()
    var picked by remember { mutableStateOf(WaveEngine.mood) }
    // волну могли запустить из меню трека: берём настроение движка
    LaunchedEffect(active, loading) { picked = WaveEngine.mood }
    val mood = if (picked.allowedFor(tier)) picked else WaveMood.ALL
    val (playing, flip) = rememberOptimistic(active && isPlaying, Unit)
    var liked by remember(track.id) { mutableStateOf(isLikedTrack(context, track.artist, track.title)) }
    val haptic = LocalHapticFeedback.current

    val colors = waveColors(mood)
    val first = animateColorAsState(colors.first, tween(700), label = "waveA")
    val second = animateColorAsState(colors.second, tween(700), label = "waveB")
    val theme = J()
    val surface = lerp(theme.card, Color.Black, if (theme.dark) 0.6f else 0.88f)
    val shape = RoundedCornerShape(28.dp)

    fun launchWave(m: WaveMood) {
        if (!m.allowedFor(Entitlements.tier)) {
            TierGate.check(if (m.requiredTier == Tier.APEX) Feature.WAVE_APEX else Feature.WAVE_CORE)
            return
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        picked = m
        JarvisAudioPlayer.startWave(m, ctx = app)
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            Modifier.fillMaxWidth().vibeCard(28.dp).clip(shape).background(surface)
                .border(1.dp, Color.White.copy(alpha = 0.1f), shape).padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.fillMaxWidth().height(190.dp)) {
                DotMatrix(mood, first, second, Modifier.fillMaxSize())
                Text(
                    "Моя волна", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 18.dp)
                )
                Row(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = track.title.isNotBlank(), onClick = { dislikeTrack(context, track) }) {
                        Icon(Icons.Rounded.ThumbDown, "Не нравится", tint = Color.White.copy(alpha = 0.8f))
                    }
                    IconButton(enabled = track.title.isNotBlank(), onClick = {
                        liked = !liked
                        SystemMediaBridge.setLikedTrack(app, track.artist, track.title, liked)
                    }) {
                        Icon(
                            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Лайк",
                            tint = if (liked) colors.second else Color.White.copy(alpha = 0.8f)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.size(68.dp).clip(RoundedCornerShape(50)).background(colors.first)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                when {
                                    loading -> JarvisAudioPlayer.stopWave()
                                    active -> { flip(); JarvisAudioPlayer.togglePlayPause() }
                                    else -> launchWave(mood)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (loading) CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
                        else Icon(
                            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (playing) "Пауза" else "Запустить", tint = Color.White, modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(WaveMood.values().toList(), key = { it.name }, contentType = { "row" }) { m ->
                    val locked = !m.allowedFor(tier)
                    Row(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (m == mood) waveColors(m).first else Color.White.copy(alpha = 0.08f))
                            .clickable {
                                if (locked) launchWave(m)
                                else if (m != mood) {
                                    picked = m
                                    WaveEngine.setMood(m)
                                    if (active) launchWave(m)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (locked) Icon(Icons.Rounded.Lock, "Недоступно", tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(12.dp))
                        Text(m.label, color = Color.White.copy(alpha = if (locked) 0.55f else 1f), fontSize = 13.sp)
                        if (locked) Text(m.requiredTier.label, color = waveColors(m).second, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text(
                when {
                    loading -> "Подбираю под твои лайки…"
                    active && skipped > 0 -> skippedText(skipped)
                    active -> "Без повторов"
                    tier.waveLimit == Int.MAX_VALUE -> "Бесконечная волна"
                    else -> "До ${tier.waveLimit} треков за сессию"
                },
                color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
            if (active) Text(
                "Выключить волну", color = colors.second, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(50))
                    .clickable { JarvisAudioPlayer.stopWave() }.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
        if (active && limitReached) Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(surface)
                .clickable { TierGate.check(if (tier == Tier.FREE) Feature.WAVE_CORE else Feature.WAVE_APEX) }.padding(16.dp)
        ) {
            Text("Сессия волны закончилась", color = Color.White, fontWeight = FontWeight.Bold)
            Text(
                if (tier == Tier.FREE) "В CORE — 50 треков и больше настроений" else "В APEX волна без конца",
                color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickCard("Для вас", WaveMood.ALL, tier, surface, Modifier.weight(1f)) { launchWave(WaveMood.ALL) }
            QuickCard("Открытия", WaveMood.NEW, tier, surface, Modifier.weight(1f)) { launchWave(WaveMood.NEW) }
        }
    }
}

@Composable
private fun QuickCard(title: String, mood: WaveMood, tier: Tier, surface: Color, modifier: Modifier, onClick: () -> Unit) {
    val color = waveColors(mood).second
    Box(
        modifier.height(84.dp).clip(RoundedCornerShape(20.dp)).background(surface).clickable(onClick = onClick)
            .drawWithCache {
                val step = 9.dp.toPx()
                val radius = 1.3.dp.toPx()
                onDrawBehind {
                    var y = step
                    while (y < size.height) {
                        var x = size.width * 0.55f
                        while (x < size.width) {
                            drawCircle(color, radius, androidx.compose.ui.geometry.Offset(x, y), alpha = 0.5f * x / size.width)
                            x += step
                        }
                        y += step
                    }
                }
            }.padding(14.dp)
    ) {
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart))
        if (!mood.allowedFor(tier)) Text(
            "🔒 ${mood.requiredTier.label}", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp,
            modifier = Modifier.align(Alignment.TopStart)
        )
    }
}

/** Сетка точек на одном Canvas. Кадры читаются только в фазе рисования: recomposition не происходит. */
@Composable
private fun DotMatrix(mood: WaveMood, first: State<Color>, second: State<Color>, modifier: Modifier) {
    val owner = LocalLifecycleOwner.current
    val eco = Vibe.eco
    val time = remember { mutableFloatStateOf(0f) }
    val energy = remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(owner, eco, visible) {
        energy.floatValue = 0f
        if (eco || !visible) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = 0L
            var pending = 0f
            while (true) withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = now
                val target = if (JarvisAudioPlayer.isPlayingNow()) (AudioEnergyBus.bass * 2.5f).coerceIn(0f, 1f) else 0f
                pending += dt
                // музыка молчит — «дыхание» рисуем ~30 раз в секунду, на 120 Гц это вчетверо меньше работы
                if (target == 0f && energy.floatValue < 0.01f && pending < 0.032f) return@withFrameNanos
                energy.floatValue += (target - energy.floatValue) * (pending * 10f).coerceAtMost(1f)
                time.floatValue += pending * (0.6f + energy.floatValue)
                pending = 0f
            }
        }
    }
    Spacer(
        modifier.onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }
            .graphicsLayer { }
            .drawWithCache {
                val step = 9.dp.toPx()
                val cols = (size.width / step).toInt()
                val rows = (size.height / step).toInt()
                // три уровня яркости, массивы переиспользуются каждый кадр
                val points = Array(3) { FloatArray(cols * rows * 2) }
                val counts = IntArray(3)
                val paints = Array(3) {
                    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        strokeCap = android.graphics.Paint.Cap.ROUND
                        strokeWidth = step * (0.26f + 0.14f * it)
                    }
                }
                val half = size.height / 2f
                // координаты точек зависят только от размера — считаем один раз
                val pxs = FloatArray(cols) { (it + 0.5f) * step }
                val pys = FloatArray(rows) { (it + 0.5f) * step }
                val xs = FloatArray(cols) { (pxs[it] - size.width / 2f) / half }
                val ys = FloatArray(rows) { (pys[it] - half * 0.9f) / half }
                onDrawBehind {
                    val t = time.floatValue
                    val e = energy.floatValue
                    val breath = 1f + 0.06f * sin(t * 2f) + 0.28f * e
                    counts.fill(0)
                    for (row in 0 until rows) for (col in 0 until cols) {
                        val px = pxs[col]
                        val py = pys[row]
                        val x = xs[col]
                        val y = ys[row]
                        val inside = when (mood) {
                            WaveMood.FAMILIAR -> {
                                val hx = x / (0.55f * breath)
                                val hy = -y / (0.55f * breath)
                                val a = hx * hx + hy * hy - 1f
                                a * a * a - hx * hx * hy * hy * hy < 0f
                            }
                            WaveMood.CHILL, WaveMood.DRIVE ->
                                abs(y - 0.3f * breath * sin(x * 2.6f + t * 2f)) < 0.14f + 0.14f * e
                            else -> sqrt(x * x + y * y) < 0.55f * breath + 0.06f * sin(x * 6f + t * 3f) * sin(y * 6f - t * 2f)
                        }
                        val level = when {
                            inside -> 2
                            sin(col * 0.45f + row * 0.3f - t * 1.5f) > 0.75f -> 1
                            else -> 0
                        }
                        val n = counts[level]
                        points[level][n] = px
                        points[level][n + 1] = py
                        counts[level] = n + 2
                    }
                    paints[0].color = first.value.copy(alpha = 0.18f).toArgb()
                    paints[1].color = first.value.copy(alpha = 0.4f).toArgb()
                    paints[2].color = second.value.toArgb()
                    drawIntoCanvas { c ->
                        for (i in 0..2) c.nativeCanvas.drawPoints(points[i], 0, counts[i], paints[i])
                    }
                }
            }
    )
}
