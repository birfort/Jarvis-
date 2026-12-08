package com.jarvis.app.agent

import android.content.Intent
import android.net.Uri
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.ChatTurn
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.brain.LlmException
import com.jarvis.app.exec.AppController
import com.jarvis.app.island.IslandApi
import com.jarvis.app.island.IslandDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** «Глаза»: сжатый нумерованный список интерактивных элементов экрана — [id] Тип | Текст | центр x,y. */
object ScreenEyes {
    class Compact(val text: String, val lines: List<String>)

    private fun typeOf(n: SeenNode): String {
        val c = n.cls
        return when {
            n.password -> "Password"
            n.editable -> "Input"
            c.contains("Button", true) -> "Button"
            c.contains("CheckBox", true) || c.contains("Switch", true) || c.contains("Toggle", true) || c.contains("Radio", true) -> "Toggle"
            c.contains("Image", true) -> "Image"
            c.contains("RecyclerView", true) || c.contains("ScrollView", true) || c.contains("ListView", true) || c.contains("ViewPager", true) -> "List"
            c.contains("TextView", true) -> if (n.clickable) "Link" else "Text"
            n.clickable -> "Tap"
            n.scrollable -> "List"
            else -> "Elem"
        }
    }

    fun build(shot: ScreenShot, limit: Int = 70): Compact {
        val seen = HashSet<String>()
        val lines = ArrayList<String>()
        for (n in shot.nodes) {
            if (!(n.clickable || n.editable || n.scrollable || n.text.isNotBlank())) continue
            if (n.bounds.width() < 6 || n.bounds.height() < 6) continue
            val label = if (n.password) "(скрыто)" else n.text.replace('|', ' ').take(48)
            val cx = n.bounds.centerX()
            val cy = n.bounds.centerY()
            if (!seen.add("$label|${cx / 24}|${cy / 24}")) continue
            lines += "[${n.id}] ${typeOf(n)} | $label | $cx,$cy"
            if (lines.size >= limit) break
        }
        val head = "app=${shot.packageName}\ntitle=${shot.title.take(60)}\n"
        return Compact(head + lines.joinToString("\n"), lines)
    }
}

/**
 * Автономный UI-агент v6.0: цикл ReAct «Мозг → Руки» до 12 шагов.
 * Каждый шаг: сжатое дерево экрана → JSON-команда от JarvisBrain → performAction / dispatchGesture.
 * Перед отправкой, публикацией, удалением и оплатой цикл встаёт на паузу и ждёт «Да / Отмена» в острове.
 */
class JarvisAccessibilityAgent(private val app: JarvisApp) {
    companion object {
        const val MAX_STEPS = 12
        private const val DEADLINE_MS = 5 * 60_000L
        private const val PROMPT = """Ты — руки Джарвиса: управляешь экраном Android через службу доступности. Верни СТРОГО один JSON без markdown и пояснений.
Схема: {"action":"open_app|click_id|tap_xy|type_text|scroll|back|open_url|done","id":0,"x":0,"y":0,"text":"","app":"","url":"","direction":"down","confirm":false,"say":"","summary":""}
Экран дан списком строк «[id] Тип | Текст | x,y» (x,y — центр элемента). За один ответ — ОДНО действие.
open_app — открыть приложение по названию (поле app). click_id — нажать элемент по id из списка. tap_xy — нажать по координатам, только если нужного id нет. type_text — вписать text в поле Input (id) или в единственное поле. scroll — прокрутка (direction: down|up). back — назад. open_url — открыть ссылку http/https (поле url). done — цель достигнута или невозможна, в summary коротко по-русски что сделано (если не вышло — начни с «Не вышло:»).
Правила: ставь confirm=true, когда нажатие отправляет сообщение, публикует, удаляет или платит. Никогда не трогай пароли, ПИН, CVV, коды подтверждения, банковские и платёжные приложения. Не выдумывай id, которых нет в списке. Если экран не изменился после действия — попробуй другой способ или заверши done. В say кратко (до 60 символов) опиши, что делаешь."""

        private val pay = Regex("(оплат|заплат|купить|оформить заказ|перевод|подтвердить перевод|checkout|\\bpay\\b|\\bbuy\\b|purchase|send money)")
        private val send = Regex("(отправ|\\bsend\\b|\\breply\\b|ответить)")
        private val publish = Regex("(опубликов|разместить|запостить|\\bpublish\\b|\\bpost\\b|\\btweet\\b)")
        private val delete = Regex("(удал|стереть|очистить|\\bdelete\\b|\\bremove\\b|\\bclear all\\b)")
    }

