package com.jarvis.app.ui.dotify

import kotlinx.coroutines.launch
import com.jarvis.app.ui.WeatherLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import com.jarvis.app.JarvisApp
import com.jarvis.app.ui.SeasonPrefs
import com.jarvis.app.ui.seasonDrift
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jarvis.app.cloud.Tier
import com.jarvis.app.cloud.UNLIMITED
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale

// ---------- палитра экранов (как на референсах Dotify) ----------
private val CardBg = Color(0xFF0F1A17).copy(alpha = 0.90f)
private val SchemeBg = Color(0xFF1B2A29)
private val SchemeFg = Color(0xFF5D8E96)
private val SchemeLine = Color.White.copy(alpha = 0.38f)
private val GlassRim = Color.White.copy(alpha = 0.08f)

/** Тонкий разделитель по верхнему краю строки внутри Card. */
private fun Modifier.rowLine(): Modifier = drawBehind {
    val inset = 16.dp.toPx()
    drawLine(GlassRim, Offset(inset, 0f), Offset(size.width - inset, 0f), 0.5.dp.toPx())
}

// Порядок и семантика (ids совпадают с ThemeController, чтобы сохранённые настройки не сломались)
private val PLAYER_VIEWS = listOf("Стандартный", "Пластинка", "Большой")
private val PLAYER_VIEW_MIN = listOf(Tier.FREE, Tier.FREE, Tier.CORE)
private val BG_ORDER = listOf(1, 2, 0, 3, 4)
private val BG_LABEL = mapOf(1 to "Нет", 2 to "Оттенок", 0 to "Объединенный", 3 to "Обложка", 4 to "Цвет")
private val BG_MIN = mapOf(1 to Tier.FREE, 2 to Tier.FREE, 0 to Tier.FREE, 3 to Tier.CORE, 4 to Tier.CORE)
private val CANVAS = listOf("Нет", "Лепестки", "Сетка", "Частицы")
private val QUEUE_LABELS = listOf("Список", "Компактно", "Карточки")
private val TITLE_LABELS = listOf("По центру", "Слева", "Над обложкой")
private val PLAY_LABELS = listOf("Значок", "Круг", "Квадрат", "Капсула")
private val MINI_STYLES = listOf("Капсула", "Стандартный", "Минимализм", "Колода")
private val MINI_BG = listOf("Цвет обложки", "Стекло", "Акцент", "Без фона")
private val MINI_COVER = listOf("Круг", "Скруглённый квадрат")
private val MINI_CORNER = listOf("Круглое", "Мягкое", "Острое")
private val MINI_PROGRESS = listOf("Заливка фона", "Линия снизу", "Не показывать")

