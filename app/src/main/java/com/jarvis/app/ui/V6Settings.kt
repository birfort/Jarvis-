package com.jarvis.app.ui

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.JarvisApp
import com.jarvis.app.agent.JarvisA11yService
import com.jarvis.app.brain.ChatTurn
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.brain.LlmException
import com.jarvis.app.brain.LlmGate
import com.jarvis.app.brain.Mood
import com.jarvis.app.brain.V6Provider
import com.jarvis.app.bip.BipAvatarView
import com.jarvis.app.bip.BipEmotion
import com.jarvis.app.bip.BipHost
import com.jarvis.app.bip.BipOverlayService
import com.jarvis.app.bip.BipPrefs
import com.jarvis.app.bip.BipSkin
import com.jarvis.app.bip.BipSkinManager
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import com.jarvis.app.business.CrmEngine
import com.jarvis.app.memory.MemoryManager
import com.jarvis.app.ui.theme.J
import com.jarvis.app.vm.JarvisViewModel
import com.jarvis.app.voice.EdgeTtsPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Раздел настроек «ИИ-Ядро, Генераторы и Агент v6.0». */
@Composable
fun V6SettingsPage(vm: JarvisViewModel) {
    val j = J()
    Text("ИИ-Ядро, Генераторы и Агент v6.0", color = j.accent, fontSize = 18.sp)
    ProviderBlock(vm)
    CharacterBlock()
    VoiceBlock(vm)
    MemoryBlock()
    AgentBusinessBlock()
    BipBlock(vm)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderBlock(vm: JarvisViewModel) {
    val j = J()
    val app = LocalContext.current.applicationContext as JarvisApp
    val cfg = app.v6
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf(cfg.provider()) }
    var model by remember { mutableStateOf(provider?.let { cfg.model(it) }.orEmpty()) }
    var groq by remember { mutableStateOf("") }
    var openrouter by remember { mutableStateOf("") }
    var hf by remember { mutableStateOf("") }
    var suno by remember { mutableStateOf("") }
    var sunoUrl by remember { mutableStateOf(cfg.sunoUrl()) }
    var localUrl by remember { mutableStateOf(cfg.localUrl()) }

    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Провайдер и API-ключи", color = j.accent)
            Text("Пока провайдер не выбран, работает прежний ИИ из раздела «Мозг». Ключи хранятся в зашифрованном хранилище.", color = j.muted, fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = provider == null, onClick = {
                    provider = null
                    cfg.setProvider(null)
                    model = ""
                }, label = { Text("Прежний ИИ") })
                V6Provider.entries.forEach { p ->
                    FilterChip(selected = provider == p, onClick = {
                        provider = p
                        cfg.setProvider(p)
                        model = cfg.model(p)
                    }, label = { Text(p.title) })
                }
            }
            provider?.let { p ->
                OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Модель (${p.title})") }, colors = fieldColors())
            }
            OutlinedTextField(
                groq, { groq = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (cfg.key(V6Provider.GROQ).isNotBlank()) "Groq API Key (сохранён)" else "Groq API Key") }, colors = fieldColors()
            )
            OutlinedTextField(
                openrouter, { openrouter = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (cfg.key(V6Provider.OPENROUTER).isNotBlank()) "OpenRouter API Key (сохранён)" else "OpenRouter API Key") }, colors = fieldColors()
            )
            OutlinedTextField(
                hf, { hf = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (cfg.hfToken().isNotBlank()) "HuggingFace Token (сохранён)" else "HuggingFace Token") }, colors = fieldColors()
            )
            OutlinedTextField(
                suno, { suno = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (cfg.sunoToken().isNotBlank()) "Suno/Udio Token (сохранён)" else "Suno/Udio Token (необязательно)") }, colors = fieldColors()
            )
            OutlinedTextField(sunoUrl, { sunoUrl = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Адрес Suno-шлюза (suno-api), необязательно") }, colors = fieldColors())
            OutlinedTextField(localUrl, { localUrl = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Локальный сервер, например http://127.0.0.1:8080/v1") }, colors = fieldColors())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                JButton(onClick = {
                    if (groq.isNotBlank()) cfg.setKey(V6Provider.GROQ, groq)
                    if (openrouter.isNotBlank()) cfg.setKey(V6Provider.OPENROUTER, openrouter)
                    if (hf.isNotBlank()) cfg.setHfToken(hf)
                    if (suno.isNotBlank()) cfg.setSunoToken(suno)
                    cfg.setSunoUrl(sunoUrl)
                    cfg.setLocalUrl(localUrl)
                    provider?.let { if (model.isNotBlank()) cfg.setModel(it, model) }
                    groq = ""
                    openrouter = ""
                    hf = ""
                    suno = ""
                    vm.showBanner(if (cfg.active()) "Сохранено. Ядро v6.0 включено." else "Сохранено. Для выбранного провайдера ещё нет ключа или адреса.")
                }, colors = neonButton()) { Text("Сохранить") }
                JOutlinedButton(onClick = {
                    val p = provider
                    if (p == null || !cfg.ready(p)) {
                        vm.showBanner("Выберите провайдера и сохраните ключ.")
                    } else {
                        scope.launch(Dispatchers.IO) {
                            LlmGate.begin()
                            try {
                                JarvisBrain.complete(cfg, "Ответь одним словом: ок.", listOf(ChatTurn("user", "ping")), 8, temperature = 0.0, readTimeoutSec = 30)
                                vm.showBanner("Связь есть: ${p.title}, модель ${cfg.model(p)}.")
                            } catch (e: LlmException) {
                                vm.showBanner(e.message ?: "Не удалось связаться.")
                            }
                        }
                    }
                }) { Text("Проверить") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CharacterBlock() {
    val j = J()
    val app = LocalContext.current.applicationContext as JarvisApp
    val cfg = app.v6
    var mood by remember { mutableStateOf(cfg.mood()) }
    var profanity by remember { mutableStateOf(cfg.allowProfanity()) }
    var sass by remember { mutableStateOf(cfg.sassLevel()) }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Характер и личность Джарвиса", color = j.accent)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Mood.entries.forEach { m ->
                    FilterChip(selected = mood == m, onClick = {
                        mood = m
                        cfg.setMood(m)
                    }, label = { Text(m.title) })
                }
            }
            Text("В «Авто» Джарвис подстраивается под время суток и тон ваших сообщений, после 23:00 включается «Ночной вайб».", color = j.muted, fontSize = 12.sp)
            SettingSwitch("Разрешить маты / Без фильтра", "Мат только к месту, без оскорблений людей по признакам и без мата в серьёзных темах.", profanity) {
                profanity = it
                cfg.setAllowProfanity(it)
            }
            Text("Уровень дерзости: $sass (1 — ирония, 2 — дерзкий сленг, 3 — без цензуры)", color = if (profanity) j.text else j.muted)
            Slider(
                value = sass.toFloat(), onValueChange = {
                    sass = it.roundToInt().coerceIn(1, 3)
                    cfg.setSassLevel(sass)
                }, valueRange = 1f..3f, steps = 1, enabled = profanity
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceBlock(vm: JarvisViewModel) {
    val j = J()
    val app = LocalContext.current.applicationContext as JarvisApp
    val cfg = app.v6
    var on by remember { mutableStateOf(cfg.edgeToggle()) }
    var voice by remember { mutableStateOf(cfg.edgeVoice()) }
    var rate by remember { mutableStateOf(cfg.edgeRate()) }
    var pitch by remember { mutableStateOf(cfg.edgePitch()) }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Голос (Edge-TTS)", color = j.accent)
            SettingSwitch("Нейроголос Edge", "Текст ответа уходит в Microsoft Edge TTS. Без сети включится системный голос. Работает при включённом ядре v6.0.", on) {
                on = it
                cfg.setEdgeEnabled(it)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EdgeTtsPlayer.VOICES.forEach { v ->
                    FilterChip(selected = voice == v.id, onClick = {
                        voice = v.id
                        cfg.setEdgeVoice(v.id)
                    }, label = { Text(v.title) })
                }
            }
            Text("Скорость: ${if (rate > 0) "+" else ""}$rate%", color = j.text)
            Slider(value = rate.toFloat(), onValueChange = {
                rate = it.roundToInt()
                cfg.setEdgeRate(rate)
            }, valueRange = -50f..50f)
            Text("Тембр: ${if (pitch > 0) "+" else ""}$pitch Гц", color = j.text)
            Slider(value = pitch.toFloat(), onValueChange = {
                pitch = it.roundToInt()
                cfg.setEdgePitch(pitch)
            }, valueRange = -30f..30f)
            JOutlinedButton(onClick = {
                if (!cfg.edgeEnabled()) vm.showBanner("Edge-голос выключен или не настроено ядро v6.0: прозвучит системный голос.")
                app.tts.speak(if (voice.startsWith("ru")) "Привет! Так теперь звучит мой голос." else "Hi! This is how I sound now.", 2)
            }) { Text("Проверить голос") }
        }
    }
}

@Composable
private fun MemoryBlock() {
    val j = J()
    var open by remember { mutableStateOf(false) }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Долговременная память ИИ", color = j.accent)
            Text("Джарвис сам запоминает факты о вас из разговоров и подмешивает их в ответы. Пароли и номера карт не сохраняются.", color = j.muted, fontSize = 12.sp)
            JOutlinedButton(onClick = { open = true }) { Text("Управление памятью") }
        }
    }
    if (open) MemoryDialog { open = false }
}

