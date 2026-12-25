package com.jarvis.app.ui.dotify

import android.view.ViewGroup
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import com.jarvis.app.ui.WeatherLayer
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
            data?.takeIf { it.hasEnough }?.let { "${if (it.minutesApprox) "≈" else ""}${it.totalMinutes} мин · ${it.totalPlays} прослушиваний · Смотреть сторис →" } ?: "Смотреть сторис →",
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
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        AnimatedVisibility(
            visibleState = visible,
            enter = slideInVertically(tween(420)) { it },
            exit = slideOutVertically(tween(300)) { it }
        ) { key(year) { data?.let { Stories(it, ::dismiss) } ?: Box(Modifier.fillMaxSize().background(Base)) } }
        WeatherLayer(true, Modifier.fillMaxSize(), strength = 0.5f)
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
    fun cover(t: YearTrackStat): Bitmap = art[RecapArt.trackKey(t)]
        ?: (data.tracks + listOfNotNull(data.albumTrack))
            .filter { it.artist.equals(t.artist, ignoreCase = true) }
            .firstNotNullOfOrNull { art[RecapArt.trackKey(it)] }
        ?: pic(RecapArt.trackKey(t), t.title)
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
        Backdrop(hero, plain = slide == Slide.STATS)
        Column(Modifier.fillMaxSize().pointerInput(slides) {
                detectTapGestures(
                    onPress = { paused = true; tryAwaitRelease(); paused = false },
                    onLongPress = {},
                    onTap = { go(if (it.x < size.width / 3f) index - 1 else index + 1) }
                )
            }.statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)) {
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
                transitionSpec = { (fadeIn(tween(400)) + scaleIn(tween(400), initialScale = 0.94f) + slideInVertically(tween(400)) { it / 14 }) togetherWith fadeOut(tween(150)) },
                modifier = Modifier.weight(1f).fillMaxWidth(), label = "slide"
            ) { s ->
                if (s == Slide.POSTER) PosterSlide(data, loaded, ::cover, ::face)
                else BoxWithConstraints(Modifier.fillMaxSize()) {
                    val minH = maxHeight
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = minH),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val small = minH < 620.dp
                        when (s) {
                            Slide.COVER -> {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("${data.year}", color = Color.White.copy(alpha = 0.09f), fontSize = 130.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                                    Big("Твой год\nв музыке", 46)
                                }
                                Chip(if (data.hasEnough) data.tasteTitle else "Послушай ещё пару треков")
                                data.tracks.take(4).chunked(2).forEachIndexed { r, row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        row.forEachIndexed { i, t ->
                                            Art(cover(t), Modifier.size(if (small) 104.dp else 136.dp)
                                                .rotate(if ((r + i) % 2 == 0) -2f else 2f).shadow(18.dp, RoundedCornerShape(16.dp)))
                                        }
                                    }
                                }
                            }
                            Slide.TOP_TRACK -> data.tracks.firstOrNull()?.let { t ->
                                Chip("ТРЕК ГОДА")
                                val side = if (small) 190.dp else 250.dp
                                Box(Modifier.width(side * 1.2f).height(side), contentAlignment = Alignment.CenterStart) {
                                    Canvas(Modifier.align(Alignment.CenterEnd).size(side * 0.92f)) {
                                        drawCircle(Neon.copy(alpha = 0.18f), size.width * 0.58f)
                                        drawCircle(Color(0xFF0B0C10))
                                        for (k in 4..9) drawCircle(Color.White.copy(alpha = 0.08f), size.width * k / 20f, style = Stroke(1.dp.toPx()))
                                    }
                                    Art(cover(t), Modifier.size(side).shadow(36.dp, RoundedCornerShape(22.dp), ambientColor = Neon, spotColor = Neon), 22)
                                }
                                Big(cleanRecapTitle(t.title, t.artist), 28)
                                Note(t.artist)
                                CountUp(t.count, 64)
                                Note("прослушиваний")
                            }
                            Slide.TOP_ARTIST -> data.artists.firstOrNull()?.let { (name, count) ->
                                Chip("#1 АРТИСТ ГОДА")
                                Image(
                                    face(name).asImageBitmap(), null,
                                    Modifier.size(if (small) 190.dp else 250.dp).border(3.dp, Neon, CircleShape).padding(7.dp)
                                        .border(1.dp, Neon.copy(alpha = 0.45f), CircleShape).padding(5.dp).clip(CircleShape),
                                    contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.35f)
                                )
                                Big(name, 32)
                                CountUp(count, 60)
                                Note("прослушиваний · ${(count * 100 / data.totalPlays.coerceAtLeast(1)).coerceAtMost(100)}% от всех")
                                data.artistTrack?.let { Note("Главный трек: ${cleanRecapTitle(it, name)}") }
                            }
                            Slide.TRACKS -> {
                                Big("Топ треков", 30)
                                data.tracks.forEachIndexed { i, t ->
                                    Line(i, cover(t), cleanRecapTitle(t.title, t.artist), "${t.artist} · ${t.count}", t.count.toFloat() / data.tracks.first().count.coerceAtLeast(1))
                                }
                            }
                            Slide.ARTISTS -> {
                                Big("Топ артистов", 30)
                                data.artists.forEachIndexed { i, (name, n) ->
                                    Line(i, face(name), name, "прослушиваний: $n", n.toFloat() / data.artists.first().second.coerceAtLeast(1))
                                }
                            }
                            Slide.ALBUM -> data.albumTrack?.let { t ->
                                val single = data.albumTracks < 2
                                val clone = data.albumPlays == data.tracks.firstOrNull()?.count
                                Chip(if (single) "СИНГЛ ГОДА" else if (clone) "РЕЛИЗ ГОДА" else "АЛЬБОМ ГОДА")
                                Art(cover(t), Modifier.size(if (small) 200.dp else 260.dp).shadow(40.dp, RoundedCornerShape(20.dp), ambientColor = Neon, spotColor = Neon), 20)
                                Big(data.album.orEmpty(), 26)
                                Note(t.artist)
                                Note("прослушиваний: ${data.albumPlays} · уникальных треков: ${data.albumTracks}")
                                if (!single) Note("Главный трек: ${cleanRecapTitle(t.title, t.artist)}")
                            }
                            Slide.STATS -> Stats(data, liked)
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}

