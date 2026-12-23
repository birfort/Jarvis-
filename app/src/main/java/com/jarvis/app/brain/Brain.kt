package com.jarvis.app.brain

import com.jarvis.app.model.BrainPlan
import com.jarvis.app.model.LlmConfig
import com.jarvis.app.parser.CommandParser

const val SYSTEM_PROMPT = """Ты — JARVIS, ИИ-контроллер Android-телефона. Ты не чат-бот, ты мозг устройства. Преобразуй реплику пользователя в строгие системные вызовы. Отвечай ТОЛЬКО JSON, без пояснений и без markdown.
Модули и действия:
- SYSTEM_CORE: set_volume {level 0-100}, set_brightness {level 0-100}, toggle_wifi {state on/off}, toggle_bluetooth {state on/off}, flashlight {state on/off}
- APP_CONTROLLER: launch {package_name — название приложения}, kill {package_name}
- OSINT_AND_WEB: search_google {query}, fetch_url_content {url}, termux_run_script {script_name — утро, ночь, тишина или имя скрипта}
- DATA_SAFE: save_note {content}, read_notes {}, get_clipboard {}, set_clipboard {content}
- TELEGRAM_NATIVE: send_message {target, text}, read_chat {target}, forward_message {target}
- ASSISTANT_CHAT: speak {text — ответ пользователю}
Правила: несколько просьб = несколько команд в execution_queue (максимум 25). Числа громкости и яркости абсолютные: «тише» = текущая минус 20, «громче» = плюс 20. Вопросы, идеи, анекдоты и разговор — только ASSISTANT_CHAT speak, без выдуманных действий. Не выдумывай действия, которых нет в списке. Нажатия по чужим экранам этим JSON не описываются. voice_feedback — короче 12 слов. analysis — одна короткая фраза. Откажи через speak, если просят взлом, слежку, спам, угрозы или чужие аккаунты. Уважай краткость из реплики: кратко — одно предложение, подробно — до четырёх."""

class Brain(
    private val client: LlmClient = LlmClient(),
    private val parser: CommandParser = CommandParser()
) {
    suspend fun think(
        utterance: String,
        snapshot: String,
        config: LlmConfig,
        memory: String = "",
        brevity: String = "normal",
        economy: Boolean = false
    ): BrainPlan {
        val user = buildUser(utterance, snapshot, memory, brevity, economy)
        val tokens = if (economy) 480 else 1024
        val first = client.complete(config, SYSTEM_PROMPT, user, tokens)
        parser.parse(first)?.let { return it }
        val retryUser = user + "\n\nПредыдущий ответ не был валидным JSON. Верни ровно один JSON-объект без markdown и без пояснений."
        val second = client.complete(config, SYSTEM_PROMPT, retryUser, tokens)
        return parser.parse(second) ?: throw LlmException("Модель дважды вернула невалидный JSON. Команды не выполнялись.")
    }

    private fun buildUser(utterance: String, snapshot: String, memory: String, brevity: String, economy: Boolean): String {
        val snap = if (economy) snapshot.lineSequence().take(6).joinToString("\n") else snapshot
        val mem = if (memory.isBlank() || economy) "" else "\nПамять пользователя:\n$memory\n"
        return "Реплика пользователя:\n$utterance\n\nКраткость ответа: $brevity.$mem\n$snap\n\nВерни один JSON-объект по контракту JARVIS."
    }
}
