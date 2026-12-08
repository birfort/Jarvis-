package com.jarvis.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.jarvis.app.model.LlmConfig
import com.jarvis.app.model.LlmProvider

class SecureStore(context: Context) {
    private val lock = Any()
    private val prefs: SharedPreferences?
    val encryptionError: String?

    init {
        var opened: SharedPreferences? = null
        var error: String? = null
        try {
            val masterKey = MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            opened = EncryptedSharedPreferences.create(
                context.applicationContext,
                "jarvis_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            error = "Не удалось открыть зашифрованное хранилище: ${e.message ?: e.javaClass.simpleName}. Ключ ИИ на диск записан не будет."
        }
        prefs = opened
        encryptionError = error
    }

    fun apiKey(): String = synchronized(lock) { prefs?.getString(KEY_API, "").orEmpty() }

    fun hasKey(): Boolean = apiKey().isNotBlank()

    fun setApiKey(value: String): Boolean = synchronized(lock) {
        val p = prefs ?: return false
        p.edit().putString(KEY_API, value.trim()).commit()
    }

    fun provider(): LlmProvider = synchronized(lock) {
        LlmProvider.fromId(prefs?.getString(KEY_PROVIDER, LlmProvider.GEMINI.id))
    }

    fun setProvider(provider: LlmProvider) = synchronized(lock) {
        prefs?.edit()?.putString(KEY_PROVIDER, provider.id)?.commit()
    }

    fun model(provider: LlmProvider): String = synchronized(lock) {
        val saved = prefs?.getString(modelKey(provider), "").orEmpty().trim()
        saved.ifBlank { provider.defaultModel }
    }

    fun setModel(provider: LlmProvider, model: String) = synchronized(lock) {
        prefs?.edit()?.putString(modelKey(provider), model.trim())?.commit()
    }

    fun config(): LlmConfig {
        val provider = provider()
        return LlmConfig(provider, apiKey().trim(), model(provider))
    }

    fun ttsEnabled(): Boolean = synchronized(lock) { prefs?.getBoolean(KEY_TTS, true) ?: true }

    fun setTtsEnabled(value: Boolean) = synchronized(lock) {
        prefs?.edit()?.putBoolean(KEY_TTS, value)?.commit()
    }

    fun undoEnabled(): Boolean = synchronized(lock) { prefs?.getBoolean(KEY_UNDO, true) ?: true }

    fun setUndoEnabled(value: Boolean) = synchronized(lock) {
        prefs?.edit()?.putBoolean(KEY_UNDO, value)?.commit()
    }

    fun notifyEnabled(): Boolean = synchronized(lock) { prefs?.getBoolean(KEY_NOTIFY, false) ?: false }

    fun setNotifyEnabled(value: Boolean) = synchronized(lock) {
        prefs?.edit()?.putBoolean(KEY_NOTIFY, value)?.commit()
    }

    fun onboardingDone(): Boolean = synchronized(lock) { prefs?.getBoolean(KEY_ONBOARD, false) ?: false }

    fun setOnboardingDone(value: Boolean) = synchronized(lock) {
        prefs?.edit()?.putBoolean(KEY_ONBOARD, value)?.commit()
    }

    fun telegramApiId(): String = synchronized(lock) { prefs?.getString(KEY_TG_ID, "").orEmpty() }

    fun telegramApiHash(): String = synchronized(lock) { prefs?.getString(KEY_TG_HASH, "").orEmpty() }

    fun telegramPhone(): String = synchronized(lock) { prefs?.getString(KEY_TG_PHONE, "").orEmpty() }

    fun setTelegramPrep(apiId: String, apiHash: String, phone: String): Boolean = synchronized(lock) {
        val p = prefs ?: return false
        p.edit()
            .putString(KEY_TG_ID, apiId.trim())
            .putString(KEY_TG_HASH, apiHash.trim())
            .putString(KEY_TG_PHONE, phone.trim())
            .commit()
    }

    fun elevenKey(): String = synchronized(lock) { prefs?.getString(KEY_ELEVEN, "").orEmpty() }

    fun hasEleven(): Boolean = elevenKey().isNotBlank()

    /** Секреты v6.0 (Groq, OpenRouter, HuggingFace, Suno/Udio): те же EncryptedSharedPreferences. */
    fun secret(name: String): String = synchronized(lock) { prefs?.getString("v6_$name", "").orEmpty() }

    fun setSecret(name: String, value: String): Boolean = synchronized(lock) {
        val p = prefs ?: return false
        p.edit().putString("v6_$name", value.trim()).commit()
    }

    fun setElevenKey(value: String): Boolean = synchronized(lock) {
        val p = prefs ?: return false
        p.edit().putString(KEY_ELEVEN, value.trim()).commit()
    }

    fun imageKey(): String = synchronized(lock) { prefs?.getString(KEY_IMAGE, "").orEmpty() }

    fun hasImageKey(): Boolean = imageKey().isNotBlank()

    fun vaultJson(): String = synchronized(lock) { prefs?.getString("vault", "[]").orEmpty().ifBlank { "[]" } }

    fun setVaultJson(value: String): Boolean = synchronized(lock) {
        val p = prefs ?: return false
        p.edit().putString("vault", value).commit()
    }

    fun githubToken(): String = synchronized(lock) { prefs?.getString("github_token", "").orEmpty() }

    fun setGithubToken(value: String): Boolean = synchronized(lock) {
        val p = prefs ?: return false
        p.edit().putString("github_token", value.trim()).commit()
    }

    fun setImageKey(value: String): Boolean = synchronized(lock) {
        val p = prefs ?: return false
        p.edit().putString(KEY_IMAGE, value.trim()).commit()
    }

    private fun modelKey(provider: LlmProvider) = "model_" + provider.id

    private companion object {
        const val KEY_API = "api_key"
        const val KEY_PROVIDER = "provider"
        const val KEY_TTS = "tts_enabled"
        const val KEY_UNDO = "undo_enabled"
        const val KEY_NOTIFY = "notify_enabled"
        const val KEY_ONBOARD = "onboarding_done"
        const val KEY_TG_ID = "tg_api_id"
        const val KEY_TG_HASH = "tg_api_hash"
        const val KEY_TG_PHONE = "tg_phone"
        const val KEY_ELEVEN = "eleven_key"
        const val KEY_IMAGE = "image_key"
    }
}
