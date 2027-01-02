package com.jarvis.app.ui.catalog

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.Switch
import com.jarvis.app.ui.obsidian
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import android.widget.Toast
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.jarvis.app.music.MultiSourceMusicRepository
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.cloud.Tier
import com.jarvis.app.island.Entitlements
import com.jarvis.app.music.MusicConfig
import com.jarvis.app.music.MusicSource
import com.jarvis.app.ui.al
import com.jarvis.app.ui.glass
import com.jarvis.app.ui.theme.J
import kotlin.math.cos
import kotlin.math.sin

fun MusicSource.shortLabel(): String = when (this) {
    MusicSource.YOUTUBE -> "YouTube"
    MusicSource.SOUNDCLOUD -> "SoundCloud"
    MusicSource.SPOTIFY -> "Spotify"
    MusicSource.DEEZER -> "Deezer"
    MusicSource.APPLE -> "Apple"
    MusicSource.YANDEX -> "Yandex"
    MusicSource.VK -> "VK"
    MusicSource.AUDIUS -> "Audius"
    MusicSource.LOCAL -> "Моя"
}

/** Иконка источника, нарисованная кодом: никаких ассетов и лишних зависимостей. */
@Composable
fun SourceIcon(source: MusicSource, size: Dp, modifier: Modifier = Modifier) {
    if (source == MusicSource.VK) {
        Box(
            modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(Color(0xFF0077FF)),
            contentAlignment = Alignment.Center
        ) {
            Text("VK", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.44f).sp, maxLines = 1)
        }
        return
    }
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        when (source) {
            MusicSource.YOUTUBE -> {
                drawRoundRect(Color(0xFFFF0000), Offset(0f, 4.5f * u), Size(24f * u, 15f * u), CornerRadius(4.5f * u))
                val p = Path().apply {
                    moveTo(9.6f * u, 8.8f * u); lineTo(9.6f * u, 15.2f * u); lineTo(15.4f * u, 12f * u); close()
                }
                drawPath(p, Color.White)
            }
            MusicSource.SOUNDCLOUD -> {
                val c = Color(0xFFFF7700)
                drawCircle(c, 5f * u, Offset(15.2f * u, 12.2f * u))
                drawCircle(c, 3.4f * u, Offset(10.6f * u, 14.4f * u))
                drawRoundRect(c, Offset(7.4f * u, 13.2f * u), Size(14.4f * u, 5.2f * u), CornerRadius(2.6f * u))
                for (i in 0..2) drawLine(c, Offset((2.6f + i * 1.6f) * u, (12f - i * 0.4f) * u), Offset((2.6f + i * 1.6f) * u, 18.2f * u), 1.1f * u, StrokeCap.Round)
            }
            MusicSource.SPOTIFY -> {
                drawCircle(Color(0xFF1ED760), 12f * u, Offset(12f * u, 12f * u))
                val k = Color(0xFF0B0E10)
                fun arc(y0: Float, bend: Float, x0: Float, x1: Float, w: Float) {
                    val p = Path().apply { moveTo(x0 * u, y0 * u); quadraticTo(12f * u, (y0 - bend) * u, x1 * u, (y0 + 1.2f) * u) }
                    drawPath(p, k, style = Stroke(w * u, cap = StrokeCap.Round))
                }
                arc(9.2f, 3.2f, 6.2f, 17.8f, 2.2f)
                arc(12.6f, 2.4f, 7f, 16.9f, 1.8f)
                arc(15.7f, 1.6f, 7.9f, 15.9f, 1.5f)
            }
            MusicSource.DEEZER -> {
                drawCircle(Color(0xFFA238FF), 12f * u, Offset(12f * u, 12f * u))
                for (i in 0..2) drawLine(Color.White, Offset(6.6f * u, (8.4f + i * 3.6f) * u), Offset(17.4f * u, (8.4f + i * 3.6f) * u), 1.9f * u, StrokeCap.Round)
            }
            MusicSource.APPLE -> {
                drawRoundRect(Color(0xFFFA2D55), Offset.Zero, Size(24f * u, 24f * u), CornerRadius(6f * u))
                drawCircle(Color.White, 2.8f * u, Offset(9.6f * u, 16.4f * u))
                drawLine(Color.White, Offset(11.7f * u, 16.4f * u), Offset(11.7f * u, 6.8f * u), 1.8f * u, StrokeCap.Round)
                drawLine(Color.White, Offset(11.7f * u, 6.8f * u), Offset(16.8f * u, 5.8f * u), 2.4f * u, StrokeCap.Round)
            }
            MusicSource.YANDEX -> star(Color(0xFFFFD21E), 12f * u, 5.2f * u, 10)
            MusicSource.LOCAL -> {
                // «моя музыка»: серый диск с нотой (трек из старого хранилища, без площадки)
                drawCircle(Color(0xFF7C8798), 12f * u, Offset(12f * u, 12f * u))
                drawCircle(Color.White, 2.6f * u, Offset(10f * u, 16.2f * u))
                drawLine(Color.White, Offset(12.3f * u, 16f * u), Offset(12.3f * u, 7.2f * u), 1.6f * u, StrokeCap.Round)
                drawLine(Color.White, Offset(12.3f * u, 7.2f * u), Offset(16.4f * u, 8.6f * u), 1.6f * u, StrokeCap.Round)
            }
            MusicSource.VK -> Unit
            MusicSource.AUDIUS -> {
                drawCircle(Color(0xFF7E1BCC), 12f * u, Offset(12f * u, 12f * u))
                val a = Path().apply { moveTo(12f * u, 5.5f * u); lineTo(18.5f * u, 17f * u); lineTo(5.5f * u, 17f * u); close() }
                drawPath(a, Color.White, style = Stroke(2f * u, cap = StrokeCap.Round))
            }
        }
    }
}

