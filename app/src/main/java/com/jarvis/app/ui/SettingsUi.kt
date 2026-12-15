package com.jarvis.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.R
import com.jarvis.app.model.LlmProvider
import com.jarvis.app.model.SettingsPage
import com.jarvis.app.ui.theme.J
import com.jarvis.app.ui.theme.paletteById
import com.jarvis.app.ui.theme.withAccent
import com.jarvis.app.vm.JarvisViewModel
import com.jarvis.app.vm.UiState

@Composable
fun SettingsScreen(state: UiState, vm: JarvisViewModel, modifier: Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.page != SettingsPage.ROOT) {
            TextButton(onClick = vm::backPage) { Text(stringResource(R.string.back)) }
        }
        when (state.page) {
            SettingsPage.ROOT -> Root(vm)
            SettingsPage.V6 -> V6SettingsPage(vm)
            SettingsPage.V8 -> V8SettingsPage()
            SettingsPage.VOICE -> VoicePage(state, vm)
            SettingsPage.LOOK -> LookPage(state, vm)
            SettingsPage.ISLAND -> IslandSettingsPage(state, vm)
            SettingsPage.WAKE -> WakePage(state, vm)
            SettingsPage.BRAIN -> BrainPage(state, vm)
            SettingsPage.IMAGES -> ImagesPage(state, vm)
            SettingsPage.AGENT -> AgentPage(state, vm)
            SettingsPage.PRIVACY -> PrivacyPage(state, vm)
            SettingsPage.DATA -> DataPage(state, vm)
            SettingsPage.DIAG -> DiagPage(state, vm)
            SettingsPage.ABOUT -> AboutPage(state, vm)
        }
    }
}

