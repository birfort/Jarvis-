package com.jarvis.app.bip

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.JarvisBrain
import com.jarvis.app.brain.LlmException
import com.jarvis.app.brain.LlmGate
import com.jarvis.app.business.BusinessAssistant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.sin

/**
 * Выдвижная капсула «Шёпот»: разворачивается от внутреннего края шарика, шарик остаётся у её угла и следит за текстом.
 * Внутри: суть подвоха, чипы контр-ответов, мини-лента с печатной машинкой и строка ввода.
 */
object BipWhisperBubble {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var root: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var gist: TextView? = null
    private var chips: LinearLayout? = null
    private var feed: TextView? = null
    private var scroll: ScrollView? = null
    private var input: EditText? = null
    private var open = false
    private var focusable = false
    private var typingJob: Runnable? = null
    private var advice: BipAdvice? = null

    private var mini: TextView? = null
    private var miniParams: WindowManager.LayoutParams? = null
    private var miniHide: Runnable? = null

    private fun app(): JarvisApp? = BipHost.ctx()
    private fun wm(ctx: Context) = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private fun dp(ctx: Context, v: Float) = (v * ctx.resources.displayMetrics.density).toInt()

    fun isOpen() = open

    // ------------------------------------------------------------ советы

    fun setAdvice(a: BipAdvice) {
        advice = a
        main.post {
            if (open) renderAdvice()
        }
    }

    fun clearAdvice() {
        advice = null
        BipHost.setRim(BipAvatarView.Rim.CALM)
        if (open) renderAdvice()
    }

    // ------------------------------------------------------------ окно

    fun toggle() {
        if (open) hide() else show()
    }

