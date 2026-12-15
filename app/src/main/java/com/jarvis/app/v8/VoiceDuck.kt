package com.jarvis.app.v8

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/**
 * v8.0: бесшовный голосовой вызов. Пока идёт голосовой ввод (свайп вниз по Острову или слово «Джарвис»)
 * и пока Джарвис отвечает через Edge-TTS, системная музыка приглушается (AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
 * и сама возвращается. Страховка: фокус отпускается через [FAILSAFE_MS] в любом случае.
 */
object VoiceDuck {
    private const val FAILSAFE_MS = 30_000L
    private val main = Handler(Looper.getMainLooper())
    private var request: AudioFocusRequest? = null
    private var held = false
    private var appCtx: Context? = null
    private val failsafe = Runnable { releaseNow() }
    private val delayedRelease = Runnable { releaseNow() }

    private val listener = AudioManager.OnAudioFocusChangeListener { }

    fun acquire(ctx: Context) {
        main.post {
            appCtx = ctx.applicationContext
            main.removeCallbacks(delayedRelease)
            main.removeCallbacks(failsafe)
            if (!held) {
                try {
                    val am = ctx.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        .setOnAudioFocusChangeListener(listener, main)
                        .setWillPauseWhenDucked(false)
                        .build()
                    held = am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                    request = if (held) req else null
                } catch (_: Exception) {
                    held = false
                }
            }
            main.postDelayed(failsafe, FAILSAFE_MS)
        }
    }

    /** Отпустить через [afterMs]: пауза между фразами не должна «дёргать» громкость музыки. */
    fun release(afterMs: Long = 600L) {
        main.post {
            main.removeCallbacks(delayedRelease)
            main.postDelayed(delayedRelease, afterMs)
        }
    }

    private fun releaseNow() {
        main.removeCallbacks(failsafe)
        val c = appCtx ?: return
        val r = request
        if (held && r != null) {
            try {
                (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(r)
            } catch (_: Exception) {
            }
        }
        held = false
        request = null
    }
}