@Composable
private fun Root(vm: JarvisViewModel) {
    val j = J()
    Text("Настройки", color = j.accent, fontSize = 22.sp)
    listOf(
        SettingsPage.V6 to R.string.settings_v6,
        SettingsPage.V8 to R.string.settings_v8,
        SettingsPage.VOICE to R.string.settings_voice,
        SettingsPage.LOOK to R.string.settings_look,
        SettingsPage.ISLAND to R.string.settings_island,
        SettingsPage.WAKE to R.string.settings_wake,
        SettingsPage.BRAIN to R.string.settings_brain,
        SettingsPage.IMAGES to R.string.settings_images,
        SettingsPage.AGENT to R.string.settings_agent,
        SettingsPage.PRIVACY to R.string.settings_privacy,
        SettingsPage.DATA to R.string.settings_data,
        SettingsPage.DIAG to R.string.settings_diag,
        SettingsPage.ABOUT to R.string.settings_about
    ).forEach { (page, title) ->
        SectionCard {
            Text(stringResource(title), color = j.text, modifier = Modifier.fillMaxWidth().clickable { vm.openPage(page) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoicePage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    Text(stringResource(R.string.settings_voice), color = j.accent)
    Text(state.ttsStatus, color = j.muted, fontSize = 13.sp)
    Text("Пресет Birfort почти естественный: чуть ниже и ровнее, без «мультяшного робота». Настоящий голос берётся из системы. Голос из фильма сюда не вшит.", color = j.muted, fontSize = 12.sp)
    VoiceCloudPicker(vm)
    JOutlinedButton(onClick = vm::applyCalmVoice) { Text("Найти спокойный голос") }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("birfort" to "Birfort", "classic" to "Спокойный", "assistant" to "Ассистент", "friendly" to "Дружелюбный", "robot" to "Робот").forEach { (id, label) ->
            FilterChip(selected = state.preset == id, onClick = { vm.applyPreset(id) }, label = { Text(label) })
        }
    }
    Text("Скорость ${"%.2f".format(state.rate)}", color = j.text)
    Slider(value = state.rate, onValueChange = vm::setRate, valueRange = 0.6f..1.4f)
    Text("Высота ${"%.2f".format(state.pitch)}", color = j.text)
    Slider(value = state.pitch, onValueChange = vm::setPitch, valueRange = 0.6f..1.5f)
    JButton(onClick = vm::refreshVoices, colors = neonButton()) { Text("Обновить список голосов") }
    state.voices.forEach { name ->
        TextButton(onClick = { vm.setVoiceName(name) }) { Text(if (state.voiceName == name.substringBefore(" ·")) "● $name" else name) }
    }
    if (state.voices.isEmpty()) Text("Русских голосов пока не видно. Нажмите «Установить голоса».", color = j.warn, fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        JOutlinedButton(onClick = vm::previewVoice) { Text("Прослушать") }
        JOutlinedButton(onClick = vm::openTtsSettings) { Text("Установить голоса") }
    }
    Text("Сигналы синтезируются в приложении и не ставят чужую музыку на паузу.", color = j.muted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = { vm.playFx("activate") }) { Text("Тон") }
        TextButton(onClick = { vm.playFx("success") }) { Text("Успех") }
        TextButton(onClick = { vm.playFx("error") }) { Text("Ошибка") }
    }
    SettingSwitch("Озвучка", "Если выключить, ответы только текстом.", state.ttsEnabled, vm::setTts)
    Text("Краткость", color = j.text)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("short" to "Кратко", "normal" to "Нормально", "long" to "Подробно").forEach { (id, label) ->
            FilterChip(selected = state.brevity == id, onClick = { vm.setBrevity(id) }, label = { Text(label) })
        }
    }
    Text("Звуки синтезируются в приложении, чужую музыку не останавливают.", color = j.muted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("scifi" to "Sci-Fi", "soft" to "Мягкая", "minimal" to "Минимал", "off" to "Выкл").forEach { (id, label) ->
            FilterChip(selected = state.soundTheme == id, onClick = { vm.setSoundTheme(id) }, label = { Text(label) })
        }
    }
    Text("Громкость эффектов ${(state.fx * 100).toInt()}%", color = j.text)
    Slider(value = state.fx, onValueChange = vm::setFx, valueRange = 0f..1f)
    SettingSwitch("Вибрация", "Короткий отклик на события.", state.vibe, vm::setVibe)
    CustomSound(vm)
    Text("Необязательный облачный голос ElevenLabs. Ошибка сети сама вернёт системный TTS. Ключ только в SecureStore.", color = j.muted, fontSize = 12.sp)
    OutlinedTextField(state.elevenDraft, vm::setElevenDraft, Modifier.fillMaxWidth(), label = { Text(if (state.hasEleven) "Ключ сохранён, вставьте новый чтобы заменить" else "Ключ ElevenLabs") }, visualTransformation = PasswordVisualTransformation(), colors = fieldColors())
    Row {
        JButton(onClick = vm::saveEleven, colors = neonButton()) { Text("Сохранить") }
        TextButton(onClick = vm::loadElevenVoices) { Text("Список голосов") }
        TextButton(onClick = vm::clearEleven) { Text("Выключить") }
    }
    state.elevenVoices.forEach { row ->
        val id = row.substringBefore('\t')
        val name = row.substringAfter('\t')
        TextButton(onClick = { vm.setElevenVoice(id) }) { Text(if (state.elevenVoice == id) "● $name" else name) }
    }
}

@Composable
private fun CustomSound(vm: JarvisViewModel) {
    val ctx = LocalContext.current
    var event by remember { mutableStateOf("success") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            vm.setCustomSound(event, uri.toString())
        }
    }
    Text("Свой звук события", color = J().text)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("activate", "listen", "success", "error", "stop", "boot").forEach {
            TextButton(onClick = { event = it }) { Text(if (event == it) "● $it" else it) }
        }
    }
    JOutlinedButton(onClick = { pick.launch(arrayOf("audio/*")) }) { Text("Выбрать файл") }
    TextButton(onClick = { vm.setCustomSound(event, "") }) { Text("Убрать свой звук") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LookPage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    Text(stringResource(R.string.settings_look), color = j.accent)
    Text("Тема применяется сразу, без перезапуска. Карточка — образец палитры.", color = j.muted, fontSize = 12.sp)
    listOf(
        "arc" to "Arc Reactor",
        "stark" to "Stark",
        "matrix" to "Matrix",
        "amoled" to "Amoled Black",
        "day" to "День",
        "neon" to "Neon Night",
        "you" to "Material You"
    ).forEach { (id, label) ->
        ThemeCard(id, label, state.theme == id, state.accent) { vm.setTheme(id) }
    }
    Text("Акцент", color = j.text)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0, 0xFF3EE0FF.toInt(), 0xFFE5394A.toInt(), 0xFF39FF6A.toInt(), 0xFFE85DFF.toInt(), 0xFFFFC857.toInt()).forEach { color ->
            val c = if (color == 0) j.accent else Color(color)
            Text(
                if (color == 0) "авто" else " ",
                color = if (color == 0) j.bg else Color.Transparent,
                fontSize = 10.sp,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (color == 0) j.line else c)
                    .clickable { vm.setAccent(color) }
                    .padding(4.dp)
            )
        }
    }
    OrbStylePicker(state, vm)
    Text("Анимации", color = j.text)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("full" to "Полные", "save" to "Эконом", "off" to "Выкл").forEach { (id, label) ->
            FilterChip(selected = state.anim == id, onClick = { vm.setAnim(id) }, label = { Text(label) })
        }
    }
    Text("Шрифт ${(state.font * 100).toInt()}%", color = j.text)
    Slider(value = state.font, onValueChange = vm::setFont, valueRange = 0.85f..1.35f)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("compact" to "Плотнее", "normal" to "Обычно", "roomy" to "Свободнее").forEach { (id, label) ->
            FilterChip(selected = state.density == id, onClick = { vm.setDensity(id) }, label = { Text(label) })
        }
    }
}