/**
 * Раздел «Кастомизация и Темы»: Активно · Библиотека · Пресеты и подэкраны Плеер / Мини-плеер / Жесты.
 * Старый лист (шрифты · стекло · живой фон) остаётся доступным кнопкой.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DotifyCustomizationHost(controller: ThemeController, tier: Tier, onDismiss: () -> Unit) {
    var route by remember { mutableStateOf("home") }
    var legacy by remember { mutableStateOf(false) }
    var showSeek by remember { mutableStateOf(false) }
    val preset by controller.currentPreset.collectAsState()
    val family = rememberFontFamily(controller)
    val accent = preset.accent
    SeasonPrefs.init(LocalContext.current.applicationContext as JarvisApp)

    val title = when (route) {
        "player" -> "Плеер"
        "mini" -> "Мини плеер"
        "gestures" -> "Жесты"
        else -> "Кастомизация"
    }

    Dialog(
        onDismissRequest = { if (route == "home") onDismiss() else route = "home" },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            LiveGlassBackground(controller = controller, modifier = Modifier.fillMaxSize())
            WeatherLayer(false, Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, GlassRim, CircleShape)
                            .clickable { if (route == "home") onDismiss() else route = "home" },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.ArrowBack, "Назад", tint = Color.White) }
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f).seasonDrift(cornerRadiusDp = 26.dp, driftHeightDp = 7.dp)) {
                        Box(
                            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).background(Color.Black.copy(alpha = 0.55f))
                                .border(1.dp, GlassRim, RoundedCornerShape(26.dp)),
                            contentAlignment = Alignment.Center
                        ) { PText(title, size = 20.sp, weight = FontWeight.Bold, family = family, maxLines = 1) }
                    }
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (route) {
                        "player" -> PlayerScreen(controller, tier, accent, family) { showSeek = true }
                        "mini" -> MiniScreen(controller, accent, family)
                        "gestures" -> GesturesScreen(controller, accent, family)
                        else -> HomeScreen(
                            controller, tier, accent, family,
                            onRoute = { route = it }, onLegacy = { legacy = true }, onSeek = { showSeek = true }
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
            WeatherLayer(true, Modifier.fillMaxSize())
        }
    }
    if (legacy) ThemeSettingsSheet(controller = controller, tier = tier, onDismiss = { legacy = false })
    if (showSeek) SeekStylePickerSheet(controller, tier, accent) { showSeek = false }
}

// ============================ HOME ============================

/** Декодирует картинку уменьшенной: сначала только размеры, затем с inSampleSize. */
private fun decodeThumb(path: String, target: Int): android.graphics.Bitmap? {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, o)
    if (o.outWidth <= 0 || o.outHeight <= 0) return null
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= target) sample *= 2
    o.inJustDecodeBounds = false
    o.inSampleSize = sample
    return android.graphics.BitmapFactory.decodeFile(path, o)
}

