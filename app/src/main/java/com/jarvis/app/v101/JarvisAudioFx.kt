package com.jarvis.app.v101

import android.content.Context
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.jarvis.app.player.ReverbAudioProcessor
import com.jarvis.app.player.Spatial8dAudioProcessor
import com.jarvis.app.ui.dotify.SoundSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import com.jarvis.app.ui.dotify.AudioFxEngine as SharedFx

// ============================================================================
// ВСТРОЕННЫЙ АУДИОДВИЖОК (EXOPLAYER + 6-BAND EQ + 8D/16D + SLOWED/SPED UP)
//
// Вынесен из JarvisV101Module.kt в отдельный файл. Пакет прежний (com.jarvis.app.v101), поэтому импорты
// AudioFxEngine / SpeedMode / SpaceMode / AudioFxState / JarvisRenderersFactory в остальном проекте не меняются.
//
// Цепочка DSP внутри DefaultAudioSink:  Spatial8dAudioProcessor → ReverbAudioProcessor → Sonic (скорость/тон).
// Системные эффекты (Equalizer, BassBoost, PresetReverb, Virtualizer) живут на аудиосессии ExoPlayer.
// ============================================================================

enum class SpeedMode(val label: String, val speed: Float, val pitch: Float) {
    SLOWED("Slowed", 0.85f, 0.87f),
    DEFAULT("Default", 1.00f, 1.00f),
    SPED_UP("Sped Up", 1.20f, 1.17f),
    CUSTOM("Своя", 1.00f, 1.00f)
}

enum class SpaceMode(val label: String) {
    NORMAL("Обычный"),
    MODE_8D("8D"),
    MODE_16D("16D")
}

data class AudioFxState(
    val speedMode: SpeedMode = SpeedMode.DEFAULT,
    val customSpeed: Float = 1.0f,
    val eqPreset: String = "Нейтральный",
    val bands: List<Float> = listOf(0f, 0f, 0f, 0f, 0f, 0f),
    val spaceMode: SpaceMode = SpaceMode.NORMAL,
    val reverbPercent: Float = 0.0f,
    /** Бас-буст 0..1. */
    val bassPercent: Float = 0.0f,
    /** Частота вращения 8D/16D в Гц; 0 — по режиму (8D 0.12 Гц, 16D 0.25 Гц). */
    val spinHz: Float = 0.0f,
    /** Точный тон из шторки звука (SoundSettings.pitch); null — тон считается по режиму скорости. */
    val pitchOverride: Float? = null
) {
    /** Скорость, которую реально получает ExoPlayer. */
    val effectiveSpeed: Float
        get() = if (speedMode == SpeedMode.CUSTOM) customSpeed else speedMode.speed

    /** Тон: из шторки звука как есть; у пресетов фиксированный, у «Своей» скорости — «ленточный» (тон следует за скоростью). */
    val effectivePitch: Float
        get() = pitchOverride ?: if (speedMode == SpeedMode.CUSTOM) {
            com.jarvis.app.ui.dotify.SoundSettings.pitchFor(customSpeed)
        } else speedMode.pitch

    /** Отличается ли хоть что-то от значений по умолчанию (для подсветки иконки звука). */
    val isActive: Boolean
        get() = kotlin.math.abs(effectiveSpeed - 1.0f) > 0.001f ||
            spaceMode != SpaceMode.NORMAL ||
            reverbPercent > 0.01f ||
            bassPercent > 0.01f ||
            bands.any { kotlin.math.abs(it) > 0.001f }
}

/**
 * DefaultRenderersFactory с Spatial8dAudioProcessor и ReverbAudioProcessor в аудио-цепочке DefaultAudioSink.
 *
 * Float-выход отключён принудительно: оба процессора работают с 16-bit PCM, а MediaCodec для AAC (M4A) и Opus
 * именно его и отдаёт. Скорость и тон делает Sonic после наших процессоров (AudioTrack-параметры выключены).
 */
@androidx.annotation.OptIn(UnstableApi::class)
class JarvisRenderersFactory(
    context: Context,
    private val spatial: Spatial8dAudioProcessor,
    private val reverb: ReverbAudioProcessor
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink? = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(false)
        .setEnableAudioTrackPlaybackParams(false)
        .setAudioProcessors(arrayOf<AudioProcessor>(spatial, reverb, com.jarvis.app.player.AudioEnergyTap()))
        .build()
}

