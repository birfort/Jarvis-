package com.jarvis.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.jarvis.app.vm.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrbStylePicker(state: UiState, vm: JarvisViewModel) {
    val j = J()
    val app = LocalContext.current.applicationContext as JarvisApp
    val prefs = app.prefs
    var amb by remember { mutableStateOf(Fx.ambient) }
    var fps by remember { mutableStateOf(Fx.fps) }
    var hap by remember { mutableStateOf(Fx.haptics) }
    Text("Профиль производительности", color = j.text)
    Text("Один выбор настраивает плавность, фон и размер сот. Для слабого телефона берите «Эко».", color = j.muted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("eco" to "Эко", "balance" to "Баланс", "max" to "Макс").forEach { (id, label) ->
            FilterChip(selected = false, onClick = {
                val f = when (id) { "eco" -> 30; "max" -> 60; else -> 45 }
                val a = when (id) { "eco" -> "still"; else -> "live" }
                fps = f
                amb = a
                Fx.fps = f
                Fx.ambient = a
                prefs.setFps(f)
                prefs.setAmbient(a)
                vm.setAnim(if (id == "eco") "save" else "full")
                vm.setOrbPixel(when (id) { "eco" -> "big"; "max" -> "fine"; else -> "normal" })
            }, label = { Text(label) })
        }
    }
    JButton(onClick = {
        vm.setSurface("glass")
        vm.setOrbStyle("hex")
        vm.setAnim("full")
        vm.setOrbPixel("normal")
        fps = 45
        amb = "live"
        Fx.fps = 45
        Fx.ambient = "live"
        prefs.setFps(45)
        prefs.setAmbient("live")
    }) { Text("Вернуть стекло и соты") }
    Text("Орб", color = j.text)
    Text("Меняется сразу. Анимация одна на весь холст и останавливается, когда экран не виден.", color = j.muted, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            "hex" to "Соты",
            "dots" to "Точки",
            "wave" to "Волна",
            "pixel" to "Пиксели",
            "sphere" to "Сетка",
            "reactor" to "Реактор",
            "live_ring" to "Кольцо"
        ).forEach { (id, label) ->
            FilterChip(selected = state.orbStyle == id, onClick = { vm.setOrbStyle(id) }, label = { Text(label) })
        }
    }
    if (state.orbStyle == "hex" || state.orbStyle == "dots" || state.orbStyle == "pixel") {
        Text("Размер сот, точек и пикселей", color = j.text)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("fine" to "Мелкие", "normal" to "Средние", "big" to "Крупные").forEach { (id, label) ->
                FilterChip(selected = state.orbPixel == id, onClick = { vm.setOrbPixel(id) }, label = { Text(label) })
            }
        }
    }
    Text("Цвет орба", color = j.text)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("accent" to "Стиль", "gradient" to "Градиент", "rainbow" to "Радуга", "load" to "По задаче").forEach { (id, label) ->
            FilterChip(selected = state.colorFlow == id, onClick = { vm.setColorFlow(id) }, label = { Text(label) })
        }
    }
    Text("«По задаче»: цвет меняется, когда слушаю, думаю или выполняю.", color = j.muted, fontSize = 12.sp)
    Text("Поверхности", color = j.text)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("glass" to "Стекло", "neon" to "Неон", "solid" to "Плотные").forEach { (id, label) ->
            FilterChip(selected = state.surface == id, onClick = { vm.setSurface(id) }, label = { Text(label) })
        }
    }
    Text("Фон приложения", color = j.text)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("live" to "Живой", "still" to "Статичный", "off" to "Однотонный").forEach { (id, label) ->
            FilterChip(selected = amb == id, onClick = { amb = id; Fx.ambient = id; prefs.setAmbient(id) }, label = { Text(label) })
        }
    }
    Text("Плавность анимаций (кадров/с)", color = j.text)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(30, 45, 60).forEach { n ->
            FilterChip(selected = fps == n, onClick = { fps = n; Fx.fps = n; prefs.setFps(n) }, label = { Text(n.toString()) })
        }
    }
    Text("На слабом телефоне выбери 30: батарея и плавность лучше.", color = j.muted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = hap, onClick = { hap = !hap; Fx.haptics = hap; prefs.setHaptics(hap) }, label = { Text("Вибро-отклик на нажатия") })
    }
}
