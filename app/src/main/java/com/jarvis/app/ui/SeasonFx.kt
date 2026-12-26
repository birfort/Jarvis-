package com.jarvis.app.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.app.JarvisApp
import com.jarvis.app.ui.theme.J
import com.jarvis.app.vm.JarvisViewModel
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class SeasonKind { OFF, WINTER, SPRING, SUMMER, AUTUMN, RAIN }

object SeasonPrefs {
    private const val K_MODE = "season_mode"
    private const val K_DRIFTS = "season_drifts"
    private const val K_ISLAND = "season_island"
    private const val K_ADMIN = "season_admin_override"

    private var app: JarvisApp? = null

    var intensity by mutableStateOf("mid")
        private set
    var tiltPhysics by mutableStateOf(true)
        private set
    var topPill by mutableStateOf(true)
        private set

    fun toggleTopPill(value: Boolean) {
        topPill = value
        app?.prefs?.setRawString("ui_top_pill", if (value) "1" else "0")
    }

    var mode by mutableStateOf("auto")
        private set
    var drifts by mutableStateOf(true)
        private set
    var island by mutableStateOf(true)
        private set
    var adminOverride by mutableStateOf("")
        private set
    var anim by mutableStateOf("full")
        private set

    fun init(app: JarvisApp) {
        if (this.app != null) return
        this.app = app
        mode = app.prefs.rawString(K_MODE, "auto")
        drifts = app.prefs.rawString(K_DRIFTS, "1") == "1"
        island = app.prefs.rawString(K_ISLAND, "1") == "1"
        adminOverride = app.prefs.rawString(K_ADMIN, "")
        anim = app.prefs.animMode()
        intensity = app.prefs.rawString("season_intensity", "mid")
        tiltPhysics = app.prefs.rawString("season_tilt", "1") == "1"
        topPill = app.prefs.rawString("ui_top_pill", "1") == "1"
    }

    fun pickIntensity(value: String) {
        intensity = value
        app?.prefs?.setRawString("season_intensity", value)
    }

    fun toggleTiltPhysics(value: Boolean) {
        tiltPhysics = value
        app?.prefs?.setRawString("season_tilt", if (value) "1" else "0")
    }

    fun syncAnim() {
        app?.let { anim = it.prefs.animMode() }
    }

    fun setSeasonMode(value: String) {
        mode = value
        app?.prefs?.setRawString(K_MODE, value)
    }

    fun setDriftsEnabled(value: Boolean) {
        drifts = value
        app?.prefs?.setRawString(K_DRIFTS, if (value) "1" else "0")
    }

    fun setIslandEnabled(value: Boolean) {
        island = value
        app?.prefs?.setRawString(K_ISLAND, if (value) "1" else "0")
    }

    fun setOverride(value: String) {
        adminOverride = value
        app?.prefs?.setRawString(K_ADMIN, value)
    }

    fun effectiveSeason(): SeasonKind {
        val id = adminOverride.ifBlank { mode }
        return when (id) {
            "winter" -> SeasonKind.WINTER
            "spring" -> SeasonKind.SPRING
            "summer" -> SeasonKind.SUMMER
            "autumn" -> SeasonKind.AUTUMN
            "rain" -> SeasonKind.RAIN
            "auto" -> when (Calendar.getInstance().get(Calendar.MONTH)) {
                Calendar.DECEMBER, Calendar.JANUARY, Calendar.FEBRUARY -> SeasonKind.WINTER
                Calendar.MARCH, Calendar.APRIL, Calendar.MAY -> SeasonKind.SPRING
                Calendar.JUNE, Calendar.JULY, Calendar.AUGUST -> SeasonKind.SUMMER
                else -> SeasonKind.AUTUMN
            }
            else -> SeasonKind.OFF
        }
    }
}

/** Один датчик гравитации на всё приложение. Вектор в экранных осях, м/с², y вниз. */
object SeasonGravity : SensorEventListener {
    var gx = 0f
        private set
    var gy = 9.8f
        private set
    var shakeAt = 0L
        private set

    private var refs = 0
    private var manager: SensorManager? = null
    private var window: WindowManager? = null
    private var hasGravity = false

