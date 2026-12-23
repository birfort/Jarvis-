package com.jarvis.app.ui.lyrics

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign
import kotlin.math.tanh

/** Наклон -1..1. Читать ТОЛЬКО внутри graphicsLayer: иначе начнётся recomposition на каждом кадре. */
@Stable
class LyricsParallaxState {
    val tiltX = mutableFloatStateOf(0f)
    val tiltY = mutableFloatStateOf(0f)
    /** 0..1 — плавное включение эффекта (для запаса масштаба у фона). */
    val amount = mutableFloatStateOf(0f)
}

private class TiltListener(private val lowPass: Boolean) : SensorEventListener {
    @Volatile var rawX = 0f
    @Volatile var rawY = 0f
    @Volatile var hasSample = false

    override fun onSensorChanged(event: SensorEvent) {
        val a = if (lowPass && hasSample) 0.14f else 1f
        rawX += a * (event.values[0] - rawX)
        rawY += a * (event.values[1] - rawY)
        hasSample = true
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

private const val BASELINE_TAU = 3.2f
private const val SMOOTH_TAU = 0.09f
private const val SOFT_RANGE = 1.8f // м/с², примерно 10° наклона
private const val DEADZONE = 0.12f

private fun shape(delta: Float): Float {
    val d = sign(delta) * (abs(delta) - DEADZONE).coerceAtLeast(0f)
    return tanh(d / SOFT_RANGE)
}

private fun MutableFloatState.moveTo(target: Float, k: Float) {
    var next = floatValue + (target - floatValue) * k
    if (abs(target - next) < 0.002f) next = target
    // одинаковое значение не инвалидирует слой
    if (next == target || abs(next - floatValue) > 0.0005f) floatValue = next
}

@Composable
fun rememberLyricsParallax(enabled: Boolean): LyricsParallaxState {
    val state = remember { LyricsParallaxState() }
    val context = LocalContext.current.applicationContext
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
            if (event == Lifecycle.Event.ON_PAUSE) resumed = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val manager = remember { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    val gravity = remember { manager?.getDefaultSensor(Sensor.TYPE_GRAVITY) }
    val sensor = remember { gravity ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    val listener = remember { TiltListener(lowPass = gravity == null) }
    val active = enabled && resumed && sensor != null

    DisposableEffect(active) {
        if (active) {
            listener.hasSample = false
            manager?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose { manager?.unregisterListener(listener) }
    }

    LaunchedEffect(active) {
        var last = 0L
        var baseX = 0f
        var baseY = 0f
        var centered = false
        while (true) {
            val now = withFrameNanos { it }
            val dt = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
            last = now
            val k = 1f - exp(-dt / SMOOTH_TAU)
            if (!active) {
                // мягко возвращаемся в центр и полностью останавливаем цикл
                state.tiltX.moveTo(0f, k)
                state.tiltY.moveTo(0f, k)
                state.amount.moveTo(0f, k)
                if (state.tiltX.floatValue == 0f && state.tiltY.floatValue == 0f && state.amount.floatValue == 0f) break
                continue
            }
            state.amount.moveTo(1f, k)
            if (!listener.hasSample) continue
            val rx = listener.rawX
            val ry = listener.rawY
            // оси датчика -> оси экрана
            var sx = rx
            var sy = ry
            when (view.display?.rotation) {
                Surface.ROTATION_90 -> { sx = -ry; sy = rx }
                Surface.ROTATION_180 -> { sx = -rx; sy = -ry }
                Surface.ROTATION_270 -> { sx = ry; sy = -rx }
            }
            if (!centered) {
                baseX = sx
                baseY = sy
                centered = true
            }
            val follow = 1f - exp(-dt / BASELINE_TAU)
            baseX += (sx - baseX) * follow
            baseY += (sy - baseY) * follow
            // знак: текст «стекает» к опущенному краю телефона
            state.tiltX.moveTo(-shape(sx - baseX), k)
            state.tiltY.moveTo(shape(sy - baseY), k)
        }
    }
    return state
}
