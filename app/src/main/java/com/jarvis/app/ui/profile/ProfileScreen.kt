package com.jarvis.app.ui.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.cloud.Cloud
import com.jarvis.app.ui.dotify.rememberTrackArtwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.net.URL
import kotlin.math.max

private val CardBg = Color(0xFF1B181F)
private val Muted = Color(0xFF9A93A3)
private val Hairline = Color.White.copy(alpha = 0.08f)

// ───────────────────────────── загрузка изображений ─────────────────────────────

private val bitmapCache = object : LruCache<String, Bitmap>(24 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
}

private fun openStream(ctx: Context, src: String): InputStream? = try {
    when {
        src.startsWith("http://") || src.startsWith("https://") ->
            URL(src).openConnection().apply { connectTimeout = 8000; readTimeout = 8000 }.getInputStream()
        src.startsWith("content://") || src.startsWith("file://") || src.startsWith("android.resource://") ->
            ctx.contentResolver.openInputStream(Uri.parse(src))
        else -> File(src).takeIf { it.exists() }?.inputStream()
    }
} catch (_: Exception) {
    null
}

private fun decodeBitmap(ctx: Context, src: String, maxPx: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openStream(ctx, src)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        null
    } else {
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxPx * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        openStream(ctx, src)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
} catch (_: Throwable) {
    null
}

@Composable
internal fun rememberRemoteBitmap(source: String?, maxPx: Int): State<Bitmap?> {
    val ctx = LocalContext.current.applicationContext
    return produceState<Bitmap?>(
        initialValue = source?.let { bitmapCache.get("$it@$maxPx") },
        key1 = source,
        key2 = maxPx
    ) {
        value = if (source.isNullOrBlank()) {
            null
        } else {
            val key = "$source@$maxPx"
            bitmapCache.get(key) ?: withContext(Dispatchers.IO) { decodeBitmap(ctx, source, maxPx) }
                ?.also { bitmapCache.put(key, it) }
        }
    }
}

// ───────────────────────────── фон профиля ─────────────────────────────

/** Глобальный источник фона профиля: ProfileHost публикует сюда uri, JarvisUi рисует его на весь экран. */
object ProfileBackdrop {
    val uri = MutableStateFlow<String?>(null)
}

/** Кастомное фоновое изображение + лёгкое затемнение для читаемости карточек. */
@Composable
fun ProfileBackdropImage(uri: String?, modifier: Modifier = Modifier) {
    val bmp by rememberRemoteBitmap(uri, 1600)
    val b = bmp ?: return
    val img = remember(b) { b.asImageBitmap() }
    Box(modifier) {
        Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.74f))))
        )
    }
}

/** Слой для корня приложения: показывает фон профиля на весь экран, пока открыт профиль. */
@Composable
fun ProfileBackdropLayer(modifier: Modifier = Modifier) {
    val uri by ProfileBackdrop.uri.collectAsState()
    if (!uri.isNullOrBlank()) ProfileBackdropImage(uri, modifier)
}

// ───────────────────────────── хост с навигацией ─────────────────────────────

/**
 * Профиль + простая навигация. [onNavigate] вызывается с id раздела («edit», «security», «taste» …):
 * вернуть true, если приложение само открыло экран; иначе показывается страница-заглушка раздела.
 */
@Composable
fun ProfileHost(
    modifier: Modifier = Modifier,
    onNavigate: (String) -> Boolean = { false }
) {
    val ctx = LocalContext.current
    val cloud by Cloud.state.collectAsState()
    var version by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val state = remember(cloud.me, version) { ProfileStore.load(ctx, cloud.me) }
    var route by rememberSaveable { mutableStateOf<String?>(null) }

    DisposableEffect(state.backgroundUri) {
        ProfileBackdrop.uri.value = state.backgroundUri
        onDispose { ProfileBackdrop.uri.value = null }
    }
    BackHandler(enabled = route != null) { route = null }

    fun open(id: String) {
        if (!onNavigate(id)) route = id
    }

    val current = route
    if (current == "edit") {
        EditProfileScreen(
            onClose = { route = null },
            onSaved = { version++ },
            modifier = modifier
        )
    } else if (current == null) {
        ProfileScreen(
            state = state,
            onEdit = { open("edit") },
            onOpenSection = { open(it.id) },
            modifier = modifier,
            drawBackground = false
        )
    } else {
        val title = if (current == "edit") "Редактирование профиля"
        else ProfileSection.entries.firstOrNull { it.id == current }?.title ?: "Раздел"
        ProfileStubPage(title = title, accent = state.accent, onBack = { route = null }, modifier = modifier)
    }
}

