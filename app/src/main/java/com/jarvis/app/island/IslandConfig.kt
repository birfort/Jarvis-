package com.jarvis.app.island

import android.content.Context

/**
 * Все настройки острова. Значения лежат в одной карте: числа как Float, переключатели как Boolean,
 * варианты как String, цвет как Int. Окно острова пересоздаётся после каждого изменения,
 * поэтому отрисовка читает значения один раз при создании.
 */
object IslandPrefs {
    val defaults: Map<String, Any> = mapOf(
        // вид капсулы
        "scale" to 1.0f, "restW" to 215f, "corner" to 28f, "offY" to 0f, "offX" to 0f,
        "bgAlpha" to 0.95f, "borderW" to 1f, "glowI" to 100f,
        "customColorOn" to false, "customColor" to 0xFF3EE0FF.toInt(),
        // волна и физика
        "waveStyle" to "dots", "spectrum" to true, "waveSens" to 1f, "animSpeed" to 1f,
        "physics" to true, "spring" to "bouncy", "fps" to "auto",
        "idleShow" to true, "autoHideOn" to false, "autoHideSec" to 15f,
        // жесты
        "dbl" to "rec", "long" to "xray", "swipeH" to true, "swipeUp" to true,
        // музыка
        "autoColor" to true, "colorSat" to 1f, "lyricMode" to "three", "miniCover" to true,
        // что играет
        "idSec" to 5f, "auddKey" to "", "idLyrics" to true,
        // пробив
        "lkAuto" to true, "lkPhone" to true, "lkIp" to true, "lkUser" to true, "lkPing" to true, "lkHide" to 12f,
        // буфер и X-Ray
        "clipLinks" to true, "clipFix" to true, "xrayFmt" to "gist",
        // ИИ-ответы
        "aiReply" to true, "aiStyle" to "lively", "aiCount" to 3f, "msgSec" to 8f,
        // GitHub, доставка, батарея
        "ghOn" to false, "ghRepo" to "birfort/Jarvis", "trackers" to true, "battery" to true, "batTh" to 15f,
        // режим в дороге
        "roadManual" to false, "roadAuto" to false, "roadTh" to 60f, "roadReply" to true,
        "roadKind" to "template", "roadTemplate" to "За рулём, отвечу позже.", "roadSend" to "timer5",
        // 4.5: отклик, эффекты, окно
        "hapOn" to true, "hapStyle" to "click", "sfx" to false,
        "spectrumRing" to true, "bassPulse" to true, "aura" to true,
        "landscape" to "alpha", "winLegacy" to false, "swipeDown" to true,
        // звонки и будильник
        "callIsland" to true, "autoSpeaker" to false, "callSwap" to false,
        "alarmIsland" to true, "alarmGuard" to "button", "sunrise" to true,
        // трек и буфер
        "idSave" to true, "clipN" to 15f, "clipAny" to false, "clipQr" to true, "pocket" to false,
        // 4.6
        "airMode" to "banner", "edgeWave" to true, "tapFx" to true, "belowCutout" to false, "touchZone" to 24f,
        // 4.7
        "screenGlow" to true, "beatTh" to 1.35f,
        // 5.0
        "thinFs" to true, "imeCollapse" to true, "vocalSync" to true,
        "quickTiles" to "track,clip,dnd,launch,road,timer5", "quickApp" to "",
        // 5.1
        "videoTrans" to true,
        // 5.5
        "voiceWave" to true, "clipTranslate" to true, "edgePulse" to true,
        "glitch" to true, "idleCore" to false, "whisper" to true, "teletype" to true, "vinyl" to true, "otp" to true,
        // 7.0: неоновая рамка экрана
        "glowCall" to true, "glowStyleNotify" to "rainbow", "glowStyleCall" to "eq",
        "glowThick" to 2.5f, "glowSpeed" to 1f, "glowVoice" to 1f,
        "glowVoiceReact" to true, "glowFallback" to true,
        // 8.0: пресеты, умный буфер, голос
        "stealth" to false, "blockPopups" to false, "aiPause" to false, "roadRead" to false, "bigBtn" to false,
        "clipSmart" to true, "swipeDownAct" to "smart"
    )

