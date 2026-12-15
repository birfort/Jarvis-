package com.jarvis.app.ui

import android.content.ContentValues
import android.content.Context
import android.media.MediaPlayer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.LlmException
import com.jarvis.app.brain.MusicGen
import com.jarvis.app.model.LlmProvider
import com.jarvis.app.ui.theme.J
import java.io.File

class Track(val file: File, val title: String, val lyrics: String, val time: Long)

object MusicHub {
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var playing by mutableStateOf("")
    var version by mutableStateOf(0)
    private var player: MediaPlayer? = null

    fun list(ctx: Context): List<Track> {
        val dir = File(ctx.filesDir, "music")
        val files = dir.listFiles { f -> f.name.endsWith(".mp3") || f.name.endsWith(".wav") } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.map { f ->
            val meta = File(dir, f.nameWithoutExtension + ".meta.txt")
            var title = "Трек"
            var lyrics = ""
            try {
                if (meta.exists()) {
                    val lines = meta.readText().split("\n")
                    title = lines.firstOrNull().orEmpty().ifBlank { "Трек" }
                    lyrics = lines.drop(1).joinToString("\n").trim()
                }
            } catch (_: Exception) {
            }
            Track(f, title, lyrics, f.lastModified())
        }
    }

    private fun geminiKey(app: JarvisApp): String = try {
        if (app.secure.provider() == LlmProvider.GEMINI) {
            app.secure.apiKey()
        } else if (app.prefs.imageProvider() == "gemini") {
            app.secure.imageKey()
        } else {
            ""
        }
    } catch (_: Exception) {
        ""
    }

