package com.jarvis.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.JarvisApp
import com.jarvis.app.data.UserScenario
import com.jarvis.app.data.UserScenarios
import com.jarvis.app.diag.Diagnostics
import com.jarvis.app.island.IslandPrefs
import com.jarvis.app.ui.theme.J
import com.jarvis.app.v8.AgentTemplates
import com.jarvis.app.v8.AutoTrigger
import com.jarvis.app.v8.Automations
import com.jarvis.app.v8.Cond
import com.jarvis.app.v8.CosmeticRegistry
import com.jarvis.app.v8.FeedbackProfile
import com.jarvis.app.v8.JarvisBackup
import com.jarvis.app.v8.MacroLog
import com.jarvis.app.v8.Presets
import com.jarvis.app.v8.Profiles
import com.jarvis.app.v8.ScenarioEngine
import com.jarvis.app.v8.Step
import com.jarvis.app.v8.StepParser
import com.jarvis.app.v8.TimeScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Страница настроек v8.0: сценарии, пресеты, шаблоны агента, отклик, профиль, резервная копия. */
@Composable
fun V8SettingsPage() {
    val j = J()
    Text("Автоматизация, профиль и бэкап v8.0", color = j.accent, fontSize = 18.sp)
    PresetsBlock()
    ScenariosBlock()
    AgentTemplatesBlock()
    FeedbackBlock()
    ProfileBlock()
    BackupBlock()
}

