package com.jarvis.app.ui.dotify

import kotlin.math.sin
import kotlin.math.PI
import android.os.Looper
import android.os.Handler
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** Параметры звука плеера. eq — 6 полос (60, 150, 400, 1k, 2.4k, 15k) в дБ −12..+12. */
data class SoundSettings(
    val speed: Float = 1.0f,
    /** Тон для встроенного плеера (ExoPlayer). У внешних плееров тон не меняется. */
    val pitch: Float = 1.0f,
    val eq: List<Int> = List(6) { 0 },
    /** 0 — обычный, 1 — 8D, 2 — 16D */
    val space: Int = 0,
    /** 0..100 */
    val reverb: Int = 0,
    /** Бас-буст 0..100. */
    val bass: Int = 0,
    /** Частота вращения 8D/16D в Гц (0.05..2). 0 — по режиму: 8D 0.16 Гц, 16D 0.38 Гц. */
    val spin: Float = 0f
) {
    /** Активен ли хотя бы один нестандартный звуковой параметр. */
    val isActive: Boolean
        get() = abs(speed - 1.0f) > 0.001f ||
            abs(pitch - 1.0f) > 0.001f ||
            space != 0 ||
            reverb > 0 ||
            bass > 0 ||
            eq.any { it != 0 }

    /** Меняет скорость вместе с «ленточным» тоном — все пресеты и ползунок идут через эту функцию. */
    fun withSpeed(v: Float): SoundSettings {
        val sp = ((v * 100f).toInt() / 100f).coerceIn(0.5f, 2.0f)
        return copy(speed = sp, pitch = pitchFor(sp))
    }

    fun toJson(): JSONObject = JSONObject()
        .put("speed", speed.toDouble())
        .put("pitch", pitch.toDouble())
        .put("eq", JSONArray(eq))
        .put("space", space)
        .put("reverb", reverb)
        .put("bass", bass)
        .put("spin", spin.toDouble())

    companion object {
        /** Тон следует за скоростью (эффект slowed / sped up): 0.85x → ~0.87, 1.2x → ~1.17. */
        fun pitchFor(speed: Float): Float =
            if (abs(speed - 1.0f) <= 0.001f) 1.0f else (1.0f + (speed - 1.0f) * 0.85f).coerceIn(0.5f, 2.0f)

        fun fromJson(o: JSONObject?): SoundSettings {
            if (o == null) return SoundSettings()
            val arr = o.optJSONArray("eq")
            val eq = List(6) { i -> (arr?.optInt(i, 0) ?: 0).coerceIn(-12, 12) }
            val sp = o.optDouble("speed", 1.0).toFloat().coerceIn(0.5f, 2.0f)
            return SoundSettings(
                speed = sp,
                pitch = o.optDouble("pitch", pitchFor(sp).toDouble()).toFloat().coerceIn(0.5f, 2.0f),
                eq = eq,
                space = o.optInt("space", 0).coerceIn(0, 2),
                reverb = o.optInt("reverb", 0).coerceIn(0, 100),
                bass = o.optInt("bass", 0).coerceIn(0, 100),
                spin = o.optDouble("spin", 0.0).toFloat().let { if (it <= 0f) 0f else it.coerceIn(0.05f, 2f) }
            )
        }
    }
}

/**
 * Реальная обработка звука внешних плееров через Android AudioFX (Equalizer, EnvironmentalReverb, Virtualizer, LoudnessEnhancer, BassBoost).
 * Плеер-источник (Spotify и т.п.) играет в своём процессе, поэтому сессии берём из широковещательных
 * ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION, которые плееры рассылают; плюс глобальный микс (сессия 0),
 * если не активен встроенный плеер.
 * Для режимов 8D и 16D (внешние плееры) сила Virtualizer плавно качается по синусоиде вокруг 450 / 650
 * мелкими шагами; LoudnessEnhancer (+350 / +500 mB) постоянный, поэтому громкость не проседает.
 * Эквалайзер в цикле не трогается. Virtualizer меняет ширину сцены, а не панораму: настоящее вращение — только во встроенном плеере.
 * Встроенный плеер (ignoredSessionId) пропускается: там скорость/тон идут через PlaybackParameters,
 * панорама — через Spatial8dAudioProcessor, реверб — через ReverbAudioProcessor (см. JarvisAudioFx.kt).
 */
object AudioFxEngine {

    private const val PREFS = "dotify_sound"
    private const val KEY_DEFAULT = "default"
    private const val KEY_PRESETS = "eq_presets"

