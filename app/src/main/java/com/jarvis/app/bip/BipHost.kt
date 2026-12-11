package com.jarvis.app.bip

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.jarvis.app.JarvisApp
import com.jarvis.app.island.IslandApi
import com.jarvis.app.island.SpectrumTap
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Хозяин окна Бипа: плавающий шар поверх всех окон, пружинная физика, магнит к краю, режим «Карман» (100% слепота),
 * уход в Остров, уклонение от клавиатуры, полупрозрачность в полноэкранных играх и видео, наушники, танцы под бит и сенсоры.
 */
object BipHost {
    private const val SIZE_DP = 72f
    private const val MARGIN_DP = 6f

    private var app: JarvisApp? = null
    private var wm: WindowManager? = null
    private var avatar: BipAvatarView? = null
    private var params: WindowManager.LayoutParams? = null
    private val main = Handler(Looper.getMainLooper())

    private var curX = 0f
    private var curY = 0f
    private var animX: SpringAnimation? = null
    private var animY: SpringAnimation? = null
    private var screenW = 0
    private var screenH = 0
    private var size = 0
    private var margin = 0

    @Volatile var started = false
        private set
    @Volatile var isPocketMode = false
        private set
    @Volatile var inIsland = false
        private set
    @Volatile private var screenOn = true
    @Volatile var fullscreen = false
        private set
    @Volatile var imeTop = Int.MAX_VALUE
        private set
    private var savedY: Float? = null
    private var pocketSide = 1
    private var headphones = false
    private var musicActive = false
    private var startedSpectrum = false
    private var lastInteraction = SystemClock.uptimeMillis()
    private var lastVoiceAt = 0L
    private var lastShake = 0L
    private var shakeCount = 0
    private var sensorsOn = false

    /** Бип «видит» экран и ходит в нейросеть только при этом условии. В кармане и в Острове всегда false. */
    fun canSee(): Boolean = started && !isPocketMode && !inIsland && screenOn

    /** v8.0: нейросетевые фоновые проверки Бипа. Ночной режим ставит их на паузу флагом aiPause. */
    fun canThink(): Boolean = canSee() && !com.jarvis.app.island.IslandPrefs.b("aiPause")

    fun isPocket(): Boolean = isPocketMode

    fun ctx(): JarvisApp? = app

    // ------------------------------------------------------------ жизненный цикл

    fun ensure(context: Context) {
        val a = context.applicationContext as? JarvisApp ?: return
        if (started) return
        if (!BipPrefs.enabled(a) || !Settings.canDrawOverlays(a)) return
        app = a
        wm = a.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = a.resources.displayMetrics
        size = (SIZE_DP * dm.density).toInt()
        margin = (MARGIN_DP * dm.density).toInt()
        readScreen()

        val v = BipAvatarView(a)
        v.skin = BipSkinManager.selected(a)
        v.beatSource = { beat() }
        v.setOnTouchListener(touch)
        val lp = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
        if (Build.VERSION.SDK_INT >= 30) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        val side = BipPrefs.side(a)
        curX = if (side < 0) margin.toFloat() else (screenW - size - margin).toFloat()
        curY = BipPrefs.y(a).let { if (it < 0) screenH * 0.55f else it.toFloat() }.coerceIn(margin.toFloat(), (screenH - size - margin).toFloat())
        lp.x = curX.toInt()
        lp.y = curY.toInt()
        try {
            wm?.addView(v, lp)
        } catch (_: Exception) {
            return
        }
        avatar = v
        params = lp
        started = true
        isPocketMode = false
        inIsland = false
        v.setActive(true)
        v.react(BipEmotion.SHOCK, 900)
        registerAudio(a)
        registerReceivers(a)
        startSensors()
        main.post(minuteTick)
        main.post(musicTick)
    }

    fun shutdown() {
        if (!started) return
        started = false
        main.removeCallbacksAndMessages(null)
        cancelSprings()
        BipWhisperBubble.hide(immediate = true)
        BipScreenObserver.reset()
        unregisterAudio()
        unregisterReceivers()
        stopSensors()
        if (startedSpectrum) {
            SpectrumTap.stop()
            startedSpectrum = false
        }
        try {
            avatar?.setActive(false)
            avatar?.let { wm?.removeView(it) }
        } catch (_: Exception) {
        }
        avatar = null
        params = null
    }