@Composable
private fun HomeScreen(
    c: ThemeController, tier: Tier, accent: Color, family: FontFamily?,
    onRoute: (String) -> Unit, onLegacy: () -> Unit, onSeek: () -> Unit
) {
    val ctx = LocalContext.current
    val ps = c.player
    val canvas by c.canvasBgMode.collectAsState()
    val video by c.videoUri.collectAsState()
    val bg by c.playerBgStyle.collectAsState()
    val view by c.playerStyle.collectAsState()
    val seek by c.seekBarStyle.collectAsState()
    val assets by ps.assets.collectAsState()
    val thumb by ps.thumb.collectAsState()
    val presets by ps.presets.collectAsState()
    val miniStyleNow by ps.miniStyle.flow.collectAsState()
    val lim = tier.limits
    val fontReport = remember(JarvisFonts.version) { JarvisFonts.report(ctx) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            when (ps.importAsset(uri, lim.customAssets)) {
                0 -> Toast.makeText(ctx, "Курсор добавлен", Toast.LENGTH_SHORT).show()
                1 -> Toast.makeText(ctx, "Нет свободных слотов на тарифе ${tier.label}", Toast.LENGTH_SHORT).show()
                else -> Toast.makeText(ctx, "Нужен PNG / WebP / JPG до 2 МБ", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // --- Тариф и лимиты (честно, без закрытых базовых функций) ---
    Card {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PText("Тариф ${tier.label}", size = 17.sp, weight = FontWeight.Bold, color = accent, family = family)
            val presetsLim = if (lim.savedPresets >= UNLIMITED) "без лимита" else "${lim.savedPresets}"
            val assetsLim = when { lim.customAssets >= UNLIMITED -> "без лимита"; lim.customAssets == 0 -> "нет (APEX)"; else -> "${lim.customAssets}" }
            PText("Свои пресеты: $presetsLim · ползунки: ${lim.seekStyles} из 7 · курсоры: $assetsLim", size = 13.sp, color = Color.White.copy(alpha = 0.7f), family = family)
            PText("Тексты: ${if (lim.lyricsPerDay >= UNLIMITED) "без лимита" else "${lim.lyricsPerDay}/день"} · ИИ: ${if (lim.aiRequestsPerDay >= UNLIMITED) "без лимита" else "${lim.aiRequestsPerDay}/день"} · шрифтов: ${lim.customFontSlots}", size = 13.sp, color = Color.White.copy(alpha = 0.7f), family = family)
        }
    }

    // --- Активно ---
    Label("Активно", family)
    Card {
        ValueRow("Фон приложения", "Анимация и видео за интерфейсом", if (video != null) "Видео" else if (canvas == 1) "Нет" else CANVAS.getOrElse(canvas) { "" }, family, onLegacy)
        ValueRow("Фон плеера", "Подложка полноэкранного плеера", BG_LABEL[bg] ?: "", family) { onRoute("player") }
        ValueRow("Обложка", "Вид обложки в плеере", PLAYER_VIEWS.getOrElse(view) { "" }, family) { onRoute("player") }
        ValueRow("Ползунок", "Вид полосы перемотки", seekStyleLabel(seek), family, onSeek)
    }

    // --- Библиотека ---
    Label("Библиотека", family)
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    PText("Курсоры ползунка", size = 16.sp, weight = FontWeight.SemiBold, family = family)
                    PText("Свой PNG вместо точки · APEX", size = 12.sp, color = Color.White.copy(alpha = 0.6f), family = family)
                }
                Pill("+ Загрузить", accent, family) {
                    if (lim.customAssets <= 0) Toast.makeText(ctx, "Свои курсоры — тариф APEX", Toast.LENGTH_SHORT).show()
                    else picker.launch(arrayOf("image/png", "image/webp", "image/jpeg"))
                }
            }
            if (assets.isEmpty()) {
                PText("Пока пусто", size = 12.sp, color = Color.White.copy(alpha = 0.45f), family = family)
            } else {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    assets.forEach { name ->
                        val sel = name == thumb
                        val bmp by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, name) {
                            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                ps.assetPath(name)?.let { p ->
                                    try { decodeThumb(p, 128)?.asImageBitmap() } catch (_: Exception) { null }
                                }
                            }
                        }
                        Box(
                            Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(SchemeBg)
                                .border(BorderStroke(if (sel) 2.dp else 1.dp, if (sel) accent else Color.White.copy(alpha = 0.12f)), RoundedCornerShape(14.dp))
                                .clickable {
                                    if (tier.atLeast(Tier.APEX)) ps.setThumb(if (sel) null else name)
                                    else Toast.makeText(ctx, "Свои курсоры — тариф APEX", Toast.LENGTH_SHORT).show()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            bmp?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.size(40.dp)) }
                            // зона нажатия 36 dp, видимый кружок прежний
                            Box(
                                Modifier.align(Alignment.TopEnd).size(36.dp).clickable { ps.deleteAsset(name) },
                                contentAlignment = Alignment.TopEnd
                            ) {
                                Box(
                                    Modifier.size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)),
                                    contentAlignment = Alignment.Center
                                ) { Icon(Icons.Rounded.Close, "Удалить", tint = Color.White, modifier = Modifier.size(12.dp)) }
                            }
                        }
                    }
                }
            }
        }
        ValueRow("Эффекты и частицы", "Сетка · частицы · видео", if (canvas == 1) "Нет" else CANVAS.getOrElse(canvas) { "" }, family, onLegacy)
        ValueRow("Шрифты, стекло, живой фон", "Minecraft .ttf, размытие, FPS", "", family, onLegacy)
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PText("Шрифт Minecraft", size = 15.sp, weight = FontWeight.SemiBold, family = family)
            val ok = fontReport.found && fontReport.cyrillic
            PText(
                when {
                    !fontReport.found -> "Файл не найден: положи pixel.ttf в app/src/main/assets/fonts/"
                    !fontReport.cyrillic -> "${fontReport.source}: нет кириллицы — русские буквы пойдут системным шрифтом"
                    else -> "${fontReport.source}: кириллица ✓ · цифры ${if (fontReport.digits) "✓" else "✗"}"
                },
                size = 12.sp, color = if (ok) accent else Color(0xFFFFB74D), family = family
            )
        }
    }

    // --- Пресеты ---
    val presetLimitText = if (lim.savedPresets >= UNLIMITED) "${presets.size}" else "${presets.size}/${lim.savedPresets}"
    Label("Пресеты ($presetLimitText)", family)
    Card {
        presets.forEach { p ->
            Row(
                Modifier.fillMaxWidth().rowLine().clickable {
                    try { c.applySnapshot(org.json.JSONObject(p.json), tier) } catch (_: Exception) {}
                    Toast.makeText(ctx, "Пресет «${p.name}» применён", Toast.LENGTH_SHORT).show()
                }.padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PText(p.name, size = 16.sp, family = family, modifier = Modifier.weight(1f), maxLines = 1)
                IconButton(onClick = { ps.deletePreset(p.id) }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Close, "Удалить", tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(22.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.Center) {
            Pill("Сохранить текущий", accent, family) {
                val name = generateSequence(1) { it + 1 }.map { "Пресет $it" }
                    .first { candidate -> presets.none { it.name == candidate } }
                if (ps.savePreset(name, c.snapshotAll(), tier)) {
                    Toast.makeText(ctx, "Сохранено: $name", Toast.LENGTH_SHORT).show()
                } else {
                    val next = if (tier == Tier.FREE) Tier.CORE else Tier.APEX
                    Toast.makeText(ctx, "Лимит пресетов на ${tier.label}: ${lim.savedPresets}. Больше — на ${next.label}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    CacheCard(accent, family)

    // --- Подэкраны ---
    Label("Плеер", family)
    Card {
        ValueRow("Плеер", "Вид · фон · ползунок · кнопка", "", family) { onRoute("player") }
        ValueRow("Мини плеер", "Стиль · фон · форма · прогресс", MINI_STYLES.getOrElse(miniStyleNow) { "" }, family) { onRoute("mini") }
        ValueRow("Жесты", "Свайпы и нажатия по обложке", "", family) { onRoute("gestures") }
    }
}

@Composable
private fun CacheCard(accent: Color, family: FontFamily?) {
    val app = LocalContext.current.applicationContext
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var temp by remember { mutableStateOf(0L) }
    var offline by remember { mutableStateOf(0L) }
    var count by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(refresh) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.jarvis.app.player.AudioCache.get(app)
            com.jarvis.app.player.AudioCache.offline(app)
            temp = com.jarvis.app.player.AudioCache.usedBytes()
            offline = com.jarvis.app.player.AudioCache.offlineUsedBytes()
            count = com.jarvis.app.music.MultiSourceMusicRepository.get(app).downloadedTracks().size
        }
    }
    val mb = 1024L * 1024L
    Label("Кэш и память", family)
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PText("Временный кэш: ${temp / mb} МБ / ${com.jarvis.app.player.AudioCache.MAX_BYTES / mb} МБ", size = 15.sp, family = family)
            PText("Офлайн: ${offline / mb} МБ · $count треков", size = 15.sp, family = family)
            Pill("Очистить временный кэш", accent, family) {
                scope.launch {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.jarvis.app.player.AudioCache.clear()
                        com.jarvis.app.player.StreamResolver.clearLinks()
                        runCatching { com.jarvis.app.music.MusicDb.get(app).music().dropAllLinks() }
                        com.jarvis.app.player.OfflineDownloads.verify(app)
                    }
                    refresh++
                }
            }
            Pill("Удалить все офлайн-загрузки", accent, family) { confirm = true }
        }
    }
    if (confirm) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirm = false },
        title = { androidx.compose.material3.Text("Удалить все загрузки?") },
        text = { androidx.compose.material3.Text("Треки придётся скачивать заново.") },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                confirm = false
                scope.launch {
                    com.jarvis.app.player.OfflineDownloads.removeAll(app)
                    refresh++
                }
            }) { androidx.compose.material3.Text("Удалить") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = false }) { androidx.compose.material3.Text("Отмена") } }
    )
}

