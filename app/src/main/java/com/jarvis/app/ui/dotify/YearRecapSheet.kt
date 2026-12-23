package com.jarvis.app.ui.dotify

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.jarvis.app.cloud.CloudBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

object YearRecapController {
    val openYear = MutableStateFlow<Int?>(null)
    fun open(year: Int = YearRecapStore.targetYear()) { openYear.value = year }
    fun close() { openYear.value = null }
}

private enum class Slide { COVER, ARTISTS, TRACKS, ALBUM, LIKED, DISCOVERY, RECORDS, VIBE, POSTER }

private val Base = Color(0xFF0C1410)

/** Живёт в корне основного UI: добор данных, автопоказ и сама шторка. */
@Composable
fun YearRecapHost(accent: Color, canAutoShow: Boolean) {
    val ctx = LocalContext.current.applicationContext
    val snapshot by CloudBridge.snapshot.collectAsState()
    val open by YearRecapController.openYear.collectAsState()
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        YearRecapStore.backfill(ctx)
        ready = true
    }
    LaunchedEffect(snapshot?.stats) {
        snapshot?.stats?.let {
            withContext(Dispatchers.IO) {
                YearRecapStore.mergeCloud(ctx, it.totalPlays, it.totalMinutes, it.tasteJson.toString())
            }
        }
    }
    LaunchedEffect(ready, canAutoShow) {
        if (!ready || !canAutoShow) return@LaunchedEffect
        delay(1500L) // даём приложению открыться; смена условий отменит показ
        val year = YearRecapStore.autoYear() ?: return@LaunchedEffect
        if (!YearRecapStore.wasAutoShown(ctx, year) && (YearRecapStore.readFull(ctx, year).hasEnough || FameCipherEngine.getTotalPlays(ctx) >= 3)) {
            YearRecapStore.markAutoShown(ctx, year)
            YearRecapController.open(year)
        }
    }
    LaunchedEffect(open) {
        open?.let { com.jarvis.app.ui.profile.XpStore.addOnce(ctx, "recap_view_$it", com.jarvis.app.ui.profile.XpStore.RECAP_VIEW) }
    }
    open?.let { RecapDialog(it, accent) }
}

/** Карточка ручного входа. */
@Composable
fun YearRecapEntryCard(accent: Color) {
    val ctx = LocalContext.current
    val year = YearRecapStore.autoYear() ?: return // вне 17 дек – 7 янв карточки нет
    val open by YearRecapController.openYear.collectAsState()
    val data by produceState<YearRecap?>(null, open, year) { value = YearRecapStore.readFull(ctx, year) }
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.28f), Color.White.copy(alpha = 0.05f))))
            .drawBehind {
                // halftone: точки растут к правому краю
                val step = 12.dp.toPx()
                var x = size.width * 0.45f
                while (x < size.width) {
                    val t = x / size.width
                    var y = step / 2f
                    while (y < size.height) {
                        drawCircle(Color.White.copy(alpha = 0.16f * t), step * 0.32f * t, Offset(x, y))
                        y += step
                    }
                    x += step
                }
            }
            .border(1.dp, accent.copy(alpha = 0.45f), shape)
            .clickable { YearRecapController.open(year) }
            .padding(16.dp)
    ) {
        Text("Итоги года $year", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Text(
            data?.takeIf { it.hasEnough }?.let { "${it.totalMinutes} мин · ${it.totalPlays} треков · Смотреть сторис →" } ?: "Смотреть сторис →",
            color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp
        )
    }
}

@Composable
private fun RecapDialog(year: Int, accent: Color) {
    val ctx = LocalContext.current
    val data by produceState<YearRecap?>(null, year) { value = YearRecapStore.readFull(ctx, year) }
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    fun dismiss() { visible.targetState = false }
    LaunchedEffect(visible.isIdle, visible.currentState) {
        if (visible.isIdle && !visible.currentState && !visible.targetState) YearRecapController.close()
    }
    Dialog(
        onDismissRequest = ::dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        AnimatedVisibility(
            visibleState = visible,
            enter = slideInVertically(tween(420)) { it },
            exit = slideOutVertically(tween(300)) { it }
        ) { key(year) { data?.let { Stories(it, accent, ::dismiss) } ?: Box(Modifier.fillMaxSize().background(Base)) } }
    }
}

