package com.jarvis.app.ui

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.util.Calendar
import kotlin.math.sin
import kotlin.random.Random

object Vibe {
    private var prefs: SharedPreferences? = null
    var preset by mutableStateOf("")
        private set
    var frost by mutableStateOf(false)
        private set
    var phases by mutableStateOf(true)
        private set
    var ecoSwitch by mutableStateOf(false)
        private set
    private var ecoTheme by mutableStateOf(false)
    /** Общий eco: свой переключатель, eco темы или режим анимаций не «full». */
    val eco get() = ecoSwitch || ecoTheme || SeasonPrefs.anim != "full"
    /** Пульс и дрожь карточек; пишет FxExtras, читают только в draw. */
    var pulse by mutableFloatStateOf(0f)
    var jitter by mutableFloatStateOf(0f)
    var phase by mutableStateOf(false)
    var compass by mutableStateOf(false)
        private set
    var bassReact by mutableStateOf(true)
        private set
    var bip by mutableStateOf(true)
        private set

    // поле, а не локальная переменная: SharedPreferences держит слушателей слабой ссылкой
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, _ -> read(p) }

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("jarvis_theme_prefs", Context.MODE_PRIVATE)
        prefs = p
        p.registerOnSharedPreferenceChangeListener(listener)
        read(p)
    }

    private fun read(p: SharedPreferences) {
        preset = p.getString("preset_id", "") ?: ""
        frost = p.getBoolean("vibe_frost", false)
        phases = p.getBoolean("vibe_phases", true)
        ecoSwitch = p.getBoolean("vibe_eco", false)
        ecoTheme = p.getBoolean("eco_mode", false)
        compass = p.getBoolean("vibe_compass", false)
        bassReact = p.getBoolean("vibe_bass", true)
        bip = p.getBoolean("vibe_bip", true)
    }

    fun set(key: String, value: Boolean) {
        prefs?.edit()?.putBoolean(key, value)?.apply()
    }

    val replacesWeather get() = phase || preset in setOf("ash_1111", "cyber_decay", "pure_void")
    val frostOn get() = frost || preset == "cryo_shatter"

    /** Палец в координатах корня; NaN = не касается. */
    var glitchAt by mutableStateOf(0L)
    var touchX = Float.NaN
    var touchY = Float.NaN

    fun isPhaseNow(): Boolean {
        val c = Calendar.getInstance()
        val t = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        return t in 671..680 || t in 213..223
    }
}

/** Пассивно подсматривает касания: ничего не consume, скролл и клики живут. */
fun Modifier.frostTouch(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed }
            Vibe.touchX = c?.position?.x ?: Float.NaN
            Vibe.touchY = c?.position?.y ?: Float.NaN
        }
    }
}

private class FrostMask(w: Int, h: Int) {
    private val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val bitmap: Bitmap
    val image by lazy { bitmap.asImageBitmap() }
    private val canvas: android.graphics.Canvas
    private val eraser = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val healer = Paint().apply { alpha = 14 }
    private var idle = 100f
    private var healing = 0f

