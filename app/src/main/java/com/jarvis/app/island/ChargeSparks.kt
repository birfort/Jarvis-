package com.jarvis.app.island

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import com.jarvis.app.JarvisApp
import kotlin.random.Random

/** 2.5 с искр от нижнего края к вырезу камеры. Окно не ловит касания и само убирается. */
object ChargeSparks {
    private var active = false

    private fun prefs(c: Context) = c.getSharedPreferences("charge_sparks", Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getBoolean("on", true)
    fun setEnabled(c: Context, v: Boolean) = prefs(c).edit().putBoolean("on", v).apply()

    /** Только главный поток (BroadcastReceiver). */
    /** kind: 0 — искры, 1 — конфетти (билд ок), 2 — трещина (билд упал). */
    fun play(context: Context, kind: Int = 0) {
        val app = context.applicationContext
        if (active || !enabled(app) || !Settings.canDrawOverlays(app)) return
        com.jarvis.app.ui.Vibe.init(app)
        if ((app as JarvisApp).prefs.animMode() != "full" || com.jarvis.app.ui.Vibe.eco) return
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val view = SparksView(app, kind)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { alpha = 0.8f } // Android 12+: иначе система блокирует касания под окном
        if (runCatching { wm.addView(view, lp) }.isFailure) return
        active = true
        if (kind == 2) runCatching {
            @Suppress("DEPRECATION")
            (app.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator)
                .vibrate(android.os.VibrationEffect.createOneShot(180, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (kind == 2) 1000L else 2500L
            interpolator = LinearInterpolator()
            addUpdateListener {
                view.t = it.animatedValue as Float
                view.invalidate()
                if (view.t >= 1f) {
                    runCatching { wm.removeView(view) }
                    active = false
                }
            }
            start()
        }
    }

    private class SparksView(c: Context, private val kind: Int) : View(c) {
        var t = 0f
        private val seeds = FloatArray(40 * 3) { Random.nextFloat() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

        override fun onDraw(canvas: Canvas) {
            val d = resources.displayMetrics.density
            val cx = width / 2f
            if (kind == 1) {
                // салют из выреза: разлёт в стороны и падение
                for (i in 0 until 40) {
                    paint.color = intArrayOf(0xFF3EE0FF.toInt(), 0xFFFF2D78.toInt(), 0xFFFFC857.toInt(), 0xFF00FF6A.toInt())[i % 4]
                    paint.alpha = ((1f - t) * 255).toInt()
                    val x = cx + (seeds[i * 3] - 0.5f) * width * t
                    val y = 30f * d + seeds[i * 3 + 1] * 120f * d * t + 220f * d * t * t
                    canvas.drawCircle(x, y, d * (2f + 2f * seeds[i * 3 + 2]), paint)
                }
                return
            }
            if (kind == 2) {
                // красная вспышка и ломаная трещина под островом
                canvas.drawColor(android.graphics.Color.argb(((1f - t) * 70).toInt(), 255, 30, 40))
                paint.color = 0xFFFF2D4A.toInt()
                paint.alpha = ((1f - t) * 255).toInt()
                paint.strokeWidth = 1.5f * d
                var x = cx - 150f * d
                var y = 44f * d
                for (i in 0 until 14) {
                    val nx = x + 300f * d / 14
                    val ny = 44f * d + (seeds[i] - 0.5f) * 30f * d
                    canvas.drawLine(x, y, nx, ny, paint)
                    x = nx
                    y = ny
                }
                return
            }
            for (i in 0 until 40) {
                val start = seeds[i * 3]
                val p = (t * 1.8f - seeds[i * 3 + 1] * 0.8f).coerceIn(0f, 1f)
                if (p <= 0f || p >= 1f) continue
                // сходимся к центру сверху (там вырез)
                val x0 = start * width
                fun x(q: Float) = x0 + (width / 2f - x0) * q * q
                fun y(q: Float) = height - (height - 16f * d) * q
                val tail = (p - 0.04f).coerceAtLeast(0f)
                paint.color = if (i % 3 == 0) 0xFFFFFFFF.toInt() else 0xFF3EE0FF.toInt()
                paint.alpha = ((1f - p * 0.5f) * 255).toInt()
                paint.strokeWidth = d * (1f + 2f * seeds[i * 3 + 2])
                canvas.drawLine(x(tail), y(tail), x(p), y(p), paint)
            }
        }
    }
}
