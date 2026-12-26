package com.jarvis.app.ui

import com.jarvis.app.ui.theme.J

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.jarvis.app.island.BlackBox
import java.text.DateFormat
import java.util.Date

@Composable
fun BlackBoxCard() {
    val c = LocalContext.current
    var sparks by remember { mutableStateOf(com.jarvis.app.island.ChargeSparks.enabled(c)) }
    SectionCard {
        SettingSwitch("Эффекты: зарядка и билды", "Нужно разрешение «поверх других окон». Выключены в eco.", sparks) {
            sparks = it
            com.jarvis.app.island.ChargeSparks.setEnabled(c, it)
        }
    }
    var on by remember { mutableStateOf(BlackBox.enabled(c)) }
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var appFilter by remember { mutableStateOf("") }
    var excluded by remember { mutableStateOf(BlackBox.excluded(c)) }
    var items by remember { mutableStateOf(emptyList<BlackBox.Entry>()) }
    var reload by remember { mutableIntStateOf(0) }
    // запись идёт в фоне: перечитываем чуть позже и пока список открыт
    LaunchedEffect(open, reload) {
        while (open) {
            kotlinx.coroutines.delay(300)
            items = BlackBox.load(c).reversed()
            kotlinx.coroutines.delay(2000)
        }
    }
    SectionCard {
        SettingSwitch("Чёрный ящик уведомлений", "Только на этом телефоне, 7 дней, до 200 записей. Коды и банки не пишутся.", on) {
            on = it
            BlackBox.setEnabled(c, it)
            reload++
        }
        JOutlinedButton(onClick = { open = !open; items = BlackBox.load(c).reversed() }) {
            Text(if (open) "Скрыть историю" else "Показать историю")
        }
        if (open) Column {
            OutlinedTextField(query, { query = it }, label = { Text("Поиск") })
            OutlinedTextField(appFilter, { appFilter = it }, label = { Text("Приложение (часть пакета)") })
            OutlinedTextField(excluded, { excluded = it; BlackBox.setExcluded(c, it) }, label = { Text("Исключения через запятую") })
            JOutlinedButton(onClick = { BlackBox.clear(c); items = emptyList(); reload++ }) { Text("Очистить всё") }
            items.filter { it.app.contains(appFilter, true) && (it.title + " " + it.text).contains(query, true) }
                .take(50)
                .forEach {
                    val mark = if (it.gone) " · быстро убрано" else ""
                    Text("${it.title}: ${it.text}", fontSize = 14.sp)
                    Text("${it.app} · ${DateFormat.getDateTimeInstance().format(Date(it.at))}$mark", color = J().muted, fontSize = 11.sp)
                }
        }
    }
}
