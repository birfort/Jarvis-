package com.jarvis.app.exec

import android.content.Context
import com.jarvis.app.data.DeviceState
import com.jarvis.app.model.ModuleResult
import java.util.Locale

object Scenarios {
    fun match(raw: String): String? {
        val key = raw.trim().lowercase(Locale.forLanguageTag("ru")).replace('ё', 'е').removeSuffix(".sh")
        return when (key) {
            "утро", "morning", "режим утро", "утренний", "режимутро" -> "утро"
            "ночь", "night", "режим ночь", "ночной", "режимночь" -> "ночь"
            "тишина", "silence", "тихий", "silent", "mute" -> "тишина"
            else -> null
        }
    }

    fun run(context: Context, device: DeviceState, name: String): ModuleResult {
        val parts = when (name) {
            "утро" -> listOf(
                SystemCore.setVolume(context, 50),
                SystemCore.setFlashlight(context, false, device),
                SystemCore.setBrightness(context, 100)
            )
            "ночь" -> listOf(
                SystemCore.setVolume(context, 18),
                SystemCore.setBrightness(context, 14)
            )
            "тишина" -> listOf(SystemCore.setVolume(context, 0))
            else -> return ModuleResult.fail("Неизвестный сценарий.")
        }
        val lines = parts.joinToString(" ") { it.message }
        val allGood = parts.all { it.ok && !it.warning }
        val anyGood = parts.any { it.ok }
        val title = "Локальный сценарий «$name» (Termux не нужен)"
        return when {
            allGood -> ModuleResult.success("$title. $lines")
            anyGood -> ModuleResult(ok = true, warning = true, message = "$title выполнен частично. $lines")
            else -> ModuleResult.fail("$title не выполнен. $lines")
        }
    }
}