@Composable
private fun PresetsBlock() {
    val j = J()
    val app = LocalContext.current.applicationContext as JarvisApp
    var active by remember { mutableStateOf(Presets.active(app)) }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Пресеты в 1 тап", color = j.accent)
            Text("Повторное нажатие выключает пресет и возвращает прежние настройки. Работают и голосом: «игровой режим», «выключи ночной режим».", color = j.muted, fontSize = 12.sp)
            Presets.list.forEach { p ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.title, color = j.text)
                        Text(p.blurb, color = j.muted, fontSize = 12.sp)
                    }
                    Switch(checked = active == p.id, onCheckedChange = {
                        Presets.toggle(app, p.id)
                        active = if (active == p.id) "" else p.id
                    })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScenariosBlock() {
    val j = J()
    val app = LocalContext.current.applicationContext as JarvisApp
    var items by remember { mutableStateOf(UserScenarios.list(app.prefs)) }
    var editing by remember { mutableStateOf<UserScenario?>(null) }
    var creating by remember { mutableStateOf(false) }
    var logTick by remember { mutableStateOf(0) }
    var showLog by remember { mutableStateOf(false) }
    fun reload() {
        items = UserScenarios.list(app.prefs)
        TimeScheduler.reschedule(app)
    }
    if (creating || editing != null) {
        ScenarioEditor(
            initial = editing,
            onSave = { sc ->
                if (UserScenarios.upsert(app.prefs, sc)) reload()
                editing = null
                creating = false
            },
            onDismiss = {
                editing = null
                creating = false
            }
        )
    }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Сценарии: триггер → условие → действия", color = j.accent)
            Text("Шаги идут по порядку, между ними можно ставить паузы и проверки. Запуск: голосом по имени, плиткой в быстрой панели Острова, по событию или по времени.", color = j.muted, fontSize = 12.sp)
            items.forEach { s ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(s.name.replaceFirstChar { it.uppercase() }, color = j.text)
                    val meta = buildList {
                        add("шагов: " + s.steps.size)
                        s.auto.forEach { add(it.label()) }
                        s.conditions.forEach { add("если " + it.label()) }
                        if (s.quick) add("в быстрой панели")
                    }
                    Text(meta.joinToString(" · "), color = j.muted, fontSize = 12.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = {
                            ScenarioEngine.run(app, Automations.byRef(app, "scenario", s.id) ?: return@TextButton, "manual")
                            logTick++
                        }) { Text("Запустить") }
                        TextButton(onClick = { editing = s }) { Text("Изменить") }
                        TextButton(onClick = {
                            UserScenarios.setQuick(app.prefs, s.id, !s.quick)
                            reload()
                            if (!s.quick) {
                                val cur = IslandPrefs.s("quickTiles").split(',').filter { it.isNotBlank() }
                                val id = "sc:" + s.id
                                if (id !in cur && cur.size < 6) IslandPrefs.set(app, "quickTiles", (cur + id).joinToString(","), refresh = false)
                            } else {
                                val cur = IslandPrefs.s("quickTiles").split(',').filter { it.isNotBlank() && it != "sc:" + s.id }
                                if (cur.size >= 2) IslandPrefs.set(app, "quickTiles", cur.joinToString(","), refresh = false)
                            }
                        }) { Text(if (s.quick) "Убрать из панели" else "В панель Острова") }
                        TextButton(onClick = {
                            UserScenarios.remove(app.prefs, s.id)
                            reload()
                        }) { Text("Удалить") }
                    }
                }
            }
            Row {
                JOutlinedButton(onClick = { creating = true }) { Text("Новый сценарий") }
                TextButton(onClick = { showLog = !showLog; logTick++ }) { Text(if (showLog) "Скрыть журнал" else "Журнал") }
            }
            if (showLog) {
                LaunchedEffect(logTick) {
                    while (true) {
                        delay(1500)
                        logTick++
                    }
                }
                val entries = remember(logTick) { MacroLog.recent(25) }
                if (entries.isEmpty()) Text("Журнал пуст.", color = j.muted, fontSize = 12.sp)
                entries.forEach { e -> Text((if (e.ok) "• " else "⚠ ") + e.line(), color = if (e.ok) j.muted else j.text, fontSize = 11.sp) }
                TextButton(onClick = { MacroLog.clear(); logTick++ }) { Text("Очистить журнал") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScenarioEditor(initial: UserScenario?, onSave: (UserScenario) -> Unit, onDismiss: () -> Unit) {
    val j = J()
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var steps by remember { mutableStateOf(initial?.steps?.joinToString("\n").orEmpty()) }
    var condText by remember { mutableStateOf(initial?.conditions?.joinToString("\n") { condLine(it) }.orEmpty()) }
    var voice by remember { mutableStateOf(initial?.triggers?.filter { it != initial.name }?.joinToString(", ").orEmpty()) }
    var autos by remember { mutableStateOf(initial?.auto.orEmpty()) }
    var pickType by remember { mutableStateOf(AutoTrigger.TYPES.first().first) }
    var arg by remember { mutableStateOf("") }
    var arg2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый сценарий" else "Сценарий") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Название (фраза запуска)") }, singleLine = true)
                OutlinedTextField(steps, { steps = it }, label = { Text("Шаги, по строке") }, minLines = 4)
                Text(StepParser.HELP, color = j.muted, fontSize = 11.sp)
                OutlinedTextField(condText, { condText = it }, label = { Text("Условия запуска, по строке («если …»)") }, minLines = 2)
                OutlinedTextField(voice, { voice = it }, label = { Text("Другие голосовые фразы, через запятую") })
                Text("Автозапуск по событию", color = j.accent, fontSize = 13.sp)
                autos.forEachIndexed { i, t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.label(), color = j.text, fontSize = 13.sp)
                        TextButton(onClick = { autos = autos.toMutableList().also { it.removeAt(i) } }) { Text("✕") }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AutoTrigger.TYPES.forEach { (id, label) ->
                        FilterChip(selected = pickType == id, onClick = { pickType = id }, label = { Text(label) })
                    }
                }
                val hint = when (pickType) {
                    "bt_connect", "bt_disconnect" -> "Имя устройства (пусто — любое)"
                    "app_open", "app_close" -> "Приложение или пакет (пусто — любое)"
                    "battery_below" -> "Порог, %"
                    "wifi_change" -> "Имя сети (пусто — любая)"
                    "time" -> "Время ЧЧ:ММ"
                    else -> ""
                }
                if (hint.isNotBlank()) OutlinedTextField(arg, { arg = it }, label = { Text(hint) }, singleLine = true)
                if (pickType == "time") OutlinedTextField(arg2, { arg2 = it }, label = { Text("Дни 1–7 через запятую (1 — воскресенье), пусто — каждый день") }, singleLine = true)
                TextButton(onClick = {
                    val bad = when (pickType) {
                        "battery_below" -> arg.toIntOrNull() == null
                        "time" -> !Regex("""^\d{1,2}:\d{2}$""").matches(arg.trim())
                        else -> false
                    }
                    if (bad) {
                        err = "Проверьте значение триггера."
                    } else {
                        err = ""
                        autos = autos + AutoTrigger(pickType, arg.trim(), arg2.trim())
                        arg = ""
                        arg2 = ""
                    }
                }) { Text("Добавить триггер") }
                if (err.isNotBlank()) Text(err, color = j.accent, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val lines = steps.split("\n", ";").map { it.trim() }.filter { it.isNotEmpty() }
                val conds = condText.lines().mapNotNull { line ->
                    (StepParser.parse(line.trim().let { if (it.startsWith("если", true)) it else "если $it" }) as? Step.Guard)?.cond
                }
                val phrases = (listOf(name.trim().lowercase()) + voice.split(',').map { it.trim().lowercase() }).filter { it.isNotEmpty() }.distinct()
                if (name.isBlank() || lines.isEmpty()) {
                    err = "Нужны название и хотя бы один шаг."
                } else {
                    onSave(UserScenario(initial?.id.orEmpty(), name.trim().lowercase(), phrases, lines, autos, conds, initial?.quick ?: false))
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

private fun condLine(c: Cond): String {
    val neg = if (c.negate) "не " else ""
    return "если " + neg + when (c.type) {
        "time_between" -> "время " + c.arg
        "battery_below" -> "заряд ниже " + c.arg
        "battery_above" -> "заряд выше " + c.arg
        "charging" -> "заряжается"
        "bt_connected" -> "bluetooth " + (if (c.arg == "*") "" else c.arg)
        "app_active" -> "приложение " + c.arg
        else -> c.type
    }
}

@Composable
private fun AgentTemplatesBlock() {
    val j = J()
    val app = LocalContext.current.applicationContext as JarvisApp
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Безопасные шаблоны UI-агента", color = j.accent)
            Text("Отправка, удаление и оплата стартуют только после «Подтвердить» на карточке Острова. Молчание — отказ. Банковские приложения агент не трогает.", color = j.muted, fontSize = 12.sp)
            AgentTemplates.list.forEach { t ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text((if (t.risky) "🔒 " else "") + t.title, color = j.text, modifier = Modifier.weight(1f))
                    TextButton(onClick = { AgentTemplates.start(app, t) }) { Text("Запустить") }
                }
            }
        }
    }
}