/** Убирает «Артист - » в начале названия и выравнивает запятые. */
internal fun cleanRecapTitle(title: String, artist: String): String {
    var s = title.trim()
    val parts = s.split(Regex("\\s+[-–—]\\s+"), limit = 2)
    // чужой префикс срезаем, только если «артист» похож на логин загрузчика (ati_hell)
    if (parts.size == 2 && (parts[0].equals(artist.trim(), ignoreCase = true) || '_' in artist)) s = parts[1]
    return s.replace(Regex("\\s*,(?!\\d)\\s*"), ", ").trim().ifBlank { title }
}

private val MONTHS = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")

private fun humanDay(iso: String, year: Int): String = runCatching {
    val d = java.time.LocalDate.parse(iso)
    "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}" + if (d.year != year) " ${d.year}" else ""
}.getOrDefault(iso)

@Composable
private fun Backdrop(bmp: Bitmap, plain: Boolean) {
    val small = remember(bmp) { Bitmap.createScaledBitmap(bmp, 24, 24, true).asImageBitmap() }
    val tone = remember(bmp) { CoverColor.dominant(bmp).let { if (it == 0) Neon else Color(it) } }
    val color by animateColorAsState(tone, tween(700), label = "tone")
    val breath by rememberInfiniteTransition(label = "p").animateFloat(0f, 1f, infiniteRepeatable(tween(9000), RepeatMode.Reverse), label = "t")
    val grain = remember { ShaderBrush(ImageShader(noiseTile().asImageBitmap(), TileMode.Repeated, TileMode.Repeated)) }
    Box(Modifier.fillMaxSize().background(Base)) {
        if (!plain) Image(small, null, Modifier.fillMaxSize().alpha(0.4f), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low)
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            fun aura(c: Color, x: Float, y: Float, r: Float) =
                drawCircle(Brush.radialGradient(listOf(c, Color.Transparent), Offset(x, y), r), r, Offset(x, y))
            aura(color.copy(alpha = 0.40f), w * (0.8f - 0.2f * breath), h * 0.18f, w * (0.9f + 0.15f * breath))
            aura(Color(0xFF7C5CFF).copy(alpha = 0.22f), w * 0.1f, h * (0.6f + 0.08f * breath), w * 0.9f)
            aura(Neon.copy(alpha = 0.14f), w * 0.85f, h * 0.9f, w * (0.8f - 0.1f * breath))
            drawRect(Brush.verticalGradient(listOf(Color(0x66000000), Color(0x22000000), Color(0xCC000000))))
            drawRect(grain, alpha = 0.035f)
        }
    }
}

