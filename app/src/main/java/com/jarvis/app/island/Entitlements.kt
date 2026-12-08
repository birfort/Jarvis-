package com.jarvis.app.island

import android.content.Context

/** Функции, которые позже можно перенести в платную версию. Сейчас всё открыто. */
enum class Feature { MACROS, AUTOREPLY, LIVE_ACTIVITIES, TRANSLATOR, BRIEFING, CLIPBOARD, SCREEN_AI }

object Entitlements {
    /** "free" или "pro". Позже сюда придёт результат проверки покупки или ключа. */
    @Volatile var plan: String = "pro"

    private val proOnly: Set<Feature> = emptySet()

    fun has(feature: Feature): Boolean = plan == "pro" || feature !in proOnly
}