    private fun glass(ctx: Context, alpha: Int = 0xE6): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(ctx, 22f).toFloat()
        setColor(Color.argb(alpha, 0x0B, 0x08, 0x18))
        setStroke(dp(ctx, 1f), Color.parseColor("#778B5CF6"))
    }

    fun show() {
        val a = app() ?: return
        if (open || !BipHost.canSee()) return
        BipHost.noteInteraction()
        val (sw, sh) = BipHost.screenSize()
        val w = minOf(dp(a, 300f), sw - dp(a, 72f) - dp(a, 24f))

        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(a)
            setPadding(dp(a, 12f), dp(a, 10f), dp(a, 12f), dp(a, 10f))
        }
        val g = TextView(a).apply {
            setTextColor(Color.parseColor("#FFB300"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            visibility = View.GONE
        }
        val c = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val f = TextView(a).apply {
            setTextColor(Color.parseColor("#EDE9FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(a, 4f), 0, dp(a, 4f))
        }
        val sc = ScrollView(a).apply {
            addView(f)
            visibility = View.GONE
        }
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val et = EditText(a).apply {
            hint = "Шёпот…"
            setHintTextColor(Color.parseColor("#8A84A8"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 1
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = GradientDrawable().apply {
                cornerRadius = dp(a, 16f).toFloat()
                setColor(Color.parseColor("#22FFFFFF"))
            }
            setPadding(dp(a, 12f), dp(a, 8f), dp(a, 12f), dp(a, 8f))
            setOnTouchListener { v, e ->
                if (e.action == MotionEvent.ACTION_DOWN) makeFocusable(true)
                false
            }
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_SEND) {
                    send()
                    true
                } else false
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {
                    BipHost.avatarView()?.gazeAt(gazeDir(), 0.5f)
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        row.addView(et, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(smallButton(a, "👁") { look() })
        row.addView(smallButton(a, "↑") { send() })
        box.addView(g)
        box.addView(c)
        box.addView(sc, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 120f)))
        box.addView(row)
        box.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_OUTSIDE) {
                hide()
                true
            } else false
        }

        val lp = WindowManager.LayoutParams(
            w, ViewGroup.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        if (Build.VERSION.SDK_INT >= 31) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            lp.blurBehindRadius = 24
        }
        try {
            wm(a).addView(box, lp)
        } catch (_: Exception) {
            return
        }
        root = box
        params = lp
        gist = g
        chips = c
        feed = f
        scroll = sc
        input = et
        focusable = false
        open = true
        renderAdvice()
        val th = BipHost.freshThought()
        if (th != null) appendFeed("💭 $th\n", animate = false)
        if (advice == null) {
            appendFeed("Привет! Спроси что угодно шёпотом, или нажми 👁, чтобы я посмотрел экран.\n", animate = false)
        }
        box.post {
            reposition()
            val ballLeft = ballIsRight()
            box.pivotX = if (ballLeft) box.width.toFloat() else 0f
            box.pivotY = box.height.toFloat()
            box.scaleX = 0f
            box.alpha = 0f
            box.animate().scaleX(1f).alpha(1f).setDuration(240).setInterpolator(OvershootInterpolator(0.7f)).start()
        }
    }

    fun hide(immediate: Boolean = false) {
        val a = app()
        val box = root
        typingJob?.let { main.removeCallbacks(it) }
        typingJob = null
        if (box == null || a == null) {
            open = false
            return
        }
        open = false
        root = null
        val finish = {
            try {
                if (focusable) hideKeyboard(a, box)
                wm(a).removeView(box)
            } catch (_: Exception) {
            }
        }
        if (immediate) finish() else box.animate().scaleX(0f).alpha(0f).setDuration(160).withEndAction { finish() }.start()
        BipHost.avatarView()?.releaseGaze()
    }

    private fun smallButton(ctx: Context, label: String, onClick: () -> Unit): TextView = TextView(ctx).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#448B5CF6"))
        }
        layoutParams = LinearLayout.LayoutParams(dp(ctx, 38f), dp(ctx, 38f)).apply { leftMargin = dp(ctx, 6f) }
        setOnClickListener { onClick() }
    }

    private fun ballIsRight(): Boolean {
        val (sw, _) = BipHost.screenSize()
        return BipHost.ballRect().centerX() > sw / 2
    }

    private fun gazeDir(): Float = if (ballIsRight()) -1f else 1f

    /** Капсула стоит рядом с шариком: слева, если он справа, и наоборот; выше клавиатуры. */
    fun reposition() {
        val a = app() ?: return
        val box = root ?: return
        val lp = params ?: return
        val ball = BipHost.ballRect()
        val (sw, sh) = BipHost.screenSize()
        val gap = dp(a, 4f)
        val bw = lp.width
        val bh = if (box.height > 0) box.height else dp(a, 170f)
        lp.x = if (ballIsRight()) (ball.left - bw - gap).coerceAtLeast(gap) else (ball.right + gap).coerceAtMost(sw - bw - gap)
        val bottomLimit = minOf(sh, BipHost.imeTop) - gap
        lp.y = (ball.bottom - bh).coerceIn(gap, maxOf(gap, bottomLimit - bh))
        try {
            wm(a).updateViewLayout(box, lp)
        } catch (_: Exception) {
        }
    }

    private fun makeFocusable(on: Boolean) {
        val a = app() ?: return
        val box = root ?: return
        val lp = params ?: return
        if (focusable == on) return
        focusable = on
        lp.flags = if (on) lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() else lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        try {
            wm(a).updateViewLayout(box, lp)
        } catch (_: Exception) {
        }
        if (on) {
            input?.requestFocus()
            main.postDelayed({
                (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }, 80)
        }
    }

    private fun hideKeyboard(a: Context, v: View) {
        try {
            (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------ советы и чипы

    private fun renderAdvice() {
        val a = app() ?: return
        val adv = advice
        val g = gist ?: return
        val c = chips ?: return
        c.removeAllViews()
        if (adv == null) {
            g.visibility = View.GONE
            c.visibility = View.GONE
            return
        }
        g.text = "⚠ " + adv.gist
        g.visibility = View.VISIBLE
        c.visibility = View.VISIBLE
        c.addView(chip(a, "Холодно и по фактам", adv.cold))
        c.addView(chip(a, "Перевести в шутку / сарказм", adv.joke))
        c.addView(chip(a, "Встречный вопрос", adv.question))
        c.addView(refreshChip(a))
        BipHost.setRim(BipAvatarView.Rim.READY)
        reposition()
    }

    private fun chip(ctx: Context, label: String, text: String): View {
        val v = TextView(ctx).apply {
            this.text = if (text.isBlank()) label else "$label\n$text"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 14f).toFloat()
                setColor(Color.parseColor("#2A8B5CF6"))
                setStroke(dp(ctx, 1f), Color.parseColor("#668B5CF6"))
            }
            setPadding(dp(ctx, 10f), dp(ctx, 6f), dp(ctx, 10f), dp(ctx, 6f))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(ctx, 5f) }
            isEnabled = text.isNotBlank()
            alpha = if (text.isBlank()) 0.5f else 1f
            setOnClickListener { if (text.isNotBlank()) useReply(text) }
        }
        return v
    }

    private fun refreshChip(ctx: Context): View = TextView(ctx).apply {
        text = "🔄 Ещё вариант"
        setTextColor(Color.parseColor("#B8F5D8"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            cornerRadius = dp(ctx, 14f).toFloat()
            setColor(Color.parseColor("#2234D399"))
            setStroke(dp(ctx, 1f), Color.parseColor("#6634D399"))
        }
        setPadding(dp(ctx, 10f), dp(ctx, 6f), dp(ctx, 10f), dp(ctx, 6f))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(ctx, 5f) }
        setOnClickListener {
            val a = app() ?: return@setOnClickListener
            val adv = advice ?: return@setOnClickListener
            appendFeed("Придумываю другие варианты…\n", animate = false)
            scope.launch {
                try {
                    LlmGate.begin()
                    BipBrain.regenerate(a, adv)
                    main.post { renderAdvice() }
                } catch (e: LlmException) {
                    main.post { appendFeed((e.message ?: "Не вышло.") + "\n", animate = false) }
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Текст всегда копируется; если на экране одно непарольное поле ввода, подставляется в него, но не отправляется. */
    private fun useReply(text: String) {
        val a = app() ?: return
        BusinessAssistant.copy(a, text)
        scope.launch {
            val inserted = BipScreenObserver.insertText(text)
            main.post {
                if (inserted) BipWhisperBubble.mini("Вставил в поле. Проверь и отправь сам.", 3000)
                hide()
                clearAdvice()
            }
        }
    }

    // ------------------------------------------------------------ шёпот: мини-чат

    private fun send() {
        val a = app() ?: return
        val et = input ?: return
        val q = et.text.toString().trim()
        if (q.isEmpty() || !BipHost.canSee()) return
        et.setText("")
        appendFeed("Я: $q\n", animate = false)
        BipHost.noteInteraction()
        BipSkinManager.add(a, BipSkinManager.Gain.DIALOG)
        if (!a.v6.active()) {
            appendFeed("Ядро v6.0 не настроено: нужен ключ Groq или OpenRouter.\n", animate = false)
            return
        }
        scope.launch {
            try {
                LlmGate.begin()
                a.chat.add("user", q)
                val r = JarvisBrain.respond(a, q, a.chat.recent(20), "", allowTools = false)
                if (r.reply.isNotBlank()) {
                    a.chat.add("assistant", r.reply)
                    main.post { appendFeed(r.reply + "\n", animate = true) }
                }
            } catch (e: LlmException) {
                main.post { appendFeed((e.message ?: "Не получилось.") + "\n", animate = false) }
            } catch (e: Exception) {
                main.post { appendFeed("Сбой: ${e.message ?: e.javaClass.simpleName}\n", animate = false) }
            }
        }
    }

    private fun look() {
        if (!BipHost.canSee()) return
        appendFeed("Смотрю на экран…\n", animate = false)
        BipHost.react(BipEmotion.SHOCK, 900)
        BipScreenObserver.lookNow { result -> main.post { appendFeed(result + "\n", animate = true) } }
    }

    /** Печатная машинка: ответ выводится по буквам, а шарик водит взглядом по тексту. */
    private fun appendFeed(text: String, animate: Boolean) {
        val f = feed ?: return
        scroll?.visibility = View.VISIBLE
        typingJob?.let { main.removeCallbacks(it) }
        if (!animate) {
            f.append(text)
            scrollDown()
            reposition()
            return
        }
        val delay = (2500L / maxOf(1, text.length)).coerceIn(6L, 24L)
        var i = 0
        val job = object : Runnable {
            override fun run() {
                if (!open) return
                val end = minOf(text.length, i + 2)
                f.append(text.substring(i, end))
                i = end
                BipHost.avatarView()?.gazeAt(gazeDir() * (0.4f + 0.5f * sin(i * 0.35f)), 0.35f + 0.25f * sin(i * 0.2f))
                scrollDown()
                if (i < text.length) main.postDelayed(this, delay) else {
                    BipHost.avatarView()?.releaseGaze()
                    reposition()
                }
            }
        }
        typingJob = job
        main.post(job)
    }

    private fun scrollDown() {
        scroll?.post { scroll?.fullScroll(View.FOCUS_DOWN) }
    }

    // ------------------------------------------------------------ мини-баббл для реакций

    /** Полупрозрачная реплика сбоку от шарика на 3–4 секунды. Касания не перехватывает. */
    fun mini(text: String, ms: Long) {
        main.post {
            val a = app() ?: return@post
            if (!BipHost.started || BipHost.isPocketMode || BipHost.inIsland) return@post
            miniHide?.let { main.removeCallbacks(it) }
            removeMini()
            val tv = TextView(a).apply {
                this.text = text
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                background = glass(a, 0xB8)
                setPadding(dp(a, 12f), dp(a, 8f), dp(a, 12f), dp(a, 8f))
                maxWidth = dp(a, 220f)
            }
            val lp = WindowManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.TOP or Gravity.START
            val ball = BipHost.ballRect()
            val (sw, _) = BipHost.screenSize()
            tv.measure(View.MeasureSpec.makeMeasureSpec(dp(a, 220f), View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED)
            val right = ball.centerX() > sw / 2
            lp.x = if (right) (ball.left - tv.measuredWidth - dp(a, 4f)).coerceAtLeast(dp(a, 4f)) else (ball.right + dp(a, 4f))
            lp.y = (ball.centerY() - tv.measuredHeight / 2).coerceAtLeast(dp(a, 24f))
            try {
                wm(a).addView(tv, lp)
                tv.alpha = 0f
                tv.animate().alpha(1f).setDuration(180).start()
            } catch (_: Exception) {
                return@post
            }
            mini = tv
            miniParams = lp
            val h = Runnable { removeMini() }
            miniHide = h
            main.postDelayed(h, ms)
        }
    }

    private fun removeMini() {
        val a = app() ?: return
        val v = mini ?: return
        mini = null
        try {
            wm(a).removeView(v)
        } catch (_: Exception) {
        }
    }
}
