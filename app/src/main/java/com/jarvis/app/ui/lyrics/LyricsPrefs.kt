package com.jarvis.app.ui.lyrics

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Настройки экрана текста песни Dotify поверх SharedPreferences("dotify_lyrics_prefs").
 * Глобальные (для всех треков): syncMode, fontSizeStep, alignStyle, animStyle — реактивные StateFlow.
 * Индивидуальное смещение по трекам: getTrackOffsetMs / setTrackOffsetMs.
 *
 * Используй [LyricsPrefs.get] — один общий экземпляр, чтобы все экраны видели одни и те же потоки.
 */
class LyricsPrefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _syncMode = MutableStateFlow(
        runCatching { LyricsHighlightMode.valueOf(sp.getString(K_SYNC, null) ?: "WORD") }
            .getOrDefault(LyricsHighlightMode.WORD)
    )
    val syncMode: StateFlow<LyricsHighlightMode> = _syncMode.asStateFlow()

    private val _fontSizeStep = MutableStateFlow(sp.getInt(K_FONT, 1).coerceIn(0, 4))
    /** 0..4 -> XS, S, M, L, XL (20, 24, 28, 32, 36 sp). */
    val fontSizeStep: StateFlow<Int> = _fontSizeStep.asStateFlow()

    private val _alignStyle = MutableStateFlow(sp.getInt(K_ALIGN, 0).coerceIn(0, 2))
    /** 0 — «Сдвиг», 1 — «По центру», 2 — «Без сдвига». */
    val alignStyle: StateFlow<Int> = _alignStyle.asStateFlow()

    private val _animStyle = MutableStateFlow(sp.getInt(K_ANIM, 0).coerceIn(0, 2))
    /** 0 — «Обычная» (420 мс), 1 — «Плавная» (620 мс), 2 — «Резкая» (220 мс). */
    val animStyle: StateFlow<Int> = _animStyle.asStateFlow()

    fun setSyncMode(mode: LyricsHighlightMode) {
        _syncMode.value = mode
        sp.edit().putString(K_SYNC, mode.name).apply()
    }

    fun setFontSizeStep(step: Int) {
        val v = step.coerceIn(0, 4)
        _fontSizeStep.value = v
        sp.edit().putInt(K_FONT, v).apply()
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

    /** Сохранённое смещение трека; для ненастроенных треков — 0L. */
    fun getTrackOffsetMs(trackKey: String): Long = sp.getLong(offsetKey(trackKey), 0L)

    /** Сохраняет смещение трека; значение 0L удаляет ключ. */
    fun setTrackOffsetMs(trackKey: String, offsetMs: Long) {
        val e = sp.edit()
        if (offsetMs == 0L) e.remove(offsetKey(trackKey)) else e.putLong(offsetKey(trackKey), offsetMs)
        e.apply()
    }

    companion object {
        const val PREFS_NAME = "dotify_lyrics_prefs"
        private const val K_SYNC = "sync_mode"
        private const val K_FONT = "font_size_step"
        private const val K_ALIGN = "align_style"
        private const val K_ANIM = "anim_style"

        val FONT_SIZES_SP = floatArrayOf(20f, 24f, 28f, 32f, 36f)
        val FONT_LABELS = listOf("XS", "S", "M", "L", "XL")
        val ALIGN_LABELS = listOf("Сдвиг", "По центру", "Без сдвига")
        val ANIM_LABELS = listOf("Обычная", "Плавная", "Резкая")
        val ANIM_DURATIONS_MS = intArrayOf(420, 620, 220)

        fun offsetKey(trackKey: String) = "offset_${trackKey.trim().lowercase()}"

        @Volatile private var instance: LyricsPrefs? = null
        fun get(context: Context): LyricsPrefs =
            instance ?: synchronized(this) {
                instance ?: LyricsPrefs(context).also { instance = it }
            }
    }
}
