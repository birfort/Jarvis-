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
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.app.JarvisApp
import com.jarvis.app.ui.theme.J
import com.jarvis.app.vm.JarvisViewModel
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.delay

enum class SeasonKind { OFF, WINTER, SPRING, SUMMER, AUTUMN }

object SeasonPrefs {
    private const val K_MODE = "season_mode"
    private const val K_DRIFTS = "season_drifts"
    private const val K_ISLAND = "season_island"
    private const val K_ADMIN = "season_admin_override"

    private var app: JarvisApp? = null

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

/** Один акселерометр на всё приложение. Все вызовы идут с главного потока. */
object SeasonGravity : SensorEventListener {
    var tiltX = 0f
        private set
    var tiltY = 0f
        private set
    var avalanche = 0
        private set

    private var refs = 0
    private var manager: SensorManager? = null
    private var window: WindowManager? = null
    private var tiltSince = 0L
    private var armed = true
    private var lastShake = 0L
    private var rotation = -1
    private var orientation = -1
    private var flipped = false

    fun acquire(context: Context) {
        if (refs++ > 0) return
        val c = context.applicationContext
        manager = c.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        window = c.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            manager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun release() {
        if (refs == 0 || --refs > 0) return
        manager?.unregisterListener(this)
        tiltSince = 0L
        armed = true
    }

    fun onOrientation(value: Int) {
        if (orientation != -1 && orientation != value) avalanche++
        orientation = value
    }

    @Suppress("DEPRECATION")
    override fun onSensorChanged(event: SensorEvent) {
        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]
        val now = SystemClock.uptimeMillis()
        val r = window?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val sx: Float
        val sy: Float
        when (r) {
            Surface.ROTATION_90 -> { sx = -ay; sy = ax }
            Surface.ROTATION_180 -> { sx = -ax; sy = -ay }
            Surface.ROTATION_270 -> { sx = ay; sy = -ax }
            else -> { sx = ax; sy = ay }
        }
        tiltX += ((sx / 9.81f).coerceIn(-1f, 1f) - tiltX) * 0.15f
        tiltY += ((sy / 9.81f).coerceIn(-1f, 1f) - tiltY) * 0.15f
        if (rotation != -1 && rotation != r) avalanche++
        rotation = r
        val force = sqrt(ax * ax + ay * ay + az * az)
        if (abs(force - 9.81f) > 7f && now - lastShake > 900L) {
            lastShake = now
            avalanche++
        }
        if (abs(tiltX) > 0.35f) {
            if (tiltSince == 0L) tiltSince = now
            if (armed && now - tiltSince > 200L) {
                armed = false
                avalanche++
            }
        } else {
            tiltSince = 0L
            if (abs(tiltX) < 0.2f) armed = true
        }
        if (!flipped && tiltY < -0.5f) {
            flipped = true
            avalanche++
        } else if (tiltY > 0f) flipped = false
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

@Composable
private fun rememberSeasonPrefs() {
    val app = LocalContext.current.applicationContext as JarvisApp
    SeasonPrefs.init(app)
}

/** true только между ON_RESUME и ON_PAUSE; держит подписку на датчик. */
@Composable
private fun rememberSeasonActive(enabled: Boolean): Boolean {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                SeasonPrefs.syncAnim()
                resumed = true
            }
            if (event == Lifecycle.Event.ON_PAUSE) resumed = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val active = enabled && resumed
    DisposableEffect(active) {
        if (active) SeasonGravity.acquire(context)
        onDispose { if (active) SeasonGravity.release() }
    }
    val orientation = LocalConfiguration.current.orientation
    LaunchedEffect(orientation) { SeasonGravity.onOrientation(orientation) }
    return active
}

private val SnowColor = Color(0xFFF4F9FF)
private val PetalColor = Color(0xFFFFB3CF)
private val GlowColor = Color(0xFFFFD27A)
private val RainColor = Color(0xFF9CCBFF)

private class Particles(val count: Int) {
    val x = FloatArray(count) { Random.nextFloat() }
    val y = FloatArray(count) { Random.nextFloat() }
    val vx = FloatArray(count) { Random.nextFloat() - 0.5f }
    val vy = FloatArray(count) { 0.6f + Random.nextFloat() * 0.8f }
    val size = FloatArray(count) { 0.6f + Random.nextFloat() * 0.8f }
    val alpha = FloatArray(count) { 0.25f + Random.nextFloat() * 0.45f }
    val rot = FloatArray(count) { Random.nextFloat() * 360f }
    val phase = FloatArray(count) { Random.nextFloat() * 6.28f }

