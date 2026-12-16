package com.jarvis.app.ui
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.GraphicEq
import com.jarvis.app.ui.catalog.MusicSearchScreen
import com.jarvis.app.ui.catalog.LibraryScreen
import com.jarvis.app.ui.catalog.HistoryScreen

import android.Manifest
import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.app.CrashInfo
import com.jarvis.app.R
import com.jarvis.app.data.UserPrefs
import com.jarvis.app.model.OrbMode
import com.jarvis.app.model.SettingsPage
import com.jarvis.app.model.Tab
import com.jarvis.app.cloud.currentTier
import com.jarvis.app.ui.dotify.DotifyNowPlayingSheet
import com.jarvis.app.ui.dotify.DynamicIslandMusicOverlay
import com.jarvis.app.ui.dotify.FameCipherEngine
import com.jarvis.app.ui.dotify.GlassCard
import com.jarvis.app.ui.dotify.GlassMiniPlayerPill
import androidx.compose.ui.zIndex
import com.jarvis.app.ui.profile.BoundBirfortMiniPlayer
import com.jarvis.app.ui.profile.EditProfileScreen
import com.jarvis.app.ui.profile.ProfileEditNav
import com.jarvis.app.ui.profile.ProfileBackdropLayer
import com.jarvis.app.ui.dotify.GestureAction
import com.jarvis.app.ui.dotify.GestureSurface
import com.jarvis.app.ui.dotify.dotifySwipe
import com.jarvis.app.ui.dotify.performGesture
import com.jarvis.app.ui.dotify.LiveGlassBackground
import com.jarvis.app.ui.dotify.MiniTransport
import com.jarvis.app.ui.dotify.SystemMediaBridge
import com.jarvis.app.ui.dotify.TasteStatsTracker
import com.jarvis.app.ui.dotify.ThemeController
import com.jarvis.app.ui.theme.J
import com.jarvis.app.ui.theme.JarvisTheme
import com.jarvis.app.vm.JarvisViewModel
import com.jarvis.app.vm.UiState
import kotlinx.coroutines.delay

val LocalThemeController = compositionLocalOf<ThemeController?> { null }

@Composable
fun JarvisRoot(vm: JarvisViewModel) {
    val state by vm.state.collectAsState()
    val life = LocalLifecycleOwner.current
    DisposableEffect(life) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    vm.setScreen(true)
                    vm.refreshDevice()
                }
                Lifecycle.Event.ON_STOP -> vm.setScreen(false)
                else -> Unit
            }
        }
        life.lifecycle.addObserver(observer)
        onDispose { life.lifecycle.removeObserver(observer) }
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(state.permAsk) {
        when (state.permAsk) {
            "mic" -> mic.launch(Manifest.permission.RECORD_AUDIO)
            "cam" -> cam.launch(Manifest.permission.CAMERA)
            "notif" -> notif.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (state.permAsk != null) vm.consumePerm()
    }
    val rootCtx = LocalContext.current
    LaunchedEffect(Unit) { CrashHub.init(rootCtx.applicationContext) }
    VoiceHost(state.voiceSession, vm::onPartial, vm::onSpeechResult, vm::onSpeechError, vm::onListening)
    val base = LocalDensity.current
    val mul = when (state.density) {
        "compact" -> 0.92f
        "roomy" -> 1.08f
        else -> 1f
    }
    val theme = remember { ThemeController(rootCtx.applicationContext) }
    val fontStyle by theme.fontStyle.collectAsState()
    CompositionLocalProvider(LocalDensity provides Density(base.density * mul, base.fontScale * state.font)) {
        JarvisTheme(state.theme, state.accent, state.surface, fontStyle) {
            Box(Modifier.fillMaxSize()) {
                if (!state.onboardingDone) Onboarding(state, vm) else MainShell(state, vm, theme)
                CrashOverlay()
            }
        }
    }
}