// ============================ ПЛЕЕР ============================

@Composable
private fun PlayerScreen(c: ThemeController, tier: Tier, accent: Color, family: FontFamily?, onSeek: () -> Unit) {
    val ctx = LocalContext.current
    val ps = c.player
    val view by c.playerStyle.collectAsState()
    val bg by c.playerBgStyle.collectAsState()
    val seek by c.seekBarStyle.collectAsState()
    val cic by c.coverInCover.collectAsState()
    val queue by ps.queueStyle.flow.collectAsState()
    val title by ps.titlePos.flow.collectAsState()
    val play by ps.playShape.flow.collectAsState()
    val thumbName by ps.thumb.collectAsState()
    var dialog by remember { mutableStateOf("") }

    fun gate(min: Tier, name: String, action: () -> Unit) {
        if (tier.atLeast(min)) action() else Toast.makeText(ctx, "«$name» — с тарифа ${min.label}", Toast.LENGTH_SHORT).show()
    }

    Card {
        PLAYER_VIEWS.forEachIndexed { i, name ->
            SelectRow(name, view == i, PLAYER_VIEW_MIN[i].takeIf { !tier.atLeast(it) }, family, { PlayerViewScheme(i) }) {
                gate(PLAYER_VIEW_MIN[i], name) { c.setPlayerStyle(i) }
            }
        }
    }
    Label("Фон плеера", family)
    Card {
        BG_ORDER.forEach { id ->
            val min = BG_MIN[id] ?: Tier.FREE
            val name = BG_LABEL[id] ?: ""
            SelectRow(name, bg == id, min.takeIf { !tier.atLeast(it) }, family, { BgScheme(id) }) {
                gate(min, name) { c.setPlayerBgStyle(id) }
            }
        }
    }
    Card {
        InfoRow("Очередь", "Как выглядит очередь", family, { QueueScheme(queue) }) { dialog = "queue" }
        InfoRow("Заголовок", "Где стоит название трека", family, { TitleScheme(title) }) { dialog = "title" }
        InfoRow("Ползунок", "Вид полосы перемотки", family, { SeekMini(seek, accent) }, onSeek)
        InfoRow("Кнопка воспроизведения", "Форма кнопки воспроизведения", family, { PlaySchemeBox(play) }) { dialog = "play" }
        Row(Modifier.fillMaxWidth().rowLine().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                PText("Обложка в обложке", size = 16.sp, weight = FontWeight.SemiBold, family = family)
                PText("Показывать маленькую обложку в плеере", size = 12.sp, color = Color.White.copy(alpha = 0.6f), family = family)
            }
            Switch(checked = cic, onCheckedChange = { c.setCoverInCover(it) }, colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = accent))
        }
        if (tier.atLeast(Tier.APEX) && thumbName != null) {
            ValueRow("Свой бегунок", "Из библиотеки", thumbName ?: "", family) { ps.setThumb(null) }
        }
    }

    when (dialog) {
        "queue" -> ChoiceDialog("Очередь", QUEUE_LABELS, queue, family, accent, { ps.queueStyle.value = it }) { dialog = "" }
        "title" -> ChoiceDialog("Заголовок", TITLE_LABELS, title, family, accent, { ps.titlePos.value = it }) { dialog = "" }
        "play" -> ChoiceDialog("Кнопка воспроизведения", PLAY_LABELS, play, family, accent, { ps.playShape.value = it }) { dialog = "" }
    }
}

