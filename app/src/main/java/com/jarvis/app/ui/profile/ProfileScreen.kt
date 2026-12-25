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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AlternateEmail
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.widget.Toast
import com.jarvis.app.cloud.CloudBridge
import com.jarvis.app.cloud.Tier
import com.jarvis.app.cloud.currentTier
import com.jarvis.app.island.Entitlements
import com.jarvis.app.ui.auth.JarvisAuthScreen
import com.jarvis.app.ui.dotify.FameBottomSheet
import com.jarvis.app.ui.dotify.FameCipherEngine
import com.jarvis.app.ui.dotify.FameProgressPill
import com.jarvis.app.ui.fmtLeft
import com.jarvis.app.ui.rememberNow
import com.jarvis.app.v101.JarvisV101
import kotlinx.coroutines.launch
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
private val Muted = ProfileMuted
private val Hairline = ProfileHairline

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

// ───────────────────────────── состояние полноэкранного редактора ─────────────────────────────

/**
 * Глобальная навигация редактора профиля. Сам [EditProfileScreen] рисуется на верхнем уровне корневого Box
 * (JarvisUi) поверх вкладок, мини-плеера и нижней панели, поэтому флаг живёт вне ProfileHost.
 */
object ProfileEditNav {
    var open by mutableStateOf(false)

    /** Растёт после сохранения: ProfileHost по нему перечитывает ProfileState. */
    var version by mutableIntStateOf(0)
}

// ───────────────────────────── хост с навигацией ─────────────────────────────

/**
 * Единый профиль. [onNavigate] вызывается с id раздела («equip», «library», «orbits», «taste»):
 * вернуть true, если приложение само открыло экран; иначе показывается страница-заглушка раздела.
 * «Изменить» открывает полноэкранный редактор через [ProfileEditNav].
 */
