package com.jarvis.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.JarvisApp
import com.jarvis.app.data.Memory
import com.jarvis.app.data.UserScenarios
import com.jarvis.app.ui.theme.J

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemorySection() {
    val app = LocalContext.current.applicationContext as JarvisApp
    val j = J()
    var facts by remember { mutableStateOf(Memory.list(app.prefs)) }
    var text by remember { mutableStateOf("") }
    var on by remember { mutableStateOf(Memory.enabled(app.prefs)) }
    Text("Память", color = j.accent)
    Text("Что я помню о вас. Скажите «запомни, что …» или добавьте здесь; «забудь …» удаляет, «что ты обо мне знаешь» зачитывает. Факты лежат на телефоне, а когда память включена, они добавляются к запросам в облако ИИ.", color = j.muted, fontSize = 12.sp)
    FilterChip(selected = on, onClick = { on = !on; Memory.setEnabled(app.prefs, on) }, label = { Text("Использовать память в ответах") })
    facts.forEachIndexed { i, f ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(f, color = j.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
            JOutlinedButton(onClick = {
                Memory.remove(app.prefs, i)
                facts = Memory.list(app.prefs)
            }) { Text("Удалить") }
        }
    }
    OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Новый факт, например: меня зовут Бир, делаю рэп") }, colors = fieldColors())
    JButton(onClick = {
        if (Memory.add(app.prefs, text)) {
            text = ""
            facts = Memory.list(app.prefs)
        }
    }) { Text("Запомнить") }
}

@Composable
fun ScenariosSection() {
    val app = LocalContext.current.applicationContext as JarvisApp
    val j = J()
    var items by remember { mutableStateOf(UserScenarios.list(app.prefs)) }
    var name by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    Text("Сценарии", color = j.accent)
    Text("Одна фраза выполняет несколько команд подряд: «режим <название>». Шаги это обычные команды, по одной на строку: «громкость 25», «яркость 35», «включи не беспокоить», «открой spotify», «режим ночь». Для «Не беспокоить» Android попросит разрешение один раз.", color = j.muted, fontSize = 12.sp)
    items.forEach { s ->
        SectionCard {
            Text("Режим " + s.name, color = j.text)
            Text(s.steps.joinToString(" → "), color = j.muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                JButton(onClick = { app.center.submit("режим " + s.name) }) { Text("Запустить") }
                JOutlinedButton(onClick = {
                    UserScenarios.remove(app.prefs, s.id)
                    items = UserScenarios.list(app.prefs)
                }) { Text("Удалить") }
            }
        }
    }
    OutlinedTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Название, например студия") }, colors = fieldColors(), singleLine = true)
    OutlinedTextField(value = steps, onValueChange = { steps = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Шаги, по одному на строку") }, colors = fieldColors(), minLines = 3, maxLines = 8)
    JButton(onClick = {
        if (UserScenarios.add(app.prefs, name, steps)) {
            name = ""
            steps = ""
            items = UserScenarios.list(app.prefs)
            note = "Сценарий сохранён."
        } else {
            note = "Заполните название и хотя бы один шаг."
        }
    }) { Text("Сохранить сценарий") }
    if (note.isNotBlank()) Text(note, color = j.ok, fontSize = 12.sp)
}
