package com.jarvis.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import com.jarvis.app.JarvisApp
import kotlin.math.PI
import kotlin.math.sin

enum class SoundEvent { ACTIVATE, LISTEN, SUCCESS, ERROR, STOP, BOOT }

/**
 * Короткие сигналы синтезируются в PCM. Чужую музыку не останавливают:
 * USAGE_ASSISTANCE_SONIFICATION и, для заставки, короткое приглушение (duck).
 */
class SoundFx(context: Context) {
    private val app = context.applicationContext as JarvisApp
    private val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun play(event: SoundEvent, withVibration: Boolean = true) {
        // v8.0: общий переключатель звуков и отклика
        if (!com.jarvis.app.v8.FeedbackProfile.enabled()) return
        val theme = app.prefs.soundTheme()
        if (theme != "off") {
            val custom = app.prefs.customSound(event.name.lowercase())
            if (custom.isNotBlank()) playUri(custom) else synth(event, theme)
        }
        if (withVibration && app.prefs.vibration()) vibrate(event)
    }

    private fun playUri(uri: String) {
        Thread {
            try {
                val player = MediaPlayer()
                player.setAudioAttributes(sonification())
                player.setDataSource(app, Uri.parse(uri))
                player.setOnCompletionListener {
                    it.release()
                }
                player.setOnErrorListener { mp, _, _ ->
                    mp.release()
                    true
                }
                player.prepare()
                player.setVolume(app.prefs.effectVolume(), app.prefs.effectVolume())
                player.start()
            } catch (_: Exception) {
                synth(SoundEvent.ERROR, "minimal")
            }
        }.start()
    }

    private fun synth(event: SoundEvent, theme: String) {
        val vol = app.prefs.effectVolume()
        if (vol <= 0.01f) return
        val tones = tones(event, theme)
        val duck = event == SoundEvent.BOOT
        Thread {
            var focus: AudioFocusRequest? = null
            try {
                if (duck && Build.VERSION.SDK_INT >= 26) {
                    focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(sonification())
                        .build()
                    audio.requestAudioFocus(focus)
                }
                render(tones, vol)
            } catch (_: Exception) {
            } finally {
                if (focus != null && Build.VERSION.SDK_INT >= 26) {
                    audio.abandonAudioFocusRequest(focus)
                }
            }
        }.start()
    }

    private fun tones(event: SoundEvent, theme: String): List<Tone> {
        val soft = theme == "soft"
        val mini = theme == "minimal"
        return when (event) {
            SoundEvent.ACTIVATE -> if (mini) listOf(Tone(880.0, 0.05)) else listOf(Tone(if (soft) 523.0 else 440.0, 0.09), Tone(if (soft) 659.0 else 880.0, 0.12))
            SoundEvent.LISTEN -> listOf(Tone(if (soft) 494.0 else 660.0, if (mini) 0.04 else 0.07))
            SoundEvent.SUCCESS -> if (mini) listOf(Tone(988.0, 0.05)) else listOf(Tone(if (soft) 587.0 else 784.0, 0.08), Tone(if (soft) 784.0 else 1174.0, 0.11))
            SoundEvent.ERROR -> listOf(Tone(if (soft) 196.0 else 180.0, 0.1), Tone(if (soft) 146.0 else 120.0, 0.14))
            SoundEvent.STOP -> listOf(Tone(if (mini) 440.0 else 220.0, 0.08))
            SoundEvent.BOOT -> if (mini) listOf(Tone(440.0, 0.08), Tone(660.0, 0.1)) else listOf(
                Tone(220.0, 0.16),
                Tone(330.0, 0.16),
                Tone(440.0, 0.22),
                Tone(660.0, 0.28)
            )
        }
    }

    private fun render(tones: List<Tone>, volume: Float) {
        val rate = 44100
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(rate / 5)
        val track = AudioTrack.Builder()
            .setAudioAttributes(sonification())
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(min)
            .build()
        track.setVolume(volume.coerceIn(0f, 1f))
        track.play()
        for (tone in tones) {
            val samples = (rate * tone.seconds).toInt().coerceAtLeast(1)
            val pcm = ShortArray(samples)
            for (i in pcm.indices) {
                val env = envelope(i, samples)
                val wave = sin(2.0 * PI * tone.hz * i / rate)
                pcm[i] = (wave * env * 28000.0).toInt().coerceIn(-32767, 32767).toShort()
            }
            val bytes = ByteArray(pcm.size * 2)
            for (i in pcm.indices) {
                val v = pcm[i].toInt()
                bytes[i * 2] = (v and 0xff).toByte()
                bytes[i * 2 + 1] = ((v shr 8) and 0xff).toByte()
            }
            track.write(bytes, 0, bytes.size)
            if (tone != tones.last()) {
                val gap = ByteArray(rate / 40 * 2)
                track.write(gap, 0, gap.size)
            }
        }
        track.stop()
        track.release()
    }

    private fun envelope(i: Int, n: Int): Double {
        val attack = (n * 0.12).toInt().coerceAtLeast(1)
        val release = (n * 0.28).toInt().coerceAtLeast(1)
        val up = (i.toDouble() / attack).coerceAtMost(1.0)
        val down = ((n - i).toDouble() / release).coerceAtMost(1.0)
        return up * down
    }

    private fun vibrate(event: SoundEvent) {
        val vib = app.getSystemService(Vibrator::class.java) ?: return
        val pattern = when (event) {
            SoundEvent.ACTIVATE -> longArrayOf(0, 30, 40, 30)
            SoundEvent.LISTEN -> longArrayOf(0, 18)
            SoundEvent.SUCCESS -> longArrayOf(0, 20, 30, 20)
            SoundEvent.ERROR -> longArrayOf(0, 40, 50, 60)
            SoundEvent.STOP -> longArrayOf(0, 50)
            SoundEvent.BOOT -> longArrayOf(0, 20, 40, 20, 40, 40)
        }
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                vib.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(pattern, -1)
            }
        } catch (_: Exception) {
        }
    }

    private fun sonification() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private data class Tone(val hz: Double, val seconds: Double)
}
