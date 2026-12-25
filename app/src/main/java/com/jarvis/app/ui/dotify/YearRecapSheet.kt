package com.jarvis.app.ui.dotify

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.coroutineScope
import com.jarvis.app.island.CoverColor
import com.jarvis.app.ui.saveImageToGallery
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

private enum class Slide { COVER, TOP_TRACK, TOP_ARTIST, TRACKS, ARTISTS, ALBUM, STATS, POSTER }

private val Base = Color(0xFF08090C)
private val Neon = Color(0xFF39F5C0)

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
    open?.let { RecapDialog(it) }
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
private fun RecapDialog(year: Int) {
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
        ) { key(year) { data?.let { Stories(it, ::dismiss) } ?: Box(Modifier.fillMaxSize().background(Base)) } }
    }
}

@Composable
private fun Stories(data: YearRecap, onClose: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val art = remember(data) { mutableStateMapOf<String, Bitmap>() }
    val blanks = remember(data) { HashMap<String, Bitmap>() }
    var loaded by remember(data) { mutableStateOf(false) }
    // все картинки (их не больше 11) грузим сразу и параллельно: следующий слайд уже готов
    LaunchedEffect(data) {
        coroutineScope {
            (data.tracks + listOfNotNull(data.albumTrack)).distinctBy { RecapArt.trackKey(it) }.forEach { t ->
                launch { RecapArt.track(ctx, t)?.let { art[RecapArt.trackKey(t)] = it } }
            }
            data.artists.forEach { (name, _) ->
                launch { RecapArt.artist(ctx, name)?.let { art[RecapArt.artistKey(name)] = it } }
            }
        }
        loaded = true
    }
    fun pic(key: String, name: String): Bitmap = art[key] ?: blanks.getOrPut(name) { RecapArt.fallback(name) }
    fun cover(t: YearTrackStat) = pic(RecapArt.trackKey(t), t.title)
    fun face(name: String) = pic(RecapArt.artistKey(name), name)

    val liked by produceState(0) { value = withContext(Dispatchers.IO) { loadLikedTracks(ctx).size } }
    val slides = remember(data) {
        if (!data.hasEnough) listOf(Slide.COVER) else listOfNotNull(
            Slide.COVER,
            Slide.TOP_TRACK.takeIf { data.tracks.isNotEmpty() },
            Slide.TOP_ARTIST.takeIf { data.artists.isNotEmpty() },
            Slide.TRACKS.takeIf { data.tracks.isNotEmpty() },
            Slide.ARTISTS.takeIf { data.artists.isNotEmpty() },
            Slide.ALBUM.takeIf { data.album != null && data.albumTrack != null },
            Slide.STATS, Slide.POSTER
        )
    }
    var index by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var shown by remember { mutableIntStateOf(-1) }
    val progress = remember { Animatable(0f) }
    fun go(i: Int) { if (i in slides.indices) index = i }
    LaunchedEffect(index, paused) {
        if (shown != index) { progress.snapTo(0f); shown = index }
        if (paused || index >= slides.lastIndex) return@LaunchedEffect
        progress.animateTo(1f, tween(((1f - progress.value) * 7000).toInt(), easing = LinearEasing))
        go(index + 1)
    }
    val slide = slides.getOrElse(index) { Slide.COVER }
    val hero = when {
        slide == Slide.TOP_ARTIST || slide == Slide.ARTISTS -> data.artists.firstOrNull()?.let { face(it.first) }
        slide == Slide.ALBUM -> data.albumTrack?.let { cover(it) }
        else -> data.tracks.getOrNull(if (slide == Slide.STATS) 1 else 0)?.let { cover(it) }
            ?: data.tracks.firstOrNull()?.let { cover(it) }
    } ?: blanks.getOrPut("birfort") { RecapArt.fallback("birfort") }

    Box(Modifier.fillMaxSize()) {
        Backdrop(hero)
        Box(
            Modifier.fillMaxSize().pointerInput(slides) {
                detectTapGestures(
                    onPress = { paused = true; tryAwaitRelease(); paused = false },
                    onLongPress = {},
                    onTap = { go(if (it.x < size.width / 3f) index - 1 else index + 1) }
                )
            }
        )
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)) {
            val chrome by animateFloatAsState(if (paused) 0.15f else 1f, label = "chrome")
            Column(Modifier.alpha(chrome)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    slides.indices.forEach { i ->
                        Bar(if (i < index) 1f else if (i == index) progress.value else 0f, Modifier.weight(1f), 3)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val years = remember { YearRecapStore.years(ctx) }
                    if (years.size > 1) years.forEach { y ->
                        Text(
                            "$y", color = if (y == data.year) Neon else Color(0x80FFFFFF),
                            modifier = Modifier.clickable { YearRecapController.open(y) }.padding(10.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text("✕", color = Color.White, fontSize = 22.sp, modifier = Modifier.clickable(onClick = onClose).padding(10.dp))
                }
            }
            AnimatedContent(
                targetState = slide,
                transitionSpec = { (fadeIn(tween(400)) + slideInVertically(tween(400)) { it / 14 }) togetherWith fadeOut(tween(150)) },
                modifier = Modifier.weight(1f).fillMaxWidth(), label = "slide"
            ) { s ->
                if (s == Slide.POSTER) PosterSlide(data, loaded, ::cover, ::face)
                else Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when (s) {
                        Slide.COVER -> {
                            Chip("ИТОГИ ${data.year}")
                            Big("Твой год\nв музыке", 44)
                            if (data.hasEnough) Note(data.tasteTitle) else Note("Послушай ещё пару треков")
                            data.tracks.take(4).chunked(2).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    row.forEach { Art(cover(it), Modifier.size(130.dp)) }
                                }
                            }
                        }
                        Slide.TOP_TRACK -> data.tracks.firstOrNull()?.let { t ->
                            Chip("ТРЕК ГОДА")
                            Art(cover(t), Modifier.fillMaxWidth(0.82f).aspectRatio(1f).shadow(40.dp, RoundedCornerShape(24.dp)), 24)
                            Big(t.title, 30)
                            Note(t.artist)
                            Chip("прослушиваний: ${t.count}")
                        }
                        Slide.TOP_ARTIST -> data.artists.firstOrNull()?.let { (name, count) ->
                            Chip("#1 АРТИСТ ГОДА")
                            Art(face(name), Modifier.fillMaxWidth(0.72f).aspectRatio(1f).border(3.dp, Neon, CircleShape).padding(10.dp), 500)
                            Big(name, 34)
                            Chip("прослушиваний: $count")
                        }
                        Slide.TRACKS -> {
                            Big("Топ треков", 30)
                            data.tracks.forEachIndexed { i, t ->
                                Line(i, cover(t), t.title, "${t.artist} · ${t.count}", t.count.toFloat() / data.tracks.first().count.coerceAtLeast(1))
                            }
                        }
                        Slide.ARTISTS -> {
                            Big("Топ артистов", 30)
                            data.artists.forEachIndexed { i, (name, n) ->
                                Line(i, face(name), name, "прослушиваний: $n", n.toFloat() / data.artists.first().second.coerceAtLeast(1))
                            }
                        }
                        Slide.ALBUM -> data.albumTrack?.let { t ->
                            Chip("АЛЬБОМ ГОДА")
                            Art(cover(t), Modifier.fillMaxWidth(0.7f).aspectRatio(1f), 20)
                            Big(data.album.orEmpty(), 26)
                            Note("${t.artist} · прослушиваний: ${data.albumPlays}")
                        }
                        Slide.STATS -> Stats(data, liked)
                        else -> Unit
                    }
                    if (data.isEstimated) Note("Часть цифр из старых счётчиков: они приблизительные")
                }
            }
        }
    }
}