    private enum class Danger(val title: String) {
        PAYMENT("Оплата или перевод"),
        SEND("Отправка сообщения"),
        PUBLISH("Публикация"),
        DELETE("Удаление"),
        OTHER("Необратимое действие")
    }

    suspend fun run(goal: String): String {
        val svc = JarvisA11yService.instance
            ?: return "Служба доступности выключена. Включите её в Настройках → Специальные возможности. Экран не трогал."
        if (!app.v6.active()) return "ИИ-ядро v6.0 не настроено: нужен ключ Groq или OpenRouter, либо адрес локального сервера."
        AgentControl.cancel.set(false)
        val deadline = System.currentTimeMillis() + DEADLINE_MS
        val metrics = app.resources.displayMetrics
        val history = ArrayList<String>()
        var lastSig = ""
        var same = 0
        var blank = 0
        var badJson = 0

        for (step in 1..MAX_STEPS) {
            if (AgentControl.cancel.get()) return stopped(history, "Остановлено.")
            if (System.currentTimeMillis() > deadline) return stopped(history, "Лимит 5 минут.")
            val shot = svc.observe()
            if (Safety.isBlocked(shot.packageName, app.prefs.blockedExtra())) {
                return stopped(history, "Это банковское, платёжное или запрещённое приложение. Я его не трогаю.")
            }
            if (Safety.securitySettings(shot.packageName, shot.title)) {
                return stopped(history, "Экран безопасности или паролей. Останавливаюсь.")
            }
            val eyes = ScreenEyes.build(shot)
            if (eyes.lines.size < 2) {
                blank++
                if (blank >= 3) return stopped(history, "Экран не читается (возможно, защищённое окно). Останавливаюсь.")
            } else {
                blank = 0
            }
            val sig = shot.packageName + "|" + eyes.lines.take(12).joinToString("")
            same = if (sig == lastSig) same + 1 else 0
            lastSig = sig
            if (same >= 3) return stopped(history, "Экран не меняется три шага подряд. Останавливаюсь, чтобы не крутиться.")

            val act = try {
                ask(goal, step, history, eyes.text, metrics.widthPixels, metrics.heightPixels)
            } catch (e: LlmException) {
                return stopped(history, e.message ?: "Ошибка модели.")
            }
            if (act == null) {
                badJson++
                if (badJson >= 2) return stopped(history, "Модель дважды вернула неразборчивый ответ.")
                history += "ответ не JSON"
                continue
            }
            val name = act.optString("action").lowercase().trim()
            val say = act.optString("say").take(60).ifBlank { name }
            app.center.setAgentLine("Шаг $step/$MAX_STEPS: $say")
            AgentLog.add(app, "v6 $step/$MAX_STEPS $name ${act.optString("text").ifBlank { act.optString("id") }.take(40)}")

            when (name) {
                "done" -> return act.optString("summary").ifBlank { "Готово." }
                "open_app" -> {
                    val r = AppController.launch(app, app.device, act.optString("app"))
                    history += if (r.ok) "открыл ${act.optString("app")}" else "не открылось: ${r.message.take(60)}"
                    delay(900)
                }
                "open_url" -> {
                    val url = act.optString("url").trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
                    val ok = try {
                        app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    } catch (_: Exception) {
                        false
                    }
                    history += if (ok) "открыл ссылку" else "ссылка не открылась"
                    delay(900)
                }
                "click_id" -> {
                    val node = shot.nodes.firstOrNull { it.id == act.optInt("id", -1) }
                    if (node == null) {
                        history += "нет элемента id=${act.optInt("id", -1)}"
                    } else {
                        val denied = guard(act, node.text, shot.packageName)
                        if (denied != null) return stopped(history, denied)
                        history += if (svc.tapId(node.id)) "нажал [${node.id}] ${node.text.take(24)}" else "нажатие [${node.id}] не вышло"
                    }
                }
                "tap_xy" -> {
                    val x = act.optInt("x", -1)
                    val y = act.optInt("y", -1)
                    if (x !in 0 until metrics.widthPixels || y !in 0 until metrics.heightPixels) {
                        history += "координаты вне экрана"
                    } else {
                        val under = shot.nodes.filter { it.bounds.contains(x, y) }.minByOrNull { it.bounds.width() * it.bounds.height() }
                        val denied = guard(act, under?.text.orEmpty(), shot.packageName)
                        if (denied != null) return stopped(history, denied)
                        history += if (svc.tapPoint(x.toFloat(), y.toFloat())) "тап $x,$y" else "тап не вышел"
                    }
                }
                "type_text" -> {
                    val id = act.optInt("id", -1)
                    val text = act.optString("text")
                    val node = shot.nodes.firstOrNull { it.id == id }
                    if (text.isEmpty()) {
                        history += "пустой текст"
                    } else if (node?.password == true || (node != null && Safety.looksLikeSecret(node.text, node.password))) {
                        return stopped(history, "Поле похоже на пароль или код. Я в него не пишу.")
                    } else {
                        history += if (svc.typeText(id.takeIf { it > 0 }, text)) "вписал текст" else "не смог вписать текст"
                    }
                }
                "scroll" -> {
                    svc.scroll(act.optString("direction") != "up")
                    history += "прокрутка"
                }
                "back" -> {
                    svc.back()
                    history += "назад"
                }
                else -> return stopped(history, "Модель прислала неизвестное действие «$name». Останавливаюсь.")
            }
            awaitStable()
        }
        return stopped(history, "Достигнут лимит шагов ($MAX_STEPS).")
    }