@Composable
private fun MainShell(state: UiState, vm: JarvisViewModel, theme: ThemeController) {
    val fxCtx = LocalContext.current
    remember { Fx.load(UserPrefs(fxCtx.applicationContext)) }
    remember {
        SiteHub.editHandler = { t -> SiteHub.html = null; vm.submitText("измени сайт: " + t) }
        0
    }
    LaunchedEffect(SiteHub.openSites) {
        if (SiteHub.openSites) {
            SiteHub.openSites = false
            ChatNav.section = "sites"
            vm.selectTab(Tab.CHAT)
        }
    }
    val lastBack = remember { LongArray(1) }
    BackHandler(enabled = SiteHub.html == null) {
        if (state.tab == Tab.SETTINGS && state.page != SettingsPage.ROOT) {
            vm.backPage()
        } else if (state.tab != Tab.HOME) {
            vm.selectTab(Tab.HOME)
        } else {
            val now = System.currentTimeMillis()
            if (now - lastBack[0] < 2000L) {
                (fxCtx as? Activity)?.finish()
            } else {
                lastBack[0] = now
                Toast.makeText(fxCtx, "Нажмите «назад» ещё раз, чтобы выйти", Toast.LENGTH_SHORT).show()
            }
        }
    }
    LaunchedEffect(Unit) {
        if (CrashInfo.exists(fxCtx)) {
            vm.showBanner("Было падение приложения. Нажмите сюда, чтобы открыть и скопировать текст ошибки.")
        }
    }

    val preset by theme.currentPreset.collectAsState()
    val glassAlpha by theme.glassAlpha.collectAsState()
    val borderAlpha by theme.borderAlpha.collectAsState()
    val accent = preset.accent
    val glassBg = preset.glassBg.copy(alpha = glassAlpha)
    val borderColor = preset.glassBorder.copy(alpha = borderAlpha)

    val mediaBridge = remember { SystemMediaBridge(fxCtx.applicationContext) }
    DisposableEffect(mediaBridge) {
        onDispose { mediaBridge.release() }
    }
    val systemPlaying by mediaBridge.state.collectAsState()

    // v10.1.0: встроенный Media3-плеер. Пока он не играл, UI целиком на SystemMediaBridge (как раньше).
    val builtInPlayer = rememberJarvisBuiltInPlayer()
    val builtInPlaying by builtInPlayer.isPlaying.collectAsState()
    var builtInOwnsUi by remember { mutableStateOf(false) }
    LaunchedEffect(builtInPlaying) { if (builtInPlaying) builtInOwnsUi = true }
    LaunchedEffect(systemPlaying.isPlaying) { if (systemPlaying.isPlaying && !builtInPlaying) builtInOwnsUi = false }
    var likeTick by remember { mutableStateOf(0) }
    val builtInTransport = remember(builtInPlayer) {
        BuiltInTransport(fxCtx.applicationContext, builtInPlayer) { likeTick++ }
    }
    // общий адаптер: встроенный плеер открывается в том же DotifyNowPlayingSheet, что и внешний
    val builtInControls = remember(builtInPlayer) {
        BuiltInControls(fxCtx.applicationContext, builtInPlayer) { likeTick++ }
    }
    val builtInState = rememberBuiltInMediaState(builtInPlayer, builtInOwnsUi, likeTick)
    val nowPlaying = if (builtInOwnsUi) builtInState else systemPlaying
    val transport: MiniTransport? = if (builtInOwnsUi) builtInTransport else null
    var showNowPlaying by remember { mutableStateOf(false) }
    var nowPlayingBuiltIn by remember { mutableStateOf(false) }
    val openPlayer: () -> Unit = { nowPlayingBuiltIn = builtInOwnsUi; showNowPlaying = true }
    // жесты «Библиотека»: свайп по основному экрану (по умолчанию выключены)
    val libL by theme.player.swipe(GestureSurface.LIBRARY, true).flow.collectAsState()
    val libR by theme.player.swipe(GestureSurface.LIBRARY, false).flow.collectAsState()

    // Единая точка тарифа: облако (Profile.tier) -> Entitlements -> UI. Больше нигде тариф не вычисляется.
    val cloudState by com.jarvis.app.cloud.Cloud.state.collectAsState()
    val tier by com.jarvis.app.island.Entitlements.tierFlow.collectAsState()
    val meTier = cloudState.me?.currentTier(System.currentTimeMillis())
    LaunchedEffect(meTier) {
        if (meTier != null) com.jarvis.app.island.Entitlements.setTier(meTier)
    }
    LaunchedEffect(tier) { theme.enforceTier(tier) }
    var lastRecordedKey by remember { mutableStateOf("") }

    LaunchedEffect(nowPlaying.title, nowPlaying.artist, nowPlaying.isPlaying) {
        val key = "${nowPlaying.artist.lowercase()}|${nowPlaying.title.lowercase()}"
        if (nowPlaying.isPlaying && nowPlaying.title.isNotBlank() && key != lastRecordedKey) {
            delay(4000L)
            lastRecordedKey = key
            // Fame и статистика вкуса здесь больше не считаются: Compose перезапускает этот эффект при каждом
            // открытии экрана. Встроенный плеер засчитывает прослушивание сам (JarvisAudioPlayer.onPlaybackStarted),
            // внешние плееры - Cloud.trackWatcher.
            com.jarvis.app.island.TrackHistory.add(fxCtx, nowPlaying.title, nowPlaying.artist, "")
        }
    }

    val dock = dockIndex(state.tab)

    CompositionLocalProvider(
        LocalThemeController provides theme,
        LocalJarvisBuiltInPlayer provides builtInPlayer
    ) {
        Box(
            Modifier.fillMaxSize().then(
                if (libL != GestureAction.NONE || libR != GestureAction.NONE) {
                    Modifier.dotifySwipe(
                        onLeft = { performGesture(libL, mediaBridge, onOpenPlayer = openPlayer, onLyrics = openPlayer, onQueue = openPlayer, transport = transport) },
                        onRight = { performGesture(libR, mediaBridge, onOpenPlayer = openPlayer, onLyrics = openPlayer, onQueue = openPlayer, transport = transport) }
                    )
                } else Modifier
            )
        ) {
            // единый живой фон: на главном экране, в профиле и под плеером — переливы текущей обложки + лепестки
            LiveGlassBackground(controller = theme, modifier = Modifier.fillMaxSize(), artworkBitmap = nowPlaying.art)
            // кастомный фон профиля на весь экран (пока открыт профиль), с затемнением
            ProfileBackdropLayer(Modifier.fillMaxSize())
            Scaffold(
                modifier = Modifier.fillMaxSize().imePadding(),
                containerColor = Color.Transparent,
                bottomBar = {
                    Column {
                        state.undo?.let { UndoBar(it.description, it.secondsLeft, vm::cancelUndo) }
                        BoundBirfortMiniPlayer(
                            media = nowPlaying,
                            bridge = if (builtInOwnsUi) null else mediaBridge,
                            transport = transport,
                            accent = accent,
                            onExpand = openPlayer
                        )
                        GlassDock(dock, theme) { i ->
                            when (i) {
                                0 -> vm.selectTab(Tab.HOME)
                                1 -> { DockNav.cloudSection = "music"; vm.selectTab(Tab.CLOUD) }
                            2 -> vm.selectTab(Tab.CHAT)
                            3 -> { DockNav.cloudSection = "market"; vm.selectTab(Tab.CLOUD) }
                            else -> { DockNav.cloudSection = "profile"; vm.selectTab(Tab.CLOUD) }
                            }
                        }
                    }
                }
            ) { padding ->
                val islandVisible = state.listening || (nowPlaying.title.isNotBlank() &&
                    (nowPlaying.isPlaying || nowPlaying.nextTrackHint.isNotBlank() || nowPlaying.positionMs > 0L))
                val islandReserve by animateDpAsState(
                    targetValue = if (islandVisible) 48.dp else 0.dp,
                    animationSpec = tween(220),
                    label = "islandReserve"
                )
                Column(Modifier.fillMaxSize().padding(padding)) {
                    Spacer(Modifier.statusBarsPadding().height(islandReserve))
                    state.banner?.let { b ->
                        Banner(b, vm::dismissBanner, if (b.startsWith("Было падение")) ({ CrashHub.open(fxCtx) }) else null)
                    }
                    if (dock == 0) CoreSwitcher(state.tab, theme) { vm.selectTab(it) }
                    val screenKey = if (dock == 0) state.tab.ordinal else dock * 10
                    AnimatedContent(
                        targetState = screenKey,
                        modifier = Modifier.weight(1f),
                        transitionSpec = {
                            (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                                scaleIn(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.96f)) togetherWith
                                fadeOut(spring(stiffness = Spring.StiffnessMedium))
                        },
                        label = "dockScreen"
                    ) { key ->
                        val m = Modifier.fillMaxSize()
                        when {
                            key == 10 -> ChatScreen(state, vm, m)
                            key == 20 -> CloudScreen(m, "market", theme, onOpenPlayer = openPlayer, bridge = mediaBridge)
                            key == 30 -> CloudScreen(m, "profile", theme, onOpenPlayer = openPlayer, bridge = mediaBridge)
                        key == 40 -> MusicCatalogHub(m, theme, onOpenPlayer = openPlayer)
                            else -> when (Tab.values()[key]) {
                                Tab.TASKS -> TasksScreen(state, vm, m, theme)
                                Tab.SYSTEM -> SystemScreen(state, vm, m, theme)
                                Tab.NOTES -> NotesScreen(state, vm, m, theme)
                                Tab.SETTINGS -> SettingsScreen(state, vm, m)
                                else -> HomeScreen(state, vm, m, theme)
                            }
                        }
                    }
                }
            }

            DynamicIslandMusicOverlay(
                state = nowPlaying,
                accentColor = accent,
                isJarvisListening = state.listening,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 4.dp)
                    .clickable { if (nowPlaying.title.isNotBlank()) openPlayer() }
            )

            if (showNowPlaying) {
                DotifyNowPlayingSheet(
                    state = if (nowPlayingBuiltIn) builtInState else systemPlaying,
                    bridge = mediaBridge,
                    accentColor = accent,
                    theme = theme,
                    tier = tier,
                    controls = if (nowPlayingBuiltIn) builtInControls else null,
                    onDismiss = { showNowPlaying = false }
                )
            }

            SiteHub.html?.let { h -> SitePreview(h) { SiteHub.html = null } }
            UpdateHost()

            // Полноэкранный редактор профиля: поверх вкладок, мини-плеера и нижней панели навигации.
            // BackHandler внутри EditProfileScreen перехватывает системный жест/кнопку «назад».
            if (ProfileEditNav.open) {
                EditProfileScreen(
                    onClose = { ProfileEditNav.open = false },
                    onSaved = { ProfileEditNav.version++ },
                    modifier = Modifier.fillMaxSize().zIndex(10f)
                )
            }
        }
    }
}