    fun step(dt: Float, season: SeasonKind) {
        val tx = SeasonGravity.tiltX
        val ty = SeasonGravity.tiltY
        val fall = when (season) {
            SeasonKind.AUTUMN -> 0.75f
            SeasonKind.SUMMER -> -0.025f
            SeasonKind.SPRING -> 0.07f
            else -> 0.055f
        }
        val wind = if (season == SeasonKind.AUTUMN) 0.45f else 0.22f
        for (i in 0 until count) {
            phase[i] += dt * (1f + size[i])
            rot[i] += dt * 70f * vx[i]
            val sway = if (season == SeasonKind.AUTUMN) 0f else sin(phase[i]) * 0.02f + vx[i] * 0.02f
            x[i] += (sway - tx * wind * size[i]) * dt
            y[i] += fall * vy[i] * (1f + (ty - 0.7f) * 0.25f) * dt
            if (x[i] < -0.05f) x[i] += 1.1f
            if (x[i] > 1.05f) x[i] -= 1.1f
            if (y[i] > 1.05f) { y[i] = -0.05f; x[i] = Random.nextFloat() }
            if (y[i] < -0.05f) { y[i] = 1.05f; x[i] = Random.nextFloat() }
        }
    }
}

@Composable
fun SeasonOverlay(modifier: Modifier = Modifier, compact: Boolean = false) {
    rememberSeasonPrefs()
    val anim = SeasonPrefs.anim
    val season = SeasonPrefs.effectiveSeason()
    if (anim == "off" || season == SeasonKind.OFF) return
    if (!rememberSeasonActive(true)) return
    val count = when {
        compact -> if (anim == "save") 8 else 12
        anim == "save" -> 14
        else -> 28
    }
    val p = remember(count) { Particles(count) }
    var frame by remember { mutableIntStateOf(0) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(p, season) {
        var last = 0L
        while (true) {
            delay(33)
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.033f else ((now - last) / 1e9f).coerceAtMost(0.1f)
                last = now
                if (area != IntSize.Zero) p.step(dt, season)
                frame++
            }
        }
    }
    // без pointerInput и clickable: касания проходят насквозь
    Canvas(modifier.onSizeChanged { area = it }) {
        frame // чтение состояния = перерисовка без рекомпозиции
        val d = density
        for (i in 0 until p.count) {
            val x = p.x[i] * size.width
            val y = p.y[i] * size.height
            val s = p.size[i] * d
            val a = p.alpha[i]
            when (season) {
                SeasonKind.WINTER -> drawCircle(SnowColor, 2f * s, Offset(x, y), a)
                SeasonKind.SPRING -> rotate(p.rot[i], Offset(x, y)) {
                    drawOval(PetalColor, Offset(x - 4f * s, y - 2.2f * s), Size(8f * s, 4.4f * s), a)
                }
                SeasonKind.SUMMER -> {
                    val blink = 0.35f + 0.65f * abs(sin(p.phase[i] * 0.7f))
                    drawCircle(GlowColor, 6f * s, Offset(x, y), a * blink * 0.18f)
                    drawCircle(GlowColor, 1.7f * s, Offset(x, y), a * blink)
                }
                SeasonKind.AUTUMN -> drawLine(
                    RainColor, Offset(x, y),
                    Offset(x - SeasonGravity.tiltX * 9f * s, y + 13f * s),
                    strokeWidth = d, alpha = a * 0.7f
                )
                SeasonKind.OFF -> Unit
            }
        }
    }
}

private const val N = 20
private const val SPRAY = 10

private class Drift {
    val h = FloatArray(N)
    val path = Path()
    val sx = FloatArray(SPRAY)
    val sy = FloatArray(SPRAY)
    val vx = FloatArray(SPRAY)
    val vy = FloatArray(SPRAY)
    var slide = 0
    var dir = 1
    var life = 0f
    var waitUntil = 0L
    var seen = SeasonGravity.avalanche
    var width = 0f