@Composable
fun ProfileHost(
    modifier: Modifier = Modifier,
    onNavigate: (String) -> Boolean = { false }
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cloud by Cloud.state.collectAsState()
    val v101User by JarvisV101.cloud.currentUser.collectAsState()
    val now = rememberNow()
    var tick by remember { mutableIntStateOf(0) }
    val editVersion = ProfileEditNav.version
    val me = cloud.me
    val xpRevision by XpStore.revision.collectAsState()
    val fameRevision by FameCipherEngine.revision.collectAsState()
    val state = remember(me, editVersion, v101User, tick, xpRevision, fameRevision) { ProfileStore.load(ctx, me) }
    var route by rememberSaveable { mutableStateOf<String?>(null) }
    var showAuthDialog by remember { mutableStateOf(false) }
    var showFame by remember { mutableStateOf(false) }
    var showPromo by remember { mutableStateOf(false) }
    if (showPromo) com.jarvis.app.ui.PromoRedeemDialog(state.accent) { showPromo = false; tick++ }

    DisposableEffect(state.backgroundUri) {
        ProfileBackdrop.uri.value = state.backgroundUri
        onDispose { ProfileBackdrop.uri.value = null }
    }
    BackHandler(enabled = route != null) { route = null }

    fun open(id: String) {
        if (!onNavigate(id)) route = id
    }

    // аккаунт: email + тариф. Тариф берём старший из облачного и локального Entitlements.
    val email = remember(me?.userId, now / 2000L, tick) { runCatching { CloudBridge.currentEmail() }.getOrNull() }
    val localTier by Entitlements.tierFlow.collectAsState()
    val cloudTier = me?.currentTier(now) ?: Tier.FREE
    val shownTier = if (localTier.atLeast(cloudTier)) localTier else cloudTier
    val tierNote = when {
        me?.isRoot == true -> "бессрочно"
        me == null && shownTier != Tier.FREE -> "локальный доступ"
        me == null || shownTier == Tier.FREE -> ""
        me.tierExpiresAt <= 0 || cloudTier == Tier.FREE -> "бессрочно"
        else -> "осталось " + fmtLeft(me.tierExpiresAt - now)
    }
    val account = AccountUi(
        email = email,
        isRoot = me?.isRoot == true,
        tier = shownTier.label,
        tierNote = tierNote,
        isBanned = me?.isBanned == true
    )

    // Фейм: прогресс достижений и получение наград (раньше жили в дублирующем блоке «Темы · ОТА»)
    val ach = remember(now / 5000L, tick) { FameCipherEngine.loadAchievements(ctx) }
    val localGems = remember(now / 5000L, tick) { FameCipherEngine.getGems(ctx) }
    val claimList = remember(ach) { FameCipherEngine.claimable(ach) }

    val current = route
    if (current == null) {
        ProfileScreen(
            state = state,
            account = account,
            onEdit = { ProfileEditNav.open = true },
            onOpenSection = { open(it.id) },
            onSwitchAccount = { showAuthDialog = true },
            onSignOut = {
                CloudBridge.signOut()
                tick++
                Toast.makeText(ctx, "Вы вышли из аккаунта", Toast.LENGTH_SHORT).show()
            },
            modifier = modifier,
            drawBackground = false,
            progressExtra = {
              androidx.compose.foundation.layout.Column {
                androidx.compose.material3.TextButton(onClick = { showPromo = true }) {
                    androidx.compose.material3.Text("🎁 Ввести промокод", color = state.accent)
                }
                FameProgressPill(
                    level = state.level,
                    activeAchievement = FameCipherEngine.getActiveTarget(ach),
                    onClick = { showFame = true },
                    claimable = claimList.firstOrNull(),
                    claimableCount = claimList.size,
                    onClaim = {
                        val first = claimList.firstOrNull()
                        if (first != null) {
                            val res = FameCipherEngine.claim(ctx, first.id)
                            if (res != null) {
                                Toast.makeText(ctx, "+${res.gems} 💎 · ${res.rewardLabel}", Toast.LENGTH_SHORT).show()
                                tick++
                            }
                        }
                    }
                )
                com.jarvis.app.ui.dotify.YearRecapEntryCard(state.accent)
              }
            }
        )
    } else {
        val title = ProfileSection.entries.firstOrNull { it.id == current }?.title ?: "Раздел"
        ProfileStubPage(title = title, accent = state.accent, onBack = { route = null }, modifier = modifier)
    }

    if (showAuthDialog) {
        val cloudManager = remember { CloudBridge.manager() }
        Dialog(
            onDismissRequest = { showAuthDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            JarvisAuthScreen(
                onLogin = { mail, password -> cloudManager.signInWithEmail(mail, password) },
                onRegister = { mail, password, username -> cloudManager.signUpWithEmail(mail, password, username) },
                onDismiss = { showAuthDialog = false },
                onSuccess = { uid ->
                    showAuthDialog = false
                    tick++
                    scope.launch {
                        CloudBridge.onAuthenticated(uid)
                        tick++
                    }
                }
            )
        }
    }

    if (showFame) {
        val lvl = state.level.coerceAtLeast(1)
        FameBottomSheet(
            level = lvl,
            currentXp = state.xp,
            nextLevelXp = state.xpToNext,
            achievements = ach,
            gemsBalance = localGems,
            onSwitchTargetFor20Gems = {
                if (FameCipherEngine.switchTargetPaid(ctx) != null) tick++
            },
            onDismiss = { showFame = false },
            nickname = state.name,
            onChanged = { tick++ }
        )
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
            Modifier.fillMaxWidth().glassPanel(accent, RoundedCornerShape(22.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Раздел «$title»", color = accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("Этот экран подключается на следующем этапе обновления.", color = Muted, fontSize = 14.sp)
        }
    }
}

// ───────────────────────────── единый экран профиля ─────────────────────────────

@Composable
fun ProfileScreen(
    state: ProfileState,
    account: AccountUi,
    onEdit: () -> Unit,
    onOpenSection: (ProfileSection) -> Unit,
    onSwitchAccount: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    drawBackground: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 56.dp),
    progressExtra: @Composable () -> Unit = {}
) {
    Box(modifier.fillMaxSize()) {
        if (drawBackground) ProfileBackdropImage(state.backgroundUri, Modifier.fillMaxSize())
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "card") { ProfileCard(state, onEdit) }
            item(key = "stats") { StatsCard(state) }
            item(key = "extra") { progressExtra() }
            item(key = "sections") { SectionsCard(state.accent, onOpenSection) }
            item(key = "account") { AccountCard(state.accent, account, onSwitchAccount, onSignOut) }
        }
    }
}