// ============================ МИНИ-ПЛЕЕР ============================

@Composable
private fun MiniScreen(c: ThemeController, accent: Color, family: FontFamily?) {
    val ps = c.player
    val style by ps.miniStyle.flow.collectAsState()
    val bg by ps.miniBg.flow.collectAsState()
    val cover by ps.miniCover.flow.collectAsState()
    val corner by ps.miniCorner.flow.collectAsState()
    val progress by ps.miniProgress.flow.collectAsState()
    var dialog by remember { mutableStateOf("") }

    Card { Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) { MiniScheme(style, 250.dp, 56.dp, accent, true) } }
    Label("Стиль", family)
    Card {
        MINI_STYLES.forEachIndexed { i, name ->
            SelectRow(name, style == i, null, family, { MiniScheme(i, 88.dp, 36.dp, accent, false) }) { ps.miniStyle.value = i }
        }
    }
    Card {
        ValueRow("Фон", "Фон мини-плеера", MINI_BG.getOrElse(bg) { "" }, family) { dialog = "bg" }
        ValueRow("Форма обложки", "Форма обложки в нём", MINI_COVER.getOrElse(cover) { "" }, family) { dialog = "cover" }
        ValueRow("Скругление границ", "Форма его краёв", MINI_CORNER.getOrElse(corner) { "" }, family) { dialog = "corner" }
        ValueRow("Индикаторы прогресса", "Где виден прогресс", MINI_PROGRESS.getOrElse(progress) { "" }, family) { dialog = "progress" }
    }
    when (dialog) {
        "bg" -> ChoiceDialog("Фон", MINI_BG, bg, family, accent, { ps.miniBg.value = it }) { dialog = "" }
        "cover" -> ChoiceDialog("Форма обложки", MINI_COVER, cover, family, accent, { ps.miniCover.value = it }) { dialog = "" }
        "corner" -> ChoiceDialog("Скругление границ", MINI_CORNER, corner, family, accent, { ps.miniCorner.value = it }) { dialog = "" }
        "progress" -> ChoiceDialog("Индикаторы прогресса", MINI_PROGRESS, progress, family, accent, { ps.miniProgress.value = it }) { dialog = "" }
    }
}

