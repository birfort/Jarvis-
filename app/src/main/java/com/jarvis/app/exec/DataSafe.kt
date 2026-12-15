package com.jarvis.app.exec

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.jarvis.app.data.NotesStore
import com.jarvis.app.model.ModuleResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DataSafe {
    fun saveNote(store: NotesStore, content: String): ModuleResult {
        val text = content.trim()
        if (text.isEmpty()) return ModuleResult.fail("Пустой текст заметки.")
        val note = store.add(text)
        val preview = note.text.take(140)
        return ModuleResult.success("Заметка сохранена: $preview")
    }

    fun readNotes(store: NotesStore): ModuleResult {
        val notes = store.all()
        if (notes.isEmpty()) return ModuleResult.success("Заметок пока нет.")
        val fmt = SimpleDateFormat("dd.MM HH:mm", Locale.forLanguageTag("ru"))
        val body = notes.joinToString("\n") { n ->
            "${fmt.format(Date(n.createdAt))}: ${n.text}"
        }.take(1500)
        return ModuleResult.success("Заметок: ${notes.size}.\n$body")
    }

    fun getClipboard(context: Context, foreground: Boolean): ModuleResult {
        if (!foreground) {
            return ModuleResult.fail("Android отдаёт буфер обмена только пока Jarvis на переднем плане. Откройте приложение и повторите.")
        }
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            if (clip == null || clip.itemCount == 0) return ModuleResult.success("Буфер пуст.")
            val text = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
            if (text.isBlank()) ModuleResult.success("В буфере нет текста.")
            else ModuleResult.success("В буфере: ${text.take(1000)}")
        } catch (e: Exception) {
            ModuleResult.fail("Не удалось прочитать буфер: ${e.message ?: "ошибка"}")
        }
    }

    fun setClipboard(context: Context, content: String): ModuleResult {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("jarvis", content))
            ModuleResult.success("Текст скопирован в буфер (${content.length} симв.).")
        } catch (e: Exception) {
            ModuleResult.fail("Не удалось записать буфер: ${e.message ?: "ошибка"}")
        }
    }
}
