package com.jarvis.app.data

import android.content.Context
import com.jarvis.app.model.Note
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class NotesStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "notes.json")
    private val lock = Any()

    fun all(): List<Note> = synchronized(lock) { read() }

    fun add(text: String): Note = synchronized(lock) {
        val notes = read().toMutableList()
        val note = Note(
            id = System.currentTimeMillis(),
            text = text.trim().take(4000),
            createdAt = System.currentTimeMillis()
        )
        notes.add(0, note)
        write(notes)
        note
    }

    fun delete(id: Long) = synchronized(lock) {
        write(read().filter { it.id != id })
    }

    private fun read(): List<Note> {
        if (!file.exists()) return emptyList()
        return try {
            val array = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val text = obj.optString("text")
                    if (text.isBlank()) continue
                    add(
                        Note(
                            id = obj.optLong("id"),
                            text = text,
                            createdAt = obj.optLong("createdAt")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun write(notes: List<Note>) {
        val array = JSONArray()
        notes.forEach { note ->
            array.put(
                JSONObject()
                    .put("id", note.id)
                    .put("text", note.text)
                    .put("createdAt", note.createdAt)
            )
        }
        file.writeText(array.toString(), Charsets.UTF_8)
    }
}
