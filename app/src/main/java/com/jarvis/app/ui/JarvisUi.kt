package com.jarvis.app.ui
import com.jarvis.app.ui.listen.ListeningRoomHost
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.WindowInsets
import com.jarvis.app.cloud.UNLIMITED
import androidx.compose.ui.draw.alpha
import com.jarvis.app.ui.WeatherLayer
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
import com.jarvis.app.ui.dotify.GlassCard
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
import com.jarvis.app.ui.dotify.ThemeController
import com.jarvis.app.ui.theme.J
import com.jarvis.app.ui.theme.JarvisTheme
import com.jarvis.app.vm.JarvisViewModel
import com.jarvis.app.vm.UiState
import kotlinx.coroutines.delay
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.jarvis.app.cloud.Cloud
import com.jarvis.app.cloud.Tier
import com.jarvis.app.island.Entitlements
import com.jarvis.app.island.Feature
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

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
    VoiceHost(state.voiceSession, vm::onPartial, vm::onSpeechResult, vm::onSpeechError, vm::onListening, onRms = vm::onRms)
    val base = LocalDensity.current
    val mul = when (state.density) {
        "compact" -> 0.92f
        "roomy" -> 1.08f
        else -> 1f
    }
    val theme = remember { ThemeController(rootCtx.applicationContext) }
    val fontStyle by theme.fontStyle.collectAsState()
    CompositionLocalProvider(LocalDensity provides Density(base.density * mul, base.fontScale * state.font)) {
        remember(rootCtx) { Vibe.init(rootCtx.applicationContext) }
        JarvisTheme(state.theme, state.accent, state.surface, if (Vibe.preset == "pure_void") 1 else fontStyle) {
            Box(Modifier.fillMaxSize()) {
                if (!state.onboardingDone) Onboarding(state, vm) else MainShell(state, vm, theme)
                if (state.liveOpen) {
                    LiveScreen(
                        animate = state.screenOn && state.anim != "off",
                        rich = state.anim == "full",
                        onClose = vm::closeLive,
                        onSetup = vm::setupFromLive
                    )
                }
                CrashOverlay()
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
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
    // Подписываемся только на профиль (а не на весь CloudState), чтобы оболочка не перерисовывалась от каждого чиха облака.
    val meFlow = remember { Cloud.state.map { it.me }.distinctUntilChanged() }
    val me by meFlow.collectAsState(initial = Cloud.state.value.me)
    val tier by Entitlements.tierFlow.collectAsState()
    var hadMe by remember { mutableStateOf(false) }
    LaunchedEffect(me) {
        val p = me
        if (p != null) {
            hadMe = true
            // пересчитываем раз в минуту: подписка могла истечь, пока приложение открыто
            while (true) {
                Entitlements.setTier(p.currentTier(System.currentTimeMillis()))
                delay(60_000L)
            }
        } else if (hadMe) {
            // вышли из аккаунта: платный тариф не должен «залипать» до перезапуска
            hadMe = false
            Entitlements.setTier(Tier.FREE)
        }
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
            ).frostTouch()
        ) {
            // единый живой фон: на главном экране, в профиле и под плеером — переливы текущей обложки + лепестки
            LiveGlassBackground(controller = theme, modifier = Modifier.fillMaxSize(), artworkBitmap = nowPlaying.art)
            // кастомный фон профиля на весь экран (пока открыт профиль), с затемнением
            ProfileBackdropLayer(Modifier.fillMaxSize())
            VibeLayer(false, Modifier.fillMaxSize())
            WeatherLayer(false, Modifier.fillMaxSize())
            val keyboardOpen = WindowInsets.isImeVisible
            Scaffold(
                modifier = Modifier.fillMaxSize().imePadding(),
                // при открытой клавиатуре отступ под навбар уже входит в imePadding
                contentWindowInsets = if (keyboardOpen) ScaffoldDefaults.contentWindowInsets.exclude(WindowInsets.navigationBars)
                    else ScaffoldDefaults.contentWindowInsets,
                containerColor = Color.Transparent,
                bottomBar = {
                    Column {
                        state.undo?.let { UndoBar(it.description, it.secondsLeft, vm::cancelUndo) }
                        if (!keyboardOpen) {
                        BoundBirfortMiniPlayer(
                            media = nowPlaying,
                            bridge = if (builtInOwnsUi) null else mediaBridge,
                            transport = transport,
                            accent = accent,
                            onExpand = openPlayer
                        )
                        GlassDock(dock, theme) { i ->
                            when (i) {
                                DOCK_CORE -> vm.selectTab(Tab.HOME)
                                DOCK_STUDIO -> vm.selectTab(Tab.CHAT)
                                DOCK_MARKET -> { DockNav.cloudSection = "market"; vm.selectTab(Tab.CLOUD) }
                                DOCK_PROFILE -> { DockNav.cloudSection = "profile"; vm.selectTab(Tab.CLOUD) }
                                else -> { DockNav.cloudSection = "music"; vm.selectTab(Tab.CLOUD) }
                            }
                        }
                        }
                    }
                }
            ) { padding ->
                val islandVisible = state.listening || (com.jarvis.app.ui.SeasonPrefs.topPill && nowPlaying.title.isNotBlank() &&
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
                    // глитч только при настоящей смене вкладки, не при первом показе
                    val firstScreen = remember { mutableStateOf(true) }
                    LaunchedEffect(screenKey) {
                        if (firstScreen.value) firstScreen.value = false
                        else Vibe.glitchAt = android.os.SystemClock.uptimeMillis()
                    }
                    // держит rememberSaveable (скролл, подвкладки) каждой вкладки, пока экран не на виду
                    val tabStates = rememberSaveableStateHolder()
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
                        tabStates.SaveableStateProvider(key) {
                        when {
                            key == DOCK_STUDIO * 10 -> ChatScreen(state, vm, m)
                            key == DOCK_MARKET * 10 -> CloudScreen(m, "market", theme, onOpenPlayer = openPlayer, bridge = mediaBridge)
                            key == DOCK_PROFILE * 10 -> CloudScreen(m, "profile", theme, onOpenPlayer = openPlayer, bridge = mediaBridge)
                            key == DOCK_PLAYER * 10 -> MusicCatalogHub(m, theme, onOpenPlayer = openPlayer)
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
            }

            if (state.listening || com.jarvis.app.ui.SeasonPrefs.topPill) DynamicIslandMusicOverlay(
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

            com.jarvis.app.ui.dotify.YearRecapHost(
                accent = accent,
                // только главный экран без голоса и плеера: PromoRedeemDialog открывается из других вкладок
                canAutoShow = state.tab == Tab.HOME && state.voiceSession == 0 && !showNowPlaying && SiteHub.html == null
            )

            com.jarvis.app.ui.catalog.ArtistProfileHost()

            SiteHub.html?.let { h -> SitePreview(h) { SiteHub.html = null } }
            UpdateHost()

            // парные комнаты: шторка и уведомление хоста (док-бар не меняется)
            ListeningRoomHost(
                accent = accent,
                onBrowse = { section ->
                    showNowPlaying = false
                    DockNav.cloudSection = "music"; DockNav.musicSection = section; vm.selectTab(Tab.CLOUD)
                },
                onUpgrade = { showNowPlaying = false; DockNav.cloudSection = "profile"; vm.selectTab(Tab.CLOUD) }
            )

            com.jarvis.app.share.IncomingShareHost()

            // Плашка «функция доступна с тарифа CORE / APEX»: открывается из любого экрана через TierGate.
            TierUpsellHost(
                tier = tier,
                accent = accent,
                onOpenProfile = { DockNav.cloudSection = "profile"; vm.selectTab(Tab.CLOUD) }
            )

            // Полноэкранный редактор профиля: поверх вкладок, мини-плеера и нижней панели навигации.
            // BackHandler внутри EditProfileScreen перехватывает системный жест/кнопку «назад».
            if (ProfileEditNav.open) {
                EditProfileScreen(
                    onClose = { ProfileEditNav.open = false },
                    onSaved = { ProfileEditNav.version++ },
                    modifier = Modifier.fillMaxSize().zIndex(10f)
                )
            }

            CompassHost()
            FxExtras(Modifier.fillMaxSize().zIndex(42f))
            VibeLayer(true, Modifier.fillMaxSize().zIndex(41f))

            // ближний слой: поверх вкладок, мини-плеера и плеера, касания не перехватывает
            WeatherLayer(true, Modifier.fillMaxSize().zIndex(40f).alpha(if (showNowPlaying) 0.55f else 1f))
        }
    }
}


// ───────────────────────── Плеер: каталог (Поиск / Библиотека / История) ─────────────────────────

private val MUSIC_SECTIONS = listOf("Поиск", "Библиотека", "История")

@Composable
private fun MusicCatalogHub(
    modifier: Modifier,
    theme: ThemeController,
    onOpenPlayer: () -> Unit,
) {
    // Раздел хранится в DockNav, а не в remember: при уходе на другую вкладку дока экран выходит из композиции,
    // и локальное состояние терялось бы.
    val section = DockNav.musicSection
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    // У каждого раздела своя сохранённая «память» (позиция списка и т.п.): переключение табов её не сбрасывает.
    // Сам текст запроса живёт во ViewModel поиска, поэтому он тоже переживает переключение.
    val holder = rememberSaveableStateHolder()

    // Ушли с «Поиска» — прячем клавиатуру и снимаем фокус, иначе она зависнет над библиотекой.
    LaunchedEffect(section) {
        if (section != 0) {
            keyboard?.hide()
            focus.clearFocus()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MUSIC_SECTIONS.forEachIndexed { idx, label ->
                    val sel = section == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) accent else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, if (sel) accent else Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
                            .clickable(role = Role.Tab) { DockNav.musicSection = idx }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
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
            }
            Spacer(Modifier.width(8.dp))
            // Круглая кнопка-иконка вместо обрезавшейся «Пле»: открывает полноэкранный плеер.
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "Открыть плеер") { onOpenPlayer() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Открыть плеер",
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            holder.SaveableStateProvider(section) {
                when (section) {
                    0 -> MusicSearchScreen(modifier = Modifier.fillMaxSize(), overlayBottomBars = false)
                    1 -> LibraryScreen(modifier = Modifier.fillMaxSize(), overlayBottomBars = false)
                    else -> HistoryScreen(modifier = Modifier.fillMaxSize(), overlayBottomBars = false)
                }
            }
        }
    }
}

// ───────────────────────── Нижняя панель ─────────────────────────

object DockNav {
    var cloudSection by mutableStateOf("profile")

    /** Раздел вкладки «Плеер»: 0 — Поиск, 1 — Библиотека, 2 — История. */
    var musicSection by mutableIntStateOf(0)
}

// Порядок кнопок дока. Первые четыре — исторические места, «Плеер» всегда последний (5-й).
private const val DOCK_CORE = 0
private const val DOCK_STUDIO = 1
private const val DOCK_MARKET = 2
private const val DOCK_PROFILE = 3
private const val DOCK_PLAYER = 4

private val DOCK_LABELS = listOf("Ядро", "Студия", "Маркет", "Профиль", "Плеер")

/** Какая кнопка дока подсвечена для текущей вкладки. Для «Плеера» (Tab.CLOUD + раздел music) — 5-я, индекс 4. */
private fun dockIndex(tab: Tab): Int = when (tab) {
    Tab.CHAT -> DOCK_STUDIO
    Tab.CLOUD -> when (DockNav.cloudSection) {
        "music" -> DOCK_PLAYER
        "market" -> DOCK_MARKET
        else -> DOCK_PROFILE
    }
    else -> DOCK_CORE
}

@Composable
private fun GlassDock(selected: Int, theme: ThemeController, onSelect: (Int) -> Unit) {
    val icons = remember {
        listOf(Icons.Filled.Hub, Icons.Filled.AutoAwesome, Icons.Filled.Storefront, Icons.Filled.Person, Icons.Rounded.ManageSearch)
    }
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
                .padding(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DOCK_LABELS.forEachIndexed { i, label ->
                if (i > 0) Box(Modifier.width(1.dp).height(28.dp).background(Color.White.copy(alpha = 0.08f)))
                val sel = i == selected
                // у пяти кнопок активная расширяется чуть меньше, чем у четырёх, иначе соседние подписи упираются в край
                val w by animateFloatAsState(if (sel) 1.25f else 1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "slotW")
                val hl by animateFloatAsState(if (sel) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium), label = "slotHl")
                val hlC = hl.coerceIn(0f, 1f)
                val tint = lerp(Color.White.copy(alpha = 0.55f), accent, hlC)
                Box(
                    Modifier
                        .weight(w)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .background(accent.copy(alpha = 0.16f * hlC))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                        ) { onSelect(i) }
                        .padding(horizontal = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(icons[i], contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
                        Text(
                            label,
                            color = tint,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

// ───────────────────────── Тарифы: проверка доступа и плашка CORE / APEX ─────────────────────────

/**
 * Единая точка проверки премиум-функций. Из любого экрана:
 *
 *     if (TierGate.check(Feature.OFFLINE_DOWNLOAD)) startDownload()
 *     // или
 *     TierGate.require(Feature.SPATIAL_AUDIO) { applySpace(i) }
 *
 * Тариф доступен — функция выполняется. Не хватает тарифа — вместо молчаливого игнорирования
 * открывается плашка с описанием CORE / APEX и переходом в профиль.
 */
object TierGate {
    var pending by mutableStateOf<Feature?>(null)
        private set

    /** true — доступ есть. Иначе показывает плашку тарифов и возвращает false. */
    fun check(feature: Feature): Boolean {
        if (Entitlements.has(feature)) return true
        pending = feature
        return false
    }

    inline fun require(feature: Feature, action: () -> Unit) {
        if (check(feature)) action()
    }

    fun dismiss() {
        pending = null
    }
}

private val GATE_FEATURES = listOf(
    Feature.MULTI_SEARCH, Feature.OFFLINE_DOWNLOAD, Feature.LOSSLESS, Feature.SPATIAL_AUDIO, Feature.AI_TOOLS,
    Feature.WAVE_CORE, Feature.WAVE_APEX
)

private fun Feature.gateTitle(): String = when (this) {
    Feature.MULTI_SEARCH -> "Мультипоиск по нескольким площадкам"
    Feature.OFFLINE_DOWNLOAD -> "Скачивание и офлайн-кэш треков"
    Feature.LOSSLESS -> "Lossless-качество"
    Feature.SPATIAL_AUDIO -> "Пространственный звук 8D/16D"
    Feature.AI_TOOLS -> "Расширенные AI-функции"
    Feature.WAVE_CORE -> "Волна: Бодрое и Ночное, 50 треков за сессию"
    Feature.WAVE_APEX -> "Волна: все настроения без лимита"
    else -> "Эта функция"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TierUpsellHost(tier: Tier, accent: Color, onOpenProfile: () -> Unit) {
    val feature = TierGate.pending ?: return
    val need = Entitlements.requiredTier(feature)
    // тариф подтянулся (например, облако дозагрузилось), пока плашка открыта — она больше не нужна
    LaunchedEffect(tier, feature) { if (Entitlements.has(feature)) TierGate.dismiss() }

    ModalBottomSheet(
        onDismissRequest = { TierGate.dismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF0B0E10).copy(alpha = 0.97f),
        scrimColor = Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(feature.gateTitle(), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                "Доступно с тарифа ${need.label}. Сейчас у тебя ${tier.label}.",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 14.sp
            )
            Spacer(Modifier.height(2.dp))
            listOf(Tier.CORE, Tier.APEX).forEach { plan -> PlanCard(plan, tier, need, accent) }
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(accent)
                    .clickable(role = Role.Button) { TierGate.dismiss(); onOpenProfile() }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Открыть профиль и тариф", color = Color(0xFF04140D), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button) { TierGate.dismiss() }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Позже", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun PlanCard(plan: Tier, current: Tier, target: Tier, accent: Color) {
    val shape = RoundedCornerShape(18.dp)
    val isTarget = plan == target
    val l = plan.limits
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isTarget) accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (isTarget) accent.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.10f), shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(plan.label, color = if (isTarget) accent else Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (current == plan) Text("Сейчас", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
        }
        if (plan == Tier.APEX) Text("• Всё из CORE", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
        // функции, которые открывает именно этот тариф (берём из Entitlements, а не дублируем руками)
        GATE_FEATURES.filter { Entitlements.requiredTier(it) == plan }.forEach {
            Text("• ${it.gateTitle()}", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
        }
        Text("• AI-запросов в день: ${if (l.aiRequestsPerDay >= UNLIMITED) "без лимита" else l.aiRequestsPerDay.toString()}", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
        Text("• Текстов песен в день: ${if (l.lyricsPerDay >= UNLIMITED) "без лимита" else l.lyricsPerDay.toString()}", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
    }
}

@Composable
private fun CoreSwitcher(tab: Tab, theme: ThemeController, onPick: (Tab) -> Unit) {
    val items = listOf("Орб" to Tab.HOME, "Задачи" to Tab.TASKS, "Система" to Tab.SYSTEM, "Настройки" to Tab.SETTINGS)
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    val track = RoundedCornerShape(50)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .obsidian(track)
            .padding(3.dp)
    ) {
        items.forEach { (label, t) ->
            val sel = tab == t
            val fill by androidx.compose.animation.animateColorAsState(if (sel) accent else accent.copy(alpha = 0f), tween(220), label = "segFill")
            val ink by androidx.compose.animation.animateColorAsState(if (sel) Color(0xFF04140D) else Color.White.copy(alpha = 0.75f), tween(220), label = "segInk")
            Box(
                Modifier
                    .weight(if (t == Tab.SETTINGS) 1.3f else 1f)
                    .clip(track)
                    .background(fill)
                    .clickable { onPick(t) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = ink, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, softWrap = false)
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
    var commandField by rememberSyncedField(state.input) { vm.state.value.input }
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
                                "11.5.0: совместные комнаты прослушивания, улучшенный импорт плейлистов и исправления Dynamic Island.",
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
                val orbBase = J()
                androidx.compose.runtime.CompositionLocalProvider(
                    com.jarvis.app.ui.theme.LocalJColors provides orbBase.copy(
                        accent = accent,
                        accent2 = androidx.compose.ui.graphics.lerp(accent, Color(0xFF5CC8FF), 0.6f)
                    )
                ) {
                JarvisOrbHost(
                    mode = if (state.listening) OrbMode.LISTEN else state.orb,
                    level = state.level,
                    animate = state.screenOn && state.anim != "off" && !state.liveOpen,
                    rich = state.anim == "full",
                    style = state.orbStyle,
                    pixel = state.orbPixel,
                    flow = state.colorFlow,
                    onClick = vm::toggleMic,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = if (compact) 2.dp else 6.dp)
                )
                }
                if (state.partial.isNotBlank()) Text(state.partial, color = accent, modifier = Modifier.align(Alignment.CenterHorizontally))
                if (state.agentLine.isNotBlank() && state.subtitles) {
                    Text(state.agentLine, color = preset.secondary, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
                val chipScroll = rememberScrollState()
                Row(Modifier.edgeFade(chipScroll).horizontalScroll(chipScroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassQuickChip("Live", accent, vm::openLive)
                    GlassQuickChip(stringResource(R.string.chip_flash), accent, vm::toggleTorch)
                    GlassQuickChip(stringResource(R.string.chip_silence), accent) { vm.runScenario("тишина") }
                    GlassQuickChip(stringResource(R.string.chip_night), accent) { vm.runScenario("ночь") }
                    GlassQuickChip(stringResource(R.string.chip_note), accent) { vm.selectTab(Tab.NOTES) }
                }
                Spacer(Modifier.height(10.dp))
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
                        items(state.feed, key = { it.id }, contentType = { "feed" }) { FeedCard(it) }
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 8.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Color(0xFF0B0E12).copy(alpha = 0.84f))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(26.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = commandField,
                onValueChange = { commandField = it; vm.setInput(it.text) },
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.input_hint), color = Color.White.copy(alpha = 0.45f)) },
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = accent
                ),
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
        items(state.tasks, key = { "task:${it.id}" }, contentType = { "task" }) { task ->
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
        items(state.feed.takeLast(40), contentType = { "feed" }) { FeedCard(it) }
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
    var noteField by rememberSyncedField(state.noteDraft) { vm.state.value.noteDraft }
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    Column(modifier.padding(16.dp)) {
        TextButton(onClick = { vm.selectTab(Tab.HOME) }) { Text(stringResource(R.string.back), color = Color.White.copy(alpha = 0.8f)) }
        Text(stringResource(R.string.nav_notes), color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        GlassCard(theme, Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = noteField,
                    onValueChange = { noteField = it; vm.setNoteDraft(it.text) },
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
            items(state.notes, key = { it.id }, contentType = { "note" }) { note ->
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