@Composable
private fun Backdrop(bmp: Bitmap) {
    val small = remember(bmp) { Bitmap.createScaledBitmap(bmp, 28, 28, true).asImageBitmap() }
    val tone = remember(bmp) { CoverColor.dominant(bmp).let { if (it == 0) Neon else Color(it) } }
    val color by animateColorAsState(tone, tween(700), label = "tone")
    val time by rememberInfiniteTransition(label = "p").animateFloat(0f, 1f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "t")
    Box(Modifier.fillMaxSize().background(Color(0xFF08090C))) {
        Image(small, null, Modifier.fillMaxSize().alpha(0.55f), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low)
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(Color(0x99000000), Color(0x66000000), Color(0xEE000000))))
            drawRect(Brush.radialGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent), Offset(size.width * 0.8f, size.height * 0.2f), size.width))
            drawRect(Brush.radialGradient(listOf(Color.Transparent, Color(0xAA000000)), center, size.height * 0.7f))
            for (i in 0 until 14) {
                val y = ((i * 0.377f - time) % 1f + 1f) % 1f
                drawCircle(Color.White.copy(alpha = 0.22f), (1 + i % 3).dp.toPx() * 0.8f, Offset(size.width * ((i * 0.618f) % 1f), size.height * y))
            }
        }
    }
}

