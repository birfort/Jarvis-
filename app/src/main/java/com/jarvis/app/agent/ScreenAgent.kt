package com.jarvis.app.agent

import android.util.Base64
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.LlmClient
import com.jarvis.app.brain.LlmException
import com.jarvis.app.model.LlmConfig
import com.jarvis.app.model.LlmProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

object AgentControl {
    val cancel = AtomicBoolean(false)
}

const val AGENT_PROMPT = """Ты управляешь экраном Android через службу доступности. Верни СТРОГО один JSON без markdown.
Схема: {"action":"tap|type|scroll|swipe|back|home|recents|long_press|wait|finish|fail|ask_user","id":1,"text":"","x":0,"y":0,"x2":0,"y2":0,"direction":"down","ms":400,"summary":"","reason":"","question":""}
За один ответ только ОДНО действие. id — номер узла из дерева. tap можно по id или по x,y. type пишет в поле id (или в единственное поле, если id нет). Не трогай пароли, ПИН, CVV, банки, оплату, удаление, перевод, выход и публикацию: вместо этого ask_user. Если цель достигнута — finish с коротким summary. Если застрял — fail. Если нужно решение человека — ask_user. Не выдумывай узлы, которых нет в дереве."""

class ScreenAgent(private val app: JarvisApp, private val client: LlmClient = LlmClient()) {
    suspend fun run(goal: String, allowSend: Boolean = false): String {
        val svc = JarvisA11yService.instance
            ?: return "Служба доступности выключена. Экран не трогал."
        AgentControl.cancel.set(false)
        val max = app.prefs.maxAgentSteps().coerceIn(4, 60)
        val deadline = System.currentTimeMillis() + 480_000
        var lastSig = ""
        var same = 0
        val log = ArrayList<String>()
        repeat(max) { step ->
            if (AgentControl.cancel.get()) return stopped(log, "Остановлено.")
            if (System.currentTimeMillis() > deadline) return stopped(log, "Лимит 8 минут.")
            val shot = svc.observe()
            if (Safety.isBlocked(shot.packageName, app.prefs.blockedExtra())) {
                return stopped(log, "Это банковское, платёжное или запрещённое приложение. Я его не трогаю.")
            }
            if (Safety.securitySettings(shot.packageName, shot.title)) {
                return stopped(log, "Экран безопасности или паролей. Останавливаюсь.")
            }
            val sig = shot.packageName + "|" + shot.nodes.take(10).joinToString { it.text }
            same = if (sig == lastSig) same + 1 else 0
            lastSig = sig
            if (same >= 3) return stopped(log, "Один и тот же экран три раза подряд. Останавливаюсь, чтобы не крутиться.")
            val thin = shot.nodes.count { it.text.isNotBlank() } < 3
            val jpeg = if (thin && supportsVision(app.secure.config())) {
                val cap = svc.captureJpeg()
                if (cap.isFailure) {
                    val msg = cap.exceptionOrNull()?.message.orEmpty()
                    if (msg.contains("FLAG_SECURE") || msg.contains("защищён")) {
                        return stopped(log, msg)
                    }
                    null
                } else cap.getOrNull()
            } else null
            if (thin && jpeg == null && !supportsVision(app.secure.config())) {
                log += "Экран почти пустой, а выбранный ИИ не принимает картинки. Иду только по дереву."
            }
            val act = try {
                ask(goal, shot, step + 1, max, jpeg)
            } catch (e: LlmException) {
                return stopped(log, e.message ?: "Ошибка модели.")
            }
            val name = act.optString("action").lowercase()
            val line = describe(act)
            app.center.setAgentLine(line)
            AgentLog.add(app, line)
            log += line
            when (name) {
                "finish" -> return act.optString("summary").ifBlank { "Готово." }
                "fail" -> return act.optString("reason").ifBlank { "Агент остановился." }
                "ask_user" -> return "Нужен человек: " + act.optString("question").ifBlank { "уточните действие" }
                "wait" -> delay(act.optLong("ms", 500).coerceIn(200, 2000))
                "back" -> svc.back()
                "home" -> svc.home()
                "recents" -> svc.recents()
                "scroll" -> svc.scroll(act.optString("direction") != "up")
                "swipe" -> svc.swipe(act.optDouble("x").toFloat(), act.optDouble("y").toFloat(), act.optDouble("x2").toFloat(), act.optDouble("y2").toFloat())
                "long_press" -> {
                    if (!guard(act, shot, allowSend)) return stopped(log, "Это необратимое действие. Жду отдельное «да», сам не нажимаю.")
                    svc.longPressPoint(act.optDouble("x").toFloat(), act.optDouble("y").toFloat())
                }
                "tap" -> {
                    if (!guard(act, shot, allowSend)) return stopped(log, "Похоже на оплату, удаление, перевод или публикацию. Не нажимаю, пока вы не скажете «да».")
                    val id = act.optInt("id", -1)
                    val ok = if (id > 0) svc.tapId(id) else svc.tapPoint(act.optDouble("x").toFloat(), act.optDouble("y").toFloat())
                    if (!ok) log += "Нажатие не вышло."
                }
                "type" -> {
                    val id = act.optInt("id", -1)
                    val node = shot.nodes.firstOrNull { it.id == id }
                    if (node?.password == true || (node != null && Safety.looksLikeSecret(node.text, node.password))) {
                        return stopped(log, "Поле похоже на пароль или код. Я в него не пишу.")
                    }
                    val ok = svc.typeText(id.takeIf { it > 0 }, act.optString("text"))
                    if (!ok) log += "Не смог вписать текст."
                }
                else -> return stopped(log, "Модель прислала неизвестное действие «$name». Останавливаюсь.")
            }
            awaitStable()
        }
        return stopped(log, "Достигнут лимит шагов ($max).")
    }

