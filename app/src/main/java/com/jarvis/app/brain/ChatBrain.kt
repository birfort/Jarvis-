package com.jarvis.app.brain

import com.jarvis.app.data.UserPrefs
import com.jarvis.app.model.BrainPlan
import com.jarvis.app.model.ChatMessage
import com.jarvis.app.model.LlmConfig
import com.jarvis.app.parser.CommandParser
import org.json.JSONObject

sealed class RouteResult {
    data class Say(val text: String) : RouteResult()
    data class Do(val plan: BrainPlan) : RouteResult()
}

object ImagePrompts {
    private val minorWords = listOf("ребён", "ребен", "малолет", "школьниц", "школьник", "подрост", "лоли", "несовершеннолет", "детск")
    private val sexualWords = listOf("порно", "секс", "эрот", "голая", "голый", "голые", "обнаж", "интим", "nsfw", "18+")

    fun isForbidden(text: String): Boolean {
        val t = text.lowercase()
        return minorWords.any { t.contains(it) } && sexualWords.any { t.contains(it) }
    }

    private val start = Regex(
        "^(джарвис[, ]+)?(нарисуй мне|нарисуй|нарисовать|(?:сгенерируй|сгенерировать|создай|создать|сделай)(?:\\s+мне)?\\s+(?:картинк|изображен|фото|рисунок|арт)\\p{L}*)\\s+",
        RegexOption.IGNORE_CASE
    )

    fun isDraw(text: String): Boolean = start.containsMatchIn(text.trim())

    fun strip(text: String): String = text.trim().replace(start, "").trim().ifBlank { text.trim() }
}

object ChatBrain {
    private val client = LlmClient()
    private val parser = CommandParser()

    fun persona(prefs: UserPrefs): String {
        val custom = prefs.persona().trim()
        val address = when (prefs.addressMode()) {
            "sir" -> "Обращайся «сэр»."
            "miss" -> "Обращайся «мисс»."
            "name" -> {
                val name = prefs.userName().trim()
                if (name.isBlank()) "Обращайся нейтрально." else "Обращайся по имени: $name."
            }
            else -> "Обращайся нейтрально, без «сэр»."
        }
        val brief = when (prefs.brevity()) {
            "short" -> "Отвечай очень коротко: одно-два предложения."
            "long" -> "Можно отвечать подробнее, до четырёх абзацев, без воды."
            else -> "Отвечай обычно: несколько предложений."
        }
        val base = if (custom.isNotBlank()) custom else
            "Ты Jarvis — спокойный ассистент на телефоне. Отвечай по-русски. Не выдумывай, что уже выполнил действие на телефоне: в этом режиме ты только разговариваешь."
        return "$base\n$address\n$brief\nНе проси ключи и не повторяй секреты. Если не знаешь — так и скажи."
    }

    fun talk(config: LlmConfig, prefs: UserPrefs, history: List<ChatMessage>, latest: String): String {
        val turns = history
            .filter { it.role == "user" || it.role == "assistant" }
            .filter { it.text.isNotBlank() }
            .takeLast(20)
            .map { it.role to it.text }
            .toMutableList()
        if (turns.lastOrNull()?.second != latest) turns += "user" to latest
        val tokens = if (prefs.economy()) 480 else 900
        return client.chat(config, persona(prefs) + com.jarvis.app.data.Memory.promptNote(prefs), turns, tokens)
    }

    fun route(config: LlmConfig, prefs: UserPrefs, history: List<ChatMessage>, utterance: String, snapshot: String): RouteResult {
        val memory = history.filter { it.role == "user" || it.role == "assistant" }.takeLast(if (prefs.economy()) 4 else 8)
            .joinToString("\n") { "${it.role}: ${it.text.take(400)}" }
        val system = """Ты JARVIS. Реши, это разговор или команда телефону. Верни ТОЛЬКО JSON без markdown.
Если вопрос, идея, шутка, объяснение или продолжение диалога — {"kind":"say","text":"ответ по-русски"}.
Если нужно действие телефона (громкость, яркость, фонарик, открыть приложение, заметка, буфер, поиск, телеграм, сценарий) — верни JSON с полями kind=do, analysis, voice_feedback и execution_queue (максимум 25). Модули:
SYSTEM_CORE set_volume/set_brightness/toggle_wifi/toggle_bluetooth/flashlight;
APP_CONTROLLER launch/kill;
OSINT_AND_WEB search_google/fetch_url_content/termux_run_script;
DATA_SAFE save_note/read_notes/get_clipboard/set_clipboard;
TELEGRAM_NATIVE send_message/read_chat/forward_message;
ASSISTANT_CHAT speak.
Не выдумывай, что действие уже сделано. Разговор не превращай в команды. Откажи через say, если просят взлом, слежку, спам или чужие аккаунты."""
        val user = "История:\n$memory\n\nСейчас:\n$utterance\n\nЭкран устройства:\n${snapshot.take(if (prefs.economy()) 400 else 1200)}"
        val raw = client.complete(config, system + com.jarvis.app.data.Memory.promptNote(prefs), user, if (prefs.economy()) 800 else 1600)
        val json = extract(raw)
        if (json != null && json.optString("kind") == "say") {
            val text = json.optString("text").trim()
            if (text.isNotBlank()) return RouteResult.Say(text)
        }
        val plan = parser.parse(raw)
        if (plan != null && (plan.commands.isNotEmpty() || plan.voiceFeedback.isNotBlank())) {
            return RouteResult.Do(plan)
        }
        if (json != null) {
            val text = json.optString("text").ifBlank { json.optString("voice_feedback") }.trim()
            if (text.isNotBlank()) return RouteResult.Say(text)
        }
        val plain = raw.trim()
        if (plain.startsWith("{")) {
            val m = Regex("\"text\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)").find(plain)
            val salvaged = m?.groupValues?.get(1)?.replace("\\n", "\n")?.replace("\\\"", "\"")?.trim().orEmpty()
            if (salvaged.length > 20) return RouteResult.Say(salvaged)
            return RouteResult.Say(talk(config, prefs, history, utterance))
        }
        return RouteResult.Say(plain.take(2000))
    }

    fun improvePrompt(config: LlmConfig, short: String): String {
        val system = "Ты помощник, который переписывает просьбу пользователя в подробный промт для генератора картинок на английском языке. Сохрани смысл и стиль, добавь детали композиции, света и качества. Верни только промт, без кавычек и без пояснений."
        val out = try {
            client.complete(config, system, short.take(800), 400).trim()
        } catch (e: Exception) {
            return short
        }
        if (out.isBlank() || out.contains("REJECT", true)) return short
        return out.removePrefix("\"").removeSuffix("\"").take(1500)
    }

    private fun extract(raw: String): JSONObject? {
        var source = raw.trim()
        val fence = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(source)
        if (fence != null) source = fence.groupValues[1].trim()
        val start = source.indexOf('{')
        val end = source.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            JSONObject(source.substring(start, end + 1))
        } catch (_: Exception) {
            null
        }
    }
}
