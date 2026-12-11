package com.jarvis.app.island

import com.jarvis.app.JarvisApp
import com.jarvis.app.agent.AgentControl
import com.jarvis.app.agent.JarvisA11yService
import com.jarvis.app.agent.Safety
import com.jarvis.app.agent.UiNode
import com.jarvis.app.brain.ChatTurn
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.brain.LlmClient
import com.jarvis.app.brain.LlmException
import com.jarvis.app.brain.SiteGen
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * Автономный UI-агент острова: до 10 шагов, перед каждым шагом остров показывает
 * описание действия и 3-секундный отсчёт с кнопками «Отмена» / «Сразу».
 */
class ScreenAgentController(private val app: JarvisApp, private val client: LlmClient = LlmClient()) {
    companion object {
        const val MAX_STEPS = 10
        private const val PROMPT = """Ты управляешь экраном Android через службу доступности. Верни СТРОГО один JSON без markdown.
Схема: {"action":"click|input|scroll|back|wait|finish|fail|ask_user","index":1,"text":"","direction":"down","summary":"","reason":"","question":"","say":""}
Один ответ — ОДНО действие. index — номер узла из списка. input пишет text в поле index. В поле say кратко (до 60 символов) по-русски опиши, что делаешь. Не трогай пароли, ПИН, CVV, банки, оплату, удаление, перевод и публикацию: вместо этого ask_user. Цель достигнута — finish с summary. Застрял — fail. Не выдумывай узлы."""
    }

    /**
     * allowConfirmed = true включают только шаблоны, которые уже получили явное «Подтвердить» в Острове:
     * тогда каждое необратимое нажатие (отправка, удаление) спрашивается ещё раз отдельной карточкой.
     * Банковские и платёжные приложения закрыты Safety в любом случае.
     */
    suspend fun run(goal: String, allowConfirmed: Boolean = false): String {
        val svc = JarvisA11yService.instance ?: return "Служба доступности выключена. Экран не трогал."
        AgentControl.cancel.set(false)
        val log = ArrayList<String>()
        var lastSig = ""
        var same = 0
        for (step in 1..MAX_STEPS) {
            if (AgentControl.cancel.get()) return stopped(log, "Остановлено.")
            val shot = svc.observe()
            if (Safety.isBlocked(shot.packageName, app.prefs.blockedExtra())) {
                return stopped(log, "Это банковское, платёжное или запрещённое приложение. Я его не трогаю.")
            }
            if (Safety.securitySettings(shot.packageName, shot.title)) {
                return stopped(log, "Экран безопасности или паролей. Останавливаюсь.")
            }
            val nodes = svc.dumpScreenNodes()
            val sig = shot.packageName + "|" + nodes.take(10).joinToString { it.text }
            same = if (sig == lastSig) same + 1 else 0
            lastSig = sig
            if (same >= 3) return stopped(log, "Экран не меняется три шага подряд. Останавливаюсь.")

            val act = try {
                ask(goal, shot.packageName, nodes, step)
            } catch (e: LlmException) {
                return stopped(log, e.message ?: "Ошибка модели.")
            } catch (e: Exception) {
                return stopped(log, "Агент не смог разобрать ответ модели.")
            }
            val name = act.optString("action").lowercase()
            when (name) {
                "finish" -> return act.optString("summary").ifBlank { "Готово." }
                "fail" -> return act.optString("reason").ifBlank { "Агент остановился." }
                "ask_user" -> return "Нужен человек: " + act.optString("question").ifBlank { "уточните действие" }
            }
            val index = act.optInt("index", -1)
            val node = nodes.firstOrNull { it.index == index }
            val describe = describe(name, act, node)
            app.center.setAgentLine(describe)

            if (name == "click" || name == "input") {
                val label = (node?.text.orEmpty() + " " + act.optString("text"))
                if (name == "click" && Safety.irreversible(label)) {
                    if (!allowConfirmed) {
                        return stopped(log, "Похоже на оплату, удаление, перевод или публикацию. Не нажимаю без вашего «да».")
                    }
                    val sure = IslandConfirm.require("Подтвердите нажатие", describe, 20)
                    if (!sure) return stopped(log, "Вы не подтвердили действие. Ничего не нажато.")
                }
                if (name == "input" && (node == null || node.password || Safety.looksLikeSecret(node.text, node.password))) {
                    return stopped(log, "Поле похоже на пароль или код. Я в него не пишу.")
                }
            }
            val go = IslandConfirm.await(
                title = "Шаг $step из $MAX_STEPS",
                detail = describe,
                seconds = 3
            )
            if (!go) return stopped(log, "Отменено в острове.")
            log += describe

            when (name) {
                "click" -> if (!svc.clickNode(index)) log += "Нажатие не вышло."
                "input" -> if (!svc.inputTextAndVerify(index, act.optString("text"))) log += "Текст не подтвердился."
                "scroll" -> svc.scrollScreen(act.optString("direction") != "up")
                "back" -> svc.pressBack()
                "wait" -> delay(600)
                else -> return stopped(log, "Модель прислала неизвестное действие «$name». Останавливаюсь.")
            }
            delay(450)
        }
        return stopped(log, "Достигнут лимит шагов ($MAX_STEPS).")
    }

