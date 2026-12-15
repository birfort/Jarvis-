package com.jarvis.app.bip

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Стеклянный кибер-шар Bip. Всё рисуется процедурно на Canvas: 5 скинов, 36 эмоций с уникальной формой глаз,
 * своим ободком и микро-анимацией (прыжки, дрожь, наклоны), моргание, слежение зрачками, наушники и качание под бит.
 */
class BipAvatarView(context: Context) : View(context) {
    enum class Rim { CALM, ALERT, READY, SPEAK }

    var skin: BipSkin = BipSkin.CYBER
        set(v) { field = v; invalidate() }
    var baseRim: Rim = Rim.CALM
    var voice: Float = 0f
    var speaking: Boolean = false
    var sleeping: Boolean = false
    var pocket: Boolean = false
        set(v) { field = v; invalidate() }
    /** Сторона, за которую спрятан шар: -1 слева, +1 справа. Видимый полукруг смотрит в противоположную сторону. */
    var pocketSide: Int = 1
    var beatSource: (() -> Float)? = null

    private var timed: BipEmotion = BipEmotion.NEUTRAL
    private var timedUntil = 0L
    private var timedStart = 0L
    private var running = false
    private val t0 = SystemClock.uptimeMillis()
    private var nextBlink = t0 + 2500
    private var blinkStart = -1000L
    private var hopStart = -1000L
    private var lookTx = 0f
    private var lookTy = 0f
    private var lookX = 0f
    private var lookY = 0f
    private var touching = false
    private var nextSaccade = t0 + 2000
    private var glitchAt = t0 + 1800
    private var hpTarget = 0f
    private var hp = 0f
    private var typingP = 0.5f
    private var typingAt = 0L

