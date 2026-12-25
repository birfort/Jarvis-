package com.jarvis.app.ui

import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.AutoAwesome
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    androidx.compose.runtime.SideEffect { SeasonPrefs.syncAnim() }
    Box(modifier) {
        // у острова свой LazyColumn: внешний verticalScroll ему противопоказан
        if (state.page == SettingsPage.ISLAND) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Header(state.page, vm)
                IslandSettingsPage(state, vm, Modifier.weight(1f))
            }
        } else {
            // ключ по странице: у каждой своя позиция прокрутки
            androidx.compose.runtime.key(state.page) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Header(state.page, vm)
                    when (state.page) {
                        SettingsPage.ROOT -> Root(vm)
                        SettingsPage.V6 -> V6SettingsPage(vm)
                        SettingsPage.V8 -> V8SettingsPage()
                        SettingsPage.VOICE -> VoicePage(state, vm)
                        SettingsPage.LOOK -> LookPage(state, vm)
                        SettingsPage.ISLAND -> Unit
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
        }
    }
}

private fun titleOf(page: SettingsPage): Int = when (page) {
    SettingsPage.ROOT, SettingsPage.V6 -> R.string.settings_v6
    SettingsPage.V8 -> R.string.settings_v8
    SettingsPage.VOICE -> R.string.settings_voice
    SettingsPage.LOOK -> R.string.settings_look
    SettingsPage.ISLAND -> R.string.settings_island
    SettingsPage.WAKE -> R.string.settings_wake
    SettingsPage.BRAIN -> R.string.settings_brain
    SettingsPage.IMAGES -> R.string.settings_images
    SettingsPage.AGENT -> R.string.settings_agent
    SettingsPage.PRIVACY -> R.string.settings_privacy
    SettingsPage.DATA -> R.string.settings_data
    SettingsPage.DIAG -> R.string.settings_diag
    SettingsPage.ABOUT -> R.string.settings_about
}

