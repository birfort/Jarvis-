package com.jarvis.app.island

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import kotlin.math.abs
import kotlin.math.sin

/** Что сейчас должна показывать неоновая рамка экрана. */
enum class GlowMode { OFF, NOTIFY, CALL }

/**
 * v7.0: состояние звонка из трёх независимых источников.
 * 1) TelephonyManager (GSM: RINGING / OFFHOOK), нужен READ_PHONE_STATE;
 * 2) AudioManager.mode (MODE_IN_CALL / MODE_IN_COMMUNICATION), опрос раз в 1,5 с;
 * 3) уведомления звонков из мессенджеров (Telegram, exteraGram, AyuGram, WhatsApp, Discord).
 * Если один источник недоступен, остальные продолжают работать.
 */
object CallWatcher {
    enum class State { IDLE, RINGING, ACTIVE }

    private val main = Handler(Looper.getMainLooper())
    private var ctx: Context? = null
    private var started = false

    @Volatile private var telephony = TelephonyManager.CALL_STATE_IDLE
    @Volatile private var audioActive = false
    @Volatile private var notifState = State.IDLE
    @Volatile private var notifPkg = ""
    @Volatile private var notifKey = ""
    @Volatile private var notifAt = 0L
    @Volatile private var activeSince = 0L
    @Volatile private var last = State.IDLE
    private var weStartedTap = false

    private var modernCb: Any? = null
    @Suppress("DEPRECATION")
    private var legacyCb: PhoneStateListener? = null

    private val poll = object : Runnable {
        override fun run() {
            val c = ctx ?: return
            val am = c.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val m = try { am?.mode ?: AudioManager.MODE_NORMAL } catch (_: Exception) { AudioManager.MODE_NORMAL }
            audioActive = m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION
            evaluate()
            if (started) main.postDelayed(this, 1500L)
        }
    }

    /** Состояние сейчас: звонящий телефон приоритетнее, затем разговор по любому из источников. */
    fun state(): State {
        val age = SystemClock.elapsedRealtime() - notifAt
        // страховка от «залипшей» рамки, если событие удаления уведомления потерялось
        val nRing = notifState == State.RINGING && age < 90_000L
        val nActive = notifState == State.ACTIVE && age < 6L * 3600_000L
        if (telephony == TelephonyManager.CALL_STATE_RINGING || nRing) return State.RINGING
        if (telephony == TelephonyManager.CALL_STATE_OFFHOOK || audioActive || nActive) return State.ACTIVE
        return State.IDLE
    }

    fun inCall(): Boolean = state() != State.IDLE

    /** Секунд с начала разговора (для виджета в острове). */
    fun activeSeconds(): Long = if (activeSince == 0L) 0L else (SystemClock.elapsedRealtime() - activeSince) / 1000L

    fun start(context: Context) {
        if (started) return
        val app = context.applicationContext
        ctx = app
        started = true
        registerTelephony(app)
        main.removeCallbacks(poll)
        main.post(poll)
    }

    fun stop() {
        started = false
        main.removeCallbacks(poll)
        val c = ctx
        try {
            val tm = c?.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            if (Build.VERSION.SDK_INT >= 31) {
                (modernCb as? TelephonyCallback)?.let { tm?.unregisterTelephonyCallback(it) }
            } else {
                @Suppress("DEPRECATION")
                legacyCb?.let { tm?.listen(it, PhoneStateListener.LISTEN_NONE) }
            }
        } catch (_: Exception) {
        }
        modernCb = null
        legacyCb = null
        telephony = TelephonyManager.CALL_STATE_IDLE
        audioActive = false
        notifState = State.IDLE
        evaluate()
    }

    /** Из IslandNotificationHub: входящий / активный звонок мессенджера или его завершение. */
    fun notifCall(pkg: String, key: String, state: State) {
        notifPkg = pkg
        notifKey = key
        notifState = state
        notifAt = SystemClock.elapsedRealtime()
        main.post { evaluate() }
    }

    /** Уведомление звонка удалено или перестало быть звонком. */
    fun notifRemoved(key: String) {
        if (key != notifKey || notifState == State.IDLE) return
        notifState = State.IDLE
        main.post { evaluate() }
    }