    // результат motion()
    private var mx = 0f
    private var my = 0f
    private var mrot = 0f
    private var msc = 1f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val rect = RectF()

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            invalidate()
            postDelayed(this, 22)
        }
    }

    // ------------------------------------------------------------ управление

    fun setActive(on: Boolean) {
        if (on == running) return
        running = on
        if (on && isAttachedToWindow) post(tick) else invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (running) post(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    fun react(e: BipEmotion, ms: Long) {
        timed = e
        val now = SystemClock.uptimeMillis()
        timedStart = now
        timedUntil = now + ms
        invalidate()
    }

    /** Слабая реакция: не перебивает уже идущую сильную эмоцию (кроме TYPING_WATCH). */
    fun reactWeak(e: BipEmotion, ms: Long) {
        val now = SystemClock.uptimeMillis()
        if (now < timedUntil && timed != e && timed != BipEmotion.TYPING_WATCH) return
        if (now < timedUntil && timed == e) {
            timedUntil = now + ms
            return
        }
        react(e, ms)
    }

    fun currentEmotion(): BipEmotion = emotion(SystemClock.uptimeMillis())

    fun hop() {
        hopStart = SystemClock.uptimeMillis()
    }

    fun setHeadphones(on: Boolean) {
        hpTarget = if (on) 1f else 0f
    }

    /** Позиция курсора в набираемом тексте 0..1: зрачки бегут за ней. */
    fun setTypingProgress(p: Float) {
        typingP = p.coerceIn(0f, 1f)
        typingAt = SystemClock.uptimeMillis()
    }

    /** Взгляд в нормализованных координатах -1..1. */
    fun gazeAt(nx: Float, ny: Float, touch: Boolean = true) {
        lookTx = nx.coerceIn(-1f, 1f)
        lookTy = ny.coerceIn(-1f, 1f)
        touching = touch
    }

    fun releaseGaze() {
        touching = false
    }

    private fun emotion(now: Long): BipEmotion = when {
        pocket -> BipEmotion.GHOST
        now < timedUntil -> timed
        sleeping -> BipEmotion.SLEEPY
        else -> BipEmotion.NEUTRAL
    }

    // ------------------------------------------------------------ палитра

    private fun accent(): Int = when (skin) {
        BipSkin.CYBER -> 0xFF8B5CF6.toInt()
        BipSkin.PIXEL -> 0xFF39FF88.toInt()
        BipSkin.CLASSIC -> 0xFFFF5C8A.toInt()
        BipSkin.GLITCH -> 0xFFFF1744.toInt()
        BipSkin.GHOST -> 0xFFBFD7FF.toInt()
    }

    private fun accentEye(): Int = if (skin == BipSkin.CYBER) 0xFFB197FC.toInt() else accent()

    private fun rimColor(emo: BipEmotion, t: Float): Int {
        if (speaking) return 0xFFB388FF.toInt()
        if (baseRim == Rim.ALERT) return lerp(0xFFFF3B30.toInt(), 0xFFFFB300.toInt(), 0.5f + 0.5f * sin(t * 7f))
        if (baseRim == Rim.READY) return lerp(0xFF34D399.toInt(), 0xFF86EFAC.toInt(), 0.5f + 0.5f * sin(t * 3f))
        return when (emo.group) {
            BipGroup.LOVE -> lerp(0xFFFF4DA6.toInt(), 0xFFA78BFA.toInt(), 0.5f + 0.5f * sin(t * 3f))
            BipGroup.SAD -> lerp(0xFF3E5C8F.toInt(), 0xFF5B7DB1.toInt(), 0.5f + 0.5f * sin(t * 1.5f))
            BipGroup.WATCH -> if (emo == BipEmotion.FACEPALM) lerp(0xFFFF3B30.toInt(), 0xFFB71C1C.toInt(), 0.5f + 0.5f * sin(t * 6f))
            else lerp(0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt(), 0.5f + 0.5f * sin(t * 2.2f))
            BipGroup.ANGER -> when (emo) {
                BipEmotion.JEALOUS -> lerp(0xFF8B1A3A.toInt(), 0xFFC2185B.toInt(), 0.5f + 0.5f * sin(t * 4f))
                BipEmotion.GLITCH -> lerp(0xFF00E5FF.toInt(), 0xFFFF2BD6.toInt(), if (Random.nextInt(6) == 0) 1f else 0f)
                else -> lerp(0xFFFF3B30.toInt(), 0xFFFFB300.toInt(), 0.5f + 0.5f * sin(t * if (emo == BipEmotion.RAGE) 14f else 8f))
            }
            BipGroup.JOY -> if (emo == BipEmotion.HYPE) Color.HSVToColor(floatArrayOf((t * 120f) % 360f, 0.75f, 1f))
            else lerp(0xFF34D399.toInt(), 0xFFA7F3D0.toInt(), 0.5f + 0.5f * sin(t * 3f))
            else -> accent()
        }
    }

    private fun lerp(a: Int, b: Int, f: Float): Int {
        val k = f.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * k).roundToInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * k).roundToInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).roundToInt()
        )
    }

    private fun withAlpha(c: Int, a: Float) = Color.argb((a.coerceIn(0f, 1f) * 255).roundToInt(), Color.red(c), Color.green(c), Color.blue(c))

    // ------------------------------------------------------------ микро-анимация

    private fun motion(emo: BipEmotion, t: Float, since: Float, r: Float, beat: Float) {
        mx = 0f; my = 0f; mrot = 0f; msc = 1f
        when (emo) {
            BipEmotion.LOVE_HEARTS -> msc = 1f + 0.05f * sin(t * 8f)
            BipEmotion.BLUSH -> my = sin(t * 2f) * r * 0.02f
            BipEmotion.KISS -> mrot = sin(t * 3f) * 6f
            BipEmotion.ADORE -> msc = 1.04f + 0.02f * sin(t * 6f)
            BipEmotion.CUDDLE -> mrot = sin(t * 2f) * 5f
            BipEmotion.MISS_YOU -> mx = sin(t * 1.2f) * r * 0.03f
            BipEmotion.SAD -> my = r * 0.03f
            BipEmotion.CRYING -> mx = sin(t * 34f) * r * 0.014f
            BipEmotion.HEARTBROKEN -> my = r * 0.03f + sin(t * 1.5f) * r * 0.01f
            BipEmotion.POUT -> mrot = -3f
            BipEmotion.LONELY -> { msc = 0.82f; mx = sin(t * 1.1f) * r * 0.02f }
            BipEmotion.EXHAUSTED -> my = r * 0.05f + sin(t * 1.1f) * r * 0.03f
            BipEmotion.PEEKING -> mrot = 8f
            BipEmotion.HESITATE -> mx = sin(t * 22f) * r * 0.012f
            BipEmotion.INTRIGUED -> { mrot = 6f; msc = 1.04f }
            BipEmotion.FACEPALM -> { my = r * 0.05f; mrot = 8f }
            BipEmotion.ANGRY -> mx = sin(t * 28f) * r * 0.01f
            BipEmotion.RAGE -> { mx = sin(t * 46f) * r * 0.035f; my = cos(t * 39f) * r * 0.015f }
            BipEmotion.JEALOUS -> mrot = -4f
            BipEmotion.TOXIC_ALERT -> my = -abs(sin(t * 10f)) * r * 0.14f
            BipEmotion.GLITCH -> if (Random.nextInt(4) == 0) mx = (Random.nextFloat() - 0.5f) * r * 0.12f
            BipEmotion.HAPPY -> my = -abs(sin(t * 6f)) * r * 0.05f
            BipEmotion.LAUGH -> my = -abs(sin(t * 14f)) * r * 0.12f
            BipEmotion.HYPE -> { my = -abs(sin(t * 9f)) * r * 0.1f; msc = 1f + 0.04f * sin(t * 18f) }
            BipEmotion.SMUG -> mrot = -4f
            BipEmotion.WINK -> mrot = 5f
            BipEmotion.SHOCK -> msc = 1f + 0.16f * exp(-4f * since) * cos(since * 22f)
            BipEmotion.CONFUSED -> mrot = sin(t * 3f) * 6f
            BipEmotion.DIZZY -> mrot = sin(t * 9f) * 10f
            BipEmotion.VIBE_MUSIC -> {
                val b = if (beat > 0f) beat else 0.35f * (0.5f + 0.5f * sin(t * 12.4f))
                msc = 1f + 0.07f * b
                mrot = sin(t * 6.2f) * 7f
                my = -b * r * 0.06f
            }
            BipEmotion.SLEEPY -> my = sin(t * 1.4f) * r * 0.02f
            else -> {}
        }
    }

    // ------------------------------------------------------------ отрисовка

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val t = (now - t0) / 1000f
        val w = width.toFloat()
        val h = height.toFloat()
        val r = min(w, h) * 0.5f * 0.84f
        val cx = w / 2f
        val cy = h / 2f
        val emo = emotion(now)
        val since = if (now < timedUntil && !pocket) (now - timedStart) / 1000f else t

        if (blinkStart < 0 && now >= nextBlink) {
            blinkStart = now
            nextBlink = now + Random.nextLong(3000, 5000)
        }
        val bp = now - blinkStart
        val blink = if (blinkStart >= 0 && bp in 0..140) sin(PI.toFloat() * bp / 140f) else 0f
        if (blinkStart >= 0 && bp > 140) blinkStart = -1000L

        if (!touching && now >= nextSaccade) {
            lookTx = Random.nextFloat() * 1.2f - 0.6f
            lookTy = Random.nextFloat() * 0.6f - 0.3f
            nextSaccade = now + Random.nextLong(1500, 4200)
        }
        lookX += (lookTx - lookX) * 0.22f
        lookY += (lookTy - lookY) * 0.22f
        val wantHp = max(hpTarget, if (emo == BipEmotion.VIBE_MUSIC) 1f else 0f)
        hp += (wantHp - hp) * 0.18f

        val beat = if (pocket) 0f else (beatSource?.invoke() ?: 0f)
        motion(emo, t, since, r, beat)
        var dy = my
        var sc = msc
        var rot = mrot
        val hopP = (now - hopStart) / 420f
        if (hopP in 0f..1f) dy -= sin(PI.toFloat() * hopP) * r * 0.28f
        if (beat > 0f && emo != BipEmotion.VIBE_MUSIC) {
            sc += 0.07f * beat
            rot += sin(t * 7f) * 6f * beat
            dy -= beat * r * 0.05f
        }

        val ghost = emo == BipEmotion.GHOST
        if (ghost) canvas.saveLayerAlpha(0f, 0f, w, h, 150)
        canvas.save()
        canvas.translate(mx, dy)
        canvas.scale(sc, sc, cx, cy)
        canvas.rotate(rot, cx, cy)

        drawBody(canvas, cx, cy, r, now)
        drawRim(canvas, cx, cy, r, t, emo)
        drawEyes(canvas, cx, cy, r, t, since, emo, blink)
        if (hp > 0.02f) drawHeadphones(canvas, cx, cy, r)
        if (emo == BipEmotion.SLEEPY) drawZzz(canvas, cx, cy, r, t)
        canvas.restore()
        if (ghost) canvas.restore()
    }

    private fun drawBody(c: Canvas, cx: Float, cy: Float, r: Float, now: Long) {
        when (skin) {
            BipSkin.CYBER -> {
                fill.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.5f, intArrayOf(0xF03A2C5C.toInt(), 0xF00B0818.toInt()), null, Shader.TileMode.CLAMP)
                c.drawCircle(cx, cy, r, fill)
                fill.shader = null
                stroke.strokeWidth = r * 0.07f
                stroke.color = withAlpha(Color.WHITE, 0.18f)
                rect.set(cx - r * 0.82f, cy - r * 0.82f, cx + r * 0.82f, cy + r * 0.82f)
                c.drawArc(rect, 200f, 70f, false, stroke)
            }
            BipSkin.PIXEL -> {
                fill.color = 0xF0120F22.toInt()
                c.drawCircle(cx, cy, r, fill)
                fill.color = withAlpha(Color.WHITE, 0.16f)
                val u = r * 0.08f
                c.drawRect(cx - r * 0.62f, cy - r * 0.72f, cx - r * 0.62f + u * 2, cy - r * 0.72f + u, fill)
                c.drawRect(cx - r * 0.72f, cy - r * 0.62f, cx - r * 0.72f + u, cy - r * 0.62f + u * 2, fill)
            }
            BipSkin.CLASSIC -> {
                fill.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.4f, r * 1.4f, intArrayOf(0xFFFFF6E9.toInt(), 0xFFCDB8F0.toInt()), null, Shader.TileMode.CLAMP)
                c.drawCircle(cx, cy, r, fill)
                fill.shader = null
                stroke.strokeWidth = r * 0.08f
                stroke.color = 0xFF1B1330.toInt()
                c.drawCircle(cx, cy, r - stroke.strokeWidth / 2f, stroke)
            }
            BipSkin.GLITCH -> {
                fill.shader = RadialGradient(cx - r * 0.2f, cy - r * 0.3f, r * 1.4f, intArrayOf(0xFF3A0010.toInt(), 0xFF080004.toInt()), null, Shader.TileMode.CLAMP)
                c.drawCircle(cx, cy, r, fill)
                fill.shader = null
                stroke.strokeWidth = 1f
                stroke.color = withAlpha(Color.BLACK, 0.35f)
                var y = cy - r
                while (y < cy + r) {
                    c.drawLine(cx - r, y, cx + r, y, stroke)
                    y += r * 0.12f
                }
                if (now >= glitchAt) {
                    if (now - glitchAt > 130) glitchAt = now + Random.nextLong(1400, 3200)
                    else {
                        val gy = cy - r * 0.6f + Random.nextFloat() * r * 1.2f
                        val shift = (Random.nextFloat() - 0.5f) * r * 0.3f
                        fill.color = withAlpha(0xFFFF1744.toInt(), 0.55f)
                        c.drawRect(cx - r * 0.9f + shift, gy, cx + r * 0.9f + shift, gy + r * 0.07f, fill)
                        fill.color = withAlpha(0xFF00E5FF.toInt(), 0.35f)
                        c.drawRect(cx - r * 0.9f - shift, gy + r * 0.09f, cx + r * 0.9f - shift, gy + r * 0.13f, fill)
                    }
                }
            }
            BipSkin.GHOST -> {
                fill.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.35f, r * 1.3f, intArrayOf(0x55FFFFFF, 0x14FFFFFF), null, Shader.TileMode.CLAMP)
                c.drawCircle(cx, cy, r, fill)
                fill.shader = null
                stroke.strokeWidth = 1.5f
                stroke.color = withAlpha(Color.WHITE, 0.35f)
                c.drawCircle(cx, cy, r - 1f, stroke)
            }
        }
    }

    private fun drawRim(c: Canvas, cx: Float, cy: Float, r: Float, t: Float, emo: BipEmotion) {
        val col = rimColor(emo, t)
        val fast = emo == BipEmotion.RAGE || emo == BipEmotion.TOXIC_ALERT || baseRim == Rim.ALERT
        val pulse = if (fast) 0.7f + 0.3f * sin(t * 9f) else if (emo.group == BipGroup.SAD) 0.75f else 1f
        val glow = if (skin == BipSkin.GHOST) 0.5f else 1f
        for (i in 3 downTo 1) {
            stroke.color = withAlpha(col, 0.10f * pulse * glow * (4 - i))
            stroke.strokeWidth = r * 0.07f + i * r * 0.07f
            c.drawCircle(cx, cy, r, stroke)
        }
        stroke.color = withAlpha(col, 0.95f * pulse)
        stroke.strokeWidth = r * (if (skin == BipSkin.GHOST) 0.035f else 0.06f)
        if (speaking) {
            path.reset()
            val amp = voice.coerceIn(0f, 1f) * r * 0.14f + r * 0.01f
            var a = 0f
            while (a <= 2f * PI.toFloat() + 0.1f) {
                val rr = r + amp * sin(a * 7f + t * 9f) * sin(a * 3f - t * 4f)
                val x = cx + rr * cos(a)
                val y = cy + rr * sin(a)
                if (a == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                a += 0.09f
            }
            path.close()
            c.drawPath(path, stroke)
        } else {
            c.drawCircle(cx, cy, r, stroke)
        }
    }

    private fun drawHeadphones(c: Canvas, cx: Float, cy: Float, r: Float) {
        val col = accent()
        c.save()
        c.translate(0f, -(1f - hp.coerceAtMost(1f)) * r * 0.7f)
        c.scale(hp, hp, cx, cy - r * 0.2f)
        stroke.color = col
        stroke.strokeWidth = r * 0.09f
        rect.set(cx - r * 1.04f, cy - r * 1.14f, cx + r * 1.04f, cy + r * 0.94f)
        c.drawArc(rect, 198f, 144f, false, stroke)
        for (side in intArrayOf(-1, 1)) {
            val ang = Math.toRadians(if (side < 0) 190.0 else 350.0)
            val ex = cx + (r * 1.02f) * cos(ang).toFloat()
            val ey = cy + (r * 1.02f) * sin(ang).toFloat()
            fill.color = 0xFF16112B.toInt()
            rect.set(ex - r * 0.15f, ey - r * 0.28f, ex + r * 0.15f, ey + r * 0.28f)
            c.drawRoundRect(rect, r * 0.12f, r * 0.12f, fill)
            stroke.strokeWidth = r * 0.05f
            c.drawRoundRect(rect, r * 0.12f, r * 0.12f, stroke)
        }
        c.restore()
    }

    private fun drawZzz(c: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        text.color = withAlpha(Color.WHITE, 0.75f)
        for (i in 0 until 3) {
            val p = ((t * 0.5f + i * 0.33f) % 1f)
            text.textSize = r * (0.22f + 0.12f * i)
            text.alpha = ((1f - p) * 200).roundToInt()
            c.drawText("z", cx + r * (0.55f + 0.2f * i) + sin(t * 2 + i) * r * 0.05f, cy - r * (0.35f + p * 0.7f), text)
        }
    }

    // ------------------------------------------------------------ формы

    private fun heart(cx: Float, cy: Float, s: Float) {
        path.reset()
        path.moveTo(cx, cy + s * 0.9f)
        path.cubicTo(cx - s * 1.5f, cy - s * 0.1f, cx - s * 0.9f, cy - s * 1.2f, cx, cy - s * 0.4f)
        path.cubicTo(cx + s * 0.9f, cy - s * 1.2f, cx + s * 1.5f, cy - s * 0.1f, cx, cy + s * 0.9f)
        path.close()
    }

    private fun star(cx: Float, cy: Float, ro: Float, rot: Float) {
        path.reset()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) ro else ro * 0.42f
            val a = rot + i * PI.toFloat() / 5f - PI.toFloat() / 2f
            val x = cx + rr * cos(a)
            val y = cy + rr * sin(a)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    private fun drop(cx: Float, cy: Float, s: Float) {
        path.reset()
        path.moveTo(cx, cy - s)
        path.cubicTo(cx + s * 0.9f, cy + s * 0.2f, cx + s * 0.6f, cy + s, cx, cy + s)
        path.cubicTo(cx - s * 0.6f, cy + s, cx - s * 0.9f, cy + s * 0.2f, cx, cy - s)
        path.close()
    }

    private fun flame(cx: Float, cy: Float, s: Float) {
        path.reset()
        path.moveTo(cx, cy - s * 1.2f)
        path.quadTo(cx + s * 0.9f, cy - s * 0.1f, cx + s * 0.3f, cy + s * 0.8f)
        path.quadTo(cx, cy + s * 0.4f, cx - s * 0.3f, cy + s * 0.8f)
        path.quadTo(cx - s * 0.9f, cy - s * 0.1f, cx, cy - s * 1.2f)
        path.close()
    }

    private fun arcUp(c: Canvas, ex: Float, ey: Float, ew: Float, eh: Float, col: Int, w: Float) {
        stroke.color = col
        stroke.strokeWidth = w
        rect.set(ex - ew, ey - eh * 0.3f, ex + ew, ey + eh * 1.0f)
        c.drawArc(rect, 200f, 140f, false, stroke)
    }

    private fun arcDown(c: Canvas, ex: Float, ey: Float, ew: Float, eh: Float, col: Int, w: Float) {
        stroke.color = col
        stroke.strokeWidth = w
        rect.set(ex - ew, ey - eh * 0.9f, ex + ew, ey + eh * 0.3f)
        c.drawArc(rect, 20f, 140f, false, stroke)
    }

    private fun brow(c: Canvas, ex: Float, ey: Float, ew: Float, eh: Float, side: Int, tilt: Float, lift: Float, col: Int, w: Float) {
        val innerX = ex - side * ew
        val outerX = ex + side * ew
        val base = ey - eh * 1.2f - lift
        stroke.color = col
        stroke.strokeWidth = w
        c.drawLine(innerX, base - tilt * eh * 0.5f, outerX, base + tilt * eh * 0.5f, stroke)
    }

    // ------------------------------------------------------------ глаза

    private fun drawEyes(c: Canvas, cx: Float, cy: Float, r: Float, t: Float, since: Float, emo: BipEmotion, blink: Float) {
        val ew = r * 0.21f
        val eh = r * 0.27f
        val open0 = 1f - blink
        val y = cy - r * 0.02f
        val dirIn = if (pocket) -pocketSide.toFloat() else 1f

        if (emo == BipEmotion.GHOST && pocket) {
            // один прищуренный полупрозрачный глаз на видимой части шара
            val ex = cx - pocketSide * r * 0.74f
            stroke.color = withAlpha(accent(), 0.9f)
            stroke.strokeWidth = r * 0.07f
            rect.set(ex - ew * 0.9f, cy - eh * 0.5f, ex + ew * 0.9f, cy + eh * 0.5f)
            c.drawArc(rect, 20f, 140f, false, stroke)
            return
        }

        // взгляд для эмоций с особым зрением
        var gx = lookX
        var gy = lookY
        when (emo) {
            BipEmotion.TYPING_WATCH -> {
                val fresh = SystemClock.uptimeMillis() - typingAt < 1200
                gx = if (fresh) typingP * 1.8f - 0.9f else sin(t * 3.2f) * 0.9f
                gy = 0.35f
            }
            BipEmotion.HESITATE -> {
                gx = if (((SystemClock.uptimeMillis() / 170) % 2L) == 0L) -0.85f else 0.85f
                gy = sin(t * 9f) * 0.2f
            }
            BipEmotion.MISS_YOU -> { gx = 0.85f * dirIn; gy = 0.2f }
            BipEmotion.JEALOUS -> { gx = 0.9f * dirIn; gy = 0.1f }
            BipEmotion.LONELY -> { gx = lookX * 0.3f; gy = 0.8f }
            BipEmotion.POUT -> { gx = 0.6f * dirIn; gy = 0.55f }
            BipEmotion.PEEKING -> { gx = 0.9f * dirIn; gy = -0.1f }
            BipEmotion.SMUG -> { gx = 0.6f * dirIn; gy = 0f }
            BipEmotion.SUS -> { gx = 0.5f * dirIn; gy = 0f }
            else -> {}
        }
        val lx = gx * r * 0.09f
        val ly = gy * r * 0.07f
        val shiftX = if (emo == BipEmotion.PEEKING) dirIn * r * 0.12f else 0f
        val exL = cx - r * 0.37f + lx + shiftX
        val exR = cx + r * 0.37f + lx + shiftX
        val ey = y + ly

        when (emo) {
            BipEmotion.NEUTRAL -> {
                skinEye(c, exL, ey, ew, eh * open0.coerceAtLeast(0.04f), r, -1, open0, accentEye(), gx, gy)
                skinEye(c, exR, ey, ew, eh * open0.coerceAtLeast(0.04f), r, 1, open0, accentEye(), gx, gy)
            }
            BipEmotion.CHARGING -> {
                val flick = if (((t * 14f).toInt() % 3) == 0) 0.6f else 1f
                for (ex in floatArrayOf(exL, exR)) {
                    fill.color = withAlpha(0xFFFFE14D.toInt(), flick)
                    val s = max(ew, eh) * 1.1f
                    path.reset()
                    path.moveTo(ex + s * 0.15f, ey - s)
                    path.lineTo(ex - s * 0.55f, ey + s * 0.1f)
                    path.lineTo(ex - s * 0.05f, ey + s * 0.1f)
                    path.lineTo(ex - s * 0.25f, ey + s)
                    path.lineTo(ex + s * 0.6f, ey - s * 0.25f)
                    path.lineTo(ex + s * 0.1f, ey - s * 0.25f)
                    path.close()
                    c.drawPath(path, fill)
                }
            }

            // ---------- любовные ----------
            BipEmotion.LOVE_HEARTS -> for (ex in floatArrayOf(exL, exR)) {
                fill.color = 0xFFFF4DA6.toInt()
                heart(ex, ey, ew * (0.95f + 0.12f * sin(t * 8f)))
                c.drawPath(path, fill)
                fill.color = withAlpha(Color.WHITE, 0.7f)
                c.drawCircle(ex - ew * 0.35f, ey - ew * 0.35f, ew * 0.14f, fill)
            }
            BipEmotion.BLUSH -> {
                for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                    skinEye(c, ex, ey, ew, eh * 0.38f, r, if (i == 0) -1 else 1, 0.38f, 0xFFFFB3D9.toInt(), gx, gy)
                    fill.color = withAlpha(0xFFFF4DA6.toInt(), 0.35f + 0.2f * sin(t * 4f))
                    rect.set(ex - ew * 1.1f, ey + eh * 1.05f, ex + ew * 1.1f, ey + eh * 1.75f)
                    c.drawOval(rect, fill)
                }
            }
            BipEmotion.KISS -> {
                skinEye(c, exL, ey, ew, eh * open0.coerceAtLeast(0.04f), r, -1, open0, accentEye(), gx, gy)
                arcUp(c, exR, ey, ew, eh, 0xFFFF8CC6.toInt(), r * 0.08f)
                val p = (since * 0.8f) % 1f
                fill.color = withAlpha(0xFFFF4DA6.toInt(), 1f - p)
                heart(cx + r * 0.1f + p * r * 0.6f, cy + r * 0.55f - p * r * 0.95f, r * 0.13f * (1f - p * 0.4f))
                c.drawPath(path, fill)
            }
            BipEmotion.ADORE -> for (ex in floatArrayOf(exL, exR)) {
                val gl = 0.8f + 0.2f * sin(t * 6f)
                fill.color = withAlpha(0xFFFFC2E2.toInt(), 0.18f)
                rect.set(ex - ew * 1.7f, ey - eh * 1.6f, ex + ew * 1.7f, ey + eh * 1.6f)
                c.drawOval(rect, fill)
                fill.color = 0xFFFF8CC6.toInt()
                rect.set(ex - ew * 1.35f, ey - eh * 1.35f, ex + ew * 1.35f, ey + eh * 1.35f)
                c.drawOval(rect, fill)
                fill.color = withAlpha(Color.WHITE, gl)
                c.drawCircle(ex - ew * 0.5f, ey - eh * 0.55f, ew * 0.36f, fill)
                c.drawCircle(ex + ew * 0.45f, ey + eh * 0.45f, ew * 0.18f, fill)
            }
            BipEmotion.CUDDLE -> {
                arcUp(c, exL, ey, ew, eh, 0xFFFF8CC6.toInt(), r * 0.095f)
                arcUp(c, exR, ey, ew, eh, 0xFFFF8CC6.toInt(), r * 0.095f)
            }
            BipEmotion.MISS_YOU -> {
                skinEye(c, exL, ey, ew, eh * 0.8f * open0.coerceAtLeast(0.04f), r, -1, open0 * 0.8f, 0xFFE0B3FF.toInt(), gx, gy)
                skinEye(c, exR, ey, ew, eh * 0.8f * open0.coerceAtLeast(0.04f), r, 1, open0 * 0.8f, 0xFFE0B3FF.toInt(), gx, gy)
                brow(c, exL, ey, ew, eh, -1, 0.9f, 0f, 0xFFE0B3FF.toInt(), r * 0.04f)
                brow(c, exR, ey, ew, eh, 1, 0.9f, 0f, 0xFFE0B3FF.toInt(), r * 0.04f)
                val p = (t * 0.4f) % 1f
                stroke.color = withAlpha(0xFFFF4DA6.toInt(), 1f - p)
                stroke.strokeWidth = r * 0.03f
                heart(cx + r * 0.62f, cy - r * 0.55f - p * r * 0.2f, r * 0.1f)
                c.drawPath(path, stroke)
            }

            // ---------- грустные ----------
            BipEmotion.SAD -> sadEyes(c, exL, exR, ey, ew, eh, r, open0, gx, gy, 0f, false)
            BipEmotion.CRYING -> sadEyes(c, exL, exR, ey, ew, eh, r, open0, gx, gy, since, true)
            BipEmotion.HEARTBROKEN -> for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                val s = ew * 1.0f
                fill.color = 0xFF6F8FC4.toInt()
                heart(ex, ey, s)
                c.drawPath(path, fill)
                stroke.color = 0xFF0B0818.toInt()
                stroke.strokeWidth = r * 0.035f
                path.reset()
                path.moveTo(ex - s * 0.1f, ey - s * 0.9f)
                path.lineTo(ex + s * 0.25f, ey - s * 0.3f)
                path.lineTo(ex - s * 0.2f, ey + s * 0.05f)
                path.lineTo(ex + s * 0.15f, ey + s * 0.9f)
                c.drawPath(path, stroke)
                if (i == 1 && since > 0f) {
                    fill.color = withAlpha(0xFF9DB7E5.toInt(), 0.8f)
                    drop(ex + s * 0.7f, ey + s * 1.2f + (since * 0.5f % 1f) * r * 0.25f, r * 0.04f)
                    c.drawPath(path, fill)
                }
            }
            BipEmotion.POUT -> {
                for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                    val side = if (i == 0) -1 else 1
                    skinEye(c, ex, ey, ew, eh * 0.5f * open0.coerceAtLeast(0.04f), r, side, 0.5f * open0, 0xFF8FA8D8.toInt(), gx, gy)
                    brow(c, ex, ey, ew, eh, side, -0.8f, -eh * 0.1f, 0xFF8FA8D8.toInt(), r * 0.05f)
                }
            }
            BipEmotion.LONELY -> {
                skinEye(c, exL, ey, ew * 0.78f, eh * 0.78f * open0.coerceAtLeast(0.04f), r, -1, open0, 0xFF7F9BCB.toInt(), gx, gy)
                skinEye(c, exR, ey, ew * 0.78f, eh * 0.78f * open0.coerceAtLeast(0.04f), r, 1, open0, 0xFF7F9BCB.toInt(), gx, gy)
            }
            BipEmotion.EXHAUSTED -> for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                val side = if (i == 0) -1 else 1
                skinEye(c, ex, ey, ew, eh * 0.32f, r, side, 0.32f, 0xFF8FA8D8.toInt(), gx, gy)
                stroke.color = withAlpha(0xFF2A2F55.toInt(), 0.9f)
                stroke.strokeWidth = r * 0.04f
                rect.set(ex - ew, ey + eh * 0.2f, ex + ew, ey + eh * 1.3f)
                c.drawArc(rect, 30f, 120f, false, stroke)
            }

            // ---------- наблюдение ----------
            BipEmotion.PEEKING -> {
                skinEye(c, exL, ey, ew * 1.15f, eh * 1.15f * open0.coerceAtLeast(0.04f), r, -1, open0, 0xFF22D3EE.toInt(), gx, gy)
                skinEye(c, exR, ey, ew * 1.15f, eh * 1.15f * open0.coerceAtLeast(0.04f), r, 1, open0, 0xFF22D3EE.toInt(), gx, gy)
            }
            BipEmotion.TYPING_WATCH -> {
                skinEye(c, exL, ey, ew, eh * 0.9f * open0.coerceAtLeast(0.04f), r, -1, open0, 0xFF67E8F9.toInt(), gx, gy)
                skinEye(c, exR, ey, ew, eh * 0.9f * open0.coerceAtLeast(0.04f), r, 1, open0, 0xFF67E8F9.toInt(), gx, gy)
            }
            BipEmotion.HESITATE -> {
                skinEye(c, exL, ey, ew, eh * open0.coerceAtLeast(0.04f), r, -1, open0, accentEye(), gx, gy)
                skinEye(c, exR, ey, ew, eh * open0.coerceAtLeast(0.04f), r, 1, open0, accentEye(), gx, gy)
                val p = (since * 0.7f) % 1f
                fill.color = withAlpha(0xFF7FE7FF.toInt(), 0.9f - p * 0.5f)
                drop(cx + r * 0.62f, cy - r * 0.6f + p * r * 0.4f, r * 0.07f)
                c.drawPath(path, fill)
            }
            BipEmotion.INTRIGUED -> {
                skinEye(c, exL, ey, ew, eh * 0.55f, r, -1, 0.55f, accentEye(), gx, gy)
                skinEye(c, exR, ey - eh * 0.25f, ew * 1.2f, eh * 1.25f * open0.coerceAtLeast(0.04f), r, 1, open0, 0xFF67E8F9.toInt(), gx, gy)
                brow(c, exR, ey - eh * 0.25f, ew, eh * 1.2f, 1, 0.1f, eh * 0.35f, 0xFF67E8F9.toInt(), r * 0.045f)
            }
            BipEmotion.SCANNING -> {
                skinEye(c, exL, ey, ew, eh * open0.coerceAtLeast(0.04f), r, -1, open0, 0xFF22D3EE.toInt(), gx, gy)
                skinEye(c, exR, ey, ew, eh * open0.coerceAtLeast(0.04f), r, 1, open0, 0xFF22D3EE.toInt(), gx, gy)
                val ly2 = ey + sin(since * 6f) * eh * 1.4f
                for (i in 3 downTo 1) {
                    stroke.color = withAlpha(0xFF22D3EE.toInt(), 0.12f * (4 - i))
                    stroke.strokeWidth = r * 0.02f + i * r * 0.025f
                    c.drawLine(cx - r * 0.78f, ly2, cx + r * 0.78f, ly2, stroke)
                }
                stroke.color = Color.WHITE
                stroke.strokeWidth = r * 0.02f
                c.drawLine(cx - r * 0.78f, ly2, cx + r * 0.78f, ly2, stroke)
            }
            BipEmotion.FACEPALM -> {
                for (ex in floatArrayOf(exL, exR)) {
                    stroke.color = 0xFFFF8A80.toInt()
                    stroke.strokeWidth = r * 0.06f
                    c.drawLine(ex - ew * 0.9f, ey + eh * 0.2f, ex + ew * 0.9f, ey + eh * 0.2f, stroke)
                }
                rect.set(cx - r * 0.72f, ey - eh * 0.15f, cx + r * 0.72f, ey + eh * 1.35f)
                fill.color = withAlpha(accent(), 0.30f)
                c.drawRoundRect(rect, r * 0.2f, r * 0.2f, fill)
                stroke.color = withAlpha(accent(), 0.85f)
                stroke.strokeWidth = r * 0.04f
                c.drawRoundRect(rect, r * 0.2f, r * 0.2f, stroke)
                for (i in 1..3) c.drawLine(rect.left + rect.width() * i / 4f, rect.top + r * 0.05f, rect.left + rect.width() * i / 4f, rect.top + r * 0.28f, stroke)
            }

            // ---------- злость ----------
            BipEmotion.SUS -> for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                val side = if (i == 0) -1 else 1
                skinEye(c, ex, ey, ew * 1.05f, eh * 0.3f, r, side, 0.3f, 0xFFFFC857.toInt(), gx, gy)
                brow(c, ex, ey, ew, eh * 0.7f, side, -0.7f, 0f, 0xFFFFC857.toInt(), r * 0.05f)
            }
            BipEmotion.ANGRY -> angryEyes(c, exL, exR, ey, ew, eh, r, t, false, gx, gy)
            BipEmotion.RAGE -> angryEyes(c, exL, exR, ey, ew, eh, r, t, true, gx, gy)
            BipEmotion.JEALOUS -> for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                val side = if (i == 0) -1 else 1
                skinEye(c, ex, ey, ew, eh * 0.55f, r, side, 0.55f, 0xFFC2185B.toInt(), gx, gy)
                brow(c, ex, ey, ew, eh * 0.8f, side, if (i == 0) -0.9f else -0.2f, if (i == 0) 0f else eh * 0.2f, 0xFFC2185B.toInt(), r * 0.05f)
            }
            BipEmotion.TOXIC_ALERT -> for (ex in floatArrayOf(exL, exR)) {
                val col = lerp(0xFFFF3B30.toInt(), 0xFFFFC107.toInt(), 0.5f + 0.5f * sin(t * 12f))
                fill.color = col
                rect.set(ex - ew * 0.24f, ey - eh * 1.05f, ex + ew * 0.24f, ey + eh * 0.35f)
                c.drawRoundRect(rect, ew * 0.2f, ew * 0.2f, fill)
                c.drawCircle(ex, ey + eh * 0.82f, ew * 0.27f, fill)
            }
            BipEmotion.GLITCH -> {
                for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                    val j = if (Random.nextInt(3) == 0) (Random.nextFloat() - 0.5f) * r * 0.1f else 0f
                    val s = ew * 0.8f
                    for ((k, col) in intArrayOf(0xFF00E5FF.toInt(), 0xFFFF2BD6.toInt(), Color.WHITE).withIndex()) {
                        stroke.color = withAlpha(col, if (k == 2) 0.9f else 0.7f)
                        stroke.strokeWidth = r * 0.05f
                        val o = (k - 1) * r * 0.025f + j
                        c.drawLine(ex - s + o, ey - s, ex + s + o, ey + s, stroke)
                        c.drawLine(ex + s + o, ey - s, ex - s + o, ey + s, stroke)
                    }
                }
                if (Random.nextInt(2) == 0) {
                    fill.color = withAlpha(0xFF00E5FF.toInt(), 0.5f)
                    val gy2 = cy - r * 0.5f + Random.nextFloat() * r
                    c.drawRect(cx - r * 0.8f, gy2, cx + r * 0.8f, gy2 + r * 0.05f, fill)
                }
            }

            // ---------- радость ----------
            BipEmotion.HAPPY -> {
                arcUp(c, exL, ey, ew, eh, 0xFF34D399.toInt(), r * 0.08f)
                arcUp(c, exR, ey, ew, eh, 0xFF34D399.toInt(), r * 0.08f)
            }
            BipEmotion.LAUGH -> for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                val side = if (i == 0) -1 else 1
                stroke.color = 0xFF6EE7B7.toInt()
                stroke.strokeWidth = r * 0.075f
                path.reset()
                path.moveTo(ex + side * ew * 0.9f, ey - eh * 0.75f)
                path.lineTo(ex - side * ew * 0.7f, ey)
                path.lineTo(ex + side * ew * 0.9f, ey + eh * 0.75f)
                c.drawPath(path, stroke)
            }
            BipEmotion.HYPE -> for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                fill.color = 0xFFFFD54F.toInt()
                star(ex, ey, ew * (1.35f + 0.15f * sin(t * 9f + i)), t * 1.2f * (if (i == 0) 1 else -1))
                c.drawPath(path, fill)
                fill.color = withAlpha(Color.WHITE, 0.8f)
                c.drawCircle(ex - ew * 0.2f, ey - ew * 0.25f, ew * 0.14f, fill)
            }
            BipEmotion.SMUG -> for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                val side = if (i == 0) -1 else 1
                fill.color = 0xFF6EE7B7.toInt()
                rect.set(ex - ew, ey - eh * 0.6f, ex + ew, ey + eh * 0.9f)
                c.drawArc(rect, 0f, 180f, true, fill)
                stroke.color = 0xFF6EE7B7.toInt()
                stroke.strokeWidth = r * 0.05f
                c.drawLine(ex - ew * 1.1f, ey - eh * 0.1f, ex + ew * 1.1f, ey - eh * 0.1f, stroke)
                brow(c, ex, ey, ew, eh * 0.6f, side, if (i == 1) 0.2f else -0.3f, if (i == 1) eh * 0.35f else 0f, 0xFF6EE7B7.toInt(), r * 0.045f)
            }
            BipEmotion.WINK -> {
                skinEye(c, exL, ey, ew, eh * open0.coerceAtLeast(0.04f), r, -1, open0, 0xFF6EE7B7.toInt(), gx, gy)
                arcUp(c, exR, ey, ew, eh, 0xFF6EE7B7.toInt(), r * 0.085f)
                val a = (sin(t * 5f) * 0.5f + 0.5f)
                fill.color = withAlpha(Color.WHITE, a)
                star(exR + ew * 1.3f, ey - eh * 1.2f, r * 0.08f * a + 1f, 0f)
                c.drawPath(path, fill)
            }
            BipEmotion.COOL -> {
                skinEye(c, exL, ey, ew, eh * open0.coerceAtLeast(0.04f), r, -1, open0, 0xFF6EE7B7.toInt(), gx, gy)
                skinEye(c, exR, ey, ew, eh * open0.coerceAtLeast(0.04f), r, 1, open0, 0xFF6EE7B7.toInt(), gx, gy)
                val p = (since / 0.45f).coerceIn(0f, 1f)
                val ease = 1f - (1f - p) * (1f - p)
                val off = -(1f - ease) * r * 0.9f
                val lw = ew * 1.25f
                val lh = eh * 0.95f
                fill.color = 0xFF07060C.toInt()
                for (ex in floatArrayOf(exL, exR)) {
                    val u = r * 0.06f
                    c.drawRect(ex - lw, ey - lh + u + off, ex + lw, ey + lh - u + off, fill)
                    c.drawRect(ex - lw + u, ey - lh + off, ex + lw - u, ey + lh + off, fill)
                    fill.color = withAlpha(Color.WHITE, 0.75f)
                    c.drawRect(ex - lw * 0.55f, ey - lh * 0.55f + off, ex - lw * 0.1f, ey - lh * 0.4f + off, fill)
                    c.drawRect(ex - lw * 0.1f, ey - lh * 0.25f + off, ex + lw * 0.15f, ey - lh * 0.1f + off, fill)
                    fill.color = 0xFF07060C.toInt()
                }
                c.drawRect(exL + lw, ey - lh * 0.45f + off, exR - lw, ey - lh * 0.15f + off, fill)
            }

            // ---------- режимы ----------
            BipEmotion.SHOCK -> for (ex in floatArrayOf(exL, exR)) {
                stroke.color = Color.WHITE
                stroke.strokeWidth = r * 0.06f
                c.drawCircle(ex, ey, ew * 1.2f, stroke)
                fill.color = Color.WHITE
                c.drawCircle(ex + gx * ew * 0.2f, ey + gy * ew * 0.2f, ew * 0.22f, fill)
            }
            BipEmotion.CONFUSED -> {
                skinEye(c, exL, ey, ew * 1.3f, eh * 1.3f * open0.coerceAtLeast(0.04f), r, -1, open0, accentEye(), gx, gy)
                skinEye(c, exR, ey, ew * 0.7f, eh * 0.7f * open0.coerceAtLeast(0.04f), r, 1, open0, accentEye(), gx, gy)
                text.color = withAlpha(0xFFFFD54F.toInt(), 0.95f)
                text.textSize = r * 0.5f
                c.drawText("?", cx + r * 0.52f + sin(t * 4f) * r * 0.05f, cy - r * 0.55f, text)
            }
            BipEmotion.DIZZY -> for (ex in floatArrayOf(exL, exR)) {
                stroke.color = accentEye()
                stroke.strokeWidth = r * 0.045f
                path.reset()
                var a = 0f
                val spin = t * 8f * (if (ex == exL) -1 else 1)
                while (a < 4f * PI.toFloat()) {
                    val rr = a / (4f * PI.toFloat()) * ew * 1.15f
                    val x = ex + rr * cos(a + spin)
                    val yy = ey + rr * sin(a + spin)
                    if (a == 0f) path.moveTo(x, yy) else path.lineTo(x, yy)
                    a += 0.28f
                }
                c.drawPath(path, stroke)
            }
            BipEmotion.VIBE_MUSIC -> {
                arcDown(c, exL, ey, ew, eh, accentEye(), r * 0.08f)
                arcDown(c, exR, ey, ew, eh, accentEye(), r * 0.08f)
                text.color = withAlpha(Color.WHITE, 0.85f)
                for (i in 0 until 2) {
                    val p = (t * 0.6f + i * 0.5f) % 1f
                    text.textSize = r * 0.3f
                    text.alpha = ((1f - p) * 220).roundToInt()
                    c.drawText(if (i == 0) "♪" else "♫", cx + (if (i == 0) 0.7f else -0.7f) * r, cy - r * 0.2f - p * r * 0.7f, text)
                }
            }
            BipEmotion.SLEEPY -> {
                arcDown(c, exL, ey, ew, eh * 0.7f, withAlpha(accentEye(), 0.9f), r * 0.07f)
                arcDown(c, exR, ey, ew, eh * 0.7f, withAlpha(accentEye(), 0.9f), r * 0.07f)
            }
            BipEmotion.GHOST -> for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
                skinEye(c, ex, ey, ew, eh * 0.25f, r, if (i == 0) -1 else 1, 0.25f, accentEye(), gx, gy)
            }
        }
    }

    private fun sadEyes(c: Canvas, exL: Float, exR: Float, ey: Float, ew: Float, eh: Float, r: Float, open0: Float, gx: Float, gy: Float, since: Float, crying: Boolean) {
        val col = 0xFF7F9BCB.toInt()
        for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
            val side = if (i == 0) -1 else 1
            val o = (if (crying) 0.7f else 0.85f) * open0
            skinEye(c, ex, ey, ew, eh * o.coerceAtLeast(0.04f), r, side, o, col, gx, gy)
            brow(c, ex, ey, ew, eh, side, 0.9f, 0f, col, r * 0.045f)
            if (crying) {
                for (k in 0 until 2) {
                    val p = (since * 1.1f + k * 0.5f + i * 0.17f) % 1f
                    fill.color = withAlpha(0xFF8FD3FF.toInt(), 1f - p)
                    drop(ex + side * ew * 0.25f, ey + eh * 0.95f + p * r * 0.55f, r * 0.055f)
                    c.drawPath(path, fill)
                }
            }
        }
    }

    private fun angryEyes(c: Canvas, exL: Float, exR: Float, ey: Float, ew: Float, eh: Float, r: Float, t: Float, rage: Boolean, gx: Float, gy: Float) {
        for ((i, ex) in floatArrayOf(exL, exR).withIndex()) {
            val side = if (i == 0) -1 else 1
            c.save()
            c.rotate(side * 18f, ex, ey)
            skinEye(c, ex, ey, ew * 1.1f, eh * 0.62f, r, side, 0.62f, if (rage) 0xFFFF5A1F.toInt() else 0xFFFF3B30.toInt(), gx, gy)
            c.restore()
            brow(c, ex, ey, ew, eh * 0.9f, side, -1.1f, 0f, 0xFFFF3B30.toInt(), r * 0.06f)
            if (rage) {
                val f = 0.85f + 0.25f * sin(t * 25f + i * 2f)
                fill.color = withAlpha(0xFFFFC107.toInt(), 0.9f)
                flame(ex, ey - eh * 0.15f, ew * 0.6f * f)
                c.drawPath(path, fill)
                fill.color = withAlpha(0xFFFF3B30.toInt(), 0.9f)
                flame(ex, ey, ew * 0.32f * f)
                c.drawPath(path, fill)
            }
        }
    }

    /** Обычный глаз в стиле выбранного скина. col задаёт цвет эмоции. */
    private fun skinEye(c: Canvas, ex: Float, ey: Float, ew: Float, eh: Float, r: Float, side: Int, open: Float, col: Int, gx: Float, gy: Float) {
        when (skin) {
            BipSkin.CYBER -> {
                for (i in 3 downTo 1) {
                    fill.color = withAlpha(col, 0.08f * (4 - i))
                    rect.set(ex - ew - i * ew * 0.18f, ey - eh - i * eh * 0.12f, ex + ew + i * ew * 0.18f, ey + eh + i * eh * 0.12f)
                    c.drawOval(rect, fill)
                }
                fill.color = lerp(col, Color.WHITE, 0.55f)
                rect.set(ex - ew, ey - eh, ex + ew, ey + eh)
                c.drawOval(rect, fill)
                fill.color = Color.WHITE
                c.drawCircle(ex - ew * 0.25f + gx * ew * 0.3f, ey - eh * 0.3f * open, ew * 0.22f, fill)
            }
            BipSkin.PIXEL -> {
                val u = r * 0.07f
                val wU = 3
                val hU = max(1, (eh * 2f / u).roundToInt())
                val x0 = (ex / u).roundToInt() * u - wU * u / 2f
                val y0 = (ey / u).roundToInt() * u - hU * u / 2f
                fill.color = col
                c.drawRect(x0, y0, x0 + wU * u, y0 + hU * u, fill)
                fill.color = Color.WHITE
                c.drawRect(x0, y0, x0 + u, y0 + u, fill)
            }
            BipSkin.CLASSIC -> {
                c.save()
                rect.set(ex - ew * 1.12f, ey - eh * 1.25f * max(open, 0.12f), ex + ew * 1.12f, ey + eh * 1.25f * max(open, 0.12f))
                path.reset()
                path.addOval(rect, Path.Direction.CW)
                c.clipPath(path)
                fill.color = Color.WHITE
                c.drawOval(rect, fill)
                fill.color = 0xFF1B1330.toInt()
                c.drawCircle(ex + gx * ew * 0.55f, ey + gy * eh * 0.4f, ew * 0.62f, fill)
                fill.color = Color.WHITE
                c.drawCircle(ex + gx * ew * 0.55f - ew * 0.2f, ey + gy * eh * 0.4f - ew * 0.22f, ew * 0.2f, fill)
                c.restore()
                stroke.color = 0xFF1B1330.toInt()
                stroke.strokeWidth = r * 0.04f
                c.drawOval(rect, stroke)
            }
            BipSkin.GLITCH -> {
                c.save()
                c.rotate(side * -14f, ex, ey)
                val jitter = if (Random.nextInt(40) == 0) (Random.nextFloat() - 0.5f) * r * 0.12f else 0f
                for (i in 3 downTo 1) {
                    fill.color = withAlpha(col, 0.10f * (4 - i))
                    rect.set(ex - ew - i * ew * 0.2f + jitter, ey - eh * 0.45f - i * eh * 0.1f, ex + ew + i * ew * 0.2f + jitter, ey + eh * 0.45f + i * eh * 0.1f)
                    c.drawOval(rect, fill)
                }
                fill.color = col
                rect.set(ex - ew * 1.1f + jitter, ey - eh * 0.45f, ex + ew * 1.1f + jitter, ey + eh * 0.45f)
                c.drawOval(rect, fill)
                c.restore()
            }
            BipSkin.GHOST -> {
                stroke.color = withAlpha(col, 0.95f)
                stroke.strokeWidth = r * 0.03f
                rect.set(ex - ew, ey - eh, ex + ew, ey + eh)
                c.drawOval(rect, stroke)
                fill.color = withAlpha(col, 0.9f)
                c.drawCircle(ex + gx * ew * 0.4f, ey + gy * eh * 0.3f, r * 0.035f, fill)
            }
        }
    }
}