@Composable
private fun Header(page: SettingsPage, vm: JarvisViewModel) {
    val j = J()
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (page != SettingsPage.ROOT) {
            IconButton(
                onClick = vm::backPage,
                modifier = Modifier.size(40.dp).clip(CircleShape).border(1.dp, j.accent.copy(alpha = 0.5f), CircleShape)
            ) { Icon(Icons.Rounded.ArrowBack, stringResource(R.string.back), tint = j.accent) }
        }
        Text(
            if (page == SettingsPage.ROOT) "Настройки" else stringResource(titleOf(page)),
            color = j.text, fontSize = if (page == SettingsPage.ROOT) 26.sp else 19.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

private class Entry(val page: SettingsPage, val icon: androidx.compose.ui.graphics.vector.ImageVector, val color: Long, val desc: String, val keys: String)

private val Categories = listOf(
    "ИИ и голос" to listOf(
        Entry(SettingsPage.BRAIN, Icons.Rounded.AutoAwesome, 0xFF3EE0FF, "Модель, ключ, персона", "модель ключ ии персона"),
        Entry(SettingsPage.VOICE, Icons.Rounded.RecordVoiceOver, 0xFFE85DFF, "Озвучка, сигналы, вибрация", "голос озвучка звук вибрация"),
        Entry(SettingsPage.WAKE, Icons.Rounded.Mic, 0xFF39FF6A, "Слово активации и фон", "слово фон прослушка"),
        Entry(SettingsPage.IMAGES, Icons.Rounded.PermMedia, 0xFFFFC857, "Чат, сайты, музыка, картинки", "картинки сайт музыка чат"),
        Entry(SettingsPage.V6, Icons.Rounded.Memory, 0xFF7C8CFF, "Ядро и генераторы", "память характер бип crm")
    ),
    "Остров и автоматизация" to listOf(
        Entry(SettingsPage.ISLAND, Icons.Rounded.Call, 0xFF3EE0FF, "Звонки, тревоги, рамка", "остров звонок тревога рамка будильник"),
        Entry(SettingsPage.AGENT, Icons.Rounded.SmartToy, 0xFFFF8A5C, "Действия на экране", "агент телеграм экран"),
        Entry(SettingsPage.V8, Icons.Rounded.Bolt, 0xFF39FF6A, "Сценарии, профиль, бэкап", "сценарий пресет бэкап профиль")
    ),
    "Оформление и данные" to listOf(
        Entry(SettingsPage.LOOK, Icons.Rounded.Palette, 0xFFE85DFF, "Темы, шрифт, погода", "тема цвет шрифт анимация снег погода сакура дождь"),
        Entry(SettingsPage.DATA, Icons.Rounded.Person, 0xFFFFC857, "Имя и алиасы", "имя алиас приветствие"),
        Entry(SettingsPage.PRIVACY, Icons.Rounded.Lock, 0xFFFF5C7A, "Запреты и очистка", "пакеты журнал очистить")
    ),
    "Система" to listOf(
        Entry(SettingsPage.DIAG, Icons.Rounded.HealthAndSafety, 0xFF39FF6A, "Разрешения и ошибки", "разрешения ошибки диагностика"),
        Entry(SettingsPage.ABOUT, Icons.Rounded.Info, 0xFF9AA8BC, "Обновления и перенос настроек", "обновление экспорт импорт версия")
    )
)

@Composable
private fun Root(vm: JarvisViewModel) {
    val j = J()
    var query by remember { mutableStateOf("") }
    Box(Modifier.seasonDrift(cornerRadiusDp = 16.dp)) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
            shape = RoundedCornerShape(16.dp),
            placeholder = { Text("Поиск по настройкам") },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = j.muted) },
            trailingIcon = if (query.isEmpty()) null else {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Очистить", tint = j.muted) } }
            },
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF14191F).copy(alpha = if (j.dark) 0.88f else 0f),
                unfocusedContainerColor = Color(0xFF111519).copy(alpha = if (j.dark) 0.82f else 0f),
                focusedBorderColor = j.accent.copy(alpha = 0.8f),
                unfocusedBorderColor = j.text.copy(alpha = 0.10f),
                focusedTextColor = j.text,
                unfocusedTextColor = j.text,
                cursorColor = j.accent,
                focusedPlaceholderColor = j.muted,
                unfocusedPlaceholderColor = j.muted
            )
        )
    }
    val q = query.trim()
    val titles = SettingsPage.entries.associateWith { stringResource(titleOf(it)) }
    val shown = Categories.map { (name, list) ->
        name to list.filter {
            q.isEmpty() || titles.getValue(it.page).contains(q, true) || it.keys.contains(q, true)
        }
    }.filter { it.second.isNotEmpty() }
    if (shown.isEmpty()) Text("Ничего не найдено", color = j.muted)
    shown.forEachIndexed { index, (name, list) ->
        Box(Modifier.seasonDrift(enabled = index < 3)) {
            SectionCard {
                Text(name, color = j.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                list.forEachIndexed { i, e ->
                    if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 50.dp).height(0.5.dp).background(j.text.copy(alpha = 0.07f)))
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.openPage(e.page) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val c = Color(e.color)
                        Box(
                            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(c.copy(alpha = 0.14f))
                                .border(1.dp, c.copy(alpha = 0.28f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) { Icon(e.icon, null, tint = c, modifier = Modifier.size(21.dp)) }
                        Column(Modifier.weight(1f)) {
                            Text(titles.getValue(e.page), color = j.text, fontSize = 15.sp)
                            Text(e.desc, color = j.muted, fontSize = 12.sp)
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = j.muted.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Block(title: String, content: @Composable () -> Unit) {
    SectionCard {
        Text(title, color = J().accent, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun Chips(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (id, label) ->
            FilterChip(selected = selected == id, onClick = { onPick(id) }, label = { Text(label) })
        }
    }
}

@Composable
private fun ButtonRow(content: @Composable () -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) { content() }
}

/** Слайдер с черновиком: в настройки пишем только когда палец отпущен. */
@Composable
private fun DraftSlider(
    value: Float, range: ClosedFloatingPointRange<Float>, label: (Float) -> String,
    onCommit: (Float) -> Unit, steps: Int = 0
) {
    var draft by remember(value) { mutableFloatStateOf(value) }
    Text(label(draft), color = J().text)
    Slider(value = draft, onValueChange = { draft = it }, valueRange = range, steps = steps, onValueChangeFinished = { onCommit(draft) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoicePage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    Block("Голос") {
        Text(state.ttsStatus, color = j.muted, fontSize = 13.sp)
        Text("Пресет Birfort почти естественный: чуть ниже и ровнее, без «мультяшного робота». Настоящий голос берётся из системы. Голос из фильма сюда не вшит.", color = j.muted, fontSize = 12.sp)
        SettingSwitch("Озвучка", "Если выключить, ответы только текстом.", state.ttsEnabled, vm::setTts)
        VoiceCloudPicker(vm)
        JOutlinedButton(onClick = vm::applyCalmVoice) { Text("Найти спокойный голос") }
        Chips(listOf("birfort" to "Birfort", "classic" to "Спокойный", "assistant" to "Ассистент", "friendly" to "Дружелюбный", "robot" to "Робот"), state.preset, vm::applyPreset)
        DraftSlider(state.rate, 0.6f..1.4f, { "Скорость ${"%.2f".format(it)}" }, vm::setRate)
        DraftSlider(state.pitch, 0.6f..1.5f, { "Высота ${"%.2f".format(it)}" }, vm::setPitch)
        Text("Краткость", color = j.text)
        Chips(listOf("short" to "Кратко", "normal" to "Нормально", "long" to "Подробно"), state.brevity, vm::setBrevity)
    }
    Block("Системные голоса") {
        JButton(onClick = vm::refreshVoices, colors = neonButton()) { Text("Обновить список голосов") }
        state.voices.forEach { name ->
            FilterChip(selected = state.voiceName == name.substringBefore(" ·"), onClick = { vm.setVoiceName(name) }, label = { Text(name) })
        }
        if (state.voices.isEmpty()) Text("Русских голосов пока не видно. Нажмите «Установить голоса».", color = j.warn, fontSize = 13.sp)
        ButtonRow {
            JOutlinedButton(onClick = vm::previewVoice) { Text("Прослушать") }
            JOutlinedButton(onClick = vm::openTtsSettings) { Text("Установить голоса") }
        }
    }
    Block("Сигналы и вибрация") {
        Text("Сигналы синтезируются в приложении и не ставят чужую музыку на паузу.", color = j.muted, fontSize = 12.sp)
        Chips(listOf("scifi" to "Sci-Fi", "soft" to "Мягкая", "minimal" to "Минимал", "off" to "Выкл"), state.soundTheme, vm::setSoundTheme)
        ButtonRow {
            TextButton(onClick = { vm.playFx("activate") }) { Text("Тон") }
            TextButton(onClick = { vm.playFx("success") }) { Text("Успех") }
            TextButton(onClick = { vm.playFx("error") }) { Text("Ошибка") }
        }
        DraftSlider(state.fx, 0f..1f, { "Громкость эффектов ${(it * 100).toInt()}%" }, vm::setFx)
        SettingSwitch("Вибрация", "Короткий отклик на события.", state.vibe, vm::setVibe)
        CustomSound(vm)
    }
    Block("Облачный голос ElevenLabs") {
        Text("Необязательно. Ошибка сети сама вернёт системный TTS. Ключ только в SecureStore.", color = j.muted, fontSize = 12.sp)
        OutlinedTextField(state.elevenDraft, vm::setElevenDraft, Modifier.fillMaxWidth(), label = { Text(if (state.hasEleven) "Ключ сохранён, вставьте новый чтобы заменить" else "Ключ ElevenLabs") }, visualTransformation = PasswordVisualTransformation(), colors = fieldColors())
        ButtonRow {
            JButton(onClick = vm::saveEleven, colors = neonButton()) { Text("Сохранить") }
            TextButton(onClick = vm::loadElevenVoices) { Text("Список голосов") }
            TextButton(onClick = vm::clearEleven) { Text("Выключить") }
        }
        state.elevenVoices.forEach { row ->
            val id = row.substringBefore('\t')
            val name = row.substringAfter('\t')
            FilterChip(selected = state.elevenVoice == id, onClick = { vm.setElevenVoice(id) }, label = { Text(name) })
        }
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
    Chips(listOf("activate" to "Активация", "listen" to "Слушаю", "success" to "Успех", "error" to "Ошибка", "stop" to "Стоп", "boot" to "Запуск"), event) { event = it }
    JOutlinedButton(onClick = { pick.launch(arrayOf("audio/*")) }) { Text("Выбрать файл") }
    TextButton(onClick = { vm.setCustomSound(event, "") }) { Text("Убрать свой звук") }
}

@Composable
private fun LookPage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    Block("Тема") {
        Text("Применяется сразу, без перезапуска.", color = j.muted, fontSize = 12.sp)
        listOf(
            "arc" to "Arc Reactor", "stark" to "Stark", "matrix" to "Matrix", "amoled" to "Amoled Black",
            "day" to "День", "neon" to "Neon Night", "you" to "Material You"
        ).forEach { (id, label) ->
            ThemeCard(id, label, state.theme == id, state.accent) { vm.setTheme(id) }
        }
    }
    Block("Акцент") {
        ButtonRow {
            listOf(0, 0xFF3EE0FF.toInt(), 0xFFE5394A.toInt(), 0xFF39FF6A.toInt(), 0xFFE85DFF.toInt(), 0xFFFFC857.toInt()).forEach { color ->
                val c = if (color == 0) j.line else Color(color)
                Box(
                    Modifier.size(42.dp)
                        .border(2.dp, if (state.accent == color) j.text else Color.Transparent, CircleShape)
                        .padding(5.dp).clip(CircleShape).background(c)
                        .clickable { vm.setAccent(color) },
                    contentAlignment = Alignment.Center
                ) { if (color == 0) Text("авто", color = j.text, fontSize = 9.sp) }
            }
        }
    }
    Block("Орб") { OrbStylePicker(state, vm) }
    Block("Погода сезона") { SeasonSettingsControls(vm) }
    Block("Анимации и текст") {
        Chips(listOf("full" to "Полные", "save" to "Эконом", "off" to "Выкл"), state.anim) { vm.setAnim(it); SeasonPrefs.syncAnim() }
        DraftSlider(state.font, 0.85f..1.35f, { "Шрифт ${(it * 100).toInt()}%" }, vm::setFont)
        Chips(listOf("compact" to "Плотнее", "normal" to "Обычно", "roomy" to "Свободнее"), state.density, vm::setDensity)
    }
}

@Composable
private fun ThemeCard(id: String, label: String, selected: Boolean, accent: Int, onClick: () -> Unit) {
    val base = if (id == "you") paletteById("arc") else paletteById(id)
    val colors = withAccent(base, if (accent == 0 || !selected) null else Color(accent))
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.bg)
            .border(1.dp, if (selected) colors.accent else colors.line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.clip(RoundedCornerShape(8.dp))) {
            Row {
                listOf(colors.accent, colors.accent2, colors.card).forEach {
                    Box(Modifier.size(width = 14.dp, height = 24.dp).background(it))
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = colors.text)
            if (id == "you") Text("цвета Android 12+", color = colors.muted, fontSize = 12.sp)
        }
        if (selected) Text("Выбрана", color = colors.accent, fontSize = 12.sp)
    }
}

@Composable
private fun WakePage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    Block("Фоновая служба") {
        Text(if (state.bgRunning) "Служба запущена. Движок: ${state.engine}" else "Служба не запущена. ${state.engine}", color = if (state.bgRunning) j.ok else j.warn)
        Text(state.modelNote, color = j.muted, fontSize = 13.sp)
        ButtonRow {
            JButton(onClick = vm::toggleBackground, colors = neonButton()) { Text(if (state.bgRunning) "Остановить фон" else "Включить фон") }
            JOutlinedButton(onClick = vm::downloadModel) { Text("Скачать офлайн-модель") }
        }
    }
    Block("Дополнительно") { WakeExtras() }
    Block("Слово и калибровка") {
        DraftSlider(state.sens, 0f..1f, { "Чувствительность слова. Это список написаний, не биометрия голоса." }, vm::setSens)
        Text("Личные варианты: ${state.wakes.joinToString().ifBlank { "нет" }}", color = j.muted, fontSize = 13.sp)
        Text("Ложных окон без команды: ${state.falseWakes}", color = j.muted, fontSize = 13.sp)
        TextButton(onClick = vm::resetFalse) { Text("Сбросить счётчик") }
        Text(state.calibHeard, color = j.accent2, fontSize = 13.sp)
        JButton(onClick = vm::startCalib, colors = neonButton()) { Text("Научи Джарвиса своему голосу") }
        if (state.calibStep >= 0) TextButton(onClick = vm::cancelCalib) { Text("Отменить калибровку") }
        SettingSwitch("Режим диалога", "После ответа ещё около 6 секунд слушает без слова «Джарвис».", state.dialog, vm::setDialog)
    }
    InfoCard("Xiaomi: автозапуск и закрепление в недавних. Samsung: спящие приложения, не усыплять. Huawei: запуск приложений вручную. Oppo/Realme: автозапуск и расход батареи без ограничений. Это советы, Jarvis сам эти меню не открывает и блокировку экрана не обходит.")
}

@Composable
private fun BrainPage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    Block("Режим мозга") {
        Text(stringResource(R.string.cloud_notice), color = j.muted, fontSize = 12.sp)
        Chips(listOf("auto" to "Авто", "chat" to "Только чат", "commands" to "Только команды"), state.brainMode, vm::setBrainMode)
        Text(
            when (state.brainMode) {
                "chat" -> "Только разговор. Фонарик и громкость из чата не выполнятся."
                "commands" -> "Всё, что не понял локальный разбор, уйдёт в план команд."
                else -> "Авто: вопрос останется разговором, явная команда выполнится."
            },
            color = j.muted, fontSize = 12.sp
        )
        OutlinedTextField(
            state.persona, vm::setPersona, Modifier.fillMaxWidth(),
            label = { Text("Промпт-персона чата") }, placeholder = { Text("Пусто — спокойный Jarvis") },
            colors = fieldColors(), minLines = 2
        )
    }
    Block("Провайдер и ключ") {
        ButtonRow {
            LlmProvider.entries.forEach { p ->
                FilterChip(selected = state.provider == p, onClick = { vm.setProvider(p) }, label = { Text(p.title) })
            }
        }
        OutlinedTextField(state.modelDraft, vm::setModelDraft, Modifier.fillMaxWidth(), label = { Text("Модель") }, colors = fieldColors())
        JButton(onClick = vm::saveModel, colors = neonButton()) { Text("Сохранить модель") }
        OutlinedTextField(
            state.keyDraft, vm::setKeyDraft, Modifier.fillMaxWidth(),
            label = { Text(if (state.hasKey) "Новый ключ" else "API-ключ") },
            visualTransformation = if (state.showKey) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
            colors = fieldColors()
        )
        ButtonRow {
            JButton(onClick = { vm.saveKey() }, colors = neonButton()) { Text("Сохранить ключ") }
            TextButton(onClick = vm::toggleShowKey) { Text(if (state.showKey) "Скрыть" else "Показать") }
            TextButton(onClick = vm::clearKey) { Text("Удалить") }
        }
        JOutlinedButton(onClick = vm::probeKey) { Text("Проверить ключ") }
        state.probeMessage?.let { Text(it, color = j.text) }
    }
    Block("Расход") {
        SettingSwitch("Экономный режим", "Меньше контекста и короче ответ модели.", state.economy, vm::setEconomy)
        Text("Запросов к облаку за это хранение счётчика: ${state.sessionReqs}", color = j.muted, fontSize = 12.sp)
        DraftSlider(state.steps.toFloat(), 4f..60f, { "Макс. шагов агента: ${it.roundToInt()}" }, { vm.setSteps(it.roundToInt()) }, steps = 55)
    }
}

@Composable
private fun ImagesPage(state: UiState, vm: JarvisViewModel) {
    ChatSitesMusicSections()
    val j = J()
    Block("Картинки") {
        Text("Claude картинки не рисует. Здесь отдельный ключ Gemini или Grok. Если поле пустое и основной провайдер совпадает, берётся его ключ. Нужен тариф с генерацией — иначе будет честная ошибка, не «готово».", color = j.muted, fontSize = 12.sp)
        Chips(listOf("gemini" to "Gemini", "grok" to "Grok"), state.imageProvider, vm::setImageProvider)
        OutlinedTextField(state.imageModel, vm::setImageModel, Modifier.fillMaxWidth(), label = { Text("Модель картинок") }, colors = fieldColors())
        JButton(onClick = vm::saveImageModel, colors = neonButton()) { Text("Сохранить модель") }
        Text(
            if (state.imageProvider == "grok") "По умолчанию grok-imagine-image-2.0, эндпоинт api.x.ai/v1/images/generations."
            else "По умолчанию gemini-2.5-flash-image, эндпоинт generativelanguage generateContent.",
            color = j.muted, fontSize = 12.sp
        )
        OutlinedTextField(
            state.imageKeyDraft, vm::setImageKeyDraft, Modifier.fillMaxWidth(),
            label = { Text(if (state.hasImageKey) "Ключ картинок сохранён" else "Ключ картинок") },
            visualTransformation = PasswordVisualTransformation(), colors = fieldColors()
        )
        ButtonRow {
            JButton(onClick = vm::saveImageKey, colors = neonButton()) { Text("Сохранить ключ") }
            TextButton(onClick = vm::clearImageKey) { Text("Удалить") }
        }
        SettingSwitch("Улучшать запрос", "Текстовая модель расширяет короткую фразу перед рисованием.", state.enhancePrompt, vm::setEnhance)
        TextButton(onClick = vm::clearImages) { Text("Очистить картинки") }
    }
}

@Composable
private fun AgentPage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    val ctx = LocalContext.current
    Block("Служба доступности") {
        Text(stringResource(R.string.a11y_desc), color = j.text, fontSize = 14.sp)
        Text(stringResource(R.string.a11y_restricted), color = j.warn, fontSize = 13.sp)
        Text("Telegram: ${state.telegramStatus}. Готов значит, что служба включена и клиент установлен. TDLib нет.", color = j.muted, fontSize = 13.sp)
        TgClientPicker()
        JOutlinedButton(onClick = { ctx.startActivity(com.jarvis.app.diag.Diagnostics.accessibilityIntent()) }) { Text("Открыть службы") }
    }
    Block("Поведение") {
        DraftSlider(
            state.undoSec.toFloat(), 0f..10f,
            { "Пауза перед отправкой: ${it.roundToInt()} с. Ноль — без ожидания, но это не то же самое, что выключить подтверждение." },
            { vm.setUndoSec(it.roundToInt()) }, steps = 9
        )
        SettingSwitch("Разрешить читать сообщения", "Текст с экрана чата уйдёт в облако для пересказа, если есть ключ.", state.readMsg, vm::setReadMsg)
        SettingSwitch("Без плашки отмены", "Отдельное явное разрешение слать сразу. По умолчанию выключено.", state.skipConfirm, vm::setSkipConfirm)
        SettingSwitch("Субтитры агента", "Короткая строка, что он делает.", state.subtitles, vm::setSubtitles)
    }
    Block("Журнал нажатий") {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xCC070A10))
                .border(1.dp, j.accent.copy(alpha = 0.25f), RoundedCornerShape(16.dp)).padding(10.dp)
        ) {
            if (state.agentLog.isEmpty()) Text("Пока пусто", color = Color(0xFF8A96A8), fontSize = 11.sp)
            state.agentLog.takeLast(12).forEach { Text(it, color = Color(0xFFB8C7DA), fontSize = 11.sp) }
        }
        TextButton(onClick = vm::clearAgentLog) { Text("Очистить журнал агента") }
    }
}

@Composable
private fun PrivacyPage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    Block("Сейф") { VaultSection() }
    Block("Приватность") {
        Text(stringResource(R.string.cloud_notice), color = j.text, fontSize = 14.sp)
        Text("Агент не работает в банковских и платёжных приложениях и не пишет в поля паролей. Дополнительный запрет — пакеты через запятую.", color = j.muted, fontSize = 13.sp)
        OutlinedTextField(state.blocked, vm::setBlocked, Modifier.fillMaxWidth(), label = { Text("Запрещённые пакеты") }, colors = fieldColors())
    }
    SectionCard {
        Text("Опасная зона", color = j.bad, fontWeight = FontWeight.SemiBold)
        JOutlinedButton(onClick = { confirm = "Очистить журнал команд?" to { vm.clearJournal() } }) { Text("Очистить журнал команд") }
        JOutlinedButton(onClick = { confirm = "Очистить чат?" to { vm.clearChat() } }) { Text("Очистить чат") }
        JOutlinedButton(onClick = { confirm = "Сбросить настройки? Ключи останутся." to { vm.resetPrefs() } }) { Text("Сбросить настройки") }
    }
    confirm?.let { (title, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = Color(0xFF0E131C),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFB8C7DA),
            title = { Text(title) },
            text = { Text("Отменить это будет нельзя.") },
            confirmButton = { TextButton(onClick = { confirm = null; action() }) { Text("Да, выполнить", color = j.bad) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Отмена", color = Color.White) } }
        )
    }
}

@Composable
private fun DataPage(state: UiState, vm: JarvisViewModel) {
    Block("Память") { MemorySection() }
    ScenariosSection()
    val j = J()
    var alias by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("contact") }
    val kinds = listOf("contact" to "Контакт", "app" to "Приложение", "playlist" to "Плейлист")
    Block("Обращение") {
        Chips(listOf("neutral" to "Нейтрально", "sir" to "Сэр", "miss" to "Мисс", "name" to "По имени"), state.address, vm::setAddress)
        OutlinedTextField(state.userName, vm::setUserName, Modifier.fillMaxWidth(), label = { Text("Имя") }, colors = fieldColors())
        OutlinedTextField(state.greeting, vm::setGreeting, Modifier.fillMaxWidth(), label = { Text("Приветствие при запуске") }, colors = fieldColors())
    }
    Block("Алиасы") {
        Text("Контакт (мама → @username или имя), приложение (музыка → Spotify), плейлист.", color = j.muted, fontSize = 12.sp)
        Chips(kinds, kind) { kind = it }
        OutlinedTextField(alias, { alias = it }, Modifier.fillMaxWidth(), label = { Text("Как говорю") }, colors = fieldColors())
        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text("Куда ведёт") }, colors = fieldColors())
        JButton(onClick = { vm.addAlias(kind, alias, value); alias = ""; value = "" }, colors = neonButton()) { Text("Добавить") }
        state.aliases.forEach { item ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${item.alias} → ${item.value}", color = j.text, fontSize = 14.sp)
                    Text(kinds.firstOrNull { it.first == item.kind }?.second ?: item.kind, color = j.muted, fontSize = 11.sp)
                }
                IconButton(onClick = { vm.removeAlias(item) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Close, "Удалить", tint = j.muted)
                }
            }
        }
    }
}

