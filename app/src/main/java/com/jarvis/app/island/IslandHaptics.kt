package com.jarvis.app.island

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Тактильный отклик и лёгкие звуки. Всё с главными выключателями и защитой от ошибок. */
object IslandHaptics {
    private var appCtx: Context? = null
    private var vib: Vibrator? = null
    private val main = Handler(Looper.getMainLooper())

    @Suppress("DEPRECATION")
    fun init(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        vib = try {
            if (Build.VERSION.SDK_INT >= 31) app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            else app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } catch (_: Exception) {
            null
        }
    }

    private fun enabled(): Boolean =
        com.jarvis.app.v8.FeedbackProfile.enabled() && IslandPrefs.b("hapOn") && IslandPrefs.s("hapStyle") != "off"

    private fun play(strong: Boolean) {
        if (!enabled()) return
        val v = vib ?: return
        try {
            if (!v.hasVibrator()) return
            val effect = when {
                strong -> VibrationEffect.createWaveform(longArrayOf(0, 40, 90, 40, 90, 70), -1)
                IslandPrefs.s("hapStyle") == "double" -> VibrationEffect.createWaveform(longArrayOf(0, 20, 60, 20), -1)
                IslandPrefs.s("hapStyle") == "soft" -> VibrationEffect.createOneShot(35L, 70)
                Build.VERSION.SDK_INT >= 29 -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                else -> VibrationEffect.createOneShot(18L, 200)
            }
            v.vibrate(effect)
        } catch (_: Exception) {
        }
    }

    fun tap() = play(false)

    fun swipe() = play(false)

    fun alert() {
        play(true)
        sound()
    }

    /** Короткий отклик на появление карточки. */
    fun onShow(kind: Kind) {
        when (kind) {
            Kind.ALARM, Kind.CALL, Kind.AIRALERT -> alert()
            Kind.ANSWER, Kind.MESSAGE, Kind.LOOKUP, Kind.TRACKID, Kind.OTP -> {
                play(false)
                sound()
            }
            else -> {}
        }
    }

    /** Sci-fi писк только когда телефон не в беззвучном режиме и не в «Не беспокоить». */
    fun sound() {
        if (!com.jarvis.app.v8.FeedbackProfile.enabled() || !IslandPrefs.b("sfx")) return
        val c = appCtx ?: return
        try {
            val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return
            val tg = ToneGenerator(AudioManager.STREAM_SYSTEM, 30)
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 110)
            main.postDelayed({ try { tg.release() } catch (_: Exception) {} }, 400)
        } catch (_: Exception) {
        }
    }
}
