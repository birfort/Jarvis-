package com.jarvis.app.island

import com.jarvis.app.JarvisApp
import com.jarvis.app.agent.JarvisA11yService
import com.jarvis.app.agent.Safety

/** X-Ray: читает текст активного экрана через службу доступности и делает выжимку, перевод или разбор. */
object XRay {
    fun run(app: JarvisApp) {
        val svc = JarvisA11yService.instance
        if (svc == null) {
            IslandApi.note("X-Ray", "Включите «Зрение и управление экраном» на главном экране.", 6000L)
            return
        }
        if (!IslandAi.hasKey(app)) {
            IslandApi.note("X-Ray", "Нужен API-ключ ИИ в настройках приложения.", 6000L)
            return
        }
        IslandBus.post(IslandItem("answer", Kind.ANSWER).apply {
            title = "X-Ray"
            subtitle = "Читаю экран…"
            indeterminate = true
        })
        IslandAi.launch {
            val shot = svc.observe()
            if (Safety.isBlocked(shot.packageName, app.prefs.blockedExtra())) {
                IslandAi.ui { IslandApi.note("X-Ray", "Это банковское или защищённое приложение. Экран не читаю.", 6000L) }
                return@launch
            }
            val text = shot.nodes.filter { !it.password && it.text.isNotBlank() }
                .map { it.text.trim() }.distinct().joinToString("\n").take(6000)
            if (text.isBlank()) {
                IslandAi.ui { IslandApi.note("X-Ray", "На экране нет читаемого текста.") }
                return@launch
            }
            val system = when (IslandPrefs.s("xrayFmt")) {
                "translate" -> "Переведи основной текст экрана на русский, сохрани структуру. Без комментариев."
                "detail" -> "Сделай подробный разбор экрана на русском: о чём он, ключевые данные, что можно сделать. До 12 строк."
                else -> "Сделай краткую выжимку экрана на русском: 3–5 коротких пунктов. Без вступлений."
            }
            val out = try {
                IslandAi.ask(app, system, text, 700)
            } catch (e: Exception) {
                IslandAi.ui { IslandApi.note("X-Ray", e.message ?: "Ошибка модели.") }
                return@launch
            }
            IslandAi.ui { IslandApi.answer(app, out, "X-Ray", IslandUtil.appLabel(app, shot.packageName)) }
        }
    }
}