@Composable
private fun SettingsStatusPill(text: String, color: Color) {
    Text(
        text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.6f), CircleShape).padding(horizontal = 10.dp, vertical = 3.dp)
    )
}

@Composable
private fun DiagPage(state: UiState, vm: JarvisViewModel) {
    val j = J()
    JOutlinedButton(onClick = vm::reloadDiag) { Text("Обновить") }
    PermissionHealthPanel()
    if (state.diag.isEmpty()) Text("Откройте ещё раз или нажмите обновить.", color = j.muted)
    state.diag.forEach { row ->
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (row.level) {
                    "ok" -> SettingsStatusPill("ОК", j.ok)
                    "warn" -> SettingsStatusPill("Внимание", j.warn)
                    else -> SettingsStatusPill("Ошибка", j.bad)
                }
                Text(row.title, color = j.text, modifier = Modifier.weight(1f))
            }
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
    Box(Modifier.seasonDrift()) {
        SectionCard {
            Text("Birfort $version", color = j.accent, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            SettingsStatusPill("Запросов за сессию: ${state.sessionReqs}", j.accent2)
            Text("Чат, картинки, темы, голос и системный «Динамический остров» (настройки: Настройки → Динамический остров). Текст уходит в облако выбранного ИИ. Команды вроде фонарика и громкости выполняются на телефоне. Фон и агент экрана в этой сборке есть, но работают только с выданными разрешениями и не изображают успех.", color = j.text, fontSize = 14.sp)
        }
    }
    Block("Обновления") { UpdatesSection() }
    CrashSection()
    val scope = rememberCoroutineScope()
    fun toast(text: String) = Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_LONG).show()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val message = try {
                val out = ctx.contentResolver.openOutputStream(uri) ?: error("файл не открылся")
                out.use { it.write(vm.exportRaw().toByteArray()) }
                "Настройки сохранены в файл."
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                "Не удалось сохранить: ${e.message ?: "ошибка"}"
            }
            withContext(Dispatchers.Main) { toast(message) }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            try {
                val input = ctx.contentResolver.openInputStream(uri) ?: error("файл не открылся")
                val text = input.use { it.readBytes().toString(Charsets.UTF_8) }
                // importRaw меняет состояние экрана и сам показывает результат
                withContext(Dispatchers.Main) { vm.importRaw(text) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                withContext(Dispatchers.Main) { toast("Не удалось прочитать файл: ${e.message ?: "ошибка"}") }
            }
        }
    }
    Block("Перенос настроек") {
        JButton(onClick = { export.launch("jarvis-settings.json") }, colors = neonButton()) { Text("Экспорт настроек") }
        JOutlinedButton(onClick = { import.launch(arrayOf("application/json", "text/plain")) }) { Text("Импорт настроек") }
        Text("В файле нет ключей ИИ, картинок и ElevenLabs.", color = j.muted, fontSize = 12.sp)
    }
}