private fun DrawScope.star(color: Color, outer: Float, inner: Float, points: Int) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val p = Path()
    for (i in 0 until points * 2) {
        val r = if (i % 2 == 0) outer else inner
        val a = Math.PI * i / points - Math.PI / 2
        val x = cx + (r * cos(a)).toFloat()
        val y = cy + (r * sin(a)).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    drawPath(p, color)
}

/**
 * Капсула справа от строки поиска: 1–3 иконки рядом в одной стеклянной пилюле. Когда выбрано больше трёх (APEX),
 * показываются первые три и счётчик «+N»: капсула не растёт во всю ширину строки поиска.
 */
@Composable
fun SourceCapsule(sources: List<MusicSource>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val j = J()
    val shape = RoundedCornerShape(50)
    val shown = sources.take(CAPSULE_ICONS)
    val extra = sources.size - shown.size
    Row(
        modifier
            .animateContentSize()
            .height(52.dp)
            .obsidian(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp)
            .semantics { contentDescription = "Источники: " + sources.joinToString { it.shortLabel() } },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        shown.forEach { s -> key(s) { SourceIcon(s, 26.dp) } }
        if (extra > 0) CText("+$extra", size = 15.sp, weight = FontWeight.SemiBold, color = j.accent)
    }
}

private const val CAPSULE_ICONS = 3

/**
 * Логика выбора. Выбранный источник снимается (единственный снять нельзя). Если лимит [max] исчерпан, самый старый
 * выбор вытесняется новым; у APEX лимита нет (max = Int.MAX_VALUE), там вытеснения не бывает.
 */
internal fun toggleSource(cur: List<MusicSource>, s: MusicSource, max: Int): List<MusicSource> = when {
    s in cur -> if (cur.size > 1) cur - s else cur
    cur.size < max -> cur + s
    else -> cur.drop(cur.size - max + 1) + s
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcePickerSheet(
    selected: List<MusicSource>,
    onChange: (List<MusicSource>) -> Unit,
    onDismiss: () -> Unit
) {
    val j = J()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val tier by Entitlements.tierFlow.collectAsState()
    // FREE: даём «выбрать» вторую площадку по лимиту CORE: экран поиска покажет плашку тарифов вместо молчаливого отказа
    val max = MusicConfig.maxActiveFor(if (tier == Tier.FREE) Tier.CORE else tier)
    val ctx = LocalContext.current
    val config = remember { MultiSourceMusicRepository.get(ctx.applicationContext).config }
    val keysVersion by config.keysVersion.collectAsState()
    val all = remember(keysVersion) { config.availableSources }
    var showKeys by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = Color(0xFF0B0E10).copy(alpha = 0.97f),
        scrimColor = Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CText("Источники", size = 20.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (tier == Tier.APEX) {
                    val allOn = selected.size >= all.size
                    CText(
                        if (allOn) "Только одна" else "Выбрать все",
                        size = 14.sp, color = j.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onChange(if (allOn) listOf(selected.first()) else all) }
                            .padding(8.dp)
                    )
                }
            }
            CText(
                when (tier) {
                    Tier.FREE -> "Одна площадка. Несколько сразу — с тарифа CORE"
                    Tier.CORE -> "Выбери до трёх: выдача объединится. Без лимита — на APEX"
                    Tier.APEX -> "Любое число площадок сразу: выдача объединится"
                },
                size = 12.sp, color = j.muted, maxLines = 2
            )
            Spacer(Modifier.height(6.dp))
            all.forEach { s ->
                val on = s in selected
                val shape = RoundedCornerShape(18.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (on) j.accent.al(0.12f) else Color.White.copy(alpha = 0.04f))
                        .border(1.dp, if (on) j.accent.al(0.55f) else Color.White.copy(alpha = 0.08f), shape)
                        .clickable { onChange(toggleSource(selected, s, max)) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SourceIcon(s, 30.dp)
                    Spacer(Modifier.size(16.dp))
                    CText(s.shortLabel(), size = 17.sp, modifier = Modifier.weight(1f))
                    if (on) Icon(Icons.Rounded.Check, contentDescription = "Выбрано", tint = j.accent, modifier = Modifier.size(24.dp))
                }
            }
            listOf(MusicSource.SPOTIFY, MusicSource.YANDEX, MusicSource.VK).filter { it !in all }.forEach { s ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = 0.5f }
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .clickable { showKeys = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SourceIcon(s, 30.dp)
                    Spacer(Modifier.size(16.dp))
                    CText(s.shortLabel(), size = 17.sp, modifier = Modifier.weight(1f))
                    CText("нужен ключ", size = 12.sp, color = j.muted)
                }
            }
            Spacer(Modifier.height(6.dp))
            ApiSettingsEntry(onClick = { showKeys = true })
            if (showKeys) SourceSettingsSheet(onDismiss = { showKeys = false })
        }
    }
}