@Composable
private fun FeedbackBlock() {
    val j = J()
    var on by remember { mutableStateOf(FeedbackProfile.enabled()) }
    SectionCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Звуки и вибро интерфейса", color = j.text)
                Text("Общий переключатель: макросы, свайпы Острова, смена эмоций Бипа.", color = j.muted, fontSize = 12.sp)
            }
            Switch(checked = on, onCheckedChange = {
                on = it
                FeedbackProfile.setEnabled(it)
            })
        }
    }
}

@Composable
private fun ProfileBlock() {
    val j = J()
    val app = LocalContext.current.applicationContext as JarvisApp
    var p by remember { mutableStateOf(Profiles.get()) }
    var nick by remember { mutableStateOf(p.nickname) }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Локальный профиль", color = j.accent)
            Text("ID: ${p.id} · роль: ${p.role.name.lowercase()} · серия: ${p.streakDays} дн.", color = j.text, fontSize = 13.sp)
            Text("Скин: ${CosmeticRegistry.skin(p.activeSkinId).title} · рамка: ${CosmeticRegistry.frame(p.activeFrameId).title}" +
                (if (p.partnerId.isNotBlank()) " · партнёр: ${p.partnerId}" else ""), color = j.muted, fontSize = 12.sp)
            OutlinedTextField(nick, { nick = it.take(24) }, label = { Text("Ник") }, singleLine = true)
            TextButton(onClick = {
                Profiles.setNickname(app, nick)
                p = Profiles.get()
            }) { Text("Сохранить ник") }
            Text("Профиль хранится только на телефоне. Онлайн-синхронизация появится позже.", color = j.muted, fontSize = 11.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupBlock() {
    val j = J()
    val app = LocalContext.current.applicationContext as JarvisApp
    val scope = rememberCoroutineScope()
    var withKeys by remember { mutableStateOf(false) }
    var pass by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) { JarvisBackup.export(app, uri, if (withKeys) pass else null) }
            msg = r.message
        }
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) { JarvisBackup.restore(app, uri, pass.ifBlank { null }) }
            msg = r.message
        }
    }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Резервная копия", color = j.accent)
            Text("Один .json: ИИ-ядро, Остров (геометрия), Бип, макросы и сценарии, профиль. API-ключи по умолчанию не выгружаются.", color = j.muted, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Зашифрованные ключи в файле", color = j.text, modifier = Modifier.weight(1f))
                Switch(checked = withKeys, onCheckedChange = { withKeys = it })
            }
            OutlinedTextField(
                pass, { pass = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (withKeys) "Фраза-пароль для шифрования" else "Фраза-пароль (для файла с ключами)") }
            )
            if (withKeys) Text("Фразу не восстановить. Забудете — ключи из файла вернуть нельзя.", color = j.muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                JOutlinedButton(onClick = {
                    if (withKeys && pass.length < 6) msg = "Фраза должна быть не короче 6 символов."
                    else saver.launch("jarvis-backup.json")
                }) { Text("Сохранить полный бэкап") }
                JOutlinedButton(onClick = { opener.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Восстановить из файла") }
            }
            if (msg.isNotBlank()) Text(msg, color = j.text, fontSize = 12.sp)
        }
    }
}

/** Панель «Центр здоровья разрешений»: статус каждого права и переход в нужный экран настроек. */
@Composable
fun PermissionHealthPanel() {
    val j = J()
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1500)
            tick++
        }
    }
    val rows = remember(tick) { Diagnostics.permissionHealth(ctx) }
    val lastCheck = remember(tick) { com.jarvis.app.island.IslandWatchdogWorker.lastCheck(ctx) }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val okCount = rows.count { it.ok }
            Text("Центр здоровья разрешений: $okCount из ${rows.size}", color = j.accent)
            rows.forEach { r ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((if (r.ok) "✅ " else "❌ ") + r.title, color = j.text)
                        Text(r.detail, color = j.muted, fontSize = 12.sp)
                    }
                    if (!r.ok && r.fix != null) {
                        TextButton(onClick = {
                            try {
                                ctx.startActivity(Intent(r.fix).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (_: Exception) {
                                try {
                                    ctx.startActivity(Diagnostics.appDetails(ctx))
                                } catch (_: Exception) {
                                }
                            }
                        }) { Text("Открыть") }
                    }
                }
            }
            if (lastCheck > 0L) {
                val ago = ((System.currentTimeMillis() - lastCheck) / 60_000L).coerceAtLeast(0L)
                Text("Сторож фона проверял службы $ago мин назад.", color = j.muted, fontSize = 11.sp)
            }
        }
    }
}
