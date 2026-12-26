package com.jarvis.app.player

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs

object AudioEnergyBus {
    @Volatile private var bassV = 0f
    @Volatile private var beatAt = 0L
    @Volatile private var updatedAt = 0L

    /** Гаснет сам за 0.3 с, если звук перестал идти (пауза). */
    val bass: Float get() = bassV * (1f - (SystemClock.uptimeMillis() - updatedAt) / 300f).coerceIn(0f, 1f)
    val beatPulse: Float get() = (1f - (SystemClock.uptimeMillis() - beatAt) / 180f).coerceIn(0f, 1f)

    internal fun publish(level: Float) {
        val now = SystemClock.uptimeMillis()
        if (level > 0.08f && level > bassV * 1.35f && now - beatAt > 250) beatAt = now
        bassV += (level - bassV) * 0.3f
        updatedAt = now
    }
}

/** Pass-through: звук не меняет, только меряет бас (однополюсный ФНЧ ~180 Гц), без аллокаций. */
@UnstableApi
class AudioEnergyTap : BaseAudioProcessor() {
    private var low = 0f
    private var k = 0.025f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        k = (6.283f * 180f / inputAudioFormat.sampleRate).coerceAtMost(1f)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val n = inputBuffer.remaining()
        if (n == 0) return
        var sum = 0f
        var i = inputBuffer.position()
        while (i + 1 < inputBuffer.limit()) {
            low += k * (inputBuffer.getShort(i) / 32768f - low)
            sum += abs(low)
            i += 2
        }
        AudioEnergyBus.publish(sum / (n / 2).coerceAtLeast(1))
        replaceOutputBuffer(n).put(inputBuffer).flip()
    }
}
