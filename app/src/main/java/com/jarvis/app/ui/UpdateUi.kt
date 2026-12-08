package com.jarvis.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.padding(24.dp).widthIn(max = 420.dp)) {
                SectionCard {
                    Column(Modifier.fillMaxWidth().padding(4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Доступно обновление v${info.version}", color = j.accent, fontSize = 18.sp)
                        Text("Сейчас установлена v${GithubUpdater.currentVersion(ctx)}", color = j.muted, fontSize = 12.sp)
                        Box(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                            Text(info.notes.ifBlank { "Описание изменений не указано." }.take(3000), color = j.text, fontSize = 13.sp)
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