    /** @return true, если нужна перерисовка */
    fun step(density: Float): Boolean {
        val now = SystemClock.uptimeMillis()
        var dirty = false
        if (seen != SeasonGravity.avalanche) {
            seen = SeasonGravity.avalanche
            if (slide == 0 && h.any { it > 0.08f }) {
                val tx = SeasonGravity.tiltX
                dir = if (abs(tx) > 0.08f) { if (tx > 0f) -1 else 1 } else { if (Random.nextBoolean()) 1 else -1 }
                slide = 16
            }
        }
        if (slide > 0) {
            if (dir > 0) {
                for (i in N - 1 downTo 0) {
                    val move = h[i] * 0.4f
                    h[i] -= move
                    if (i < N - 1) h[i + 1] = (h[i + 1] + move).coerceAtMost(1.4f)
                }
            } else {
                for (i in 0 until N) {
                    val move = h[i] * 0.4f
                    h[i] -= move
                    if (i > 0) h[i - 1] = (h[i - 1] + move).coerceAtMost(1.4f)
                }
            }
            if (--slide == 0) {
                h.fill(0f)
                waitUntil = now + 1500L
                life = 1f
                for (i in 0 until SPRAY) {
                    sx[i] = if (dir > 0) width - 4f * density else 4f * density
                    sy[i] = 0f
                    vx[i] = dir * (0.5f + Random.nextFloat() * 2.5f) * density
                    vy[i] = -Random.nextFloat() * 2.5f * density
                }
            }
            dirty = true
        } else if (now >= waitUntil && abs(SeasonGravity.tiltX) < 0.25f) {
            val i = Random.nextInt(N)
            val limit = 0.55f + 0.45f * sin(i * 0.83f + 1f).let { abs(it) }
            if (h[i] < limit) {
                h[i] = (h[i] + 0.05f).coerceAtMost(limit)
                if (i > 0) h[i - 1] = (h[i - 1] + 0.02f).coerceAtMost(limit)
                if (i < N - 1) h[i + 1] = (h[i + 1] + 0.02f).coerceAtMost(limit)
                dirty = true
            }
        }
        if (life > 0f) {
            life -= 0.055f
            for (i in 0 until SPRAY) {
                sx[i] += vx[i]
                sy[i] += vy[i]
                vy[i] += 0.3f * density
            }
            dirty = true
        }
        return dirty
    }
}

fun Modifier.seasonDrift(
    enabled: Boolean = true,
    cornerRadiusDp: Dp = 18.dp,
    driftHeightDp: Dp = 10.dp
): Modifier = composed {
    rememberSeasonPrefs()
    val season = SeasonPrefs.effectiveSeason()
    val on = enabled && SeasonPrefs.drifts && SeasonPrefs.anim != "off" && season != SeasonKind.OFF
    if (!on || !rememberSeasonActive(true)) return@composed Modifier
    val drift = remember(season) { Drift() }
    val density = LocalDensity.current.density
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(drift) {
        if (season == SeasonKind.SUMMER) {
            while (true) { delay(100); frame++ }
        }
        while (true) {
            delay(33)
            withFrameNanos { if (drift.step(density)) frame++ }
        }
    }
    Modifier.drawWithContent {
        drawContent()
        frame
        drift.width = size.width
        val r = cornerRadiusDp.toPx()
        val top = driftHeightDp.toPx()
        val inset = r * 0.45f
        val span = size.width - inset * 2f
        if (span <= 0f) return@drawWithContent
        if (season == SeasonKind.SUMMER) {
            val a = 0.12f + 0.10f * sin((SystemClock.uptimeMillis() % 6283L) / 1000f)
            drawLine(GlowColor, Offset(r, 0.5f), Offset(size.width - r, 0.5f), 1.5f * density, alpha = a)
            return@drawWithContent
        }
        val scale = when (season) {
            SeasonKind.AUTUMN -> 0.3f
            SeasonKind.SPRING -> 0.65f
            else -> 1f
        }
        val step = span / (N - 1)
        val path = drift.path
        path.reset()
        path.moveTo(inset, 2f * density)
        for (i in 0 until N) {
            val x = inset + i * step
            val y = 2f * density - drift.h[i] * top * scale
            if (i == 0) path.quadraticTo(x, y, x, y)
            else path.quadraticTo(x - step / 2f, y - drift.h[i] * density, x, y)
        }
        path.quadraticTo(size.width - inset * 0.5f, 0f, size.width - inset, 3f * density)
        path.quadraticTo(size.width / 2f, 6f * density * scale, inset, 3f * density)
        path.close()
        val color = when (season) {
            SeasonKind.SPRING -> PetalColor
            SeasonKind.AUTUMN -> RainColor
            else -> SnowColor
        }
        if (drift.h.any { it > 0.03f }) {
            drawPath(path, color, alpha = if (season == SeasonKind.AUTUMN) 0.35f else 0.9f)
            if (season == SeasonKind.AUTUMN) {
                drawPath(path, color, alpha = 0.5f, style = Stroke(density))
                drawCircle(color, 2f * density, Offset(size.width * 0.23f, 5f * density), 0.6f)
                drawCircle(color, 1.5f * density, Offset(size.width * 0.71f, 6f * density), 0.45f)
            }
        }
        if (drift.life > 0f) {
            for (i in 0 until SPRAY) {
                drawCircle(color, (1.2f + i % 3 * 0.6f) * density, Offset(drift.sx[i], drift.sy[i]), drift.life.coerceIn(0f, 1f))
            }
        }
    }
}

private val SeasonOptions = listOf(
    "auto" to "Авто по сезону",
    "off" to "Выкл",
    "winter" to "Зима · Снег",
    "spring" to "Весна · Сакура",
    "summer" to "Лето · Светлячки",
    "autumn" to "Осень · Дождик"
)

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
    SettingSwitch("Сугробы на панелях", "Копятся на карточках и слетают при наклоне.", SeasonPrefs.drifts, SeasonPrefs::setDriftsEnabled)
    SettingSwitch("Мини-погода в раскрытом острове", "", SeasonPrefs.island, SeasonPrefs::setIslandEnabled)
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

/**
 * Чат и админка: Box { content(); SeasonOverlay(Modifier.matchParentSize()) }, панель: Modifier.seasonDrift().
 * IslandView: в раскрытом виде, если SeasonPrefs.island (после SeasonPrefs.init(app)): SeasonOverlay(Modifier.matchParentSize(), compact = true).
 * Админ-панель: SeasonAdminOverrideCard(). Если IslandView обычный View, нужен ComposeView с lifecycle owner.
 */