// ============================ ЖЕСТЫ ============================

@Composable
private fun GesturesScreen(c: ThemeController, accent: Color, family: FontFamily?) {
    val ps = c.player
    var dialog by remember { mutableStateOf("") }
    val actions = GestureAction.all.map { GestureAction.label(it) }

    fun pref(key: String): IntPref = when {
        key == "dbl" -> ps.tapDouble
        key == "tri" -> ps.tapTriple
        key.startsWith("l:") -> ps.swipe(key.removePrefix("l:"), true)
        else -> ps.swipe(key.removePrefix("r:"), false)
    }

    GestureSurface.all.forEach { s ->
        Label("Свайп · ${GestureSurface.label(s)}", family)
        Card {
            val l by ps.swipe(s, true).flow.collectAsState()
            val r by ps.swipe(s, false).flow.collectAsState()
            ValueRow("Влево", "", GestureAction.label(l), family) { dialog = "l:$s" }
            ValueRow("Вправо", "", GestureAction.label(r), family) { dialog = "r:$s" }
        }
    }
    Label("Нажатия по обложке", family)
    Card {
        val d by ps.tapDouble.flow.collectAsState()
        val t by ps.tapTriple.flow.collectAsState()
        ValueRow("Двойное нажатие", "", GestureAction.label(d), family) { dialog = "dbl" }
        ValueRow("Тройное нажатие", "", GestureAction.label(t), family) { dialog = "tri" }
    }
    PText(
        "Мини-плеер и плеер выполняют жесты сразу. «Библиотека» — свайп по основному экрану приложения, «Очередь» — по списку очереди.",
        size = 12.sp, color = Color.White.copy(alpha = 0.5f), family = family
    )
    if (dialog.isNotEmpty()) {
        val p = pref(dialog)
        ChoiceDialog("Действие", actions, GestureAction.all.indexOf(p.value).coerceAtLeast(0), family, accent, { p.value = GestureAction.all[it] }) { dialog = "" }
    }
}

// ============================ ОБЩИЕ ЭЛЕМЕНТЫ ============================

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(CardBg).border(1.dp, GlassRim, RoundedCornerShape(28.dp)), content = content)
}

@Composable
private fun Label(text: String, family: FontFamily?) {
    PText(text, size = 15.sp, color = Color.White.copy(alpha = 0.65f), family = family, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
}

@Composable
private fun Pill(text: String, accent: Color, family: FontFamily?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.clip(shape).background(accent.copy(alpha = 0.18f)).border(1.dp, accent, shape).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp)
    ) { PText(text, size = 13.sp, color = accent, weight = FontWeight.SemiBold, family = family) }
}