@Composable
private fun MemoryDialog(onClose: () -> Unit) {
    val j = J()
    val scope = rememberCoroutineScope()
    val facts by MemoryManager.observe().collectAsState(initial = emptyList())
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
        dismissButton = {
            TextButton(onClick = { scope.launch(Dispatchers.IO) { MemoryManager.clear() } }) { Text("Очистить всё") }
        },
        title = { Text("Память (${facts.size})") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (facts.isEmpty()) Text("Пока ничего не запомнено.", color = j.muted)
                facts.forEach { f ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(f.text, color = j.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { scope.launch(Dispatchers.IO) { MemoryManager.delete(f.id) } }) { Text("✕") }
                    }
                }
            }
        }
    )
}

@Composable
private fun AgentBusinessBlock() {
    val j = J()
    val ctx = LocalContext.current
    val app = ctx.applicationContext as JarvisApp
    val cfg = app.v6
    var a11y by remember { mutableStateOf(JarvisA11yService.instance != null) }
    var confirm by remember { mutableStateOf(cfg.confirmDanger()) }
    var biz by remember { mutableStateOf(cfg.bizAssistant()) }
    var crm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            a11y = JarvisA11yService.instance != null
            delay(1500)
        }
    }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("UI-Агент и Бизнес", color = j.accent)
            Text(
                if (a11y) "Служба доступности: включена" else "Служба доступности: выключена. Без неё агент не управляет экраном.",
                color = if (a11y) j.text else j.warn
            )
            JOutlinedButton(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Открыть спец. возможности") }
            SettingSwitch(
                "Подтверждать опасные действия в острове",
                "Перед отправкой, публикацией и удалением остров спросит «Да / Отмена». Оплата и переводы подтверждаются всегда.", confirm
            ) {
                confirm = it
                cfg.setConfirmDanger(it)
            }
            SettingSwitch("Бизнес-суфлёр в уведомлениях", "У делового сообщения появится кнопка «Ответ ИИ». Текст уходит в ИИ только после нажатия.", biz) {
                biz = it
                cfg.setBizAssistant(it)
            }
            JButton(onClick = { crm = true }, colors = neonButton()) { Text("Мои проекты (Мини-CRM)") }
        }
    }
    if (crm) CrmDialog { crm = false }
}