    fun avatarView(): BipAvatarView? = avatar

    fun applySkin() {
        val a = app ?: return
        avatar?.skin = BipSkinManager.selected(a)
    }

    private fun readScreen() {
        val w = wm ?: return
        if (Build.VERSION.SDK_INT >= 30) {
            val b = w.currentWindowMetrics.bounds
            screenW = b.width()
            screenH = b.height()
        } else {
            val dm = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            w.defaultDisplay.getRealMetrics(dm)
            screenW = dm.widthPixels
            screenH = dm.heightPixels
        }
    }

    fun onConfigChanged() {
        if (!started) return
        readScreen()
        val side = if (isPocketMode) pocketSide else if (curX + size / 2f < screenW / 2f) -1 else 1
        val ty = curY.coerceIn(margin.toFloat(), (screenH - size - margin).toFloat())
        curX = if (isPocketMode) pocketX(side) else edgeX(side)
        curY = ty
        applyPos()
    }

    // ------------------------------------------------------------ геометрия и пружины

    private fun edgeX(side: Int): Float = if (side < 0) margin.toFloat() else (screenW - size - margin).toFloat()
    private fun pocketX(side: Int): Float = if (side < 0) -size * 0.75f else screenW - size * 0.25f

    private fun applyPos() {
        val lp = params ?: return
        val v = avatar ?: return
        lp.x = curX.toInt()
        lp.y = curY.toInt()
        try {
            wm?.updateViewLayout(v, lp)
        } catch (_: Exception) {
        }
        BipWhisperBubble.reposition()
    }

    private fun cancelSprings() {
        animX?.cancel()
        animY?.cancel()
        animX = null
        animY = null
    }

    private fun springTo(tx: Float, ty: Float, vx: Float = 0f, vy: Float = 0f, onEnd: (() -> Unit)? = null) {
        cancelSprings()
        val ax = SpringAnimation(FloatValueHolder(curX))
        ax.spring = SpringForce(tx).setDampingRatio(SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY).setStiffness(SpringForce.STIFFNESS_LOW)
        ax.setStartVelocity(vx)
        ax.addUpdateListener { _, value, _ ->
            curX = value
            applyPos()
        }
        val ay = SpringAnimation(FloatValueHolder(curY))
        ay.spring = SpringForce(ty).setDampingRatio(SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY).setStiffness(SpringForce.STIFFNESS_LOW)
        ay.setStartVelocity(vy)
        ay.addUpdateListener { _, value, _ ->
            curY = value
            applyPos()
        }
        ay.addEndListener { _, _, _, _ -> onEnd?.invoke() }
        animX = ax
        animY = ay
        ax.start()
        ay.start()
    }

    private fun clampY(y: Float): Float {
        val maxY = (minOf(screenH, imeTop) - size - margin).toFloat()
        return y.coerceIn(margin.toFloat(), maxOf(margin.toFloat(), maxY))
    }

    // ------------------------------------------------------------ касания

    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0f
    private var startY = 0f
    private var dragging = false
    private var downAt = 0L
    private var vt: VelocityTracker? = null