private fun noiseTile(): Bitmap {
    val r = java.util.Random(7)
    val px = IntArray(128 * 128) { val v = r.nextInt(256); android.graphics.Color.rgb(v, v, v) }
    return Bitmap.createBitmap(px, 128, 128, Bitmap.Config.ARGB_8888)
}

@Composable
private fun Art(bmp: Bitmap, modifier: Modifier, corner: Int = 16) {
    val shape = RoundedCornerShape(corner.dp)
    Image(bmp.asImageBitmap(), null, modifier.clip(shape).border(1.dp, Color(0x33FFFFFF), shape), contentScale = ContentScale.Crop)
}

@Composable
private fun Big(text: String, size: Int) = Text(
    text, color = Color.White, fontSize = (if (text.length > 28) size * 3 / 4 else size).sp, lineHeight = (size * 1.1f).sp,
    fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis
)

@Composable
private fun Note(text: String) = Text(text, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, textAlign = TextAlign.Center)

@Composable
private fun CountUp(value: Int, size: Int, prefix: String = "") {
    val a = remember { Animatable(0f) }
    LaunchedEffect(value) { a.animateTo(value.toFloat(), tween(1400)) }
    Text(
        prefix + a.value.toInt(), fontSize = size.sp, fontWeight = FontWeight.Black, maxLines = 1,
        style = TextStyle(brush = Brush.horizontalGradient(listOf(Neon, Color(0xFFB59CFF))))
    )
}

private fun Modifier.glass(corner: Int = 18) = clip(RoundedCornerShape(corner.dp))
    .background(Color(0x99111519)).border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(corner.dp))

@Composable
private fun Chip(text: String) = Text(text, color = Neon, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.glass(50).padding(horizontal = 14.dp, vertical = 7.dp))

@Composable
private fun Bar(share: Float, modifier: Modifier, height: Int) {
    Box(modifier.height(height.dp).clip(RoundedCornerShape(50)).background(Color(0x2EFFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(Brush.horizontalGradient(listOf(Neon, Color.White))))
    }
}

@Composable
private fun Line(place: Int, bmp: Bitmap, title: String, sub: String, share: Float) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(place * 110L)
        appear.animateTo(1f, tween(500))
    }
    val first = place == 0
    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer { alpha = appear.value; translationY = (1f - appear.value) * 40f }
            .clip(RoundedCornerShape(18.dp))
            .background(if (first) Neon.copy(alpha = 0.13f) else Color(0x80111519))
            .padding(if (first) 12.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("%02d".format(place + 1), color = if (first) Neon else Color(0xB3FFFFFF), fontWeight = FontWeight.Black, fontSize = if (first) 22.sp else 17.sp)
        Spacer(Modifier.width(10.dp))
        Art(bmp, Modifier.size(if (first) 60.dp else 48.dp), 12)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Color(0x99FFFFFF), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Bar(share * appear.value, Modifier.fillMaxWidth(), 3)
        }
    }
}

