package com.jarvis.app.island

import android.content.Context
import com.jarvis.app.cloud.Tier
import com.jarvis.app.cloud.TierLimits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/** Функции острова. Сейчас открыты на всех тарифах; разница между тарифами — в лимитах (TierLimits). */
enum class Feature { MACROS, AUTOREPLY, LIVE_ACTIVITIES, TRANSLATOR, BRIEFING, CLIPBOARD, SCREEN_AI }

object Entitlements {
    private val _tier = MutableStateFlow(Tier.FREE)
    val tierFlow: StateFlow<Tier> = _tier.asStateFlow()

    val tier: Tier get() = _tier.value
    val limits: TierLimits get() = _tier.value.limits

    /** Вызывается из одного места (JarvisUi) по данным облака. */
    fun setTier(t: Tier) {
        _tier.value = t
    }

    /** Минимальный тариф для функции. Пусто — открыто всем. */
    private val required: Map<Feature, Tier> = emptyMap()

    fun has(feature: Feature): Boolean = tier.atLeast(required[feature] ?: Tier.FREE)
}

/**
 * Суточные квоты (по локальной дате, хранятся локально).
 * Использование: if (!DailyQuota.tryConsume(ctx, "ai", Entitlements.limits.aiRequestsPerDay)) { показать «лимит на сегодня» }
 */
object DailyQuota {
    private const val FILE = "jarvis_daily_quota"

    @Synchronized
    fun tryConsume(ctx: Context, name: String, limit: Int): Boolean {
        val p = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val key = "$name:$today"
        val used = p.getInt(key, 0)
        if (used >= limit) return false
        val ed = p.edit()
        p.all.keys.filter { !it.endsWith(":$today") }.forEach { ed.remove(it) } // вчерашние счётчики
        ed.putInt(key, used + 1).apply()
        return true
    }

    fun left(ctx: Context, name: String, limit: Int): Int {
        val p = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return (limit - p.getInt("$name:${LocalDate.now()}", 0)).coerceAtLeast(0)
    }
}
