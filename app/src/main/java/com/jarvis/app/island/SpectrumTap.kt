package com.jarvis.app.island

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.os.SystemClock
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Живой спектр общего аудиовыхода (Visualizer) и детекторы по положительному спектральному потоку:
 * бочка (50–120 Гц), снейр/клэп (180–400 Гц и 1.5–4 кГц одновременно), хай-хэты (6–12 кГц),
 * плюс вокальный шлюз (300–3400 Гц против баса) и пики слогов. Гул баса без новых ударов потока не даёт.
 */
object SpectrumTap {
    const val VOICE_BINS = 12

    @Volatile var bands: FloatArray = FloatArray(6)
        private set
    @Volatile var active: Boolean = false
        private set
    /** Момент последней бочки (SystemClock.uptimeMillis) и её сила 0.25..1. */
    @Volatile var beatAt: Long = -10_000L
        private set
    @Volatile var beatStrength: Float = 0f
        private set
    @Volatile var snareAt: Long = -10_000L
        private set
    @Volatile var snareStrength: Float = 0f
        private set
    @Volatile var hatAt: Long = -10_000L
        private set
    @Volatile var hatStrength: Float = 0f
        private set
    /** Оценка темпа трека по бочке, 70..180. */
    @Volatile var bpm: Float = 105f
        private set
    /** Счётчик слоговых пиков вокала (300–3400 Гц). */
    @Volatile var syllables: Long = 0L
        private set
    /** v7.0: общий уровень голосового диапазона 300–3400 Гц, 0..1 (с мгновенной атакой и плавным спадом). */
    @Volatile var voiceLevel: Float = 0f
        private set
    /** v7.0: 12 полос голосового диапазона 300–3400 Гц (логарифмическая сетка) для рамки-эквалайзера. */
    @Volatile var voiceBins: FloatArray = FloatArray(VOICE_BINS)
        private set
    /** Момент (uptimeMillis), когда в голосовом диапазоне последний раз была заметная энергия. */
    @Volatile var voiceSeenAt: Long = -10_000L
        private set
    /** Пока true, обычные вызовы stop() (плеер, Бип) не гасят анализатор: идёт звонок. */
    @Volatile var hold: Boolean = false
    @Volatile private var lastVocalAt: Long = -10_000L
    @Volatile private var bpmValid = false

    private var viz: Visualizer? = null
    /** Не null — анализатор нужен, но экран погашен: запустим после включения. */
    private var pending: Context? = null
    private val beats = ArrayList<Long>()

    /** Детектор всплеска: положительный поток энергии полосы выше адаптивного порога. */
    private class Onset(val cooldownMs: Long, val floor: Float) {
        var prev = 0f
        var avg = 0f
        var last = -10_000L

        /** Возвращает силу всплеска 0.25..1 или 0, если всплеска нет. */
        fun update(e: Float, now: Long, th: Float): Float {
            val flux = max(0f, e - prev)
            prev = e
            avg += (flux - avg) * 0.12f
            val limit = avg * th * 2f + floor
            if (flux > limit && now - last >= cooldownMs) {
                last = now
                return (flux * 4f).coerceIn(0.25f, 1f)
            }
            return 0f
        }
    }

    private val kick = Onset(180L, 0.035f)
    private val snareLow = Onset(150L, 0.03f)
    private val snareHigh = Onset(150L, 0.02f)
    private val hat = Onset(70L, 0.02f)
    private val syl = Onset(90L, 0.02f)

    private val listener = object : Visualizer.OnDataCaptureListener {
        override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}

