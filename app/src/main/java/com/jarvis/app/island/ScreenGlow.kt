package com.jarvis.app.island

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.SweepGradient
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import android.view.RoundedCorner
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * v7.0: неоновая рамка экрана. Отдельное полноэкранное окно без касаний (FLAG_NOT_TOUCHABLE).
 * Режимы: NOTIFY (SMS и сообщения, гаснет сама) и CALL (горит без затухания, пока идёт звонок).
 * Восемь стилей выбираются отдельно для уведомлений и звонков, толщина, скорость и сила
 * пульсации от голоса берутся из настроек на каждом кадре.
 */
object ScreenGlow {
    private var wm: WindowManager? = null
    private var view: GlowView? = null

    /** Совместимость со старым кодом: true — рамка уведомления. */
    fun sync(ctx: Context, on: Boolean) = sync(ctx, if (on) GlowMode.NOTIFY else GlowMode.OFF)

    fun sync(ctx: Context, mode: GlowMode) {
        try {
            if (mode != GlowMode.OFF && Settings.canDrawOverlays(ctx)) show(ctx.applicationContext, mode) else hide()
        } catch (_: Exception) {
            hide()
        }
    }

    private fun show(ctx: Context, mode: GlowMode) {
        val existing = view
        if (existing != null) {
            existing.mode = mode
            existing.fadeIn()
            return
        }
        val manager = wm ?: (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).also { wm = it }
        val v = GlowView(ctx)
        v.mode = mode
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= 30) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        lp.title = "BirfortEdgeGlow"
        v.alpha = 0f
        manager.addView(v, lp)
        view = v
        v.fadeIn()
    }

    /** v8.0: экран включился — снова гоним кадры. */
    fun wake() {
        view?.resume()
    }

    fun hide() {
        val v = view ?: return
        val remove: () -> Unit = {
            try {
                wm?.removeViewImmediate(v)
            } catch (_: Exception) {
            }
            if (view === v) view = null
        }
        // при погашенном экране анимировать нечего: убираем окно сразу
        if (com.jarvis.app.v8.PowerGate.screenOn) v.fadeOut(remove) else remove()
    }

    private class GlowView(ctx: Context) : View(ctx) {
        var mode: GlowMode = GlowMode.NOTIFY

        private val d = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rect = RectF()
        private val perim = Path()
        private val seg = Path()
        private val tmp = Path()
        private val pm = PathMeasure()
        private val pos = FloatArray(2)
        private val tan = FloatArray(2)
        private val matrix = Matrix()
        private val widths = FloatArray(3)
        private val rainbowAlphas = intArrayOf(40, 70, 110)
        private val cyberAlphas = intArrayOf(36, 66, 120)
        private val rgb = intArrayOf(0xFFFF2A55.toInt(), 0xFF00FF9C.toInt(), 0xFF2A7BFF.toInt())
        private val random = java.util.Random()
        private val spawnRandom = java.util.Random()

        // геометрия
        private var gw = 0f
        private var gh = 0f
        private var gThick = 0f
        private var len = 1f
        private var inset = 0f
        private var radius = -1f

        // шейдеры
        private var rainbowShader: SweepGradient? = null
        private var cyberShader: SweepGradient? = null

        // время и состояние кадра
        private var lastTs = 0L
        private var dt = 0.016f
        private var tp = 0f      // время анимации с учётом скорости
        private var tr = 0f      // реальное время
        private var queued = false
        private var leaving = false

        // параметры текущего кадра
        private var cw = 0f
        private var ch = 0f
        private var thick = 0f
        private var vPow = 1f
        private var speed = 1f
        private var voice = 0f
        private var pulse = 1f
        private var gk = 1f
        private val fb = FloatArray(EdgeVoice.BINS)

        // состояние стилей
        private val eqColors = IntArray(EQ_N) {
            Color.HSVToColor(floatArrayOf(185f + 140f * it / (EQ_N - 1f), 0.72f, 1f))
        }
        private val bStart = FloatArray(4)
        private val bLen = FloatArray(4)
        private val bBorn = FloatArray(4) { -99f }
        private val bLife = FloatArray(4)
        private val bSeed = LongArray(4)

        private var glitchSlot = -1
        private val gStart = FloatArray(8)
        private val gLen = FloatArray(8)
        private val gShift = FloatArray(8)
        private val gKind = IntArray(8)
        private var gCount = 0

        private val px = FloatArray(PARTS)
        private val py = FloatArray(PARTS)
        private val pvx = FloatArray(PARTS)
        private val pvy = FloatArray(PARTS)
        private val plife = FloatArray(PARTS)
        private val pcol = IntArray(PARTS)

        private val frame = Choreographer.FrameCallback { ts ->
            queued = false
            // v8.0: экран выключен — 0 FPS, цикл возобновит PowerGate по ACTION_SCREEN_ON
            if (!com.jarvis.app.v8.PowerGate.screenOn) return@FrameCallback
            val dts = if (lastTs == 0L) 0.016f else ((ts - lastTs) / 1_000_000_000f).coerceIn(0f, 0.1f)
            val eco = IslandPrefs.s("fps") == "eco30"
            if (!eco || dts >= 0.028f) {
                lastTs = ts
                dt = dts
                val sp = IslandPrefs.f("glowSpeed").coerceIn(0.2f, 4f)
                tp += dt * sp
                tr += dt
                invalidate()
            }
            schedule()
        }

        fun resume() = schedule()

        private fun schedule() {
            if (queued || !isAttachedToWindow || !com.jarvis.app.v8.PowerGate.screenOn) return
            queued = true
            Choreographer.getInstance().postFrameCallback(frame)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            schedule()
        }

        override fun onDetachedFromWindow() {
            Choreographer.getInstance().removeFrameCallback(frame)
            queued = false
            super.onDetachedFromWindow()
        }

        fun fadeIn() {
            leaving = false
            animate().cancel()
            animate().alpha(1f).setDuration(300).start()
        }

        fun fadeOut(done: () -> Unit) {
            if (leaving) return
            leaving = true
            animate().cancel()
            animate().alpha(0f).setDuration(400).withEndAction { if (leaving) done() }.start()
        }

        private fun cornerRadius(): Float {
            if (radius >= 0f) return radius
            var r = 28f * d
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    val c = rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)
                    if (c != null && c.radius > 0) r = c.radius.toFloat()
                } catch (_: Exception) {
                }
            }
            radius = r
            return r
        }

        // ---------- вспомогательные ----------

        private fun ensureGeometry(w: Float, h: Float) {
            val sizeChanged = w != gw || h != gh
            if (!sizeChanged && abs(thick - gThick) < 0.5f) return
            if (sizeChanged) {
                rainbowShader = null
                cyberShader = null
                radius = -1f
            }
            gw = w
            gh = h
            gThick = thick
            inset = thick * 1.3f + d
            val r = max(4f * d, cornerRadius() - inset)
            rect.set(inset, inset, w - inset, h - inset)
            perim.reset()
            perim.addRoundRect(rect, r, r, Path.Direction.CW)
            pm.setPath(perim, true)
            len = max(1f, pm.length)
        }

        private fun at(dist: Float) {
            var dd = dist % len
            if (dd < 0f) dd += len
            pm.getPosTan(dd, pos, tan)
        }

        private fun segment(start: Float, length: Float, out: Path) {
            out.reset()
            val l = length.coerceIn(1f, len - 1f)
            var s = start % len
            if (s < 0f) s += len
            if (s + l <= len) {
                pm.getSegment(s, s + l, out, true)
            } else {
                pm.getSegment(s, len, out, true)
                pm.getSegment(0f, s + l - len, out, false)
            }
        }

        private fun mix(a: Int, b: Int, t: Float): Int {
            val k = t.coerceIn(0f, 1f)
            val r = ((a shr 16 and 255) * (1f - k) + (b shr 16 and 255) * k).toInt()
            val g = ((a shr 8 and 255) * (1f - k) + (b shr 8 and 255) * k).toInt()
            val bl = ((a and 255) * (1f - k) + (b and 255) * k).toInt()
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        }

        private fun setCol(color: Int, alpha: Int, width: Float) {
            paint.shader = null
            paint.color = color
            paint.alpha = alpha.coerceIn(0, 255)
            paint.strokeWidth = width
        }

        /** Неоновая линия: три слоя мягкого свечения, цветная жила и белая раскалённая сердцевина. */
        private fun neon(canvas: Canvas, path: Path, color: Int, core: Float, a: Float = 1f) {
            if (a <= 0.01f) return
            setCol(color, (34 * a).toInt(), core * 4.4f * gk)
            canvas.drawPath(path, paint)
            setCol(color, (66 * a).toInt(), core * 2.8f * gk)
            canvas.drawPath(path, paint)
            setCol(color, (125 * a).toInt(), core * 1.7f)
            canvas.drawPath(path, paint)
            setCol(color, (255 * a).toInt(), core)
            canvas.drawPath(path, paint)
            setCol(mix(color, Color.WHITE, 0.65f), (210 * a).toInt(), core * 0.4f)
            canvas.drawPath(path, paint)
        }

        private fun updateVoice(call: Boolean) {
            if (call && IslandPrefs.b("glowVoiceReact")) {
                EdgeVoice.update(SystemClock.uptimeMillis(), EdgeLight.testing(), IslandPrefs.b("glowFallback"))
                voice = EdgeVoice.level
                for (i in fb.indices) fb[i] = EdgeVoice.bins[i]
            } else {
                // спокойное «дыхание», когда реакции на голос нет (SMS или выключено в настройках)
                voice = 0.28f + 0.14f * sin(tr * 3.1f)
                for (i in fb.indices) fb[i] = 0.32f + 0.3f * abs(sin(tr * (2f + i * 0.45f) + i))
            }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val call = mode == GlowMode.CALL
            thick = IslandPrefs.f("glowThick").coerceIn(1f, 10f) * d
            vPow = IslandPrefs.f("glowVoice").coerceIn(0f, 2.5f)
            speed = IslandPrefs.f("glowSpeed").coerceIn(0.2f, 4f)
            cw = w
            ch = h
            updateVoice(call)
            pulse = 1f + vPow * voice * 1.1f
            gk = 1f + vPow * voice * 1.8f
            ensureGeometry(w, h)
            if (!call) {
                // уведомление: без реакции на голос, ровное свечение
                pulse = 1f
                gk = 1f
            }
            when (IslandPrefs.s(if (call) "glowStyleCall" else "glowStyleNotify")) {
                "eq" -> drawEq(canvas)
                "lightning" -> drawLightning(canvas)
                "cyber" -> drawCyber(canvas)
                "plasma" -> drawPlasma(canvas)
                "glitch" -> drawGlitch(canvas)
                "heartbeat" -> drawHeartbeat(canvas)
                "comet" -> drawComet(canvas)
                else -> drawRainbow(canvas)
            }
        }

        // ---------- 1. Классическая радуга ----------

        private fun drawRainbow(canvas: Canvas) {
            val sh = rainbowShader ?: SweepGradient(cw / 2f, ch / 2f, RAINBOW, null).also { rainbowShader = it }
            matrix.setRotate(tp * 90f, cw / 2f, ch / 2f)
            sh.setLocalMatrix(matrix)
            paint.shader = sh
            widths[0] = thick * 4f * gk
            widths[1] = thick * 2.8f * gk
            widths[2] = thick * 1.6f * pulse
            for (i in 0..2) {
                paint.strokeWidth = widths[i]
                paint.alpha = rainbowAlphas[i]
                canvas.drawPath(perim, paint)
            }
            paint.strokeWidth = thick * pulse
            paint.alpha = 255
            canvas.drawPath(perim, paint)
            paint.shader = null
        }

        // ---------- 2. Кибер-неон ----------

        private fun drawCyber(canvas: Canvas) {
            val sh = cyberShader ?: SweepGradient(cw / 2f, ch / 2f, CYBER, null).also { cyberShader = it }
            matrix.setRotate(tp * 40f, cw / 2f, ch / 2f)
            sh.setLocalMatrix(matrix)
            paint.shader = sh
            widths[0] = thick * 4f * gk
            widths[1] = thick * 2.6f * gk
            widths[2] = thick * 1.5f * pulse
            for (i in 0..2) {
                paint.strokeWidth = widths[i]
                paint.alpha = cyberAlphas[i]
                canvas.drawPath(perim, paint)
            }
            paint.strokeWidth = thick * 0.9f * pulse
            paint.alpha = 255
            canvas.drawPath(perim, paint)
            paint.shader = null
            // бегущий блик
            segment(tp * 0.13f * len, len * (0.12f + 0.05f * voice), seg)
            neon(canvas, seg, 0xFFB8F4FF.toInt(), thick * 0.9f * pulse, 0.95f)
        }

        // ---------- 3. Жидкая плазма ----------

        private fun drawPlasma(canvas: Canvas) {
            setCol(0xFF8B5CF6.toInt(), 45, thick * 0.7f)
            canvas.drawPath(perim, paint)
            for (i in 0..4) {
                val start = (tp * (0.05f + 0.025f * i) + i * 0.2f) * len
                val breathe = 0.5f + 0.5f * sin(tp * 0.9f + i * 1.7f)
                val l = len * (0.09f + 0.08f * breathe + 0.05f * voice)
                val wob = sin(tp * 1.3f + i * 2.1f)
                val core = thick * (0.65f + 0.95f * wob * wob) * pulse
                segment(start, l, seg)
                neon(canvas, seg, PLASMA[i % PLASMA.size], core, 0.9f)
            }
        }

        // ---------- 4. Глитч / Матрица ----------

        private fun regenGlitch(slot: Int) {
            val rnd = random
            rnd.setSeed(slot * 7919L + 17L)
            gCount = (3 + voice * 4f * vPow.coerceAtMost(1.5f)).toInt().coerceIn(2, 8)
            for (i in 0 until gCount) {
                gStart[i] = rnd.nextFloat() * len
                gLen[i] = (30f + rnd.nextFloat() * 110f) * d
                gShift[i] = (rnd.nextFloat() - 0.5f) * 8f * d
                gKind[i] = rnd.nextInt(3)
            }
        }

        private fun drawGlitch(canvas: Canvas) {
            setCol(0xFF00E5FF.toInt(), 55, thick * 0.6f)
            canvas.drawPath(perim, paint)
            val slot = (tr * 12f * speed.coerceAtMost(2f)).toInt()
            if (slot != glitchSlot) {
                glitchSlot = slot
                regenGlitch(slot)
            }
            for (i in 0 until gCount) {
                segment(gStart[i], gLen[i], seg)
                at(gStart[i])
                val inx = -tan[1]
                val iny = tan[0]
                when (gKind[i]) {
                    0 -> {
                        canvas.save()
                        canvas.translate(inx * gShift[i], iny * gShift[i])
                        neon(canvas, seg, 0xFF00FFA3.toInt(), thick * 0.8f, 0.9f)
                        canvas.restore()
                    }
                    1 -> {
                        // цифровые штрихи, перпендикулярные краю
                        val n = max(3, (gLen[i] / (9f * d)).toInt())
                        setCol(0xFF00FFA3.toInt(), 230, thick * 0.55f)
                        for (k in 0..n) {
                            at(gStart[i] + gLen[i] * k / n)
                            val tx = -tan[1]
                            val ty = tan[0]
                            val l = (3f + ((k * 37 + i * 11) % 9)) * d * (1f + voice * vPow * 0.5f)
                            canvas.drawLine(pos[0], pos[1], pos[0] + tx * l, pos[1] + ty * l, paint)
                        }
                    }
                    else -> {
                        // RGB-расщепление сегмента
                        val s = 2.5f * d
                        for (c in 0..2) {
                            canvas.save()
                            canvas.translate(inx * s * (c - 1), iny * s * (c - 1))
                            setCol(rgb[c], 190, thick * 0.9f)
                            canvas.drawPath(seg, paint)
                            canvas.restore()
                        }
                    }
                }
            }
        }

        // ---------- 5. Двойной пульс (сердцебиение) ----------

        private fun bump(x: Float, c: Float, w: Float): Float {
            val z = (x - c) / w
            return exp(-z * z)
        }

        private fun drawHeartbeat(canvas: Canvas) {
            val cyc = (tp / 1.15f) % 1f
            var env = bump(cyc, 0.10f, 0.045f) + 0.75f * bump(cyc, 0.30f, 0.055f)
            if (mode == GlowMode.CALL) env = max(env, voice * vPow.coerceAtMost(1.5f) * 0.7f)
            env = env.coerceIn(0f, 1f)
            val color = mix(0xFFB5179E.toInt(), 0xFFFF3B6B.toInt(), env)
            setCol(0xFF7A1B5E.toInt(), 55, thick * 0.6f)
            canvas.drawPath(perim, paint)
            val save = gk
            gk = 0.7f + 1.9f * env
            neon(canvas, perim, color, thick * (0.55f + 1.5f * env), 0.35f + 0.65f * env)
            gk = save
        }

        // ---------- 6. Звёздный след ----------

        private fun spawnParticle(i: Int, hx: Float, hy: Float, inx: Float, iny: Float) {
            val r = spawnRandom
            px[i] = hx + (r.nextFloat() - 0.5f) * 4f * d
            py[i] = hy + (r.nextFloat() - 0.5f) * 4f * d
            val v = (14f + r.nextFloat() * 36f) * d
            pvx[i] = inx * v + (r.nextFloat() - 0.5f) * 20f * d
            pvy[i] = iny * v + (r.nextFloat() - 0.5f) * 20f * d
            plife[i] = 0.55f + r.nextFloat() * 0.7f
            pcol[i] = PARTICLE_COLORS[r.nextInt(PARTICLE_COLORS.size)]
        }

        private fun drawComet(canvas: Canvas) {
            setCol(0xFF3A2A8F.toInt(), 45, thick * 0.55f)
            canvas.drawPath(perim, paint)
            val head = tp * 0.16f * len
            val tail = len * 0.22f * (1f + voice * 0.5f)
            val n = 18
            for (k in n - 1 downTo 0) {
                val f = k / n.toFloat()
                segment(head - tail * (k + 1) / n, tail / n + 2f * d, seg)
                val a = Math.pow((1f - f).toDouble(), 1.6).toFloat()
                val col = mix(0xFFE9FBFF.toInt(), 0xFF7B3FF2.toInt(), f)
                val wd = thick * (1.35f - 0.95f * f) * pulse
                setCol(col, (60 * a).toInt(), wd * 3f)
                canvas.drawPath(seg, paint)
                setCol(col, (255 * a).toInt(), wd)
                canvas.drawPath(seg, paint)
            }
            at(head)
            val hx = pos[0]
            val hy = pos[1]
            val inx = -tan[1]
            val iny = tan[0]
            val hr = thick * 1.5f * pulse
            fill.color = 0xFF22D3EE.toInt()
            fill.alpha = 60
            canvas.drawCircle(hx, hy, hr * 2.6f * gk, fill)
            fill.color = 0xFFFFFFFF.toInt()
            fill.alpha = 255
            canvas.drawCircle(hx, hy, hr, fill)
            // частицы
            var toSpawn = (dt * (28f + 70f * voice) * speed.coerceAtMost(2f) + Math.random().toFloat()).toInt()
            for (i in 0 until PARTS) {
                if (plife[i] <= 0f) {
                    if (toSpawn > 0) {
                        spawnParticle(i, hx, hy, inx, iny)
                        toSpawn--
                    } else continue
                }
                plife[i] -= dt
                px[i] += pvx[i] * dt
                py[i] += pvy[i] * dt
                val a = (plife[i] / 1.1f).coerceIn(0f, 1f)
                fill.color = pcol[i]
                fill.alpha = (255 * a).toInt()
                canvas.drawCircle(px[i], py[i], (1f + 1.8f * a) * d, fill)
            }
        }

        // ---------- 7. Электро-разряды ----------

        private fun drawLightning(canvas: Canvas) {
            setCol(0xFF22D3EE.toInt(), 55, thick * 0.55f)
            canvas.drawPath(perim, paint)
            val rate = (1.4f + 6f * voice) * speed.coerceAtMost(2.5f)
            if (Math.random() < dt * rate) {
                var free = -1
                for (k in 0..3) if (tr - bBorn[k] > bLife[k]) {
                    free = k
                    break
                }
                if (free >= 0) {
                    val r = spawnRandom
                    bStart[free] = r.nextFloat() * len
                    bLen[free] = len * (0.08f + 0.18f * r.nextFloat())
                    bBorn[free] = tr
                    bLife[free] = 0.2f + 0.2f * r.nextFloat()
                    bSeed[free] = r.nextLong()
                }
            }
            for (k in 0..3) {
                val age = tr - bBorn[k]
                if (age < 0f || age > bLife[k]) continue
                val frac = 1f - age / bLife[k]
                val rnd = random
                rnd.setSeed(bSeed[k] + (tr * 18f).toLong())
                val steps = max(4, (bLen[k] / (14f * d)).toInt())
                val amp = (5f + 9f * voice * vPow.coerceAtMost(1.5f)) * d
                tmp.reset()
                for (s in 0..steps) {
                    at(bStart[k] + bLen[k] * s / steps)
                    val off = if (s == 0 || s == steps) 0f else (rnd.nextFloat() - 0.35f) * amp
                    val x = pos[0] + tan[1] * -off
                    val y = pos[1] + tan[0] * off
                    if (s == 0) tmp.moveTo(x, y) else tmp.lineTo(x, y)
                }
                neon(canvas, tmp, mix(0xFF22D3EE.toInt(), 0xFF8B5CF6.toInt(), rnd.nextFloat() * 0.5f), thick * 0.8f, frac)
            }
        }

        // ---------- 8. Голосовой эквалайзер ----------

        private fun drawEq(canvas: Canvas) {
            setCol(0xFF6D4BFF.toInt(), 60, thick * 0.55f)
            canvas.drawPath(perim, paint)
            val gR = cornerRadius()
            val y0 = inset + gR * 0.9f
            val y1 = ch - inset - gR * 0.9f
            if (y1 <= y0) return
            val shift = (tr * 5f * speed.coerceAtMost(2.5f)).toInt()
            val gain = 0.6f + 0.5f * vPow
            val maxLen = 16f * d + 34f * d * vPow.coerceAtMost(1.5f)
            paint.shader = null
            for (side in 0..1) {
                for (i in 0 until EQ_N) {
                    val y = y0 + (y1 - y0) * (i + 0.5f) / EQ_N
                    val k = if (side == 0) i else EQ_N - 1 - i
                    val bi = ((k * EdgeVoice.BINS) / EQ_N + shift).mod(EdgeVoice.BINS)
                    val shimmer = 0.82f + 0.18f * sin(tr * 9f + k * 0.9f + side)
                    val lv = ((fb[bi] * 0.75f + voice * 0.45f) * shimmer * gain).coerceIn(0f, 1f)
                    val l = thick * 0.8f + lv * maxLen
                    val x0 = if (side == 0) inset else cw - inset
                    val x1 = if (side == 0) inset + l else cw - inset - l
                    val col = eqColors[i]
                    setCol(col, 70, thick * 2.4f)
                    canvas.drawLine(x0, y, x1, y, paint)
                    setCol(col, (140 + 115 * lv).toInt(), thick * 1.1f)
                    canvas.drawLine(x0, y, x1, y, paint)
                }
            }
        }
    }

    private const val EQ_N = 24
    private const val PARTS = 40

    private val RAINBOW = intArrayOf(
        0xFF22D3EE.toInt(), 0xFF10E0A0.toInt(), 0xFF8B5CF6.toInt(),
        0xFFEC4899.toInt(), 0xFFFFB020.toInt(), 0xFF22D3EE.toInt()
    )
    private val CYBER = intArrayOf(
        0xFF22D3EE.toInt(), 0xFF8B5CF6.toInt(), 0xFFC026D3.toInt(),
        0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt()
    )
    private val PLASMA = intArrayOf(0xFFFF2D95.toInt(), 0xFF22D3EE.toInt(), 0xFF8B5CF6.toInt())
    private val PARTICLE_COLORS = intArrayOf(0xFFFFFFFF.toInt(), 0xFF22D3EE.toInt(), 0xFFFF7AD9.toInt(), 0xFFFFE08A.toInt())
}