@Composable
private fun ProfileStubPage(title: String, accent: Color, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
            }
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(CardBg.copy(alpha = 0.90f))
                .border(1.dp, Hairline, RoundedCornerShape(22.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Раздел «$title»", color = accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("Этот экран подключается на следующем этапе обновления.", color = Muted, fontSize = 14.sp)
        }
    }
}

// ───────────────────────────── экран профиля ─────────────────────────────

@Composable
fun ProfileScreen(
    state: ProfileState,
    onEdit: () -> Unit,
    onOpenSection: (ProfileSection) -> Unit,
    modifier: Modifier = Modifier,
    drawBackground: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp)
) {
    Box(modifier.fillMaxSize()) {
        if (drawBackground) ProfileBackdropImage(state.backgroundUri, Modifier.fillMaxSize())
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { ProfileCard(state, onEdit) }
            item { ProgressPlaque(state) }
            item { SettingsGroup(state.accent, onOpenSection) }
        }
    }
}

@Composable
internal fun ProfileCard(state: ProfileState, onEdit: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CardBg.copy(alpha = 0.90f))
            .border(1.dp, Hairline, shape)
    ) {
        when (state.headerStyle) {
            HeaderStyle.AVATAR -> AvatarHeader(state)
            HeaderStyle.LARGE -> LargeHeader(state)
            HeaderStyle.ON_BANNER -> OnBannerHeader(state)
            HeaderStyle.CENTERED -> CenteredHeader(state)
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BioBlock(state)
            if (state.links.isNotEmpty()) LinksRow(state)
            if (state.showcase.any { !it.isEmpty }) ShowcaseRow(state)
            EditButton(state.accent, onEdit)
        }
    }
}

/** «С аватаром»: аватар слева, инфо справа. */
@Composable
private fun AvatarHeader(state: ProfileState) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Avatar(state, 88.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NameRow(state, 26.sp, Arrangement.Start)
            InfoLines(state, Arrangement.Start)
        }
    }
}

/** «Большой»: увеличенный аватар и крупный ник. */
@Composable
private fun LargeHeader(state: ProfileState) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Avatar(state, 124.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NameRow(state, 36.sp, Arrangement.Start, maxLines = 2)
            InfoLines(state, Arrangement.Start)
        }
    }
}

/** «На баннере»: аватар и текст наложены поверх баннера (без баннера — акцентный градиент). */
@Composable
private fun OnBannerHeader(state: ProfileState) {
    val banner by rememberRemoteBitmap(state.bannerUri, 1200)
    val accent = state.accent
    Box(Modifier.fillMaxWidth().height(236.dp)) {
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.75f), Color(0xFF2A1730), Color(0xFF121015))))
        ) {
            val b = banner
            if (b != null) {
                val img = remember(b) { b.asImageBitmap() }
                Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.30f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.82f)
                    )
                )
        )
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Avatar(state, 92.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                NameRow(state, 28.sp, Arrangement.Start)
                InfoLines(state, Arrangement.Start)
            }
        }
    }
}

@Composable
private fun CenteredHeader(state: ProfileState) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Avatar(state, 104.dp)
        Spacer(Modifier.height(4.dp))
        NameRow(state, 28.sp, Arrangement.Center)
        InfoLines(state, Arrangement.Center)
    }
}

@Composable
private fun Avatar(state: ProfileState, size: Dp) {
    val bmp by rememberRemoteBitmap(state.avatarUri, 400)
    val accent = state.accent
    Box(
        Modifier
            .size(size)
            .border(2.5.dp, Brush.sweepGradient(listOf(accent, accent.copy(alpha = 0.35f), accent)), CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.9f), accent.copy(alpha = 0.4f)))),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) {
            val img = remember(b) { b.asImageBitmap() }
            Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            val initial = state.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "B"
            Text(
                initial,
                color = if (accent.luminance() > 0.5f) Color(0xFF121015) else Color.White,
                fontSize = (size.value * 0.38f).sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun NameRow(state: ProfileState, size: TextUnit, arrangement: Arrangement.Horizontal, maxLines: Int = 1) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (arrangement == Arrangement.Center) Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(8.dp)
    ) {
        NickText(
            text = state.name,
            font = state.nickFont,
            effect = state.nickEffect,
            accent = state.accent,
            size = size,
            maxLines = maxLines,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (state.badge.isNotBlank()) TagPill(state.badge, state.accent)
    }
}

@Composable
private fun TagPill(text: String, accent: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.18f))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(text, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1)
    }
}