/** Пункт «Настройка источников (API)»: открывает окно ключей. Используется в шторке источников и под сообщением об ошибке 403. */
@Composable
fun ApiSettingsEntry(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val j = J()
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .glass(shape, dark = true, tint = j.accent.al(0.05f), strength = 0.4f)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Settings, contentDescription = null, tint = j.accent, modifier = Modifier.size(26.dp))
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            CText("Дополнительно (свои ключи)", size = 16.sp, weight = FontWeight.SemiBold)
            CText("Spotify, VK, Яндекс и режим без цензуры", size = 12.sp, color = j.muted)
        }
    }
}

/**
 * Окно ключей в общем стеклянном стиле: Spotify Client ID / Secret (developer.spotify.com), токен VK и необязательный
 * токен Яндекса. Значения хранятся в зашифрованном хранилище (MusicConfig); после сохранения токены каталогов и кэш
 * выдачи сбрасываются, так что новый поиск идёт уже с ключами.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceSettingsSheet(onDismiss: () -> Unit) {
    val j = J()
    val ctx = LocalContext.current
    val repo = remember { MultiSourceMusicRepository.get(ctx.applicationContext) }
    val config = repo.config
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uri = LocalUriHandler.current

    var spId by remember { mutableStateOf(config.spotifyClientId) }
    var spSecret by remember { mutableStateOf(config.spotifyClientSecret) }
    var vk by remember { mutableStateOf(config.vkToken) }
    var ya by remember { mutableStateOf(config.yandexToken) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = Color(0xFF0B0E10).copy(alpha = 0.97f),
        scrimColor = Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CText("Дополнительно (свои ключи)", size = 20.sp, weight = FontWeight.Bold)
            CText(
                "YouTube, SoundCloud, Deezer, Apple Music и Audius работают без ключей.",
                size = 12.sp, color = j.muted, maxLines = 3
            )

            val uncensored by config.preferUncensored.collectAsState()
            Row(verticalAlignment = Alignment.CenterVertically) {
                CText("Оригиналы без цензуры (E)", size = 16.sp, modifier = Modifier.weight(1f))
                Switch(checked = uncensored, onCheckedChange = { config.setPreferUncensored(it); repo.clearSearchCache() })
            }

            // «Проверить» сначала сохраняет введённые ключи: каталоги читают их из настроек
            val saveKeys = {
                config.spotifyClientId = spId
                config.spotifyClientSecret = spSecret
                config.vkToken = vk
                config.yandexToken = ya
                repo.clearSearchCache()
            }

            KeySection("Spotify", icon = { SourceIcon(MusicSource.SPOTIFY, 24.dp) }, filled = spId.isNotBlank() && spSecret.isNotBlank()) {
                KeyField("Client ID", spId, { spId = it })
                KeyField("Client Secret", spSecret, { spSecret = it }, secret = true)
                LinkChip("Получить ключи: developer.spotify.com") { runCatching { uri.openUri("https://developer.spotify.com/dashboard") } }
                CText("Web API отдаёт не больше 10 элементов на тип.", size = 12.sp, color = j.muted, maxLines = 2)
                SourceTest(MusicSource.SPOTIFY, repo, saveKeys)
            }
            KeySection("VK Музыка", icon = { SourceIcon(MusicSource.VK, 24.dp) }, filled = vk.isNotBlank()) {
                KeyField("Токен пользователя (access_token)", vk, { vk = it }, secret = true)
                CText("Нужен токен пользователя с доступом к аудио: поиск по VK без него не работает.", size = 12.sp, color = j.muted, maxLines = 3)
                SourceTest(MusicSource.VK, repo, saveKeys)
            }
            KeySection("Яндекс Музыка", icon = { SourceIcon(MusicSource.YANDEX, 24.dp) }, filled = ya.isNotBlank()) {
                KeyField("OAuth-токен", ya, { ya = it }, secret = true)
                SourceTest(MusicSource.YANDEX, repo, saveKeys)
            }

            val shape = RoundedCornerShape(50)
            Box(
                Modifier.fillMaxWidth().height(52.dp)
                    .clip(shape).background(j.accent.al(0.9f))
                    .clickable {
                        saveKeys()
                        Toast.makeText(ctx, "Ключи сохранены", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    },
                contentAlignment = Alignment.Center
            ) { CText("Сохранить", size = 17.sp, weight = FontWeight.Bold, color = Color(0xFF0B0E10)) }
        }
    }
}

@Composable
private fun SourceTest(source: MusicSource, repo: MultiSourceMusicRepository, save: () -> Unit) {
    val j = J()
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    CText(if (busy) "Проверяю…" else "Проверить", size = 14.sp, color = j.accent,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = !busy) {
            save()
            busy = true
            status = null
            scope.launch {
                status = repo.testSource(source) ?: "Работает"
                busy = false
            }
        }.padding(vertical = 8.dp))
    status?.let { CText(it, size = 12.sp, color = if (it == "Работает") Color(0xFF3DDC84) else j.warn, maxLines = 3) }
}

@Composable
private fun KeySection(title: String, icon: @Composable () -> Unit, filled: Boolean, content: @Composable () -> Unit) {
    val j = J()
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth()
            .glass(shape, dark = true, tint = j.accent.al(0.04f), strength = 0.35f)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(Modifier.size(10.dp))
            CText(title, size = 16.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            CText(if (filled) "задан" else "не задан", size = 12.sp, color = if (filled) j.accent else j.muted)
        }
        content()
    }
}

@Composable
private fun KeyField(label: String, value: String, onChange: (String) -> Unit, secret: Boolean = false) {
    val j = J()
    val clipboard = LocalClipboardManager.current
    var visible by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CText(label, size = 12.sp, color = j.muted)
        Row(
            Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = value,
                onValueChange = { onChange(it.replace("\n", "").replace(" ", "")) },
                singleLine = true,
                textStyle = TextStyle(color = j.text, fontSize = 15.sp),
                cursorBrush = SolidColor(j.accent),
                visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.weight(1f).padding(vertical = 14.dp)
            )
            if (secret) {
                CText(if (visible) "скрыть" else "показать", size = 12.sp, color = j.muted,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { visible = !visible }.padding(8.dp))
            }
            CText("вставить", size = 12.sp, color = j.accent,
                modifier = Modifier.clip(RoundedCornerShape(10.dp))
                    .clickable { clipboard.getText()?.text?.let { onChange(it.trim().replace("\n", "").replace(" ", "")) } }
                    .padding(8.dp))
        }
    }
}

@Composable
private fun LinkChip(text: String, onClick: () -> Unit) {
    val j = J()
    CText(text, size = 13.sp, color = j.accent,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 6.dp))
}

/** Компактные чипы неответивших источников и «Повторить». Остальная выдача остаётся на экране. */
@Composable
fun SourceStatusRow(failures: List<String>, onRetry: () -> Unit) {
    val j = J()
    val shape = RoundedCornerShape(50)
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        failures.forEach {
            CText(it, size = 12.sp, color = j.warn, maxLines = 2,
                modifier = Modifier.glass(shape, dark = true, tint = j.warn.al(0.08f), strength = 0.35f)
                    .padding(horizontal = 12.dp, vertical = 6.dp))
        }
        CText("↻ Повторить", size = 13.sp, color = j.accent,
            modifier = Modifier.clip(shape).clickable(onClick = onRetry).padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

/** Заглушки строк на время первого ответа. */
@Composable
fun SearchSkeleton() {
    val alpha by rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.05f,
        targetValue = 0.14f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
        label = "skeletonAlpha"
    )
    val color = Color.White
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).graphicsLayer { this.alpha = alpha }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(26.dp)).background(color))
        repeat(6) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(color))
                Spacer(Modifier.size(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.height(14.dp).fillMaxWidth(0.7f).clip(RoundedCornerShape(7.dp)).background(color))
                    Box(Modifier.height(11.dp).fillMaxWidth(0.4f).clip(RoundedCornerShape(6.dp)).background(color))
                }
            }
        }
    }
}