@Composable
private fun ValueRow(title: String, subtitle: String, value: String, family: FontFamily?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowLine().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            PText(title, size = 16.sp, weight = FontWeight.SemiBold, family = family)
            if (subtitle.isNotBlank()) PText(subtitle, size = 12.sp, color = Color.White.copy(alpha = 0.6f), family = family)
        }
        if (value.isNotBlank()) {
            PText(value, size = 14.sp, color = Color.White.copy(alpha = 0.8f), family = family, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = Color.White.copy(alpha = 0.6f))
    }
}

@Composable
private fun SelectRow(name: String, selected: Boolean, lock: Tier?, family: FontFamily?, preview: @Composable () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().rowLine().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp)
            .graphicsLayer { alpha = if (lock == null) 1f else 0.55f },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterStart) { preview() }
        PText(
            if (lock == null) name else "$name · ${lock.label}", size = 18.sp, family = family,
            weight = if (selected) FontWeight.Bold else null, modifier = Modifier.weight(1f).padding(start = 6.dp), maxLines = 1
        )
        if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun InfoRow(title: String, subtitle: String, family: FontFamily?, trailing: @Composable () -> Unit, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowLine().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            PText(title, size = 16.sp, weight = FontWeight.SemiBold, family = family)
            PText(subtitle, size = 12.sp, color = Color.White.copy(alpha = 0.6f), family = family)
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.width(88.dp).height(52.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.07f)),
            contentAlignment = Alignment.Center
        ) { trailing() }
    }
}

@Composable
private fun ChoiceDialog(title: String, options: List<String>, selected: Int, family: FontFamily?, accent: Color, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xFF111B18)).padding(vertical = 14.dp)
        ) {
            PText(title, size = 18.sp, weight = FontWeight.Bold, family = family, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEachIndexed { i, label ->
                    Row(
                        Modifier.fillMaxWidth().background(if (i == selected) accent.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onPick(i); onDismiss() }.padding(horizontal = 22.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PText(label, size = 16.sp, family = family, color = if (i == selected) accent else Color.White, weight = if (i == selected) FontWeight.Bold else null, modifier = Modifier.weight(1f))
                        if (i == selected) Icon(Icons.Rounded.Check, null, tint = accent)
                    }
                }
            }
        }
    }
}

// ============================ МИНИ-СХЕМЫ (визуальные превью) ============================

@Composable
private fun Bar(w: Dp, h: Dp = 3.dp, color: Color = SchemeLine) {
    Box(Modifier.width(w).height(h).clip(RoundedCornerShape(2.dp)).background(color))
}

@Composable
private fun PlayerViewScheme(kind: Int) {
    Box(Modifier.size(44.dp, 60.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF14201F)), contentAlignment = Alignment.TopCenter) {
        when (kind) {
            2 -> Box(Modifier.fillMaxWidth().height(36.dp).background(Brush.verticalGradient(listOf(SchemeFg, Color.Transparent))))
            else -> Unit
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 8.dp)) {
            when (kind) {
                1 -> Box(Modifier.size(24.dp).clip(CircleShape).background(SchemeFg))
                2 -> Spacer(Modifier.height(24.dp))
                else -> Box(Modifier.size(24.dp).clip(RoundedCornerShape(5.dp)).background(SchemeFg))
            }
            Spacer(Modifier.height(6.dp))
            Bar(24.dp); Spacer(Modifier.height(3.dp)); Bar(16.dp); Spacer(Modifier.height(6.dp)); Bar(30.dp, 2.dp)
        }
    }
}

