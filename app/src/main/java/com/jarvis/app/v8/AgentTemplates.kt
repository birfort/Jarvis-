package com.jarvis.app.v8

import com.jarvis.app.JarvisApp
import com.jarvis.app.island.IslandApi
import com.jarvis.app.island.IslandAi
import com.jarvis.app.island.IslandConfirm
import com.jarvis.app.island.IslandInput
import com.jarvis.app.island.ScreenAgentController

/**
 * v8.0: безопасные шаблоны UI-агента. Опасные (отправка, удаление, оплата) перед стартом требуют
 * явного «Подтвердить» на карточке IslandConfirm, молчание = отказ; каждое необратимое нажатие внутри
 * спрашивается ещё раз. Банковские приложения агент не трогает вообще.
 */
object AgentTemplates {
    class Template(
        val id: String,
        val title: String,
        val goal: String,
        val risky: Boolean,
        val argHint: String = "",
        val confirmText: String = ""
    )

    val list = listOf(
        Template("wifi", "Настройки Wi-Fi", "Открой системные настройки Wi-Fi и остановись.", false),
        Template("bt", "Настройки Bluetooth", "Открой системные настройки Bluetooth и остановись.", false),
        Template("open_app", "Открыть приложение", "Открой приложение «{arg}» и остановись.", false, "Название приложения"),
        Template("search_in", "Поиск в приложении", "Открой приложение и найди там: {arg}. Результаты не открывай, остановись на списке.", false, "Приложение и запрос"),
        Template("read_screen", "Прочитать экран", "Прокрути текущий экран вниз два раза и кратко перескажи, что на нём.", false),
        Template("send_msg", "Отправить сообщение", "Открой мессенджер и отправь сообщение: {arg}.", true, "Кому и что написать", "Будет отправлено сообщение"),
        Template("delete_last", "Удалить последний элемент", "В открытом приложении удали последний элемент списка: {arg}.", true, "Что именно удалить", "Будет удалено без возврата"),
        Template("pay", "Подготовить оплату", "Подготовь оплату: {arg}. Дойди до экрана подтверждения и остановись.", true, "Что оплатить", "Оплата: агент остановится перед последним нажатием")
    )

    fun byId(id: String): Template? = list.firstOrNull { it.id == id }

    /** Запуск шаблона. Если нужен аргумент, Остров сам спросит его текстом. */
    fun start(app: JarvisApp, t: Template) {
        if (t.argHint.isNotBlank()) {
            IslandInput.request(app, t.title, t.argHint) { v -> if (v.isNotBlank()) go(app, t, v.trim()) }
        } else {
            go(app, t, "")
        }
    }

    private fun go(app: JarvisApp, t: Template, arg: String) {
        val goal = t.goal.replace("{arg}", arg.take(300))
        IslandAi.launch {
            if (t.risky) {
                val ok = IslandConfirm.require(t.title, t.confirmText + (if (arg.isNotBlank()) ": " + arg.take(80) else ""), 20)
                if (!ok) {
                    IslandAi.ui { IslandApi.note(t.title, "Не подтверждено. Ничего не сделано.", 3000L) }
                    return@launch
                }
            }
            val result = try {
                ScreenAgentController(app).run(goal, allowConfirmed = t.risky)
            } catch (e: Exception) {
                "Сбой агента: " + (e.message ?: e.javaClass.simpleName)
            }
            IslandAi.ui { IslandApi.note(t.title, result.take(160), 5000L) }
        }
    }
}
