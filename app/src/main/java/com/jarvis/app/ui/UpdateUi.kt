package com.jarvis.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.cloud.GithubUpdater
import com.jarvis.app.ui.theme.J

/**
 * Стеклянное окно «Доступно обновление vX.X.X» поверх любого экрана.
 * Тихая проверка выполняется один раз при запуске (повторные композиции её не дублируют).
 */
@Composable
fun UpdateHost() {
    val ctx = LocalContext.current
    val j = J()
    val st by GithubUpdater.state.collectAsState()
    LaunchedEffect(Unit) { GithubUpdater.check(ctx, manual = false) }
    val info = st.info
    val shown = info != null && !st.hidden && (st.phase == "available" || st.phase == "downloading" || st.phase == "ready" || st.phase == "error")
    if (shown && info != null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.padding(24.dp).widthIn(max = 420.dp)) {
                Box(
                    Modifier
                        .background(Color(0xFF0E0B16).copy(alpha = 0.94f), RoundedCornerShape(22.dp))
                        .border(1.dp, j.accent.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                        .padding(16.dp)
                ) {
                    Column(Modifier.fillMaxWidth().padding(4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Доступно обновление v${info.version}", color = j.accent, fontSize = 18.sp)
                        Text("Сейчас установлена v${GithubUpdater.currentVersion(ctx)}", color = j.muted, fontSize = 12.sp)
                        val installed = GithubUpdater.currentVersion(ctx)
                        var fullHistory by remember(info.version) { mutableStateOf(false) }
                        val shortNotes = remember(info.notes, info.version, installed) {
                            trimReleaseNotes(info.notes, info.version, installed)
                        }
                        val notes = if (fullHistory) info.notes else shortNotes
                        Box(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                            Text(notes.ifBlank { "Описание изменений не указано." }.take(if (fullHistory) 20000 else 3000), color = j.text, fontSize = 13.sp)
                        }
                        if (shortNotes != info.notes.trim()) {
                            TextButton(onClick = { fullHistory = !fullHistory }) {
                                Text(if (fullHistory) "Свернуть" else "Полная история")
                            }
                        }
                        if (st.phase == "downloading") {
                            LinearProgressIndicator(progress = { st.progress / 100f }, modifier = Modifier.fillMaxWidth(), color = j.accent)
                            Text("Загрузка: ${st.progress}%", color = j.muted, fontSize = 12.sp)
                        }
                        if (st.message.isNotBlank()) {
                            Text(st.message, color = if (st.phase == "error") j.bad else j.warn, fontSize = 12.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (st.phase != "downloading") {
                                TextButton(onClick = { GithubUpdater.dismiss() }) { Text("Позже") }
                            }
                            JButton(
                                onClick = { GithubUpdater.startUpdate(ctx) },
                                enabled = st.phase != "downloading",
                                colors = neonButton()
                            ) {
                                Text(
                                    when (st.phase) {
                                        "downloading" -> "Скачиваю…"
                                        "ready" -> "Установить"
                                        "error" -> "Повторить"
                                        else -> "Обновить"
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Заголовок версии: «## 10.8.0», «v10.7», «**Версия 10.6.0**». Пункты списков не считаются. */
private val versionHeading = Regex(
    """^\s*(?:#{1,6}\s*)?(?:\*\*|__)?\[?(?:(?:Jarvis|Birfort|Версия|Version|Release|Что нового(?: в)?)\s*)*(?:v(?=\d))?(\d+\.\d+(?:\.\d+)?)(?![\d.])""",
    RegexOption.IGNORE_CASE
)

private fun compareVersions(a: String, b: String): Int {
    val x = a.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val y = b.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) {
        val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
        if (c != 0) return c
    }
    return 0
}

/** Целевая версия плюс максимум две предыдущие, если они новее установленной. */
internal fun trimReleaseNotes(raw: String, target: String, installed: String): String {
    var keep = true // вступление до первого заголовка сохраняем
    var older = 0
    val out = StringBuilder()
    for (line in raw.trim().lines()) {
        val v = versionHeading.find(line)?.groupValues?.get(1)
        if (v != null) {
            keep = when {
                compareVersions(v, target) == 0 -> true
                compareVersions(v, target) < 0 && compareVersions(v, installed) > 0 -> ++older <= 2
                else -> false
            }
        }
        if (keep) out.appendLine(line)
    }
    return out.toString().trim().ifEmpty { raw.trim() }
}
