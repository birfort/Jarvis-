package com.jarvis.app.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Стерео-реверберация (Freeverb / Schroeder) для цепочки DefaultAudioSink, 16-bit PCM.
 *
 * На каждый канал: 4 параллельных comb-фильтра с демпфированием и 2 allpass подряд. Силой управляет [setMix] (0..1),
 * значение сглаживается по-сэмплово, поэтому ползунок в шторке звука не щёлкает. Когда реверб выключен и хвост
 * затух, линии задержки очищаются, а буфер копируется без обработки.
 *
 * Стоит в цепочке после [Spatial8dAudioProcessor]: хвост реверберации вращается вместе с панорамой.
 * Если формат не поддерживается, процессор неактивен ([isProcessing] = false), и AudioFxEngine включает
 * системный PresetReverb как запасной вариант.
 */
@UnstableApi
class ReverbAudioProcessor : BaseAudioProcessor() {

    @Volatile private var mix: Float = 0f

    private var sampleRate = 44100
    private var inChannels = 2

    private var combsL: Array<CombFilter> = emptyArray()
    private var combsR: Array<CombFilter> = emptyArray()
    private var allpassL: Array<AllpassFilter> = emptyArray()
    private var allpassR: Array<AllpassFilter> = emptyArray()
    private var mixSmooth = 0f
    private var dirty = false

    /** Доля реверба 0..1 (0 — выключен). */
    /** Временная добавка (кассета): пользовательский mix не трогаем. */
    @Volatile var boost = 0f

    fun setMix(value: Float) {
        mix = value.coerceIn(0f, 1f)
    }

    /** true, если процессор настроен на текущий формат и реально стоит в цепочке. */
    fun isProcessing(): Boolean = isActive()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 1..2) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        inChannels = inputAudioFormat.channelCount
        build()
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
    }

    /** Длины линий задержки заданы для 44.1 кГц и пересчитываются под текущую частоту дискретизации. */
    private fun build() {
        val k = sampleRate / 44100.0
        fun len(base: Int, spread: Int) = ((base + spread) * k).toInt().coerceAtLeast(8)
        combsL = Array(COMB_TUNING.size) { CombFilter(len(COMB_TUNING[it], 0)) }
        combsR = Array(COMB_TUNING.size) { CombFilter(len(COMB_TUNING[it], STEREO_SPREAD)) }
        allpassL = Array(ALLPASS_TUNING.size) { AllpassFilter(len(ALLPASS_TUNING[it], 0)) }
        allpassR = Array(ALLPASS_TUNING.size) { AllpassFilter(len(ALLPASS_TUNING[it], STEREO_SPREAD)) }
        mixSmooth = 0f
        dirty = false
    }

    private fun clear() {
        for (c in combsL) c.clear()
        for (c in combsR) c.clear()
        for (a in allpassL) a.clear()
        for (a in allpassR) a.clear()
        mixSmooth = 0f
        dirty = false
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frameBytes = 2 * inChannels
        val frames = inputBuffer.remaining() / frameBytes
        if (frames <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        val out = replaceOutputBuffer(frames * 4)
        val target = maxOf(mix, boost)
        val stereo = inChannels == 2

        for (i in 0 until frames) {
            val l = inputBuffer.getShort() * INV_32768
            val r = if (stereo) inputBuffer.getShort() * INV_32768 else l
            var oL = l
            var oR = r

            mixSmooth += (target - mixSmooth) * MIX_SMOOTH
            if (target <= 0f && mixSmooth < 1e-4f) {
                if (dirty) clear()
            } else {
                dirty = true
                val inL = l * REVERB_INPUT_GAIN
                val inR = r * REVERB_INPUT_GAIN
                var wetL = 0f
                var wetR = 0f
                for (c in combsL) wetL += c.process(inL)
                for (c in combsR) wetR += c.process(inR)
                for (a in allpassL) wetL = a.process(wetL)
                for (a in allpassR) wetR = a.process(wetR)
                val wet = mixSmooth * 0.42f
                val dry = 1f - mixSmooth * 0.18f
                oL = l * dry + wetL * wet
                oR = r * dry + wetR * wet
            }
            out.putShort(toPcm(oL))
            out.putShort(toPcm(oR))
        }
        out.flip()
    }

    override fun onFlush() {
        clear()
    }

    override fun onReset() {
        clear()
    }

    private fun toPcm(x: Float): Short = (x.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()

    /** Comb-фильтр с демпфированием (low-pass в петле обратной связи). */
    private class CombFilter(size: Int) {
        private val buf = FloatArray(size)
        private var idx = 0
        private var store = 0f

        fun process(input: Float): Float {
            val output = buf[idx]
            store = output * (1f - COMB_DAMP) + store * COMB_DAMP
            buf[idx] = input + store * COMB_FEEDBACK
            if (++idx >= buf.size) idx = 0
            return output
        }

        fun clear() {
            buf.fill(0f)
            idx = 0
            store = 0f
        }
    }

    /** Allpass-фильтр Schroeder: размывает отражения, не меняя АЧХ. */
    private class AllpassFilter(size: Int) {
        private val buf = FloatArray(size)
        private var idx = 0

        fun process(input: Float): Float {
            val bufOut = buf[idx]
            val output = -input + bufOut
            buf[idx] = input + bufOut * ALLPASS_FEEDBACK
            if (++idx >= buf.size) idx = 0
            return output
        }

        fun clear() {
            buf.fill(0f)
            idx = 0
        }
    }

    private companion object {
        const val INV_32768 = 1f / 32768f
        const val MIX_SMOOTH = 0.0005f
        const val REVERB_INPUT_GAIN = 0.12f
        const val COMB_FEEDBACK = 0.84f
        const val COMB_DAMP = 0.2f
        const val ALLPASS_FEEDBACK = 0.5f
        const val STEREO_SPREAD = 23
        val COMB_TUNING = intArrayOf(1116, 1188, 1277, 1356)
        val ALLPASS_TUNING = intArrayOf(556, 441)
    }
}
