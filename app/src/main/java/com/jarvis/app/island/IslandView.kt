package com.jarvis.app.island

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.graphics.LinearGradient
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Choreographer
import com.jarvis.app.JarvisApp
import com.jarvis.app.ui.SeasonKind
import com.jarvis.app.ui.SeasonPrefs
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Единый холст острова. Всё рисуется напрямую на Canvas: без вложенных View и без аллокаций в кадре.
 * Размеры меняются пружинами (SpringAnimation), кадры идут через Choreographer только пока нужна анимация.
 */
@SuppressLint("ClickableViewAccessibility")
class IslandView(ctx: Context, private val host: IslandHost) : View(ctx) {
    companion object {
        const val GLOW_DP = 18f
        const val COMPACT_H_DP = 38f
        private const val BG = 0xF209090B.toInt()      // #09090B, альфа 0.95
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val SHADOW = 0xEB000000.toInt()      // мягкая тёмная тень под текстом
        private const val DIM = 0x59FFFFFF               // rgba(255,255,255,0.35)
    }

    private class Hit {
        var l = 0f
        var t = 0f
        var r = 0f
        var b = 0f
        var action: IslandAction? = null
        var code = 0
    }

    private val d = resources.displayMetrics.density * IslandPrefs.scale
    private fun dp(v: Float) = v * d
    private val glowPad = dp(GLOW_DP)
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private val cfgCorner = IslandPrefs.f("corner")
    private val cfgBorder = IslandPrefs.f("borderW")
    private val cfgGlow = IslandPrefs.f("glowI") / 100f
    private val cfgRestW = IslandPrefs.f("restW") / 215f
    private val waveStyle = IslandPrefs.s("waveStyle")
    private val waveSens = IslandPrefs.f("waveSens")
    private val animSpeed = IslandPrefs.f("animSpeed")
    private val physics = IslandPrefs.b("physics")
    private val ecoFps = IslandPrefs.s("fps") == "eco30"
    private val swipeH = IslandPrefs.b("swipeH")
    private val swipeUp = IslandPrefs.b("swipeUp")
    private val miniCover = IslandPrefs.b("miniCover")
    private val lyricMode = IslandPrefs.s("lyricMode")
    private val autoColor = IslandPrefs.b("autoColor")
    private val colorSat = IslandPrefs.f("colorSat")
    private val customOn = IslandPrefs.b("customColorOn")
    private val customColor = IslandPrefs.i("customColor")
    private val edgeWave = IslandPrefs.b("edgeWave")
    private val tapFx = IslandPrefs.b("tapFx")
    /** Невидимая зона нажатия сразу под капсулой: тап чуть ниже открывает остров. */
    private val zonePx = dp(IslandPrefs.f("touchZone"))
    private var waveT = 0f
    private var lastWaveT = 0L
    private var bpmView = 105f
    private var pressScale = 1f
    private var rippleX = 0f
    private var rippleY = 0f
    private var rippleAt = -10_000L
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val waveSeg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val wavePos = FloatArray(2)
    private val neon = intArrayOf(0xFF8B3DFF.toInt(), 0xFFFF2D6F.toInt(), 0xFFE11D48.toInt(), 0xFFB026FF.toInt())
    private var satSrc: IntArray? = null
    private var satCache = IntArray(0)
    private val ringOn = IslandPrefs.b("spectrumRing")
    private val bassPulse = IslandPrefs.b("bassPulse")
    private val auraOn = IslandPrefs.b("aura")
    private val swipeDown = IslandPrefs.b("swipeDown")
    /** v8.0: «В дороге» — крупные кнопки управления. */
    private val bigBtn = IslandPrefs.b("bigBtn")
    private var baseAlpha = 1f
    private var auraStart = 0L
    private val ringPath = Path()
    private val ringSeg = Path()
    private val ringMeasure = android.graphics.PathMeasure()
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(2.4f)
    }
    private val dblAction = IslandPrefs.s("dbl")
    private val longAction = IslandPrefs.s("long")
    private val springDamp = when (IslandPrefs.s("spring")) { "soft" -> 0.92f; "instant" -> 1.0f; else -> 0.62f }
    private val springStiff = when (IslandPrefs.s("spring")) { "soft" -> 180f; "instant" -> 3000f; else -> 420f }

    private var themeAccent = host.accent()
    private var accent = themeAccent
    private var accentGoal = themeAccent
    private var item: IslandItem? = null
    private var shownId = ""
    private val expandedIds = HashSet<String>()
    private val collapsedIds = HashSet<String>()

    private var curW = 0f
    private var curH = 0f
    private var tW = 0f
    private var tH = 0f
    private var pageN = 1
    private var pageI = 0
    private var scrollY = 0f
    private var bodyMaxScroll = 0f
    private var contentAlpha = 255
    private var outPending = false
    private var released = false

    // отрисовка
    private val rect = RectF()
    private val tmp = RectF()
    private val clip = Path()
    private val glyphPath = Path()
    private val shaderMatrix = Matrix()
    private val srcR = android.graphics.Rect()

    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x38FFFFFF
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val pillP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE6FFFFFF.toInt()
        textSize = dp(10f)
        textAlign = Paint.Align.CENTER
        setShadowLayer(dp(2f), 0f, dp(0.5f), SHADOW)
    }
    private val videoP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF2FFFFFF.toInt()
        textSize = dp(10.5f)
        setShadowLayer(dp(2f), 0f, dp(0.5f), SHADOW)
    }
    private val videoBodyP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = WHITE
        textSize = dp(15f)
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(dp(3f), 0f, dp(0.6f), SHADOW)
    }
    private val ellVideo = Ell()
    private var videoKey = ""
    private var videoLayout: StaticLayout? = null
    private val bandTop = FloatArray(5)
    private val bandBot = FloatArray(5)
    private val bandText = arrayOfNulls<String>(5)
    private val thinKinds = setOf(Kind.MESSAGE, Kind.AIRALERT, Kind.BATTERY, Kind.CHARGE, Kind.BLUETOOTH, Kind.CLIP)
    private val thinFs = IslandPrefs.b("thinFs")
    private val glitchOn = IslandPrefs.b("glitch")
    private val teleOn = IslandPrefs.b("teletype")
    private val vinylOn = IslandPrefs.b("vinyl")
    private val whisperOn = IslandPrefs.b("whisper")
    private var glitchAt = -10_000L
    private var bassSm = 0f
    private var lastBody = ""
    private var badgeCnt = -1
    private var badgeStr = ""
    private var bpmInt = -1
    private var bpmStr = ""
    // винил и скретч
    private var vinylAngle = 0f
    private var vinylSpeed = 0f
    private var vinylT = 0L
    private var vinylCx = 0f
    private var vinylCy = 0f
    private var vinylR = 0f
    private var scratchCand = false
    private var scratching = false
    private var scratchLastAng = 0f
    private var scratchTick = 0f
    private var scratchPending = 0f
    private var scratchLastSeek = 0L
    private var scratchDownT = 0L
    private var vinylScale = 1f
    private var scratchSec = -1
    private var scratchDurSec = -1
    private var scratchStr = ""
    private val scratchP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = WHITE
        textSize = dp(22f)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        fontFeatureSettings = "tnum"
        setShadowLayer(dp(3f), 0f, dp(0.6f), SHADOW)
    }
    private val voiceCols = intArrayOf(0xFF8B3DFF.toInt(), 0xFFFF2D6F.toInt(), 0xFFE11D48.toInt())
    private val voiceWaveOn = IslandPrefs.b("voiceWave")
    private val chargePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var chargeShader: LinearGradient? = null
    // ядро Джарвиса: параллакс по гироскопу и ночной режим
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var sensorOn = false
    private var parX = 0f
    private var parY = 0f
    private var baseRoll = Float.NaN
    private var basePitch = 0f
    private var lastGyroT = 0L
    private val rotM = FloatArray(9)
    private val ori = FloatArray(3)
    private var nightAt = 0L
    private var night = false
    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (e.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                SensorManager.getRotationMatrixFromVector(rotM, e.values)
                SensorManager.getOrientation(rotM, ori)
                val roll = ori[2]
                val pitch = ori[1]
                if (baseRoll.isNaN()) {
                    baseRoll = roll
                    basePitch = pitch
                }
                baseRoll += (roll - baseRoll) * 0.004f
                basePitch += (pitch - basePitch) * 0.004f
                parX += (((roll - baseRoll) / 0.5f).coerceIn(-1f, 1f) - parX) * 0.2f
                parY += (((pitch - basePitch) / 0.5f).coerceIn(-1f, 1f) - parY) * 0.2f
            } else {
                val dt = if (lastGyroT == 0L) 0.02f else ((e.timestamp - lastGyroT) / 1_000_000_000f).coerceIn(0f, 0.1f)
                lastGyroT = e.timestamp
                parX = ((parX + e.values[1] * dt * 1.2f) * 0.985f).coerceIn(-1f, 1f)
                parY = ((parY + e.values[0] * dt * 1.2f) * 0.985f).coerceIn(-1f, 1f)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
    private var bandN = 0
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = (((IslandPrefs.bgAlpha * 255).toInt().coerceIn(120, 255)) shl 24) or 0x09090B
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(IslandPrefs.f("borderW")) }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(1.8f)
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val coverPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE; textSize = dp(15f); typeface = Typeface.DEFAULT_BOLD; setShadowLayer(dp(3f), 0f, dp(0.6f), SHADOW) }
    private val subP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); textSize = dp(12.5f); setShadowLayer(dp(3f), 0f, dp(0.6f), SHADOW) }
    private val bodyP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xD9FFFFFF.toInt(); textSize = dp(14f) }
    private val smallP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3FFFFFF.toInt(); textSize = dp(13f) }
    private val timeP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3FFFFFF.toInt(); textSize = dp(11f); fontFeatureSettings = "tnum" }
    private val bigP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = WHITE; textSize = dp(40f); typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum"
    }
    private val clockP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = WHITE; textSize = dp(15f); typeface = Typeface.DEFAULT_BOLD; fontFeatureSettings = "tnum"
    }
    private val btnP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = WHITE; textSize = dp(14f); typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
    }
    private val glyphP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val lyricPrevP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = DIM; textSize = dp(12f); setShadowLayer(dp(3f), 0f, dp(0.6f), SHADOW) }
    private val dimTP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = DIM; textSize = dp(19f); typeface = Typeface.DEFAULT_BOLD; setShadowLayer(dp(3f), 0f, dp(0.6f), SHADOW) }
    private val litTP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = WHITE; textSize = dp(19f); typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(dp(7f), 0f, 0f, 0x80FFFFFF.toInt())
    }

    private class Ell {
        private var src: String? = null
        private var w = -1f
        private var at: TextUtils.TruncateAt? = null
        private var out = ""
        fun get(text: String, p: Paint, width: Float, where: TextUtils.TruncateAt = TextUtils.TruncateAt.END): String {
            if (width == w && where == at && text == src) return out
            src = text
            w = width
            at = where
            out = TextUtils.ellipsize(text, p as TextPaint, max(1f, width), where).toString()
            return out
        }
    }

    private val ellTitle = Ell()
    private val ellSub = Ell()
    private val ellCompact = Ell()
    private val ellPrev = Ell()
    private val ellNext = Ell()
    private val ellPrev2 = Ell()
    private val ellNext2 = Ell()
    private val ellVoice = Ell()
    private val ellBtn = Array(3) { Ell() }

    // кэш слоёв
    private var bodyKey = ""
    private var bodyLayout: StaticLayout? = null
    private var lyricKey = ""
    private var lyricDim: StaticLayout? = null
    private var lyricLit: StaticLayout? = null
    private var coverShader: BitmapShader? = null
    private var coverShaderVer = -1
    private var iconShaderFor: Bitmap? = null
    private var iconShader: BitmapShader? = null
    private var clockSec = Long.MIN_VALUE
    private var clockStr = ""
    private var smoothVoice = 0f

    // касания
    private val hits = ArrayList<Hit>()
    private var hitN = 0
    private var originX = 0f
    private var originY = 0f
    private var seekL = 0f
    private var seekR = 0f
    private var seekT = 0f
    private var seekB = 0f
    private var seekOn = false
    private var seeking = false
    private var seekFrac = 0f
    private var bodyL = 0f
    private var bodyT = 0f
    private var bodyR = 0f
    private var bodyB = 0f
    private var bodyOn = false
    private var scrolling = false
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var moved = false
    private var longFired = false
    // кассета (slowed по удержанию) в раскрытой карточке своего плеера
    private val cassetteRect = android.graphics.RectF()
    private var cassetteHeld = false

    private fun releaseCassette() {
        if (!cassetteHeld) return
        cassetteHeld = false
        com.jarvis.app.player.JarvisAudioPlayer.setCassette(false)
    }

    private val longPress = Runnable {
        longFired = true
        val lyricLine = lyricLineAt(downY)
        if (lyricLine != null && item?.kind == Kind.MUSIC) {
            copyLine(lyricLine)
            return@Runnable
        }
        val curItem = item
        if (curItem != null && (curItem.kind == Kind.IDLE || (whisperOn && expandedFor(curItem)))) {
            IslandHaptics.tap()
            IslandGestures.run(context, "whisper")
            return@Runnable
        }
        if (longAction != "none") {
            IslandHaptics.tap()
            IslandGestures.run(context, longAction)
        }
    }

    // пружины
    private val holderW = FloatValueHolder(0f)
    private val holderH = FloatValueHolder(0f)
    private val springW: SpringAnimation = SpringAnimation(holderW)
        .setSpring(SpringForce(0f).setDampingRatio(springDamp).setStiffness(springStiff))
    private val springH: SpringAnimation = SpringAnimation(holderH)
        .setSpring(SpringForce(0f).setDampingRatio(springDamp).setStiffness(springStiff))
    private val holderPress = FloatValueHolder(1f)
    private val springPress: SpringAnimation = SpringAnimation(holderPress)
        .setSpring(SpringForce(1f).setDampingRatio(0.55f).setStiffness(650f))
    private val holderDX = FloatValueHolder(0f)
    private val holderDY = FloatValueHolder(0f)
    private val springDX: SpringAnimation = SpringAnimation(holderDX)
        .setSpring(SpringForce(0f).setDampingRatio(springDamp.coerceAtMost(0.7f)).setStiffness(300f))
    private val springDY: SpringAnimation = SpringAnimation(holderDY)
        .setSpring(SpringForce(0f).setDampingRatio(springDamp.coerceAtMost(0.7f)).setStiffness(300f))
    private var dragX = 0f
    private var dragY = 0f
    private var lastTapAt = 0L
    private var lastTapToggled = false
    private val ellChip = Array(3) { Ell() }
    // мини-погода: всё выделено заранее, в onDraw аллокаций нет
    private var season = SeasonKind.OFF
    private var seasonCount = 12
    private var seasonCheckedAt = 0L
    private val wx = FloatArray(12) { (it * 0.618f + 0.07f) % 1f }
    private val wy = FloatArray(12) { (it * 0.377f + 0.13f) % 1f }
    private val weatherPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val petal = RectF()
    private val driftPath = Path()
    private val driftBounds = RectF()
    private var offsetShown = Long.MIN_VALUE
    private var offsetLabel = ""
    private var contentFade: ValueAnimator? = null

    private var frameQueued = false
    private val frameCb = Choreographer.FrameCallback {
        frameQueued = false
        // v8.0: экран выключен — перерисовка стоит (0 FPS), возобновит PowerGate.
        if (!com.jarvis.app.v8.PowerGate.screenOn) return@FrameCallback
        if (SystemClock.uptimeMillis() - seasonCheckedAt > 2000L) refreshSeason()
        invalidate()
        if (needsFrames()) scheduleFrame()
    }

    /** Экран погашен: снимаем датчик наклона и отложенный кадр. */
    fun pauseForScreenOff() {
        stopSensors()
        Choreographer.getInstance().removeFrameCallback(frameCb)
        frameQueued = false
    }

    init {
        setWillNotDraw(false)
        springW.addUpdateListener(DynamicAnimation.OnAnimationUpdateListener { _, v, _ ->
            curW = v
            invalidate()
        })
        springH.addUpdateListener(DynamicAnimation.OnAnimationUpdateListener { _, v, _ ->
            curH = v
            invalidate()
        })
        springDX.addUpdateListener(DynamicAnimation.OnAnimationUpdateListener { _, v, _ ->
            dragX = v
            invalidate()
        })
        springDY.addUpdateListener(DynamicAnimation.OnAnimationUpdateListener { _, v, _ ->
            dragY = v
            invalidate()
        })
        springPress.addUpdateListener(DynamicAnimation.OnAnimationUpdateListener { _, v, _ ->
            pressScale = v
            invalidate()
        })
        val end = DynamicAnimation.OnAnimationEndListener { _, _, _, _ ->
            if (!springW.isRunning && !springH.isRunning) shrinkWindow()
        }
        springW.addEndListener(end)
        springH.addEndListener(end)
    }

    // ------------------------------------------------------------------ состояние

    fun onBusChanged() {
        if (released) return
        refreshSeason()
        val cur = IslandBus.current() ?: return
        themeAccent = host.accent()
        val first = item == null
        val newCard = cur.id != shownId
        item = cur
        pageN = IslandBus.pageCount()
        pageI = IslandBus.pageIndex()
        if (newCard) {
            shownId = cur.id
            scrollY = 0f
            bodyKey = ""
            fadeContent()
            if (auraOn && cur.kind.priority <= 3) auraStart = SystemClock.uptimeMillis()
            if (cur.kind == Kind.PULSE) ((cur.aux as? Int) ?: 0).takeIf { c0 -> c0 != 0 }?.let { c1 -> accent = c1 }
            // RGB-глитч при активации Джарвиса, звонке и других резких сменах режима
            if (glitchOn && (cur.kind.priority <= 2 || cur.kind == Kind.SPEED)) glitchAt = SystemClock.uptimeMillis()
        } else if (cur.kind == Kind.MESSAGE && cur.body != lastBody) {
            // спам из одного чата: текст обновляется кроссфейдом, анимация появления не повторяется
            fadeContent()
        }
        lastBody = cur.body
        if (cur.kind == Kind.IDLE) startSensors() else stopSensors()
        if (first) {
            computeTarget(cur)
            curW = tW * 0.55f
            curH = dp(18f)
            holderW.value = curW
            holderH.value = curH
        }
        retarget()
        scheduleFrame()
        invalidate()
    }

    fun onCutoutChanged() {
        item?.let { retarget() }
    }

    private fun fadeContent() {
        contentFade?.cancel()
        contentAlpha = 0
        contentFade = ValueAnimator.ofInt(0, 255).apply {
            duration = 170
            addUpdateListener {
                contentAlpha = it.animatedValue as Int
                invalidate()
            }
            start()
        }
    }

    private fun isThin(it: IslandItem): Boolean = thinFs && host.fullscreen() && it.kind in thinKinds

    private fun expandedFor(it: IslandItem): Boolean = !isThin(it) && expandedForBase(it)

    private fun expandedForBase(it: IslandItem): Boolean = when (it.kind) {
        Kind.VOICE, Kind.SITE_PROGRESS, Kind.IDLE, Kind.PULSE -> false
        Kind.MUSIC, Kind.TIMER, Kind.RECORD, Kind.DOWNLOAD, Kind.TRACKER, Kind.BUILD, Kind.NEXT_ALARM -> expandedIds.contains(it.id)
        else -> !collapsedIds.contains(it.id)
    }

    private fun compactBase(k: Kind): Float = when (k) {
        Kind.IDLE -> 150f
        Kind.TIMER, Kind.RECORD -> 150f
        Kind.HOOK, Kind.BUILD -> 170f
        Kind.TRACKER, Kind.DOWNLOAD -> 190f
        Kind.VOICE, Kind.SITE_PROGRESS -> 240f
        Kind.CHARGE -> 190f
        Kind.BLUETOOTH -> 200f
        else -> 215f
    }

    private fun compactW(it: IslandItem): Float {
        if (isThin(it)) return min(resources.displayMetrics.widthPixels - dp(24f), dp(340f))
        var w = dp(compactBase(it.kind) * cfgRestW)
        // с субтитрами видео капсула чуть шире, чтобы поместился перевод
        if (it.kind == Kind.MUSIC && MediaIslandController.videoSubRu.isNotEmpty()) w += dp(70f)
        if (host.hasCutout && !host.below()) w = max(w, host.cutoutW + dp(if (it.kind == Kind.VOICE) 150f else 96f))
        return min(w, resources.displayMetrics.widthPixels - dp(24f))
    }

    private fun compactH(it: IslandItem): Float =
        if (isThin(it)) dp(28f) else if (it.kind == Kind.VOICE) dp(40f) else dp(COMPACT_H_DP)

    private fun gap(): Float = if (host.hasCutout && !host.below()) host.cutoutW + dp(8f) else 0f

    private fun expandedW(): Float = min(resources.displayMetrics.widthPixels - dp(24f), dp(360f))

    private fun computeTarget(it: IslandItem) {
        if (!expandedFor(it)) {
            tW = compactW(it)
            tH = compactH(it)
        } else {
            tW = expandedW()
            tH = expandedHeight(it, tW)
        }
    }

    /** Чётный размер окна: капсула расширяется и сжимается строго симметрично от центра. */
    private fun evenCeil(v: Float): Int {
        val c = ceil(v).toInt()
        return if (c % 2 == 0) c else c + 1
    }

    private fun dotsExtra(): Float = (if (pageN > 1) dp(12f) else 0f) + zonePx

    private fun retarget() {
        val it = item ?: return
        host.setThin(isThin(it))
        computeTarget(it)
        host.setWindowSize(
            evenCeil(max(curW, tW) + 2 * glowPad),
            evenCeil(max(curH, tH) + 2 * glowPad + dotsExtra())
        )
        springW.animateToFinalPosition(tW)
        springH.animateToFinalPosition(tH)
    }

    private fun shrinkWindow() {
        if (item == null) return
        host.setWindowSize(evenCeil(tW + 2 * glowPad), evenCeil(tH + 2 * glowPad + dotsExtra()))
    }

    fun animateOut(end: () -> Unit) {
        if (outPending || released) return
        outPending = true
        pivotY = 0f
        pivotX = width / 2f
        animate().alpha(0f).scaleX(0.7f).scaleY(0.6f).setDuration(170).withEndAction {
            if (outPending) {
                outPending = false
                end()
            }
        }.start()
    }

    fun setDimmed(on: Boolean) {
        baseAlpha = if (on) 0.5f else 1f
        if (!outPending) alpha = baseAlpha
    }

    fun cancelOut() {
        if (!outPending) return
        outPending = false
        animate().cancel()
        alpha = baseAlpha
        scaleX = 1f
        scaleY = 1f
    }

    private fun startSensors() {
        if (sensorOn) return
        val s = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return
        baseRoll = Float.NaN
        lastGyroT = 0L
        sensorOn = sm.registerListener(sensorListener, s, SensorManager.SENSOR_DELAY_UI)
    }

    private fun stopSensors() {
        if (!sensorOn) return
        try {
            sm.unregisterListener(sensorListener)
        } catch (_: Exception) {
        }
        sensorOn = false
    }

    fun release() {
        stopSensors()
        released = true
        springW.cancel()
        springH.cancel()
        springDX.cancel()
        springDY.cancel()
        springPress.cancel()
        contentFade?.cancel()
        animate().cancel()
        removeCallbacks(longPress)
        Choreographer.getInstance().removeFrameCallback(frameCb)
        frameQueued = false
    }

    /** v8.0: возобновить цикл после пробуждения экрана. */
    fun resumeFrames() {
        if (item?.kind == Kind.IDLE) startSensors()
        refreshSeason()
        scheduleFrame()
        invalidate()
    }

    private fun scheduleFrame() {
        if (frameQueued || released || !isAttachedToWindow || !com.jarvis.app.v8.PowerGate.screenOn) return
        frameQueued = true
        // eco30 по времени, а не через кадр: на 90/120 Гц тоже около 30 FPS
        val delayMs = if (ecoFps) 28L else if (item?.kind == Kind.IDLE) 24L else if (!busyFrames()) 28L else 0L
        Choreographer.getInstance().postFrameCallbackDelayed(frameCb, delayMs)
    }

    private fun needsFrames(): Boolean = busyFrames() || weatherOn()

    private fun refreshSeason() {
        seasonCheckedAt = SystemClock.uptimeMillis()
        val app = context.applicationContext as? JarvisApp ?: return
        SeasonPrefs.init(app)
        SeasonPrefs.syncAnim()
        season = if (SeasonPrefs.island && SeasonPrefs.anim != "off") SeasonPrefs.effectiveSeason() else SeasonKind.OFF
        seasonCount = if (SeasonPrefs.anim == "save") 8 else 12
    }

    private fun weatherOn(): Boolean {
        val it = item ?: return false
        return season != SeasonKind.OFF && !released && com.jarvis.app.v8.PowerGate.screenOn && expandedFor(it)
    }

    private fun drawWeather(c: Canvas, dt: Float, t: Float) {
        val w = rect.width()
        val h = rect.height()
        val p = weatherPaint
        for (i in 0 until seasonCount) {
            val v = (i % 4) / 3f
            val sway = sin(t * (0.8f + v) + i)
            when (season) {
                SeasonKind.WINTER -> wy[i] += dt * (0.07f + 0.06f * v)
                SeasonKind.SPRING -> { wy[i] += dt * (0.09f + 0.07f * v); wx[i] += dt * 0.04f }
                SeasonKind.AUTUMN, SeasonKind.RAIN -> { wy[i] += dt * (0.55f + 0.3f * v); wx[i] -= dt * 0.08f }
                else -> { wx[i] += dt * 0.02f * sway; wy[i] += dt * 0.015f * sin(t + i * 2f) }
            }
            wx[i] = (wx[i] + 1f) % 1f
            wy[i] = (wy[i] + 1f) % 1f
            val x = rect.left + wx[i] * w
            val y = rect.top + wy[i] * h
            when (season) {
                SeasonKind.WINTER -> {
                    val sx = x + sway * dp(3f)
                    p.color = 0x30FFFFFF
                    c.drawCircle(sx, y, dp(1.8f + v), p)
                    p.color = 0xA0FFFFFF.toInt()
                    c.drawCircle(sx, y, dp(0.8f + 0.6f * v), p)
                }
                SeasonKind.SPRING -> {
                    p.color = 0x99FFB7D0.toInt()
                    val s = c.save()
                    c.translate(x + sway * dp(4f), y)
                    c.rotate(sway * 55f + i * 30f)
                    petal.set(-dp(2.8f), -dp(1.5f), dp(2.8f), dp(1.5f))
                    c.drawOval(petal, p)
                    c.restoreToCount(s)
                }
                SeasonKind.AUTUMN, SeasonKind.RAIN -> {
                    p.color = 0x668FC8FF
                    p.strokeWidth = dp(0.9f)
                    c.drawLine(x, y, x - dp(2f), y + dp(7f + 3f * v), p)
                }
                else -> if (i % 3 != 2) {
                    val glow = 0.5f + 0.5f * sin(t * (1.1f + v) + i * 1.9f)
                    p.color = 0xFFFFD27A.toInt()
                    p.alpha = (50 * glow).toInt()
                    c.drawCircle(x, y, dp(4f), p)
                    p.alpha = (210 * glow).toInt()
                    c.drawCircle(x, y, dp(1.3f), p)
                }
            }
        }
        if (season != SeasonKind.WINTER && season != SeasonKind.SPRING) return
        // мини-сугроб у нижней кромки; путь строится заново только при смене размера
        if (driftBounds != rect) {
            driftBounds.set(rect)
            val b = rect.bottom
            driftPath.reset()
            driftPath.moveTo(rect.left, b)
            driftPath.lineTo(rect.left, b - dp(5f))
            val step = w / 6f
            for (k in 0 until 6) {
                val x = rect.left + step * k
                driftPath.quadTo(x + step / 2f, b - dp(if (k % 2 == 0) 2f else 6f), x + step, b - dp(if (k % 3 == 0) 3f else 4f))
            }
            driftPath.lineTo(rect.right, b)
            driftPath.close()
        }
        p.color = if (season == SeasonKind.WINTER) 0x55FFFFFF else 0x55FFB7D0
        c.drawPath(driftPath, p)
    }

    private fun busyFrames(): Boolean {
        val it = item ?: return false
        return when (it.kind) {
            Kind.MUSIC -> MediaIslandController.playing || vinylSpeed > 1f || scratching || scratchCand || kotlin.math.abs(vinylScale - 1f) > 0.002f
            Kind.VOICE, Kind.CALL, Kind.CONFIRM, Kind.RECORD, Kind.SITE_PROGRESS, Kind.HOOK, Kind.BUILD, Kind.ALARM,
            Kind.CHARGE, Kind.IDLE -> true
            Kind.PULSE -> false
            Kind.SPEED -> it.aux == true
            Kind.ANSWER -> it.indeterminate || (teleOn && SystemClock.elapsedRealtime() - it.postedAt < (it.body.length / 70f + 1.5f) * 1000f)
            else -> it.indeterminate
        } || BatteryWatch.low || (glitchOn && SystemClock.uptimeMillis() - glitchAt < 260L) || (contentFade?.isRunning == true) || accent != accentGoal ||
            (auraOn && SystemClock.uptimeMillis() - auraStart < 720L) ||
            (tapFx && SystemClock.uptimeMillis() - rippleAt < 420L) || beatActive()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scheduleFrame()
    }

    override fun onDetachedFromWindow() {
        releaseCassette()
        stopSensors()
        Choreographer.getInstance().removeFrameCallback(frameCb)
        frameQueued = false
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        pivotX = w / 2f
        pivotY = 0f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            evenCeil(max(curW, tW) + 2 * glowPad),
            evenCeil(max(curH, tH) + 2 * glowPad + dotsExtra())
        )
    }

    // ------------------------------------------------------------------ размеры карточек

    private fun bodyLayoutFor(text: String, width: Int, maxLines: Int): StaticLayout {
        val key = text.hashCode().toString() + "|" + width + "|" + maxLines
        val cached = bodyLayout
        if (cached != null && key == bodyKey) return cached
        val b = StaticLayout.Builder.obtain(text, 0, text.length, bodyP, max(1, width))
            .setLineSpacing(0f, 1.05f)
        if (maxLines > 0) b.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
        val l = b.build()
        bodyLayout = l
        bodyKey = key
        return l
    }

    private fun lyricsShown(): Lyrics? =
        if (IslandPrefs.module("lyrics") && lyricMode != "hide") MediaIslandController.lyrics else null

    private fun bodyMaxLines(k: Kind): Int = when (k) {
        Kind.ANSWER, Kind.LOOKUP, Kind.TRACKID -> 0
        Kind.CONFIRM -> 2
        else -> 3
    }

    private fun hasBar(it: IslandItem) = it.progress >= 0f || it.kind == Kind.CONFIRM || it.indeterminate
    private fun hasBig(it: IslandItem) =
        it.kind == Kind.TIMER || it.kind == Kind.RECORD || it.kind == Kind.HOOK || it.kind == Kind.SPEED ||
            it.kind == Kind.CALL_ACTIVE || it.kind == Kind.OTP
    private fun isScroll(k: Kind) = k == Kind.ANSWER || k == Kind.LOOKUP || k == Kind.TRACKID

    private fun bodyVisibleHeight(it: IslandItem, w: Float): Float {
        if (it.body.isBlank() || hasBig(it)) return 0f
        val l = bodyLayoutFor(it.body, (w - 2 * dp(16f)).toInt(), bodyMaxLines(it.kind))
        val full = l.height.toFloat()
        val cap = if (isScroll(it.kind)) dp(112f) else full
        bodyMaxScroll = max(0f, full - cap)
        return min(full, cap)
    }

    private fun expandedHeight(it: IslandItem, w: Float): Float {
        if (it.kind == Kind.MUSIC) {
            val extra = if (vinylOn) 8f else 0f
            val ly = lyricsShown()
            if (ly == null) {
                return if (MediaIslandController.videoSubRu.isNotEmpty()) dp(168f + extra + 50f) else dp(168f + extra)
            }
            val pos = MediaIslandController.lyricPosition()
            val g = lyricGeo(ly, ly.activeIndex(pos), w - 2 * dp(16f), ly.gapAt(pos, MediaIslandController.durationMs) != null)
            return dp(190f + extra) + g.height + dp(6f)
        }
        var h = dp(16f) + dp(44f)
        if (it.image != null) h += dp(10f) + dp(156f)
        if (hasBig(it)) h += dp(6f) + dp(50f)
        val bh = bodyVisibleHeight(it, w)
        if (bh > 0f) h += dp(10f) + bh
        if (it.chips.isNotEmpty()) h += dp(10f) + dp(34f)
        if (hasBar(it)) h += dp(12f) + dp(6f)
        if (it.actions.isNotEmpty()) h += dp(14f) + dp(if (bigBtn) 60f else 44f)
        return h + dp(16f)
    }

    // ------------------------------------------------------------------ рисование

    override fun onDraw(canvas: Canvas) {
        val it = item ?: return
        val now = SystemClock.uptimeMillis()
        val t = now / 1000f
        val left = (width - curW) / 2f
        val top = glowPad
        rect.set(left, top, left + curW, top + curH)
        val r = min(curH / 2f, dp(cfgCorner))

        // цвет: тема, свой цвет, цвет обложки или красный при превышении скорости
        accentGoal = accentTarget(it)
        if (accent != accentGoal) accent = lerpColor(accent, accentGoal, 0.16f)

        // физика капли: упругое смещение и растяжение при свайпе
        val gs = canvas.save()
        // BPM-зависимая скорость волны: фаза накапливается, поэтому скорость меняется без рывков
        val dtF = ((now - lastWaveT).coerceIn(1L, 100L)) / 1000f
        lastWaveT = now
        val bpmTarget = if (SpectrumTap.active && now - SpectrumTap.beatAt < 2500L) SpectrumTap.bpm else 105f
        bpmView += (bpmTarget - bpmView) * min(1f, dtF * 1.5f)
        waveT += dtF * (bpmView / 105f) * animSpeed
        // капсула спокойна между ударами: короткий упругий толчок строго в удар баса
        if (bassPulse && it.kind == Kind.MUSIC && MediaIslandController.playing && SpectrumTap.active) {
            val pk = SpectrumTap.pulse(now)
            if (pk > 0.001f) {
                val k = 1f + 0.032f * pk
                canvas.scale(k, k, width / 2f, top + curH / 2f)
            }
        }
        if (pressScale != 1f) canvas.scale(pressScale, pressScale, width / 2f, top + curH / 2f)
        if (dragX != 0f || dragY != 0f) {
            canvas.translate(dragX, dragY)
            val sx = 1f + min(abs(dragX) / dp(220f), 0.12f)
            val sy = 1f - min(abs(dragX) / dp(520f), 0.05f) + min(abs(dragY) / dp(320f), 0.06f)
            canvas.scale(sx, sy, width / 2f, top + curH / 2f)
        }

        // мягкое внешнее свечение акцентом + неоновая обводка
        // амплитуда баса управляет толщиной и яркостью неонового свечения
        val bassNow = if (it.kind == Kind.MUSIC && SpectrumTap.active) {
            ((SpectrumTap.bands[0] + SpectrumTap.bands[1]) / 2f * waveSens).coerceIn(0f, 1f)
        } else 0f
        bassSm += (bassNow - bassSm) * 0.35f
        val waveMusic = edgeWave && it.kind == Kind.MUSIC && !customOn
        val glowAlt = if (waveMusic) paletteAt(palette(), phase() + 0.5f) else accent
        if (cfgGlow > 0f) for (i in 4 downTo 1) {
            glowPaint.color = if (i % 2 == 0) glowAlt else accent
            glowPaint.alpha = (30f / i * cfgGlow * (1f + bassSm * 1.8f)).toInt().coerceIn(0, 255)
            glowPaint.strokeWidth = dp(1f) + i * dp(2.4f) * (1f + bassSm)
            canvas.drawRoundRect(rect, r, r, glowPaint)
        }
        // «рассветное кольцо»: тёплое свечение растёт к моменту звонка будильника
        if (it.kind == Kind.NEXT_ALARM) {
            for (i in 5 downTo 1) {
                glowPaint.color = accent
                glowPaint.alpha = ((18f + it.progress * 50f) / i).toInt().coerceIn(0, 255)
                glowPaint.strokeWidth = dp(1f) + i * dp(3.2f)
                canvas.drawRoundRect(rect, r, r, glowPaint)
            }
        }
        canvas.drawRoundRect(rect, r, r, bgPaint)
        // тонкий стеклянный блик по верхнему краю капсулы
        if (curW > r * 2f) {
            highlight.strokeWidth = dp(1.1f)
            canvas.drawLine(rect.left + r * 0.7f, rect.top + dp(1.2f), rect.right - r * 0.7f, rect.top + dp(1.2f), highlight)
        }
        if (waveMusic && cfgBorder > 0f) {
            drawEdgeWave(canvas, r, t)
        } else if (cfgBorder > 0f) {
            strokePaint.color = accent
            strokePaint.alpha = 200
            canvas.drawRoundRect(rect, r, r, strokePaint)
        }

        // критический заряд: тонкая пульсирующая красная кромка по периметру
        if (BatteryWatch.low) {
            glowPaint.color = 0xFFFF2D3A.toInt()
            glowPaint.alpha = (110 + 120 * (0.5f + 0.5f * sin(t * 4f))).toInt()
            glowPaint.strokeWidth = dp(1.4f)
            canvas.drawRoundRect(rect, r, r, glowPaint)
        }
        // превышение скорости: красная пульсация по контуру
        if (it.kind == Kind.SPEED && it.aux == true) {
            glowPaint.color = 0xFFFF3B30.toInt()
            glowPaint.alpha = (120 + 135 * abs(sin(t * 6f))).toInt()
            glowPaint.strokeWidth = dp(2.2f)
            canvas.drawRoundRect(rect, r, r, glowPaint)
        }
        // RGB-глитч: микросдвиг красного и синего каналов контура на ~230 мс
        val glAge = now - glitchAt
        if (glitchOn && glAge in 0L..230L) {
            val gp = glAge / 230f
            val dx = dp(2.6f) * (1f - gp) * (if ((glAge / 30L) % 2L == 0L) 1f else -0.6f)
            glowPaint.strokeWidth = dp(1.6f)
            tmp.set(rect.left - dx, rect.top, rect.right - dx, rect.bottom)
            glowPaint.color = 0xFFFF2D55.toInt()
            glowPaint.alpha = (200 * (1f - gp)).toInt()
            canvas.drawRoundRect(tmp, r, r, glowPaint)
            tmp.set(rect.left + dx, rect.top, rect.right + dx, rect.bottom)
            glowPaint.color = 0xFF2DA6FF.toInt()
            canvas.drawRoundRect(tmp, r, r, glowPaint)
        }
        // спектральный ободок прогресса: красный → оранжевый → жёлтый → салатовый → зелёный
        if (ringOn && (it.progress >= 0f || it.kind == Kind.SITE_PROGRESS || it.kind == Kind.BUILD) &&
            it.kind != Kind.NEXT_ALARM && it.kind != Kind.SPEED) {
            val p = if (it.progress >= 0f) it.progress.coerceIn(0f, 1f) else (t * 0.35f) % 1f
            ringPath.reset()
            ringPath.addRoundRect(rect, r, r, Path.Direction.CW)
            ringMeasure.setPath(ringPath, false)
            ringSeg.reset()
            ringMeasure.getSegment(0f, ringMeasure.length * max(p, 0.02f), ringSeg, true)
            ringPaint.color = spectrum(p)
            canvas.drawPath(ringSeg, ringPaint)
        }
        // таймер: контур работает как прогресс-бар оставшегося времени
        if (ringOn && it.kind == Kind.TIMER && it.countdown && it.durationMs > 0L && it.frozenText.isEmpty()) {
            val remain = ((it.whenMs - System.currentTimeMillis()).toFloat() / it.durationMs).coerceIn(0f, 1f)
            ringPath.reset()
            ringPath.addRoundRect(rect, r, r, Path.Direction.CW)
            ringMeasure.setPath(ringPath, false)
            ringSeg.reset()
            ringMeasure.getSegment(0f, ringMeasure.length * max(remain, 0.01f), ringSeg, true)
            ringPaint.color = spectrum(remain)
            canvas.drawPath(ringSeg, ringPaint)
        }
        // Edge Aura Pulse: мягкая неоновая волна при новом уведомлении
        val auraAge = SystemClock.uptimeMillis() - auraStart
        if (auraOn && auraAge in 0L..700L) {
            val ap = auraAge / 700f
            for (i in 1..3) {
                val grow = dp(4f) * i + ap * dp(11f)
                tmp.set(rect.left - grow, rect.top - grow, rect.right + grow, rect.bottom + grow)
                glowPaint.color = accent
                glowPaint.alpha = (110f * (1f - ap) / i).toInt().coerceIn(0, 255)
                glowPaint.strokeWidth = dp(2f)
                canvas.drawRoundRect(tmp, r + grow, r + grow, glowPaint)
            }
        }

        // содержимое — по центру растущей капсулы, обрезано её скруглением
        hitN = 0
        seekOn = false
        cassetteRect.setEmpty()
        bodyOn = false
        clip.reset()
        clip.addRoundRect(rect, r, r, Path.Direction.CW)
        val sc = canvas.save()
        canvas.clipPath(clip)
        val rippleAge = now - rippleAt
        if (tapFx && rippleAge in 0L..380L) {
            val rp = rippleAge / 380f
            ripplePaint.color = accent
            ripplePaint.alpha = (90f * (1f - rp)).toInt().coerceIn(0, 255)
            canvas.drawCircle(rippleX - dragX, rippleY - dragY, curW * 0.7f * rp, ripplePaint)
        }
        if (it.kind == Kind.CHARGE) {
            // световая волна по капсуле при зарядке
            val sw = dp(120f)
            val sh = chargeShader ?: LinearGradient(
                0f, 0f, sw, 0f, intArrayOf(0x0030D158, 0x6630D158, 0x0030D158), null, Shader.TileMode.CLAMP
            ).also { chargeShader = it }
            val gx = rect.left - sw + (curW + sw) * ((now % 1400L) / 1400f)
            shaderMatrix.setTranslate(gx, 0f)
            sh.setLocalMatrix(shaderMatrix)
            chargePaint.shader = sh
            canvas.drawRect(rect, chargePaint)
        }
        if (weatherOn()) drawWeather(canvas, dtF, t)
        val shiftX = left + (curW - tW) / 2f
        originX = shiftX
        originY = top
        canvas.translate(shiftX, top)
        @Suppress("DEPRECATION")
        val layer = if (contentAlpha < 255) canvas.saveLayerAlpha(0f, 0f, tW, tH, contentAlpha) else -1
        if (expandedFor(it)) drawExpanded(canvas, it, tW, tH, t) else drawCompact(canvas, it, tW, tH, t)
        if (layer >= 0) canvas.restoreToCount(layer)
        canvas.restoreToCount(sc)
        if (it.kind == Kind.BUILD) drawScope(canvas, left, top + curH, curW, t)
        if (expandedFor(it) && it.kind != Kind.CALL) drawBip(canvas, left + curW - dp(34f), top + curH)

        // индикатор страниц под островом
        if (pageN > 1) {
            val cy = top + curH + dp(7f)
            val total = (pageN - 1) * dp(8f)
            val x0 = width / 2f - total / 2f
            for (i in 0 until pageN) {
                fill.color = if (i == pageI) accent else 0x66FFFFFF
                canvas.drawCircle(x0 + i * dp(8f), cy, dp(2.2f), fill)
            }
        }

        canvas.restoreToCount(gs)
        if (it.kind == Kind.TIMER && com.jarvis.app.v8.PowerGate.screenOn) postInvalidateDelayed(250)
        if (needsFrames()) scheduleFrame()
    }

    private fun baseline(p: Paint, cy: Float) = cy - (p.ascent() + p.descent()) / 2f

    private fun clockOf(ms: Long): String {
        val sec = ms / 1000
        if (sec == clockSec) return clockStr
        clockSec = sec
        val s = sec.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val ss = s % 60
        clockStr = if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%02d:%02d".format(m, ss)
        return clockStr
    }

    /** Бегущие по контуру цветные волны: градиент из 3 цветов + синусоидальная модуляция толщины и яркости. */
    private fun drawEdgeWave(c: Canvas, r: Float, t: Float) {
        ringPath.reset()
        ringPath.addRoundRect(rect, r, r, Path.Direction.CW)
        ringMeasure.setPath(ringPath, false)
        val len = ringMeasure.length
        if (len <= 0f) return
        val pal = palette()
        val b = SpectrumTap.bands
        var level = if (SpectrumTap.active) {
            var sum = 0f
            for (v in b) sum += v
            sum / b.size
        } else if (MediaIslandController.playing) 0.35f + 0.2f * sin(t * 3f * animSpeed) else 0.15f
        level = (level * waveSens).coerceIn(0f, 1f)
        val n = 72
        ringMeasure.getPosTan(0f, wavePos, null)
        var px = wavePos[0]
        var py = wavePos[1]
        val ph = phase()
        val nowMs = SystemClock.uptimeMillis()
        val snareP = SpectrumTap.snarePulse(nowMs)
        val hatP = SpectrumTap.hatPulse(nowMs)
        for (k in 1..n) {
            ringMeasure.getPosTan(len * k / n, wavePos, null)
            val s = k / n.toFloat()
            val wave = sin((s * 3f - waveT * 0.9f) * 6.2832f) * 0.5f + 0.5f
            waveSeg.color = paletteAt(pal, s + ph)
            // снейр усиливает яркость и амплитуду, хай-хэты добавляют мелкую рябь без изменения размера капсулы
            val rip = if (hatP > 0.02f) abs(sin((s * 64f - waveT * 6f) * 6.2832f)) * hatP else 0f
            waveSeg.alpha = (120 + 135 * wave * (1f + snareP * 0.35f) + 40f * snareP).toInt().coerceIn(0, 255)
            waveSeg.strokeWidth = (dp(1.2f) + dp(2.6f) * wave * (0.4f + level + snareP * 0.6f) + dp(1.1f) * rip) * max(0.5f, cfgBorder) * (1f + bassSm * 0.8f)
            c.drawLine(px, py, wavePos[0], wavePos[1], waveSeg)
            px = wavePos[0]
            py = wavePos[1]
        }
    }

    private fun beatActive(): Boolean {
        if (!SpectrumTap.active) return false
        val n = SystemClock.uptimeMillis()
        return n - SpectrumTap.beatAt < 300L || n - SpectrumTap.snareAt < 450L || n - SpectrumTap.hatAt < 260L
    }

    private fun phase(): Float = (waveT * 0.07f) % 1f

    /** Три цвета обложки; для блёклой обложки или без неё — авто-перелив неона. */
    private fun palette(): IntArray {
        val p = MediaIslandController.coverPalette
        if (p.size < 3) return neon
        if (satSrc !== p) {
            satSrc = p
            satCache = IntArray(p.size) { CoverColor.saturate(p[it], colorSat) }
        }
        return satCache
    }

    private fun paletteAt(pal: IntArray, x: Float): Int {
        val n = pal.size
        val f = (((x % 1f) + 1f) % 1f) * n
        val i = f.toInt() % n
        return lerpColor(pal[i], pal[(i + 1) % n], f - f.toInt())
    }

    private fun accentTarget(it: IslandItem): Int = when {
        it.kind == Kind.AIRALERT -> 0xFFFF3B30.toInt()
        it.kind == Kind.PULSE && ((it.aux as? Int) ?: 0) != 0 -> it.aux as Int
        it.kind == Kind.BLUETOOTH && ((it.aux as? Int) ?: -1) in 0..100 -> {
            val lv = it.aux as Int
            if (lv > 60) 0xFF30D158.toInt() else if (lv >= 25) 0xFFFFD60A.toInt() else 0xFFFF3B30.toInt()
        }
        it.kind == Kind.MUSIC && autoColor && !customOn -> paletteAt(palette(), phase())
        it.kind == Kind.SPEED && it.aux == true -> 0xFFFF3B30.toInt()
        it.kind == Kind.ALARM || it.kind == Kind.NEXT_ALARM -> 0xFFFFA040.toInt()
        customOn -> customColor
        else -> themeAccent
    }

    private val spectrumStops = intArrayOf(0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFD60A.toInt(), 0xFFA6E22E.toInt(), 0xFF30D158.toInt())

    private fun spectrum(p: Float): Int {
        val x = p.coerceIn(0f, 1f) * (spectrumStops.size - 1)
        val i = x.toInt().coerceAtMost(spectrumStops.size - 2)
        val f = x - i
        val a = spectrumStops[i]
        val b = spectrumStops[i + 1]
        fun ch(s: Int) = (((a shr s) and 255) + (((b shr s) and 255) - ((a shr s) and 255)) * f).toInt()
        return Color.argb(255, ch(16), ch(8), ch(0))
    }

    private fun lerpColor(a: Int, b: Int, f: Float): Int {
        fun ch(x: Int, y: Int): Int {
            val d = y - x
            return if (abs(d) <= 3) y else (x + d * f).toInt()
        }
        return Color.argb(ch(a ushr 24, b ushr 24), ch((a shr 16) and 255, (b shr 16) and 255), ch((a shr 8) and 255, (b shr 8) and 255), ch(a and 255, b and 255))
    }

    private fun timerText(it: IslandItem): String {
        if (it.kind == Kind.SPEED) return it.title + " км/ч"
        if (it.frozenText.isNotEmpty()) return it.frozenText
        if (it.whenMs <= 0L) return "--:--"
        val now = System.currentTimeMillis()
        val ms = if (it.countdown) it.whenMs - now else now - it.whenMs
        return clockOf(ms)
    }

    // ---- компактная пилюля ----

    /** Тонкая строка у кромки: имя и одна строка текста, тап открывает чат. */
    private fun drawThin(c: Canvas, it: IslandItem, W: Float, H: Float) {
        val cy = H / 2f
        drawIconCircle(c, it, dp(14f), cy, dp(8.5f), 0f)
        val txt = if (it.body.isNotBlank()) it.title + ": " + it.body.replace('\n', ' ')
        else it.title + (if (it.subtitle.isNotBlank()) " \u00B7 " + it.subtitle else "")
        c.drawText(ellCompact.get(txt, smallP, W - dp(40f)), dp(30f), baseline(smallP, cy), smallP)
    }

    /** «Ядро Джарвиса»: неоновый кибер-глаз с параллаксом по наклону; ночью и при низком заряде спокойнее. */
    private fun drawIdle(c: Canvas, W: Float, H: Float, t: Float) {
        val nowMs = SystemClock.uptimeMillis()
        if (nowMs - nightAt > 60_000L) {
            nightAt = nowMs
            val h = (((System.currentTimeMillis() + java.util.TimeZone.getDefault().rawOffset) / 3_600_000L) % 24L).toInt()
            night = h >= 23 || h < 6
        }
        val low = BatteryWatch.low
        val dim = if (low) 0.5f else if (night) 0.45f else 1f
        val speed = if (low) 1.6f else if (night) 0.9f else 2.2f
        val g = gap()
        val cx = if (g > 0f) (W - g) / 4f + dp(6f) else W / 2f
        val cy = H / 2f
        val pulse = 0.5f + 0.5f * sin(t * speed)
        val col = if (low) 0xFFFF3B3B.toInt() else accent
        fill.color = col
        fill.alpha = (70 * dim * (0.6f + 0.4f * pulse)).toInt().coerceIn(0, 255)
        c.drawCircle(cx, cy, dp(11f) + pulse * dp(2f), fill)
        line.color = col
        line.strokeWidth = dp(1.4f)
        line.alpha = (255 * dim * (0.7f + 0.3f * pulse)).toInt().coerceIn(0, 255)
        c.drawCircle(cx, cy, dp(8.5f), line)
        fill.alpha = (200 * dim).toInt().coerceIn(0, 255)
        c.drawCircle(cx, cy, dp(5f) + pulse * dp(1f), fill)
        fill.color = WHITE
        fill.alpha = (255 * dim).toInt().coerceIn(0, 255)
        c.drawCircle(cx + parX * dp(3f), cy + parY * dp(2.2f), dp(2.2f), fill)
        fill.alpha = 255
        line.alpha = 255
        line.strokeWidth = dp(1.8f)
    }

    fun collapseForIme() {
        val it = item ?: return
        if (expandedFor(it)) setExpanded(it, false)
    }

    private fun drawCompact(c: Canvas, it: IslandItem, W: Float, H: Float, t: Float) {
        if (isThin(it)) {
            drawThin(c, it, W, H)
            return
        }
        if (it.kind == Kind.IDLE) {
            drawIdle(c, W, H, t)
            return
        }
        val g = gap()
        val cy = H / 2f
        val pad = dp(10f)
        val rightStart = if (g > 0f) (W + g) / 2f else -1f
        when (it.kind) {
            Kind.MUSIC -> {
                val cs = dp(26f)
                if (miniCover) drawCover(c, pad, cy - cs / 2f, cs, dp(7f))
                val pitch = dp(5.4f)
                val eqW = 5 * pitch + dp(3.2f)
                val eqX = W - pad - dp(2f) - eqW
                drawEq(c, eqX, cy, dp(1.6f), pitch)
                // русский перевод субтитров между обложкой и эквалайзером (с учётом выреза камеры)
                val sub = MediaIslandController.videoSubRu
                if (sub.isNotEmpty()) {
                    val coverR = if (miniCover) pad + cs + dp(8f) else pad
                    val leftB = if (g > 0f) (W - g) / 2f - dp(4f) else eqX - dp(6f)
                    val rightA = if (g > 0f) (W + g) / 2f + dp(4f) else -1f
                    val rightB = eqX - dp(6f)
                    val useRight = g > 0f && (rightB - rightA) > (leftB - coverR)
                    val a = if (useRight) rightA else coverR
                    val b = if (useRight) rightB else leftB
                    if (b - a > dp(24f)) c.drawText(ellVideo.get(sub, videoP, b - a), a, baseline(videoP, cy), videoP)
                }
            }
            Kind.VOICE -> {
                val lvl = IslandBus.voiceLevel.coerceIn(0f, 1f)
                val prevSmooth = smoothVoice
                smoothVoice += (lvl - smoothVoice) * 0.35f
                if (voiceWaveOn) {
                    // многослойная неоновая волна по нижней грани: громкость — амплитуда, изменение громкости — «интонация»
                    val into = abs(smoothVoice - prevSmooth) * 10f
                    for (k in 0 until 3) {
                        glyphPath.reset()
                        val amp = dp(2f) + (smoothVoice + into).coerceAtMost(1f) * dp(7f) * (1f - 0.22f * k)
                        val ph = t * (5f + k * 1.7f + smoothVoice * 4f)
                        for (i in 0..24) {
                            val f = i / 24f
                            val x = pad + f * (W - 2 * pad)
                            val yy = H - dp(7f) + sin(f * 9.4248f + ph + k) * amp * sin(f * 3.1416f)
                            if (i == 0) glyphPath.moveTo(x, yy) else glyphPath.lineTo(x, yy)
                        }
                        line.color = voiceCols[k]
                        line.alpha = 210 - k * 50
                        line.strokeWidth = dp(1.6f)
                        c.drawPath(glyphPath, line)
                    }
                    line.alpha = 255
                    line.strokeWidth = dp(1.8f)
                    val partialW = IslandBus.voicePartial
                    val txtW = partialW.ifBlank { "Слушаю…" }
                    smallP.color = if (partialW.isBlank()) 0x99FFFFFF.toInt() else WHITE
                    val txW = if (g > 0f) rightStart else pad + dp(8f)
                    c.drawText(ellVoice.get(txtW, smallP, W - dp(14f) - txW, TextUtils.TruncateAt.START), txW, cy - dp(3f), smallP)
                    smallP.color = 0xB3FFFFFF.toInt()
                    return
                }
                val x0 = pad + dp(8f)
                fill.color = accent
                for (i in 0..4) {
                    val wave = sin(t * 7f + i * 1.2f) * 0.5f + 0.5f
                    val rr = dp(2.4f) + smoothVoice * dp(2.8f) * wave
                    val yy = cy + (wave - 0.5f) * smoothVoice * dp(10f)
                    c.drawCircle(x0 + i * dp(9f), yy, rr, fill)
                }
                val tx = if (g > 0f) rightStart else x0 + 5 * dp(9f) + dp(6f)
                val maxW = W - dp(14f) - tx
                val partial = IslandBus.voicePartial
                val txt = partial.ifBlank { "Слушаю…" }
                smallP.color = if (partial.isBlank()) 0x99FFFFFF.toInt() else WHITE
                c.drawText(ellVoice.get(txt, smallP, maxW, TextUtils.TruncateAt.START), tx, baseline(smallP, cy), smallP)
                smallP.color = 0xB3FFFFFF.toInt()
            }
            Kind.TIMER, Kind.RECORD, Kind.DOWNLOAD, Kind.SITE_PROGRESS, Kind.HOOK, Kind.BUILD, Kind.TRACKER, Kind.SPEED, Kind.NEXT_ALARM -> {
                val iconX = pad + dp(11f)
                drawGlyph(c, it.kind, iconX, cy, dp(10f), t)
                val tx = if (g > 0f) rightStart else iconX + dp(18f)
                val maxW = W - dp(12f) - tx
                val timeKind = it.kind == Kind.TIMER || it.kind == Kind.RECORD || it.kind == Kind.HOOK ||
                    it.kind == Kind.BUILD || it.kind == Kind.SPEED
                val label = when {
                    it.kind == Kind.NEXT_ALARM -> it.title
                    timeKind -> timerText(it)
                    it.kind == Kind.DOWNLOAD -> if (it.progress >= 0f) "${(it.progress * 100).toInt()}%" else it.title
                    else -> it.title
                }
                val p = if (timeKind || it.kind == Kind.NEXT_ALARM) clockP else smallP
                c.drawText(ellCompact.get(label, p, maxW), tx, baseline(p, cy), p)
                if ((it.kind == Kind.DOWNLOAD || it.kind == Kind.TRACKER) && it.progress >= 0f) {
                    drawBar(c, pad + dp(6f), H - dp(6f), W - pad - dp(6f), dp(2.5f), it.progress)
                }
                if (it.kind == Kind.SITE_PROGRESS || it.kind == Kind.BUILD ||
                    ((it.kind == Kind.DOWNLOAD || it.kind == Kind.TRACKER) && it.indeterminate)) {
                    drawSweep(c, pad + dp(6f), H - dp(5f), W - pad - dp(6f), dp(2.5f), t)
                }
            }
            else -> {
                val iconX = pad + dp(13f)
                drawIconCircle(c, it, iconX, cy, dp(13f), t)
                val tx = if (g > 0f) rightStart else iconX + dp(20f)
                val maxW = W - dp(12f) - tx
                c.drawText(ellCompact.get(it.title, smallP, maxW), tx, baseline(smallP, cy), smallP)
            }
        }
    }

    // ---- осциллограф сборки и Bip ----

    private val fxPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    private fun drawScope(c: Canvas, l: Float, bottom: Float, w: Float, t: Float) {
        com.jarvis.app.ui.Vibe.init(context)
        if (com.jarvis.app.ui.Vibe.eco) return
        fxPaint.color = 0xFF3EE0FF.toInt()
        fxPaint.strokeWidth = dp(1.2f)
        var x = l + dp(18f)
        var y = bottom - dp(6f)
        val step = dp(5f)
        while (x + step < l + w - dp(18f)) {
            val ny = bottom - dp(6f) + kotlin.math.sin(x / dp(9f) + t * 6f) * kotlin.math.sin(t * 2f + x / dp(40f)) * dp(4f)
            c.drawLine(x, y, x + step, ny, fxPaint)
            x += step
            y = ny
        }
    }

    /** Выглядывает из-под нижней кромки, ниже кнопок; кивает на бит. */
    private fun drawBip(c: Canvas, x: Float, bottom: Float) {
        com.jarvis.app.ui.Vibe.init(context)
        if (com.jarvis.app.ui.Vibe.eco) return
        if (!com.jarvis.app.ui.Vibe.bip) return
        // не залезать на точки страниц под островом
        if (pageN > 1 && x - dp(9f) < width / 2f + (pageN - 1) * dp(4f) + dp(4f)) return
        val nod = com.jarvis.app.player.AudioEnergyBus.beatPulse * dp(3f)
        val r = dp(9f)
        fxPaint.color = 0xFF3EE0FF.toInt()
        c.drawArc(x - r, bottom - r + nod, x + r, bottom + r + nod, 0f, 180f, true, fxPaint)
        fxPaint.color = 0xFF061018.toInt()
        c.drawCircle(x - r * 0.4f, bottom + r * 0.35f + nod, dp(1.6f), fxPaint)
        c.drawCircle(x + r * 0.4f, bottom + r * 0.35f + nod, dp(1.6f), fxPaint)
    }

    // ---- раскрытая карточка ----

    private fun drawExpanded(c: Canvas, it: IslandItem, W: Float, H: Float, t: Float) {
        if (it.kind == Kind.MUSIC) {
            drawMusic(c, W, H, t)
            return
        }
        val pad = dp(16f)
        var y = pad
        val ic = dp(22f)
        drawIconCircle(c, it, pad + ic, y + ic, ic, t)
        if (it.kind == Kind.MESSAGE) {
            // счётчик непрочитанных из этого чата
            val cnt = (it.aux as? Int) ?: 0
            if (cnt > 1) {
                if (cnt != badgeCnt) {
                    badgeCnt = cnt
                    badgeStr = cnt.toString()
                }
                val bx = pad + ic * 2 - dp(3f)
                val by = y + dp(5f)
                fill.color = accent
                c.drawCircle(bx, by, dp(9f), fill)
                btnP.color = 0xFF09090B.toInt()
                btnP.textSize = dp(11f)
                c.drawText(badgeStr, bx, baseline(btnP, by), btnP)
                btnP.color = WHITE
                btnP.textSize = dp(14f)
            }
        }
        val tx = pad + ic * 2 + dp(12f)
        val maxW = W - pad - tx
        c.drawText(ellTitle.get(it.title, titleP, maxW), tx, y + dp(19f), titleP)
        val sub = if (it.kind == Kind.CONFIRM) {
            val left = max(0f, (it.durationMs - (SystemClock.elapsedRealtime() - it.postedAt)) / 1000f)
            "Выполню через ${ceil(left).toInt()} с"
        } else it.subtitle
        if (sub.isNotBlank()) c.drawText(ellSub.get(sub, subP, maxW), tx, y + dp(37f), subP)
        y += dp(44f)

        val img = it.image
        if (img != null && !img.isRecycled) {
            y += dp(10f)
            val side = dp(146f)
            val ix = (W - side) / 2f
            tmp.set(ix - dp(5f), y - dp(5f), ix + side + dp(5f), y + side + dp(5f))
            fill.color = WHITE
            c.drawRoundRect(tmp, dp(10f), dp(10f), fill)
            tmp.set(ix, y, ix + side, y + side)
            c.drawBitmap(img, null, tmp, bmpPaint)
            y += side + dp(6f)
        }

        if (hasBig(it)) {
            y += dp(6f)
            c.drawText(timerText(it), W / 2f, y + dp(38f), bigP)
            y += dp(50f)
        }
        val bh = bodyVisibleHeight(it, W)
        if (bh > 0f) {
            y += dp(10f)
            val l = bodyLayoutFor(it.body, (W - 2 * pad).toInt(), bodyMaxLines(it.kind))
            if (it.kind == Kind.ANSWER && teleOn) autoScrollTele(it, l, bh)
            val sc = c.save()
            c.clipRect(pad, y, W - pad, y + bh)
            c.translate(pad, y - scrollY.coerceIn(0f, bodyMaxScroll))
            drawBodyText(c, it, l)
            c.restoreToCount(sc)
            if (isScroll(it.kind) && bodyMaxScroll > 0f) {
                bodyOn = true
                bodyL = pad + originX
                bodyR = W - pad + originX
                bodyT = y + originY
                bodyB = y + bh + originY
            }
            y += bh
        }
        if (it.chips.isNotEmpty()) {
            y += dp(10f)
            drawChips(c, it.chips, pad, y, W - pad)
            y += dp(34f)
        }
        if (hasBar(it)) {
            y += dp(12f)
            when {
                it.kind == Kind.CONFIRM -> {
                    val f = 1f - ((SystemClock.elapsedRealtime() - it.postedAt).toFloat() / it.durationMs).coerceIn(0f, 1f)
                    drawBar(c, pad, y, W - pad, dp(6f), f)
                }
                it.progress >= 0f -> drawBar(c, pad, y, W - pad, dp(6f), it.progress)
                else -> drawSweep(c, pad, y, W - pad, dp(6f), t)
            }
            y += dp(6f)
        }
        if (it.actions.isNotEmpty()) {
            y += dp(14f)
            drawButtons(c, it.actions, pad, y, W - pad)
        }
    }

    private fun toneBg(tone: Tone): Int = when (tone) {
        Tone.NEUTRAL -> 0x24FFFFFF
        Tone.ACCENT -> accent
        Tone.POSITIVE -> 0xFF30D158.toInt()
        Tone.DANGER -> 0xFFFF453A.toInt()
    }

    private fun toneFg(tone: Tone): Int = when (tone) {
        Tone.ACCENT -> 0xFF09090B.toInt()
        Tone.POSITIVE -> 0xFF04140A.toInt()
        else -> WHITE
    }

    private fun drawChips(c: Canvas, chips: List<IslandAction>, l: Float, y: Float, r: Float) {
        val n = min(chips.size, 3)
        val gap = dp(6f)
        val h = dp(34f)
        val cw = (r - l - gap * (n - 1)) / n
        btnP.textSize = dp(12.5f)
        for (i in 0 until n) {
            val a = chips[i]
            val x = l + i * (cw + gap)
            tmp.set(x, y, x + cw, y + h)
            fill.color = (accent and 0x00FFFFFF) or 0x40000000
            c.drawRoundRect(tmp, h / 2f, h / 2f, fill)
            btnP.color = WHITE
            c.drawText(ellChip[i].get(a.label, btnP, cw - dp(14f)), x + cw / 2f, baseline(btnP, y + h / 2f), btnP)
            addHit(x, y, x + cw, y + h, a, 0)
        }
        btnP.textSize = dp(14f)
    }

    private fun drawButtons(c: Canvas, actions: List<IslandAction>, l: Float, y: Float, r: Float) {
        val n = min(actions.size, 3)
        val gap = dp(8f)
        val bw = (r - l - gap * (n - 1)) / n
        val bh = dp(if (bigBtn) 60f else 44f)
        for (i in 0 until n) {
            val a = actions[i]
            val x = l + i * (bw + gap)
            tmp.set(x, y, x + bw, y + bh)
            fill.color = toneBg(a.tone)
            c.drawRoundRect(tmp, bh / 2f, bh / 2f, fill)
            btnP.color = toneFg(a.tone)
            c.drawText(ellBtn[i].get(a.label, btnP, bw - dp(12f)), x + bw / 2f, baseline(btnP, y + bh / 2f), btnP)
            addHit(x, y, x + bw, y + bh, a, 0)
        }
    }

    private fun addHit(l: Float, t: Float, r: Float, b: Float, a: IslandAction?, code: Int) {
        val h = if (hitN < hits.size) hits[hitN] else Hit().also { hits.add(it) }
        h.l = l + originX
        h.t = t + originY
        h.r = r + originX
        h.b = b + originY
        h.action = a
        h.code = code
        hitN++
    }

    private fun drawBar(c: Canvas, l: Float, y: Float, r: Float, h: Float, frac: Float) {
        tmp.set(l, y, r, y + h)
        fill.color = 0x33FFFFFF
        c.drawRoundRect(tmp, h / 2f, h / 2f, fill)
        val f = frac.coerceIn(0f, 1f)
        if (f > 0f) {
            tmp.set(l, y, l + (r - l) * f, y + h)
            fill.color = accent
            c.drawRoundRect(tmp, h / 2f, h / 2f, fill)
        }
    }

    private fun drawSweep(c: Canvas, l: Float, y: Float, r: Float, h: Float, t: Float) {
        tmp.set(l, y, r, y + h)
        fill.color = 0x26FFFFFF
        c.drawRoundRect(tmp, h / 2f, h / 2f, fill)
        val span = r - l
        val seg = span * 0.32f
        val p = ((t * 0.9f) % 1f)
        val x0 = l - seg + (span + seg) * p
        tmp.set(max(l, x0), y, min(r, x0 + seg), y + h)
        if (tmp.width() > 0f) {
            fill.color = accent
            c.drawRoundRect(tmp, h / 2f, h / 2f, fill)
        }
    }

    // ---- иконки ----

    private fun drawIconCircle(c: Canvas, it: IslandItem, cx: Float, cy: Float, r: Float, t: Float) {
        val bmp = it.icon
        if (it.kind == Kind.CALL || it.kind == Kind.ALARM) {
            val pulse = (sin(t * 5f) * 0.5f + 0.5f)
            glowPaint.color = accent
            glowPaint.alpha = (140 * (1f - pulse)).toInt()
            glowPaint.strokeWidth = dp(2f)
            c.drawCircle(cx, cy, r + pulse * dp(7f), glowPaint)
        }
        if (bmp != null && !bmp.isRecycled) {
            if (iconShaderFor !== bmp) {
                iconShaderFor = bmp
                iconShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            shaderMatrix.setScale(2 * r / bmp.width, 2 * r / bmp.height)
            shaderMatrix.postTranslate(cx - r, cy - r)
            iconShader?.setLocalMatrix(shaderMatrix)
            bmpPaint.shader = iconShader
            c.drawCircle(cx, cy, r, bmpPaint)
            bmpPaint.shader = null
            return
        }
        if (it.kind == Kind.AIRALERT) {
            // жёлто-красный бейдж воздушной тревоги
            fill.color = 0xFFFFC400.toInt()
            c.drawCircle(cx, cy, r, fill)
            glyphP.textSize = r * 1.25f
            glyphP.color = 0xFFD0021B.toInt()
            c.drawText("\u26A0", cx, baseline(glyphP, cy), glyphP)
            return
        }
        fill.color = (accent and 0x00FFFFFF) or 0x40000000
        c.drawCircle(cx, cy, r, fill)
        drawGlyph(c, it.kind, cx, cy, r * 0.55f, t)
    }

    private fun drawGlyph(c: Canvas, kind0: Kind, cx: Float, cy: Float, r: Float, t: Float) {
        val kind = when (kind0) {
            Kind.HOOK -> Kind.RECORD
            Kind.BUILD -> Kind.SITE_PROGRESS
            else -> kind0
        }
        when (kind) {
            Kind.CHARGE -> {
                glyphPath.reset()
                glyphPath.moveTo(cx + 0.15f * r, cy - 1.0f * r)
                glyphPath.lineTo(cx - 0.55f * r, cy + 0.1f * r)
                glyphPath.lineTo(cx - 0.02f * r, cy + 0.1f * r)
                glyphPath.lineTo(cx - 0.15f * r, cy + 1.0f * r)
                glyphPath.lineTo(cx + 0.55f * r, cy - 0.1f * r)
                glyphPath.lineTo(cx + 0.02f * r, cy - 0.1f * r)
                glyphPath.close()
                fill.color = 0xFFFFD60A.toInt()
                c.drawPath(glyphPath, fill)
            }
            Kind.TIMER -> {
                line.color = accent
                c.drawCircle(cx, cy, r * 0.85f, line.also { p -> p.style = Paint.Style.STROKE })
                c.drawLine(cx, cy, cx, cy - r * 0.55f, line)
                c.drawLine(cx, cy, cx + r * 0.4f, cy + r * 0.2f, line)
            }
            Kind.RECORD -> {
                val pulse = 0.55f + 0.45f * (sin(t * 5f) * 0.5f + 0.5f)
                fill.color = 0xFFFF453A.toInt()
                fill.alpha = (255 * pulse).toInt()
                c.drawCircle(cx, cy, r * 0.62f, fill)
                fill.alpha = 255
            }
            Kind.BLUETOOTH -> {
                glyphPath.reset()
                glyphPath.moveTo(cx - 0.5f * r, cy - 0.5f * r)
                glyphPath.lineTo(cx + 0.5f * r, cy + 0.5f * r)
                glyphPath.lineTo(cx, cy + 1.0f * r)
                glyphPath.lineTo(cx, cy - 1.0f * r)
                glyphPath.lineTo(cx + 0.5f * r, cy - 0.5f * r)
                glyphPath.lineTo(cx - 0.5f * r, cy + 0.5f * r)
                line.color = accent
                c.drawPath(glyphPath, line)
            }
            Kind.DOWNLOAD -> {
                line.color = accent
                c.drawLine(cx, cy - r * 0.7f, cx, cy + r * 0.45f, line)
                c.drawLine(cx - r * 0.5f, cy + r * 0.0f, cx, cy + r * 0.5f, line)
                c.drawLine(cx + r * 0.5f, cy + r * 0.0f, cx, cy + r * 0.5f, line)
                c.drawLine(cx - r * 0.6f, cy + r * 0.85f, cx + r * 0.6f, cy + r * 0.85f, line)
            }
            Kind.SITE_PROGRESS -> {
                line.color = accent
                tmp.set(cx - r * 0.8f, cy - r * 0.8f, cx + r * 0.8f, cy + r * 0.8f)
                c.drawArc(tmp, (t * 420f) % 360f, 250f, false, line)
            }
            else -> {
                glyphP.textSize = r * 1.7f
                glyphP.color = accent
                val g = when (kind) {
                    Kind.CALL -> "\uD83D\uDCDE"
                    Kind.MESSAGE -> "\uD83D\uDCAC"
                    Kind.BLUETOOTH -> "\uD83C\uDFA7"
                    Kind.SITE_READY -> "\uD83C\uDF10"
                    Kind.ANSWER -> "\u2726"
                    Kind.CONFIRM -> "\u23F1"
                    Kind.MUSIC -> "\u266A"
                    Kind.SPEED -> "\uD83D\uDE97"
                    Kind.ALARM, Kind.NEXT_ALARM -> "\u23F0"
                    Kind.CALL_ACTIVE -> "\uD83D\uDCDE"
                    Kind.QR -> "\u25A6"
                    Kind.OTP -> "\uD83D\uDD11"
                    Kind.QUICK -> "\u26A1"
                    Kind.TRACKER -> "\uD83D\uDCE6"
                    Kind.BATTERY -> "\uD83D\uDD0B"
                    Kind.CLIP -> "\uD83D\uDCCB"
                    Kind.LOOKUP -> "\uD83D\uDD0E"
                    Kind.TRACKID -> "\uD83C\uDFB5"
                    else -> "\u2022"
                }
                c.drawText(g, cx, baseline(glyphP, cy), glyphP)
            }
        }
    }

    // ---- плеер ----

    private fun drawCover(c: Canvas, x: Float, y: Float, size: Float, radius: Float) {
        val bmp = MediaIslandController.cover
        tmp.set(x, y, x + size, y + size)
        if (bmp == null || bmp.isRecycled) {
            fill.color = (accent and 0x00FFFFFF) or 0x55000000
            c.drawRoundRect(tmp, radius, radius, fill)
            glyphP.textSize = size * 0.5f
            glyphP.color = accent
            c.drawText("\u266A", x + size / 2f, baseline(glyphP, y + size / 2f), glyphP)
            return
        }
        val ver = MediaIslandController.coverVersion
        if (coverShader == null || coverShaderVer != ver) {
            coverShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            coverShaderVer = ver
        }
        shaderMatrix.setScale(size / bmp.width, size / bmp.height)
        shaderMatrix.postTranslate(x, y)
        coverShader?.setLocalMatrix(shaderMatrix)
        coverPaint.shader = coverShader
        c.drawRoundRect(tmp, radius, radius, coverPaint)
        coverPaint.shader = null
    }

    /** Уровень столбца: реальный спектр, если он есть, иначе плавная имитация по времени трека. */
    private fun bandLevel(col: Int, tt: Float, playing: Boolean): Float {
        if (!playing) return 0.08f
        val real = SpectrumTap.bands
        val v = if (SpectrumTap.active && col < real.size) real[col] else
            (0.55f * sin(tt * (2.3f + col * 0.41f) * animSpeed + col * 1.3f) + 0.45f * sin(tt * (4.1f - col * 0.23f) * animSpeed + col * 0.7f)) * 0.5f + 0.5f
        return (v * waveSens).coerceIn(0.05f, 1f)
    }

    /** Волна в выбранном стиле: точки, синусоида, бары, кольцо. cy — вертикальный центр, x — левый край. */
    private fun drawEq(c: Canvas, x: Float, cy: Float, dotR: Float, pitch: Float) {
        if (waveStyle == "none") return
        val playing = MediaIslandController.playing
        val tt = MediaIslandController.positionMs() / 1000f
        val boxW = 5 * pitch + 2 * dotR
        val boxH = 3 * pitch + 2 * dotR
        when (waveStyle) {
            "bars" -> {
                val bw = dotR * 2.3f
                for (col in 0 until 6) {
                    val h = max(bw, bandLevel(col, tt, playing) * boxH)
                    val bx = x + col * pitch
                    tmp.set(bx, cy - h / 2f, bx + bw, cy + h / 2f)
                    fill.color = accent
                    c.drawRoundRect(tmp, bw / 2f, bw / 2f, fill)
                }
            }
            "sine" -> {
                glyphPath.reset()
                var avg = 0f
                for (col in 0 until 6) avg += bandLevel(col, tt, playing)
                avg /= 6f
                val amp = (boxH / 2f) * avg
                val steps = 18
                for (k in 0..steps) {
                    val f = k / steps.toFloat()
                    val yy = cy + sin(tt * 6f * animSpeed + f * 9f) * amp * (0.35f + 0.65f * sin(f * 3.1416f))
                    if (k == 0) glyphPath.moveTo(x + f * boxW, yy) else glyphPath.lineTo(x + f * boxW, yy)
                }
                line.color = accent
                line.strokeWidth = dp(1.8f)
                c.drawPath(glyphPath, line)
            }
            "ring" -> {
                var avg = 0f
                for (col in 0 until 6) avg += bandLevel(col, tt, playing)
                avg /= 6f
                val rr = boxH * 0.32f + avg * boxH * 0.28f
                line.color = accent
                line.strokeWidth = dp(1.8f)
                c.drawCircle(x + boxW / 2f, cy, rr, line)
                fill.color = accent
                fill.alpha = 70
                c.drawCircle(x + boxW / 2f, cy, rr * 0.5f, fill)
                fill.alpha = 255
            }
            else -> {
                val top = cy - 1.5f * pitch
                for (col in 0 until 6) {
                    val lit = (bandLevel(col, tt, playing) * 4f + 0.5f).toInt().coerceIn(1, 4)
                    for (row in 0 until 4) {
                        val on = (3 - row) < lit
                        fill.color = accent
                        fill.alpha = if (on) 255 else 46
                        c.drawCircle(x + dotR + col * pitch, top + row * pitch, dotR, fill)
                    }
                }
                fill.alpha = 255
            }
        }
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun drawMusic(c: Canvas, W: Float, H: Float, t: Float) {
        val m = MediaIslandController
        val pad = dp(16f)
        val pos = m.positionMs()
        var y = pad
        val disc = dp(56f)
        if (vinylOn) {
            drawVinyl(c, pad, y, disc)
        } else {
            drawCover(c, pad, y, dp(48f), dp(10f))
            addHit(pad, y, pad + dp(48f), y + dp(48f), null, 4)
        }
        val tx = pad + (if (vinylOn) disc else dp(48f)) + dp(12f)
        val pitch = dp(6.4f)
        val eqW = 5 * pitch + dp(3.6f)
        val textMax = W - pad - eqW - dp(12f) - tx
        c.drawText(ellTitle.get(m.shownTitle.ifBlank { "Без названия" }, titleP, textMax), tx, y + dp(21f), titleP)
        c.drawText(ellSub.get(m.shownArtist, subP, textMax), tx, y + dp(40f), subP)
        drawEq(c, W - pad - eqW, y + dp(24f), dp(1.8f), pitch)
        // примерный BPM по детектору ударов
        val nowBpm = SystemClock.uptimeMillis()
        if (SpectrumTap.bpmKnown(nowBpm)) {
            val bi = SpectrumTap.bpm.toInt()
            if (bi != bpmInt) {
                bpmInt = bi
                bpmStr = "~$bi BPM"
            }
            timeP.textAlign = Paint.Align.RIGHT
            c.drawText(bpmStr, W - pad, y + dp(50f), timeP)
            timeP.textAlign = Paint.Align.LEFT
        }
        if (scratching) drawScratchTime(c, tx, y, W, pad)
        y += (if (vinylOn) dp(56f) else dp(48f)) + dp(12f)

        val ly = lyricsShown()
        if (ly != null) {
            val lyTop = y
            drawOffsetPills(c, W, lyTop, pad)
            y += dp(22f)
            val lh = drawLyrics(c, ly, W, y, pad, m.lyricPosition())
            if (abs(lh - lastLyH) > 0.5f) {
                // высота блока изменилась (длинная строка): пружина мягко подгоняет карточку
                lastLyH = lh
                post { retarget() }
            }
            y += lh + dp(6f)
        } else if (m.videoSubRu.isNotEmpty()) {
            // нет текста песни, но есть живой перевод субтитров видео: блок из 2 строк
            y += drawVideoSub(c, W, y, pad)
        }

        // прогресс-бар и время
        val dur = m.durationMs
        val frac = if (seeking) seekFrac else if (dur > 0) pos / dur.toFloat() else 0f
        val shownPos = if (seeking && dur > 0) (seekFrac * dur).toLong() else pos
        val timeW = dp(34f)
        val barL = pad + timeW + dp(6f)
        val barR = W - pad - timeW - dp(6f)
        val barY = y + dp(5f)
        timeP.textAlign = Paint.Align.LEFT
        c.drawText(fmt(shownPos), pad, baseline(timeP, barY + dp(3f)), timeP)
        if (dur > 0) {
            timeP.textAlign = Paint.Align.RIGHT
            c.drawText("-" + fmt(dur - shownPos), W - pad, baseline(timeP, barY + dp(3f)), timeP)
        }
        timeP.textAlign = Paint.Align.LEFT
        drawBar(c, barL, barY, barR, dp(6f), frac)
        if (seeking) {
            fill.color = WHITE
            c.drawCircle(barL + (barR - barL) * frac.coerceIn(0f, 1f), barY + dp(3f), dp(6f), fill)
        }
        if (dur > 0) {
            seekOn = true
            seekL = barL + originX
            seekR = barR + originX
            seekT = barY - dp(14f) + originY
            seekB = barY + dp(20f) + originY
        }
        y += dp(24f)

        // кнопки << ▶/❚❚ >>
        val cy = y + dp(26f)
        val cx = W / 2f
        val step = dp(76f)
        drawSkip(c, cx - step, cy, false)
        drawSkip(c, cx + step, cy, true)
        fill.color = WHITE
        c.drawCircle(cx, cy, dp(23f), fill)
        fill.color = 0xFF09090B.toInt()
        if (m.playing) {
            tmp.set(cx - dp(8f), cy - dp(9f), cx - dp(3f), cy + dp(9f))
            c.drawRoundRect(tmp, dp(1.5f), dp(1.5f), fill)
            tmp.set(cx + dp(3f), cy - dp(9f), cx + dp(8f), cy + dp(9f))
            c.drawRoundRect(tmp, dp(1.5f), dp(1.5f), fill)
        } else {
            glyphPath.reset()
            glyphPath.moveTo(cx - dp(6f), cy - dp(10f))
            glyphPath.lineTo(cx + dp(10f), cy)
            glyphPath.lineTo(cx - dp(6f), cy + dp(10f))
            glyphPath.close()
            c.drawPath(glyphPath, fill)
        }
        val half = dp(26f)
        addHit(cx - step - half, cy - half, cx - step + half, cy + half, null, 1)
        addHit(cx - half, cy - half, cx + half, cy + half, null, 2)
        addHit(cx + step - half, cy - half, cx + step + half, cy + half, null, 3)
        drawLoopButton(c, W, cy, pad)
        drawCassette(c, pad + dp(16f), cy)
    }

    private fun drawCassette(c: Canvas, x: Float, cy: Float) {
        if (!cassetteHeld && !com.jarvis.app.player.JarvisAudioPlayer.isPlayingNow()) return
        fill.color = if (cassetteHeld) accent else 0x33FFFFFF
        c.drawCircle(x, cy, dp(15f), fill)
        fill.color = if (cassetteHeld) 0xFF09090B.toInt() else accent
        c.drawCircle(x - dp(5f), cy, dp(3.5f), fill)
        c.drawCircle(x + dp(5f), cy, dp(3.5f), fill)
        c.drawRect(x - dp(5f), cy + dp(2.5f), x + dp(5f), cy + dp(3.5f), fill)
        cassetteRect.set(x - dp(20f) + originX, cy - dp(20f) + originY, x + dp(20f) + originX, cy + dp(20f) + originY)
    }

    /** Пилюли «−0.5с» и «+0.5с» для подгонки текста под slowed / sped up; рядом текущее смещение. */
    private fun drawOffsetPills(c: Canvas, W: Float, top: Float, pad: Float) {
        val h = dp(18f)
        val pw = dp(38f)
        val gap = dp(4f)
        // быстрая кнопка карточки-цитаты по текущей строке
        fill.color = 0x33FFFFFF
        c.drawCircle(pad + dp(10f), top + h / 2f, dp(9f), fill)
        glyphP.textSize = dp(15f)
        glyphP.color = accent
        c.drawText("\u201C", pad + dp(10f), baseline(glyphP, top + h / 2f + dp(2.5f)), glyphP)
        addHit(pad, top, pad + dp(22f), top + h, null, 8)
        val plusL = W - pad - pw
        val minusL = plusL - gap - pw
        fill.color = 0x33FFFFFF
        tmp.set(minusL, top, minusL + pw, top + h)
        c.drawRoundRect(tmp, h / 2f, h / 2f, fill)
        c.drawText("\u22120.5с", minusL + pw / 2f, baseline(pillP, top + h / 2f), pillP)
        tmp.set(plusL, top, plusL + pw, top + h)
        c.drawRoundRect(tmp, h / 2f, h / 2f, fill)
        c.drawText("+0.5с", plusL + pw / 2f, baseline(pillP, top + h / 2f), pillP)
        val off = MediaIslandController.lyricsOffsetMs
        if (off != 0L) {
            if (off != offsetShown) {
                offsetShown = off
                offsetLabel = (if (off > 0) "+" else "\u2212") + "%.1f".format(abs(off) / 1000f) + "с"
            }
            val label = offsetLabel
            pillP.textAlign = Paint.Align.RIGHT
            c.drawText(label, minusL - dp(6f), baseline(pillP, top + h / 2f), pillP)
            pillP.textAlign = Paint.Align.CENTER
        }
        addHit(minusL, top, minusL + pw, top + h, null, 5)
        addHit(plusL, top, plusL + pw, top + h, null, 6)
    }

    /** Строка текста под пальцем (для копирования по долгому нажатию). */
    private fun lyricLineAt(viewY: Float): String? {
        val ly = viewY - originY
        for (i in 0 until bandN) if (ly in bandTop[i]..bandBot[i]) return bandText[i]
        return null
    }

    /** Долгое нажатие по строке: копия в буфер и карточка-цитата 1080×1350 с меню «Поделиться». */
    private fun copyLine(line: String) {
        IslandClip.setClipboard(context, "\u00AB" + line + "\u00BB \u2014 " + MediaIslandController.shownArtist)
        IslandHaptics.tap()
        IslandApi.note("Караоке", "Готовлю карточку-цитату…", 1500L)
        (context.applicationContext as? com.jarvis.app.JarvisApp)?.let { QuoteCard.share(it, line) }
    }

    private fun teleShown(it: IslandItem): Int =
        if (teleOn && it.kind == Kind.ANSWER) ((SystemClock.elapsedRealtime() - it.postedAt) / 1000f * 70f).toInt() else Int.MAX_VALUE

    private fun autoScrollTele(it: IslandItem, l: StaticLayout, bh: Float) {
        val total = l.text.length
        val shown = teleShown(it)
        if (shown >= total || bodyMaxScroll <= 0f) return
        val li = l.getLineForOffset(shown.coerceIn(0, total))
        scrollY = (l.getLineBottom(li) - bh).coerceIn(0f, bodyMaxScroll)
    }

    /** Ответ телетайпом: буквы печатаются по очереди, на конце неоновый курсор. */
    private fun drawBodyText(c: Canvas, it: IslandItem, l: StaticLayout) {
        val total = l.text.length
        val shown = teleShown(it)
        val age = SystemClock.elapsedRealtime() - it.postedAt
        if (shown >= total && (!teleOn || it.kind != Kind.ANSWER || age > (total / 70f + 1.4f) * 1000f)) {
            l.draw(c)
            return
        }
        val n = shown.coerceIn(0, total)
        for (i in 0 until l.lineCount) {
            val ls = l.getLineStart(i)
            val le = l.getLineEnd(i)
            if (n <= ls) break
            val clipX = if (n >= le) l.width.toFloat() else l.getPrimaryHorizontal(n)
            val s2 = c.save()
            c.clipRect(0f, l.getLineTop(i).toFloat(), clipX + 1f, l.getLineBottom(i).toFloat())
            l.draw(c)
            c.restoreToCount(s2)
        }
        if (n < total || (SystemClock.uptimeMillis() / 450L) % 2L == 0L) {
            val li = l.getLineForOffset(n.coerceAtMost(total))
            val cx = if (n >= total) l.getLineRight(li) else l.getPrimaryHorizontal(n)
            fill.color = accent
            tmp.set(cx + dp(1f), l.getLineTop(li) + dp(2f), cx + dp(7f), l.getLineBottom(li) - dp(1f))
            c.drawRoundRect(tmp, dp(1.5f), dp(1.5f), fill)
        }
    }

    private fun drawVideoSub(c: Canvas, W: Float, top: Float, pad: Float): Float {
        val ru = MediaIslandController.videoSubRu
        val key = ru.hashCode().toString() + "|" + W.toInt()
        if (key != videoKey || videoLayout == null) {
            videoLayout = layoutOf(ru, videoBodyP, W - 2 * pad, 2, true)
            videoKey = key
        }
        val l = videoLayout ?: return dp(50f)
        val sc = c.save()
        c.translate(pad, top)
        l.draw(c)
        c.restoreToCount(sc)
        return dp(50f)
    }

    /** Круглая обложка (этикетка винила) через общий шейдер обложки. */
    private fun drawCoverCircle(c: Canvas, cx: Float, cy: Float, r: Float) {
        val bmp = MediaIslandController.cover
        if (bmp == null || bmp.isRecycled) {
            fill.color = (accent and 0x00FFFFFF) or 0x99000000.toInt()
            c.drawCircle(cx, cy, r, fill)
            return
        }
        val ver = MediaIslandController.coverVersion
        if (coverShader == null || coverShaderVer != ver) {
            coverShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            coverShaderVer = ver
        }
        shaderMatrix.setScale(2f * r / bmp.width, 2f * r / bmp.height)
        shaderMatrix.postTranslate(cx - r, cy - r)
        coverShader?.setLocalMatrix(shaderMatrix)
        coverPaint.shader = coverShader
        c.drawCircle(cx, cy, r, coverPaint)
        coverPaint.shader = null
    }

    /** Винил: плавный разгон и торможение, обложка в «яблоке», неподвижный световой блик на дорожках. */
    private fun drawVinyl(c: Canvas, x: Float, y: Float, size: Float) {
        val r = size / 2f
        val cx = x + r
        val cy = y + r
        val now = SystemClock.uptimeMillis()
        val dt = ((now - vinylT).coerceIn(1L, 100L)) / 1000f
        vinylT = now
        if (!scratching) {
            val target = if (MediaIslandController.playing) 200f else 0f
            vinylSpeed += (target - vinylSpeed) * min(1f, dt * (if (target > 0f) 2.4f else 1.4f))
            if (vinylSpeed < 0.5f && target == 0f) vinylSpeed = 0f
            vinylAngle = (vinylAngle + vinylSpeed * dt) % 360f
        }
        vinylCx = cx + originX
        vinylCy = cy + originY
        vinylR = r
        // при касании диск чуть вырастает (+4.5%)
        vinylScale += ((if (scratchCand) 1.045f else 1f) - vinylScale) * min(1f, dt * 14f)
        val vSave = c.save()
        c.scale(vinylScale, vinylScale, cx, cy)
        fill.color = 0xFF0B0B10.toInt()
        c.drawCircle(cx, cy, r, fill)
        line.strokeWidth = dp(0.5f)
        line.color = 0x26FFFFFF
        for (k in 0..4) c.drawCircle(cx, cy, r * (0.56f + k * 0.09f), line)
        val sc = c.save()
        c.rotate(vinylAngle, cx, cy)
        drawCoverCircle(c, cx, cy, r * 0.44f)
        fill.color = 0xFF050507.toInt()
        c.drawCircle(cx, cy, r * 0.07f, fill)
        c.restoreToCount(sc)
        // блик на дорожках: два неподвижных светлых сектора
        tmp.set(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f)
        line.strokeWidth = r * 0.42f
        line.color = 0x30FFFFFF
        c.drawArc(tmp, -62f, 26f, false, line)
        c.drawArc(tmp, 118f, 26f, false, line)
        line.strokeWidth = dp(0.8f)
        line.color = 0x44FFFFFF
        c.drawCircle(cx, cy, r - dp(0.4f), line)
        // неоновая дуга прогресса по внешнему ободу, пока диск под пальцем
        if (scratchCand) {
            val m = MediaIslandController
            val dur = m.durationMs
            if (dur > 0L) {
                val sweep = 360f * (m.positionMs().toFloat() / dur).coerceIn(0f, 1f)
                tmp.set(cx - r - dp(3f), cy - r - dp(3f), cx + r + dp(3f), cy + r + dp(3f))
                line.color = accent
                line.strokeWidth = dp(2.2f)
                c.drawArc(tmp, -90f, sweep, false, line)
            }
        }
        line.strokeWidth = dp(1.8f)
        c.restoreToCount(vSave)
    }

    /** Крупный таймкод поверх шапки плеера во время скретча. */
    private fun drawScratchTime(c: Canvas, tx: Float, top: Float, W: Float, pad: Float) {
        val m = MediaIslandController
        val posS = (m.positionMs() / 1000L).toInt()
        val durS = (m.durationMs / 1000L).toInt()
        if (posS != scratchSec || durS != scratchDurSec) {
            scratchSec = posS
            scratchDurSec = durS
            scratchStr = "%02d:%02d / %02d:%02d".format(posS / 60, posS % 60, durS / 60, durS % 60)
        }
        tmp.set(tx - dp(8f), top + dp(4f), W - pad, top + dp(52f))
        fill.color = 0xF209090B.toInt()
        c.drawRoundRect(tmp, dp(14f), dp(14f), fill)
        c.drawText(scratchStr, (tmp.left + tmp.right) / 2f, baseline(scratchP, (tmp.top + tmp.bottom) / 2f), scratchP)
    }

    private fun angleOf(x: Float, y: Float): Float =
        Math.toDegrees(atan2((y - vinylCy).toDouble(), (x - vinylCx).toDouble())).toFloat()

    /** Скретч: оборот диска = 1.8 с трека, вперёд по часовой стрелке; тактильные щелчки каждые ~18°. */
    private fun handleScratch(e: MotionEvent) {
        val ang = angleOf(e.x, e.y)
        var d = ang - scratchLastAng
        while (d > 180f) d -= 360f
        while (d < -180f) d += 360f
        scratchLastAng = ang
        if (!moved) return
        if (!scratching) {
            scratching = true
            MediaIslandController.scratchStart()
            IslandHaptics.tap()
        }
        vinylAngle = (vinylAngle + d + 360f) % 360f
        scratchPending += d / 360f * 1800f
        scratchTick += abs(d)
        if (scratchTick >= 18f) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            scratchTick = 0f
        }
        val nowMs = SystemClock.uptimeMillis()
        if (nowMs - scratchLastSeek >= 60L) {
            MediaIslandController.scratchSeek(scratchPending)
            scratchPending = 0f
            scratchLastSeek = nowMs
        }
        invalidate()
    }

    private fun finishScratch(e: MotionEvent?) {
        val cur = item
        if (scratching) {
            if (scratchPending != 0f) MediaIslandController.scratchSeek(scratchPending)
            MediaIslandController.scratchEnd()
            scratching = false
        } else if (e != null && cur != null && !moved && SystemClock.uptimeMillis() - scratchDownT < 200L) {
            // короткий тап (< touchSlop и < 200 мс): открыть плеер и свернуть остров
            MediaIslandController.openPlayer(context)
            setExpanded(cur, false)
        }
        scratchCand = false
        scratchPending = 0f
    }

    private fun shareActiveLine() {
        val ly = MediaIslandController.lyrics ?: return
        val idx = ly.activeIndex(MediaIslandController.lyricPosition())
        val text = ly.lines.getOrNull(idx)?.text?.trim().orEmpty()
        if (text.isEmpty()) {
            IslandApi.note("Цитата", "Дождитесь строки песни.", 1500L)
            return
        }
        IslandHaptics.tap()
        (context.applicationContext as? com.jarvis.app.JarvisApp)?.let { QuoteCard.share(it, text) }
    }

    /** Кнопка повтора отрезка A-B: A → B → цикл → сброс. */
    private fun drawLoopButton(c: Canvas, W: Float, cy: Float, pad: Float) {
        val m = MediaIslandController
        val h = dp(24f)
        val w = dp(50f)
        val l = W - pad - w
        val t = cy - h / 2f
        val looping = m.loopA >= 0 && m.loopB > m.loopA
        fill.color = if (looping) accent else if (m.loopA >= 0) 0x66FFFFFF else 0x33FFFFFF
        tmp.set(l, t, l + w, t + h)
        c.drawRoundRect(tmp, h / 2f, h / 2f, fill)
        pillP.color = if (looping) 0xFF09090B.toInt() else 0xE6FFFFFF.toInt()
        pillP.textSize = dp(11f)
        val label = when {
            looping -> "A-B \u21BB"
            m.loopA >= 0 -> "A \u2192 B"
            else -> "A-B"
        }
        c.drawText(label, l + w / 2f, baseline(pillP, cy), pillP)
        pillP.color = 0xE6FFFFFF.toInt()
        pillP.textSize = dp(10f)
        addHit(l, t, l + w, t + h, null, 7)
    }

    private fun drawSkip(c: Canvas, cx: Float, cy: Float, forward: Boolean) {
        val s = dp(9f)
        fill.color = WHITE
        for (k in 0..1) {
            val o = (k - 0.5f) * s * 1.05f
            glyphPath.reset()
            if (forward) {
                glyphPath.moveTo(cx + o - s * 0.55f, cy - s)
                glyphPath.lineTo(cx + o + s * 0.55f, cy)
                glyphPath.lineTo(cx + o - s * 0.55f, cy + s)
            } else {
                glyphPath.moveTo(cx + o + s * 0.55f, cy - s)
                glyphPath.lineTo(cx + o - s * 0.55f, cy)
                glyphPath.lineTo(cx + o + s * 0.55f, cy + s)
            }
            glyphPath.close()
            c.drawPath(glyphPath, fill)
        }
    }

    private class LyGeo {
        var key = ""
        var prev2: StaticLayout? = null
        var prev: StaticLayout? = null
        var dimAct: StaticLayout? = null
        var litAct: StaticLayout? = null
        var next: StaticLayout? = null
        var next2: StaticLayout? = null
        var height = 0f
    }

    private val lyGeo = LyGeo()
    private var lastLyH = -1f

    private fun layoutOf(text: String, p: TextPaint, w: Float, lines: Int, ellipsize: Boolean): StaticLayout {
        val b = StaticLayout.Builder.obtain(text, 0, text.length, p, max(1, w.toInt())).setMaxLines(lines)
        if (ellipsize) b.setEllipsize(TextUtils.TruncateAt.END)
        return b.build()
    }

    /** Размер активной строки подбирается по длине: до 50 символов крупно, дальше плавно меньше. */
    private fun activeSizeDp(len: Int): Float = when {
        len <= 50 -> 16f
        len <= 85 -> 16f - (len - 50) / 35f * 2.5f
        else -> 12f
    }

    private fun lyricGeo(ly: Lyrics, idx: Int, textW: Float, gap: Boolean): LyGeo {
        // на проигрыше вместо активной строки — нота, а спетая строка уходит наверх
        val act = if (idx >= 0 && !gap) ly.lines[idx].text else ""
        val key = idx.toString() + "|" + textW.toInt() + "|" + lyricMode + "|" + gap + "|" + act.hashCode()
        if (key == lyGeo.key) return lyGeo
        val full = lyricMode == "full"
        val size = dp(activeSizeDp(act.length))
        dimTP.textSize = size
        litTP.textSize = size
        fun dim(i: Int, lines: Int): StaticLayout? =
            if (i in ly.lines.indices && ly.lines[i].text.isNotBlank()) layoutOf(ly.lines[i].text, lyricPrevP, textW, lines, true) else null
        val g = lyGeo
        g.key = key
        g.prev2 = if (full) dim(if (gap) idx - 1 else idx - 2, 1) else null
        g.prev = dim(if (gap) idx else idx - 1, 1)
        // активная строка переносится целиком, без многоточия
        g.dimAct = if (act.isNotEmpty()) layoutOf(act, dimTP, textW, 2, true) else null
        g.litAct = if (act.isNotEmpty()) layoutOf(act, litTP, textW, 2, true) else null
        g.next = dim(idx + 1, 1)
        g.next2 = if (full) dim(idx + 2, 1) else null
        var h = 0f
        g.prev2?.let { h += it.height + dp(2f) }
        g.prev?.let { h += it.height + dp(4f) }
        h += g.dimAct?.height?.toFloat() ?: dp(22f)
        h += dp(6f)
        g.next?.let { h += it.height + dp(2f) }
        g.next2?.let { h += it.height }
        g.height = max(h, dp(60f))
        return g
    }

    /** Предыдущая и следующая строки тусклые (до 2 строк), активная с побуквенной заливкой. Возвращает высоту блока. */
    private fun drawLyrics(c: Canvas, ly: Lyrics, W: Float, top: Float, pad: Float, pos: Long): Float {
        val idx = ly.activeIndex(pos)
        val gap = ly.gapAt(pos, MediaIslandController.durationMs)
        val g = lyricGeo(ly, idx, W - 2 * pad, gap != null)
        var y = top
        bandN = 0
        fun band(l: StaticLayout, yy: Float, lineIdx: Int) {
            if (bandN < bandText.size) {
                bandTop[bandN] = yy
                bandBot[bandN] = yy + l.height
                bandText[bandN] = l.text.toString()
                bandN++
            }
            // тап по строке — Tap-to-Sync
            addHit(pad, yy, W - pad, yy + l.height, null, 100 + lineIdx)
        }
        fun put(l: StaticLayout?, gapAfter: Float, lineIdx: Int) {
            if (l == null) return
            band(l, y, lineIdx)
            val s0 = c.save()
            c.translate(pad, y)
            l.draw(c)
            c.restoreToCount(s0)
            y += l.height + gapAfter
        }
        put(g.prev2, dp(2f), if (gap != null) idx - 1 else idx - 2)
        put(g.prev, dp(4f), if (gap != null) idx else idx - 1)
        val dim = g.dimAct
        val lit = g.litAct
        if (dim == null || lit == null) {
            glyphP.textAlign = Paint.Align.LEFT
            glyphP.textSize = dp(19f)
            glyphP.color = DIM
            c.drawText("\u266A", pad, y + dp(18f), glyphP)
            if (gap != null) {
                // нота заливается снизу вверх по мере паузы, как в плеере
                val span = (gap.gapEndMs - gap.gapStartMs).coerceAtLeast(1L)
                val progress = ((pos - gap.gapStartMs).toFloat() / span).coerceIn(0f, 1f)
                val save = c.save()
                c.clipRect(pad, y + dp(22f) * (1f - progress), pad + dp(24f), y + dp(22f))
                glyphP.color = accent
                c.drawText("\u266A", pad, y + dp(18f), glyphP)
                c.restoreToCount(save)
            }
            glyphP.textAlign = Paint.Align.CENTER
            y += dp(22f)
        } else {
            band(dim, y, idx)
            val sc = c.save()
            c.translate(pad, y)
            dim.draw(c)
            // плавная заливка по тайму строки: не дёргается от ударных общего микса
            val litChars = ly.litChars(idx, pos, ly.fillEndMs(idx, MediaIslandController.durationMs))
            for (i in 0 until lit.lineCount) {
                val ls = lit.getLineStart(i)
                val le = lit.getLineEnd(i)
                if (litChars <= ls) break
                val clipX = if (litChars >= le) lit.width.toFloat() else {
                    val ci = floor(litChars).toInt().coerceIn(ls, max(ls, le - 1))
                    val frac = litChars - ci
                    val x0 = lit.getPrimaryHorizontal(ci)
                    val x1 = if (ci + 1 >= le) lit.getLineRight(i) else lit.getPrimaryHorizontal(ci + 1)
                    x0 + (x1 - x0) * frac
                }
                val s2 = c.save()
                c.clipRect(0f, lit.getLineTop(i).toFloat(), clipX + dp(2f), lit.getLineBottom(i).toFloat())
                lit.draw(c)
                c.restoreToCount(s2)
            }
            c.restoreToCount(sc)
            y += dim.height
        }
        y += dp(6f)
        put(g.next, dp(2f), idx + 1)
        put(g.next2, 0f, idx + 2)
        return g.height
    }

    // ------------------------------------------------------------------ касания

    private fun inside(x: Float, y: Float, l: Float, t: Float, r: Float, b: Float) = x in l..r && y in t..b

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val it = item ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                run {
                    val l = (width - curW) / 2f - dp(6f)
                    val tp = glowPad - dp(6f)
                    if (e.x < l || e.x > l + curW + dp(12f) || e.y < tp || e.y > glowPad + curH + max(dp(6f), zonePx)) return false
                }
                downX = e.x
                downY = e.y
                lastY = e.y
                scratchCand = false
                scratching = false
                if (vinylOn && it.kind == Kind.MUSIC && expandedFor(it) &&
                    hypot(e.x - vinylCx, e.y - vinylCy) <= vinylR * 1.2f) {
                    scratchCand = true
                    scratchLastAng = angleOf(e.x, e.y)
                    scratchTick = 0f
                    scratchPending = 0f
                    scratchLastSeek = SystemClock.uptimeMillis()
                    scratchDownT = scratchLastSeek
                    // скретч не должен конфликтовать со свайпами капсулы
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (tapFx) {
                    rippleX = e.x
                    rippleY = e.y
                    rippleAt = SystemClock.uptimeMillis()
                    springPress.animateToFinalPosition(0.96f)
                    scheduleFrame()
                }
                moved = false
                longFired = false
                if (it.kind == Kind.MUSIC && expandedFor(it) && cassetteRect.contains(e.x, e.y)) {
                    cassetteHeld = true
                    seeking = false
                    scrolling = false
                    com.jarvis.app.player.JarvisAudioPlayer.setCassette(true)
                    return true
                }
                seeking = seekOn && it.kind == Kind.MUSIC && inside(e.x, e.y, seekL - dp(8f), seekT, seekR + dp(8f), seekB)
                scrolling = bodyOn && inside(e.x, e.y, bodyL, bodyT, bodyR, bodyB)
                if (seeking) updateSeek(e.x)
                if (!scratchCand) postDelayed(longPress, 550)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                val dy = e.y - downY
                if (!moved && (abs(dx) > slop || abs(dy) > slop)) {
                    moved = true
                    removeCallbacks(longPress)
                    releaseCassette() // палец поехал: дальше обычный свайп
                }
                if (cassetteHeld) return true
                if (scratchCand) {
                    handleScratch(e)
                    return true
                }
                if (seeking) {
                    updateSeek(e.x)
                    invalidate()
                } else if (!scrolling && moved && physics) {
                    springDX.cancel()
                    springDY.cancel()
                    dragX = (dx * 0.35f).coerceIn(-dp(16f), dp(16f))
                    dragY = (dy * 0.35f).coerceIn(-dp(10f), dp(10f))
                    invalidate()
                } else if (scrolling && moved) {
                    scrollY = (scrollY - (e.y - lastY)).coerceIn(0f, bodyMaxScroll)
                    it.shownAt = SystemClock.elapsedRealtime()
                    invalidate()
                }
                lastY = e.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                releaseDrag()
                if (cassetteHeld) {
                    releaseCassette()
                    return true
                }
                if (longFired) return true
                if (scratchCand) {
                    finishScratch(e)
                    return true
                }
                if (seeking) {
                    seeking = false
                    val dur = MediaIslandController.durationMs
                    if (dur > 0) MediaIslandController.seekTo((seekFrac * dur).toLong())
                    return true
                }
                if (scrolling && moved) return true
                if (moved) handleSwipe(it, e.x - downX, e.y - downY) else tapOrDouble(it, e.x, e.y)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                releaseCassette()
                releaseDrag()
                if (scratchCand) finishScratch(null)
                seeking = false
                return true
            }
        }
        return true
    }

    private fun releaseDrag() {
        springPress.animateToFinalPosition(1f)
        if (dragX == 0f && dragY == 0f) return
        holderDX.value = dragX
        holderDY.value = dragY
        springDX.animateToFinalPosition(0f)
        springDY.animateToFinalPosition(0f)
    }

    private fun updateSeek(x: Float) {
        seekFrac = ((x - seekL) / max(1f, seekR - seekL)).coerceIn(0f, 1f)
    }

    private fun handleSwipe(it: IslandItem, dx: Float, dy: Float) {
        if (abs(dx) > dp(48f) && abs(dx) > abs(dy)) {
            if (swipeH) {
                com.jarvis.app.v8.FeedbackProfile.fire(com.jarvis.app.v8.FeedbackProfile.Event.SWIPE)
                IslandBus.movePage(if (dx < 0) 1 else -1)
            }
            return
        }
        if (dy > dp(40f) && abs(dy) > abs(dx) && com.jarvis.app.bip.BipHost.inIsland) {
            com.jarvis.app.v8.FeedbackProfile.fire(com.jarvis.app.v8.FeedbackProfile.Event.SWIPE)
            com.jarvis.app.bip.BipHost.releaseFromIsland()
            return
        }
        if (dy > dp(40f) && swipeDown && abs(dy) > abs(dx)) {
            com.jarvis.app.v8.FeedbackProfile.fire(com.jarvis.app.v8.FeedbackProfile.Event.SWIPE)
            // v8.0: «voice» — всегда голос; «smart» — короткий свайп открывает панель, длинный включает голосовой ввод
            val mode = IslandPrefs.s("swipeDownAct")
            val voice = mode == "voice" || (mode == "smart" && dy > dp(120f))
            IslandGestures.run(context, if (voice) "voice" else "quick")
            return
        }
        if (dy < -dp(36f) && swipeUp) {
            val transient = when (it.kind) {
                Kind.MESSAGE, Kind.CHARGE, Kind.BLUETOOTH, Kind.TEST, Kind.ANSWER, Kind.SITE_READY,
                Kind.BATTERY, Kind.CLIP, Kind.LOOKUP, Kind.TRACKID, Kind.QR, Kind.QUICK, Kind.AIRALERT -> true
                else -> false
            }
            if (transient) {
                IslandBus.remove(it.id)
            } else if (expandedFor(it)) {
                setExpanded(it, false)
            }
        }
    }

    private fun setExpanded(it: IslandItem, on: Boolean) {
        when (it.kind) {
            Kind.MUSIC, Kind.TIMER, Kind.RECORD, Kind.DOWNLOAD, Kind.TRACKER, Kind.BUILD, Kind.NEXT_ALARM ->
                if (on) expandedIds.add(it.id) else expandedIds.remove(it.id)
            else -> if (on) collapsedIds.remove(it.id) else collapsedIds.add(it.id)
        }
        fadeContent()
        retarget()
        scheduleFrame()
    }

    private fun handleTap(it: IslandItem, x: Float, y: Float): Boolean {
        for (i in 0 until hitN) {
            val h = hits[i]
            if (!inside(x, y, h.l, h.t, h.r, h.b)) continue
            val a = h.action
            if (a != null) {
                try {
                    a.run()
                } catch (_: Exception) {
                }
                if (a.dismissAfter) IslandBus.remove(it.id)
                return false
            }
            when (h.code) {
                1 -> MediaIslandController.previous()
                2 -> MediaIslandController.togglePlay()
                3 -> MediaIslandController.next()
                4 -> {
                    // тап по обложке: открыть плеер и свернуть остров
                    MediaIslandController.openPlayer(context)
                    setExpanded(it, false)
                }
                5 -> MediaIslandController.nudgeOffset(-500L)
                6 -> MediaIslandController.nudgeOffset(500L)
                7 -> MediaIslandController.loopTap()
                8 -> shareActiveLine()
                else -> if (h.code >= 100) MediaIslandController.syncToLine(h.code - 100)
            }
            invalidate()
            return false
        }
        if (it.kind == Kind.VOICE || it.kind == Kind.SITE_PROGRESS) return false
        if (it.kind == Kind.IDLE) {
            IslandGestures.run(context, "voice")
            return false
        }
        // клик по любой точке карточки сообщения открывает чат; карточка убирается только после успешного запуска
        val tap = it.onTap
        if (tap != null) {
            val ok = try { tap() } catch (_: Exception) { false }
            if (ok) IslandBus.remove(it.id)
            return false
        }
        if (isThin(it)) {
            IslandBus.remove(it.id)
            return false
        }
        setExpanded(it, !expandedFor(it))
        return true
    }

    /** Тап: мгновенно раскрывает/сворачивает; второй тап за 320 мс отменяет это и запускает действие двойного тапа. */
    private fun tapOrDouble(it: IslandItem, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val onButton = (0 until hitN).any { i -> hits[i].action != null && inside(x, y, hits[i].l, hits[i].t, hits[i].r, hits[i].b) }
        if (!onButton && dblAction != "none" && lastTapToggled && now - lastTapAt < 320L) {
            lastTapAt = 0L
            lastTapToggled = false
            if (dblAction == "expand") {
                if (!expandedFor(it)) setExpanded(it, true)
            } else {
                setExpanded(it, !expandedFor(it))
                IslandGestures.run(context, dblAction)
            }
            return
        }
        IslandHaptics.tap()
        lastTapToggled = handleTap(it, x, y)
        lastTapAt = now
    }
}