    fun acquire(context: Context) {
        if (refs++ > 0) return
        val c = context.applicationContext
        val m = c.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        manager = m
        window = c.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val g = m.getDefaultSensor(Sensor.TYPE_GRAVITY)
        hasGravity = g != null
        g?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        // акселерометр: фолбэк для гравитации и детектор встряхивания
        m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun release() {
        if (refs == 0 || --refs > 0) return
        manager?.unregisterListener(this)
    }

    @Suppress("DEPRECATION")
    override fun onSensorChanged(event: SensorEvent) {
        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]
        val accel = event.sensor.type == Sensor.TYPE_ACCELEROMETER
        if (accel && abs(sqrt(ax * ax + ay * ay + az * az) - 9.81f) > 7f) shakeAt = SystemClock.uptimeMillis()
        if (accel && hasGravity) return
        val sx: Float
        val sy: Float
        when (window?.defaultDisplay?.rotation ?: Surface.ROTATION_0) {
            Surface.ROTATION_90 -> { sx = -ay; sy = ax }
            Surface.ROTATION_180 -> { sx = -ax; sy = -ay }
            Surface.ROTATION_270 -> { sx = ay; sy = -ax }
            else -> { sx = ax; sy = ay }
        }
        val k = if (accel) 0.1f else 0.3f
        gx += (-sx - gx) * k
        gy += (sy - gy) * k
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

@Composable
private fun rememberSeasonPrefs() {
    val app = LocalContext.current.applicationContext as JarvisApp
    SeasonPrefs.init(app)
}

/** Кадры и датчик работают только между ON_START и ON_STOP. */
@Composable
private fun SeasonFrames(key: Any, onFrame: (dt: Float, nanos: Long) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, key) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            SeasonPrefs.syncAnim()
            SeasonGravity.acquire(context)
            try {
                var last = 0L
                while (true) {
                    withFrameNanos { now ->
                        val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.05f)
                        last = now
                        onFrame(dt, now)
                    }
                }
            } finally {
                SeasonGravity.release()
            }
        }
    }
}

private val SnowColor = Color(0xFFF4F9FF)
private val SnowShade = Color(0xFF9DBBE0)
private val PetalColors = arrayOf(Color(0xFFFFB3CF), Color(0xFFFF97BC), Color(0xFFFFCFDF))
private val LeafColors = arrayOf(Color(0xFFE8933A), Color(0xFFD9662E), Color(0xFFE9BD4F))
private val GlowColor = Color(0xFFFFD27A)
private val RainColor = Color(0xFFAFD4FF)

/** Один предвыделенный «лист» единичного размера (для лепестков и листьев). */
private val LeafPath = Path().apply {
    moveTo(-1f, 0f)
    quadraticTo(-0.2f, -0.85f, 1f, 0f)
    quadraticTo(-0.2f, 0.85f, -1f, 0f)
    close()
}

/** Единая отрисовка частицы: падающей, оторвавшейся или лежащей. */
private fun DrawScope.flake(kind: SeasonKind, x: Float, y: Float, r: Float, angle: Float, tint: Int, a: Float, soft: Boolean) {
    if (a <= 0f) return
    when (kind) {
        SeasonKind.SPRING, SeasonKind.AUTUMN -> {
            val c = if (kind == SeasonKind.SPRING) PetalColors[tint % 3] else LeafColors[tint % 3]
            withTransform({
                translate(x, y)
                rotate(angle, Offset.Zero)
                scale(r * 2f, r * 1.6f, Offset.Zero)
            }) { drawPath(LeafPath, c, alpha = a) }
        }
        else -> {
            val c = if (kind == SeasonKind.SUMMER) GlowColor else if (kind == SeasonKind.RAIN) RainColor else SnowColor
            if (soft) drawCircle(c, r * 2.2f, Offset(x, y), a * 0.25f)
            drawCircle(c, r, Offset(x, y), a)
        }
    }
}

/** Оторвавшиеся от карточек частицы: координаты окна, общий пул без аллокаций. */
private object Debris {
    private const val N = 220
    val x = FloatArray(N)
    val y = FloatArray(N)
    val vx = FloatArray(N)
    val vy = FloatArray(N)
    val r = FloatArray(N)
    val rot = FloatArray(N)
    val life = FloatArray(N)
    val tint = IntArray(N)
    val kind = Array(N) { SeasonKind.OFF }
    private var next = 0
    private var stamp = 0L
    val size get() = N

    fun emit(k: SeasonKind, px: Float, py: Float, ivx: Float, ivy: Float, radius: Float) {
        val i = next
        next = (next + 1) % N
        kind[i] = k
        x[i] = px
        y[i] = py
        vx[i] = ivx
        vy[i] = ivy
        r[i] = radius
        rot[i] = Random.nextFloat() * 360f
        tint[i] = Random.nextInt(3)
        life[i] = 3f
    }