/**
 * Движок эффектов встроенного плеера.
 *
 * Привязка к аудиосессии ExoPlayer:
 *  - подписка на Player.Listener.onAudioSessionIdChanged: при каждом валидном ID (> 0) Equalizer, BassBoost,
 *    PresetReverb, Virtualizer и LoudnessEnhancer пересоздаются на новой сессии и получают текущие настройки;
 *  - те же эффекты перепроверяются на смене трека, смене формата (Opus / M4A) и при переходе в READY/BUFFERING:
 *    если сессия не совпала или эффект потерял управление (hasControl() = false), привязка делается заново;
 *  - ID <= 0 (UNSET или «глобальный микс» 0) игнорируется: эффекты не привязываются к чужой сессии.
 * Каждый эффект создаётся и настраивается в своём try/catch: устройство без BassBoost или PresetReverb не ломает остальные.
 *
 * Что за что отвечает:
 *  - скорость и тон: PlaybackParameters(speed, pitch), ставятся не чаще ~11 раз в секунду, пока двигается ползунок;
 *  - 8D/16D: Spatial8dAudioProcessor (вращение L/R по синусоиде, constant-power, компенсация ×1.15 внутри DSP);
 *  - реверб: ReverbAudioProcessor; системный PresetReverb включается только как запасной вариант,
 *    когда процессор не может обработать формат (например, многоканальный звук);
 *  - эквалайзер: 6 полос интерфейса раскладываются по реальным полосам устройства по частоте;
 *  - бас: BassBoost, а если его нет — подъём нижних полос эквалайзера.
 *
 * Изменение настроек из шторки звука применяется дифференциально: смена скорости не трогает эквалайзер, реверб и 8D,
 * а смена эквалайзера не трогает скорость, поэтому эффекты не «слетают» при движении ползунка скорости.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class AudioFxEngine(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_audio_fx_v10", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(loadSavedState())
    val state: StateFlow<AudioFxState> = _state.asStateFlow()

    private var player: ExoPlayer? = null
    private var spatial: Spatial8dAudioProcessor? = null
    private var reverb: ReverbAudioProcessor? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var presetReverb: PresetReverb? = null
    private var virtualizer: Virtualizer? = null
    private var loudness: LoudnessEnhancer? = null
    private var boundSessionId = C.AUDIO_SESSION_ID_UNSET
    private var playerListener: Player.Listener? = null
    private var lastExternal: SoundSettings? = null

    private var lastSpeedApplyAt = 0L
    private var speedPending = false
    private val speedRunnable = Runnable {
        speedPending = false
        lastSpeedApplyAt = SystemClock.uptimeMillis()
        applySpeed(_state.value)
    }

    /** Подключает DSP-процессоры (они же стоят в JarvisRenderersFactory плеера) и сразу отдаёт им сохранённые настройки. */
    fun bindProcessors(spatialProcessor: Spatial8dAudioProcessor, reverbProcessor: ReverbAudioProcessor) {
        spatial = spatialProcessor
        reverb = reverbProcessor
        val s = _state.value
        spatialProcessor.setMode(modeIndex(s.spaceMode))
        spatialProcessor.setPlaybackSpeed(s.effectiveSpeed.coerceIn(0.5f, 2.0f))
        spatialProcessor.setRotationHz(s.spinHz)
        reverbProcessor.setMix(s.reverbPercent)
    }

    /**
     * Подписывается на аудиосессию плеера. Безопасно вызывать повторно: старая подписка снимается,
     * эффекты не дублируются.
     */
    fun attachToPlayer(exoPlayer: ExoPlayer) {
        detachListener()
        player = exoPlayer
        val listener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (player === exoPlayer && audioSessionId > 0) bindSession(audioSessionId, force = true)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                ensureBound()
                applySpeed(_state.value, force = true)
            }

            override fun onTracksChanged(tracks: Tracks) {
                // новый формат (Opus / M4A) — аудиотрек мог пересоздаться: проверяем, что эффекты живы
                ensureBound()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) {
                    ensureBound()
                    applySpeed(_state.value, force = true)
                    // к этому моменту аудиосинк уже настроен: становится известно, работает ли DSP-процессор
                    applyReverb(_state.value)
                }
            }
        }
        playerListener = listener
        exoPlayer.addListener(listener)
        // сессия ExoPlayer известна сразу после создания; если ещё нет, её принесёт onAudioSessionIdChanged
        bindSession(exoPlayer.audioSessionId)
        applyAll(_state.value)
    }

    private fun detachListener() {
        val p = player
        val l = playerListener
        if (p != null && l != null) runCatching { p.removeListener(l) }
        playerListener = null
    }

    /** Перепривязывает эффекты, если сессия плеера сменилась или эффекты потеряли управление. */
    private fun ensureBound() {
        val sid = player?.audioSessionId ?: return
        if (sid <= 0) return
        if (sid != boundSessionId || !effectsAlive()) bindSession(sid, force = true)
    }

    /** Нет ни одного эффекта (устройство их не поддерживает) — поддерживать нечего, считаем «живыми». */
    private fun effectsAlive(): Boolean = try {
        val any: AudioEffect? = equalizer ?: bassBoost ?: presetReverb ?: virtualizer ?: loudness
        any == null || any.hasControl()
    } catch (_: Exception) {
        false
    }

    /** Привязывает эффекты строго к живой аудиосессии (ID > 0). */
    private fun bindSession(sessionId: Int, force: Boolean = false) {
        if (sessionId <= 0) return
        if (!force && sessionId == boundSessionId && effectsAlive()) return
        releaseEffects()
        boundSessionId = sessionId
        equalizer = try { Equalizer(0, sessionId) } catch (_: Exception) { null }
        bassBoost = try { BassBoost(0, sessionId) } catch (_: Exception) { null }
        presetReverb = try { PresetReverb(0, sessionId) } catch (_: Exception) { null }
        virtualizer = try { Virtualizer(0, sessionId) } catch (_: Exception) { null }
        loudness = try { LoudnessEnhancer(sessionId) } catch (_: Exception) { null }
        applyEffects(_state.value)
        // системные эффекты этой сессии ведёт только этот движок: внешний движок свою цепочку для неё пропускает
        if (SharedFx.ignoredSessionId != sessionId) {
            SharedFx.ignoredSessionId = sessionId
            SharedFx.apply(SharedFx.settings())
        }
    }

    // ── интеграция с шторкой звука Dotify (SoundSettings) ──

    /**
     * Применяет параметры из общей шторки звука (скорость, тон, 6-полосный EQ, бас, 8D/16D, скорость вращения, реверб)
     * к встроенному плееру. Вызывается из JarvisAudioPlayer при каждом изменении SoundSettings.
     * Применяется только то, что действительно изменилось.
     */
    fun applyExternalSettings(s: SoundSettings) {
        if (lastExternal == s) return
        lastExternal = s
        val speedMode = when {
            abs(s.speed - 1.0f) <= 0.001f -> SpeedMode.DEFAULT
            abs(s.speed - SpeedMode.SLOWED.speed) <= 0.001f -> SpeedMode.SLOWED
            abs(s.speed - SpeedMode.SPED_UP.speed) <= 0.001f -> SpeedMode.SPED_UP
            else -> SpeedMode.CUSTOM
        }
        val bands = s.eq.map { (it / 12f).coerceIn(-1f, 1f) }
        val space = when (s.space) {
            1 -> SpaceMode.MODE_8D
            2 -> SpaceMode.MODE_16D
            else -> SpaceMode.NORMAL
        }
        val old = _state.value
        val next = old.copy(
            speedMode = speedMode,
            customSpeed = s.speed,
            eqPreset = if (bands.all { b -> b == 0f }) "Нейтральный" else "Свой",
            bands = bands,
            spaceMode = space,
            reverbPercent = (s.reverb / 100f).coerceIn(0f, 1f),
            bassPercent = (s.bass / 100f).coerceIn(0f, 1f),
            spinHz = s.spin,
            pitchOverride = s.pitch
        )
        _state.value = next
        applyDelta(old, next)
    }

    private fun applyDelta(old: AudioFxState, new: AudioFxState) {
        if (old.effectiveSpeed != new.effectiveSpeed || old.effectivePitch != new.effectivePitch) {
            // вращение 8D следует за скоростью сразу, а PlaybackParameters ставим с ограничением частоты
            spatial?.setPlaybackSpeed(new.effectiveSpeed.coerceIn(0.5f, 2.0f))
            scheduleSpeed()
        }
        if (old.bands != new.bands || old.bassPercent != new.bassPercent) {
            applyBass(new)
            applyEqualizerBands(new)
        }
        if (old.spaceMode != new.spaceMode || old.spinHz != new.spinHz) applySpace(new)
        if (old.reverbPercent != new.reverbPercent || old.spaceMode != new.spaceMode) applyReverb(new)
    }

    /** Не чаще одного применения скорости на SPEED_MIN_INTERVAL_MS; последнее значение всегда доходит. */
    private fun scheduleSpeed() {
        val now = SystemClock.uptimeMillis()
        val wait = SPEED_MIN_INTERVAL_MS - (now - lastSpeedApplyAt)
        if (wait <= 0L && !speedPending) {
            lastSpeedApplyAt = now
            applySpeed(_state.value)
        } else if (!speedPending) {
            speedPending = true
            main.postDelayed(speedRunnable, wait.coerceAtLeast(16L))
        }
    }

    private fun pushToShared() {
        val st = _state.value
        val ss = SoundSettings(
            speed = st.effectiveSpeed,
            pitch = st.effectivePitch,
            eq = st.bands.map { (it * 12f).roundToInt().coerceIn(-12, 12) },
            space = modeIndex(st.spaceMode),
            reverb = (st.reverbPercent * 100f).roundToInt().coerceIn(0, 100),
            bass = (st.bassPercent * 100f).roundToInt().coerceIn(0, 100),
            spin = st.spinHz
        )
        lastExternal = ss
        SharedFx.apply(ss)
    }

    private fun modeIndex(m: SpaceMode) = when (m) {
        SpaceMode.NORMAL -> 0
        SpaceMode.MODE_8D -> 1
        SpaceMode.MODE_16D -> 2
    }

    // ── публичные сеттеры (используются UI) ──

    fun setSpeedMode(mode: SpeedMode, customValue: Float = _state.value.customSpeed) {
        _state.update { it.copy(speedMode = mode, customSpeed = customValue, pitchOverride = null) }
        applySpeed(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    fun setEqPreset(presetName: String) {
        val values = when (presetName) {
            "Басы" -> listOf(0.75f, 0.55f, 0.15f, -0.05f, 0.0f, 0.10f)
            "Высокие" -> listOf(-0.10f, 0.0f, 0.10f, 0.30f, 0.60f, 0.80f)
            else -> listOf(0f, 0f, 0f, 0f, 0f, 0f)
        }
        _state.update { it.copy(eqPreset = presetName, bands = values) }
        applyEqualizerBands(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    fun setBandLevel(index: Int, normalizedValue: Float) {
        val clamped = normalizedValue.coerceIn(-1f, 1f)
        val updated = _state.value.bands.toMutableList().apply {
            if (index in indices) this[index] = clamped
        }
        _state.update { it.copy(eqPreset = "Свой", bands = updated) }
        applyEqualizerBands(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    fun setBass(percent: Float) {
        _state.update { it.copy(bassPercent = percent.coerceIn(0f, 1f)) }
        applyBass(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    fun setSpaceMode(mode: SpaceMode) {
        _state.update { it.copy(spaceMode = mode) }
        applySpace(_state.value)
        applyReverb(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    /** Частота вращения 8D/16D в Гц; 0 — по режиму. */
    fun setSpinHz(hz: Float) {
        _state.update { it.copy(spinHz = if (hz <= 0f) 0f else hz.coerceIn(0.05f, 2f)) }
        spatial?.setRotationHz(_state.value.spinHz)
        pushToShared()
        saveCurrentPreset()
    }

    fun setReverb(percent: Float) {
        val clamped = percent.coerceIn(0f, 1f)
        _state.update { it.copy(reverbPercent = clamped) }
        applyReverb(_state.value)
        pushToShared()
        saveCurrentPreset()
    }

    fun saveCurrentPreset() {
        val s = _state.value
        prefs.edit()
            .putString("speed_mode", s.speedMode.name)
            .putFloat("custom_speed", s.customSpeed)
            .putString("eq_preset", s.eqPreset)
            .putString("bands", s.bands.joinToString(","))
            .putString("space_mode", s.spaceMode.name)
            .putFloat("reverb", s.reverbPercent)
            .putFloat("bass", s.bassPercent)
            .putFloat("spin_hz", s.spinHz)
            .apply()
    }

    // ── применение к ExoPlayer и системным эффектам ──

    private fun applyAll(s: AudioFxState) {
        applySpeed(s)
        applyEffects(s)
    }

    private fun applyEffects(s: AudioFxState) {
        applyEqualizerBands(s)
        applyBass(s)
        applySpace(s)
        applyReverb(s)
    }

    /**
     * Реальное применение скорости и тона: PlaybackParameters(speed, pitch). EQ/8D/16D/реверб скорость не трогают,
     * а смена скорости не сбрасывает их: параметры эффектов живут в процессорах и на аудиосессии, а не в плеере.
     * force = true (смена трека, переход в READY/BUFFERING) — параметры выставляются без проверки на «уже такие же».
     */
    private fun applySpeed(s: AudioFxState, force: Boolean = false) {
        val speed = s.effectiveSpeed.coerceIn(0.5f, 2.0f)
        val pitch = s.effectivePitch.coerceIn(0.5f, 2.0f)
        spatial?.setPlaybackSpeed(speed)
        val p = player ?: return
        val cur = p.playbackParameters
        if (force || abs(cur.speed - speed) > 0.0005f || abs(cur.pitch - pitch) > 0.0005f) {
            p.playbackParameters = PlaybackParameters(speed, pitch)
        }
    }

    /**
     * 6 полос интерфейса (60, 150, 400, 1k, 2.4k, 15k Гц) → реальные полосы устройства (обычно 5 штук) по центральной
     * частоте с интерполяцией в логарифмической шкале.
     */
    private fun applyEqualizerBands(s: AudioFxState) {
        val eq = equalizer ?: return
        try {
            val numBands = eq.numberOfBands.toInt()
            val minMb = eq.bandLevelRange[0].toInt()
            val maxMb = eq.bandLevelRange[1].toInt()
            // без системного BassBoost бас делаем подъёмом нижних полос (до ~+6 дБ при 100%)
            val bassViaEq = bassBoost == null && s.bassPercent > 0f
            for (i in 0 until numBands) {
                val centerHz = eq.getCenterFreq(i.toShort()) / 1000.0
                var v = bandValueAt(s.bands, centerHz)
                if (bassViaEq) v += s.bassPercent * 0.5f * bassWeight(centerHz)
                v = v.coerceIn(-1f, 1f)
                val mb = if (v >= 0f) v * maxMb else -v * minMb
                eq.setBandLevel(i.toShort(), mb.roundToInt().coerceIn(minMb, maxMb).toShort())
            }
            eq.enabled = s.bands.any { abs(it) > 0.001f } || bassViaEq
        } catch (_: Exception) {
        }
    }

    private fun bandValueAt(bands: List<Float>, hz: Double): Float {
        val f = UI_BAND_HZ
        if (bands.size < f.size) return 0f
        if (hz <= f.first()) return bands.first()
        if (hz >= f.last()) return bands[f.lastIndex]
        for (i in 0 until f.size - 1) {
            if (hz <= f[i + 1]) {
                val t = ((ln(hz) - ln(f[i])) / (ln(f[i + 1]) - ln(f[i]))).toFloat()
                return bands[i] + (bands[i + 1] - bands[i]) * t
            }
        }
        return 0f
    }

    /** Вес бас-подъёма по частоте: полный до 120 Гц, плавно до нуля к 500 Гц. */
    private fun bassWeight(hz: Double): Float = when {
        hz <= 120.0 -> 1f
        hz >= 500.0 -> 0f
        else -> (1.0 - (ln(hz) - ln(120.0)) / (ln(500.0) - ln(120.0))).toFloat()
    }

    private fun applyBass(s: AudioFxState) {
        val strength = (s.bassPercent.coerceIn(0f, 1f) * 1000f).roundToInt()
        try {
            bassBoost?.let { b ->
                if (strength > 0 && b.strengthSupported) b.setStrength(strength.toShort())
                b.enabled = strength > 0
            }
        } catch (_: Exception) {
        }
        // без BassBoost бас живёт в полосах эквалайзера
        if (bassBoost == null) applyEqualizerBands(s)
    }

    /**
     * 8D/16D: реальное стерео-панорамирование через Spatial8dAudioProcessor (в аудио-цепочке ExoPlayer),
     * без изменения player.volume. Компенсация громкости (×1.15) встроена в сам процессор, поэтому LoudnessEnhancer
     * здесь выключен: двойное усиление давало бы перегруз. Virtualizer выставляется один раз и статично — никаких
     * фоновых корутин, периодически дёргающих системные эффекты (это давало щелчки).
     */
    private fun applySpace(s: AudioFxState) {
        val mode = s.spaceMode
        spatial?.setMode(modeIndex(mode))
        spatial?.setRotationHz(s.spinHz)
        player?.volume = 1f
        try { loudness?.apply { setTargetGain(0); enabled = false } } catch (_: Exception) {}
        if (mode == SpaceMode.NORMAL) {
            try { virtualizer?.apply { if (strengthSupported) setStrength(0); enabled = false } } catch (_: Exception) {}
            return
        }
        val is16 = mode == SpaceMode.MODE_16D
        try { virtualizer?.apply { if (strengthSupported) setStrength(if (is16) 700 else 450); enabled = true } } catch (_: Exception) {}
    }

    /**
     * Реверб встроенного плеера — настоящий DSP в ReverbAudioProcessor. Системный PresetReverb нужен только
     * когда процессор неактивен (формат, который он не умеет), иначе реверб получился бы двойным.
     */
    private fun applyReverb(s: AudioFxState) {
        reverb?.setMix(s.reverbPercent)
        val pr = presetReverb ?: return
        try {
            val percent = s.reverbPercent * 100f
            if (percent <= 0f || reverb?.isProcessing() == true) {
                pr.enabled = false
            } else {
                pr.preset = when {
                    percent < 34f -> PresetReverb.PRESET_SMALLROOM
                    percent < 67f -> PresetReverb.PRESET_MEDIUMHALL
                    else -> PresetReverb.PRESET_LARGEHALL
                }
                pr.enabled = true
            }
        } catch (_: Exception) {
        }
    }

    private fun loadSavedState(): AudioFxState {
        val speedMode = runCatching {
            SpeedMode.valueOf(prefs.getString("speed_mode", SpeedMode.DEFAULT.name)!!)
        }.getOrDefault(SpeedMode.DEFAULT)
        val spaceMode = runCatching {
            SpaceMode.valueOf(prefs.getString("space_mode", SpaceMode.NORMAL.name)!!)
        }.getOrDefault(SpaceMode.NORMAL)
        val bands = prefs.getString("bands", null)
            ?.split(",")
            ?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == 6 }
            ?: listOf(0f, 0f, 0f, 0f, 0f, 0f)

        return AudioFxState(
            speedMode = speedMode,
            customSpeed = prefs.getFloat("custom_speed", 1.0f),
            eqPreset = prefs.getString("eq_preset", "Нейтральный") ?: "Нейтральный",
            bands = bands,
            spaceMode = spaceMode,
            reverbPercent = prefs.getFloat("reverb", 0.0f),
            bassPercent = prefs.getFloat("bass", 0.0f),
            spinHz = prefs.getFloat("spin_hz", 0.0f)
        )
    }

    fun releaseEffects() {
        try { equalizer?.release() } catch (_: Exception) {}
        try { bassBoost?.release() } catch (_: Exception) {}
        try { presetReverb?.release() } catch (_: Exception) {}
        try { virtualizer?.release() } catch (_: Exception) {}
        try { loudness?.release() } catch (_: Exception) {}
        equalizer = null
        bassBoost = null
        presetReverb = null
        virtualizer = null
        loudness = null
    }

    private companion object {
        val UI_BAND_HZ = doubleArrayOf(60.0, 150.0, 400.0, 1000.0, 2400.0, 15000.0)
        const val SPEED_MIN_INTERVAL_MS = 90L
    }
}
