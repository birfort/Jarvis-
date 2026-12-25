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
import androidx.compose.ui.text.font.FontWeight
import com.jarvis.app.JarvisApp
import com.jarvis.app.ui.theme.J

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatSitesMusicSections() {
    val app = LocalContext.current.applicationContext as JarvisApp
    val prefs = app.prefs
    val j = J()
    var size by remember { mutableStateOf(prefs.chatSize()) }
    var quality by remember { mutableStateOf(prefs.siteQuality()) }
    var style by remember { mutableStateOf(prefs.siteStyle()) }
    var token by remember { mutableStateOf(app.secure.githubToken().isNotBlank()) }
    var mModel by remember { mutableStateOf(prefs.musicModel()) }
    var mMin by remember { mutableStateOf(prefs.musicMinutes()) }
    var mVocal by remember { mutableStateOf(prefs.musicVocal()) }

    SectionCard {
        Text("Чат", color = j.accent, fontWeight = FontWeight.SemiBold)
        Text("Размер текста в ответах", color = j.text)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("small" to "Мелкий", "normal" to "Обычный", "big" to "Крупный").forEach { (id, label) ->
                FilterChip(selected = size == id, onClick = { size = id; prefs.setChatSize(id); Fx.chatScale = prefs.chatScale() }, label = { Text(label) })
            }
        }
        Text("Режим «Авто / Только чат / Только команды» и характер ассистента настраиваются в разделе «ИИ-мозг». Фото, PDF и файлы прикрепляются скрепкой в чате и в разделе «Сайты».", color = j.muted, fontSize = 12.sp)
    }
    SectionCard {
        Text("Сайты", color = j.accent2, fontWeight = FontWeight.SemiBold)
        Text("Качество генерации", color = j.text)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("fast" to "Быстро", "best" to "Лучше").forEach { (id, label) ->
                FilterChip(selected = quality == id, onClick = { quality = id; prefs.setSiteQuality(id) }, label = { Text(label) })
            }
        }
        Text("«Быстро»: один запрос к ИИ. «Лучше»: сначала продуманный бриф (структура, палитра, тексты), потом сборка страницы. Дольше, но заметно аккуратнее.", color = j.muted, fontSize = 12.sp)
        Text("Стиль по умолчанию", color = j.text)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "" to "Авто",
                "тёмный и стильный" to "Тёмный",
                "светлый и воздушный" to "Светлый",
                "неоновый киберпанк" to "Неон",
                "строгий минимализм" to "Минимализм",
                "яркий креативный арт" to "Арт"
            ).forEach { (id, label) ->
                FilterChip(selected = style == id, onClick = { style = id; prefs.setSiteStyle(id) }, label = { Text(label) })
            }
        }
        Text(
            if (token) "Публикация в интернет: настроена (" + prefs.ghOwner() + "/" + prefs.ghRepo() + ")." else "Публикация в интернет: не настроена. Кнопка «В интернет» в предпросмотре сайта подскажет, как это сделать за пару минут.",
            color = j.muted,
            fontSize = 12.sp
        )
        if (token) {
            JOutlinedButton(onClick = { app.secure.setGithubToken(""); token = false }) { Text("Сбросить токен GitHub") }
        }
    }
    SectionCard {
        Text("Музыка", color = j.ok, fontWeight = FontWeight.SemiBold)
        Text("Модель по умолчанию", color = j.text)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("lyria-3-pro-preview" to "Полная песня", "lyria-3-clip-preview" to "Клип 30 с").forEach { (id, label) ->
                FilterChip(selected = mModel == id, onClick = { mModel = id; prefs.setMusicModel(id) }, label = { Text(label) })
            }
        }
        Text("Длительность по умолчанию", color = j.text)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1, 2, 3).forEach { m ->
                FilterChip(selected = mMin == m, onClick = { mMin = m; prefs.setMusicMinutes(m) }, label = { Text(m.toString() + " мин") })
            }
        }
        Text("Вокал по умолчанию", color = j.text)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ru" to "Русский", "any" to "Как подойдёт", "none" to "Без вокала").forEach { (id, label) ->
                FilterChip(selected = mVocal == id, onClick = { mVocal = id; prefs.setMusicVocal(id) }, label = { Text(label) })
            }
        }
        Text("Музыку создаёт Lyria 3 от Google через ваш ключ Gemini. Она в предпросмотре и обычно требует платного тарифа Gemini API.", color = j.muted, fontSize = 12.sp)
    }
}
