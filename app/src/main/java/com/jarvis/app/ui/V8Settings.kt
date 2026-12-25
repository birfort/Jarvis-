package com.jarvis.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.isActive
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jarvis.app.island.QuickTiles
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
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { active = Presets.active(app) }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Пресеты в 1 тап", color = j.accent)
            Text("Повторное нажатие выключает пресет и возвращает прежние настройки. Работают и голосом: «игровой режим», «выключи ночной режим».", color = j.muted, fontSize = 12.sp)
            Presets.list.forEach { p ->
                Row(Modifier.fillMaxWidth().softTile(j.accent, active == p.id), verticalAlignment = Alignment.CenterVertically) {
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
    val owner = LocalLifecycleOwner.current
    var tileMsg by remember { mutableStateOf("") }
    fun reload() {
        items = UserScenarios.list(app.prefs)
        TimeScheduler.reschedule(app)
    }
    fun saveTiles(ids: List<String>) = IslandPrefs.set(app, "quickTiles", ids.joinToString(","), refresh = false)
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
                Column(Modifier.fillMaxWidth().softTile(j.accent), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(s.name.replaceFirstChar { it.uppercase() }, color = j.text)
                    val meta = buildList {
                        add("шагов: " + s.steps.size)
                        s.auto.forEach { add(it.label()) }
                        s.conditions.forEach { add("если " + it.label()) }
                        if (s.quick) add("в быстрой панели")
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        meta.forEach { StatusPill(it, j.accent2) }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = {
                            ScenarioEngine.run(app, Automations.byRef(app, "scenario", s.id) ?: return@TextButton, "manual")
                            logTick++
                        }) { Text("Запустить") }
                        TextButton(onClick = { editing = s }) { Text("Изменить") }
                        TextButton(onClick = {
                            val id = "sc:" + s.id
                            val cur = QuickTiles.enabled()
                            tileMsg = ""
                            if (!s.quick) {
                                if (id !in cur && cur.size >= 6) {
                                    tileMsg = "Максимум 6 плиток. Сначала уберите другую."
                                    return@TextButton
                                }
                                if (id !in cur) saveTiles(cur + id)
                            } else if (id in cur) {
                                if (cur.size <= 2) {
                                    tileMsg = "Нужно минимум 2 плитки. Сначала добавьте другую."
                                    return@TextButton
                                }
                                saveTiles(cur - id)
                            }
                            UserScenarios.setQuick(app.prefs, s.id, !s.quick)
                            reload()
                        }) { Text(if (s.quick) "Убрать из панели" else "В панель Острова") }
                        TextButton(onClick = {
                            val id = "sc:" + s.id
                            val cur = QuickTiles.enabled()
                            tileMsg = ""
                            if (id in cur) {
                                var next = cur - id
                                if (next.size < 2) {
                                    // добираем стандартными, чтобы плиток осталось две
                                    next = (next + QuickTiles.DEFAULT.split(',')).distinct().take(2)
                                    tileMsg = "Удалённую плитку заменила стандартная."
                                }
                                saveTiles(next)
                            }
                            UserScenarios.remove(app.prefs, s.id)
                            reload()
                        }) { Text("Удалить") }
                    }
                }
            }
            if (tileMsg.isNotBlank()) Text(tileMsg, color = j.text, fontSize = 12.sp)
            Row {
                JOutlinedButton(onClick = { creating = true }) { Text("Новый сценарий") }
                TextButton(onClick = { showLog = !showLog; logTick++ }) { Text(if (showLog) "Скрыть журнал" else "Журнал") }
            }
            if (showLog) {
                LaunchedEffect(showLog, owner) {
                    owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        while (isActive) {
                            logTick++
                            delay(1500)
                        }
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
        containerColor = j.bg,
        titleContentColor = j.text,
        textContentColor = j.text,
        title = { DialogTitle(if (initial == null) "Новый сценарий" else "Сценарий", onDismiss) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Основное", color = j.accent, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(name, { name = it }, label = { Text("Название (фраза запуска)") }, singleLine = true, colors = fieldColors())
                OutlinedTextField(steps, { steps = it }, label = { Text("Шаги, по строке") }, minLines = 4, colors = fieldColors())
                Text(StepParser.HELP, color = j.muted, fontSize = 11.sp)
                SoftLine()
                Text("Условия", color = j.accent, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(condText, { condText = it }, label = { Text("Условия запуска, по строке («если …»)") }, minLines = 2, colors = fieldColors())
                OutlinedTextField(voice, { voice = it }, label = { Text("Другие голосовые фразы, через запятую") }, colors = fieldColors())
                SoftLine()
                Text("Автозапуск", color = j.accent, fontWeight = FontWeight.SemiBold)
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
                if (hint.isNotBlank()) OutlinedTextField(arg, { arg = it }, label = { Text(hint) }, singleLine = true, colors = fieldColors())
                if (pickType == "time") OutlinedTextField(arg2, { arg2 = it }, label = { Text("Дни 1–7 через запятую (1 — воскресенье), пусто — каждый день") }, singleLine = true, colors = fieldColors())
                TextButton(onClick = {
                    val bad = when (pickType) {
                        "battery_below" -> arg.trim().toIntOrNull() !in 1..100
                        "time" -> !Regex("""^([01]?\d|2[0-3]):[0-5]\d$""").matches(arg.trim())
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
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { p = Profiles.get() }
    val role = p.role.name.lowercase()
    Box(Modifier.seasonDrift(driftHeightDp = 8.dp)) {
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(j.accent.copy(alpha = 0.18f))
                        .border(2.dp, j.accent, CircleShape),
                    contentAlignment = Alignment.Center
                ) { Text(p.nickname.trim().take(1).uppercase().ifBlank { "?" }, color = j.accent, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(p.nickname.ifBlank { "Без ника" }, color = j.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(role, j.accent2)
                        StatusPill("Серия: ${p.streakDays} дн.", j.ok)
                    }
                }
            }
            SoftLine()
            Text("Скин: ${CosmeticRegistry.skin(p.activeSkinId).title}", color = j.text, fontSize = 13.sp)
            Text("Рамка: ${CosmeticRegistry.frame(p.activeFrameId).title}", color = j.text, fontSize = 13.sp)
            if (p.partnerId.isNotBlank()) Text("Партнёр: ${p.partnerId}", color = j.text, fontSize = 13.sp)
            Text("ID: ${p.id}", color = j.muted, fontSize = 11.sp)
            OutlinedTextField(nick, { nick = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("Ник") }, singleLine = true, colors = fieldColors())
            TextButton(onClick = {
                Profiles.setNickname(app, nick)
                p = Profiles.get()
            }) { Text("Сохранить ник") }
            Text("Профиль хранится только на телефоне. Онлайн-синхронизация появится позже.", color = j.muted, fontSize = 11.sp)
        }
    }
    if (role.contains("admin") || role.contains("owner") || role.contains("creator") || role.contains("dev")) {
        SeasonAdminOverrideCard()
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
    var isBusy by remember { mutableStateOf(false) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) isBusy = false
        else scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { JarvisBackup.export(app, uri, if (withKeys) pass else null) }
                msg = r.message
            } finally {
                isBusy = false
            }
        }
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) isBusy = false
        else scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { JarvisBackup.restore(app, uri, pass.ifBlank { null }) }
                msg = r.message
            } finally {
                isBusy = false
            }
        }
    }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Резервная копия", color = j.accent)
            Text("Один .json: ИИ-ядро, Остров (геометрия), Бип, макросы и сценарии, профиль. API-ключи по умолчанию не выгружаются.", color = j.muted, fontSize = 12.sp)
            SoftLine()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Зашифрованные ключи в файле", color = j.text, modifier = Modifier.weight(1f))
                Switch(checked = withKeys, onCheckedChange = { withKeys = it })
            }
            OutlinedTextField(
                pass, { pass = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (withKeys) "Фраза-пароль для шифрования" else "Фраза-пароль (для файла с ключами)") },
                modifier = Modifier.fillMaxWidth(), colors = fieldColors()
            )
            if (withKeys) Text("Фразу не восстановить. Забудете — ключи из файла вернуть нельзя.", color = j.muted, fontSize = 11.sp)
            SoftLine()
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                JOutlinedButton(enabled = !isBusy, onClick = {
                    if (withKeys && pass.length < 6) msg = "Фраза должна быть не короче 6 символов."
                    else {
                        isBusy = true
                        saver.launch("jarvis-backup.json")
                    }
                }) { Text("Сохранить полный бэкап") }
                JOutlinedButton(enabled = !isBusy, onClick = {
                    isBusy = true
                    opener.launch(arrayOf("application/json", "text/plain", "*/*"))
                }) { Text("Восстановить из файла") }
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
    val owner = LocalLifecycleOwner.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                delay(5000)
                tick++
            }
        }
    }
    val rows = remember(tick) { Diagnostics.permissionHealth(ctx) }
    val lastCheck = remember(tick) { com.jarvis.app.island.IslandWatchdogWorker.lastCheck(ctx) }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val okCount = rows.count { it.ok }
            BlockHead("Центр здоровья разрешений", "$okCount из ${rows.size}", okCount == rows.size)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(j.text.copy(alpha = 0.12f))) {
                val part = if (rows.isEmpty()) 0f else okCount.toFloat() / rows.size
                Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(j.ok))
            }
            TextButton(onClick = { tick++ }) { Text("Обновить") }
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