    @Volatile private var map: Map<String, Any> = emptyMap()
    @Volatile private var off: Set<String> = emptySet()
    @Volatile private var loaded = false

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("birfort_island", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = sp(ctx)
        val m = HashMap<String, Any>()
        for ((k, v) in p.all) if (v != null && defaults.containsKey(k)) m[k] = v
        map = m
        off = p.getStringSet("off_modules", emptySet())?.toSet().orEmpty()
        loaded = true
    }

    fun ensureLoaded(ctx: Context) {
        if (!loaded) load(ctx)
    }

    // неизвестный ключ никогда не роняет приложение: берётся нейтральное значение
    fun f(k: String): Float = (map[k] as? Number)?.toFloat() ?: (defaults[k] as? Number)?.toFloat() ?: 0f
    fun i(k: String): Int =
        if (k == "customColor") ((map[k] as? Number)?.toInt() ?: (defaults[k] as? Int) ?: 0) else f(k).toInt()
    fun b(k: String): Boolean = (map[k] as? Boolean) ?: (defaults[k] as? Boolean) ?: false
    fun s(k: String): String = (map[k] as? String) ?: (defaults[k] as? String).orEmpty()

    // удобные алиасы для старого кода
    val scale: Float get() = f("scale")
    val topOffsetDp: Float get() = f("offY")
    val bgAlpha: Float get() = f("bgAlpha")
    val msgSeconds: Int get() = i("msgSec")

    fun enabled(ctx: Context): Boolean = sp(ctx).getBoolean("enabled", true)
    fun setEnabled(ctx: Context, value: Boolean) = sp(ctx).edit().putBoolean("enabled", value).apply()

    fun set(ctx: Context, key: String, value: Any, refresh: Boolean = true) {
        setAll(ctx, mapOf(key to value), refresh)
    }

