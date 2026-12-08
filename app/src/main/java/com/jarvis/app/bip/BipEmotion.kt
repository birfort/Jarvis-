package com.jarvis.app.bip

enum class BipGroup { NEUTRAL, LOVE, SAD, WATCH, ANGER, JOY, MODE }

/**
 * 36 эмоций Бипа плюс две служебные: NEUTRAL (покой) и CHARGING (молнии при зарядке).
 * Группа определяет цвет и ритм неонового ободка.
 */
enum class BipEmotion(val group: BipGroup) {
    NEUTRAL(BipGroup.NEUTRAL),
    CHARGING(BipGroup.MODE),

    // любовные и тёплые
    LOVE_HEARTS(BipGroup.LOVE), BLUSH(BipGroup.LOVE), KISS(BipGroup.LOVE), ADORE(BipGroup.LOVE), CUDDLE(BipGroup.LOVE), MISS_YOU(BipGroup.LOVE),

    // грустные и обиженные
    SAD(BipGroup.SAD), CRYING(BipGroup.SAD), HEARTBROKEN(BipGroup.SAD), POUT(BipGroup.SAD), LONELY(BipGroup.SAD), EXHAUSTED(BipGroup.SAD),

    // наблюдение за печатью и экраном
    PEEKING(BipGroup.WATCH), TYPING_WATCH(BipGroup.WATCH), HESITATE(BipGroup.WATCH), INTRIGUED(BipGroup.WATCH), SCANNING(BipGroup.WATCH), FACEPALM(BipGroup.WATCH),

    // злость, ревность, подозрение
    SUS(BipGroup.ANGER), ANGRY(BipGroup.ANGER), RAGE(BipGroup.ANGER), JEALOUS(BipGroup.ANGER), TOXIC_ALERT(BipGroup.ANGER), GLITCH(BipGroup.ANGER),

    // радость и флекс
    HAPPY(BipGroup.JOY), LAUGH(BipGroup.JOY), HYPE(BipGroup.JOY), SMUG(BipGroup.JOY), WINK(BipGroup.JOY), COOL(BipGroup.JOY),

    // шок, вайб, режимы
    SHOCK(BipGroup.MODE), CONFUSED(BipGroup.MODE), DIZZY(BipGroup.MODE), VIBE_MUSIC(BipGroup.MODE), SLEEPY(BipGroup.MODE), GHOST(BipGroup.MODE);

    /** Эмоции, которые может выбрать нейросеть (без служебных NEUTRAL и CHARGING). */
    val selectableByAi: Boolean get() = this != NEUTRAL && this != CHARGING

    companion object {
        fun fromTag(tag: String): BipEmotion? {
            val t = tag.trim().uppercase().replace(' ', '_').replace(Regex("[^A-Z_]"), "")
            return entries.firstOrNull { it.name == t && it.selectableByAi }
        }

        fun aiTags(): String = entries.filter { it.selectableByAi }.joinToString(", ") { it.name }
    }
}
