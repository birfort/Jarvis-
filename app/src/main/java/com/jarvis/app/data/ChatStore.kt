package com.jarvis.app.data

import kotlin.concurrent.thread
import java.util.concurrent.Executors
import android.content.Context
import com.jarvis.app.model.ChatMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** История чата только на устройстве, не больше 500 сообщений. */
class ChatStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "chat.json")
    private val images = File(context.applicationContext.filesDir, "images")
    private val flow = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val io = Executors.newSingleThreadExecutor()
    // история читается в фоне; все изменения сначала дожидаются загрузки, иначе затрут файл
    private val loader = thread(name = "chat-load") { flow.value = load() }
    val messages: StateFlow<List<ChatMessage>> = flow

    @Synchronized
    fun add(role: String, text: String, imagePath: String = "", mediaPath: String = "", mediaKind: String = ""): ChatMessage {
        loader.join()
        val item = ChatMessage(
            id = (flow.value.maxOfOrNull { it.id } ?: 0L) + 1,
            role = role,
            text = text,
            imagePath = imagePath,
            time = System.currentTimeMillis(),
            mediaPath = mediaPath,
            mediaKind = mediaKind
        )
        val next = (flow.value + item).takeLast(MAX)
        flow.value = next
        persist(next)
        return item
    }

    @Synchronized
    fun dropAfterLastUser() {
        loader.join()
        val list = flow.value.toMutableList()
        val idx = list.indexOfLast { it.role == "user" }
        if (idx < 0 || idx == list.lastIndex) return
        val removed = list.subList(idx + 1, list.size).toList()
        list.subList(idx + 1, list.size).clear()
        removed.forEach { deleteImage(it.imagePath) }
        flow.value = list
        persist(list)
    }

    @Synchronized
    fun clear() {
        loader.join()
        flow.value.forEach { deleteImage(it.imagePath) }
        flow.value = emptyList()
        persist(emptyList())
    }

    @Synchronized
    fun clearImages() {
        loader.join()
        if (images.exists()) images.listFiles()?.forEach { it.delete() }
        val next = flow.value.map { if (it.imagePath.isBlank()) it else it.copy(imagePath = "") }
        flow.value = next
        persist(next)
    }

    fun recent(limit: Int): List<ChatMessage> {
        loader.join()
        return flow.value.takeLast(limit)
    }

    private fun deleteImage(path: String) {
        if (path.isBlank()) return
        val f = File(path)
        if (f.exists() && images.absolutePath.let { f.absolutePath.startsWith(it) }) f.delete()
    }

    private fun load(): List<ChatMessage> {
        if (!file.exists()) return emptyList()
        return try {
            val root = JSONObject(file.readText())
            val arr = root.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val text = o.optString("text")
                    if (text.isBlank() && o.optString("image").isBlank() && o.optString("media").isBlank()) continue
                    add(
                        ChatMessage(
                            id = o.optLong("id", i.toLong() + 1),
                            role = o.optString("role", "assistant"),
                            text = text,
                            imagePath = o.optString("image"),
                            time = o.optLong("time"),
                            mediaPath = o.optString("media"),
                            mediaKind = o.optString("mediaKind")
                        )
                    )
                }
            }.takeLast(MAX)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persist(items: List<ChatMessage>) {
        io.execute { write(items) }
    }

    private fun write(items: List<ChatMessage>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("role", it.role)
                    .put("text", it.text)
                    .put("image", it.imagePath)
                    .put("media", it.mediaPath)
                    .put("mediaKind", it.mediaKind)
                    .put("time", it.time)
            )
        }
        try {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(JSONObject().put("items", arr).toString())
            if (!tmp.renameTo(file)) file.writeText(tmp.readText())
        } catch (_: Exception) {
        }
    }

    companion object {
        const val MAX = 500
    }
}
