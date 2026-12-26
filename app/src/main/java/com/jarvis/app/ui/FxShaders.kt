package com.jarvis.app.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.jarvis.app.island.IslandBus
import com.jarvis.app.island.IslandItem
import com.jarvis.app.island.Kind
import java.util.Calendar

/** Плёночное зерно ~5% на AGSL (API 33+). Если GPU не скомпилировал, зерна просто нет. */
@RequiresApi(33)
private object Grain {
    private val shader: RuntimeShader? = runCatching {
        RuntimeShader(
            """
            uniform float t;
            half4 main(float2 p) {
                float n = fract(sin(dot(floor(p / 2.0) + t, float2(12.9898, 78.233))) * 43758.5453);
                return half4(n, n, n, 1.0) * 0.055;
            }
            """
        )
    }.getOrNull()
    private val brush = shader?.let { ShaderBrush(it) }

    fun draw(scope: DrawScope, frame: Int) {
        shader?.setFloatUniform("t", (frame % 60).toFloat())
        brush?.let { scope.drawRect(it) }
    }
}

fun DrawScope.filmGrain(frame: Int) {
    if (Build.VERSION.SDK_INT >= 33 && !Vibe.eco) Grain.draw(this, frame)
}

private var lastWhisper = -1

/** Один шёпот на остров за фазу. */
fun phaseWhisper() {
    val c = Calendar.getInstance()
    val key = c.get(Calendar.DAY_OF_YEAR) * 100 + c.get(Calendar.HOUR_OF_DAY)
    if (key == lastWhisper) return
    lastWhisper = key
    IslandBus.post(IslandItem("phase_whisper", Kind.SITE_READY).apply {
        title = if (c.get(Calendar.HOUR_OF_DAY) == 11) "11:11" else "03:33"
        body = "Пепел поднимается. Загадывай."
        ttlMs = 8_000L
    })
}