@Composable
private fun Stories(data: YearRecap, accent: Color, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val nick = CloudBridge.snapshot.collectAsState().value?.profile?.username.orEmpty()
    val years = remember { YearRecapStore.years(ctx) }
    val liked by produceState(emptyList<LikedTrackEntry>()) { value = withContext(Dispatchers.IO) { loadLikedTracks(ctx) } }
    // всегда 9 слайдов: где данных нет, слайд честно об этом говорит
    val slides = remember(data) { if (data.hasEnough) Slide.values().toList() else listOf(Slide.COVER) }
    var index by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    fun go(i: Int) {
        if (i !in slides.indices || i == index) return
        index = i
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    var shown by remember { mutableIntStateOf(-1) }
    LaunchedEffect(index, paused) {
        if (shown != index) { progress.snapTo(0f); shown = index }
        if (paused || index == slides.lastIndex) return@LaunchedEffect
        val left = ((1f - progress.value) * 6000).toInt()
        progress.animateTo(1f, tween(left, easing = androidx.compose.animation.core.LinearEasing))
        go(index + 1)
    }
    val drift by rememberInfiniteTransition(label = "glow").animateFloat(
        0f, 1f, infiniteRepeatable(tween(9000), RepeatMode.Reverse), label = "drift"
    )
    var drag by remember { mutableFloatStateOf(0f) }
    // цвет каждого слайда берётся из обложки его героя
    val current = slides.getOrElse(index) { Slide.COVER }
    val heroTrack = when (current) {
        Slide.ARTISTS -> data.tracks.firstOrNull { it.artist.equals(data.artists.firstOrNull()?.first, ignoreCase = true) }
        Slide.ALBUM -> data.albumTrack
        Slide.LIKED -> liked.firstOrNull()?.let { YearTrackStat(it.title, it.artist, 0, null) }
        Slide.DISCOVERY -> data.newArtists?.firstOrNull()?.let { a -> data.tracks.firstOrNull { it.artist.equals(a, ignoreCase = true) } }
        Slide.RECORDS -> data.tracks.getOrNull(1)
        Slide.VIBE -> data.tracks.getOrNull(2)
        else -> null
    } ?: data.tracks.firstOrNull()
    val dots = rememberRecapDots(rememberTrackArtwork(heroTrack?.artist.orEmpty(), heroTrack?.title.orEmpty(), null))
    val fallbackTone = listOf(Color(0xFF4A1524), Color(0xFF6B1240), Color(0xFF26324A), Color(0xFF3F1D4F))[index % 4]
    val tone by androidx.compose.animation.animateColorAsState(dots?.tone ?: fallbackTone, tween(600), label = "tone")
    Box(
        Modifier.fillMaxSize().background(Base)
            .drawBehind {
                drawRect(Brush.verticalGradient(listOf(tone, Base)))
                fun glow(c: Offset, a: Float) = drawCircle(
                    Brush.radialGradient(listOf(tone.copy(alpha = a), Color.Transparent), c, size.width * 0.8f),
                    size.width * 0.8f, c
                )
                glow(Offset(size.width * drift, size.height * 0.2f), 0.30f)
                glow(Offset(size.width * (1f - drift), size.height * 0.8f), 0.18f)
            }
            .pointerInput(slides) {
                detectTapGestures(
                    onPress = { paused = true; tryAwaitRelease(); paused = false },
                    onLongPress = {},
                    onTap = {
                        if (it.x < size.width / 3f) go(index - 1)
                        else if (it.x > size.width * 2f / 3f) go(index + 1)
                    }
                )
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = { if (drag > 120.dp.toPx()) onClose() },
                    onVerticalDrag = { _, d -> drag += d }
                )
            }
            .statusBarsPadding().navigationBarsPadding().padding(20.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                slides.indices.forEach { i ->
                    Bar(if (i < index) 1f else if (i == index) progress.value else 0f, Color.White, Modifier.weight(1f), 3)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (years.size > 1) years.forEach { y ->
                    Text(
                        "$y", color = if (y == data.year) accent else Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.clickable { YearRecapController.open(y) }.padding(10.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text("✕", color = Color.White, fontSize = 22.sp, modifier = Modifier.clickable(onClick = onClose).padding(12.dp))
            }
            AnimatedContent(
                targetState = index,
                transitionSpec = { (fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 12 }) togetherWith fadeOut(tween(150)) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "slide"
            ) { i ->
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when (slides.getOrElse(i) { Slide.COVER }) {
                        Slide.COVER -> {
                            Big("Твой ${data.year}\nв музыке", 40)
                            if (nick.isNotBlank()) Big(nick, 20)
                            if (data.hasEnough) Big(data.tasteTitle, 22, accent)
                            else Note("Послушай ещё пару треков, чтобы собрать Итоги ${data.year}")
                            if (data.hasEnough) {
                                Scale(data, accent)
                                HalftoneArt(dots, Modifier.fillMaxWidth().weight(1f))
                            }
                            Note("BIRFORT / ${data.year}")
                        }
                        Slide.ARTISTS -> {
                            Big("Артисты года", 28)
                            fun cover(name: String) = data.tracks.firstOrNull { it.artist.equals(name, ignoreCase = true) }?.title.orEmpty()
                            if (data.artists.isEmpty()) Note("Имён артистов в статистике нет")
                            data.artists.firstOrNull()?.let { (first, plays) ->
                                RecapCard(first, cover(first), first, "$plays раз", Modifier.fillMaxWidth().weight(1.3f))
                            }
                            data.artists.drop(1).chunked(2).forEach { pair ->
                                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    pair.forEach { (name, count) ->
                                        RecapCard(name, cover(name), name, "$count раз", Modifier.weight(1f).fillMaxHeight())
                                    }
                                }
                            }
                        }
                        Slide.TRACKS -> {
                            Big("Треки года", 28)
                            if (data.tracks.isEmpty()) Note("Названия треков за этот год не сохранены")
                            val top = data.tracks.firstOrNull()
                            if (top != null) RecapCard(top.artist, top.title, "1 · ${top.title}", "${top.count} раз, ${top.artist}", Modifier.fillMaxWidth().weight(1f))
                            data.tracks.drop(1).forEachIndexed { n, t ->
                                Entry(n + 1, "${t.title} — ${t.artist}", t.count, t.count.toFloat() / (top?.count ?: 1), accent)
                            }
                        }
                        Slide.ALBUM -> {
                            Big("Альбом года", 28)
                            val t = data.albumTrack
                            if (data.album != null && t != null) {
                                RecapCard(t.artist, t.title, data.album, t.artist, Modifier.fillMaxWidth().weight(1f))
                                Note("прослушиваний из альбома: ${data.albumPlays}")
                            } else Note("У прослушанных треков нет данных об альбомах")
                        }
                        Slide.LIKED -> {
                            Big("♥", 96, Color(0xFFFF5A6E))
                            Big("Мне нравится", 34)
                            Note("В библиотеке треков: ${liked.size}")
                            // сначала те, что есть в топе года
                            val plays = data.tracks.associate { (it.artist + "|" + it.title).lowercase() to it.count }
                            liked.sortedByDescending { plays[(it.artist + "|" + it.title).lowercase()] ?: 0 }.take(3).forEach { t ->
                                val n = plays[(t.artist + "|" + t.title).lowercase()]
                                RecapCard(t.artist, t.title, t.title, if (n != null) "$n раз за год" else t.artist, Modifier.fillMaxWidth().weight(1f))
                            }
                        }
                        Slide.DISCOVERY -> {
                            Big("Открытия", 28)
                            val fresh = data.newArtists
                            if (fresh == null) {
                                Big("${data.artists.size}+", 64, accent)
                                Note("разных артистов в твоём топе. Прошлых лет для сравнения пока нет")
                            } else {
                                Big("${fresh.size}", 72, accent)
                                Note("артистов, которых не было в прошлые годы")
                                fresh.take(5).forEach { Big(it, 20) }
                            }
                        }
                        Slide.RECORDS -> {
                            Big("Рекорды", 28)
                            Big("${data.bestStreak}", 72)
                            Note("дней подряд — лучшая серия")
                            Big("${data.activeDays}", 48)
                            Note("дней с музыкой за год")
                            if (data.peakDay != null) Note("Пиковый день: ${data.peakDay} · ${data.peakPlays} треков")
                            else Note("Пиковый день пока не определить")
                            Note(data.source?.let { "Чаще всего: $it" } ?: "Источник прослушиваний не записан")
                            DotSpiral(Modifier.fillMaxWidth().weight(1f))
                        }
                        Slide.VIBE -> {
                            Big("Твой ритм и вайб", 28)
                            Big(data.tasteTitle, 22)
                            Note("С 00:00 до 05:00: ${data.nightPlays * 100 / data.totalPlays.coerceAtLeast(1)}% прослушиваний")
                            // четыре части суток по 6 часов, начиная с ночи
                            val parts = listOf("Ночь", "Утро", "День", "Вечер").mapIndexed { n, label ->
                                label to data.hourly.drop(n * 6).take(6).sum()
                            }
                            val top = parts.maxOf { it.second }.coerceAtLeast(1)
                            parts.forEachIndexed { n, (label, count) ->
                                Entry(n, label, count, count.toFloat() / top, Color.White)
                            }
                            if (data.tracks.isNotEmpty()) Note("Любимое: " + data.tracks.take(3).joinToString { it.title })
                        }
                        Slide.POSTER -> {
                            Poster(data, nick, accent)
                            Action("Поделиться карточкой", accent) {
                                scope.launch {
                                    runCatching { sharePoster(ctx, data, nick, accent.toArgb()) }.onFailure {
                                        Toast.makeText(ctx, "Не получилось создать картинку", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            Action("Скопировать", Color.White.copy(alpha = 0.15f)) {
                                val text = "Мой ${data.year} в BIRFORT: ${data.totalMinutes} минут музыки\n" +
                                    posterLines(data).joinToString("\n")
                                ctx.getSystemService(android.content.ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText("BIRFORT", text))
                                Toast.makeText(ctx, "Скопировано", Toast.LENGTH_SHORT).show()
                            }
                            Action("Закрыть", Color.White.copy(alpha = 0.15f), onClose)
                        }
                    }
                    if (data.isEstimated && i > 0) Note("Часть данных взята из старых счётчиков: цифры приблизительные")
                }
            }
        }
    }
}

@Composable
private fun Big(text: String, size: Int, color: Color = Color.White) = Text(
    text, color = color, fontSize = size.sp, lineHeight = (size * 1.15f).sp,
    fontWeight = FontWeight.Black, textAlign = TextAlign.Center
)

@Composable
private fun Note(text: String) =
    Text(text, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, textAlign = TextAlign.Center)

@Composable
private fun Bar(share: Float, color: Color, modifier: Modifier, height: Int = 8) {
    Box(modifier.height(height.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.18f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(color))
    }
}

@Composable
private fun Action(text: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(color).clickable(onClick = onClick).padding(14.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = Color.White, fontWeight = FontWeight.Bold) }
}

@Composable
private fun Scale(data: YearRecap, accent: Color) {
    val count = remember { Animatable(0f) }
    LaunchedEffect(Unit) { count.animateTo(data.totalMinutes.toFloat(), tween(1400)) }
    if (data.totalMinutes > 0) {
        Big("${count.value.toInt()}", 72, accent)
        Note("минут музыки · ${data.totalPlays} прослушиваний")
    } else {
        Big("${data.totalPlays}", 72, accent)
        Note("прослушиваний. Минуты пока не посчитаны")
    }
    if (data.activeDays > 0) Note("Дней с музыкой: ${data.activeDays} · лучшая серия: ${data.bestStreak}")
    if (data.monthly.count { it > 0 } > 1) {
        val max = data.monthly.max()
        Row(Modifier.fillMaxWidth().height(100.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            data.monthly.forEachIndexed { m, v ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height((70f * v / max).dp).background(accent, RoundedCornerShape(4.dp)))
                    Note("${m + 1}")
                }
            }
        }
    }
}

@Composable
private fun Entry(place: Int, name: String, count: Int, share: Float, accent: Color) {
    val first = place == 0
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (first) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f))
            .padding(if (first) 18.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "#${place + 1}  $name", color = Color.White, fontSize = if (first) 22.sp else 15.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Bar(share, accent, Modifier.fillMaxWidth(), 5)
        Note("прослушиваний: $count")
    }
}

private fun posterColumns(d: YearRecap): List<Pair<String, List<String>>> = listOf(
    "Артисты" to d.artists.take(5).mapIndexed { i, a -> "${i + 1}. ${a.first}" }.ifEmpty { listOf("нет данных") },
    "Треки" to d.tracks.take(5).mapIndexed { i, t -> "${i + 1}. ${t.title}" }.ifEmpty { listOf("нет данных") }
)

private fun posterLines(d: YearRecap): List<String> = buildList {
    add("Прослушиваний: ${d.totalPlays}")
    add("Ночью: ${d.nightPlays * 100 / d.totalPlays.coerceAtLeast(1)}%")
    d.artists.take(3).forEachIndexed { i, a -> add("#${i + 1}  ${a.first}") }
}

@Composable
private fun Poster(d: YearRecap, nick: String, accent: Color) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, accent.copy(alpha = 0.6f), shape).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Big("${d.year}", 52, accent)
        if (nick.isNotBlank()) Big(nick, 20)
        Note(d.tasteTitle)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            posterColumns(d).forEach { (head, rows) ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Note(head)
                    rows.forEach { Text(it, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        Note("${d.totalMinutes} мин · ${d.totalPlays} прослушиваний")
        Note("Jarvis · birfort")
    }
}

private suspend fun sharePoster(ctx: Context, d: YearRecap, nick: String, accent: Int) {
    com.jarvis.app.ui.profile.XpStore.addOnce(ctx, "recap_share_${YearRecapController.openYear.value}", com.jarvis.app.ui.profile.XpStore.RECAP_SHARE)
    val file = withContext(Dispatchers.IO) {
        val bmp = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.drawColor(0xFF1A0E1C.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(900f, 250f, 900f, (accent and 0x00FFFFFF) or 0x66000000, 0, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1080f, 1920f, p)
        val card = RectF(80f, 200f, 1000f, 1720f)
        p.shader = LinearGradient(0f, 200f, 0f, 1720f, 0x22FFFFFF, 0x0AFFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(card, 64f, 64f, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = accent
        canvas.drawRoundRect(card, 64f, 64f, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.DEFAULT_BOLD
        fun line(text: String, y: Float, size: Float, color: Int) {
            p.textSize = size
            p.color = color
            var s = text
            while (s.length > 1 && p.measureText(s) > 820f) s = s.dropLast(2) + "…"
            canvas.drawText(s, 540f, y, p)
        }
        val white = android.graphics.Color.WHITE
        line("${d.year}", 450f, 200f, accent)
        if (nick.isNotBlank()) line(nick, 570f, 64f, white)
        line(d.tasteTitle, 670f, 46f, 0xCCFFFFFF.toInt())
        p.textAlign = Paint.Align.LEFT
        posterColumns(d).forEachIndexed { col, (head, rows) ->
            val x = 130f + col * 440f
            fun cell(text: String, y: Float, size: Float, color: Int) {
                p.textSize = size
                p.color = color
                var v = text
                while (v.length > 1 && p.measureText(v) > 380f) v = v.dropLast(2) + "…"
                canvas.drawText(v, x, y, p)
            }
            cell(head, 830f, 44f, accent)
            rows.forEachIndexed { i, r -> cell(r, 940f + i * 100f, 40f, white) }
        }
        p.textAlign = Paint.Align.CENTER
        line("${d.totalMinutes} мин · ${d.totalPlays} прослушиваний", 1520f, 46f, white)
        line("BIRFORT ${d.year}", 1640f, 38f, 0x99FFFFFF.toInt())
        val dir = File(ctx.cacheDir, "recap").apply { mkdirs() }
        File(dir, "recap_${d.year}.png").also { f ->
            f.outputStream().use { check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bmp.recycle()
        }
    }
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(send, null))
}
