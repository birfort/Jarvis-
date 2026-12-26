package com.jarvis.app.ui

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import android.Manifest
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.font.FontWeight
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.JarvisApp
import com.jarvis.app.island.CallWatcher
import com.jarvis.app.island.EdgeLight
import com.jarvis.app.island.IslandApi
import com.jarvis.app.island.IslandPrefs
import com.jarvis.app.island.QuickTiles
import com.jarvis.app.ui.theme.J
import com.jarvis.app.vm.JarvisViewModel
import com.jarvis.app.vm.UiState

private sealed class Row2
private class Sw(val key: String, val label: String) : Row2()
private class Sl(val key: String, val label: String, val min: Float, val max: Float, val unit: String, val decimals: Int = 0) : Row2()
private class Ch(val key: String, val label: String, val options: List<Pair<String, String>>, val numeric: Boolean = false) : Row2()
private class Tx(val key: String, val label: String, val refresh: Boolean = false) : Row2()
private class Nt(val text: String) : Row2()
private object ColorRow : Row2()
private class Md(val key: String, val label: String) : Row2()
private class Sec(val title: String, val rows: List<Row2>)

private val sections = listOf(
    Sec("Звонки и будильник", listOf(
        Sw("callIsland", "Показывать звонки в острове"),
        Sw("autoSpeaker", "Громкая связь при разговоре"),
        Sw("callSwap", "Поменять кнопки «Ответить» / «Сбросить» (если перепутаны)"),
        Sw("alarmIsland", "Показывать сработавший будильник"),
        Ch("airMode", "Воздушная тревога", listOf("banner" to "Баннер 4 сек", "ignore" to "Игнорировать")),
        Ch("alarmGuard", "Анти-автопилот будильника", listOf("button" to "Обычная кнопка", "math" to "Пример")),
        Sw("sunrise", "Рассветное свечение за 15 минут до будильника")
    )),
    Sec("Неоновая рамка экрана (v7.0)", listOf(
        Sw("screenGlow", "Рамка при SMS и сообщениях (гаснет сама)"),
        Sw("glowCall", "Рамка во время звонков: горит до конца разговора"),
        Ch("glowStyleNotify", "Стиль для уведомлений", EdgeLight.styles),
        Ch("glowStyleCall", "Стиль для звонков", EdgeLight.styles),
        Sl("glowThick", "Толщина рамки", 1f, 10f, " dp", 1),
        Sl("glowSpeed", "Скорость вращения и бега", 0.3f, 3f, "x", 1),
        Sl("glowVoice", "Сила пульсации от голоса", 0f, 2.5f, "x", 1),
        Sw("glowVoiceReact", "Пульсация от частот голоса 300–3400 Гц (Visualizer)"),
        Sw("glowFallback", "Резервная речевая динамика, если прошивка не отдаёт аудио звонка"),
        Nt("Состояние звонка берётся из телефона, режима аудио и уведомлений Telegram, exteraGram, AyuGram, WhatsApp, Discord. Анализ частот нужен разрешение на микрофон; на части прошивок GSM-звонок для него недоступен, тогда включается резервный режим.")
    )),
    Sec("Окно, вибрация и эффекты", listOf(
        Sw("belowCutout", "Под вырезом камеры (не мешать шторке)"),
        Sw("thinFs", "Тонкая строка поверх полноэкранного видео и игр"),
        Sw("imeCollapse", "Сворачивать остров, когда открыта клавиатура"),
        Sw("winLegacy", "Старый режим окна (если капсула съехала)"),
        Ch("landscape", "В альбомном режиме", listOf("alpha" to "Полупрозрачный", "corner" to "Сдвинуть в угол", "hide" to "Скрыть", "off" to "Без изменений")),
        Sw("hapOn", "Виброотклик"),
        Ch("hapStyle", "Стиль вибрации", listOf("click" to "Чёткий щелчок", "double" to "Двойной импульс", "soft" to "Мягкий пульс", "off" to "Выкл")),
        Sw("sfx", "Лёгкие звуки (не в беззвучном режиме и DND)"),
        Sw("spectrumRing", "Спектральный ободок прогресса"),
        Sw("bassPulse", "Микро-импульс капсулы в удар баса"),
        Sw("edgeWave", "Бегущая цветная волна по контуру (плеер)"),
        Sl("beatTh", "Порог удара баса", 1.1f, 2.0f, "x", 2),
        Sw("tapFx", "Пружина и неоновый блик при нажатии"),
        Sw("aura", "Edge Aura Pulse при уведомлениях"),
        Sw("edgePulse", "Цветовой импульс контура для фоновых уведомлений"),
        Sw("idleCore", "Ядро Джарвиса в ожидании (остров всегда виден)"),
        Sw("whisper", "Режим «Шёпот»: долгое нажатие по раскрытому острову"),
        Sw("teletype", "Ответы Джарвиса телетайпом"),
        Sw("otp", "Коды подтверждения (OTP): показывать и копировать")
    )),
    Sec("Размер и вид капсулы", listOf(
        Sl("scale", "Масштаб капсулы", 0.70f, 1.30f, "x", 2),
        Sl("restW", "Ширина в покое", 150f, 300f, " dp"),
        Sl("corner", "Скругление углов", 12f, 32f, " dp"),
        Sl("offY", "Смещение по вертикали Y", -20f, 45f, " dp"),
        Sl("offX", "Смещение по горизонтали X", -150f, 150f, " dp"),
        Sl("touchZone", "Зона нажатия под капсулой", 0f, 40f, " dp"),
        Sl("bgAlpha", "Прозрачность фона стекла", 0.5f, 1f, "", 2),
        Sl("borderW", "Толщина неоновой обводки", 0f, 3f, " dp", 1),
        Sl("glowI", "Интенсивность свечения", 0f, 100f, " %"),
        ColorRow
    )),
    Sec("Волна, эквалайзер и физика", listOf(
        Ch("waveStyle", "Стиль волны", listOf("dots" to "Точечная матрица", "sine" to "Плавная волна", "bars" to "Бары", "ring" to "Кольцо", "none" to "Скрыть")),
        Sw("spectrum", "Реальный аудио-спектр (Visualizer)"),
        Sl("waveSens", "Чувствительность к басу", 0.5f, 2.5f, "x", 1),
        Sl("animSpeed", "Скорость анимации", 0.5f, 2f, "x", 1),
        Sw("physics", "Физика капли при свайпе"),
        Sw("vinyl", "Крутящийся винил со скретч-перемоткой"),
        Sw("voiceWave", "Голосовая волна Джарвиса по нижней грани капсулы"),
        Sw("glitch", "RGB-глитч при смене состояний"),
        Ch("spring", "Жёсткость пружины", listOf("soft" to "Мягкая", "bouncy" to "Упругая", "instant" to "Мгновенная")),
        Ch("fps", "Частота кадров", listOf("auto" to "Авто 60 FPS", "eco30" to "Эконом 30 FPS")),
        Sw("idleShow", "Показывать плеер в простое"),
        Sw("autoHideOn", "Автоскрытие при паузе"),
        Sl("autoHideSec", "Скрывать через", 3f, 60f, " с")
    )),
    Sec("Жесты по капсуле", listOf(
        Ch("dbl", "Двойной тап", listOf("rec" to "Диктофон хуков", "track" to "Что играет?", "voice" to "Голосовой ввод", "qr" to "QR из буфера", "quick" to "Быстрые действия", "whisper" to "Режим «Шёпот»", "expand" to "Развернуть", "none" to "Ничего")),
        Ch("long", "Долгое зажатие", listOf("xray" to "X-Ray экрана", "lookup" to "Карманный пробив", "pin" to "Закреплённая заметка", "qr" to "QR из буфера", "quick" to "Быстрые действия", "whisper" to "Режим «Шёпот»", "dimmer" to "Супер-диммер", "open" to "Открыть Birfort", "none" to "Ничего")),
        Sw("swipeH", "Свайп влево-вправо (листание виджетов)"),
        Sw("swipeUp", "Свайп вверх (свернуть / смахнуть)"),
        Sw("swipeDown", "Свайп вниз (быстрые действия)")
    )),
    Sec("Музыка и караоке", listOf(
        Sw("vocalSync", "Синхронизация текста по вокалу (тексты без таймкодов)"),
        Sw("autoColor", "Авто-цвет под обложку"),
        Sl("colorSat", "Насыщенность цвета обложки", 0f, 2f, "x", 1),
        Ch("lyricMode", "Текст песни", listOf("three" to "3 строки караоке", "full" to "Весь текст (5 строк)", "hide" to "Скрыть")),
        Sw("miniCover", "Обложка в мини-режиме"),
        Sw("videoTrans", "Автоперевод субтитров видео в шторке"),
        Nt("Субтитры читаются с экрана через службу доступности; их текст отправляется на translate.googleapis.com.")
    )),
    Sec("Что играет? (Track ID)", listOf(
        Sl("idSec", "Длительность прослушивания", 3f, 8f, " с"),
        Tx("auddKey", "Ключ AudD (необязательно)"),
        Sw("idLyrics", "Сразу искать текст"),
        Sw("idSave", "Сохранять треки в историю"),
        Nt("Запись идёт с микрофона. Внутренний звук (AudioPlaybackCapture) пока не подключён.")
    )),
    Sec("Карманный пробив (Lookup)", listOf(
        Sw("lkAuto", "Реагировать на буфер обмена"),
        Sw("lkPhone", "Номера телефонов"),
        Sw("lkIp", "IP и домены"),
        Sw("lkUser", "@username"),
        Sw("lkPing", "Проверять пинг"),
        Sl("lkHide", "Скрывать карточку через", 5f, 20f, " с")
    )),
    Sec("Умный буфер и X-Ray", listOf(
        Sw("clipLinks", "Ссылки YouTube, SoundCloud, TikTok"),
        Sw("clipFix", "Код и ошибки: «Пофиксить ИИ»"),
        Sw("clipTranslate", "Автоперевод скопированного иностранного текста"),
        Nt("Скопированный текст отправляется на translate.googleapis.com, пока включён автоперевод."),
        Sw("clipAny", "Показывать карточку для любого текста («В QR»)"),
        Sw("pocket", "Карман-переносчик (копить до 5 фрагментов)"),
        Sl("clipN", "Размер истории буфера", 5f, 20f, " шт."),
        Ch("xrayFmt", "Формат X-Ray", listOf("gist" to "Краткая суть", "translate" to "Перевод на русский", "detail" to "Подробный разбор"))
    )),
    Sec("ИИ-ответы в пушах", listOf(
        Sw("aiReply", "Быстрые ответы-чипсы"),
        Nt("Текст входящего сообщения уходит в вашу ИИ-модель, пока включено."),
        Ch("aiStyle", "Стиль ответов", listOf("lively" to "Живой короткий", "neutral" to "Нейтральный", "business" to "Деловой")),
        Ch("aiCount", "Количество подсказок", listOf("2" to "2", "3" to "3"), numeric = true),
        Sl("msgSec", "Время показа пуша", 3f, 12f, " с")
    )),
    Sec("GitHub Actions, доставка и батарея", listOf(
        Sw("ghOn", "Трекер сборок GitHub Actions"),
        Tx("ghRepo", "Репозиторий (владелец/имя)", refresh = true),
        Sw("trackers", "Трекер такси и доставки"),
        Sw("battery", "Предупреждение о низком заряде"),
        Sl("batTh", "Порог батареи", 10f, 25f, " %")
    )),
    Sec("Режим в дороге и спидометр", listOf(
        Sw("roadManual", "Режим «В дороге» (вручную)"),
        Sw("roadAuto", "Автозапуск по скорости"),
        Sl("roadTh", "Порог скорости", 30f, 120f, " км/ч"),
        Sw("roadReply", "Автоответ на сообщения в дороге"),
        Ch("roadKind", "Что отправлять", listOf("template" to "Шаблон", "ai" to "Ответ ИИ")),
        Tx("roadTemplate", "Текст шаблона автоответа"),
        Ch("roadSend", "Когда отправлять", listOf("now" to "Сразу", "timer5" to "С отсчётом 5 сек")),
        Nt("Нужно разрешение на геолокацию: кнопка в карточке острова на главном экране. Обводка краснеет при превышении порога.")
    ))
)