    private class Chain(
        val eq: Equalizer?,
        val reverb: EnvironmentalReverb?,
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

    /** Аудиосессия встроенного ExoPlayer: её системные эффекты не трогаем, чтобы не дублировать обработку. 0 — встроенный плеер не активен. */
    @Volatile
    var ignoredSessionId: Int = 0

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
            // своя же рассылка для сторонних эквалайзеров
            if (i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME) == context?.packageName) return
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
        val perTrack = loadForTrack(c, trackKey)
        // Без профиля трека оставляем то, что выставлено сейчас (скорость и эффекты не «слетают» при смене трека);
        // только если предыдущий трек играл со своим профилем — возвращаемся к профилю по умолчанию.
        val s = perTrack ?: if (trackProfileActive) loadDefault(c) else current
        trackProfileActive = perTrack != null
        if (s != current) apply(s)
        return s
    }

    private var trackProfileActive = false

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

    private fun updateStatusLine() {
        val warn = speedWarning
        val s = current
        if (!warn.isNullOrBlank() && abs(s.speed - 1.0f) > 0.001f) {
            _status.value = warn
            return
        }
        val ok = lastAppliedSessionsOk
        _status.value = when {
            ignoredSessionId > 0 && ok == 0 -> "Встроенный плеер: эффекты обрабатываются внутри плеера"
            ok > 0 && s.space == 1 -> "Эффекты применены (8D, сессий: $ok)"
            ok > 0 && s.space == 2 -> "Эффекты применены (16D, сессий: $ok)"
            ok > 0 -> "Эффекты применены (сессий: $ok)"
            else -> "Плеер-источник не отдал аудиосессию — эффекты могут быть не слышны"
        }
    }

    private const val SPIN_STEP_MS = 80L
    private val spinHandler = Handler(Looper.getMainLooper())
    private var spinPhase = 0.0
    private var spinning = false

    private fun virtStrength(s: SoundSettings): Short =
        ((if (s.space == 1) 450 else 650) + (200 * sin(spinPhase)).toInt()).coerceIn(0, 1000).toShort()

    private val spinTick = object : Runnable {
        override fun run() {
            synchronized(lock) {
                val s = current
                if (s.space == 0 || chains.values.none { it.virt != null }) {
                    spinning = false
                    return
                }
                val hz = if (s.spin > 0f) s.spin else if (s.space == 2) 0.38f else 0.16f
                spinPhase = (spinPhase + 2 * PI * hz * SPIN_STEP_MS / 1000.0) % (2 * PI)
                val strength = virtStrength(s)
                chains.values.forEach { c ->
                    try { c.virt?.let { if (it.strengthSupported) it.setStrength(strength) } } catch (_: Exception) {}
                }
            }
            spinHandler.postDelayed(this, SPIN_STEP_MS)
        }
    }

    private fun applyInternal() {
        val s = current
        var ok = 0
        synchronized(lock) {
            val ignored = ignoredSessionId
            val targets = LinkedHashSet<Int>(sessions)
            if (ignored > 0) {
                // встроенный плеер обрабатывает звук сам — не накладываем второй Equalizer/Virtualizer
                targets.remove(ignored)
            } else {
                targets.add(0) // глобальный микс (на новых Android может игнорироваться)
            }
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
                        // Equalizer зависит только от пользовательских полос, 8D/16D его не трогают
                        e.enabled = s.eq.any { it != 0 }
                        worked = true
                    }
                } catch (_: Exception) {}
                try {
                    chain.reverb?.let { r ->
                        if (s.reverb <= 0) {
                            r.enabled = false
                        } else {
                            r.roomLevel = (-2200 + (s.reverb * 18)).coerceIn(-9000, 0).toShort()
                            r.reverbLevel = (-1800 + (s.reverb * 20)).coerceIn(-9000, 2000).toShort()
                            r.decayTime = (400 + s.reverb * 26).coerceIn(100, 7000)
                            r.diffusion = 850.toShort()
                            r.density = 850.toShort()
                            r.enabled = true
                        }
                        worked = true
                    }
                } catch (_: Exception) {}
                try {
                    chain.virt?.let { v ->
                        if (s.space == 0) {
                            if (v.strengthSupported) v.setStrength(0)
                            v.enabled = false
                        } else {
                            if (v.strengthSupported) v.setStrength(virtStrength(s))
                            v.enabled = true
                        }
                        worked = true
                    }
                } catch (_: Exception) {}
                try {
                    chain.loud?.let { l ->
                        l.setTargetGain(if (s.space == 2) 500 else if (s.space == 1) 350 else 0)
                        l.enabled = s.space != 0
                        worked = true
                    }
                } catch (_: Exception) {}
                try {
                    chain.bass?.let { b ->
                        if (s.bass > 0) {
                            if (b.strengthSupported) b.setStrength((s.bass * 10).coerceIn(0, 1000).toShort())
                            b.enabled = true
                        } else {
                            if (b.strengthSupported) b.setStrength(0)
                            b.enabled = false
                        }
                        worked = true
                    }
                } catch (_: Exception) {}
                if (worked && id != 0) ok++
                if (worked && id == 0 && sessions.isEmpty()) ok++
            }
        }
        synchronized(lock) {
            if (s.space != 0 && !spinning && chains.values.any { it.virt != null }) {
                spinning = true
                spinPhase = 0.0
                spinHandler.postDelayed(spinTick, SPIN_STEP_MS)
            }
        }
        lastAppliedSessionsOk = ok
        updateStatusLine()
    }

    private fun createChain(session: Int): Chain? {
        var eq: Equalizer? = null
        var rv: EnvironmentalReverb? = null
        var vt: Virtualizer? = null
        var ld: LoudnessEnhancer? = null
        var bs: BassBoost? = null
        try { eq = Equalizer(0, session) } catch (_: Exception) {}
        rv = runCatching { EnvironmentalReverb(0, session) }.getOrNull()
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
