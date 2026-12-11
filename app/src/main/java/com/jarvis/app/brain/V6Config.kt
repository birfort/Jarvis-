package com.jarvis.app.brain

import com.jarvis.app.JarvisApp

enum class V6Provider(val id: String, val title: String, val baseUrl: String, val defaultModel: String) {
    GROQ("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
    OPENROUTER("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct"),
    LOCAL("local", "Локальный LLM", "", "local-model");

    companion object {
        fun fromId(id: String?): V6Provider? = entries.firstOrNull { it.id == id }
    }
}

/** Настройки ядра v6.0. Ключи — в EncryptedSharedPreferences, остальное — в обычных настройках приложения. */
class V6Config(private val app: JarvisApp) {
    private val p get() = app.prefs

    fun provider(): V6Provider? = V6Provider.fromId(p.rawString("v6_provider", ""))
    fun setProvider(v: V6Provider?) = p.setRawString("v6_provider", v?.id ?: "")

    fun model(v: V6Provider): String = p.rawString("v6_model_${v.id}", "").trim().ifBlank { v.defaultModel }
    fun setModel(v: V6Provider, model: String) = p.setRawString("v6_model_${v.id}", model.trim())

    /** Адрес OpenAI-совместимого сервера, например http://127.0.0.1:8080/v1 (PocketPal AI, Termux llama.cpp). */
    fun localUrl(): String = p.rawString("v6_local_url", "").trim().trimEnd('/')
    fun setLocalUrl(url: String) = p.setRawString("v6_local_url", url.trim())

    fun key(v: V6Provider): String = when (v) {
        V6Provider.GROQ -> app.secure.secret("groq")
        V6Provider.OPENROUTER -> app.secure.secret("openrouter")
        V6Provider.LOCAL -> app.secure.secret("local")
    }

    fun setKey(v: V6Provider, value: String): Boolean = app.secure.setSecret(v.id, value)
    fun hfToken(): String = app.secure.secret("hf")
    fun setHfToken(value: String): Boolean = app.secure.setSecret("hf", value)
    fun sunoToken(): String = app.secure.secret("suno")
    fun setSunoToken(value: String): Boolean = app.secure.setSecret("suno", value)

    fun baseUrl(v: V6Provider): String = if (v == V6Provider.LOCAL) localUrl() else v.baseUrl

    fun ready(v: V6Provider): Boolean = when (v) {
        V6Provider.LOCAL -> localUrl().startsWith("http")
        else -> key(v).isNotBlank()
    }

    fun localReady(): Boolean = ready(V6Provider.LOCAL)

    /** Ядро v6.0 включено, когда выбран провайдер и для него есть ключ (или адрес локального сервера). */
    fun active(): Boolean = provider()?.let { ready(it) } == true

    // ---- голос Edge-TTS ----
    /** Edge-голос включён, если включён тумблер и активно ядро v6.0 (текст уходит в Microsoft, как и в облачный ИИ). */
    fun edgeEnabled(): Boolean = p.rawString("v6_edge", "1") == "1" && active()
    fun setEdgeEnabled(on: Boolean) = p.setRawString("v6_edge", if (on) "1" else "0")
    fun edgeVoice(): String = p.rawString("v6_edge_voice", "ru-RU-DmitryNeural")
    fun setEdgeVoice(id: String) = p.setRawString("v6_edge_voice", id)
    /** Скорость речи, процент от -50 до +50. */
    fun edgeRate(): Int = p.rawString("v6_edge_rate", "0").toIntOrNull()?.coerceIn(-50, 50) ?: 0
    fun setEdgeRate(v: Int) = p.setRawString("v6_edge_rate", v.coerceIn(-50, 50).toString())
    /** Тембр, смещение высоты в герцах от -30 до +30. */
    fun edgePitch(): Int = p.rawString("v6_edge_pitch", "0").toIntOrNull()?.coerceIn(-30, 30) ?: 0
    fun setEdgePitch(v: Int) = p.setRawString("v6_edge_pitch", v.coerceIn(-30, 30).toString())

    /** Адрес вашего шлюза Suno (например, развёрнутый suno-api), токен лежит в зашифрованном хранилище. */
    fun sunoUrl(): String = p.rawString("v6_suno_url", "").trim().trimEnd('/')
    fun setSunoUrl(url: String) = p.setRawString("v6_suno_url", url.trim())

    // ---- UI-агент и бизнес ----
    /** Спрашивать «Да / Отмена» в острове перед отправкой, публикацией и удалением. Оплата и переводы подтверждаются всегда. */
    fun confirmDanger(): Boolean = p.rawString("v6_confirm", "1") == "1"
    fun setConfirmDanger(on: Boolean) = p.setRawString("v6_confirm", if (on) "1" else "0")

    /** Бизнес-суфлёр: в карточке делового сообщения появляется кнопка «Ответ ИИ». Текст уходит в ИИ только после нажатия. */
    fun bizAssistant(): Boolean = p.rawString("v6_biz", "1") == "1"
    fun setBizAssistant(on: Boolean) = p.setRawString("v6_biz", if (on) "1" else "0")
    fun edgeToggle(): Boolean = p.rawString("v6_edge", "1") == "1"

    /** Модель с поддержкой картинок для Бипа (Vision). Для локального сервера берётся обычная модель. */
    fun visionModel(v: V6Provider): String = p.rawString("v6_vmodel_${v.id}", "").trim().ifBlank {
        when (v) {
            V6Provider.GROQ -> "meta-llama/llama-4-scout-17b-16e-instruct"
            V6Provider.OPENROUTER -> "google/gemini-2.0-flash-001"
            V6Provider.LOCAL -> model(v)
        }
    }
    fun setVisionModel(v: V6Provider, m: String) = p.setRawString("v6_vmodel_${v.id}", m.trim())

    /**
     * Можно ли слать картинки. Если активная модель Groq текстовая (openai/gpt-oss-*) или Vision-модель сама текстовая,
     * картинка не отправляется: такие модели отвечают ошибкой 400/404.
     */
    fun imagesAllowed(): Boolean {
        val pr = provider() ?: return false
        if (pr == V6Provider.GROQ && model(V6Provider.GROQ).contains("gpt-oss", ignoreCase = true)) return false
        return !visionModel(pr).contains("gpt-oss", ignoreCase = true)
    }

    fun mood(): Mood = Mood.fromId(p.rawString("v6_mood", "auto"))
    fun setMood(m: Mood) = p.setRawString("v6_mood", m.id)

    fun allowProfanity(): Boolean = p.rawString("v6_profanity", "0") == "1"
    fun setAllowProfanity(on: Boolean) = p.setRawString("v6_profanity", if (on) "1" else "0")

    fun sassLevel(): Int = p.rawString("v6_sass", "1").toIntOrNull()?.coerceIn(1, 3) ?: 1
    fun setSassLevel(level: Int) = p.setRawString("v6_sass", level.coerceIn(1, 3).toString())
}