@Composable
private fun ThemeCard(id: String, label: String, selected: Boolean, accent: Int, onClick: () -> Unit) {
    val base = if (id == "you") paletteById("arc") else paletteById(id)
    val colors = withAccent(base, if (accent == 0 || !selected) null else Color(accent))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.bg)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.accent else colors.line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(" ", modifier = Modifier.size(18.dp).clip(CircleShape).background(colors.accent))
            Text(label, color = colors.text)
            if (id == "you") Text("цвета Android 12+", color = colors.muted, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WakePage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    Text(stringResource(R.string.settings_wake), color = j.accent)
    Text(if (state.bgRunning) "Служба запущена. Движок: ${state.engine}" else "Служба не запущена. ${state.engine}", color = if (state.bgRunning) j.ok else j.warn)
    Text(state.modelNote, color = j.muted, fontSize = 13.sp)
    JButton(onClick = vm::toggleBackground, colors = neonButton()) { Text(if (state.bgRunning) "Остановить фон" else "Включить фон") }
    JButton(onClick = vm::downloadModel, colors = neonButton()) { Text("Скачать офлайн-модель") }
    WakeExtras()
    Text("Чувствительность слова. Это список написаний, не биометрия голоса.", color = j.text)
    Slider(value = state.sens, onValueChange = vm::setSens, valueRange = 0f..1f)
    Text("Личные варианты: ${state.wakes.joinToString().ifBlank { "нет" }}", color = j.muted, fontSize = 13.sp)
    Text("Ложных окон без команды: ${state.falseWakes}", color = j.muted, fontSize = 13.sp)
    TextButton(onClick = vm::resetFalse) { Text("Сбросить счётчик") }
    Text(state.calibHeard, color = j.accent2, fontSize = 13.sp)
    JButton(onClick = vm::startCalib, colors = neonButton()) { Text("Научи Джарвиса своему голосу") }
    if (state.calibStep >= 0) TextButton(onClick = vm::cancelCalib) { Text("Отменить калибровку") }
    SettingSwitch("Режим диалога", "После ответа ещё около 6 секунд слушает без слова «Джарвис».", state.dialog, vm::setDialog)
    InfoCard("Xiaomi: автозапуск и закрепление в недавних. Samsung: спящие приложения, не усыплять. Huawei: запуск приложений вручную. Oppo/Realme: автозапуск и расход батареи без ограничений. Это советы, Jarvis сам эти меню не открывает и блокировку экрана не обходит.")
}