    /** null — можно действовать. Иначе строка-причина, цикл останавливается. */
    private suspend fun guard(act: JSONObject, nodeText: String, pkg: String): String? {
        val label = (nodeText + " " + act.optString("text")).lowercase().replace('ё', 'е').trim()
        var danger: Danger? = when {
            pay.containsMatchIn(label) -> Danger.PAYMENT
            send.containsMatchIn(label) -> Danger.SEND
            publish.containsMatchIn(label) -> Danger.PUBLISH
            delete.containsMatchIn(label) -> Danger.DELETE
            else -> null
        }
        if (danger == null && (act.optBoolean("confirm", false) || Safety.irreversible(label))) danger = Danger.OTHER
        if (danger == null) return null
        // тумблер выключает подтверждение отправки, публикации и удаления; оплату и переводы спрашиваем всегда
        if (!app.v6.confirmDanger() && danger != Danger.PAYMENT) return null
        if (!IslandApi.enabled(app)) {
            return "Нужно твоё подтверждение («${danger.title}»), но остров выключен или нет права поверх окон. Ничего не нажал."
        }
        val shown = nodeText.ifBlank { act.optString("say") }.take(60)
        val ok = IslandDecision.ask("Подтвердить действие?", "${danger.title}: «$shown» ($pkg)")
        return if (ok) null else "Отменено. Действие «${danger.title}» не выполнено."
    }

    private suspend fun ask(goal: String, step: Int, history: List<String>, tree: String, w: Int, h: Int): JSONObject? =
        withContext(Dispatchers.IO) {
            val user = "Цель: $goal\nШаг $step из $MAX_STEPS. Экран ${w}x$h px.\nУже сделано: ${history.takeLast(6).joinToString("; ").ifBlank { "ничего" }}\n\nЭкран:\n$tree\n\nВерни один JSON действия."
            val raw = JarvisBrain.complete(app.v6, PROMPT, listOf(ChatTurn("user", user)), 300, json = true, temperature = 0.1)
            val s = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```")
            val a = s.indexOf('{')
            val b = s.lastIndexOf('}')
            if (a < 0 || b <= a) null else try {
                JSONObject(s.substring(a, b + 1))
            } catch (_: Exception) {
                null
            }
        }

    private suspend fun awaitStable() {
        val start = JarvisA11yService.generation.get()
        withTimeoutOrNull(800) {
            while (JarvisA11yService.generation.get() == start) delay(40)
            delay(220)
        } ?: delay(450)
    }

    private fun stopped(history: List<String>, reason: String): String =
        reason + if (history.isEmpty()) "" else " Шаги: " + history.takeLast(4).joinToString("; ")
}
