package com.jarvis.app.data

import android.content.Context
import com.jarvis.app.model.FeedItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class JournalStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "journal.json")
    private val lock = Any()

    fun load(): List<FeedItem> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        try {
            val array = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(
                        FeedItem(
                            id = obj.optLong("id"),
                            role = obj.optString("role"),
                            text = obj.optString("text"),
                            status = obj.optString("status", "none"),
                            time = obj.optLong("time")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(items: List<FeedItem>) = synchronized(lock) {
        val array = JSONArray()
        items.takeLast(300).forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("role", item.role)
                    .put("text", item.text)
                    .put("status", item.status)
                    .put("time", item.time)
            )
        }
        file.writeText(array.toString(), Charsets.UTF_8)
    }

    fun clear() = synchronized(lock) {
        if (file.exists()) file.delete()
    }
}