    init {
        val c = android.graphics.Canvas(source)
        val edge = w * 0.16f
        val p = Paint()
        val ice = 0xB0CDEFFF.toInt()
        fun side(x0: Float, y0: Float, x1: Float, y1: Float) {
            p.shader = LinearGradient(x0, y0, x1, y1, ice, 0x00CDEFFF, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }
        side(0f, 0f, edge, 0f)
        side(w.toFloat(), 0f, w - edge, 0f)
        side(0f, 0f, 0f, edge)
        side(0f, h.toFloat(), 0f, h - edge)
        p.shader = null
        p.color = 0x99FFFFFF.toInt()
        repeat(900) {
            val x = Random.nextFloat() * w
            val y = Random.nextFloat() * h
            if (minOf(x, w - x, y, h - y) < Random.nextFloat() * edge) c.drawCircle(x, y, 0.7f, p)
        }
        bitmap = source.copy(Bitmap.Config.ARGB_8888, true)
        canvas = android.graphics.Canvas(bitmap)
    }

    /** true, если картинка поменялась. */
    fun step(dt: Float): Boolean {
        val x = Vibe.touchX
        if (!x.isNaN()) {
            canvas.drawCircle(x / 4f, Vibe.touchY / 4f, bitmap.width * 0.07f, eraser)
            idle = 0f
            healing = 0f
            return true
        }
        idle += dt
        if (idle < 8f || idle > 14f) return false
        healing += dt
        if (healing < 0.1f) return false
        healing = 0f
        canvas.drawBitmap(source, 0f, 0f, healer)
        return true
    }
}

/** near=false: фон и частицы за карточками; near=true: сканлайны, иней, оттенок фазы. */
@Composable
fun VibeLayer(near: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Vibe.init(context)
    val owner = LocalLifecycleOwner.current
    val preset = Vibe.preset
    var time by remember { mutableFloatStateOf(0f) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    val mask = remember(area, Vibe.frostOn) {
        if (near && Vibe.frostOn && area.width >= 4 && area.height >= 4) FrostMask(area.width / 4, area.height / 4) else null
    }
    var maskVersion by remember { mutableIntStateOf(0) }
    val count = if (Vibe.eco) 16 else 34
    val seeds = remember { FloatArray(34 * 3) { Random.nextFloat() } }
    val animated = !near && Vibe.replacesWeather

    if (!near) LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                Vibe.phase = Vibe.phases && Vibe.isPhaseNow()
                kotlinx.coroutines.delay(1000)
            }
        }
    }
    // кадры крутим только когда есть что анимировать
    if (animated || mask != null) LaunchedEffect(owner, mask, animated) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = 0L
            while (true) withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                if (animated) time += dt * (if (com.jarvis.app.player.JarvisAudioPlayer.cassette.value) 0.35f else 1f + if (Vibe.bassReact) com.jarvis.app.player.AudioEnergyBus.beatPulse else 0f)
                if (mask?.step(dt) == true) maskVersion++
            }
        }
    }

    Canvas(modifier.then(Modifier.onSizeChanged { area = it })) {
        val w = size.width
        val h = size.height
        val d = density
        if (!near) {
            val bg = when (preset) {
                "ash_1111" -> Color(0xFF050507)
                "vhs_1998" -> Color(0xFF0E1113)
                "cyber_decay" -> Color(0xFF090612)
                "cryo_shatter" -> Color(0xFF060B14)
                "pure_void" -> Color.Black
                else -> null
            }
            if (bg != null) drawRect(bg, alpha = if (preset == "pure_void") 1f else 0.85f)
            if (!animated) return@Canvas
            val ash = Vibe.phase || preset == "ash_1111"
            for (i in 0 until count) {
                val a = seeds[i * 3]
                val b = seeds[i * 3 + 1]
                val s = seeds[i * 3 + 2]
                val speed = d * (20f + 50f * s)
                val travel = (b * h + time * speed) % h
                if (ash) {
                    val x = a * w + sin(time + b * 6.28f) * 14f * d
                    val ember = i % 3 == 0
                    drawCircle(if (ember) Color(0xFFFF4A32) else Color(0xFF8D8D93), d * (1f + 1.5f * s), Offset(x, h - travel), alpha = 0.55f)
                } else if (preset == "cyber_decay") {
                    drawRect(if (i % 2 == 0) Color(0xFFFF2D78) else Color(0xFF00F0FF), Offset(a * w, travel), Size(d * (2f + 5f * s), d * 3f), alpha = 0.5f)
                } else {
                    for (k in 0 until 5) drawRect(Color(0xFF00FF6A), Offset(a * w, travel - k * 14f * d), Size(2f * d, 8f * d), alpha = 0.3f - k * 0.05f)
                }
            }
        } else {
            if (Vibe.phase) drawRect(Color(0xFF5A0012), alpha = 0.14f)
            if (preset == "vhs_1998") {
                var y = 0f
                val gap = 4f * d
                while (y < h) {
                    drawRect(Color.Black, Offset(0f, y), Size(w, d), alpha = 0.18f)
                    y += gap
                }
            }
            if (com.jarvis.app.player.JarvisAudioPlayer.cassette.value) {
                drawRect(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.Transparent, Color(0xB0000000)), radius = h * 0.65f))
            }
            if (mask != null) {
                maskVersion // чтение состояния = перерисовка
                drawImage(mask.image, dstSize = area)
            }
        }
    }
}

@Composable
fun VibeSettings() {
    Vibe.init(LocalContext.current)
    Column {
        SettingSwitch("Иней на стекле", "Стирается пальцем.", Vibe.frost) { Vibe.set("vibe_frost", it) }
        SettingSwitch("Секретные фазы 11:11 / 03:33", "", Vibe.phases) { Vibe.set("vibe_phases", it) }
        SettingSwitch("Упрощённые эффекты", "Меньше частиц, экономия батареи.", Vibe.ecoSwitch) { Vibe.set("vibe_eco", it) }
        SettingSwitch("Реакция погоды на бас", "", Vibe.bassReact) { Vibe.set("vibe_bass", it) }
        SettingSwitch("Bip на плеере", "", Vibe.bip) { Vibe.set("vibe_bip", it) }
        SettingSwitch("8D-компас по гироскопу", "Нужен включённый 8D.", Vibe.compass) { Vibe.set("vibe_compass", it) }
        JOutlinedButton(onClick = { Compass.recenter = true }) { androidx.compose.material3.Text("Зафиксировать центр") }
    }
}