@Composable
private fun Art(bmp: Bitmap, modifier: Modifier, corner: Int = 16) {
    val shape = RoundedCornerShape(corner.dp)
    Image(bmp.asImageBitmap(), null, modifier.clip(shape).border(1.dp, Color(0x33FFFFFF), shape), contentScale = ContentScale.Crop)
}

@Composable
private fun Big(text: String, size: Int) = Text(
    text, color = Color.White, fontSize = size.sp, lineHeight = (size * 1.1f).sp, fontWeight = FontWeight.Black,
    textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis
)

@Composable
private fun Note(text: String) = Text(text, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, textAlign = TextAlign.Center)

private fun Modifier.glass(corner: Int = 18) = clip(RoundedCornerShape(corner.dp))
    .background(Color(0x1AFFFFFF)).border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(corner.dp))

@Composable
private fun Chip(text: String) = Text(text, color = Neon, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.glass(50).padding(horizontal = 14.dp, vertical = 7.dp))

@Composable
private fun Bar(share: Float, modifier: Modifier, height: Int) {
    Box(modifier.height(height.dp).clip(RoundedCornerShape(50)).background(Color(0x2EFFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(Color.White))
    }
}

@Composable
private fun Line(place: Int, bmp: Bitmap, title: String, sub: String, share: Float) {
    Row(Modifier.fillMaxWidth().glass().padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("%02d".format(place + 1), color = Neon, fontWeight = FontWeight.Black, fontSize = 18.sp)
        Spacer(Modifier.width(10.dp))
        Art(bmp, Modifier.size(52.dp), 12)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Color(0x99FFFFFF), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Bar(share, Modifier.fillMaxWidth(), 3)
        }
    }
}

@Composable
private fun Stats(d: YearRecap, liked: Int) {
    val count = remember { Animatable(0f) }
    val main = if (d.totalMinutes > 0) d.totalMinutes else d.totalPlays
    LaunchedEffect(Unit) { count.animateTo(main.toFloat(), tween(1400)) }
    Big("${count.value.toInt()}", 68)
    Note(if (d.totalMinutes > 0) "минут музыки" else "прослушиваний")
    val tiles = listOfNotNull(
        "${d.totalPlays}" to "прослушиваний",
        (d.activeDays to "дней с музыкой").takeIf { d.activeDays > 0 }?.let { "${it.first}" to it.second },
        ("${d.bestStreak}" to "дней подряд").takeIf { d.bestStreak > 0 },
        "${d.nightPlays * 100 / d.totalPlays.coerceAtLeast(1)}%" to "ночью, 00–05",
        d.peakDay?.let { it to "пиковый день: ${d.peakPlays}" },
        d.newArtists?.let { "${it.size}" to "новых артистов" },
        ("$liked" to "в «Мне нравится»").takeIf { liked > 0 },
        d.source?.let { it to "чаще всего" }
    )
    tiles.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (value, label) ->
                Column(Modifier.weight(1f).glass().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Note(label)
                }
            }
        }
    }
    if (d.monthly.count { it > 0 } > 1) {
        Canvas(Modifier.fillMaxWidth().height(70.dp)) {
            val max = d.monthly.max().toFloat()
            val w = size.width / 12f
            d.monthly.forEachIndexed { i, v ->
                val h = size.height * v / max
                drawRoundRect(Neon, Offset(i * w + w * 0.15f, size.height - h), Size(w * 0.7f, h), CornerRadius(8f))
            }
        }
        Note("по месяцам: янв → дек")
    }
}

