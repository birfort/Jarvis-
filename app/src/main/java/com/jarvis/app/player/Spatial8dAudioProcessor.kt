package com.jarvis.app.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Лёгкий процессор 8D/16D для цепочки DefaultAudioSink (только 16-bit PCM, моно и стерео).
 *
 * Как это работает:
 *  - Центр стереобазы (mid) вращается между левым и правым ухом по синусоиде, а боковая составляющая (side)
 *    не трогается, поэтому стерео-картинка не схлопывается.
 *  - Панорама строится по закону постоянной мощности: угол θ = π/4 · (1 + depth · sin φ) ∈ [0, π/2],
 *    gL = √2 · cos θ, gR = √2 · sin θ. Так как cos² + sin² = 1, суммарная мощность mid при вращении не меняется,
 *    в центре (θ = π/4) усиление ровно 1, провалов громкости нет.
 *  - Фаза LFO хранится в экземпляре между вызовами queueInput(), поэтому на стыках буферов нет скачков и щелчков.
 *    Включение и выключение эффекта идёт через плавную рампу depth (0.25 с), при depth = 0 выход бит-в-бит равен входу.
 *  - Компенсация громкости ×1.15 при полной глубине (плавно по depth) + мягкий лимитер у потолка вместо жёсткого
 *    клиппинга: на громких мастерах нет хруста.
 *  - Частоты: 8D — 0.12 Гц, 16D — 0.25 Гц (или свои из шторки звука через [setRotationHz]). Процессор стоит ДО Sonic,
 *    поэтому приращение фазы делится на скорость воспроизведения: вращение идёт в реальном времени, а не во времени источника.
 *
 * Если формат не 16-bit PCM (или каналов больше двух), процессор неактивен ([isProcessing] = false) и звук идёт мимо него.
 */
@UnstableApi
class Spatial8dAudioProcessor : BaseAudioProcessor() {

    @Volatile private var mode: Int = MODE_OFF
    @Volatile private var speedFactor: Float = 1f
    @Volatile private var rotationHz: Float = 0f

    private var sampleRate = 44100
    private var inChannels = 2
    private var phase = 0.0
    private var depth = 0f

    /** 0 — выключено, 1 — 8D, 2 — 16D. */
    /** Азимут от гироскопа, рад; NaN = обычное вращение. */
    @Volatile var azimuth = Float.NaN
    private var pan = 0.0

    fun setMode(value: Int) {
        mode = value.coerceIn(MODE_OFF, MODE_16D)
    }

    /** Скорость воспроизведения (PlaybackParameters.speed): нужна, чтобы частота вращения не плыла вместе со скоростью. */
    fun setPlaybackSpeed(speed: Float) {
        speedFactor = speed.coerceIn(0.25f, 4f)
    }

    /** Частота вращения в Гц (0.05..2). 0 — брать по режиму: 8D 0.12 Гц, 16D 0.25 Гц. */
    fun setRotationHz(hz: Float) {
        rotationHz = if (hz <= 0f) 0f else hz.coerceIn(0.05f, 2f)
    }

    /** true, если процессор настроен на текущий формат и реально стоит в цепочке. */
    fun isProcessing(): Boolean = isActive()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 1..2) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        inChannels = inputAudioFormat.channelCount
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frameBytes = 2 * inChannels
        val frames = inputBuffer.remaining() / frameBytes
        if (frames <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        val out = replaceOutputBuffer(frames * 4)
        val currentMode = mode
        val target = if (currentMode == MODE_OFF) 0f else 1f

        // Быстрый путь: эффект выключен и рампа дошла до нуля — просто копируем (моно разворачиваем в стерео)
        if (depth == 0f && target == 0f) {
            if (inChannels == 2) {
                val savedLimit = inputBuffer.limit()
                inputBuffer.limit(inputBuffer.position() + frames * 4)
                out.put(inputBuffer)
                inputBuffer.limit(savedLimit)
            } else {
                for (i in 0 until frames) {
                    val s = inputBuffer.getShort()
                    out.putShort(s)
                    out.putShort(s)
                }
            }
            out.flip()
            return
        }

        val hz = when {
            rotationHz > 0f -> rotationHz.toDouble()
            currentMode == MODE_16D -> HZ_16D
            else -> HZ_8D
        }
        val phaseInc = TWO_PI * hz / (sampleRate * speedFactor.toDouble())
        val depthStep = 1f / (sampleRate * RAMP_SECONDS)
        var ph = phase
        var d = depth
        val stereo = inChannels == 2

        for (i in 0 until frames) {
            val l = inputBuffer.getShort() * INV_32768
            val r = if (stereo) inputBuffer.getShort() * INV_32768 else l

            d = if (d < target) minOf(target, d + depthStep) else maxOf(target, d - depthStep)
            ph += phaseInc
            if (ph >= TWO_PI) ph -= TWO_PI

            val az = azimuth
            pan += ((if (az.isNaN()) sin(ph) else sin(az.toDouble())) - pan) * 0.001
            val theta = QUARTER_PI * (1.0 + d * pan)
            val gL = (SQRT2 * cos(theta)).toFloat()
            val gR = (SQRT2 * sin(theta)).toFloat()
            val mid = (l + r) * 0.5f
            val side = (l - r) * 0.5f
            val comp = 1f + COMP_EXTRA * d

            out.putShort(toPcm(softLimit((mid * gL + side) * comp)))
            out.putShort(toPcm(softLimit((mid * gR - side) * comp)))
        }
        phase = ph
        depth = d
        out.flip()
    }

    // Фазу и глубину при flush (перемотка) не сбрасываем: после seek панорама продолжает вращаться плавно
    override fun onFlush() {
    }

    override fun onReset() {
        phase = 0.0
        depth = 0f
    }

    private fun softLimit(x: Float): Float {
        val a = abs(x)
        if (a <= KNEE) return x
        val y = KNEE + (1f - KNEE) * tanh((a - KNEE) / (1f - KNEE))
        return if (x < 0f) -y else y
    }

    private fun toPcm(x: Float): Short = (x * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()

    private companion object {
        const val MODE_OFF = 0
        const val MODE_16D = 2
        const val HZ_8D = 0.12
        const val HZ_16D = 0.25
        const val RAMP_SECONDS = 0.25f
        const val COMP_EXTRA = 0.15f
        const val KNEE = 0.85f
        const val INV_32768 = 1f / 32768f
        const val TWO_PI = 2.0 * PI
        const val QUARTER_PI = PI / 4.0
        val SQRT2 = Math.sqrt(2.0)
    }
}
