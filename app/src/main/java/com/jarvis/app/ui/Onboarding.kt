package com.jarvis.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.R
import com.jarvis.app.diag.Diagnostics
import com.jarvis.app.exec.SystemCore
import com.jarvis.app.model.LlmProvider
import com.jarvis.app.ui.theme.J
import com.jarvis.app.vm.JarvisViewModel
import com.jarvis.app.vm.UiState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton

@Composable
fun Onboarding(state: UiState, vm: JarvisViewModel) {
    androidx.activity.compose.BackHandler(enabled = state.onboardStep > 0) { vm.setOnboardStep(state.onboardStep - 1) }
    val j = J()
    val ctx = LocalContext.current
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val titles = listOf(
        "Ключ ИИ",
        "Микрофон",
        "Уведомления",
        "Системные настройки",
        "Поверх окон",
        "Служба доступности",
        "Батарея",
        "Модель «Джарвис»",
        "Стиль и голос"
    )
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("BIRFORT", color = j.accent, fontSize = 28.sp)
        Text("Шаг ${state.onboardStep + 1} из ${titles.size}. Можно пропускать. Приложение работает с тем, что вы разрешили.", color = j.muted)
        Text(titles.getOrElse(state.onboardStep) { "" }, color = j.text, fontSize = 20.sp)
        when (state.onboardStep) {
            0 -> {
                Text("Текст команд уходит в облако выбранного ИИ. Нужен интернет. Ключ хранится в зашифрованном виде и в журнал не пишется.", color = j.text, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LlmProvider.entries.forEach { p ->
                        JOutlinedButton(onClick = { vm.setProvider(p) }) { Text(if (state.provider == p) "● ${p.title}" else p.title) }
                    }
                }
                OutlinedTextField(
                    value = state.keyDraft,
                    onValueChange = vm::setKeyDraft,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API-ключ") },
                    visualTransformation = PasswordVisualTransformation(),
                    colors = fieldColors()
                )
                JButton(onClick = { vm.saveKey() }, colors = neonButton()) { Text("Сохранить ключ") }
                if (state.hasKey) Text("Ключ уже есть.", color = j.ok)
            }
            1 -> {
                Text("Микрофон нужен, чтобы слышать команды. Запись не сохраняется и в облако не уходит.", color = j.text)
                JButton(onClick = { mic.launch(Manifest.permission.RECORD_AUDIO) }, colors = neonButton()) { Text("Разрешить микрофон") }
            }
            2 -> {
                Text("Уведомление показывает, что фоновый микрофон включён, и даёт кнопку «Стоп».", color = j.text)
                JButton(onClick = { notif.launch(Manifest.permission.POST_NOTIFICATIONS) }, colors = neonButton()) { Text("Разрешить уведомления") }
            }
            3 -> {
                Text("Без этого яркость не запишется. Громкость и фонарик этого разрешения не требуют.", color = j.text)
                JButton(onClick = { ctx.startActivity(SystemCore.writeSettingsIntent(ctx)) }, colors = neonButton()) { Text("Открыть разрешение") }
            }
            4 -> {
                Text("Маленький орб поверх других окон, пока агент нажимает экран. Без него останется кнопка «Стоп» в уведомлении.", color = j.text)
                JButton(onClick = { ctx.startActivity(Diagnostics.overlayIntent(ctx)) }, colors = neonButton()) { Text("Разрешить оверлей") }
            }
            5 -> {
                Text(ctx.getString(R.string.a11y_desc), color = j.text, fontSize = 14.sp)
                Text(ctx.getString(R.string.a11y_restricted), color = j.warn, fontSize = 13.sp)
                JButton(onClick = { ctx.startActivity(Diagnostics.accessibilityIntent()) }, colors = neonButton()) { Text("К службам доступности") }
                TextButton(onClick = { ctx.startActivity(Diagnostics.appDetails(ctx)) }) { Text("Карточка приложения") }
            }
            6 -> {
                Text("Это просьба не ограничивать фон. Защиту телефона Jarvis не обходит. На Xiaomi, Samsung, Huawei и Oppo ещё закрепите приложение в недавних и разрешите автозапуск в их настройках.", color = j.text, fontSize = 14.sp)
                JButton(onClick = {
                    try {
                        ctx.startActivity(Diagnostics.batteryIntent(ctx))
                    } catch (_: Exception) {
                        ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }, colors = neonButton()) { Text("Исключение из оптимизации") }
            }
            7 -> {
                Text("Офлайн-модель слова «Джарвис» качается с alphacephei.com в память приложения. В установочный файл она не вшита. Если загрузка не выйдет, фон перейдёт на системный распознаватель: он менее надёжен и ест больше батареи.", color = j.text, fontSize = 14.sp)
                Text(state.modelNote, color = j.muted, fontSize = 13.sp)
                if (state.download in 0f..0.99f) LinearProgressIndicator(progress = { state.download }, modifier = Modifier.fillMaxWidth(), color = j.accent)
                JButton(onClick = vm::downloadModel, colors = neonButton()) { Text(if (state.modelReady) "Модель уже на месте" else "Скачать модель") }
            }
            else -> {
                Text("Выбери вид орба, стекло и голос. Всё можно поменять позже: Настройки → Внешний вид и Голос.", color = j.text, fontSize = 14.sp)
                OrbStylePicker(state, vm)
                VoiceCloudPicker(vm)
            }
        }
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = {
                if (state.onboardStep == 0) vm.finishOnboarding() else vm.setOnboardStep(state.onboardStep - 1)
            }) { Text(if (state.onboardStep == 0) "Пропустить всё" else "Назад") }
            JButton(onClick = {
                if (state.onboardStep >= 8) vm.finishOnboarding() else vm.setOnboardStep(state.onboardStep + 1)
            }, colors = neonButton()) { Text(if (state.onboardStep >= 8) "Готово" else "Дальше") }
        }
        TextButton(onClick = vm::finishOnboarding) { Text("Пропустить этот шаг и выйти") }
    }
}