@Composable
private fun BgScheme(id: Int) {
    val shape = RoundedCornerShape(10.dp)
    val bgModifier = when (id) {
        1 -> Modifier.background(Color(0xFF111A19))
        2 -> Modifier.background(Brush.verticalGradient(listOf(Color(0xFF16201F), Color(0xFF2B3E3E))))
        0 -> Modifier.background(Brush.linearGradient(listOf(Color(0xFF3B5A5A), Color(0xFF0F1B1A), Color(0xFF2F4B4B))))
        3 -> Modifier.background(Color(0xFF3A5558))
        else -> Modifier.background(Color(0xFF3B5555))
    }
    Box(Modifier.size(44.dp, 60.dp).clip(shape).then(bgModifier), contentAlignment = Alignment.TopCenter) {
        if (id == 3) {
            Box(Modifier.size(26.dp).align(Alignment.TopStart).padding(2.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)))
            Box(Modifier.size(24.dp).align(Alignment.BottomEnd).clip(CircleShape).background(Color.Black.copy(alpha = 0.18f)))
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 10.dp)) {
                Box(Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.22f)))
                Spacer(Modifier.height(18.dp))
                Bar(24.dp, 3.dp, Color.White.copy(alpha = 0.6f))
            }
        }
    }
}

@Composable
private fun QueueScheme(kind: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(if (kind == 1) 3.dp else 6.dp)) {
        repeat(if (kind == 1) 5 else 4) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (kind != 1) Box(Modifier.size(4.dp).clip(CircleShape).background(SchemeLine))
                Box(
                    Modifier.width(if (it % 2 == 0) 34.dp else 26.dp).height(if (kind == 2) 6.dp else 3.dp)
                        .clip(RoundedCornerShape(2.dp)).background(SchemeLine)
                )
            }
        }
    }
}

@Composable
private fun TitleScheme(pos: Int) {
    Column(Modifier.width(44.dp), horizontalAlignment = if (pos == 1) Alignment.Start else Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (pos == 2) Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(SchemeFg))
        Bar(34.dp, 3.dp, Color.White.copy(alpha = 0.7f)); Bar(22.dp, 3.dp)
    }
}

@Composable
private fun SeekMini(style: Int, accent: Color) {
    Box(Modifier.width(72.dp).height(30.dp)) {
        JarvisSeekBar(style = style, fraction = 0.5f, accent = accent, playing = false, thumb = null, interactive = false)
    }
}

@Composable
private fun PlaySchemeBox(shape: Int) {
    val sh: Shape = when (shape) { 1 -> CircleShape; 2 -> RoundedCornerShape(10.dp); 3 -> RoundedCornerShape(50); else -> CircleShape }
    if (shape == 0) {
        Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp))
    } else {
        Box(Modifier.width(if (shape == 3) 44.dp else 32.dp).height(32.dp).clip(sh).background(Color.White.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(20.dp))
        }
    }
}

/** Схема мини-плеера: 0 капсула, 1 стандартный, 2 минимализм, 3 колода. */
@Composable
private fun MiniScheme(kind: Int, w: Dp, h: Dp, accent: Color, showProgress: Boolean) {
    val shape: Shape = when (kind) { 1 -> RoundedCornerShape(h / 4); 3 -> RoundedCornerShape(h / 5); else -> RoundedCornerShape(50) }
    val container = if (kind == 2) Color.Transparent else SchemeBg
    Box(Modifier.width(w).height(h).clip(shape).background(container)) {
        if (showProgress && kind != 2) Box(Modifier.fillMaxHeight().width(w * 0.42f).background(SchemeFg.copy(alpha = 0.55f)))
        Row(Modifier.fillMaxSize().padding(horizontal = h / 6), verticalAlignment = Alignment.CenterVertically) {
            if (kind != 3) {
                val cs = h * 0.66f
                Box(Modifier.size(cs).clip(if (kind == 0) CircleShape else RoundedCornerShape(cs / 4)).background(SchemeFg))
                Spacer(Modifier.width(h / 5))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(h / 10)) {
                Box(Modifier.fillMaxWidth(0.6f).height(h / 10).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.7f)))
                Box(Modifier.fillMaxWidth(0.4f).height(h / 12).clip(RoundedCornerShape(2.dp)).background(SchemeLine))
            }
            Box(Modifier.size(h / 5).clip(CircleShape).background(SchemeLine))
            Spacer(Modifier.width(h / 6))
            Box(Modifier.size(h * 0.4f).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)))
        }
        if (kind == 1) Box(Modifier.align(Alignment.BottomStart).width(w * 0.4f).height(2.dp).background(accent))
    }
}