private val modules = listOf(
    "music" to "Плеер", "lyrics" to "Текст песен (караоке)", "calls" to "Входящие звонки",
    "messages" to "Сообщения", "system" to "Таймеры, запись, загрузки", "charge_bt" to "Зарядка и Bluetooth",
    "voice" to "Голосовой ввод", "answer" to "Карточка ответа ИИ", "site" to "Генерация сайтов"
)

private val swatches = listOf(0xFF3EE0FF, 0xFFFF2D95, 0xFF30D158, 0xFFFFD60A, 0xFFFF453A, 0xFFBF5AF2, 0xFFFF9F0A, 0xFFFFFFFF)

private fun labelOf(row: Row2): String = when (row) {
    is Sw -> row.label
    is Sl -> row.label
    is Ch -> row.label + " " + row.options.joinToString(" ") { it.second }
    is Tx -> row.label
    is Nt -> row.text
    ColorRow -> "Цвет капсулы"
    is Md -> row.label
}

private val allSections = sections + Sec(
    "Что показывать в острове",
    modules.map { Md(it.first, it.second) } +
        Nt("Подтверждение шагов агента («Отмена» / «Сразу») отключить нельзя: это защита.")
)

private val presets = listOf(
    "micro" to "Микро-минимал", "cyber" to "Кибер-неон 60 FPS", "mono" to "Строгий монохром",
    "max" to "Максимум функций", "camCenter" to "Камера по центру", "camLeft" to "Камера слева", "drop" to "Капля"
)