    /** Несколько слоёв видят один кадр: шаг делается один раз. */
    fun step(dt: Float, nanos: Long, density: Float) {
        if (nanos == stamp) return
        stamp = nanos
        val g = 90f * density
        val drag = 1f - 0.7f * dt
        for (i in 0 until N) {
            if (life[i] <= 0f) continue
            vx[i] = (vx[i] + SeasonGravity.gx * g * dt) * drag
            vy[i] = (vy[i] + SeasonGravity.gy * g * dt) * drag
            x[i] += vx[i] * dt
            y[i] += vy[i] * dt
            rot[i] += (vx[i] / density) * dt * 3f
            life[i] -= dt
        }
    }
}

private class Particles(val count: Int, val near: Boolean) {
    val x = FloatArray(count)
    val y = FloatArray(count)
    val vx = FloatArray(count)
    val vy = FloatArray(count)
    val size = FloatArray(count) { Random.nextFloat() }
    val rot = FloatArray(count) { Random.nextFloat() * 360f }
    val phase = FloatArray(count) { Random.nextFloat() * 6.28f }
    private var w = 0f
    private var h = 0f

    fun step(dt: Float, season: SeasonKind, width: Float, height: Float, density: Float) {
        if (width <= 0f || height <= 0f) return
        if (w == 0f) {
            for (i in 0 until count) {
                x[i] = Random.nextFloat() * width
                y[i] = Random.nextFloat() * height
            }
        }
        w = width
        h = height
        var dx = 0f
        var dy = 1f
        if (SeasonPrefs.tiltPhysics) {
            val gx = SeasonGravity.gx
            var gy = SeasonGravity.gy
            val mag = sqrt(gx * gx + gy * gy)
            // телефон лежит на столе: частицы продолжают мягко падать вниз
            if (mag < 3f) gy += 3f - mag
            val len = sqrt(gx * gx + gy * gy).coerceAtLeast(0.1f)
            dx = gx / len
            dy = gy / len
        }
        val speed = density * when (season) {
            SeasonKind.RAIN -> 430f
            SeasonKind.AUTUMN -> 60f
            SeasonKind.SPRING -> 46f
            SeasonKind.SUMMER -> -12f
            else -> 36f
        }
        val sway = density * if (season == SeasonKind.RAIN) 0f else if (season == SeasonKind.AUTUMN) 30f else 16f
        val follow = (dt * 2.5f).coerceAtMost(1f)
        val m = 20f * density
        for (i in 0 until count) {
            phase[i] += dt * (0.8f + size[i])
            rot[i] += dt * (20f + 70f * size[i])
            val v = speed * (0.6f + size[i] * 0.7f) * if (near) 1.25f else 0.8f
            val side = sin(phase[i]) * sway
            vx[i] += (dx * v + dy * side - vx[i]) * follow
            vy[i] += (dy * v - dx * side - vy[i]) * follow
            // удар баса подталкивает нижние частицы вверх, follow сам вернёт скорость
            if (Vibe.bassReact && y[i] > h * 0.7f) vy[i] -= com.jarvis.app.player.AudioEnergyBus.beatPulse * density * 14f
            val mul = if (com.jarvis.app.player.JarvisAudioPlayer.cassette.value) 0.35f else 1f
            x[i] += vx[i] * dt * mul
            y[i] += vy[i] * dt * mul
            if (x[i] < -m || x[i] > w + m || y[i] < -m || y[i] > h + m) respawn(i, if (speed < 0f) -dx else dx, if (speed < 0f) -dy else dy, m)
        }
    }

    /** Новая частица входит с той стороны, которая сейчас «сверху». */
    private fun respawn(i: Int, dx: Float, dy: Float, m: Float) {
        val top = abs(dy) * w
        val sideways = abs(dx) * h
        if (Random.nextFloat() * (top + sideways) < top) {
            x[i] = Random.nextFloat() * w
            y[i] = if (dy >= 0f) -m * 0.5f else h + m * 0.5f
        } else {
            y[i] = Random.nextFloat() * h
            x[i] = if (dx >= 0f) -m * 0.5f else w + m * 0.5f
        }
    }
}

/**
 * Слой погоды. near=false: мягкий дальний слой за карточками; near=true: редкие частицы поверх UI
 * и всё, что осыпалось с карточек. Без pointerInput, касания проходят насквозь.
 */
