package com.jarvis.app.parser

import com.jarvis.app.model.BrainPlan
import com.jarvis.app.model.Command
import org.json.JSONArray
import org.json.JSONObject

class CommandParser {
    private val allowed = mapOf(
        "SYSTEM_CORE" to setOf("set_volume", "set_brightness", "toggle_wifi", "toggle_bluetooth", "flashlight"),
        "APP_CONTROLLER" to setOf("launch", "kill"),
        "OSINT_AND_WEB" to setOf("search_google", "fetch_url_content", "termux_run_script"),
        "DATA_SAFE" to setOf("save_note", "read_notes", "get_clipboard", "set_clipboard"),
        "TELEGRAM_NATIVE" to setOf("send_message", "read_chat", "forward_message"),
        "ASSISTANT_CHAT" to setOf("speak")
    )

    fun parse(raw: String?): BrainPlan? {
        if (raw.isNullOrBlank()) return null
        val jsonText = extractJson(raw) ?: return null
        val root = try {
            JSONObject(jsonText)
        } catch (_: Exception) {
            return null
        }
        if (!root.has("execution_queue")) return null
        val queue = root.optJSONArray("execution_queue") ?: return null
        val commands = ArrayList<Command>()
        var truncated = false
        for (i in 0 until queue.length()) {
            val item = queue.optJSONObject(i) ?: continue
            val module = item.optString("module").trim()
            val action = item.optString("action").trim()
            val actions = allowed[module] ?: continue
            if (action !in actions) continue
            if (commands.size >= 25) {
                truncated = true
                break
            }
            commands.add(Command(module, action, jsonArgs(item.opt("args"))))
        }
        return BrainPlan(
            analysis = root.optString("analysis").trim(),
            commands = commands,
            voiceFeedback = root.optString("voice_feedback").trim(),
            truncated = truncated
        )
    }

    private fun jsonArgs(value: Any?): Map<String, String> {
        val obj = value as? JSONObject ?: return emptyMap()
        val map = linkedMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            map[key] = when (val v = obj.opt(key)) {
                null, JSONObject.NULL -> ""
                is String -> v
                is Boolean -> if (v) "on" else "off"
                is Number -> {
                    val d = v.toDouble()
                    if (d % 1.0 == 0.0 && d <= Long.MAX_VALUE && d >= Long.MIN_VALUE) d.toLong().toString()
                    else d.toString()
                }
                is JSONArray, is JSONObject -> v.toString()
                else -> v.toString()
            }
        }
        return map
    }

    private fun extractJson(raw: String): String? {
        var source = raw.trim()
        val fence = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
        val fenced = fence.find(source)
        if (fenced != null) source = fenced.groupValues[1].trim()
        val start = source.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until source.length) {
            val c = source[i]
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(start, i + 1)
                }
            }
        }
        return null
    }
}