@Composable
fun IslandSettingsPage(state: UiState, vm: JarvisViewModel, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val j = J()
    var ver by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var openSet by rememberSaveable { mutableStateOf(allSections.first().title) }
    val q = query.trim()
    val shown = remember(q) {
        allSections.mapNotNull { sec ->
            val rows = if (q.isEmpty() || sec.title.contains(q, true)) sec.rows
            else sec.rows.filter { labelOf(it).contains(q, true) }
            if (rows.isEmpty()) null else sec to rows
        }
    }

    Box(modifier.fillMaxWidth()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "title", contentType = "header") {
                Box(Modifier.seasonDrift()) {
                    SectionCard {
                        Text("Динамический остров", color = j.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        Text("Изменения применяются сразу.", color = j.muted, fontSize = 12.sp)
                        OutlinedTextField(
                            query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            placeholder = { Text("Поиск по настройкам острова") },
                            trailingIcon = if (query.isEmpty()) null else {
                                { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Очистить", tint = j.muted) } }
                            },
                            colors = fieldColors()
                        )
                    }
                }
            }
            if (q.isEmpty() || "чёрный ящик черный история уведомления blackbox".contains(q.trim(), true)) {
                item(key = "blackBox", contentType = "blackBox") { BlackBoxCard() }
            }
            if (q.isEmpty()) {
                item(key = "presets", contentType = "presets") {
                    Box(Modifier.seasonDrift()) {
                        SectionCard {
                            Text("Пресеты", color = j.accent, fontWeight = FontWeight.SemiBold)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                presets.forEach { (k, label) ->
                                    Chip(label, false) {
                                        IslandPrefs.setAll(ctx, IslandPrefs.preset(k))
                                        ver++
                                    }
                                }
                                Chip("Сбросить по умолчанию", false) {
                                    IslandPrefs.reset(ctx)
                                    ver++
                                }
                            }
                        }
                    }
                }
                item(key = "panel", contentType = "panel") { IslandPanel(state.aliases, vm, showSettingsButton = false) }
                item(key = "weather", contentType = "weather") { IslandWeatherCard() }
                item(key = "glowPermission", contentType = "permission") { GlowPermissionCard() }
                item(key = "islandStatus", contentType = "status") { IslandStatusCard() }
            }
            if (shown.isEmpty()) item(key = "empty", contentType = "empty") { Text("Ничего не найдено", color = j.muted) }

            items(shown, key = { "sec:" + it.first.title }, contentType = { "section" }) { (sec, rows) ->
                val opened = q.isNotEmpty() || sec.title in openSet.split('|')
                val first = sec.title == allSections.first().title
                Box(Modifier.seasonDrift(enabled = first && opened)) {
                    SectionCard {
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = q.isEmpty()) {
                                val list = openSet.split('|')
                                openSet = (if (sec.title in list) list - sec.title else list + sec.title).joinToString("|")
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(sec.title, color = j.accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(rows.count { it !is Nt }.toString(), color = j.muted, fontSize = 12.sp)
                            Text(if (opened) "▲" else "▼", color = j.muted, fontSize = 12.sp)
                        }
                        if (opened) rows.forEach { row ->
                            Box(Modifier.fillMaxWidth().height(0.5.dp).background(j.text.copy(alpha = 0.12f)))
                            RowView(row, ver)
                        }
                    }
                }
            }

            if (q.isEmpty()) {
                item(key = "quickTiles", contentType = "quickTiles") { QuickTilesCard(ver) }
                item(key = "exchange", contentType = "exchange") { ExchangeCard { ver++ } }
                item(key = "tracks", contentType = "history") { TrackHistoryCard() }
                item(key = "clips", contentType = "history") { ClipHistoryCard() }
            }
            item(key = "actions", contentType = "actions") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JButton(onClick = { (ctx.applicationContext as? JarvisApp)?.let { IslandApi.test(it) } }, colors = neonButton()) {
                        Text("Тест острова")
                    }
                    JOutlinedButton(onClick = { EdgeLight.test(ctx) }) { Text("Тест рамки звонка") }
                    JOutlinedButton(onClick = vm::backPage) { Text("Назад") }
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val j = J()
    val shape = RoundedCornerShape(50)
    Text(
        label,
        color = if (selected) j.accent else j.text,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.clip(shape)
            .background(if (selected) j.accent.copy(alpha = 0.18f) else Color.Transparent)
            .border(1.dp, if (selected) j.accent else j.muted.copy(alpha = 0.4f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

@Composable
private fun IslandWeatherCard() {
    val app = LocalContext.current.applicationContext as JarvisApp
    val j = J()
    SeasonPrefs.init(app)
    SectionCard {
        SettingSwitch("Погода в острове", "", SeasonPrefs.island, SeasonPrefs::setIslandEnabled)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("auto" to "Авто", "off" to "Выкл", "winter" to "Снег", "spring" to "Сакура", "rain" to "Дождь", "autumn" to "Осень")
                .forEach { (id, label) -> Chip(label, SeasonPrefs.mode == id) { SeasonPrefs.setSeasonMode(id) } }
        }
        Text("Режим общий для всего приложения.", color = j.muted, fontSize = 12.sp)
    }
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = J().text, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun RowView(row: Row2, ver: Int) {
    val ctx = LocalContext.current
    val j = J()
    when (row) {
        is Sw -> {
            var on by remember(row.key, ver) { mutableStateOf(IslandPrefs.b(row.key)) }
            SwitchLine(row.label, on) {
                on = it
                IslandPrefs.set(ctx, row.key, it)
            }
        }
        is Md -> {
            var on by remember(row.key, ver) { mutableStateOf(IslandPrefs.module(row.key)) }
            SwitchLine(row.label, on) {
                on = it
                IslandPrefs.setModule(ctx, row.key, it)
            }
        }
        is Sl -> {
            var v by remember(row.key, ver) { mutableFloatStateOf(IslandPrefs.f(row.key)) }
            val shown = if (row.decimals == 0) v.toInt().toString() else "%.${row.decimals}f".format(v)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.label, color = j.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(
                    shown + row.unit, color = j.accent, fontSize = 12.sp,
                    modifier = Modifier.clip(CircleShape).background(j.accent.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
            Slider(
                value = v.coerceIn(row.min, row.max),
                onValueChange = { v = it },
                valueRange = row.min..row.max,
                onValueChangeFinished = { IslandPrefs.set(ctx, row.key, v) }
            )
        }
        is Ch -> {
            var cur by remember(row.key, ver) {
                mutableStateOf(if (row.numeric) IslandPrefs.i(row.key).toString() else IslandPrefs.s(row.key))
            }
            Text(row.label, color = j.text, fontSize = 13.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.options.forEach { (value, label) ->
                    Chip(label, cur == value) {
                        cur = value
                        IslandPrefs.set(ctx, row.key, if (row.numeric) value.toFloat() else value)
                    }
                }
            }
        }
        is Tx -> {
            var text by rememberSaveable(row.key, ver, key = "tx-${row.key}-$ver") { mutableStateOf(IslandPrefs.s(row.key)) }
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(),
                label = { Text(row.label) }, colors = fieldColors(), singleLine = false, maxLines = 3
            )
            TextButton(onClick = { IslandPrefs.set(ctx, row.key, text.trim(), refresh = row.refresh) }) { Text("Сохранить") }
        }
        is Nt -> Text(row.text, color = j.muted, fontSize = 12.sp)
        ColorRow -> {
            var custom by remember(ver) { mutableStateOf(IslandPrefs.b("customColorOn")) }
            var color by remember(ver) { mutableIntStateOf(IslandPrefs.i("customColor")) }
            Text("Цвет капсулы", color = j.text, fontSize = 13.sp)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Chip("Как цвет темы", !custom) {
                    custom = false
                    IslandPrefs.set(ctx, "customColorOn", false)
                }
                swatches.forEach { c ->
                    val on = custom && color == c.toInt()
                    Box(
                        Modifier.size(40.dp)
                            .border(2.dp, if (on) j.text else Color.Transparent, CircleShape)
                            .padding(5.dp).clip(CircleShape).background(Color(c))
                            .clickable {
                                custom = true
                                color = c.toInt()
                                IslandPrefs.setAll(ctx, mapOf("customColor" to c.toInt(), "customColorOn" to true))
                            }
                    )
                }
            }
        }
    }
}


private fun readClipboard(ctx: android.content.Context): String = try {
    (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
        .primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
} catch (_: Exception) {
    ""
}

private fun writeClipboard(ctx: android.content.Context, text: String) {
    try {
        (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
            .setPrimaryClip(android.content.ClipData.newPlainText("birfort", text))
    } catch (_: Exception) {
    }
}

private fun Modifier.tile(accent: Color): Modifier = this
    .clip(RoundedCornerShape(16.dp))
    .background(accent.copy(alpha = 0.06f))
    .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
    .padding(10.dp)

@Composable
private fun ExchangeCard(onImported: () -> Unit) {
    val ctx = LocalContext.current
    val j = J()
    var msg by remember { mutableStateOf("") }
    SectionCard {
        Text("Экспорт и импорт настроек", color = j.accent, fontWeight = FontWeight.SemiBold)
        Text("Настройки копируются коротким JSON-кодом через буфер обмена.", color = j.muted, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JOutlinedButton(onClick = {
                writeClipboard(ctx, IslandPrefs.exportJson())
                msg = "Код настроек скопирован в буфер."
            }) { Text("Экспорт") }
            JOutlinedButton(onClick = {
                val ok = IslandPrefs.importJson(ctx, readClipboard(ctx))
                msg = if (ok) "Настройки импортированы." else "В буфере нет корректного кода настроек."
                if (ok) onImported()
            }) { Text("Импорт") }
        }
        if (msg.isNotBlank()) Text(msg, color = j.text, fontSize = 12.sp)
    }
}

@Composable
private fun TrackHistoryCard() {
    val ctx = LocalContext.current
    val j = J()
    var items by remember { mutableStateOf(com.jarvis.app.island.TrackHistory.all(ctx)) }
    val fmt = remember { java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault()) }
    SectionCard {
        Text("История треков · ${items.size}", color = j.accent, fontWeight = FontWeight.SemiBold)
        if (items.isEmpty()) Text("Пока пусто. Двойной тап по острову → «Что играет?».", color = j.muted, fontSize = 12.sp)
        items.take(30).forEach { e ->
            Column(Modifier.fillMaxWidth().tile(j.accent)) {
                Text(e.artist + " — " + e.title, color = j.text, fontSize = 14.sp)
                Text(fmt.format(java.util.Date(e.time)), color = j.muted, fontSize = 11.sp)
                Row {
                    TextButton(onClick = { writeClipboard(ctx, e.artist + " — " + e.title) }) { Text("Копировать") }
                    TextButton(onClick = {
                        try {
                            val url = e.link.ifBlank { "https://www.google.com/search?q=" + android.net.Uri.encode(e.artist + " " + e.title) }
                            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) {
                        }
                    }) { Text("Поиск") }
                }
            }
        }
        if (items.isNotEmpty()) {
            JOutlinedButton(onClick = {
                com.jarvis.app.island.TrackHistory.clear(ctx)
                items = emptyList()
            }) { Text("Очистить историю") }
        }
    }
}

@Composable
private fun ClipHistoryCard() {
    val ctx = LocalContext.current
    val j = J()
    var items by remember { mutableStateOf(com.jarvis.app.island.IslandClip.historyItems()) }
    SectionCard {
        Text("Буфер (только в памяти) · ${items.size}", color = j.accent, fontWeight = FontWeight.SemiBold)
        Text("Хранится, пока приложение работает, на диск не пишется.", color = j.muted, fontSize = 12.sp)
        if (items.isEmpty()) Text("Пока пусто.", color = j.muted, fontSize = 12.sp)
        items.take(20).forEach { text ->
            Column(Modifier.fillMaxWidth().tile(j.accent)) {
                Text(text.replace('\n', ' ').take(90), color = j.text, fontSize = 13.sp)
                Row {
                    TextButton(onClick = { writeClipboard(ctx, text) }) { Text("Копировать") }
                    TextButton(onClick = { (ctx.applicationContext as? JarvisApp)?.let { com.jarvis.app.island.IslandClip.showQr(it, text) } }) { Text("В QR") }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JOutlinedButton(onClick = { items = com.jarvis.app.island.IslandClip.historyItems() }) { Text("Обновить") }
            JOutlinedButton(onClick = {
                com.jarvis.app.island.IslandClip.clearHistory()
                items = emptyList()
            }) { Text("Очистить") }
        }
    }
}


@Composable
private fun AppPickerDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val apps = remember {
        val pm = ctx.packageManager
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }
    val j = J()
    var find by remember { mutableStateOf("") }
    val list = apps.filter { it.second.contains(find.trim(), true) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = j.bg,
        titleContentColor = j.text,
        textContentColor = j.text,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
        title = { Text("Выберите приложение") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Поиск приложения") }, colors = fieldColors())
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(list, key = { it.first }, contentType = { "app" }) { (pkg, label) ->
                        Text(label, color = j.text, modifier = Modifier.fillMaxWidth().clickable { onPick(pkg) }.padding(vertical = 10.dp))
                    }
                }
                if (list.isEmpty()) Text("Ничего не найдено", color = j.muted)
            }
        }
    )
}

/** Кнопки быстрого управления: включение, порядок (2–6 плиток) и выбор приложения для запуска. */
@Composable
private fun QuickTilesCard(ver: Int) {
    val ctx = LocalContext.current
    val j = J()
    var enabled by remember(ver) { mutableStateOf(QuickTiles.enabled()) }
    var msg by remember(ver) { mutableStateOf("") }
    var picker by remember { mutableStateOf(false) }
    var app by remember(ver) { mutableStateOf(IslandPrefs.s("quickApp")) }
    fun save(list: List<String>) {
        enabled = list
        IslandPrefs.set(ctx, "quickTiles", list.joinToString(","), refresh = false)
    }
    if (picker) {
        AppPickerDialog(
            onPick = {
                app = it
                IslandPrefs.set(ctx, "quickApp", it, refresh = false)
                picker = false
            },
            onDismiss = { picker = false }
        )
    }
    SectionCard {
        Text("Быстрые кнопки · ${enabled.size}/6", color = j.accent, fontWeight = FontWeight.SemiBold)
        Text("Свайп вниз по острову. Включите от 2 до 6 плиток и расположите их по порядку.", color = j.muted, fontSize = 12.sp)
        val appCtx = ctx.applicationContext as com.jarvis.app.JarvisApp
        val catalog = remember(ver) { QuickTiles.catalogAll(appCtx) }
        catalog.sortedBy { (id, _) -> enabled.indexOf(id).let { if (it < 0) 1000 else it } }.forEach { (id, label) ->
            val on = id in enabled
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = j.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                if (on) {
                    val idx = enabled.indexOf(id)
                    TextButton(onClick = {
                        if (idx > 0) save(enabled.toMutableList().also { it.add(idx - 1, it.removeAt(idx)) })
                    }) { Text("▲") }
                    TextButton(onClick = {
                        if (idx < enabled.size - 1) save(enabled.toMutableList().also { it.add(idx + 1, it.removeAt(idx)) })
                    }) { Text("▼") }
                }
                Switch(checked = on, onCheckedChange = { want ->
                    if (want && enabled.size >= 6) {
                        msg = "Максимум 6 плиток. Сначала отключите другую."
                    } else if (!want && enabled.size <= 2) {
                        msg = "Нужно оставить минимум 2 плитки."
                    } else {
                        msg = ""
                        save(if (want) enabled + id else enabled - id)
                    }
                })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Приложение для запуска: " + (if (app.isBlank()) "не выбрано" else com.jarvis.app.island.IslandUtil.appLabel(ctx, app)),
                color = j.text, fontSize = 13.sp, modifier = Modifier.weight(1f)
            )
            JOutlinedButton(onClick = { picker = true }) { Text("Выбрать") }
        }
        if (msg.isNotBlank()) Text(msg, color = j.muted, fontSize = 12.sp)
        JOutlinedButton(onClick = {
            save(QuickTiles.DEFAULT.split(','))
            msg = ""
        }) { Text("По умолчанию") }
    }
}


@Composable
private fun IslandStatusCard() {
    val ctx = LocalContext.current
    val j = J()
    var tick by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    fun has(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    val listener = remember(tick) {
        android.provider.Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
            .orEmpty().contains(ctx.packageName + "/")
    }
    val overlay = remember(tick) { android.provider.Settings.canDrawOverlays(ctx) }
    val answer = remember(tick) { has(Manifest.permission.ANSWER_PHONE_CALLS) }
    val phone = remember(tick) { has(Manifest.permission.READ_PHONE_STATE) }
    val log = remember(tick) { com.jarvis.app.island.IslandActionLog.read(ctx) }
    fun mark(ok: Boolean) = if (ok) "✅ " else "❌ "
    SectionCard {
        Text("Статус острова", color = j.accent)
        Text(mark(listener) + "Доступ к уведомлениям", color = j.muted, fontSize = 13.sp)
        Text(mark(overlay) + "Поверх других окон", color = j.muted, fontSize = 13.sp)
        Text(mark(answer) + "Ответ на вызовы", color = j.muted, fontSize = 13.sp)
        Text(mark(phone) + "Состояние телефона", color = j.muted, fontSize = 13.sp)
        if (!answer || !phone) {
            JButton(onClick = {
                launcher.launch(arrayOf(Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_PHONE_STATE))
            }, colors = neonButton()) { Text("Разрешить вызовы") }
        }
        JButton(onClick = {
            ctx.startActivity(android.content.Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + ctx.packageName)
            ))
        }, colors = neonButton()) { Text("Настройки приложения") }
        Text("Последние действия острова", color = j.accent)
        if (log.isEmpty()) Text("Пока пусто", color = j.muted, fontSize = 12.sp)
        log.forEach { Text(it, color = j.muted, fontSize = 11.sp) }
    }
}

/** v7.0: без READ_PHONE_STATE рамка видит звонки только по аудио-режиму и уведомлениям. */
@Composable
private fun GlowPermissionCard() {
    val ctx = LocalContext.current
    val j = J()
    var granted by remember {
        mutableStateOf(ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) {
            CallWatcher.stop()
            CallWatcher.start(ctx)
        }
    }
    // разрешение могли выдать или отозвать в системных настройках
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val now = ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        if (now && !granted) {
            CallWatcher.stop()
            CallWatcher.start(ctx)
        }
        granted = now
    }
    if (granted) return
    SectionCard {
        Text("Рамка звонка: доступ к состоянию телефона", color = j.accent)
        Text(
            "Без этого разрешения обычные GSM-звонки определяются хуже (по режиму аудио). Мессенджеры работают и так.",
            color = j.muted, fontSize = 12.sp
        )
        JButton(onClick = { launcher.launch(Manifest.permission.READ_PHONE_STATE) }, colors = neonButton()) {
            Text("Разрешить")
        }
    }
}