        override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
            if (fft == null || fft.size < 16) return
            val n = fft.size / 2
            val edges = intArrayOf(1, 2, 4, 8, 16, 32, max(40, n))
            val out = FloatArray(6)
            val old = bands
            for (b in 0 until 6) {
                var sum = 0f
                var cnt = 0
                val hi = min(edges[b + 1], n)
                for (k in edges[b] until hi) {
                    val re = fft[2 * k].toInt().toFloat()
                    val im = fft[2 * k + 1].toInt().toFloat()
                    sum += sqrt(re * re + im * im)
                    cnt++
                }
                val raw = if (cnt == 0) 0f else (sum / cnt / 55f).coerceIn(0f, 1f)
                out[b] = max(raw, old[b] * 0.82f)
            }
            bands = out
            analyse(fft, n, samplingRate)
        }
    }

    /** Средняя амплитуда в диапазоне частот (Гц); частота бина = (rate / 2) / n, rate в миллигерцах. */
    private fun band(fft: ByteArray, n: Int, df: Float, loHz: Float, hiHz: Float): Float {
        val lo = max(1, (loHz / df).toInt())
        val hi = min(n - 1, max(lo, (hiHz / df).toInt()))
        var sum = 0f
        var cnt = 0
        for (k in lo..hi) {
            val re = fft[2 * k].toInt().toFloat()
            val im = fft[2 * k + 1].toInt().toFloat()
            sum += sqrt(re * re + im * im)
            cnt++
        }
        return if (cnt == 0) 0f else (sum / cnt / 60f).coerceIn(0f, 1f)
    }

    private fun analyse(fft: ByteArray, n: Int, samplingMilliHz: Int) {
        val rate = if (samplingMilliHz > 0) samplingMilliHz / 1000f else 44100f
        val df = rate / 2f / n
        val now = SystemClock.uptimeMillis()
        val th = IslandPrefs.f("beatTh").coerceIn(1.1f, 2.5f)

        // бочка 50–120 Гц
        val k = kick.update(band(fft, n, df, 50f, 120f), now, th)
        if (k > 0f) {
            beatStrength = k
            beatAt = now
            registerBeat(now)
        }
        // снейр / клэп: всплеск в двух полосах сразу
        val sLow = snareLow.update(band(fft, n, df, 180f, 400f), now, th)
        val sHigh = snareHigh.update(band(fft, n, df, 1500f, 4000f), now, th)
        if (sLow > 0f && sHigh > 0f) {
            snareStrength = max(sLow, sHigh)
            snareAt = now
        }
        // хай-хэты 6–12 кГц
        val h = hat.update(band(fft, n, df, 6000f, 12000f), now, th)
        if (h > 0f) {
            hatStrength = h
            hatAt = now
        }
        // вокальный шлюз: голосовой диапазон против баса
        val voice = band(fft, n, df, 300f, 3400f)
        updateVoice(fft, n, df, voice, now)
        val bass = band(fft, n, df, 20f, 250f)
        if (voice > 0.05f && voice > bass * 0.3f) lastVocalAt = now
        if (syl.update(voice, now, th) > 0f && now - lastVocalAt <= 1100L) syllables++
    }

    /** v7.0: общий голосовой уровень и 12 полос 300–3400 Гц (логарифмически) с мягким спадом. */
    private fun updateVoice(fft: ByteArray, n: Int, df: Float, voice: Float, now: Long) {
        val old = voiceBins
        val out = FloatArray(VOICE_BINS)
        val ratio = Math.pow((3400.0 / 300.0), 1.0 / VOICE_BINS).toFloat()
        var lo = 300f
        for (i in 0 until VOICE_BINS) {
            val hi = lo * ratio
            val raw = band(fft, n, df, lo, hi)
            out[i] = max((raw * 1.6f).coerceIn(0f, 1f), old[i] * 0.80f)
            lo = hi
        }
        voiceBins = out
        val lvl = (voice * 2.2f).coerceIn(0f, 1f)
        voiceLevel = max(lvl, voiceLevel * 0.86f)
        if (lvl > 0.04f) voiceSeenAt = now
    }

    private fun registerBeat(now: Long) {
        beats.add(now)
        while (beats.size > 8) beats.removeAt(0)
        if (beats.size < 4) return
        val gaps = ArrayList<Long>()
        for (i in 1 until beats.size) gaps += beats[i] - beats[i - 1]
        gaps.sort()
        val median = gaps[gaps.size / 2].coerceAtLeast(200L)
        var est = 60000f / median
        while (est < 70f) est *= 2f
        while (est > 180f) est /= 2f
        bpm = bpm * 0.85f + est * 0.15f
        bpmValid = true
    }

    /** Темп уже оценён по нескольким ударам и бит идёт прямо сейчас. */
    fun bpmKnown(now: Long): Boolean = active && bpmValid && now - beatAt < 4000L

    /** Есть ли вокал: пауза дольше 1.1 с замораживает продвижение текста. Без анализа считаем, что вокал есть. */
    fun vocalActive(now: Long): Boolean = !active || now - lastVocalAt <= 1100L

    fun start(ctx: Context, force: Boolean = false) {
        if (active || (!force && !IslandPrefs.b("spectrum"))) return
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        if (!com.jarvis.app.v8.PowerGate.screenOn) {
            pending = ctx.applicationContext
            return
        }
        var v0: Visualizer? = null
        try {
            val v = Visualizer(0)
            v0 = v
            v.enabled = false
            val range = Visualizer.getCaptureSizeRange()
            v.captureSize = min(range[1], 1024).coerceAtLeast(range[0])
            v.setDataCaptureListener(listener, Visualizer.getMaxCaptureRate(), false, true)
            v.enabled = true
            viz = v
            active = true
            lastVocalAt = SystemClock.uptimeMillis()
        } catch (_: Exception) {
            // v ещё не в viz: освобождаем явно, иначе нативный объект утечёт
            try { v0?.release() } catch (_: Exception) {}
            stop(true)
        }
    }

    /** Экран погашен: освобождаем Visualizer и запоминаем, что он был нужен. */
    fun suspendForScreenOff(ctx: Context) {
        if (!active) return
        stop(true)
        pending = ctx.applicationContext
    }

    fun resumeAfterScreenOn() {
        val c = pending ?: return
        pending = null
        start(c, force = true)
    }

    fun stop(force: Boolean = false) {
        if (hold && !force) return
        pending = null
        try { viz?.enabled = false } catch (_: Exception) {}
        try { viz?.release() } catch (_: Exception) {}
        viz = null
        active = false
        bands = FloatArray(6)
        voiceLevel = 0f
        voiceBins = FloatArray(VOICE_BINS)
        beats.clear()
        bpm = 105f
        bpmValid = false
        beatAt = -10_000L
        snareAt = -10_000L
        hatAt = -10_000L
    }

    /** Импульс бочки: атака 30 мс до силы, затем спад около 130 мс. */
    fun pulse(now: Long): Float {
        val age = now - beatAt
        if (age < 0 || age > 220) return 0f
        return if (age < 30) beatStrength * age / 30f else beatStrength * exp(-(age - 30) / 45f)
    }

    /** Снейр: яркость и амплитуда волны, спад около 240 мс. */
    fun snarePulse(now: Long): Float {
        val age = now - snareAt
        if (age < 0 || age > 400) return 0f
        return snareStrength * exp(-age / 90f)
    }

    /** Хай-хэты: мелкая рябь, спад около 130 мс. */
    fun hatPulse(now: Long): Float {
        val age = now - hatAt
        if (age < 0 || age > 250) return 0f
        return hatStrength * exp(-age / 50f)
    }
}
