package com.jarvis.app.ui.lyrics

import android.content.Context
import android.content.SharedPreferences
import com.jarvis.app.lyrics.LyricsOffsets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Настройки экрана текста песни Dotify поверх SharedPreferences("dotify_lyrics_prefs").
 * Глобальные (для всех треков) — реактивные StateFlow:
 *  syncMode, fontSizeStep (S/M/L/XL), alignStyle (анимация «Сдвиг/По центру/Без сдвига»), animStyle (скорость),
 *  glowStyle (Выкл/Мягкое/Неон), fontStyle (Стандарт/Моно/Пиксельный/Курсив),
 *  textAlign (по левому краю / по центру), inactiveAlpha (0.20..0.70).
 * Индивидуальное смещение по трекам: getTrackOffsetMs / setTrackOffsetMs (±1.5 с, общее с Островом).
 *
 * Используй [LyricsPrefs.get] — один общий экземпляр, чтобы все экраны видели одни и те же потоки.
 */
class LyricsPrefs(context: Context) {
    private val appCtx: Context = context.applicationContext
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _syncMode = MutableStateFlow(
        runCatching { LyricsHighlightMode.valueOf(sp.getString(K_SYNC, null) ?: "WORD") }
            .getOrDefault(LyricsHighlightMode.WORD)
    )
    val syncMode: StateFlow<LyricsHighlightMode> = _syncMode.asStateFlow()

    // Новая шкала S/M/L/XL (4 шага). Старый ключ font_size_step (XS..XL, 5 шагов) мигрируем один раз: S->0, M->1 ...
    private val _fontSizeStep = MutableStateFlow(
        if (sp.contains(K_FONT_V2)) sp.getInt(K_FONT_V2, 1).coerceIn(0, 3)
        else (sp.getInt(K_FONT_LEGACY, 2) - 1).coerceIn(0, 3)
    )
    /** 0..3 -> S, M, L, XL (22, 26, 30, 34 sp). */
    val fontSizeStep: StateFlow<Int> = _fontSizeStep.asStateFlow()

    private val _alignStyle = MutableStateFlow(sp.getInt(K_ALIGN, 0).coerceIn(0, 2))
    /** Анимация активной строки: 0 — «Сдвиг» (масштаб от левого края), 1 — «По центру», 2 — «Без сдвига» (без масштаба). */
    val alignStyle: StateFlow<Int> = _alignStyle.asStateFlow()

    private val _animStyle = MutableStateFlow(sp.getInt(K_ANIM, 0).coerceIn(0, 2))
    /** 0 — «Обычная» (420 мс), 1 — «Плавная» (620 мс), 2 — «Резкая» (220 мс). */
    val animStyle: StateFlow<Int> = _animStyle.asStateFlow()

    private val _glowStyle = MutableStateFlow(sp.getInt(K_GLOW, 2).coerceIn(0, 2))
    /** 0 — «Выкл», 1 — «Мягкое», 2 — «Неон (как в острове)». */
    val glowStyle: StateFlow<Int> = _glowStyle.asStateFlow()

    private val _fontStyle = MutableStateFlow(sp.getInt(K_FONT_STYLE, 0).coerceIn(0, 3))
    /** 0 — «Стандарт», 1 — «Моно», 2 — «Пиксельный», 3 — «Курсив». */
    val fontStyle: StateFlow<Int> = _fontStyle.asStateFlow()

    private val _textAlign = MutableStateFlow(sp.getInt(K_TEXT_ALIGN, 0).coerceIn(0, 1))
    /** 0 — по левому краю, 1 — по центру. */
    val textAlign: StateFlow<Int> = _textAlign.asStateFlow()

    private val _inactiveAlpha = MutableStateFlow(sp.getFloat(K_INACTIVE, 0.34f).coerceIn(INACTIVE_MIN, INACTIVE_MAX))
    /** Прозрачность соседних неактивных строк, 0.20..0.70. */
    val inactiveAlpha: StateFlow<Float> = _inactiveAlpha.asStateFlow()

    fun setSyncMode(mode: LyricsHighlightMode) {
        _syncMode.value = mode
        sp.edit().putString(K_SYNC, mode.name).apply()
    }