@Composable
private fun InfoLines(state: ProfileState, arrangement: Arrangement.Horizontal) {
    val centered = arrangement == Arrangement.Center
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (state.status.isNotBlank()) {
            Text(state.status, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val idPart = if (state.publicId.isNotBlank()) "  ·  #${state.publicId}" else ""
        Text("@${state.username}$idPart", color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (state.registeredAt.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.CalendarToday, null, tint = Muted, modifier = Modifier.size(14.dp))
                Text(state.registeredAt, color = Muted, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun BioBlock(state: ProfileState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("О СЕБЕ", color = state.accent.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        if (state.bio.isBlank()) {
            Text("Расскажи о себе — нажми «Изменить»", color = Color.White.copy(alpha = 0.4f), fontSize = 15.sp)
        } else {
            Text(state.bio, color = Color.White.copy(alpha = 0.92f), fontSize = 15.sp, lineHeight = 21.sp)
        }
    }
}

private fun normalizeUrl(u: String): String =
    if (u.startsWith("http://") || u.startsWith("https://") || u.contains("://")) u else "https://$u"

@Composable
private fun LinksRow(state: ProfileState) {
    val uriHandler = LocalUriHandler.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.links.forEach { link ->
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.07f))
                    .border(1.dp, Hairline, RoundedCornerShape(50))
                    .clickable { runCatching { uriHandler.openUri(normalizeUrl(link.url)) } }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Rounded.Link, null, tint = state.accent, modifier = Modifier.size(15.dp))
                Text(link.title, color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

/** Закреплённые треки витрины: квадратные обложки. Свободные слоты остаются пустым местом, чтобы размер плиток не менялся. */
@Composable
private fun ShowcaseRow(state: ProfileState) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("ВИТРИНА", color = state.accent.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.showcase.take(SHOWCASE_SLOTS).forEach { slot ->
                if (slot.isEmpty) {
                    Spacer(Modifier.weight(1f))
                } else {
                    ShowcaseCover(slot, state.accent, Modifier.weight(1f))
                }
            }
        }
    }
}

/** Квадратная плитка закреплённого трека: обложка (подгружается по исполнителю и названию), снизу название и исполнитель. */
@Composable
internal fun ShowcaseCover(slot: ShowcaseSlot, accent: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val cover = rememberTrackArtwork(slot.artist, slot.title)
    Box(
        modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.45f), accent.copy(alpha = 0.12f))))
            .border(1.dp, accent.copy(alpha = 0.45f), shape)
    ) {
        val c = cover
        if (c != null) {
            val img = remember(c) { c.asImageBitmap() }
            Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.align(Alignment.Center).size(30.dp))
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.80f))))
                .padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 6.dp)
        ) {
            Text(slot.title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (slot.artist.isNotBlank()) {
                Text(slot.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun EditButton(accent: Color, onEdit: () -> Unit) {
    val fg = if (accent.luminance() > 0.5f) Color(0xFF121015) else Color.White
    Box(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(accent)
            .clickable(onClick = onEdit),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Edit, null, tint = fg, modifier = Modifier.size(20.dp))
            Text("Изменить", color = fg, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ───────────────────────────── прогресс ─────────────────────────────

private fun tracksWord(n: Int): String {
    val m100 = n % 100
    val m10 = n % 10
    return when {
        m100 in 11..14 -> "треков"
        m10 == 1 -> "трек"
        m10 in 2..4 -> "трека"
        else -> "треков"
    }
}

@Composable
private fun ProgressPlaque(state: ProfileState) {
    val accent = state.accent
    val frac by animateFloatAsState(state.progress, tween(700), label = "xpProgress")
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CardBg.copy(alpha = 0.90f))
            .border(1.dp, Hairline, shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f))
                .border(1.5.dp, accent.copy(alpha = 0.75f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text("${state.level}", color = accent, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Уровень ${state.level}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("${state.tracksCount} ${tracksWord(state.tracksCount)}", color = Muted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.10f))) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(frac)
                        .clip(RoundedCornerShape(50))
                        .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.6f), accent)))
                )
            }
            Spacer(Modifier.height(6.dp))
            Text("${state.xp} / ${state.xpToNext} XP", color = Muted, fontSize = 11.sp)
        }
    }
}

// ───────────────────────────── настройки ─────────────────────────────

@Composable
private fun SettingsGroup(accent: Color, onOpen: (ProfileSection) -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CardBg.copy(alpha = 0.90f))
            .border(1.dp, Hairline, shape)
    ) {
        val items = ProfileSection.entries
        items.forEachIndexed { i, section ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(section) }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(section.icon, null, tint = accent, modifier = Modifier.size(21.dp))
                }
                Spacer(Modifier.width(14.dp))
                Text(section.title, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.ChevronRight, null, tint = Muted, modifier = Modifier.size(22.dp))
            }
            if (i < items.lastIndex) {
                Box(Modifier.fillMaxWidth().padding(start = 66.dp).height(1.dp).background(Hairline))
            }
        }
    }
}