@Composable
private fun CrmDialog(onClose: () -> Unit) {
    val j = J()
    val scope = rememberCoroutineScope()
    val db = MemoryManager.database()
    val projects by db.crm().observe().collectAsState(initial = emptyList())
    val sites by db.sites().observe().collectAsState(initial = emptyList())
    val earned by produceState(0.0, projects) {
        val c = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.DAY_OF_MONTH, 1); set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0)
        }
        value = kotlinx.coroutines.withContext(Dispatchers.IO) { db.crm().earned(c.timeInMillis, System.currentTimeMillis()) }
    }
    val fmt = remember { SimpleDateFormat("d MMM HH:mm", Locale("ru")) }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
        title = { Text("Мои проекты") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Заработано за месяц: ${CrmEngine.money(earned)}", color = j.accent)
                if (projects.isEmpty()) Text("Заказов пока нет. Скажите: «Запиши заказ на лендинг за 15 000, сдать в пятницу».", color = j.muted, fontSize = 13.sp)
                projects.forEach { p ->
                    Column {
                        Text(p.title, color = j.text)
                        Text("${CrmEngine.money(p.amount)} · ${CrmEngine.statusTitle(p.status)} · ${CrmEngine.deadlineLabel(p.deadline)}", color = j.muted, fontSize = 12.sp)
                        Row {
                            TextButton(onClick = {
                                scope.launch(Dispatchers.IO) {
                                    val next = CrmEngine.nextStatus(p.status)
                                    val now = System.currentTimeMillis()
                                    db.crm().update(p.copy(status = next, updatedAt = now, closedAt = if (next == "done") now else 0L))
                                }
                            }) { Text("→ ${CrmEngine.statusTitle(CrmEngine.nextStatus(p.status))}") }
                            TextButton(onClick = { scope.launch(Dispatchers.IO) { db.crm().delete(p) } }) { Text("Удалить") }
                        }
                    }
                }
                Text("Слежение за сайтами", color = j.accent)
                if (sites.isEmpty()) Text("Пока нет. Скажите: «Следи за этим сайтом» и дайте ссылку.", color = j.muted, fontSize = 13.sp)
                sites.forEach { s ->
                    Column {
                        Text(s.title.ifBlank { s.url }, color = j.text)
                        Text(
                            s.url.take(48) + " · раз в ${s.intervalMin} мин · проверено ${fmt.format(Date(s.lastCheck))}" +
                                (if (s.lastChange > 0) " · изменения ${fmt.format(Date(s.lastChange))}" else "") +
                                (if (s.lastError.isNotBlank()) " · ошибка: ${s.lastError}" else ""),
                            color = j.muted, fontSize = 12.sp
                        )
                        TextButton(onClick = { scope.launch(Dispatchers.IO) { db.sites().delete(s) } }) { Text("Перестать следить") }
                    }
                }
            }
        }
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BipBlock(vm: JarvisViewModel) {
    val j = J()
    val ctx = LocalContext.current
    val app = ctx.applicationContext as JarvisApp
    val cfg = app.v6
    var on by remember { mutableStateOf(BipPrefs.enabled(app)) }
    var vision by remember { mutableStateOf(BipPrefs.vision(app)) }
    var tiktok by remember { mutableStateOf(BipPrefs.tiktok(app)) }
    var local by remember { mutableStateOf(BipPrefs.local(app)) }
    var bgMain by remember { mutableStateOf("") }
    var bgFallback by remember { mutableStateOf("") }
    var freq by remember { mutableStateOf(BipPrefs.freq(app)) }
    var skin by remember { mutableStateOf(BipSkinManager.selected(app)) }
    var preview by remember { mutableStateOf<BipSkin?>(null) }
    var vmodel by remember { mutableStateOf("") }
    var stats by remember { mutableStateOf(BipSkinManager.progressText(app)) }
    LaunchedEffect(Unit) {
        while (true) {
            stats = BipSkinManager.progressText(app)
            delay(2000)
        }
    }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Маскот Bip (Экранный друг)", color = j.accent)
            Text(
                "Бип читает текст экрана через службу доступности и тратит запросы ИИ только по событиям: новое сообщение в чате, задержка на ролике дольше 4 секунд или ваш тап. " +
                    "В режиме «Карман» (смахните его за край экрана) и в Острове он ничего не читает и никуда не отправляет. Банки и экраны безопасности он не трогает.",
                color = j.muted, fontSize = 12.sp
            )
            SettingSwitch("Включить Бипа", "Плавающий шар поверх всех окон. Нужно право «Поверх других окон».", on) { want ->
                if (want && !Settings.canDrawOverlays(ctx)) {
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    vm.showBanner("Разрешите показ поверх окон и включите Бипа ещё раз.")
                } else {
                    on = want
                    BipPrefs.setEnabled(app, want)
                    if (want) BipOverlayService.start(app) else BipOverlayService.stop(app)
                    if (want && !cfg.active()) vm.showBanner("Бип включён, но для анализа нужен ключ Groq или OpenRouter выше.")
                }
            }
            SettingSwitch("Анализ картинок и мемов (Vision)", "Тихий снимок экрана, сжатый до 720 px, уходит в Vision-модель. Android 11+.", vision) {
                vision = it
                BipPrefs.setVision(app, it)
            }
            SettingSwitch("Реакции на TikTok / видео", "Бип смеётся и комментирует ролики в характере Джарвиса. На тяжёлых темах молчит.", tiktok) {
                tiktok = it
                BipPrefs.setTiktok(app, it)
            }
            SettingSwitch("Локальные реакции (бесплатно)", "Бип следит за вашей печатью и словами в чатах прямо на телефоне: 0 запросов к ИИ. Поля паролей и банки игнорируются.", local) {
                local = it
                BipPrefs.setLocal(app, it)
            }
            Text("Частота реакций", color = j.text)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("tap" to "Только по тапу", "smart" to "Умный авто", "max" to "Максимальный кент").forEach { (id, label) ->
                    FilterChip(selected = freq == id, onClick = {
                        freq = id
                        BipPrefs.setFreq(app, id)
                    }, label = { Text(label) })
                }
            }
            Text("Скин · $stats", color = j.text)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BipSkin.entries.forEach { s ->
                    val open = BipSkinManager.unlocked(app, s)
                    FilterChip(selected = skin == s, onClick = {
                        if (open) {
                            BipSkinManager.select(app, s)
                            skin = s
                        } else {
                            vm.showBanner("«${s.title}» откроется на уровне ${s.minLevel}.")
                        }
                    }, label = { Text(if (open) s.title else "🔒 ${s.title} · ур. ${s.minLevel}") })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                JOutlinedButton(onClick = { preview = skin }) { Text("Предпросмотр скинов") }
                JOutlinedButton(onClick = {
                    if (BipHost.started) BipHost.recenter() else vm.showBanner("Бип выключен.")
                }) { Text("Вернуть Бипа в центр") }
            }
            OutlinedTextField(
                bgMain, { bgMain = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Фоновая модель Groq (сейчас: ${BipPrefs.bgModel(app)})") }, colors = fieldColors()
            )
            OutlinedTextField(
                bgFallback, { bgFallback = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Запасная при лимите 429 (сейчас: ${BipPrefs.bgFallback(app)})") }, colors = fieldColors()
            )
            TextButton(onClick = {
                BipPrefs.setBgModels(app, bgMain.ifBlank { BipPrefs.bgModel(app) }, bgFallback.ifBlank { BipPrefs.bgFallback(app) })
                bgMain = ""
                bgFallback = ""
                vm.showBanner("Модели фонового анализа сохранены.")
            }) { Text("Сохранить фоновые модели") }
            val p = cfg.provider()
            if (p != null && p != V6Provider.LOCAL) {
                OutlinedTextField(
                    vmodel, { vmodel = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Vision-модель ${p.title} (сейчас: ${cfg.visionModel(p)})") }, colors = fieldColors()
                )
                TextButton(onClick = {
                    if (vmodel.isNotBlank()) {
                        cfg.setVisionModel(p, vmodel)
                        vmodel = ""
                        vm.showBanner("Vision-модель сохранена.")
                    }
                }) { Text("Сохранить Vision-модель") }
            }
        }
    }
    preview?.let { BipPreviewDialog(it, { preview = it }) { preview = null } }
}