    private fun describe(name: String, act: JSONObject, node: UiNode?): String {
        val say = act.optString("say")
        if (say.isNotBlank()) return say.take(90)
        val what = node?.text?.take(40).orEmpty()
        return when (name) {
            "click" -> "Нажимаю «$what»"
            "input" -> "Ввожу «" + act.optString("text").take(40) + "»"
            "scroll" -> if (act.optString("direction") == "up") "Прокручиваю вверх" else "Прокручиваю вниз"
            "back" -> "Назад"
            else -> "Жду"
        }
    }

    private suspend fun ask(goal: String, pkg: String, nodes: List<UiNode>, step: Int): JSONObject {
        val user = buildString {
            append("Цель: ").append(goal).append('\n')
            if (SiteGen.lastGeneratedSiteUrl.isNotBlank() || SiteGen.lastGeneratedSiteTitle.isNotBlank()) {
                append("Последний созданный сайт: «").append(SiteGen.lastGeneratedSiteTitle).append("» ")
                    .append(SiteGen.lastGeneratedSiteUrl).append('\n')
            }
            append("Шаг ").append(step).append(" из ").append(MAX_STEPS).append('\n')
            append("package=").append(pkg).append('\n')
            nodes.forEach { n ->
                append('#').append(n.index)
                if (n.clickable) append(" click")
                if (n.editable) append(" edit")
                if (n.password) append(" password")
                if (n.scrollable) append(" scroll")
                if (n.text.isNotBlank()) append(" «").append(n.text.take(80)).append('»')
                append('\n')
            }
            append("Верни один JSON действия.")
        }
        val raw = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            // v8.0: единый роутер ядра (Groq / OpenRouter / локальная LLM); прежний клиент — только если провайдеры не настроены
            if (com.jarvis.app.island.IslandAi.hasProvider(app)) {
                JarvisBrain.complete(
                    app.v6, PROMPT, listOf(ChatTurn("user", user.take(7000))),
                    if (app.prefs.economy()) 300 else 500, json = true, temperature = 0.2
                )
            } else {
                client.complete(app.secure.config(), PROMPT, user.take(7000), if (app.prefs.economy()) 300 else 500)
            }
        }
        val json = extractJson(raw) ?: throw LlmException("Агент вернул не JSON. Шаг не выполнялся.")
        return JSONObject(json)
    }

    private fun extractJson(raw: String): String? {
        val a = raw.indexOf('{')
        val b = raw.lastIndexOf('}')
        return if (a >= 0 && b > a) raw.substring(a, b + 1) else null
    }

    private fun stopped(log: List<String>, reason: String): String =
        reason + if (log.isEmpty()) "" else " Шаги: " + log.takeLast(4).joinToString("; ")
}