@Composable
private fun BrainPage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    Text(stringResource(R.string.settings_brain), color = j.accent)
    Text(stringResource(R.string.cloud_notice), color = j.muted, fontSize = 12.sp)
    Text("Режим мозга", color = j.text)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("auto" to "Авто", "chat" to "Только чат", "commands" to "Только команды").forEach { (id, label) ->
            JOutlinedButton(onClick = { vm.setBrainMode(id) }) { Text(if (state.brainMode == id) "● $label" else label) }
        }
    }
    Text(
        when (state.brainMode) {
            "chat" -> "Только разговор. Фонарик и громкость из чата не выполнятся."
            "commands" -> "Всё, что не понял локальный разбор, уйдёт в план команд."
            else -> "Авто: вопрос останется разговором, явная команда выполнится."
        },
        color = j.muted,
        fontSize = 12.sp
    )
    OutlinedTextField(
        state.persona,
        vm::setPersona,
        Modifier.fillMaxWidth(),
        label = { Text("Промпт-персона чата") },
        placeholder = { Text("Пусто — спокойный Jarvis") },
        colors = fieldColors(),
        minLines = 2
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LlmProvider.entries.forEach { p ->
            JOutlinedButton(onClick = { vm.setProvider(p) }) { Text(if (state.provider == p) "● ${p.title}" else p.title) }
        }
    }
    OutlinedTextField(state.modelDraft, vm::setModelDraft, Modifier.fillMaxWidth(), label = { Text("Модель") }, colors = fieldColors())
    JButton(onClick = vm::saveModel, colors = neonButton()) { Text("Сохранить модель") }
    OutlinedTextField(
        state.keyDraft,
        vm::setKeyDraft,
        Modifier.fillMaxWidth(),
        label = { Text(if (state.hasKey) "Новый ключ" else "API-ключ") },
        visualTransformation = if (state.showKey) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
        colors = fieldColors()
    )
    Row {
        JButton(onClick = { vm.saveKey() }, colors = neonButton()) { Text("Сохранить ключ") }
        TextButton(onClick = vm::toggleShowKey) { Text(if (state.showKey) "Скрыть" else "Показать") }
        TextButton(onClick = vm::clearKey) { Text("Удалить") }
    }
    JButton(onClick = vm::probeKey, colors = neonButton()) { Text("Проверить ключ") }
    state.probeMessage?.let { Text(it, color = j.text) }
    SettingSwitch("Экономный режим", "Меньше контекста и короче ответ модели.", state.economy, vm::setEconomy)
    Text("Запросов к облаку за это хранение счётчика: ${state.sessionReqs}", color = j.muted, fontSize = 12.sp)
    Text("Макс. шагов агента: ${state.steps}", color = j.text)
    Slider(value = state.steps.toFloat(), onValueChange = { vm.setSteps(it.toInt()) }, valueRange = 4f..60f, steps = 55)
}