@Composable
private fun MusicCatalogHub(
    modifier: Modifier,
    theme: ThemeController,
    onOpenPlayer: () -> Unit,
) {
    var section by remember { mutableIntStateOf(0) }
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    val tabs = listOf("Поиск", "Библиотека", "История")

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { idx, label ->
                val sel = section == idx
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (sel) accent else Color.White.copy(alpha = 0.08f))
                        .border(1.dp, if (sel) accent else Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
                        .clickable { section = idx }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = label,
                        color = if (sel) Color(0xFF04140D) else Color.White.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .clickable { onOpenPlayer() }
                    .padding(horizontal = 11.dp, vertical = 7.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "Открыть плеер",
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Плеер",
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                0 -> MusicSearchScreen(modifier = Modifier.fillMaxSize(), overlayBottomBars = true)
                1 -> LibraryScreen(modifier = Modifier.fillMaxSize(), overlayBottomBars = true)
                else -> HistoryScreen(modifier = Modifier.fillMaxSize(), overlayBottomBars = true)
            }
        }
    }
}

object DockNav {
    var cloudSection by mutableStateOf("profile")
}

private fun dockIndex(tab: Tab): Int = when (tab) {
    Tab.CHAT -> 2
    Tab.CLOUD -> when (DockNav.cloudSection) {
        "music" -> 1
        "market" -> 3
        else -> 4
    }
    else -> 0
}

