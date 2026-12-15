package com.jarvis.app.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.sp
import com.jarvis.app.JarvisApp
import com.jarvis.app.data.Vault
import com.jarvis.app.ui.theme.J

@Composable
fun VaultSection() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as JarvisApp
    val j = J()
    var items by remember { mutableStateOf(Vault.list(app.secure)) }
    var name by remember { mutableStateOf("") }
    var pkg by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    Text("Сейф паролей", color = j.accent)
    Text("Пароли хранятся зашифрованно на телефоне и никогда не уходят в ИИ. Чтобы ввести пароль: откройте экран входа и скажите или напишите «введи пароль <название>». Нужна включённая служба доступности. В банковских и платёжных приложениях ввод запрещён.", color = j.muted, fontSize = 12.sp)
    items.forEach { e ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                e.name + (if (e.pkg.isBlank()) "" else " · " + e.pkg) + " · ••••••",
                color = j.text,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            JOutlinedButton(onClick = {
                Vault.remove(app.secure, e.id)
                items = Vault.list(app.secure)
            }) { Text("Удалить") }
        }
    }
    OutlinedTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Название, например telegram") }, colors = fieldColors(), singleLine = true)
    OutlinedTextField(value = pkg, onValueChange = { pkg = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Пакет приложения (по желанию)") }, colors = fieldColors(), singleLine = true)
    OutlinedTextField(
        value = secret,
        onValueChange = { secret = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Пароль") },
        colors = fieldColors(),
        singleLine = true,
        visualTransformation = PasswordVisualTransformation()
    )
    JButton(onClick = {
        if (Vault.add(app.secure, name, pkg, secret)) {
            name = ""
            pkg = ""
            secret = ""
            items = Vault.list(app.secure)
            note = "Сохранено в сейф."
        } else {
            note = "Заполните название и пароль."
        }
    }) { Text("В сейф") }
    if (note.isNotBlank()) Text(note, color = j.ok, fontSize = 12.sp)
}
