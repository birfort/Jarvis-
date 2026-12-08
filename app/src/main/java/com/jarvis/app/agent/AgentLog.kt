package com.jarvis.app.agent

import android.content.Context
import org.json.JSONArray
import java.io.File

object AgentLog {
    private const val MAX = 200

    fun add(context: Context, line: String) {
        val file = File(context.filesDir, "agent_log.json")
        val arr = readArr(file)
        arr.put("${System.currentTimeMillis()} ${line.take(240)}")
        while (arr.length() > MAX) arr.remove(0)
        file.writeText(arr.toString())
    }

    fun read(context: Context): List<String> {
        val arr = readArr(File(context.filesDir, "agent_log.json"))
        return buildList {
            for (i in 0 until arr.length()) add(arr.optString(i))
        }
    }

    fun clear(context: Context) {
        File(context.filesDir, "agent_log.json").delete()
    }

    private fun readArr(file: File): JSONArray {
        if (!file.exists()) return JSONArray()
        return try {
            JSONArray(file.readText())
        } catch (_: Exception) {
            JSONArray()
        }
    }
}
