package com.jarvis.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.jarvis.app.JarvisApp
import com.jarvis.app.listen.ListenHub
import com.jarvis.app.ui.theme.J
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WakeExtras() {
    val j = J()
    val app = LocalContext.current.applicationContext as JarvisApp
    var heard by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(app.prefs.keepAwake()) }
    var dlg by remember { mutableStateOf(app.prefs.dialogMode()) }
    var dsec by remember { mutableStateOf(app.prefs.dialogSeconds()) }
    var age by remember { mutableStateOf(-1L) }
    LaunchedEffect(Unit) {
        while (true) {
            heard = ListenHub.heard
            status = ListenHub.status
            age = if (ListenHub.lastAudioAt == 0L) -1L else (System.currentTimeMillis() - ListenHub.lastAudioAt) / 1000L
            delay(500)
        }
    }
    Text("Что я слышу сейчас", color = j.text)
    Text(if (heard.isBlank()) "(тишина или фон выключен)" else heard, color = j.accent, fontSize = 14.sp)
    Text("Статус: " + status, color = j.muted, fontSize = 12.sp)
    FilterChip(
        selected = keep,
        onClick = { keep = !keep; app.prefs.setKeepAwake(keep) },
        label = { Text("Не давать процессору засыпать (надёжнее в фоне, тратит батарею)") }
    )
    Text("Изменение вступает в силу после перезапуска фонового режима. Если телефон всё равно убивает службу: закрепите приложение в «Недавних» и разрешите автозапуск и работу в фоне в настройках батареи.", color = j.muted, fontSize = 12.sp)
    Text(
        if (age < 0) "Микрофон: нет данных (фон выключен)" else if (age < 3) "Микрофон: звук идёт" else "Микрофон: звука нет уже " + age + " с. Возможно, система усыпила службу.",
        color = j.muted,
        fontSize = 12.sp
    )
    Text("Живой диалог", color = j.text)
    FilterChip(selected = dlg, onClick = { dlg = !dlg; app.prefs.setDialogMode(dlg) }, label = { Text("После ответа слушать дальше без слова «Бирфорт»") })
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(6, 15, 30).forEach { s ->
            FilterChip(selected = dsec == s, onClick = { dsec = s; app.prefs.setDialogSeconds(s) }, label = { Text(s.toString() + " с") })
        }
    }
    Text("Пока ассистент говорит, он не слушает сам себя. Прервать можно словом «Бирфорт», «Джарвис» или «Стоп». Закончить диалог: «Стоп».", color = j.muted, fontSize = 12.sp)
}
