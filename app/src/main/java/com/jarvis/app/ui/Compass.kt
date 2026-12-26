package com.jarvis.app.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.jarvis.app.player.JarvisAudioPlayer
import kotlinx.coroutines.delay

object Compass {
    var recenter = false
}

/** Датчик живёт только пока режим включён, музыка играет и экран на виду. */
@Composable
fun CompassHost() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    Vibe.init(context)
    if (!Vibe.compass) return
    LaunchedEffect(owner) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return@LaunchedEffect
        val listener = object : SensorEventListener {
            val m = FloatArray(9)
            val o = FloatArray(3)
            var zero = Float.NaN
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(m, e.values)
                SensorManager.getOrientation(m, o)
                if (zero.isNaN() || Compass.recenter) {
                    zero = o[0]
                    Compass.recenter = false
                }
                // синус внутри процессора непрерывен на ±180°, поэтому wrap не даёт скачка
                JarvisAudioPlayer.setAzimuth(zero - o[0])
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var on = false
            try {
                while (true) {
                    val playing = JarvisAudioPlayer.isPlayingNow()
                    if (playing != on) {
                        on = playing
                        if (on) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
                        else sm.unregisterListener(listener)
                    }
                    delay(300)
                }
            } finally {
                sm.unregisterListener(listener)
                JarvisAudioPlayer.setAzimuth(Float.NaN)
            }
        }
    }
}