@Composable
internal fun ProfileCard(state: ProfileState, onEdit: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Column(Modifier.fillMaxWidth().glassPanel(state.accent, shape)) {
        if (state.headerStyle == HeaderStyle.ON_BANNER) {
            OnBannerHeader(state)
        } else {
            BannerHeader(state)
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BioBlock(state)
            if (state.links.isNotEmpty()) LinksRow(state)
            if (state.showcase.any { !it.isEmpty }) ShowcaseRow(state)
            EditButton(state.accent, onEdit)
        }
    }
}

/** Баннер сверху (без картинки — неоновый градиент), аватар наезжает на его нижний край. Стили: аватар / большой / по центру. */
@Composable
private fun BannerHeader(state: ProfileState) {
    val banner by rememberRemoteBitmap(state.bannerUri, 1200)
    val accent = state.accent
    val centered = state.headerStyle == HeaderStyle.CENTERED
    val avatarSize = if (state.headerStyle == HeaderStyle.LARGE) 112.dp else 88.dp
    val bannerH = 116.dp
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(bannerH)
                .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.75f), Color(0xFF2A1730), Color(0xFF121015))))
        ) {
            val b = banner
            if (b != null) {
                val img = remember(b) { b.asImageBitmap() }
                Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.45f)))
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = bannerH - avatarSize / 2),
            horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Avatar(state, avatarSize)
            NameRow(state, if (state.headerStyle == HeaderStyle.LARGE) 32.sp else 26.sp, if (centered) Arrangement.Center else Arrangement.Start, maxLines = 2)
            InfoLines(state, if (centered) Arrangement.Center else Arrangement.Start)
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
                .background(Brush.verticalGradient(0.30f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f)))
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