@Composable
fun WeatherLayer(near: Boolean, modifier: Modifier = Modifier, strength: Float = 1f) {
    rememberSeasonPrefs()
    val season = SeasonPrefs.effectiveSeason()
    if (SeasonPrefs.anim == "off" || season == SeasonKind.OFF || Vibe.replacesWeather) return
    val base = if (near) 12 else 34
    val amount = when (SeasonPrefs.intensity) { "light" -> 0.6f; "dense" -> 1.6f; else -> 1f }
    val eco = if (SeasonPrefs.anim == "save") 0.5f else 1f
    val count = (base * amount * eco * strength).toInt().coerceAtLeast(4)
    val p = remember(count, near, season) { Particles(count, near) }
    val density = LocalDensity.current.density
    var frame by remember { mutableIntStateOf(0) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    SeasonFrames(p) { dt, nanos ->
        p.step(dt, season, area.width.toFloat(), area.height.toFloat(), density)
        if (near) Debris.step(dt, nanos, density)
        frame++
    }
    Canvas(modifier.onSizeChanged { area = it }.onGloballyPositioned { origin = it.positionInWindow() }) {
        frame // чтение состояния = перерисовка без рекомпозиции
        for (i in 0 until p.count) {
            val s = p.size[i]
            val a = if (near) 0.25f + s * 0.3f else 0.2f + s * 0.3f
            val x = p.x[i]
            val y = p.y[i]
            if (season == SeasonKind.RAIN) {
                val len = if (near) 0.022f else 0.016f
                drawLine(RainColor, Offset(x, y), Offset(x - p.vx[i] * len, y - p.vy[i] * len),
                    strokeWidth = density * if (near) 0.8f else 0.6f, cap = StrokeCap.Round, alpha = if (near) 0.28f else a * 0.6f)
            } else {
                val r = density * (if (near) 2f + s * 1.8f else 1.2f + s * 1.6f)
                flake(season, x, y, r, p.rot[i], i, a, !near)
            }
        }
        if (near) {
            for (i in 0 until Debris.size) {
                val l = Debris.life[i]
                if (l > 0f) flake(Debris.kind[i], Debris.x[i] - origin.x, Debris.y[i] - origin.y,
                    Debris.r[i], Debris.rot[i], Debris.tint[i], l.coerceAtMost(0.9f), false)
            }
        }
    }
}

private const val SEG = 24

/** То, что лежит на верхней грани одной карточки: сугроб (h) или отдельные лепестки/листья/капли (u). */
private class Drift {
    val h = FloatArray(SEG)
    private val wait = FloatArray(SEG) { -1f }
    val items = 2 + Random.nextInt(3)
    val u = FloatArray(5) { (it + 0.2f + Random.nextFloat() * 0.6f) / 5f }
    private val v = FloatArray(5)
    val grow = FloatArray(5)
    val look = FloatArray(5) { Random.nextFloat() }
    val top = Path()
    val shade = Path()
    var width = 0f
    var corner = 0f
    var origin = Offset.Zero

    /** Отступ верхней грани вниз в точке x: повторяет скругление карточки. */
    fun edgeY(x: Float): Float {
        val d = corner - minOf(x, width - x)
        return if (d <= 0f) 0f else corner - sqrt((corner * corner - d * d).coerceAtLeast(0f))
    }

    private fun shed(k: SeasonKind, x: Float, vx: Float, radius: Float) {
        Debris.emit(k, origin.x + x, origin.y + edgeY(x), vx, -Random.nextFloat() * radius * 8f, radius)
    }

    fun step(dt: Float, k: SeasonKind, density: Float): Boolean {
        if (width <= 0f) return false
        val physics = SeasonPrefs.tiltPhysics
        val gx = if (physics) SeasonGravity.gx else 0f
        val gy = if (physics) SeasonGravity.gy else 9.8f
        val shaking = physics && SystemClock.uptimeMillis() - SeasonGravity.shakeAt < 500L
        val tilted = abs(gx) > 2.6f && abs(gx) > abs(gy) * 0.28f // около 16°
        val flipped = gy < -2f
        val calm = !tilted && !shaking && gy > 2f
        val dir = if (gx > 0.3f) 1 else if (gx < -0.3f) -1 else if (Random.nextBoolean()) 1 else -1
        var dirty = false
        if (k == SeasonKind.WINTER) {
            val cell = width / SEG
            if (flipped) {
                for (i in 0 until SEG) {
                    if (h[i] < 0.05f) continue
                    if (wait[i] < 0f) wait[i] = Random.nextFloat() * 0.5f
                    wait[i] -= dt
                    if (wait[i] <= 0f) {
                        for (n in 0..1) shed(k, (i + Random.nextFloat()) * cell, gx * 8f * density, density * (1.5f + h[i] * 2f))
                        h[i] = 0f
                        wait[i] = -1f
                    }
                    dirty = true
                }
            } else if (tilted || shaking) {
                val part = (dt * if (shaking) 7f else 2f + abs(gx) * 0.5f).coerceAtMost(0.5f)
                val start = if (dir > 0) SEG - 1 else 0
                for (n in 0 until SEG) {
                    val i = start - dir * n
                    val move = h[i] * part
                    if (move < 0.001f) continue
                    h[i] -= move
                    if (n == 0) {
                        if (Random.nextFloat() < move * 12f) {
                            shed(k, if (dir > 0) width - corner * 0.4f else corner * 0.4f,
                                dir * (30f + Random.nextFloat() * 60f) * density, density * (1.5f + Random.nextFloat() * 2.5f))
                        }
                    } else h[i + dir] = (h[i + dir] + move).coerceAtMost(1.3f)
                    dirty = true
                }
            } else if (calm) {
                val i = Random.nextInt(SEG)
                val limit = 0.6f + 0.4f * abs(sin(i * 0.53f + look[0] * 6f))
                if (h[i] < limit) {
                    h[i] = (h[i] + dt * 3f).coerceAtMost(limit)
                    if (i > 0) h[i - 1] += (h[i] - h[i - 1]) * 0.2f
                    if (i < SEG - 1) h[i + 1] += (h[i] - h[i + 1]) * 0.2f
                    dirty = true
                }
            }
        } else {
            for (i in 0 until items) {
                if (grow[i] > 0.05f && (tilted || shaking || flipped)) {
                    v[i] += dt * (gx * 0.12f + if (shaking) dir * 1.5f else 0f)
                    u[i] += v[i] * dt
                    if (flipped || u[i] < 0f || u[i] > 1f) {
                        val x = u[i].coerceIn(0f, 1f) * width
                        shed(k, x, v[i] * width, density * if (k == SeasonKind.RAIN) 1.8f else 3f + look[i] * 2f)
                        grow[i] = 0f
                        v[i] = 0f
                        u[i] = 0.1f + Random.nextFloat() * 0.8f
                    }
                    dirty = true
                } else if (calm) {
                    v[i] = 0f
                    if (grow[i] < 1f) {
                        grow[i] = (grow[i] + dt * (0.15f + look[i] * 0.2f)).coerceAtMost(1f)
                        dirty = true
                    }
                }
            }
        }
        return dirty
    }
}

private fun DrawScope.snowCap(d: Drift, height: Float) {
    val w = d.width
    val cell = w / (SEG - 1)
    var any = false
    d.top.reset()
    d.shade.reset()
    for (i in 0 until SEG) {
        val x = i * cell
        // к скруглённым углам толщина плавно сходит в ноль
        val t = ((minOf(x, w - x) - d.corner * 0.2f) / (d.corner * 1.1f).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val th = d.h[i] * height * t * t * (3f - 2f * t)
        if (th > 0.5f) any = true
        val y = d.edgeY(x)
        if (i == 0) {
            d.top.moveTo(x, y - th)
            d.shade.moveTo(x, y)
        } else {
            val px = x - cell
            d.top.quadraticTo(px + cell / 2f, minOf(y - th, d.edgeY(px)) - th * 0.3f, x, y - th)
            d.shade.lineTo(x, y)
        }
    }
    if (!any) return
    for (i in SEG - 1 downTo 0) d.top.lineTo(i * cell, d.edgeY(i * cell) + 1f)
    d.top.close()
    drawPath(d.top, SnowColor, alpha = 0.86f)
    drawPath(d.shade, SnowShade, alpha = 0.55f, style = Stroke(1.5f * density))
    val t = SystemClock.uptimeMillis() / 400f
    for (n in 1..3) {
        val i = n * SEG / 4
        if (d.h[i] > 0.3f) drawCircle(Color.White, density * 0.9f, Offset(i * cell, d.edgeY(i * cell) - d.h[i] * height * 0.7f), abs(sin(t + n * 2f)))
    }
}

fun Modifier.seasonDrift(
    enabled: Boolean = true,
    cornerRadiusDp: Dp = 18.dp,
    driftHeightDp: Dp = 10.dp
): Modifier = composed {
    rememberSeasonPrefs()
    val season = SeasonPrefs.effectiveSeason()
    val on = enabled && SeasonPrefs.drifts && SeasonPrefs.anim != "off" && season != SeasonKind.OFF && season != SeasonKind.SUMMER
    if (!on) return@composed Modifier
    val drift = remember(season) { Drift() }
    val density = LocalDensity.current.density
    var frame by remember { mutableIntStateOf(0) }
    SeasonFrames(drift) { dt, _ -> if (drift.step(dt, season, density)) frame++ }
    Modifier
        .onGloballyPositioned { drift.origin = it.positionInWindow() }
        .drawWithContent {
            drawContent()
            frame
            drift.width = size.width
            drift.corner = minOf(cornerRadiusDp.toPx(), size.height / 2f)
            when (season) {
                SeasonKind.WINTER -> snowCap(drift, driftHeightDp.toPx())
                SeasonKind.RAIN -> {
                    val c = drift.corner
                    drawLine(RainColor, Offset(c, 0.5f), Offset(size.width - c, 0.5f), density * 0.8f, alpha = 0.3f)
                    for (i in 0 until drift.items) {
                        val x = drift.u[i] * size.width
                        val r = (1.6f + drift.look[i] * 1.6f) * density * drift.grow[i]
                        val y = drift.edgeY(x)
                        drawCircle(RainColor, r, Offset(x, y), 0.35f)
                        drawCircle(Color.White, r * 0.3f, Offset(x - r * 0.35f, y - r * 0.35f), 0.8f)
                    }
                }
                else -> for (i in 0 until drift.items) {
                    val x = drift.u[i] * size.width
                    flake(season, x, drift.edgeY(x) - density, (2.5f + drift.look[i] * 2.5f) * density,
                        drift.look[i] * 70f - 35f, i, drift.grow[i] * 0.85f, false)
                }
            }
        }
}

private val SeasonOptions = listOf(
    "auto" to "Авто по сезону",
    "winter" to "Снег",
    "spring" to "Сакура",
    "rain" to "Дождь",
    "autumn" to "Осень",
    "off" to "Выкл"
)

private val IntensityOptions = listOf("light" to "Лёгкая", "mid" to "Средняя", "dense" to "Густая")

@Composable
private fun SeasonChips(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (id, label) ->
            FilterChip(selected = selected == id, onClick = { onPick(id) }, label = { Text(label) })
        }
    }
}

