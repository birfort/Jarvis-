package com.jarvis.app.cloud

/**
 * Единая модель тарифов. Источник правды — profiles.tier в облаке (+ срок tier_expires_at),
 * владелец (ROOT) всегда APEX. Всё остальное приложение смотрит ТОЛЬКО сюда
 * (через Entitlements), никаких отдельных isPro / "pro" / "free".
 */
enum class Tier(val label: String) {
    FREE("FREE"),
    CORE("CORE"),
    APEX("APEX");

    val limits: TierLimits
        get() = when (this) {
            FREE -> TierLimits(
                themePresets = 3, seekStyles = 3, customFontSlots = 0,
                lyricsPerDay = 15, aiRequestsPerDay = 30, generationsPerDay = 3,
                savedPresets = 2, customAssets = 0
            )
            CORE -> TierLimits(
                themePresets = 7, seekStyles = 5, customFontSlots = 1,
                lyricsPerDay = 80, aiRequestsPerDay = 150, generationsPerDay = 15,
                savedPresets = 6, customAssets = 0
            )
            APEX -> TierLimits(
                themePresets = 10, seekStyles = 7, customFontSlots = 3,
                lyricsPerDay = 500, aiRequestsPerDay = 600, generationsPerDay = 60,
                savedPresets = UNLIMITED, customAssets = UNLIMITED
            )
        }

    fun atLeast(min: Tier): Boolean = ordinal >= min.ordinal

    companion object {
        fun parse(raw: String?): Tier = when (raw?.trim()?.uppercase()) {
            "APEX" -> APEX
            "CORE" -> CORE
            else -> FREE
        }
    }
}

const val UNLIMITED: Int = 9999

/** Лимиты на сутки (по локальной дате) и на количество «слотов». */
data class TierLimits(
    val themePresets: Int,
    val seekStyles: Int,
    val customFontSlots: Int,
    val lyricsPerDay: Int,
    val aiRequestsPerDay: Int,
    val generationsPerDay: Int,
    /** Сколько своих пресетов кастомизации можно хранить. */
    val savedPresets: Int = 2,
    /** Слоты библиотеки: свои курсоры/бегунки ползунка (PNG). */
    val customAssets: Int = 0
)

/** Тариф профиля с учётом истёкшей подписки и владельца. */
fun Profile.currentTier(now: Long): Tier = if (isRoot) Tier.APEX else Tier.parse(effectiveTier(now))