@Composable
private fun ImagesPage(state: UiState, vm: JarvisViewModel) {
    ChatSitesMusicSections()
    val j = J()
    Text("Claude картинки не рисует. Здесь отдельный ключ Gemini или Grok. Если поле пустое и основной провайдер совпадает, берётся его ключ. Нужен тариф с генерацией — иначе будет честная ошибка, не «готово».", color = j.muted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        JOutlinedButton(onClick = { vm.setImageProvider("gemini") }) { Text(if (state.imageProvider == "gemini") "● Gemini" else "Gemini") }
        JOutlinedButton(onClick = { vm.setImageProvider("grok") }) { Text(if (state.imageProvider == "grok") "● Grok" else "Grok") }
    }
    OutlinedTextField(state.imageModel, vm::setImageModel, Modifier.fillMaxWidth(), label = { Text("Модель картинок") }, colors = fieldColors())
    JButton(onClick = vm::saveImageModel, colors = neonButton()) { Text("Сохранить модель") }
    Text(
        if (state.imageProvider == "grok") "По умолчанию grok-imagine-image-2.0, эндпоинт api.x.ai/v1/images/generations."
        else "По умолчанию gemini-2.5-flash-image, эндпоинт generativelanguage generateContent.",
        color = j.muted,
        fontSize = 12.sp
    )
    OutlinedTextField(
        state.imageKeyDraft,
        vm::setImageKeyDraft,
        Modifier.fillMaxWidth(),
        label = { Text(if (state.hasImageKey) "Ключ картинок сохранён" else "Ключ картинок") },
        visualTransformation = PasswordVisualTransformation(),
        colors = fieldColors()
    )
    Row {
        JButton(onClick = vm::saveImageKey, colors = neonButton()) { Text("Сохранить ключ") }
        TextButton(onClick = vm::clearImageKey) { Text("Удалить") }
    }
    SettingSwitch("Улучшать запрос", "Текстовая модель расширяет короткую фразу перед рисованием.", state.enhancePrompt, vm::setEnhance)
    TextButton(onClick = vm::clearImages) { Text("Очистить картинки") }
}

@Composable
private fun AgentPage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    val ctx = LocalContext.current
    Text(stringResource(R.string.settings_agent), color = j.accent)
    Text(stringResource(R.string.a11y_desc), color = j.text, fontSize = 14.sp)
    Text(stringResource(R.string.a11y_restricted), color = j.warn, fontSize = 13.sp)
    Text("Telegram: ${state.telegramStatus}. Готов значит, что служба включена и клиент установлен. TDLib нет.", color = j.muted, fontSize = 13.sp)
    TgClientPicker()
    JOutlinedButton(onClick = { ctx.startActivity(com.jarvis.app.diag.Diagnostics.accessibilityIntent()) }) { Text("Открыть службы") }
    Text("Пауза перед отправкой: ${state.undoSec} с. Ноль — без ожидания, но это не то же самое, что выключить подтверждение.", color = j.text)
    Slider(value = state.undoSec.toFloat(), onValueChange = { vm.setUndoSec(it.toInt()) }, valueRange = 0f..10f, steps = 9)
    SettingSwitch("Разрешить читать сообщения", "Текст с экрана чата уйдёт в облако для пересказа, если есть ключ.", state.readMsg, vm::setReadMsg)
    SettingSwitch("Без плашки отмены", "Отдельное явное разрешение слать сразу. По умолчанию выключено.", state.skipConfirm, vm::setSkipConfirm)
    SettingSwitch("Субтитры агента", "Короткая строка, что он делает.", state.subtitles, vm::setSubtitles)
    Text("Журнал нажатий", color = j.text)
    state.agentLog.takeLast(12).forEach { Text(it, color = j.muted, fontSize = 12.sp) }
    TextButton(onClick = vm::clearAgentLog) { Text("Очистить журнал агента") }
}

@Composable
private fun PrivacyPage(state: UiState, vm: JarvisViewModel) {
    VaultSection()
    val j = J()
    Text(stringResource(R.string.settings_privacy), color = j.accent)
    Text(stringResource(R.string.cloud_notice), color = j.text, fontSize = 14.sp)
    Text("Агент не работает в банковских и платёжных приложениях и не пишет в поля паролей. Дополнительный запрет — пакеты через запятую.", color = j.muted, fontSize = 13.sp)
    OutlinedTextField(state.blocked, vm::setBlocked, Modifier.fillMaxWidth(), label = { Text("Запрещённые пакеты") }, colors = fieldColors())
    JButton(onClick = vm::clearJournal, colors = neonButton()) { Text("Очистить журнал команд") }
    TextButton(onClick = vm::clearChat) { Text("Очистить чат") }
    TextButton(onClick = vm::resetPrefs) { Text("Сбросить настройки (ключи останутся)") }
}