    fun generate(app: JarvisApp, prompt: String, title: String, model: String) {
        if (busy) return
        busy = true
        error = ""
        Thread {
            try {
                val key = geminiKey(app)
                if (key.isBlank()) throw LlmException("Нужен ключ Gemini (тот же, что для чата).")
                val r = MusicGen.generate(key, model, prompt)
                val dir = File(app.filesDir, "music").apply { mkdirs() }
                val id = System.currentTimeMillis().toString()
                val ext = if (r.mime.contains("wav")) "wav" else "mp3"
                File(dir, id + "." + ext).writeBytes(r.audio)
                File(dir, id + ".meta.txt").writeText(title + "\n" + r.lyrics)
                version += 1
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            busy = false
        }.start()
    }

    fun toggle(file: File) {
        if (playing == file.name) {
            stop()
            return
        }
        stop()
        try {
            val p = MediaPlayer()
            p.setDataSource(file.absolutePath)
            p.setOnCompletionListener { stop() }
            p.prepare()
            p.start()
            player = p
            playing = file.name
        } catch (e: Exception) {
            error = "Не удалось воспроизвести: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    fun stop() {
        val p = player
        player = null
        playing = ""
        if (p != null) {
            try {
                p.stop()
            } catch (_: Exception) {
            }
            try {
                p.release()
            } catch (_: Exception) {
            }
        }
    }

    fun delete(t: Track) {
        stop()
        try {
            t.file.delete()
            File(t.file.parentFile, t.file.nameWithoutExtension + ".meta.txt").delete()
        } catch (_: Exception) {
        }
        version += 1
    }

    fun saveToDownloads(ctx: Context, file: File): String {
        val mime = if (file.name.endsWith(".wav")) "audio/wav" else "audio/mpeg"
        val name = "birfort_" + file.name
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues()
                v.put(MediaStore.Downloads.DISPLAY_NAME, name)
                v.put(MediaStore.Downloads.MIME_TYPE, mime)
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                    ?: return "Не удалось создать файл в «Загрузках»."
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(file.readBytes()) }
                "Сохранено в «Загрузки»: " + name
            } else {
                val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: ctx.filesDir
                dir.mkdirs()
                File(dir, name).writeBytes(file.readBytes())
                "Сохранено: " + File(dir, name).absolutePath
            }
        } catch (e: Exception) {
            "Не удалось сохранить: " + (e.message ?: e.javaClass.simpleName)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(modifier: Modifier) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as JarvisApp
    val j = J()
    var desc by remember { mutableStateOf("") }
    var lyrics by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf(app.prefs.musicMinutes()) }
    var vocal by remember { mutableStateOf(app.prefs.musicVocal()) }
    var model by remember { mutableStateOf(app.prefs.musicModel()) }
    var note by remember { mutableStateOf("") }
    val tracks = remember(MusicHub.version) { MusicHub.list(ctx) }
    DisposableEffect(Unit) { onDispose { MusicHub.stop() } }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Генерация музыки", color = j.accent, fontSize = 20.sp)
        Text("Музыку делает Lyria 3 от Google через ваш ключ Gemini. Полная песня на пару минут, длительность задаётся просьбой и может немного отличаться. Модель в предпросмотре: на бесплатном ключе она может быть недоступна, тогда приложение покажет причину.", color = j.muted, fontSize = 12.sp)
        OutlinedTextField(
            value = desc,
            onValueChange = { desc = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Например: мрачный русский рэп на минорном бите, тема про одиночество") },
            colors = fieldColors(),
            minLines = 2,
            maxLines = 6
        )
        OutlinedTextField(
            value = lyrics,
            onValueChange = { lyrics = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Свой текст (по желанию)") },
            colors = fieldColors(),
            minLines = 2,
            maxLines = 8
        )
        Text("Длительность", color = j.text)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1, 2, 3).forEach { m ->
                FilterChip(selected = minutes == m, onClick = { minutes = m; app.prefs.setMusicMinutes(m) }, label = { Text(m.toString() + " мин") })
            }
        }
        Text("Вокал", color = j.text)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ru" to "Русский", "any" to "Как подойдёт", "none" to "Без вокала").forEach { (id, label) ->
                FilterChip(selected = vocal == id, onClick = { vocal = id; app.prefs.setMusicVocal(id) }, label = { Text(label) })
            }
        }
        Text("Модель", color = j.text)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("lyria-3-pro-preview" to "Полная песня", "lyria-3-clip-preview" to "Клип 30 с").forEach { (id, label) ->
                FilterChip(selected = model == id, onClick = { model = id; app.prefs.setMusicModel(id) }, label = { Text(label) })
            }
        }
        JButton(onClick = {
            if (desc.isNotBlank() && !MusicHub.busy) {
                val sb = StringBuilder()
                if (model.contains("clip")) {
                    sb.append("Создай музыкальный клип. ")
                } else {
                    sb.append("Создай полную песню длительностью около ").append(minutes).append(if (minutes == 1) " минуты. " else " минут. ")
                }
                sb.append(desc.trim())
                if (vocal == "ru") sb.append(" Вокал на русском языке.")
                if (vocal == "none") sb.append(" Только инструментал, без вокала.")
                if (lyrics.isNotBlank()) sb.append("\n\nИспользуй этот текст песни:\n").append(lyrics.trim())
                MusicHub.generate(app, sb.toString(), desc.trim().take(40), model)
            }
        }) { Text(if (MusicHub.busy) "Создаю… это может занять несколько минут" else "Создать музыку") }
        if (MusicHub.error.isNotBlank()) Text(MusicHub.error, color = j.bad, fontSize = 12.sp)
        if (MusicHub.error.contains("429") || MusicHub.error.contains("квот")) {
            Text("Что делать: Lyria в предпросмотре и доступна только на платном тарифе Gemini API. Откройте Google AI Studio → Billing, включите платный тариф (Tier 1), после этого кнопка заработает. Без оплаты музыку из приложения сделать нельзя.", color = j.muted, fontSize = 12.sp)
            JOutlinedButton(onClick = {
                val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://aistudio.google.com/"))
                i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
            }) { Text("Открыть AI Studio") }
        }
        if (note.isNotBlank()) Text(note, color = j.ok, fontSize = 12.sp)
        Text("Мои треки", color = j.text)
        if (tracks.isEmpty()) Text("Пока нет треков.", color = j.muted, fontSize = 12.sp)
        tracks.forEach { t ->
            SectionCard {
                var open by remember(t.file) { mutableStateOf(false) }
                Text(t.title, color = j.text)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JButton(onClick = { MusicHub.toggle(t.file) }) { Text(if (MusicHub.playing == t.file.name) "■ Стоп" else "▶ Слушать") }
                    JOutlinedButton(onClick = { note = MusicHub.saveToDownloads(ctx, t.file) }) { Text("В Загрузки") }
                    if (t.lyrics.isNotBlank()) JOutlinedButton(onClick = { open = !open }) { Text("Текст") }
                    JOutlinedButton(onClick = { MusicHub.delete(t) }) { Text("Удалить") }
                }
                if (open) Text(t.lyrics, color = j.muted, fontSize = 12.sp)
            }
        }
    }
}