    fun setFontSizeStep(step: Int) {
        val v = step.coerceIn(0, 3)
        _fontSizeStep.value = v
        sp.edit().putInt(K_FONT_V2, v).apply()
    }

    fun setAlignStyle(style: Int) {
        val v = style.coerceIn(0, 2)
        _alignStyle.value = v
        sp.edit().putInt(K_ALIGN, v).apply()
    }

    fun setAnimStyle(style: Int) {
        val v = style.coerceIn(0, 2)
        _animStyle.value = v
        sp.edit().putInt(K_ANIM, v).apply()
    }

    fun setGlowStyle(style: Int) {
        val v = style.coerceIn(0, 2)
        _glowStyle.value = v
        sp.edit().putInt(K_GLOW, v).apply()
    }

    fun setFontStyle(style: Int) {
        val v = style.coerceIn(0, 3)
        _fontStyle.value = v
        sp.edit().putInt(K_FONT_STYLE, v).apply()
    }

    fun setTextAlign(align: Int) {
        val v = align.coerceIn(0, 1)
        _textAlign.value = v
        sp.edit().putInt(K_TEXT_ALIGN, v).apply()
    }

    fun setInactiveAlpha(alpha: Float) {
        val v = alpha.coerceIn(INACTIVE_MIN, INACTIVE_MAX)
        _inactiveAlpha.value = v
        sp.edit().putFloat(K_INACTIVE, v).apply()
    }

    /**
     * Смещение трека — ЕДИНОЕ с Островом ([LyricsOffsets], по умолчанию опережение +0.5 с). Если в общем хранилище
     * значения ещё нет, берётся старое значение плеера (миграция), иначе — опережение по умолчанию.
     */
    fun getTrackOffsetMs(trackKey: String): Long {
        val legacy = if (sp.contains(offsetKey(trackKey))) sp.getLong(offsetKey(trackKey), 0L) else null
        return LyricsOffsets.get(appCtx, trackKey, legacy)
    }

    /** Сохраняет смещение трека в общее хранилище (его же читает и пишет Остров). 0 — это осознанный «без опережения». */
    fun setTrackOffsetMs(trackKey: String, offsetMs: Long) {
        LyricsOffsets.set(appCtx, trackKey, offsetMs)
        sp.edit().remove(offsetKey(trackKey)).apply()
    }

    companion object {
        const val PREFS_NAME = "dotify_lyrics_prefs"
        private const val K_SYNC = "sync_mode"
        private const val K_FONT_LEGACY = "font_size_step"
        private const val K_FONT_V2 = "font_size_step_v2"
        private const val K_ALIGN = "align_style"
        private const val K_ANIM = "anim_style"
        private const val K_GLOW = "glow_style"
        private const val K_FONT_STYLE = "font_style"
        private const val K_TEXT_ALIGN = "text_align"
        private const val K_INACTIVE = "inactive_alpha"

        const val OFFSET_LIMIT_MS = LyricsOffsets.LIMIT_MS
        const val INACTIVE_MIN = 0.20f
        const val INACTIVE_MAX = 0.70f

        val FONT_SIZES_SP = floatArrayOf(22f, 26f, 30f, 34f)
        val FONT_LABELS = listOf("S", "M", "L", "XL")
        val ALIGN_LABELS = listOf("Сдвиг", "По центру", "Без сдвига")
        val ANIM_LABELS = listOf("Обычная", "Плавная", "Резкая")
        val ANIM_DURATIONS_MS = intArrayOf(420, 620, 220)
        val GLOW_LABELS = listOf("Выкл", "Мягкое", "Неон (как в острове)")
        val FONT_STYLE_LABELS = listOf("Стандарт", "Моно", "Пиксельный", "Курсив")
        val TEXT_ALIGN_LABELS = listOf("По левому краю", "По центру")

        fun offsetKey(trackKey: String) = "offset_${trackKey.trim().lowercase()}"

        @Volatile private var instance: LyricsPrefs? = null
        fun get(context: Context): LyricsPrefs =
            instance ?: synchronized(this) {
                instance ?: LyricsPrefs(context).also { instance = it }
            }
    }
}