    private fun registerTelephony(app: Context) {
        if (app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return
        try {
            val tm = app.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
            if (Build.VERSION.SDK_INT >= 31) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        telephony = state
                        main.post { evaluate() }
                    }
                }
                tm.registerTelephonyCallback(app.mainExecutor, cb)
                modernCb = cb
            } else {
                @Suppress("DEPRECATION")
                val l = object : PhoneStateListener() {
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        telephony = state
                        main.post { evaluate() }
                    }
                }
                @Suppress("DEPRECATION")
                tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                legacyCb = l
            }
        } catch (_: Exception) {
            // без разрешения или на урезанной прошивке остаются аудио-режим и уведомления
        }
    }

    private fun evaluate() {
        val now = state()
        if (now == last) return
        val prev = last
        last = now
        if (now == State.ACTIVE && prev != State.ACTIVE) activeSince = SystemClock.elapsedRealtime()
        if (now == State.IDLE) activeSince = 0L
        manageTap(now)
        EdgeVoice.onCallState(now != State.IDLE)
        IslandHost.syncGlow()
    }

    /** Анализатор частот нужен только на время вызова; музыку и Бипа он не ломает. */
    private fun manageTap(now: State) {
        val c = ctx ?: return
        if (now == State.IDLE) {
            SpectrumTap.hold = false
            if (weStartedTap) {
                weStartedTap = false
                SpectrumTap.stop(true)
            }
        } else if (IslandPrefs.b("glowCall") && IslandPrefs.b("glowVoiceReact")) {
            SpectrumTap.hold = true
            if (!SpectrumTap.active) {
                SpectrumTap.start(c, force = true)
                weStartedTap = SpectrumTap.active
            }
        }
    }
}

/**
 * v7.0: единый источник голосового уровня для рамки.
 * Приоритет: голос Джарвиса (IslandBus.voiceLevel) → реальный спектр 300–3400 Гц из SpectrumTap →
 * резервный генератор речевой динамики, если прошивка не отдаёт аудиопоток GSM-звонка.
 */
object EdgeVoice {
    const val BINS = SpectrumTap.VOICE_BINS

    @Volatile var level: Float = 0f
        private set
    val bins = FloatArray(BINS)
    @Volatile var usingFallback: Boolean = false
        private set

    private var inCall = false
    private var smooth = 0f
    private var lastAt = 0L

    // генератор: фраза (слоги с огибающей) → пауза → следующая фраза
    private var phraseEnd = 0L
    private var phraseLen = 1000L
    private var pauseEnd = 0L
    private var syllableHz = 4f
    private var phraseAmp = 0.7f
    private var phase = 0f
    private var seed = 12345L

    fun onCallState(on: Boolean) {
        inCall = on
        if (!on) {
            smooth = 0f
            level = 0f
            java.util.Arrays.fill(bins, 0f)
        }
    }

    private fun rnd(): Float {
        seed = seed * 6364136223846793005L + 1442695040888963407L
        return ((seed ushr 33).toInt() and 0xFFFF) / 65535f
    }

    /**
     * Вызывается каждый кадр из отрисовки. [forceFallback] включает генератор без анализатора
     * (кнопка «Тест рамки звонка»), [allowFallback] разрешает его в реальном звонке.
     */
    fun update(nowMs: Long, forceFallback: Boolean, allowFallback: Boolean = true) {
        val dt = if (lastAt == 0L) 0.016f else ((nowMs - lastAt) / 1000f).coerceIn(0.001f, 0.1f)
        lastAt = nowMs

        val jarvis = IslandBus.voiceLevel
        val tap = SpectrumTap
        val realFresh = tap.active && SystemClock.uptimeMillis() - tap.voiceSeenAt < 1500L

        val target: Float
        when {
            jarvis > 0.02f -> {
                usingFallback = false
                target = jarvis.coerceIn(0f, 1f)
                synthBins(target, dt)
            }
            realFresh && !forceFallback -> {
                usingFallback = false
                target = tap.voiceLevel
                val src = tap.voiceBins
                for (i in 0 until BINS) bins[i] = src[i]
            }
            (inCall && allowFallback) || forceFallback -> {
                usingFallback = true
                target = speech(nowMs, dt)
                synthBins(target, dt)
            }
            else -> {
                usingFallback = false
                target = 0f
                for (i in 0 until BINS) bins[i] *= 0.85f
            }
        }
        // быстрая атака, мягкий спад
        smooth += (target - smooth) * (if (target > smooth) 0.55f else 0.14f)
        level = smooth.coerceIn(0f, 1f)
    }

