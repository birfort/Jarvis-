package com.jarvis.app.island

import android.content.Context
import com.jarvis.app.cloud.Tier
import com.jarvis.app.cloud.TierLimits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * Функции приложения. Функции острова (первые семь) открыты на всех тарифах: разница между тарифами — в лимитах (TierLimits).
 * Музыкальные премиум-функции закрыты по тарифу, см. [Entitlements.required].
 */
enum class Feature {
    MACROS, AUTOREPLY, LIVE_ACTIVITIES, TRANSLATOR, BRIEFING, CLIPBOARD, SCREEN_AI,
    /** Поиск сразу по нескольким площадкам. */
    MULTI_SEARCH,
    /** Скачивание и офлайн-кэш треков. */
    OFFLINE_DOWNLOAD,
    /** Lossless-качество. */
    LOSSLESS,
    /** Пространственный звук 8D / 16D. */
    SPATIAL_AUDIO,
    /** Расширенные AI-функции (сверх базового чата с дневным лимитом). */
    AI_TOOLS,
    /** Настроения волны уровня CORE и APEX. */
    WAVE_CORE,
    WAVE_APEX
}

object Entitlements {
    private val _tier = MutableStateFlow(Tier.FREE)
    val tierFlow: StateFlow<Tier> = _tier.asStateFlow()

    val tier: Tier get() = _tier.value
    val limits: TierLimits get() = _tier.value.limits

    /** Вызывается из одного места (JarvisUi) по данным облака. */
    fun setTier(t: Tier) {
        _tier.value = t
    }

    /** Минимальный тариф для функции. Нет в таблице — открыто всем. Базовый поиск и прослушивание сюда не попадают никогда. */
    private val required: Map<Feature, Tier> = mapOf(
        Feature.MULTI_SEARCH to Tier.CORE,
        Feature.OFFLINE_DOWNLOAD to Tier.CORE,
        Feature.SPATIAL_AUDIO to Tier.CORE,
        Feature.AI_TOOLS to Tier.CORE,
        Feature.LOSSLESS to Tier.APEX,
        Feature.WAVE_CORE to Tier.CORE,
        Feature.WAVE_APEX to Tier.APEX
    )

    /** Какой тариф нужен функции (FREE — если она открыта всем). */
    fun requiredTier(feature: Feature): Tier = required[feature] ?: Tier.FREE

    fun has(feature: Feature): Boolean = tier.atLeast(requiredTier(feature))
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
