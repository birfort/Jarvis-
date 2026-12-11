package com.jarvis.app.ui.dotify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Параметры звука плеера. eq — 6 полос (60, 150, 400, 1k, 2.4k, 15k) в дБ −12..+12. */
data class SoundSettings(
    val speed: Float = 1.0f,
    val eq: List<Int> = List(6) { 0 },
    /** 0 — обычный, 1 — 8D, 2 — 16D */
    val space: Int = 0,
    /** 0..100 */
    val reverb: Int = 0
) {
    /** Активен ли хотя бы один нестандартный звуковой параметр. */
    val isActive: Boolean
        get() = abs(speed - 1.0f) > 0.001f ||
            space != 0 ||
            reverb > 0 ||
            eq.any { it != 0 }

    fun toJson(): JSONObject = JSONObject()
        .put("speed", speed.toDouble())
        .put("eq", JSONArray(eq))
        .put("space", space)
        .put("reverb", reverb)

    companion object {
        fun fromJson(o: JSONObject?): SoundSettings {
            if (o == null) return SoundSettings()
            val arr = o.optJSONArray("eq")
            val eq = List(6) { i -> (arr?.optInt(i, 0) ?: 0).coerceIn(-12, 12) }
            return SoundSettings(
                speed = o.optDouble("speed", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                eq = eq,
                space = o.optInt("space", 0).coerceIn(0, 2),
                reverb = o.optInt("reverb", 0).coerceIn(0, 100)
            )
        }
    }
}

/**
 * Реальная обработка звука через Android AudioFX (Equalizer, PresetReverb, Virtualizer, LoudnessEnhancer, BassBoost).
 * Плеер-источник (Spotify и т.п.) играет в своём процессе, поэтому сессии берём из широковещательных
 * ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION, которые плееры рассылают; плюс глобальный микс (сессия 0).
 * Для режимов 8D и 16D работает фоновый LFO-цикл модуляции Virtualizer, BassBoost и LoudnessEnhancer.
 */
object AudioFxEngine {

    private const val PREFS = "dotify_sound"
    private const val KEY_DEFAULT = "default"
    private const val KEY_PRESETS = "eq_presets"

    private class Chain(
        val eq: Equalizer?,
        val reverb: PresetReverb?,
        val virt: Virtualizer?,
        val loud: LoudnessEnhancer?,
        val bass: BassBoost?
    ) {
        fun release() {
            try { eq?.release() } catch (_: Exception) {}
            try { reverb?.release() } catch (_: Exception) {}
            try { virt?.release() } catch (_: Exception) {}
            try { loud?.release() } catch (_: Exception) {}
            try { bass?.release() } catch (_: Exception) {}
        }
    }

    private val lock = Any()
    private val chains = HashMap<Int, Chain>()
    private val sessions = LinkedHashSet<Int>()
    private var registered = false
    private var appCtx: Context? = null
    private var current = SoundSettings()
    private var lastAppliedSessionsOk = 0
    private var speedWarning: String? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var lfoJob: Job? = null
    private var activeLfoMode: Int = 0

    private val _settingsFlow = MutableStateFlow(SoundSettings())
    /** Реактивный поток текущих параметров звука. */
    val settingsFlow: StateFlow<SoundSettings> = _settingsFlow.asStateFlow()

    private val _status = MutableStateFlow("")
    /** Человекочитаемый статус для шторки звука. */
    val status: StateFlow<String> = _status.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val i = intent ?: return
            val id = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
            if (id <= 0) return
            synchronized(lock) {
                if (i.action == AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION) {
                    sessions.add(id)
                } else {
                    sessions.remove(id)
                    chains.remove(id)?.release()
                }
            }
            if (i.action == AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION) applyInternal()
        }
    }

    fun init(context: Context) {
        synchronized(lock) {
            if (registered) return
            appCtx = context.applicationContext
            try {
                val f = IntentFilter().apply {
                    addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                    addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
                }
                ContextCompat.registerReceiver(appCtx!!, receiver, f, ContextCompat.RECEIVER_EXPORTED)
                registered = true
            } catch (_: Exception) {
            }
        }
        current = loadDefault(context)
        _settingsFlow.value = current
        applyInternal()
    }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ── сохранение ──

    fun loadDefault(c: Context): SoundSettings = try {
        SoundSettings.fromJson(prefs(c).getString(KEY_DEFAULT, null)?.let { JSONObject(it) })
    } catch (_: Exception) { SoundSettings() }

    fun loadForTrack(c: Context, trackKey: String): SoundSettings? = try {
        prefs(c).getString("track:$trackKey", null)?.let { SoundSettings.fromJson(JSONObject(it)) }
    } catch (_: Exception) { null }

    /** «Запомнить»: параметры для текущего трека и как профиль по умолчанию. */
    fun remember(c: Context, trackKey: String, s: SoundSettings) {
        prefs(c).edit()
            .putString(KEY_DEFAULT, s.toJson().toString())
            .apply { if (trackKey.isNotBlank()) putString("track:$trackKey", s.toJson().toString()) }
            .apply()
    }

    fun loadPresets(c: Context): Map<String, List<Int>> {
        val out = LinkedHashMap<String, List<Int>>()
        try {
            val o = JSONObject(prefs(c).getString(KEY_PRESETS, "{}") ?: "{}")
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                val a = o.optJSONArray(k) ?: continue
                out[k] = List(6) { i -> a.optInt(i, 0).coerceIn(-12, 12) }
            }
        } catch (_: Exception) {}
        return out
    }

    fun savePreset(c: Context, name: String, eq: List<Int>) {
        val n = name.trim().take(16)
        if (n.isEmpty()) return
        try {
            val o = JSONObject(prefs(c).getString(KEY_PRESETS, "{}") ?: "{}")
            o.put(n, JSONArray(eq))
            prefs(c).edit().putString(KEY_PRESETS, o.toString()).apply()
        } catch (_: Exception) {}
    }

    // ── применение ──

    fun settings(): SoundSettings = current

    fun apply(s: SoundSettings) {
        current = s
        _settingsFlow.value = s
        if (abs(s.speed - 1.0f) <= 0.001f) {
            speedWarning = null
        }
        applyInternal()
    }

    fun reset() {
        speedWarning = null
        apply(SoundSettings())
    }

    /** Устанавливает или сбрасывает статус поддержки скорости от SystemMediaBridge. */
    fun setSpeedStatus(message: String?) {
        speedWarning = message
        updateStatusLine()
    }

    /** При смене трека: профиль трека, иначе профиль по умолчанию. */
    fun onTrackChanged(c: Context, trackKey: String): SoundSettings {
        val s = loadForTrack(c, trackKey) ?: loadDefault(c)
        apply(s)
        return s
    }

    private fun bandDb(s: SoundSettings, centerHz: Int): Int {
        val freqs = intArrayOf(60, 150, 400, 1000, 2400, 15000)
        var best = 0
        var bd = Double.MAX_VALUE
        for (i in freqs.indices) {
            val d = Math.abs(Math.log(centerHz.toDouble() / freqs[i]))
            if (d < bd) { bd = d; best = i }
        }
        return s.eq[best]
    }

    private fun reverbPreset(pct: Int): Short = when {
        pct <= 0 -> PresetReverb.PRESET_NONE
        pct < 20 -> PresetReverb.PRESET_SMALLROOM
        pct < 40 -> PresetReverb.PRESET_MEDIUMROOM
        pct < 60 -> PresetReverb.PRESET_LARGEROOM
        pct < 80 -> PresetReverb.PRESET_MEDIUMHALL
        else -> PresetReverb.PRESET_LARGEHALL
    }

    private fun updateStatusLine() {
        val warn = speedWarning
        val s = current
        if (!warn.isNullOrBlank() && abs(s.speed - 1.0f) > 0.001f) {
            _status.value = warn
            return
        }
        val ok = lastAppliedSessionsOk
        _status.value = when {
            ok > 0 && s.space == 1 -> "Эффекты применены (8D LFO, сессий: $ok)"
            ok > 0 && s.space == 2 -> "Эффекты применены (16D LFO, сессий: $ok)"
            ok > 0 -> "Эффекты применены (сессий: $ok)"
            else -> "Плеер-источник не отдал аудиосессию — эффекты могут быть не слышны"
        }
    }

    private fun applyInternal() {
        val s = current
        var ok = 0
        synchronized(lock) {
            val targets = LinkedHashSet<Int>(sessions)
            targets.add(0) // глобальный микс (на новых Android может игнорироваться)
            chains.keys.filter { it !in targets }.forEach { chains.remove(it)?.release() }
            for (id in targets) {
                val chain = chains.getOrPut(id) { createChain(id) ?: return@getOrPut Chain(null, null, null, null, null) }
                var worked = false
                try {
                    chain.eq?.let { e ->
                        val range = e.bandLevelRange
                        val lo = range[0].toInt()
                        val hi = range[1].toInt()
                        for (b in 0 until e.numberOfBands) {
                            val center = e.getCenterFreq(b.toShort()) / 1000
                            val mb = (bandDb(s, center) * 100).coerceIn(lo, hi)
                            e.setBandLevel(b.toShort(), mb.toShort())
                        }
                        e.enabled = s.eq.any { it != 0 }
                        worked = true
                    }
                } catch (_: Exception) {}
                try {
                    chain.reverb?.let { r ->
                        r.preset = reverbPreset(s.reverb)
                        r.enabled = s.reverb > 0
                        worked = true
                    }
                } catch (_: Exception) {}
                try {
                    chain.virt?.let { v ->
                        if (s.space == 0) {
                            if (v.strengthSupported) v.setStrength(0)
                            v.enabled = false
                        } else {
                            if (v.strengthSupported) v.setStrength(if (s.space == 1) 600 else 850)
                            v.enabled = true
                        }
                        worked = true
                    }
                } catch (_: Exception) {}
                try {
                    chain.loud?.let { l ->
                        l.setTargetGain(if (s.space == 2) 320 else if (s.space == 1) 180 else 0)
                        l.enabled = s.space != 0
                        worked = true
                    }
                } catch (_: Exception) {}
                try {
                    chain.bass?.let { b ->
                        if (s.space == 0) {
                            if (b.strengthSupported) b.setStrength(0)
                            b.enabled = false
                        } else {
                            if (b.strengthSupported) b.setStrength(if (s.space == 1) 240 else 450)
                            b.enabled = true
                        }
                        worked = true
                    }
                } catch (_: Exception) {}
                if (worked && id != 0) ok++
                if (worked && id == 0 && sessions.isEmpty()) ok++
            }
        }
        lastAppliedSessionsOk = ok
        syncLfo(s.space)
        updateStatusLine()
    }

    /**
     * Запускает или останавливает фоновый LFO-цикл пространственного аудио:
     * - mode == 0: остановка цикла и сброс Virtualizer/BassBoost/LoudnessEnhancer
     * - mode == 1 (8D): плавное вращение с низкой частотой (~0.16 Гц)
     * - mode == 2 (16D): быстрое и глубокое панорамирование (~0.42 Гц + вторая гармоника)
     */
    private fun syncLfo(mode: Int) {
        if (mode == 0) {
            stopLfo()
            return
        }
        if (lfoJob?.isActive == true && activeLfoMode == mode) return
        stopLfo()
        activeLfoMode = mode
        lfoJob = scope.launch {
            var phase = 0.0
            val stepMs = if (mode == 1) 60L else 45L
            val freqHz = if (mode == 1) 0.16 else 0.42
            val dPhase = 2.0 * Math.PI * freqHz * (stepMs / 1000.0)
            while (isActive && current.space == mode) {
                phase += dPhase
                if (phase > 2.0 * Math.PI) phase -= 2.0 * Math.PI

                val wave = (sin(phase) + 1.0) * 0.5
                val waveCos = (cos(phase) + 1.0) * 0.5
                val subWave = (sin(phase * 2.0 + 0.8) + 1.0) * 0.5

                val virtStrength: Short
                val bassStrength: Short
                val loudGainMb: Int

                if (mode == 1) {
                    // 8D: плавное вращение сцены
                    virtStrength = (350.0 + 500.0 * wave).toInt().coerceIn(0, 1000).toShort()
                    bassStrength = (120.0 + 260.0 * waveCos).toInt().coerceIn(0, 1000).toShort()
                    loudGainMb = (100.0 + 180.0 * wave).toInt()
                } else {
                    // 16D: более быстрое и глубокое панорамирование
                    virtStrength = (500.0 + 500.0 * wave).toInt().coerceIn(0, 1000).toShort()
                    bassStrength = (250.0 + 450.0 * subWave).toInt().coerceIn(0, 1000).toShort()
                    loudGainMb = (220.0 + 300.0 * wave).toInt()
                }

                val snapshot = synchronized(lock) { chains.values.toList() }
                for (chain in snapshot) {
                    try {
                        chain.virt?.let { v ->
                            if (v.strengthSupported) v.setStrength(virtStrength)
                            if (!v.enabled) v.enabled = true
                        }
                    } catch (_: Exception) {}
                    try {
                        chain.bass?.let { b ->
                            if (b.strengthSupported) b.setStrength(bassStrength)
                            if (!b.enabled) b.enabled = true
                        }
                    } catch (_: Exception) {}
                    try {
                        chain.loud?.let { l ->
                            l.setTargetGain(loudGainMb)
                            if (!l.enabled) l.enabled = true
                        }
                    } catch (_: Exception) {}
                }
                delay(stepMs)
            }
        }
    }

    private fun stopLfo() {
        lfoJob?.cancel()
        lfoJob = null
        activeLfoMode = 0
    }

    private fun createChain(session: Int): Chain? {
        var eq: Equalizer? = null
        var rv: PresetReverb? = null
        var vt: Virtualizer? = null
        var ld: LoudnessEnhancer? = null
        var bs: BassBoost? = null
        try { eq = Equalizer(0, session) } catch (_: Exception) {}
        try { rv = PresetReverb(0, session) } catch (_: Exception) {}
        try { vt = Virtualizer(0, session) } catch (_: Exception) {}
        try { ld = LoudnessEnhancer(session) } catch (_: Exception) {}
        try { bs = BassBoost(0, session) } catch (_: Exception) {}
        return if (eq == null && rv == null && vt == null && ld == null && bs == null) {
            null
        } else {
            Chain(eq, rv, vt, ld, bs)
        }
    }

    fun release() {
        stopLfo()
        synchronized(lock) {
            chains.values.forEach { it.release() }
            chains.clear()
            if (registered) {
                try { appCtx?.unregisterReceiver(receiver) } catch (_: Exception) {}
                registered = false
            }
        }
    }
}