    /** Органическая речевая динамика: слоги 3–6 Гц внутри фраз, между фразами живые паузы. */
    private fun speech(nowMs: Long, dt: Float): Float {
        if (nowMs >= pauseEnd) {
            // пауза кончилась: начинаем новую фразу
            phraseLen = (700 + rnd() * 1800).toLong()
            phraseEnd = nowMs + phraseLen
            pauseEnd = phraseEnd + (180 + rnd() * 700).toLong()
            syllableHz = 3f + rnd() * 3f
            phraseAmp = 0.45f + rnd() * 0.5f
            phase = 0f
        }
        if (nowMs >= phraseEnd) return 0.04f + 0.03f * sin(nowMs / 400f)
        phase += dt * syllableHz * 2f * Math.PI.toFloat()
        val syll = 0.5f + 0.5f * sin(phase)
        val wobble = 0.8f + 0.2f * sin(phase * 0.37f + 1.3f)
        val left = (phraseEnd - nowMs).toFloat() / phraseLen.coerceAtLeast(1L)
        val fade = (left * 5f).coerceIn(0.35f, 1f)
        return (phraseAmp * (0.25f + 0.75f * syll * syll) * wobble * fade).coerceIn(0f, 1f)
    }

    private fun synthBins(lvl: Float, dt: Float) {
        val t = SystemClock.uptimeMillis() / 1000f
        for (i in 0 until BINS) {
            // формантная форма: низ и середина ярче верха, у каждой полосы свой ритм
            val tilt = 1f - i.toFloat() / (BINS * 1.6f)
            val wob = 0.55f + 0.45f * abs(sin(t * (2.1f + i * 0.53f) + i * 1.7f))
            val v = (lvl * tilt * wob * 1.25f).coerceIn(0f, 1f)
            bins[i] = if (v > bins[i]) v else bins[i] * 0.82f
        }
    }
}

/** Выбор режима рамки и тест. */
object EdgeLight {
    @Volatile private var testUntil = 0L

    /** Что показывать прямо сейчас. Для звонка рамка горит без таймера, пока звонок не завершится. */
    fun mode(c: Context): GlowMode {
        if (!IslandPrefs.enabled(c) || !Settings.canDrawOverlays(c)) return GlowMode.OFF
        if (SystemClock.elapsedRealtime() < testUntil) return GlowMode.CALL
        if (IslandPrefs.b("glowCall") && CallWatcher.inCall()) return GlowMode.CALL
        if (IslandPrefs.b("screenGlow") && IslandBus.has(Kind.MESSAGE)) return GlowMode.NOTIFY
        return GlowMode.OFF
    }

    fun testing(): Boolean = SystemClock.elapsedRealtime() < testUntil

    /** Кнопка «Тест рамки звонка»: 10 секунд, голос моделируется генератором. */
    fun test(c: Context) {
        testUntil = SystemClock.elapsedRealtime() + 10_000L
        Handler(Looper.getMainLooper()).apply {
            post { IslandHost.syncGlow() }
            postDelayed({ IslandHost.syncGlow() }, 10_200L)
        }
    }

    val styles: List<Pair<String, String>> = listOf(
        "eq" to "Голосовой эквалайзер",
        "lightning" to "Электро-разряды",
        "cyber" to "Кибер-неон",
        "plasma" to "Жидкая плазма",
        "glitch" to "Глитч / Матрица",
        "heartbeat" to "Двойной пульс",
        "comet" to "Звёздный след",
        "rainbow" to "Классическая радуга"
    )
}