    private val touch = View.OnTouchListener { v, e ->
        val slop = 8f * v.resources.displayMetrics.density
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touched()
                downRawX = e.rawX
                downRawY = e.rawY
                startX = curX
                startY = curY
                dragging = false
                downAt = SystemClock.uptimeMillis()
                cancelSprings()
                vt?.recycle()
                vt = VelocityTracker.obtain()
                vt?.addMovement(e)
                avatar?.gazeAt((e.x / v.width - 0.5f) * 2f, (e.y / v.height - 0.5f) * 2f)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                val dx = e.rawX - downRawX
                val dy = e.rawY - downRawY
                if (!dragging && hypot(dx, dy) > slop) dragging = true
                if (dragging) {
                    curX = startX + dx
                    curY = startY + dy
                    applyPos()
                    avatar?.gazeAt((dx / 120f).coerceIn(-1f, 1f), (dy / 120f).coerceIn(-1f, 1f))
                } else {
                    avatar?.gazeAt((e.x / v.width - 0.5f) * 2f, (e.y / v.height - 0.5f) * 2f)
                }
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.addMovement(e)
                vt?.computeCurrentVelocity(1000)
                val vx = vt?.xVelocity ?: 0f
                val vy = vt?.yVelocity ?: 0f
                vt?.recycle()
                vt = null
                avatar?.releaseGaze()
                if (e.actionMasked == MotionEvent.ACTION_UP && !dragging && SystemClock.uptimeMillis() - downAt < 450) onTap()
                else if (dragging) onRelease(vx, vy)
                true
            }
            else -> false
        }
    }

    private fun touched() {
        lastInteraction = SystemClock.uptimeMillis()
        if (avatar?.sleeping == true) {
            avatar?.sleeping = false
            avatar?.react(BipEmotion.SHOCK, 700)
        }
    }

    private fun onTap() {
        if (isPocketMode) {
            exitPocket()
            return
        }
        avatar?.hop()
        BipWhisperBubble.toggle()
    }

    private fun onRelease(vx: Float, vy: Float) {
        val cx = curX + size / 2f
        val cyc = curY + size / 2f
        val nearEdge = cx < size * 0.2f || cx > screenW - size * 0.2f
        val flingOut = abs(vx) > 2400f && ((vx < 0 && cx < screenW * 0.35f) || (vx > 0 && cx > screenW * 0.65f))
        if (isPocketMode) {
            // вытянули из кармана
            if ((pocketSide < 0 && cx > size * 0.2f) || (pocketSide > 0 && cx < screenW - size * 0.2f)) {
                exitPocket()
                return
            }
            springTo(pocketX(pocketSide), clampY(curY))
            return
        }
        if (vy < -1200f && cyc < screenH * 0.22f) {
            intoIsland()
            return
        }
        if (nearEdge || flingOut) {
            enterPocket(if (cx < screenW / 2f) -1 else 1)
            return
        }
        val side = if (cx < screenW / 2f) -1 else 1
        val ty = clampY(curY + vy * 0.12f)
        springTo(edgeX(side), ty, vx * 0.4f, vy * 0.4f)
        app?.let { BipPrefs.savePos(it, side, ty.toInt()) }
    }

    // ------------------------------------------------------------ карман и остров

    fun enterPocket(side: Int) {
        if (!started || inIsland) return
        pocketSide = side
        isPocketMode = true
        BipWhisperBubble.hide(immediate = true)
        BipScreenObserver.reset()
        avatar?.apply {
            pocketSide = side
            pocket = true
            baseRim = BipAvatarView.Rim.CALM
            speaking = false
        }
        stopSensors()
        springTo(pocketX(side), clampY(curY)) { avatar?.setActive(false) }
    }

    fun exitPocket() {
        if (!isPocketMode) return
        isPocketMode = false
        avatar?.apply {
            pocket = false
            setActive(true)
            react(BipEmotion.SHOCK, 700)
        }
        startSensors()
        val side = -pocketSide
        springTo(edgeX(side), clampY(curY))
        app?.let { BipPrefs.savePos(it, side, curY.toInt()) }
    }

    private fun intoIsland() {
        inIsland = true
        BipWhisperBubble.hide(immediate = true)
        BipScreenObserver.reset()
        stopSensors()
        springTo(screenW / 2f - size / 2f, -size * 0.2f) {
            avatar?.visibility = View.GONE
            avatar?.setActive(false)
        }
        app?.let { IslandApi.note("Bip в Острове", "Свайп вниз по острову вернёт его на экран.") }
    }

    fun releaseFromIsland() {
        if (!inIsland) return
        inIsland = false
        val v = avatar ?: return
        v.visibility = View.VISIBLE
        v.setActive(true)
        v.hop()
        v.react(BipEmotion.HAPPY, 1500)
        startSensors()
        val a = app
        val side = if (a != null) BipPrefs.side(a) else 1
        curX = screenW / 2f - size / 2f
        curY = -size * 0.2f
        applyPos()
        springTo(edgeX(side), clampY(screenH * 0.3f))
    }

    /** Кнопка из панели Острова и из настроек. */
    fun toggleEnabled(context: Context) {
        val a = context.applicationContext as? JarvisApp ?: return
        val on = !BipPrefs.enabled(a)
        BipPrefs.setEnabled(a, on)
        if (on) BipOverlayService.start(a) else BipOverlayService.stop(a)
    }

    fun recenter() {
        if (!started) return
        if (inIsland) releaseFromIsland()
        if (isPocketMode) {
            isPocketMode = false
            avatar?.pocket = false
            avatar?.setActive(true)
            startSensors()
        }
        springTo(screenW / 2f - size / 2f, screenH / 2f - size / 2f)
        avatar?.react(BipEmotion.SHOCK, 800)
    }

    // ------------------------------------------------------------ клавиатура, полноэкранный режим

    /** Из службы доступности: клавиатура показана и верхняя граница её окна. */
    fun onIme(visible: Boolean, top: Int) {
        main.post {
            if (!started) return@post
            imeTop = if (visible && top > 0) top else Int.MAX_VALUE
            if (isPocketMode || inIsland) return@post
            if (visible && top > 0) {
                if (curY + size > top - margin) {
                    if (savedY == null) savedY = curY
                    springTo(curX, (top - size - margin).toFloat().coerceAtLeast(margin.toFloat()))
                    avatar?.hop()
                }
            } else {
                savedY?.let { springTo(curX, clampY(it)) }
                savedY = null
            }
            BipWhisperBubble.reposition()
        }
    }

    fun onFullscreen(on: Boolean) {
        main.post {
            fullscreen = on
            avatar?.animate()?.alpha(if (on) 0.35f else 1f)?.setDuration(250)?.start()
        }
    }

    // ------------------------------------------------------------ состояния и реакции

    fun react(e: BipEmotion, ms: Long) {
        if (ms > 1L && e != BipEmotion.NEUTRAL) com.jarvis.app.v8.FeedbackProfile.fire(com.jarvis.app.v8.FeedbackProfile.Event.EMOTION)
        main.post { avatar?.react(e, ms) }
    }

    fun reactWeak(e: BipEmotion, ms: Long) {
        main.post { avatar?.reactWeak(e, ms) }
    }

    /** Позиция курсора в набираемом тексте 0..1: зрачки TYPING_WATCH бегут за ней. */
    fun typing(progress: Float) {
        avatar?.setTypingProgress(progress)
    }

    @Volatile private var thought = ""
    @Volatile private var thoughtAt = 0L

    /** Короткая мысль от фонового анализа (до 6 слов). Показывается в капсуле «Шёпот». */
    fun setThought(t: String) {
        if (t.isBlank()) return
        thought = t
        thoughtAt = SystemClock.uptimeMillis()
    }

    fun freshThought(): String? = thought.takeIf { it.isNotBlank() && SystemClock.uptimeMillis() - thoughtAt < 180_000L }

    fun hop() {
        main.post { avatar?.hop() }
    }

    fun setRim(r: BipAvatarView.Rim) {
        main.post { avatar?.baseRim = r }
    }

    fun celebrate(text: String) {
        main.post {
            avatar?.react(BipEmotion.HAPPY, 3500)
            avatar?.hop()
            BipWhisperBubble.mini(text, 4500)
        }
    }

    /** Голос Джарвиса: из IslandBus.voiceLevel. Ободок превращается в живую волну. */
    fun voiceLevel(level: Float) {
        val v = avatar ?: return
        v.voice = level
        if (level > 0.02f) {
            lastVoiceAt = SystemClock.uptimeMillis()
            if (!v.speaking) main.post { v.speaking = true }
        } else if (v.speaking && SystemClock.uptimeMillis() - lastVoiceAt > 500) {
            main.post { v.speaking = false }
        }
    }

    // ------------------------------------------------------------ наушники и музыка

    private val deviceCb = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refreshHeadphones()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refreshHeadphones()
    }

    private fun isHeadphone(d: AudioDeviceInfo): Boolean = when (d.type) {
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
        else -> Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    private fun refreshHeadphones() {
        val a = app ?: return
        val am = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val has = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isHeadphone(it) }
        main.post {
            if (has != headphones) {
                headphones = has
                avatar?.setHeadphones(has)
                if (has) avatar?.react(BipEmotion.HAPPY, 1200)
            }
        }
    }

    private fun registerAudio(a: JarvisApp) {
        val am = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.registerAudioDeviceCallback(deviceCb, main)
        refreshHeadphones()
    }

    private fun unregisterAudio() {
        val a = app ?: return
        try {
            (a.getSystemService(Context.AUDIO_SERVICE) as AudioManager).unregisterAudioDeviceCallback(deviceCb)
        } catch (_: Exception) {
        }
    }

    /** Раз в 2 секунды: играет ли музыка. При музыке включаем спектр (Visualizer), иначе качаемся по состоянию медиасессии. */
    private val musicTick = object : Runnable {
        override fun run() {
            val a = app
            if (!started || a == null) return
            val am = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val playing = !isPocketMode && !inIsland && screenOn && am.isMusicActive
            if (playing != musicActive) musicActive = playing
            if (playing && !SpectrumTap.active &&
                a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                SpectrumTap.start(a)
                if (SpectrumTap.active) startedSpectrum = true
            } else if (!playing && startedSpectrum) {
                SpectrumTap.stop()
                startedSpectrum = false
            }
            main.postDelayed(this, 2000)
        }
    }

    /** 0..1: сила текущего удара. Реальная бочка из спектра или мягкий метроном по состоянию медиасессии. */
    private fun beat(): Float {
        if (!musicActive || fullscreen) return 0f
        val now = SystemClock.uptimeMillis()
        if (SpectrumTap.active) {
            val age = now - SpectrumTap.beatAt
            return if (age in 0..220) SpectrumTap.beatStrength * (1f - age / 220f) else 0f
        }
        val period = 60_000L / 118L
        val phase = (now % period).toFloat() / period
        return 0.45f * (1f - phase) * (1f - phase)
    }

    // ------------------------------------------------------------ сенсоры, зарядка, ночь

    private val shakeListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / 9.81f
            if (g > 2.6f) {
                val now = SystemClock.uptimeMillis()
                if (now - lastShake < 900) shakeCount++ else shakeCount = 1
                lastShake = now
                if (shakeCount >= 3) {
                    shakeCount = 0
                    touched()
                    avatar?.react(BipEmotion.DIZZY, 2600)
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun startSensors() {
        val a = app ?: return
        if (sensorsOn || isPocketMode || inIsland || !screenOn) return
        val sm = a.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sm.registerListener(shakeListener, s, SensorManager.SENSOR_DELAY_UI)
        sensorsOn = true
    }

    private fun stopSensors() {
        val a = app ?: return
        if (!sensorsOn) return
        (a.getSystemService(Context.SENSOR_SERVICE) as SensorManager).unregisterListener(shakeListener)
        sensorsOn = false
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> avatar?.react(BipEmotion.CHARGING, 3500)
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    avatar?.setActive(false)
                    stopSensors()
                    BipScreenObserver.reset()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    if (!isPocketMode && !inIsland) avatar?.setActive(true)
                    startSensors()
                }
            }
        }
    }
    private var receiverOn = false

    private fun registerReceivers(a: JarvisApp) {
        if (receiverOn) return
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        a.registerReceiver(receiver, f)
        receiverOn = true
        screenOn = (a.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
    }

    private fun unregisterReceivers() {
        val a = app ?: return
        if (!receiverOn) return
        try {
            a.unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
        receiverOn = false
    }

    /** Раз в минуту: ночью после 20 секунд без касаний Бип засыпает. */
    private val minuteTick = object : Runnable {
        override fun run() {
            if (!started) return
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val night = h >= 23 || h < 5
            avatar?.sleeping = night && SystemClock.uptimeMillis() - lastInteraction > 20_000L
            main.postDelayed(this, 20_000L)
        }
    }

    fun noteInteraction() {
        lastInteraction = SystemClock.uptimeMillis()
        if (avatar?.sleeping == true) avatar?.sleeping = false
    }

    // ------------------------------------------------------------ геометрия для баббла

    fun ballRect(): android.graphics.Rect = android.graphics.Rect(curX.toInt(), curY.toInt(), curX.toInt() + size, curY.toInt() + size)
    fun screenSize(): Pair<Int, Int> = screenW to screenH
}