@Composable
private fun BipPreviewDialog(start: BipSkin, onPick: (BipSkin?) -> Unit, onClose: () -> Unit) {
    val j = J()
    var view by remember { mutableStateOf<BipAvatarView?>(null) }
    var phones by remember { mutableStateOf(false) }
    val emotions = remember { BipEmotion.entries.toList() }
    var emoName by remember { mutableStateOf("") }
    LaunchedEffect(view) {
        var i = 0
        while (true) {
            val e = emotions[i % emotions.size]
            emoName = e.name
            view?.react(e, 1500)
            i++
            delay(1700)
        }
    }
    LaunchedEffect(phones, view) { view?.setHeadphones(phones) }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
        dismissButton = { TextButton(onClick = { phones = !phones }) { Text(if (phones) "Снять наушники" else "Надеть наушники") } },
        title = { Text(start.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AndroidView(
                    factory = { c ->
                        BipAvatarView(c).apply {
                            skin = start
                            setActive(true)
                            view = this
                        }
                    },
                    update = { it.skin = start },
                    onRelease = { it.setActive(false) },
                    modifier = Modifier.size(180.dp)
                )
                Text(emoName, color = j.accent, fontSize = 14.sp)
                Text(start.blurb, color = j.muted, fontSize = 13.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BipSkin.entries.forEach { s -> FilterChip(selected = s == start, onClick = { onPick(s) }, label = { Text(s.title) }) }
                }
            }
        }
    )
}
