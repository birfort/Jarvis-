package com.jarvis.app.agent

import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.brain.ToolHandler

/** Инструмент роутера ui_agent: ставит цель в очередь экранных задач, дальше работает [JarvisAccessibilityAgent]. */
object UiAgentTool {
    fun register(app: JarvisApp) {
        JarvisBrain.register("ui_agent", ToolHandler { call, text ->
            val goal = call.params.optString("goal").trim().ifBlank { text.trim() }
            when {
                goal.length < 3 -> "Не понял, что сделать на экране."
                JarvisA11yService.instance == null ->
                    "Служба доступности выключена. Включите её в Настройках → Специальные возможности, и я смогу управлять экраном."
                else -> {
                    app.center.runUiAgent(goal)
                    null
                }
            }
        })
    }
}
