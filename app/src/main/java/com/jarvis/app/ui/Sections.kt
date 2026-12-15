package com.jarvis.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.jarvis.app.ui.theme.J
import com.jarvis.app.vm.JarvisViewModel
import com.jarvis.app.vm.UiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ChatNav {
    var section by mutableStateOf("chat")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(state: UiState, vm: JarvisViewModel, modifier: Modifier) {
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("chat" to "Чат", "sites" to "Сайты", "music" to "Музыка").forEach { (id, label) ->
                FilterChip(selected = ChatNav.section == id, onClick = { ChatNav.section = id }, label = { Text(label) })
            }
        }
        when (ChatNav.section) {
            "sites" -> SitesScreen(state, vm, Modifier.weight(1f))
            "music" -> MusicScreen(Modifier.weight(1f))
            else -> ChatBody(state, vm, Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SitesScreen(state: UiState, vm: JarvisViewModel, modifier: Modifier) {
    val ctx = LocalContext.current
    val j = J()
    var prompt by remember { mutableStateOf("") }
    var slugField by remember { mutableStateOf("") }
    var renameField by remember { mutableStateOf("") }
    var ver by remember { mutableStateOf(0) }
    val items = remember(state.busy, SiteHub.html, ver) { SiteStore.list(ctx) }
    val fmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }
    val presets = listOf(
        "Кофейня / Меню" to "Кав'ярня «НАЗВА», місто МІСТО. Інтерактивне меню з категоріями та фільтрами, картки позицій з кнопкою «Додати» і лічильником − 1 +, підсумок замовлення в грн. Замовлення приходить у Telegram @USERNAME. Стиль: теплий крафтовий, спешелті. Адреса: ..., графік: ...",
        "Детейлинг / Калькулятор" to "Студія детейлінгу «НАЗВА», місто МІСТО. Інтерактивний калькулятор кошторису: клас авто, послуги (полірування, кераміка, хімчистка), миттєвий підрахунок у грн, етапи робіт, гарантії. Заявка в Telegram @USERNAME. Стиль: преміальний контрастний.",
        "Мебель / Ремонт" to "Компанія «НАЗВА» (меблі на замовлення та ремонт), місто МІСТО. Калькулятор площі та матеріалів, етапи робіт, гарантії, портфоліо з місцями під фото. Заявка у Viber +380... Стиль: індустріальний преміум.",
        "Бьюти / Запись" to "Салон краси / барбершоп «НАЗВА», місто МІСТО. Інтерактивний прайс із вибором кількох послуг і зручного часу візиту, мінімалістичний editorial-стиль. Запис у Telegram @USERNAME. Адреса: ..., графік: ..."
    )
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Генерация сайтов", color = j.accent, fontSize = 20.sp)
        Text("Выберите нишу или опишите сайт как есть: название, город, контакты, цены, стиль. Замените в шаблоне НАЗВА, МІСТО, @USERNAME на свои данные. Можно прикрепить фото и файлы (скрепка).", color = j.muted, fontSize = 12.sp)
        Text("Быстрый старт", color = j.text)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { (label, tpl) ->
                androidx.compose.material3.FilterChip(selected = false, onClick = { prompt = tpl }, label = { Text(label) })
            }
        }
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Описание сайта") },
            colors = fieldColors(),
            minLines = 4,
            maxLines = 10
        )
        OutlinedTextField(
            value = slugField,
            onValueChange = { slugField = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Название папки на GitHub (slug), по желанию") },
            colors = fieldColors(),
            singleLine = true
        )
        AttachStrip()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AttachButton()
            JButton(onClick = {
                val t = prompt.trim()
                if (t.isNotEmpty() && !state.busy) {
                    SiteHub.pendingSlug = com.jarvis.app.brain.SiteSlug.clean(slugField)
                    vm.submitText("Создай сайт. " + t)
                    prompt = ""
                    slugField = ""
                }
            }) { Text(if (state.busy) "Работаю…" else "Создать сайт") }
        }
        if (state.busy) Text(state.statusLine + ". Генерация может занять несколько минут, результат откроется сам.", color = j.muted, fontSize = 12.sp)
        val cur = SiteHub.slug
        if (cur.isNotBlank()) {
            SectionCard {
                Text("Текущий проект: " + cur, color = j.text)
                val curUrl = SiteStore.url(ctx, cur)
                if (curUrl.isNotBlank()) Text(curUrl, color = j.accent, fontSize = 12.sp)
                OutlinedTextField(
                    value = renameField,
                    onValueChange = { renameField = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Новая папка (slug)") },
                    colors = fieldColors(),
                    singleLine = true
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JButton(onClick = {
                        if (SiteHub.last.isNotBlank()) SiteHub.html = SiteHub.last
                    }) { Text("Предпросмотр") }
                    JOutlinedButton(onClick = {
                        if (SiteHub.last.isNotBlank()) {
                            SiteHub.panelRequest = "photos"
                            SiteHub.html = SiteHub.last
                        }
                    }) { Text("Фото на сайт") }
                    JOutlinedButton(onClick = {
                        SiteStore.rename(ctx, cur, renameField)
                        renameField = ""
                        ver += 1
                    }) { Text("Переименовать") }
                }
            }
        }
        Text("Мои сайты", color = j.text)
        if (items.isEmpty()) Text("Пока нет сайтов.", color = j.muted, fontSize = 12.sp)
        items.forEach { s ->
            SectionCard {
                Text(s.title, color = j.text)
                Text(s.slug + " · " + fmt.format(Date(s.time)) + (if (s.photos.isEmpty()) "" else " · фото: " + s.photos.size), color = j.muted, fontSize = 12.sp)
                if (s.url.isNotBlank()) Text(s.url, color = j.accent, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JButton(onClick = { SiteStore.open(ctx, s) }) { Text("Открыть") }
                    JOutlinedButton(onClick = {
                        SiteStore.delete(ctx, s)
                        ver += 1
                    }) { Text("Удалить") }
                }
            }
        }
    }
}