@Composable
fun SeasonSettingsControls(vm: JarvisViewModel? = null) {
    rememberSeasonPrefs()
    SeasonChips(SeasonOptions, SeasonPrefs.mode, SeasonPrefs::setSeasonMode)
    SeasonChips(IntensityOptions, SeasonPrefs.intensity, SeasonPrefs::pickIntensity)
    SettingSwitch("Показывать мини-пилюлю трека сверху", "Можно скрыть, если есть системный Dynamic Island.", SeasonPrefs.topPill, SeasonPrefs::toggleTopPill)
    SettingSwitch("Физика наклона", "Погода следует за гравитацией телефона.", SeasonPrefs.tiltPhysics, SeasonPrefs::toggleTiltPhysics)
    SettingSwitch("Сугробы на панелях", "Копятся на карточках и слетают при наклоне.", SeasonPrefs.drifts, SeasonPrefs::setDriftsEnabled)
    SettingSwitch("Мини-погода в раскрытом острове", "", SeasonPrefs.island, SeasonPrefs::setIslandEnabled)
    VibeSettings()
    if (SeasonPrefs.adminOverride.isNotBlank()) {
        Text("Сейчас действует локальный режим админа.", color = J().warn, fontSize = 12.sp)
    }
}

@Composable
fun SeasonAdminOverrideCard() {
    rememberSeasonPrefs()
    val j = J()
    SectionCard {
        Text("Локальный режим погоды (админ)", color = j.accent)
        Text("Действует только на этом телефоне и поверх календаря.", color = j.muted, fontSize = 12.sp)
        SeasonChips(SeasonOptions.drop(1), SeasonPrefs.adminOverride, SeasonPrefs::setOverride)
        JOutlinedButton(onClick = { SeasonPrefs.setOverride("") }) { Text("Сбросить (как у всех)") }
    }
}