    fun setAll(ctx: Context, values: Map<String, Any>, refresh: Boolean = true) {
        ensureLoaded(ctx)
        val e = sp(ctx).edit()
        val next = HashMap(map)
        for ((k, v) in values) {
            if (!defaults.containsKey(k)) continue
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is String -> e.putString(k, v)
                is Int -> e.putInt(k, v)
                is Number -> e.putFloat(k, v.toFloat())
            }
            next[k] = v
        }
        e.apply()
        map = next
        if (refresh) IslandHost.refresh()
    }

    fun module(key: String): Boolean = key !in off

    /** Короткий JSON-код с изменёнными настройками для обмена через буфер. */
    fun exportJson(): String {
        val o = org.json.JSONObject()
        for ((k, v) in map) o.put(k, v)
        o.put("off", org.json.JSONArray(off.toList()))
        o.put("v", 45)
        return o.toString()
    }

    fun importJson(ctx: Context, json: String): Boolean = try {
        val o = org.json.JSONObject(json.trim())
        val vals = HashMap<String, Any>()
        for (k in defaults.keys) {
            if (!o.has(k)) continue
            val raw = o.get(k)
            vals[k] = when (defaults[k]) {
                is Boolean -> raw as Boolean
                is String -> raw.toString()
                is Int -> (raw as Number).toInt()
                else -> (raw as Number).toFloat()
            }
        }
        setAll(ctx, vals, false)
        val arr = o.optJSONArray("off")
        val offNew = HashSet<String>()
        if (arr != null) for (i in 0 until arr.length()) offNew += arr.getString(i)
        sp(ctx).edit().putStringSet("off_modules", offNew).apply()
        off = offNew
        IslandHost.refresh()
        true
    } catch (_: Exception) {
        false
    }

    fun setModule(ctx: Context, key: String, on: Boolean) {
        ensureLoaded(ctx)
        val next = if (on) off - key else off + key
        sp(ctx).edit().putStringSet("off_modules", next).apply()
        off = next
        IslandHost.refresh()
    }

    fun reset(ctx: Context) {
        val e = sp(ctx).edit()
        for (k in defaults.keys) e.remove(k)
        e.remove("off_modules").apply()
        load(ctx)
        IslandHost.refresh()
    }

    /** Готовые пресеты стиля. Функции не трогают, кроме пресета «Максимум функций». */
    fun preset(name: String): Map<String, Any> = when (name) {
        "micro" -> mapOf(
            "scale" to 0.8f, "restW" to 180f, "corner" to 20f, "glowI" to 0f, "borderW" to 1f,
            "waveStyle" to "dots", "animSpeed" to 0.7f, "physics" to false, "spring" to "soft",
            "fps" to "eco30", "autoColor" to false, "spectrum" to false, "customColorOn" to false
        )
        "cyber" -> mapOf(
            "scale" to 1.0f, "restW" to 225f, "corner" to 28f, "glowI" to 100f, "borderW" to 2f,
            "bgAlpha" to 0.92f, "waveStyle" to "sine", "animSpeed" to 1.2f, "physics" to true,
            "spring" to "bouncy", "fps" to "auto", "autoColor" to true, "spectrum" to true,
            "customColorOn" to false
        )
        "mono" -> mapOf(
            "scale" to 0.9f, "restW" to 200f, "corner" to 24f, "glowI" to 15f, "borderW" to 1f,
            "bgAlpha" to 1.0f, "waveStyle" to "bars", "animSpeed" to 0.9f, "physics" to false,
            "spring" to "soft", "autoColor" to false, "customColorOn" to true,
            "customColor" to 0xFFE8E8E8.toInt()
        )
        "max" -> mapOf(
            "scale" to 1.0f, "restW" to 230f, "corner" to 28f, "glowI" to 100f, "borderW" to 2f,
            "waveStyle" to "sine", "physics" to true, "spring" to "bouncy", "autoColor" to true,
            "spectrum" to true, "lkAuto" to true, "lkPhone" to true, "lkIp" to true, "lkUser" to true,
            "lkPing" to true, "clipLinks" to true, "clipFix" to true, "aiReply" to true,
            "trackers" to true, "battery" to true, "ghOn" to true, "idLyrics" to true, "lyricMode" to "three"
        )
        "camCenter" -> mapOf("offX" to 0f, "offY" to 0f, "restW" to 215f, "corner" to 28f, "scale" to 1.0f)
        "camLeft" -> mapOf("offX" to -120f, "offY" to 0f, "restW" to 190f, "corner" to 26f, "scale" to 1.0f)
        "drop" -> mapOf("offX" to 0f, "restW" to 130f, "corner" to 32f, "scale" to 0.9f)
        else -> emptyMap()
    }

    /** Которому переключателю принадлежит вид карточки. Подтверждение шагов агента отключить нельзя. */
    fun kindAllowed(kind: Kind): Boolean = !com.jarvis.app.v8.PopupGate.blocked(kind) && kindAllowedByModule(kind)

    private fun kindAllowedByModule(kind: Kind): Boolean = when (kind) {
        Kind.MUSIC -> module("music")
        Kind.CALL -> module("calls")
        Kind.MESSAGE -> module("messages")
        Kind.TIMER, Kind.RECORD, Kind.DOWNLOAD -> module("system")
        Kind.CHARGE, Kind.BLUETOOTH -> module("charge_bt")
        Kind.VOICE -> module("voice")
        Kind.ANSWER -> module("answer")
        Kind.SITE_PROGRESS, Kind.SITE_READY -> module("site")
        Kind.BATTERY -> b("battery")
        Kind.IDLE -> b("idleCore")
        Kind.OTP -> b("otp")
        Kind.PULSE -> b("edgePulse")
        Kind.ALARM -> b("alarmIsland")
        Kind.NEXT_ALARM -> b("sunrise")
        Kind.CALL_ACTIVE -> module("calls")
        Kind.TRACKER -> b("trackers")
        Kind.BUILD -> b("ghOn")
        else -> true
    }
}