@Composable
private fun DataPage(state: UiState, vm: JarvisViewModel) {
    MemorySection()
    ScenariosSection()
    val j = J()
    var alias by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("contact") }
    Text(stringResource(R.string.settings_data), color = j.accent)
    Text("Обращение", color = j.text)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("neutral" to "Нейтрально", "sir" to "Сэр", "miss" to "Мисс", "name" to "По имени").forEach { (id, label) ->
            JOutlinedButton(onClick = { vm.setAddress(id) }) { Text(if (state.address == id) "● $label" else label) }
        }
    }
    OutlinedTextField(state.userName, vm::setUserName, Modifier.fillMaxWidth(), label = { Text("Имя") }, colors = fieldColors())
    OutlinedTextField(state.greeting, vm::setGreeting, Modifier.fillMaxWidth(), label = { Text("Приветствие при запуске") }, colors = fieldColors())
    Text("Алиас: контакт (мама → @username или имя), приложение (музыка → Spotify), плейлист.", color = j.muted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("contact", "app", "playlist").forEach {
            TextButton(onClick = { kind = it }) { Text(if (kind == it) "● $it" else it) }
        }
    }
    OutlinedTextField(alias, { alias = it }, Modifier.fillMaxWidth(), label = { Text("Как говорю") }, colors = fieldColors())
    OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text("Куда ведёт") }, colors = fieldColors())
    JButton(onClick = { vm.addAlias(kind, alias, value); alias = ""; value = "" }, colors = neonButton()) { Text("Добавить") }
    state.aliases.forEach { item ->
        TextButton(onClick = { vm.removeAlias(item) }) { Text("${item.kind}: ${item.alias} → ${item.value}  ✕") }
    }
}

@Composable
private fun DiagPage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    Text(stringResource(R.string.settings_diag), color = j.accent)
    TextButton(onClick = vm::reloadDiag) { Text("Обновить") }
    PermissionHealthPanel()
    if (state.diag.isEmpty()) Text("Откройте ещё раз или нажмите обновить.", color = j.muted)
    state.diag.forEach { row ->
        val mark = when (row.level) {
            "ok" -> "✅"
            "warn" -> "⚠️"
            else -> "❌"
        }
        SectionCard {
            Text("$mark ${row.title}", color = j.text)
            Text(row.detail, color = j.muted, fontSize = 13.sp)
            if (row.fixable) TextButton(onClick = { vm.fix(row.id) }) { Text(stringResource(R.string.fix)) }
        }
    }
}

@Composable
private fun AboutPage(state: UiState, vm: JarvisViewModel) {
    val ctx = LocalContext.current
    val j = J()
    val version = remember {
        try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
    Text("Birfort $version", color = j.accent, fontSize = 22.sp)
    Text("Чат, картинки, темы, голос и системный «Динамический остров» (настройки: Настройки → Динамический остров). Текст уходит в облако выбранного ИИ. Команды вроде фонарика и громкости выполняются на телефоне. Фон и агент экрана в этой сборке есть, но работают только с выданными разрешениями и не изображают успех.", color = j.text, fontSize = 14.sp)
    Text("Запросов за сессию счётчика: ${state.sessionReqs}", color = j.muted)
    UpdatesSection()
    CrashSection()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(vm.exportRaw().toByteArray()) }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            vm.importRaw(text)
        }
    }
    JButton(onClick = { export.launch("jarvis-settings.json") }, colors = neonButton()) { Text("Экспорт настроек") }
    JOutlinedButton(onClick = { import.launch(arrayOf("application/json", "text/plain")) }) { Text("Импорт настроек") }
    Text("В файле нет ключей ИИ, картинок и ElevenLabs.", color = j.muted, fontSize = 12.sp)
}
