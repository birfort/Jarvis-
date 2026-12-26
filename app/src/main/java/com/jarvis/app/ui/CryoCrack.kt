package com.jarvis.app.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.jarvis.app.player.AudioEnergyBus
import com.jarvis.app.player.JarvisAudioPlayer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.sqrt
import kotlin.random.Random

/** Cryo: трещина от встряски, срастается за 2 с. Пепел / фазы: багровая кромка под бит. */
@Composable
fun FxExtras(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    Vibe.init(context)
    val cryo = Vibe.preset == "cryo_shatter"
    val ash = Vibe.phase || Vibe.preset == "ash_1111"
    val vhs = Vibe.preset == "vhs_1998"
    val rain = SeasonPrefs.effectiveSeason() == SeasonKind.RAIN && !Vibe.replacesWeather
    val cyber = Vibe.preset == "cyber_decay"
    val phase = Vibe.phase
    LaunchedEffect(phase) { if (phase) phaseWhisper() }
    if (Vibe.eco || (!cryo && !ash && !vhs && !rain && !cyber)) {
        SideEffect { Vibe.pulse = 0f; Vibe.jitter = 0f }
        return
    }
    DisposableEffect(Unit) { onDispose { Vibe.pulse = 0f; Vibe.jitter = 0f } }
    var hitAt by remember { mutableLongStateOf(0L) }
    var frame by remember { mutableIntStateOf(0) }
    if (cryo) LaunchedEffect(owner) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return@LaunchedEffect
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val (x, y, z) = e.values
                val now = SystemClock.uptimeMillis()
                if (sqrt(x * x + y * y + z * z) > 24f && now - hitAt > 3000) hitAt = now
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                sm.unregisterListener(listener)
            }
        }
    }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var active = false
            while (true) {
                val t = SystemClock.uptimeMillis()
                val glitch = Vibe.glitchAt
                val hit = hitAt
                val needFrames = (Vibe.preset == "vhs_1998" && (t - glitch < 250 || Build.VERSION.SDK_INT >= 33)) ||
                    (Vibe.preset == "cryo_shatter" && t - hit < 2000) ||
                    JarvisAudioPlayer.isPlayingNow() || AudioEnergyBus.beatPulse > 0f || AudioEnergyBus.bass > 0.01f
                if (needFrames) {
                    active = true
                    withFrameNanos {
                        frame++
                        val now = SystemClock.uptimeMillis()
                        // тап убирает трещину
                        if (!Vibe.touchX.isNaN() && now - hitAt > 300) hitAt = 0L
                        Vibe.pulse = if (Vibe.phase || Vibe.preset == "ash_1111") AudioEnergyBus.beatPulse else 0f
                        val since = now - Vibe.glitchAt
                        Vibe.jitter = if (Vibe.preset == "vhs_1998" && since < 250) (if (frame % 2 == 0) 2f else -2f) else 0f
                    }
                } else {
                    if (active) {
                        active = false
                        frame++ // последний кадр стирает остатки эффекта
                    }
                    Vibe.pulse = 0f
                    Vibe.jitter = 0f
                    // ждём до 150 мс, но глитч и трещина будят сразу
                    withTimeoutOrNull(150) { snapshotFlow { Vibe.glitchAt != glitch || hitAt != hit }.first { it } }
                }
            }
        }
    }
    Canvas(modifier) {
        if (vhs) filmGrain(frame)
        val pulse = AudioEnergyBus.beatPulse
        if (Vibe.bassReact && pulse > 0f) {
            if (rain) repeat(5) { i ->
                val at = Offset(size.width * ((i * 0.23f + 0.08f) % 1f), size.height * ((i * 0.37f + 0.2f) % 1f))
                drawCircle(Color(0xFFAFD4FF), (6f + 22f * (1f - pulse)) * density, at, alpha = pulse * 0.4f, style = Stroke(density))
            }
            if (cyber) {
                val s = 3f * density * pulse
                translate(left = -s) { drawRect(Color(0xFFFF2D78), style = Stroke(4f * density), alpha = pulse * 0.4f) }
                translate(left = s) { drawRect(Color(0xFF00F0FF), style = Stroke(4f * density), alpha = pulse * 0.4f) }
            }
        }
        frame
        val since = SystemClock.uptimeMillis() - Vibe.glitchAt
        if (vhs && since < 250) {
            repeat(8) { i ->
                val y = size.height * ((i * 0.137f + since / 400f) % 1f)
                val shift = (if (i % 2 == 0) 10f else -10f) * density
                drawRect(Color(0xFF2EC4B6), Offset(shift, y), androidx.compose.ui.geometry.Size(size.width, 3f * density), alpha = 0.35f)
                drawRect(Color(0xFFE09F3E), Offset(-shift, y + 5f * density), androidx.compose.ui.geometry.Size(size.width, 2f * density), alpha = 0.3f)
            }
        }
        val age = SystemClock.uptimeMillis() - hitAt
        if (cryo && age < 2000) {
            val rnd = Random(hitAt)
            val from = Offset(size.width * (0.2f + 0.6f * rnd.nextFloat()), size.height * (0.2f + 0.6f * rnd.nextFloat()))
            val alpha = 1f - age / 2000f
            repeat(7) { ray ->
                var p = from
                val angle = ray * 0.9f + rnd.nextFloat()
                repeat(6) {
                    val a = angle + (rnd.nextFloat() - 0.5f)
                    val next = p + Offset(kotlin.math.cos(a), kotlin.math.sin(a)) * (size.width * 0.08f)
                    drawLine(Color(0xFF7AD7FF), p, next, strokeWidth = 2f * density, alpha = alpha)
                    p = next
                }
            }
        }
    }
}