@Composable
private fun GlassDock(selected: Int, theme: ThemeController, onSelect: (Int) -> Unit) {
    val labels = listOf("Ядро", "Плеер", "Студия", "Маркет", "Профиль")
    val icons = listOf(Icons.Filled.Hub, Icons.Rounded.ManageSearch, Icons.Filled.AutoAwesome, Icons.Filled.Storefront, Icons.Filled.Person)
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(shape)
                .background(Color(0xFF0B0E10).copy(alpha = 0.82f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
                .animateContentSize(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            labels.forEachIndexed { i, label ->
                if (i > 0) Box(Modifier.width(1.dp).height(28.dp).background(Color.White.copy(alpha = 0.08f)))
                val sel = i == selected
                val w by animateFloatAsState(if (sel) 1.35f else 1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "slotW")
                val hl by animateFloatAsState(if (sel) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium), label = "slotHl")
                val hlC = hl.coerceIn(0f, 1f)
                val tint = lerp(Color.White.copy(alpha = 0.55f), accent, hlC)
                Box(
                    Modifier
                        .weight(w)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(22.dp))
                        .background(accent.copy(alpha = 0.16f * hlC))
                        .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onSelect(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(icons[i], contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
                        Text(label, color = tint, fontSize = 10.sp, softWrap = false, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun CoreSwitcher(tab: Tab, theme: ThemeController, onPick: (Tab) -> Unit) {
    val items = listOf("Орб" to Tab.HOME, "Задачи" to Tab.TASKS, "Система" to Tab.SYSTEM, "Настройки" to Tab.SETTINGS)
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items.forEach { (label, t) ->
            val sel = tab == t
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (sel) accent else Color.White.copy(alpha = 0.08f))
                    .border(1.dp, if (sel) accent else Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
                    .clickable { onPick(t) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    label,
                    color = if (sel) Color(0xFF04140D) else Color.White.copy(alpha = 0.80f),
                    fontSize = 13.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun GlassQuickChip(label: String, accent: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, accent.copy(alpha = 0.30f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, color = Color.White.copy(alpha = 0.90f), fontSize = 13.sp, maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(state: UiState, vm: JarvisViewModel, modifier: Modifier, theme: ThemeController) {
    val j = J()
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    val list = rememberLazyListState()
    LaunchedEffect(state.feed.size) {
        if (state.feed.isNotEmpty()) list.animateScrollToItem(state.feed.lastIndex)
    }
    Column(modifier.padding(horizontal = 16.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxHeight < 460.dp
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            ) {
                if (state.whatsNew) {
                    GlassCard(theme, Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Что нового", color = accent, fontWeight = FontWeight.SemiBold)
                            Text(
                                "10.7.0: встроенный Media3-плеер, новый профиль и редактор профиля, плавный текст песен с неоновым свечением, ноты на проигрышах и расширенные настройки текста.",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp
                            )
                            TextButton(onClick = vm::dismissNews) { Text("Понятно", color = accent) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (!state.hasKey) {
                    GlassCard(theme, Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(stringResource(R.string.need_key), color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                            TextButton(onClick = {
                                vm.openPage(SettingsPage.BRAIN)
                                vm.selectTab(Tab.SETTINGS)
                            }) { Text(stringResource(R.string.settings_brain), color = accent) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Text("BIRFORT", color = accent, fontSize = 13.sp, letterSpacing = 6.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                Text(state.statusLine, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                JarvisOrbHost(
                    mode = if (state.listening) OrbMode.LISTEN else state.orb,
                    level = state.level,
                    animate = state.screenOn && state.anim != "off",
                    rich = state.anim == "full",
                    style = state.orbStyle,
                    pixel = state.orbPixel,
                    flow = state.colorFlow,
                    onClick = vm::toggleMic,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = if (compact) 2.dp else 6.dp)
                )
                if (state.partial.isNotBlank()) Text(state.partial, color = accent, modifier = Modifier.align(Alignment.CenterHorizontally))
                if (state.agentLine.isNotBlank() && state.subtitles) {
                    Text(state.agentLine, color = preset.secondary, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassQuickChip(stringResource(R.string.chip_flash), accent, vm::toggleTorch)
                    GlassQuickChip(stringResource(R.string.chip_silence), accent) { vm.runScenario("тишина") }
                    GlassQuickChip(stringResource(R.string.chip_night), accent) { vm.runScenario("ночь") }
                    GlassQuickChip(stringResource(R.string.chip_note), accent) { vm.selectTab(Tab.NOTES) }
                }
                Spacer(Modifier.height(6.dp))
                val bgShape = RoundedCornerShape(18.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(bgShape)
                        .background(if (state.bgRunning) j.bad.copy(alpha = 0.22f) else accent.copy(alpha = 0.88f))
                        .border(1.dp, if (state.bgRunning) j.bad.copy(alpha = 0.55f) else accent, bgShape)
                        .clickable(onClick = vm::toggleBackground)
                        .padding(vertical = if (compact) 10.dp else 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (state.bgRunning) "Остановить фон" else stringResource(R.string.bg_button),
                        color = if (state.bgRunning) Color.White else Color(0xFF04140D),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (!compact) {
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.bg_hint), color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
                }
                Spacer(Modifier.height(6.dp))
                IslandPanel(state.aliases, vm)
                if (state.download in 0f..0.99f) {
                    LinearProgressIndicator(progress = { state.download }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = accent)
                }
                if (compact) {
                    if (state.feed.isNotEmpty()) {
                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.feed.takeLast(4).forEach { FeedCard(it) }
                        }
                    }
                } else {
                    LazyColumn(state = list, modifier = Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.feed, key = { it.id }) { FeedCard(it) }
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Color(0xFF0B0E12).copy(alpha = 0.84f))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(26.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = state.input,
                onValueChange = vm::setInput,
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.input_hint), color = Color.White.copy(alpha = 0.45f)) },
                colors = fieldColors(),
                singleLine = true
            )
            IconButton(onClick = vm::toggleMic) {
                Icon(Icons.Filled.Mic, contentDescription = "Микрофон", tint = if (state.listening) j.bad else accent)
            }
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .clickable(onClick = vm::submitFromField),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.send), tint = Color(0xFF04140D), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun TasksScreen(state: UiState, vm: JarvisViewModel, modifier: Modifier, theme: ThemeController) {
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    LazyColumn(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Очередь", color = accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        if (state.tasks.isEmpty()) {
            item { Text("Экранных задач нет. Простые команды сюда не встают — они выполняются сразу.", color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp) }
        }
        items(state.tasks) { task ->
            GlassCard(theme, Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(task.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("${task.status}. ${task.detail}", color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                    Row {
                        TextButton(onClick = { vm.cancelTask(task.id) }) { Text("Отмена", color = accent) }
                        TextButton(onClick = { vm.retryTask(task.id) }) { Text("Повтор", color = accent) }
                    }
                }
            }
        }
        item { Text("Журнал", color = accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp)) }
        items(state.feed.takeLast(40)) { FeedCard(it) }
        item { JOutlinedButton(onClick = vm::clearJournal) { Text("Очистить журнал") } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SystemScreen(state: UiState, vm: JarvisViewModel, modifier: Modifier, theme: ThemeController) {
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    val r = state.readings
    var volume by remember(r.volume) { mutableFloatStateOf(r.volume.toFloat()) }
    var bright by remember(r.brightness) { mutableFloatStateOf((r.brightness ?: 40).toFloat()) }
    val sliderColors = SliderDefaults.colors(
        thumbColor = accent,
        activeTrackColor = accent,
        inactiveTrackColor = Color.White.copy(alpha = 0.14f)
    )
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(theme, Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Громкость ${volume.toInt()}%", color = Color.White, fontWeight = FontWeight.Medium)
                Slider(
                    value = volume,
                    onValueChange = { volume = it },
                    onValueChangeFinished = { vm.setVolume(volume.toInt()) },
                    valueRange = 0f..100f,
                    colors = sliderColors
                )
                Text(
                    "Яркость ${bright.toInt()}%" + if (r.canWriteSettings) "" else " · нет разрешения",
                    color = Color.White,
                    fontWeight = FontWeight.Medium
                )
                Slider(
                    value = bright,
                    onValueChange = { bright = it },
                    onValueChangeFinished = { vm.setBrightness(bright.toInt()) },
                    valueRange = 0f..100f,
                    colors = sliderColors
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassQuickChip(if (r.torch) "Фонарик выкл" else "Фонарик вкл", accent, vm::toggleTorch)
            GlassQuickChip("Утро", accent) { vm.runScenario("утро") }
            GlassQuickChip("Что в буфере", accent, vm::readClipboard)
        }
        GlassCard(theme, Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Wi‑Fi: ${onOff(r.wifiOn)}. На Android 10+ открывается системная панель.", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                JOutlinedButton(onClick = vm::openWifi) { Text("Панель Wi‑Fi") }
                Text("Bluetooth: ${onOff(r.bluetoothOn)}.", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                JOutlinedButton(onClick = vm::openBluetooth) { Text("Настройки Bluetooth") }
                Text("Приложений в списке запуска: ${r.appCount}.", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun NotesScreen(state: UiState, vm: JarvisViewModel, modifier: Modifier, theme: ThemeController) {
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    Column(modifier.padding(16.dp)) {
        TextButton(onClick = { vm.selectTab(Tab.HOME) }) { Text(stringResource(R.string.back), color = Color.White.copy(alpha = 0.8f)) }
        Text(stringResource(R.string.nav_notes), color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        GlassCard(theme, Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.noteDraft,
                    onValueChange = vm::setNoteDraft,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Текст заметки", color = Color.White.copy(alpha = 0.45f)) },
                    colors = fieldColors()
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent)
                        .clickable(onClick = vm::addNote)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Записать", color = Color(0xFF04140D), fontWeight = FontWeight.SemiBold)
                }
            }
        }
        LazyColumn(Modifier.weight(1f).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.notes) { note ->
                GlassCard(theme, Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(note.text, color = Color.White)
                        TextButton(onClick = { vm.deleteNote(note.id) }) { Text("Удалить", color = accent) }
                    }
                }
            }
        }
    }
}
