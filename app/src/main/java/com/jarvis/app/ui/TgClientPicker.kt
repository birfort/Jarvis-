package com.jarvis.app.ui

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.jarvis.app.data.UserPrefs
import com.jarvis.app.telegram.telegramClientLabels
import com.jarvis.app.ui.theme.J

@Composable
fun TgClientPicker() {
    val ctx = LocalContext.current
    val prefs = remember { UserPrefs(ctx.applicationContext) }
    var chosen by remember { mutableStateOf(prefs.tgClient()) }
    val clients = remember { telegramClientLabels(ctx.applicationContext) }
    val j = J()
    Text("Какой Telegram использовать для отправки", color = j.text)
    if (clients.isEmpty()) {
        Text("Не нашёл ни одного клиента Telegram.", color = j.muted, fontSize = 12.sp)
    } else {
        clients.forEach { entry ->
            val pkg = entry.first
            val label = entry.second
            val on = chosen == pkg || (chosen.isEmpty() && pkg == clients.first().first)
            JOutlinedButton(onClick = {
                prefs.setTgClient(pkg)
                chosen = pkg
            }) {
                Text((if (on) "● " else "") + label + " (" + pkg + ")", fontSize = 12.sp)
            }
        }
    }
}