    private fun stopped(log: List<String>, reason: String): String {
        return reason + if (log.isEmpty()) "" else " Шаги: " + log.takeLast(4).joinToString("; ")
    }

    private fun guard(act: JSONObject, shot: ScreenShot, allowSend: Boolean): Boolean {
        val id = act.optInt("id", -1)
        val node = shot.nodes.firstOrNull { it.id == id }
        val label = (node?.text.orEmpty() + " " + act.optString("text"))
        if (!Safety.irreversible(label)) return true
        if (allowSend && (label.contains("отправ", true) || label.contains("send", true))) return true
        return false
    }

    private suspend fun ask(goal: String, shot: ScreenShot, step: Int, max: Int, jpeg: ByteArray?): JSONObject {
        val config = app.secure.config()
        val user = buildString {
            append("Цель: ").append(goal).append('\n')
            append("Шаг ").append(step).append(" из ").append(max).append('\n')
            append(shot.treeText)
            append("\nВерни один JSON действия.")
        }
        val raw = if (jpeg != null && supportsVision(config)) {
            client.completeVision(config, AGENT_PROMPT, user, jpeg, if (app.prefs.economy()) 400 else 700)
        } else {
            client.complete(config, AGENT_PROMPT, user, if (app.prefs.economy()) 400 else 700)
        }
        val json = extract(raw) ?: throw LlmException("Агент вернул не JSON. Шаг не выполнялся.")
        return JSONObject(json)
    }

    private suspend fun awaitStable() {
        val start = JarvisA11yService.generation.get()
        withTimeoutOrNull(800) {
            while (JarvisA11yService.generation.get() == start) delay(40)
            delay(220)
        } ?: delay(450)
    }

    private fun describe(act: JSONObject): String {
        val a = act.optString("action")
        val extra = act.optString("text").ifBlank { act.optString("summary") }.ifBlank { act.optString("id") }
        return "$a ${extra.take(60)}".trim()
    }

    private fun supportsVision(config: LlmConfig): Boolean {
        return when (config.provider) {
            LlmProvider.CLAUDE, LlmProvider.GEMINI -> true
            LlmProvider.GROK -> config.model.contains("vision", true)
        }
    }

    private fun extract(raw: String): String? {
        val clean = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = clean.indexOf('{')
        val end = clean.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return clean.substring(start, end + 1)
    }
}