/** Аватар с неоновой обводкой. Эффект рамки: неон (свечение), пульс, вращение или без эффекта. */
@Composable
internal fun Avatar(state: ProfileState, size: Dp, modifier: Modifier = Modifier) {
    val bmp by rememberRemoteBitmap(state.avatarUri, 400)
    val accent = state.accent
    val effect = state.frameEffect
    val fx = rememberInfiniteTransition(label = "avatarFx")
    val pulse by fx.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Reverse),
        label = "avatarPulse"
    )
    val spin by fx.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart),
        label = "avatarSpin"
    )
    Box(
        modifier
            .size(size)
            .drawBehind {
                val r = this.size.minDimension / 2f
                when (effect) {
                    FrameEffect.NONE -> Unit
                    FrameEffect.NEON -> {
                        val rr = r * 1.5f
                        drawCircle(
                            brush = Brush.radialGradient(colors = listOf(accent.copy(alpha = 0.50f), Color.Transparent), center = center, radius = rr),
                            radius = rr,
                            center = center
                        )
                    }
                    FrameEffect.PULSE -> {
                        val rr = r * (1.25f + 0.35f * pulse)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(accent.copy(alpha = 0.60f * (1.1f - pulse)), Color.Transparent),
                                center = center,
                                radius = rr
                            ),
                            radius = rr,
                            center = center
                        )
                    }
                    FrameEffect.ROTATE -> {
                        val rr = r * 1.35f
                        drawCircle(
                            brush = Brush.radialGradient(colors = listOf(accent.copy(alpha = 0.30f), Color.Transparent), center = center, radius = rr),
                            radius = rr,
                            center = center
                        )
                        val stroke = 3.dp.toPx()
                        rotate(spin, pivot = center) {
                            drawCircle(
                                brush = Brush.sweepGradient(listOf(accent, Color.Transparent, accent.copy(alpha = 0.4f), accent), center = center),
                                radius = r - stroke / 2f,
                                center = center,
                                style = Stroke(stroke)
                            )
                        }
                    }
                }
            }
            .then(
                if (effect == FrameEffect.ROTATE) Modifier
                else Modifier.border(2.5.dp, Brush.sweepGradient(listOf(accent, accent.copy(alpha = 0.35f), accent)), CircleShape)
            )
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
internal fun TagPill(text: String, accent: Color) {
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
            .background(Brush.horizontalGradient(listOf(accent, accent.copy(alpha = 0.78f))))
            .clickable(onClick = onEdit),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Edit, null, tint = fg, modifier = Modifier.size(20.dp))
            Text("Изменить", color = fg, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ───────────────────────────── прогресс и статистика ─────────────────────────────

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

private fun daysWord(n: Int): String {
    val m100 = n % 100
    val m10 = n % 10
    return when {
        m100 in 11..14 -> "дней подряд"
        m10 == 1 -> "день подряд"
        m10 in 2..4 -> "дня подряд"
        else -> "дней подряд"
    }
}

@Composable
private fun StatsCard(state: ProfileState) {
    val accent = state.accent
    val frac by animateFloatAsState(state.progress, tween(700), label = "xpProgress")
    Column(
        Modifier.fillMaxWidth().glassPanel(accent, RoundedCornerShape(24.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
                    Text("${state.xp} / ${state.xpToNext} XP", color = Muted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f))) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(frac)
                            .clip(RoundedCornerShape(50))
                            .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.45f), accent, androidx.compose.ui.graphics.lerp(accent, Color.White, 0.35f))))
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatChip("🎧", "${state.tracksCount}", tracksWord(state.tracksCount), accent, Modifier.weight(1f))
            StatChip("💎", "${state.crystals}", "кристаллов", accent, Modifier.weight(1f))
            StatChip("🔥", "${state.streakDays}", daysWord(state.streakDays), accent, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatChip(icon: String, value: String, label: String, accent: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, accent.copy(alpha = 0.22f), shape)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(icon, fontSize = 16.sp)
        Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ───────────────────────────── быстрые разделы ─────────────────────────────

@Composable
private fun SectionsCard(accent: Color, onOpen: (ProfileSection) -> Unit) {
    Column(Modifier.fillMaxWidth().glassPanel(accent, RoundedCornerShape(24.dp))) {
        val items = ProfileSection.entries
        items.forEachIndexed { i, section ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(section) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(section.icon, null, tint = accent, modifier = Modifier.size(21.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(section.title, color = Color.White, fontSize = 16.sp, maxLines = 1)
                    Text(section.subtitle, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = Muted, modifier = Modifier.size(22.dp))
            }
            if (i < items.lastIndex) {
                Box(Modifier.fillMaxWidth().padding(start = 66.dp).height(1.dp).background(Hairline))
            }
        }
    }
}

// ───────────────────────────── компактная карточка аккаунта ─────────────────────────────

@Composable
private fun AccountCard(accent: Color, account: AccountUi, onSwitch: () -> Unit, onSignOut: () -> Unit) {
    val danger = Color(0xFFFB7185)
    val tierColor = when (account.tier) {
        "APEX" -> accent
        "CORE" -> Color(0xFF2EE6D0)
        else -> Muted
    }
    Column(
        Modifier.fillMaxWidth().glassPanel(accent, RoundedCornerShape(22.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.AlternateEmail, null, tint = accent, modifier = Modifier.size(18.dp))
            Text(
                account.email ?: "Локальный профиль",
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (account.isRoot) StatusBadge("ROOT", Color(0xFFFFD23F))
            StatusBadge(account.tier, tierColor)
            if (account.tierNote.isNotBlank()) StatusBadge(account.tierNote, Muted, mono = false)
            if (account.isBanned) StatusBadge("БАН", danger)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AccountButton("Сменить аккаунт", accent, Modifier.weight(1f)) { onSwitch() }
            AccountButton("Выйти", danger, Modifier.weight(0.8f), logout = true) { onSignOut() }
        }
    }
}

@Composable
private fun StatusBadge(text: String, color: Color, mono: Boolean = true) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            maxLines = 1
        )
    }
}

@Composable
private fun AccountButton(text: String, color: Color, modifier: Modifier, logout: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .height(40.dp)
            .clip(shape)
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.42f), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                if (logout) Icons.AutoMirrored.Rounded.Logout else Icons.AutoMirrored.Rounded.Login,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(16.dp)
            )
            Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}