@Composable
private fun PosterSlide(d: YearRecap, ready: Boolean, cover: (YearTrackStat) -> Bitmap, face: (String) -> Bitmap) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var theme by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val poster by produceState<Bitmap?>(null, theme, ready) {
        value = null
        if (!ready) return@produceState
        // картинки берём на главном потоке, рисуем в фоне
        val covers = d.tracks.map(cover)
        val faces = d.artists.map { face(it.first) }
        value = withContext(Dispatchers.IO) { runCatching { drawPoster(d, theme, covers, faces) }.getOrNull() }
    }
    fun export(share: Boolean) {
        val bmp = poster ?: return
        busy = true
        scope.launch {
            val message = runCatching {
                val file = withContext(Dispatchers.IO) {
                    val dir = File(ctx.cacheDir, "recap").apply { mkdirs() }
                    File(dir, "recap_${d.year}_$theme.png").also { f ->
                        f.outputStream().use { check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    }
                }
                if (share) {
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newRawUri(null, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    ctx.startActivity(Intent.createChooser(send, null))
                    com.jarvis.app.ui.profile.XpStore.addOnce(ctx.applicationContext, "recap_share_${d.year}", com.jarvis.app.ui.profile.XpStore.RECAP_SHARE)
                    "Готово"
                } else withContext(Dispatchers.IO) { saveImageToGallery(ctx, file.path) }
            }.getOrElse { "Не получилось: ${if (share) "поделиться" else "сохранить"}" }
            busy = false
            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) export(false) else Toast.makeText(ctx, "Нет доступа к галерее", Toast.LENGTH_SHORT).show()
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).aspectRatio(9f / 16f), contentAlignment = Alignment.Center) {
            poster?.let { Art(it, Modifier.fillMaxSize(), 18) } ?: CircularProgressIndicator(color = Neon)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Обложка", "Неон", "Обсидиан").forEachIndexed { i, name ->
                Text(
                    name, color = if (i == theme) Neon else Color.White, fontSize = 13.sp,
                    modifier = Modifier.glass(50).clickable { theme = i }.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Поделиться", "Сохранить").forEachIndexed { i, name ->
                Box(
                    Modifier.weight(1f).glass(50).clickable(enabled = poster != null && !busy) {
                        val needs = i == 1 && Build.VERSION.SDK_INT < 29 &&
                            ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                        if (needs) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else export(i == 0)
                    }.padding(14.dp),
                    contentAlignment = Alignment.Center
                ) { Text(if (busy) "…" else name, color = Color.White, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** Постер 1080×1920. Сверху и снизу оставлены поля под интерфейс сторис. */
private fun drawPoster(d: YearRecap, theme: Int, covers: List<Bitmap>, faces: List<Bitmap>): Bitmap {
    val out = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(out)
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val hero = covers.firstOrNull() ?: faces.firstOrNull()
    val accent = when (theme) {
        0 -> hero?.let { CoverColor.dominant(it) }?.takeIf { it != 0 } ?: 0xFF39F5C0.toInt()
        1 -> 0xFF39F5C0.toInt()
        else -> 0xFFC9CED8.toInt()
    }
    c.drawColor(if (theme == 2) 0xFF15161A.toInt() else 0xFF07090F.toInt())
    if (theme == 0 && hero != null) {
        p.alpha = 150
        c.drawBitmap(Bitmap.createScaledBitmap(hero, 24, 40, true), null, RectF(0f, 0f, 1080f, 1920f), p)
        p.alpha = 255
    }
    p.shader = RadialGradient(900f, 260f, 1000f, (accent and 0x00FFFFFF) or 0x55000000, 0, Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, 1080f, 1920f, p)
    p.shader = LinearGradient(0f, 0f, 0f, 1920f, 0x55000000, 0xDD000000.toInt(), Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, 1080f, 1920f, p)
    p.shader = null

    fun box(r: RectF, radius: Float, fill: Int, line: Int) {
        p.style = Paint.Style.FILL
        p.color = fill
        c.drawRoundRect(r, radius, radius, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = line
        c.drawRoundRect(r, radius, radius, p)
        p.style = Paint.Style.FILL
    }
    fun text(s: String, x: Float, y: Float, size: Float, color: Int, max: Float, center: Boolean = false) {
        p.textSize = size
        p.color = color
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        var v = s
        if (p.measureText(v) > max) {
            while (v.isNotEmpty() && p.measureText("$v…") > max) v = v.dropLast(1)
            v = "$v…"
        }
        c.drawText(v, x, y, p)
    }
    fun image(b: Bitmap, r: RectF, radius: Float) {
        val side = minOf(b.width, b.height)
        val shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val m = Matrix()
        m.setTranslate(-(b.width - side) / 2f, -(b.height - side) / 2f)
        m.postScale(r.width() / side, r.height() / side)
        m.postTranslate(r.left, r.top)
        shader.setLocalMatrix(m)
        p.color = -1
        p.shader = shader
        c.drawRoundRect(r, radius, radius, p)
        p.shader = null
    }
    val white = -1
    box(RectF(36f, 36f, 1044f, 1884f), 56f, 0, (accent and 0x00FFFFFF) or 0x77000000)
    text("ИТОГИ ${d.year}", 80f, 270f, 92f, white, 700f)
    text("birfort", 850f, 266f, 40f, accent, 170f)

    if (hero != null) {
        val big = RectF(240f, 320f, 840f, 920f)
        p.color = -0x1000000
        p.setShadowLayer(70f, 0f, 0f, accent)
        c.drawRoundRect(big, 44f, 44f, p)
        p.clearShadowLayer()
        image(hero, big, 44f)
    }
    fun column(head: String, x: Float, names: List<String>, pics: List<Bitmap>) {
        if (names.isEmpty()) return
        text(head, x, 1010f, 40f, accent, 440f)
        names.take(5).forEachIndexed { i, name ->
            val y = 1040f + i * 100f
            image(pics[i], RectF(x, y, x + 80f, y + 80f), 18f)
            text("${i + 1}  $name", x + 96f, y + 53f, 32f, white, 350f)
        }
    }
    column("Топ-5 треков", 76f, d.tracks.map { it.title }, covers)
    column("Топ-5 артистов", 560f, d.artists.map { it.first }, faces)

    val tiles = listOf(
        (if (d.totalMinutes > 0) "${d.totalMinutes}" else "—") to "минут",
        "${d.totalPlays}" to "прослушиваний",
        "${d.activeDays}" to "дней с музыкой"
    )
    tiles.forEachIndexed { i, (value, label) ->
        val x = 76f + i * 316f
        box(RectF(x, 1570f, x + 296f, 1720f), 32f, 0x1FFFFFFF, 0x33FFFFFF)
        text(value, x + 148f, 1642f, 60f, white, 270f, true)
        text(label, x + 148f, 1692f, 28f, 0xB3FFFFFF.toInt(), 270f, true)
    }
    return out
}
