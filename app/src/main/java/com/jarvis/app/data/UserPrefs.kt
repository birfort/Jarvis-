package com.jarvis.app.data

import android.content.Context
import com.jarvis.app.model.AliasEntry
import org.json.JSONArray
import org.json.JSONObject

/**
 * Несекретные настройки. Ключи ИИ сюда не пишутся — только в [SecureStore].
 */
class UserPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("jarvis_user", Context.MODE_PRIVATE)

    init {
        migrateVoice1140()
    }

    /** Однократно заменяет старые заводские темп и высоту; выставленные вручную значения не трогает. */
    private fun migrateVoice1140() {
        if (prefs.getBoolean("prefs_voice_migrated_1140", false)) return
        val e = prefs.edit().putBoolean("prefs_voice_migrated_1140", true)
        if (prefs.contains("rate") || prefs.contains("pitch")) {
            val r = prefs.getFloat("rate", 0.92f)
            val p = prefs.getFloat("pitch", 0.86f)
            fun same(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.001f
            // 0.96/0.98 записывала прошлая версия при первом запуске, это тоже не выбор человека
            if ((same(r, 0.92f) && same(p, 0.86f)) || (same(r, 0.96f) && same(p, 0.98f))) {
                e.putFloat("rate", 1.06f).putFloat("pitch", 1.0f)
            }
        }
        e.apply()
    }

    fun themeId(): String = prefs.getString(K_THEME, "arc") ?: "arc"
    fun setThemeId(value: String) = prefs.edit().putString(K_THEME, value).apply()

    fun accentArgb(): Int = prefs.getInt(K_ACCENT, 0)
    fun setAccentArgb(value: Int) = prefs.edit().putInt(K_ACCENT, value).apply()

    fun animMode(): String = prefs.getString(K_ANIM, "full") ?: "full"
    fun setAnimMode(value: String) = prefs.edit().putString(K_ANIM, value).apply()

    fun fontScale(): Float = prefs.getFloat(K_FONT, 1f)
    fun setFontScale(value: Float) = prefs.edit().putFloat(K_FONT, value.coerceIn(0.85f, 1.35f)).apply()

    fun density(): String = prefs.getString(K_DENSITY, "normal") ?: "normal"
    fun setDensity(value: String) = prefs.edit().putString(K_DENSITY, value).apply()

    fun voicePreset(): String = prefs.getString(K_PRESET, "birfort") ?: "birfort"
    fun setVoicePreset(value: String) = prefs.edit().putString(K_PRESET, value).apply()

    fun speechRate(): Float = prefs.getFloat(K_RATE, 1.06f)
    fun setSpeechRate(value: Float) = prefs.edit().putFloat(K_RATE, value.coerceIn(0.5f, 1.6f)).apply()

    fun pitch(): Float = prefs.getFloat(K_PITCH, 1.0f)
    fun setPitch(value: Float) = prefs.edit().putFloat(K_PITCH, value.coerceIn(0.5f, 1.8f)).apply()

    fun voiceName(): String = prefs.getString(K_VOICE, "") ?: ""
    fun setVoiceName(value: String) = prefs.edit().putString(K_VOICE, value).apply()

    fun soundTheme(): String = prefs.getString(K_SOUND, "scifi") ?: "scifi"
    fun setSoundTheme(value: String) = prefs.edit().putString(K_SOUND, value).apply()

    fun effectVolume(): Float = prefs.getFloat(K_FX, 0.55f)
    fun setEffectVolume(value: Float) = prefs.edit().putFloat(K_FX, value.coerceIn(0f, 1f)).apply()

    fun vibration(): Boolean = prefs.getBoolean(K_VIBE, true)
    fun setVibration(value: Boolean) = prefs.edit().putBoolean(K_VIBE, value).apply()

    fun customSound(event: String): String = prefs.getString("snd_$event", "") ?: ""
    fun setCustomSound(event: String, uri: String) = prefs.edit().putString("snd_$event", uri).apply()

    fun brevity(): String = prefs.getString(K_BRIEF, "normal") ?: "normal"
    fun setBrevity(value: String) = prefs.edit().putString(K_BRIEF, value).apply()

    fun addressMode(): String = prefs.getString(K_ADDR, "neutral") ?: "neutral"
    fun setAddressMode(value: String) = prefs.edit().putString(K_ADDR, value).apply()

    fun userName(): String = prefs.getString(K_NAME, "") ?: ""
    fun setUserName(value: String) = prefs.edit().putString(K_NAME, value.trim()).apply()

    fun greeting(): String = prefs.getString(K_HELLO, "") ?: ""
    fun setGreeting(value: String) = prefs.edit().putString(K_HELLO, value.trim()).apply()

    fun dialogMode(): Boolean = prefs.getBoolean(K_DIALOG, true)
    fun setDialogMode(value: Boolean) = prefs.edit().putBoolean(K_DIALOG, value).apply()

    fun wakeSensitivity(): Float = prefs.getFloat(K_SENS, 0.5f)
    fun setWakeSensitivity(value: Float) = prefs.edit().putFloat(K_SENS, value.coerceIn(0f, 1f)).apply()

    fun personalWakes(): Set<String> {
        return prefs.getStringSet(K_WAKES, emptySet()).orEmpty()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun setPersonalWakes(values: Set<String>) {
        prefs.edit().putStringSet(K_WAKES, values.map { it.trim() }.filter { it.isNotEmpty() }.toSet()).apply()
    }

    fun falseWakes(): Int = prefs.getInt(K_FALSE, 0)
    fun setFalseWakes(value: Int) = prefs.edit().putInt(K_FALSE, value.coerceAtLeast(0)).apply()

    fun undoSeconds(): Int = prefs.getInt(K_UNDO_SEC, 3).coerceIn(0, 10)
    fun setUndoSeconds(value: Int) = prefs.edit().putInt(K_UNDO_SEC, value.coerceIn(0, 10)).apply()

    fun allowReadMessages(): Boolean = prefs.getBoolean(K_READ_MSG, false)
    fun setAllowReadMessages(value: Boolean) = prefs.edit().putBoolean(K_READ_MSG, value).apply()

    fun orbStyle(): String = prefs.getString("orb_style", "hex") ?: "hex"
    fun orbPixel(): String = prefs.getString("orb_pixel", "normal") ?: "normal"
    fun setOrbPixel(value: String) = prefs.edit().putString("orb_pixel", value).apply()
    fun setOrbStyle(value: String) = prefs.edit().putString("orb_style", value).apply()

    fun surfaceStyle(): String = prefs.getString("surface", "glass") ?: "glass"
    fun setSurfaceStyle(value: String) {
        val safe = if (value == "solid" || value == "neon") value else "glass"
        prefs.edit().putString("surface", safe).apply()
    }

    fun colorFlow(): String = prefs.getString("color_flow", "gradient") ?: "gradient"
    fun setColorFlow(value: String) {
        val safe = if (value == "accent" || value == "rainbow" || value == "load") value else "gradient"
        prefs.edit().putString("color_flow", safe).apply()
    }

    fun lookMigrated(): Boolean = prefs.getBoolean("look_19", false)
    fun setLookMigrated() = prefs.edit().putBoolean("look_19", true).apply()

    fun ambient(): String = prefs.getString("ambient", "live") ?: "live"
    fun setAmbient(value: String) = prefs.edit().putString("ambient", value).apply()
    fun fps(): Int = prefs.getInt("fps", 60).coerceIn(20, 120)
    fun setFps(value: Int) = prefs.edit().putInt("fps", value).apply()
    fun haptics(): Boolean = prefs.getBoolean("haptics", true)
    fun setHaptics(value: Boolean) = prefs.edit().putBoolean("haptics", value).apply()
    fun voiceEngine(): String = prefs.getString("voice_engine", "auto") ?: "auto"
    fun setVoiceEngine(value: String) = prefs.edit().putString("voice_engine", value).apply()
    fun gemVoice(): String = prefs.getString("gem_voice", "Charon") ?: "Charon"
    fun setGemVoice(value: String) = prefs.edit().putString("gem_voice", value).apply()
    fun gemModel(): String = prefs.getString("gem_model", "gemini-3.1-flash-tts-preview") ?: "gemini-3.1-flash-tts-preview"
    fun setGemModel(value: String) = prefs.edit().putString("gem_model", value).apply()
    fun gemStyle(): String = prefs.getString("gem_style", "calm") ?: "calm"
    fun setGemStyle(value: String) = prefs.edit().putString("gem_style", value).apply()

    fun keepAwake(): Boolean = prefs.getBoolean("keep_awake", true)
    fun setKeepAwake(value: Boolean) = prefs.edit().putBoolean("keep_awake", value).apply()

    fun ghOwner(): String = prefs.getString("gh_owner", "") ?: ""
    fun setGhOwner(value: String) = prefs.edit().putString("gh_owner", value.trim()).apply()
    fun ghRepo(): String = prefs.getString("gh_repo", "birfort-sites") ?: "birfort-sites"
    fun setGhRepo(value: String) = prefs.edit().putString("gh_repo", value.trim()).apply()

    fun chatSize(): String = prefs.getString("chat_size", "normal") ?: "normal"
    fun setChatSize(value: String) = prefs.edit().putString("chat_size", value).apply()
    fun chatScale(): Float = when (chatSize()) {
        "small" -> 0.9f
        "big" -> 1.15f
        else -> 1f
    }
    fun siteQuality(): String = prefs.getString("site_quality", "best") ?: "best"
    fun setSiteQuality(value: String) = prefs.edit().putString("site_quality", value).apply()
    fun siteStyle(): String = prefs.getString("site_style", "") ?: ""
    fun setSiteStyle(value: String) = prefs.edit().putString("site_style", value).apply()
    fun musicModel(): String = prefs.getString("music_model", "lyria-3-pro-preview") ?: "lyria-3-pro-preview"
    fun setMusicModel(value: String) = prefs.edit().putString("music_model", value).apply()
    fun musicMinutes(): Int = prefs.getInt("music_minutes", 2).coerceIn(1, 3)
    fun setMusicMinutes(value: Int) = prefs.edit().putInt("music_minutes", value.coerceIn(1, 3)).apply()
    fun musicVocal(): String = prefs.getString("music_vocal", "ru") ?: "ru"
    fun setMusicVocal(value: String) = prefs.edit().putString("music_vocal", value).apply()

    fun rawString(key: String, def: String): String = prefs.getString(key, def) ?: def
    fun setRawString(key: String, value: String) = prefs.edit().putString(key, value).apply()

    /** v8.0: все строковые настройки с префиксом (для резервной копии). */
    fun rawStringsWithPrefix(prefix: String): Map<String, String> =
        prefs.all.entries.filter { it.key.startsWith(prefix) && it.value is String }.associate { it.key to (it.value as String) }

    fun removeRaw(key: String) = prefs.edit().remove(key).apply()
    fun dialogSeconds(): Int = prefs.getInt("dialog_seconds", 15).coerceIn(6, 40)
    fun setDialogSeconds(value: Int) = prefs.edit().putInt("dialog_seconds", value.coerceIn(6, 40)).apply()

    fun tgClient(): String = prefs.getString("tg_client", "") ?: ""
    fun setTgClient(value: String) = prefs.edit().putString("tg_client", value).apply()

    fun skipSendConfirm(): Boolean = prefs.getBoolean(K_SKIP_CONFIRM, false)
    fun setSkipSendConfirm(value: Boolean) = prefs.edit().putBoolean(K_SKIP_CONFIRM, value).apply()

    fun maxAgentSteps(): Int = prefs.getInt(K_STEPS, 30).coerceIn(4, 60)
    fun setMaxAgentSteps(value: Int) = prefs.edit().putInt(K_STEPS, value.coerceIn(4, 60)).apply()

    fun economy(): Boolean = prefs.getBoolean(K_ECO, false)
    fun setEconomy(value: Boolean) = prefs.edit().putBoolean(K_ECO, value).apply()

    fun subtitles(): Boolean = prefs.getBoolean(K_SUB, true)
    fun setSubtitles(value: Boolean) = prefs.edit().putBoolean(K_SUB, value).apply()

    fun seenVersion(): Int = prefs.getInt(K_SEEN, 0)
    fun setSeenVersion(value: Int) = prefs.edit().putInt(K_SEEN, value).apply()

    fun sessionRequests(): Int = prefs.getInt(K_REQ, 0)
    fun setSessionRequests(value: Int) = prefs.edit().putInt(K_REQ, value.coerceAtLeast(0)).apply()

    fun aliases(): List<AliasEntry> {
        val raw = prefs.getString(K_ALIAS, "") ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val kind = o.optString("kind")
                    val alias = o.optString("alias")
                    val value = o.optString("value")
                    if (kind.isNotBlank() && alias.isNotBlank() && value.isNotBlank()) {
                        add(AliasEntry(kind, alias, value))
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun setAliases(items: List<AliasEntry>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("kind", it.kind).put("alias", it.alias).put("value", it.value))
        }
        prefs.edit().putString(K_ALIAS, arr.toString()).apply()
    }

    fun elevenVoice(): String = prefs.getString(K_ELEVEN_VOICE, "") ?: ""
    fun setElevenVoice(value: String) = prefs.edit().putString(K_ELEVEN_VOICE, value.trim()).apply()

    fun brainMode(): String = prefs.getString(K_BRAIN, "auto") ?: "auto"
    fun setBrainMode(value: String) {
        val safe = if (value == "chat" || value == "commands") value else "auto"
        prefs.edit().putString(K_BRAIN, safe).apply()
    }

    fun persona(): String = prefs.getString(K_PERSONA, "") ?: ""
    fun setPersona(value: String) = prefs.edit().putString(K_PERSONA, value.take(2000)).apply()

    fun imageProvider(): String = if (prefs.getString(K_IMG_PROV, "gemini") == "grok") "grok" else "gemini"
    fun setImageProvider(value: String) = prefs.edit().putString(K_IMG_PROV, if (value == "grok") "grok" else "gemini").apply()

    fun imageModel(): String = prefs.getString(K_IMG_MODEL, "") ?: ""
    fun setImageModel(value: String) = prefs.edit().putString(K_IMG_MODEL, value.trim()).apply()

    fun enhancePrompt(): Boolean = prefs.getBoolean(K_ENHANCE, true)
    fun setEnhancePrompt(value: Boolean) = prefs.edit().putBoolean(K_ENHANCE, value).apply()

    fun resetAll() {
        prefs.edit().clear().apply()
    }

    fun blockedExtra(): Set<String> = prefs.getStringSet(K_BLOCK, emptySet()).orEmpty()
    fun setBlockedExtra(values: Set<String>) = prefs.edit().putStringSet(K_BLOCK, values).apply()

    fun exportJson(): String {
        val o = JSONObject()
        o.put("version", 2)
        o.put("theme", themeId())
        o.put("accent", accentArgb())
        o.put("anim", animMode())
        o.put("font", fontScale().toDouble())
        o.put("density", density())
        o.put("preset", voicePreset())
        o.put("rate", speechRate().toDouble())
        o.put("pitch", pitch().toDouble())
        o.put("voice", voiceName())
        o.put("sound", soundTheme())
        o.put("fx", effectVolume().toDouble())
        o.put("vibe", vibration())
        o.put("brief", brevity())
        o.put("address", addressMode())
        o.put("name", userName())
        o.put("greeting", greeting())
        o.put("dialog", dialogMode())
        o.put("sens", wakeSensitivity().toDouble())
        o.put("wakes", JSONArray(personalWakes().toList()))
        o.put("undoSec", undoSeconds())
        o.put("readMsg", allowReadMessages())
        o.put("skipConfirm", skipSendConfirm())
        o.put("steps", maxAgentSteps())
        o.put("economy", economy())
        o.put("subtitles", subtitles())
        o.put("aliases", JSONArray(aliases().map {
            JSONObject().put("kind", it.kind).put("alias", it.alias).put("value", it.value)
        }))
        o.put("blocked", JSONArray(blockedExtra().toList()))
        o.put("brain", brainMode())
        o.put("persona", persona())
        o.put("imageProvider", imageProvider())
        o.put("imageModel", imageModel())
        o.put("enhance", enhancePrompt())
        return o.toString(2)
    }

    fun importJson(raw: String): String {
        val o = JSONObject(raw)
        if (o.has("theme")) setThemeId(o.getString("theme"))
        if (o.has("accent")) setAccentArgb(o.getInt("accent"))
        if (o.has("anim")) setAnimMode(o.getString("anim"))
        if (o.has("font")) setFontScale(o.getDouble("font").toFloat())
        if (o.has("density")) setDensity(o.getString("density"))
        if (o.has("preset")) setVoicePreset(o.getString("preset"))
        if (o.has("rate")) setSpeechRate(o.getDouble("rate").toFloat())
        if (o.has("pitch")) setPitch(o.getDouble("pitch").toFloat())
        if (o.has("voice")) setVoiceName(o.getString("voice"))
        if (o.has("sound")) setSoundTheme(o.getString("sound"))
        if (o.has("fx")) setEffectVolume(o.getDouble("fx").toFloat())
        if (o.has("vibe")) setVibration(o.getBoolean("vibe"))
        if (o.has("brief")) setBrevity(o.getString("brief"))
        if (o.has("address")) setAddressMode(o.getString("address"))
        if (o.has("name")) setUserName(o.getString("name"))
        if (o.has("greeting")) setGreeting(o.getString("greeting"))
        if (o.has("dialog")) setDialogMode(o.getBoolean("dialog"))
        if (o.has("sens")) setWakeSensitivity(o.getDouble("sens").toFloat())
        if (o.has("wakes")) {
            val arr = o.getJSONArray("wakes")
            setPersonalWakes(buildSet { for (i in 0 until arr.length()) add(arr.getString(i)) })
        }
        if (o.has("undoSec")) setUndoSeconds(o.getInt("undoSec"))
        if (o.has("readMsg")) setAllowReadMessages(o.getBoolean("readMsg"))
        if (o.has("skipConfirm")) setSkipSendConfirm(o.getBoolean("skipConfirm"))
        if (o.has("steps")) setMaxAgentSteps(o.getInt("steps"))
        if (o.has("economy")) setEconomy(o.getBoolean("economy"))
        if (o.has("subtitles")) setSubtitles(o.getBoolean("subtitles"))
        if (o.has("aliases")) {
            val arr = o.getJSONArray("aliases")
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val a = arr.getJSONObject(i)
                    add(AliasEntry(a.getString("kind"), a.getString("alias"), a.getString("value")))
                }
            }
            setAliases(list)
        }
        if (o.has("blocked")) {
            val arr = o.getJSONArray("blocked")
            setBlockedExtra(buildSet { for (i in 0 until arr.length()) add(arr.getString(i)) })
        }
        if (o.has("brain")) setBrainMode(o.getString("brain"))
        if (o.has("persona")) setPersona(o.getString("persona"))
        if (o.has("imageProvider")) setImageProvider(o.getString("imageProvider"))
        if (o.has("imageModel")) setImageModel(o.getString("imageModel"))
        if (o.has("enhance")) setEnhancePrompt(o.getBoolean("enhance"))
        return "Настройки импортированы. Ключи ИИ в файле не хранятся и не менялись."
    }

    private companion object {
        const val K_THEME = "theme"
        const val K_ACCENT = "accent"
        const val K_ANIM = "anim"
        const val K_FONT = "font"
        const val K_DENSITY = "density"
        const val K_PRESET = "preset"
        const val K_RATE = "rate"
        const val K_PITCH = "pitch"
        const val K_VOICE = "voice"
        const val K_SOUND = "sound"
        const val K_FX = "fx"
        const val K_VIBE = "vibe"
        const val K_BRIEF = "brief"
        const val K_ADDR = "address"
        const val K_NAME = "name"
        const val K_HELLO = "hello"
        const val K_DIALOG = "dialog"
        const val K_SENS = "sens"
        const val K_WAKES = "wakes"
        const val K_FALSE = "false_wakes"
        const val K_UNDO_SEC = "undo_sec"
        const val K_READ_MSG = "read_msg"
        const val K_SKIP_CONFIRM = "skip_confirm"
        const val K_STEPS = "steps"
        const val K_ECO = "economy"
        const val K_SUB = "subtitles"
        const val K_SEEN = "seen_version"
        const val K_REQ = "session_requests"
        const val K_ALIAS = "aliases"
        const val K_BLOCK = "blocked_extra"
        const val K_ELEVEN_VOICE = "eleven_voice"
        const val K_BRAIN = "brain_mode"
        const val K_PERSONA = "persona"
        const val K_IMG_PROV = "image_provider"
        const val K_IMG_MODEL = "image_model"
        const val K_ENHANCE = "enhance_prompt"
    }
}
