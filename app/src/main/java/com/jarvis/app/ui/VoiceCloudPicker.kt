package com.jarvis.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.JarvisApp
import com.jarvis.app.ui.theme.J
import com.jarvis.app.vm.JarvisViewModel
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceCloudPicker(vm: JarvisViewModel) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as JarvisApp
    val prefs = app.prefs
    val j = J()
    var engine by remember { mutableStateOf(prefs.voiceEngine()) }
    var model by remember { mutableStateOf(prefs.gemModel()) }
    var voice by remember { mutableStateOf(prefs.gemVoice()) }
    var style by remember { mutableStateOf(prefs.gemStyle()) }
    var err by remember { mutableStateOf("") }
    var eng by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            err = app.tts.lastCloudError
            eng = app.tts.lastEngine
            delay(800)
        }
    }
    Text("Нейроголос Birfort", color = j.accent)
    Text("Настоящий голос от Gemini по твоему ключу (тому же, что для чата). Если у ключа нет доступа или квоты, приложение само вернётся на системный голос.", color = j.muted, fontSize = 12.sp)
    Text("Источник голоса", color = j.text)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("auto" to "Авто", "gemini" to "Gemini", "system" to "Системный").forEach { (id, label) ->
            FilterChip(selected = engine == id, onClick = { engine = id; prefs.setVoiceEngine(id) }, label = { Text(label) })
        }
    }
    Text(
        "Последняя реплика озвучена: " + (if (eng == "gemini") "нейроголосом Gemini." else "системным голосом.") +
            (if (eng != "gemini" && engine != "system") " Нейроголос не сработал, причина ниже. Пока он не работает, все голоса звучат одинаково (это один системный)." else ""),
        color = j.muted,
        fontSize = 12.sp
    )
    Text("Голос", color = j.text)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            "Charon" to "Charon · информативный",
            "Algenib" to "Algenib · хрипловатый",
            "Fenrir" to "Fenrir · азартный",
            "Puck" to "Puck · бодрый",
            "Gacrux" to "Gacrux · зрелый",
            "Achird" to "Achird · дружелюбный",
            "Orus" to "Orus · уверенный",
            "Alnilam" to "Alnilam · твёрдый",
            "Iapetus" to "Iapetus · чёткий",
            "Schedar" to "Schedar · ровный",
            "Umbriel" to "Umbriel · лёгкий",
            "Algieba" to "Algieba · плавный",
            "Kore" to "Kore · твёрдый (жен.)",
            "Sulafat" to "Sulafat · тёплый (жен.)",
            "Zephyr" to "Zephyr · яркий (жен.)"
        ).forEach { (name, label) ->
            FilterChip(selected = voice == name, onClick = { voice = name; prefs.setGemVoice(name) }, label = { Text(label) })
        }
    }
    Text("Манера", color = j.text)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("calm" to "Спокойный", "warm" to "Тёплый", "crisp" to "Чёткий").forEach { (id, label) ->
            FilterChip(selected = style == id, onClick = { style = id; prefs.setGemStyle(id) }, label = { Text(label) })
        }
    }
    Text("Модель голоса", color = j.text)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            "gemini-3.1-flash-tts-preview" to "3.1 (основная)",
            "gemini-3.8-flash-tts" to "3.8 новая",
            "gemini-2.5-flash-preview-tts" to "2.5 дешёвая"
        ).forEach { (id, label) ->
            FilterChip(selected = model == id, onClick = { model = id; prefs.setGemModel(id) }, label = { Text(label) })
        }
    }
    JButton(onClick = { vm.previewVoice() }) { Text("Прослушать") }
    if (err.isNotBlank()) Text("Последняя ошибка голоса: " + err, color = j.warn, fontSize = 12.sp)
}
