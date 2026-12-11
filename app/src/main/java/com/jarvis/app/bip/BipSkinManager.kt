package com.jarvis.app.bip

import com.jarvis.app.JarvisApp

/** Описания скинов (название, уровень, флаги доступа) живут в [com.jarvis.app.v8.CosmeticRegistry]. */
enum class BipSkin(val id: String) {
    CYBER("cyber"), PIXEL("pixel"), CLASSIC("classic"), GLITCH("glitch"), GHOST("ghost");

    val title: String get() = com.jarvis.app.v8.CosmeticRegistry.skin(id).title
    val minLevel: Int get() = com.jarvis.app.v8.CosmeticRegistry.skin(id).minLevel
    val blurb: String get() = com.jarvis.app.v8.CosmeticRegistry.skin(id).blurb

    companion object {
        fun fromId(id: String?): BipSkin = entries.firstOrNull { it.id == id } ?: CYBER
    }
}

/** Настройки Бипа. Хранятся в общих настройках приложения (SharedPreferences). */
object BipPrefs {
    fun enabled(app: JarvisApp) = app.prefs.rawString("bip_on", "0") == "1"
    fun setEnabled(app: JarvisApp, on: Boolean) = app.prefs.setRawString("bip_on", if (on) "1" else "0")

    fun vision(app: JarvisApp) = app.prefs.rawString("bip_vision", "0") == "1"
    fun setVision(app: JarvisApp, on: Boolean) = app.prefs.setRawString("bip_vision", if (on) "1" else "0")

    fun tiktok(app: JarvisApp) = app.prefs.rawString("bip_tiktok", "1") == "1"
    fun setTiktok(app: JarvisApp, on: Boolean) = app.prefs.setRawString("bip_tiktok", if (on) "1" else "0")

    /** Уровень 1: бесплатные локальные реакции на печать и слова. Работает без запросов к ИИ. */
    fun local(app: JarvisApp) = app.prefs.rawString("bip_local", "1") == "1"
    fun setLocal(app: JarvisApp, on: Boolean) = app.prefs.setRawString("bip_local", if (on) "1" else "0")

    /** Уровень 2: модель фонового анализа (Groq) и запасная модель на случай лимита 429. */
    fun bgModel(app: JarvisApp): String = app.prefs.rawString("bip_bg_model", "").trim().ifBlank { "openai/gpt-oss-120b" }
    fun bgFallback(app: JarvisApp): String = app.prefs.rawString("bip_bg_fallback", "").trim().ifBlank { "openai/gpt-oss-20b" }
    fun setBgModels(app: JarvisApp, main: String, fallback: String) {
        app.prefs.setRawString("bip_bg_model", main.trim())
        app.prefs.setRawString("bip_bg_fallback", fallback.trim())
    }

    /** tap — только по тапу, smart — умный авто, max — максимальный кент. */
    fun freq(app: JarvisApp): String = app.prefs.rawString("bip_freq", "smart").let { if (it in setOf("tap", "smart", "max")) it else "smart" }
    fun setFreq(app: JarvisApp, f: String) = app.prefs.setRawString("bip_freq", f)

    fun side(app: JarvisApp): Int = if (app.prefs.rawString("bip_side", "1") == "-1") -1 else 1
    fun y(app: JarvisApp): Int = app.prefs.rawString("bip_y", "-1").toIntOrNull() ?: -1
    fun savePos(app: JarvisApp, side: Int, y: Int) {
        app.prefs.setRawString("bip_side", side.toString())
        app.prefs.setRawString("bip_y", y.toString())
    }

    fun intKey(app: JarvisApp, key: String) = app.prefs.rawString(key, "0").toIntOrNull() ?: 0
    fun addInt(app: JarvisApp, key: String) = app.prefs.setRawString(key, (intKey(app, key) + 1).toString())
}

/** Прокачка: опыт за диалоги, пойманные манипуляции и реакции на контент открывает новые скины. */
object BipSkinManager {
    enum class Gain(val key: String, val weight: Int) {
        DIALOG("bip_n_dialog", 1),
        CAUGHT("bip_n_caught", 3),
        REACTION("bip_n_react", 1)
    }

    private val thresholds = intArrayOf(0, 20, 60, 150, 300)

    fun xp(app: JarvisApp): Int = Gain.entries.sumOf { BipPrefs.intKey(app, it.key) * it.weight }

    fun level(app: JarvisApp): Int {
        val xp = xp(app)
        var lvl = 1
        for (i in thresholds.indices) if (xp >= thresholds[i]) lvl = i + 1
        return lvl
    }

    fun count(app: JarvisApp, g: Gain) = BipPrefs.intKey(app, g.key)

    fun nextThreshold(app: JarvisApp): Int? = thresholds.getOrNull(level(app))

    fun progressText(app: JarvisApp): String {
        val next = nextThreshold(app)
        return "Уровень ${level(app)} · опыт ${xp(app)}" + if (next != null) " из $next" else " (максимум)"
    }

    /** Доступность считает реестр: по уровню Бипа, флагам isDefault / isExclusive и выданным профилем скинам. */
    fun unlocked(app: JarvisApp, skin: BipSkin) =
        com.jarvis.app.v8.CosmeticRegistry.skinAvailable(com.jarvis.app.v8.CosmeticRegistry.skin(skin.id), level(app), emptySet())

    fun selected(app: JarvisApp): BipSkin {
        val s = BipSkin.fromId(app.prefs.rawString("bip_skin", "cyber"))
        return if (unlocked(app, s)) s else BipSkin.CYBER
    }

    fun select(app: JarvisApp, skin: BipSkin): Boolean {
        if (!unlocked(app, skin)) return false
        app.prefs.setRawString("bip_skin", skin.id)
        com.jarvis.app.v8.Profiles.setSkin(app, skin.id)
        BipHost.applySkin()
        return true
    }

    /** Начисляет опыт. При повышении уровня Бип радуется и сообщает про новый скин. */
    fun add(app: JarvisApp, g: Gain) {
        val before = level(app)
        BipPrefs.addInt(app, g.key)
        val after = level(app)
        if (after > before) {
            val skin = BipSkin.entries.firstOrNull { it.minLevel == after && !com.jarvis.app.v8.CosmeticRegistry.skin(it.id).isExclusive }
            BipHost.celebrate(if (skin != null) "Новый уровень! Открыт скин «${skin.title}»" else "Новый уровень!")
        }
    }
}
