package com.jarvis.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.CrashInfo
import com.jarvis.app.ui.theme.J

object CrashHub {
    var visible by mutableStateOf(false)
    var text by mutableStateOf("")
    var safeNote by mutableStateOf("")

    fun init(ctx: Context) {
        if (CrashInfo.isUnseen(ctx)) {
            open(ctx)
            CrashInfo.markSeen(ctx)
        }
        safeNote = CrashInfo.consumeSafeNote(ctx)
        if (safeNote.isNotBlank() && !visible) {
            text = CrashInfo.read(ctx)
            visible = true
        }
    }

    fun open(ctx: Context) {
        val t = CrashInfo.read(ctx)
        if (t.isBlank()) return
        text = t
        CrashInfo.copyToClipboard(ctx, t)
        visible = true
    }
}

@Composable
fun CrashOverlay() {
    if (!CrashHub.visible) return
    val ctx = LocalContext.current
    val j = J()
    androidx.activity.compose.BackHandler { CrashHub.visible = false }
    Column(
        Modifier.fillMaxSize().background(j.bg).statusBarsPadding().navigationBarsPadding().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Приложение падало", color = j.warn, fontSize = 20.sp)
        Text("Текст ошибки уже скопирован в буфер обмена. Просто вставьте его в чат разработчику.", color = j.text, fontSize = 13.sp)
        if (CrashHub.safeNote.isNotBlank()) Text(CrashHub.safeNote, color = j.accent, fontSize = 13.sp)
        Column(Modifier.weight(1f).background(j.card).verticalScroll(rememberScrollState()).padding(8.dp)) {
            Text(
                if (CrashHub.text.isBlank()) "Файла с ошибкой нет." else CrashHub.text.take(6000),
                color = j.text,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JButton(onClick = { CrashInfo.copyToClipboard(ctx, CrashHub.text) }) { Text("Копировать") }
            JOutlinedButton(onClick = {
                val i = Intent(Intent.ACTION_SEND)
                i.type = "text/plain"
                i.putExtra(Intent.EXTRA_TEXT, CrashHub.text)
                val chooser = Intent.createChooser(i, "Отправить текст сбоя")
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(chooser)
            }) { Text("Отправить") }
            JOutlinedButton(onClick = { CrashHub.visible = false }) { Text("Закрыть") }
        }
        JOutlinedButton(onClick = {
            CrashInfo.clear(ctx)
            CrashHub.visible = false
        }) { Text("Закрыть и очистить") }
    }
}