@Composable
private fun Stats(d: YearRecap, liked: Int) {
    Chip("ЦИФРЫ ГОДА")
    val minutes = d.totalMinutes > 0
    CountUp(if (minutes) d.totalMinutes else d.totalPlays, 76, if (minutes && d.minutesApprox) "≈" else "")
    Note(if (!minutes) "прослушиваний" else "минут музыки" + if (d.totalMinutes >= 120) " · это ${if (d.minutesApprox) "≈" else ""}${d.totalMinutes / 60} ч" else "")
    val tiles = listOfNotNull(
        Triple(Icons.Rounded.PlayArrow, "${d.totalPlays}", "прослушиваний"),
        Triple(Icons.Rounded.DateRange, "${d.activeDays}", "дней с музыкой").takeIf { d.activeDays > 0 },
        Triple(Icons.Rounded.Star, "${d.bestStreak}", "дней подряд").takeIf { d.bestStreak > 0 },
        Triple(Icons.Rounded.Notifications, "${d.nightPlays * 100 / d.totalPlays.coerceAtLeast(1)}%", "ночью, 00–05"),
        Triple(Icons.Rounded.Favorite, "$liked", "в «Мне нравится»").takeIf { liked > 0 },
        d.peakDay?.let { Triple(Icons.Rounded.DateRange, humanDay(it, d.year), "пик: ${d.peakPlays}") },
        d.newArtists?.let { Triple(Icons.Rounded.Person, "${it.size}", "новых артистов") }
    )
    tiles.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (icon, value, label) ->
                Column(Modifier.weight(1f).glass().padding(12.dp)) {
                    Icon(icon, null, tint = Neon, modifier = Modifier.size(20.dp))
                    Text(value, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 1)
                    Note(label)
                }
            }
        }
    }
    d.source?.let {
        Column(Modifier.fillMaxWidth().glass().padding(14.dp)) {
            Note("Чаще всего")
            Text(it, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
        }
    }
    if (d.isEstimated || d.minutesApprox) Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Info, null, tint = Color.White.copy(alpha = 0.45f), modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Text(if (d.minutesApprox) "≈ минуты оценены по средней длине трека" else "часть данных из прошлых версий", color = Color.White.copy(alpha = 0.45f), fontSize = 10.sp, maxLines = 1)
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
    Column(Modifier.fillMaxSize().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val width = minOf(maxWidth, maxHeight * (9f / 16f))
            poster?.let { Art(it, Modifier.size(width, width * (16f / 9f)), 18) } ?: CircularProgressIndicator(color = Neon)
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

/** Постер 1080×1920. Тема: 0 — обложка, 1 — неон, 2 — обсидиан. Поля сверху и снизу под интерфейс сторис. */
private fun drawPoster(d: YearRecap, theme: Int, covers: List<Bitmap>, faces: List<Bitmap>): Bitmap {
    val out = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(out)
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val hero = covers.firstOrNull() ?: faces.firstOrNull()
    val white = -1
    val accent = when (theme) {
        0 -> hero?.let { CoverColor.dominant(it) }?.takeIf { it != 0 } ?: 0xFFFF9D6C.toInt()
        1 -> 0xFF39F5C0.toInt()
        else -> 0xFFD6CFC2.toInt()
    }
    val serif = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    val face = if (theme == 2) serif else Typeface.DEFAULT_BOLD

    fun glow(x: Float, y: Float, r: Float, color: Int) {
        p.color = white
        p.shader = RadialGradient(x, y, r, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 1080f, 1920f, p)
        p.shader = null
    }
    fun paintText(s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT) {
        p.typeface = face
        p.textSize = size
        p.color = color
        p.textAlign = align
        c.drawText(s, x, y, p)
    }

    c.drawColor(if (theme == 1) 0xFF06080B.toInt() else 0xFF090A0D.toInt())
    when (theme) {
        0 -> {
            if (hero != null) {
                p.color = white
                p.alpha = 190
                c.drawBitmap(Bitmap.createScaledBitmap(hero, 18, 32, true), null, RectF(0f, 0f, 1080f, 1920f), p)
                p.alpha = 255
            }
            glow(900f, 250f, 900f, (accent and 0x00FFFFFF) or 0x88000000.toInt())
            glow(100f, 1300f, 800f, (accent and 0x00FFFFFF) or 0x55000000)
            c.drawColor(0x66000000)
        }
        1 -> {
            glow(0f, 200f, 1100f, 0x8839F5C0.toInt())
            glow(1080f, 1500f, 1100f, 0x887C3AED.toInt())
            p.style = Paint.Style.STROKE
            p.strokeWidth = 3f
            paintText("${d.year}", 540f, 560f, 440f, 0x44FFFFFF, Paint.Align.CENTER)
            p.style = Paint.Style.FILL
        }
        else -> {
            p.color = white
            p.alpha = 10
            p.shader = BitmapShader(noiseTile(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            c.drawRect(0f, 0f, 1080f, 1920f, p)
            p.shader = null
            p.alpha = 255
        }
    }

    fun image(b: Bitmap, r: RectF, radius: Float, bias: Float = 0f) {
        val side = minOf(b.width, b.height)
        val shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val m = Matrix()
        m.setTranslate(-(b.width - side) / 2f, -(b.height - side) / 2f * (1f + bias))
        m.postScale(r.width() / side, r.height() / side)
        m.postTranslate(r.left, r.top)
        shader.setLocalMatrix(m)
        p.color = white
        p.shader = shader
        c.drawRoundRect(r, radius, radius, p)
        p.shader = null
    }

    paintText("birfort · ИТОГИ ${d.year}", 76f, 190f, 52f, accent)
    paintText("Твой год в музыке", 76f, 262f, 58f, white)
    if (hero != null) {
        val big = RectF(250f, 310f, 830f, 890f)
        if (theme != 2) glow(540f, 600f, 520f, (accent and 0x00FFFFFF) or 0x66000000)
        image(hero, big, if (theme == 2) 6f else 44f)
    }

    /** Название целиком: уменьшаем кегль, затем переносим по словам на две строки. */
    fun label(s: String, x: Float, y: Float, max: Float) {
        p.typeface = face
        var size = 30f
        var lines: List<String>
        while (true) {
            p.textSize = size
            val rows = mutableListOf<String>()
            s.split(' ').forEach { word ->
                val joined = if (rows.isEmpty()) word else rows.last() + " " + word
                if (rows.isNotEmpty() && p.measureText(joined) <= max) rows[rows.lastIndex] = joined else rows.add(word)
            }
            lines = rows
            if ((rows.size <= 2 && rows.all { p.measureText(it) <= max }) || size <= 14f) break
            size -= 2f
        }
        val shown = lines.take(2)
        shown.forEachIndexed { i, line ->
            paintText(line, x, y + (if (shown.size == 1) 0f else (i - 0.5f) * size * 1.1f), size, white)
        }
    }
    fun column(head: String, x: Float, names: List<String>, pics: List<Bitmap>, people: Boolean) {
        if (names.isEmpty()) return
        paintText(head, x, 965f, 34f, accent)
        names.take(5).forEachIndexed { i, name ->
            val y = 1000f + i * 104f
            paintText("0${i + 1}", x, y + 52f, 32f, accent)
            image(pics[i], RectF(x + 50f, y, x + 130f, y + 80f), if (people) 40f else 14f, if (people) -0.35f else 0f)
            label(name, x + 146f, y + 51f, 318f)
            if (theme == 2) {
                p.color = 0x22FFFFFF
                c.drawRect(x, y + 92f, x + 464f, y + 93f, p)
            }
        }
    }
    column("ТОП-5 ТРЕКОВ", 56f, d.tracks.map { cleanRecapTitle(it.title, it.artist) }, covers, false)
    column("ТОП-5 АРТИСТОВ", 560f, d.artists.map { it.first }, faces, true)

    val approx = if (d.minutesApprox) "≈" else ""
    val tiles = listOf(
        (if (d.totalMinutes > 0) "$approx${d.totalMinutes}" else "—") to "минут",
        "${d.totalPlays}" to "прослушиваний",
        "${d.activeDays}" to "дней с музыкой"
    )
    tiles.forEachIndexed { i, (value, caption) ->
        val x = 56f + i * 328f
        p.color = if (theme == 2) accent else 0x1FFFFFFF
        if (theme == 2) c.drawRect(x, 1580f, x + 312f, 1582f, p)
        else c.drawRoundRect(RectF(x, 1570f, x + 312f, 1730f), 32f, 32f, p)
        paintText(value, x + 156f, 1650f, 60f, white, Paint.Align.CENTER)
        paintText(caption, x + 156f, 1702f, 28f, 0xB3FFFFFF.toInt(), Paint.Align.CENTER)
    }
    return out
}
