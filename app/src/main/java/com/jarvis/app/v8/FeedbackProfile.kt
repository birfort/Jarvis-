package com.jarvis.app.v8

import android.os.SystemClock
import com.jarvis.app.JarvisApp
import com.jarvis.app.island.IslandHaptics
import com.jarvis.app.voice.SoundEvent

/**
 * v8.0: единый профиль звуков и виброотклика. Один переключатель в настройках управляет
 * микро-звуками интерфейса и вибрацией при срабатывании макросов, свайпах Острова и смене эмоций Бипа.
 */
object FeedbackProfile {
    enum class Event { MACRO, SWIPE, EMOTION, TAP }

    private var app: JarvisApp? = null
    private var lastEmotionAt = 0L

    fun init(a: JarvisApp) {
        app = a
    }

    /** По умолчанию включено. Выключатель глушит и вибрацию, и звуки интерфейса. */
    fun enabled(): Boolean = app?.prefs?.rawString("fb_master", "1") != "0"

    fun setEnabled(on: Boolean) {
        app?.prefs?.setRawString("fb_master", if (on) "1" else "0")
    }

    fun fire(e: Event) {
        val a = app ?: return
        if (!enabled()) return
        try {
            when (e) {
                Event.MACRO -> {
                    IslandHaptics.tap()
                    a.sounds.play(SoundEvent.ACTIVATE, withVibration = false)
                }
                Event.SWIPE -> {
                    IslandHaptics.swipe()
                    IslandHaptics.sound()
                }
                Event.EMOTION -> {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastEmotionAt < 1800L) return
                    lastEmotionAt = now
                    IslandHaptics.tap()
                }
                Event.TAP -> IslandHaptics.tap()
            }
        } catch (_: Exception) {
        }
    }
}
