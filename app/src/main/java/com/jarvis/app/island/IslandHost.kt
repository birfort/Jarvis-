package com.jarvis.app.island

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.jarvis.app.JarvisApp
import com.jarvis.app.ui.theme.paletteById
import com.jarvis.app.ui.theme.withAccent
import kotlin.math.abs

/**
 * Окно «Динамического острова»: TYPE_APPLICATION_OVERLAY сверху по центру.
 * Пока карточек нет, view полностью убрана из WindowManager и не перекрывает касания в статус-баре.
 */
object IslandHost : IslandBus.Listener {
    private var ctx: Context? = null
    private var wm: WindowManager? = null
    private var view: IslandView? = null
    private var params: WindowManager.LayoutParams? = null

    @Volatile var active: Boolean = false
        private set

    // выем под камеру
    var hasCutout: Boolean = false
        private set
    var cutoutW: Float = 0f
        private set
    private var cutoutOffsetX = 0
    private var cutoutCenterY = 0f
    private var cutoutBottom = 0f
    private var thin = false
    private var lastPkg = ""
    private var imeVisible = false

    @Volatile var fullscreenApp: Boolean = false
        private set

    fun fullscreen(): Boolean = fullscreenApp

    /** Тонкая строка у самой кромки экрана (поверх видео и игр). */
    fun setThin(on: Boolean): Unit = onMain {
        if (thin == on) return@onMain
        thin = on
        val lp = params ?: return@onMain
        applyPosition(lp)
        try {
            wm?.updateViewLayout(view, lp)
        } catch (_: Exception) {
        }
    }

    /** Вызывается из службы доступности при смене переднего приложения. */
    fun onForegroundApp(pkg: String) {
        lastPkg = pkg
        com.jarvis.app.v8.TriggerHub.onForegroundApp(pkg)
        ctx?.let { com.jarvis.app.bip.BipHost.onFullscreen(FullscreenWatch.isFullscreen(it, pkg, isLandscape(it))) }
        recomputeFullscreen()
    }

    /** v8.0: экран включился — Остров снова рисует кадры. */
    fun sleep() {
        view?.pauseForScreenOff()
        ctx?.let { SpectrumTap.suspendForScreenOff(it) }
    }

    fun wake() {
        SpectrumTap.resumeAfterScreenOn()
        view?.resumeFrames()
    }

    fun recomputeFullscreen(): Unit = onMain {
        val c = ctx ?: return@onMain
        val fs = IslandPrefs.b("thinFs") && FullscreenWatch.isFullscreen(c, lastPkg, isLandscape(c))
        if (fs != fullscreenApp) {
            fullscreenApp = fs
            onIslandChanged()
        }
    }

    /** Экранная клавиатура: при появлении раскрытый остров сворачивается в капсулу. */
    fun setIme(visible: Boolean) {
        if (visible == imeVisible) return
        imeVisible = visible
        if (visible && IslandPrefs.b("imeCollapse")) view?.collapseForIme()
    }

    /** Капсула стоит под вырезом камеры (не перекрывает зону шторки). */
    fun below(): Boolean = hasCutout && IslandPrefs.b("belowCutout")

    fun app(): JarvisApp? = ctx as? JarvisApp

    /** Нижняя граница капсулы в пикселях экрана (для строки «Шёпот»). */
    fun capsuleBottomPx(): Int {
        val c = ctx ?: return 200
        val density = c.resources.displayMetrics.density
        val lp = params
        val base = lp?.y ?: 0
        return (base + (IslandView.GLOW_DP + IslandView.COMPACT_H_DP + 10f) * density * IslandPrefs.scale).toInt()
    }

    private fun syncIdle() {
        val c = ctx ?: return
        if (IslandPrefs.b("idleCore") && IslandPrefs.enabled(c)) {
            if (IslandBus.get("idle") == null) IslandBus.post(IslandItem("idle", Kind.IDLE))
        } else {
            IslandBus.remove("idle")
        }
    }

    private val main = Handler(Looper.getMainLooper())

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { block() }
    }

    fun ensure(context: Context): Unit = onMain {
        val starting = !active
        retries = 0
        val app = context.applicationContext
        ctx = app
        if (wm == null) wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        IslandPrefs.load(app)
        IslandBus.listener = this
        active = true
        CallWatcher.start(app)
        syncIdle()
        if (starting) {
            BuildTracker.sync()
            RoadMode.sync(app)
        }
        onIslandChanged()
    }

    /** v7.0: пересчитать режим неоновой рамки (смена состояния звонка, тест, настройки). */
    fun syncGlow(): Unit = onMain {
        val c = ctx ?: return@onMain
        if (!active) return@onMain
        try {
            ScreenGlow.sync(c, EdgeLight.mode(c))
        } catch (_: Exception) {
        }
    }

    private val refreshTask = Runnable {
        syncIdle()
        recomputeFullscreen()
        if (active) {
            detach()
            onIslandChanged()
        }
    }

    /** Пересоздать окно с новыми размерами. Пакет вызовов схлопывается в один. */
    fun refresh(): Unit = onMain {
        main.removeCallbacks(refreshTask)
        main.postDelayed(refreshTask, 24L)
    }

    /** Применяет только то, что требуют изменённые ключи; пустой набор — изменились модули. */
    internal fun onSettingsChanged(context: Context, keys: Set<String>): Unit = onMain {
        val effects = keys.mapTo(HashSet()) { IslandPrefs.effectOf(it) }
        if (IslandPrefs.Effect.BUILD in effects) BuildTracker.sync()
        if (IslandPrefs.Effect.ROAD in effects) RoadMode.sync(context)
        if (IslandPrefs.Effect.IDLE in effects) syncIdle()
        if (IslandPrefs.Effect.FULLSCREEN in effects) recomputeFullscreen()
        if (IslandPrefs.Effect.LANDSCAPE in effects) updateGeometry()
        if (IslandPrefs.Effect.GLOW in effects) syncGlow()
        // thinFs кэшируется во view, поэтому тоже требует пересоздания
        if (IslandPrefs.Effect.VIEW in effects || IslandPrefs.Effect.FULLSCREEN in effects) refresh()
        // дешёвое обновление: фильтры карточек (battery, trackers, модули…) без пересоздания view
        else onIslandChanged()
    }

    /** Поворот экрана или смена landscape: только положение окна, без пересоздания view. */
    fun updateGeometry(): Unit = onMain {
        val v = view
        val lp = params
        if (v != null && lp != null) {
            readCutout(v)
            applyPosition(lp)
            try {
                wm?.updateViewLayout(v, lp)
            } catch (_: Exception) {
            }
            v.onCutoutChanged()
        }
        recomputeFullscreen()
        onIslandChanged()
    }

    fun shutdown(): Unit = onMain {
        active = false
        main.removeCallbacks(refreshTask)
        main.removeCallbacks(retryTask)
        CallWatcher.stop()
        SpectrumTap.stop(true)
        ScreenGlow.hide()
        IslandBus.listener = null
        detach()
        retries = 0
        thin = false
        imeVisible = false
        fullscreenApp = false
        lastPkg = ""
    }

    private var retries = 0
    private val retryTask: Runnable = Runnable { onIslandChanged() }

    override fun onIslandChanged(): Unit = onMain {
        try {
            update()
            retries = 0
        } catch (_: Exception) {
            // защита от сбоев: убираем view и пересоздаём через полторы секунды
            detach()
            if (retries++ < 3) main.postDelayed(retryTask, 1500L)
        }
    }

    private fun update() {
        val c = ctx ?: return
        if (!active) {
            ScreenGlow.hide()
            return
        }
        // неоновая рамка экрана: сообщение (гаснет само) или звонок (горит до конца разговора)
        ScreenGlow.sync(c, EdgeLight.mode(c))
        if (!Settings.canDrawOverlays(c) || !IslandPrefs.enabled(c)) {
            detach()
            return
        }
        val land = isLandscape(c)
        if (land && IslandPrefs.s("landscape") == "hide") {
            detach()
            return
        }
        val cur = IslandBus.current()
        // ядро в ожидании не показываем поверх игр и видео
        if (cur != null && cur.kind == Kind.IDLE && fullscreenApp) {
            detach()
            return
        }
        if (cur == null) {
            view?.animateOut { detach() }
            return
        }
        attach(c)
        view?.setDimmed(land && IslandPrefs.s("landscape") == "alpha")
        view?.onBusChanged()
    }

    /** Без FLAG_LAYOUT_IN_SCREEN верх капсулы не попадает в зону перехвата шторки; старый режим включается в настройках. */
    private fun windowFlags(): Int {
        var f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (IslandPrefs.b("winLegacy")) f = f or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        return f
    }

    private fun isLandscape(c: Context): Boolean = c.resources.displayMetrics.let { it.widthPixels > it.heightPixels }

    private fun attach(c: Context) {
        if (view != null) {
            view?.cancelOut()
            return
        }
        val manager = wm ?: return
        val v = IslandView(c, this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            windowFlags(),
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.title = "BirfortIsland"
        if (Build.VERSION.SDK_INT >= 30) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        params = lp
        view = v
        readCutout(null)
        applyPosition(lp)
        try {
            manager.addView(v, lp)
        } catch (_: Exception) {
            view = null
            params = null
            return
        }
        v.post {
            if (readCutout(v)) {
                params?.let { applyPosition(it) }
                try {
                    manager.updateViewLayout(v, params)
                } catch (_: Exception) {
                }
                v.onCutoutChanged()
            }
        }
    }

    fun detach() {
        val v = view ?: return
        try {
            wm?.removeViewImmediate(v)
        } catch (_: Exception) {
        }
        v.release()
        view = null
        params = null
    }

    fun setWindowSize(w: Int, h: Int) {
        val lp = params ?: return
        val v = view ?: return
        if (lp.width == w && lp.height == h) return
        lp.width = w
        lp.height = h
        try {
            wm?.updateViewLayout(v, lp)
        } catch (_: Exception) {
        }
    }

    private fun applyPosition(lp: WindowManager.LayoutParams) {
        val density = ctx?.resources?.displayMetrics?.density ?: 3f
        val d = density * IslandPrefs.scale
        val glow = IslandView.GLOW_DP * d
        val pillH = IslandView.COMPACT_H_DP * d
        val base = when {
            below() -> cutoutBottom + 8f * density
            hasCutout -> (cutoutCenterY - pillH / 2f).coerceAtLeast(4f * density)
            else -> 6f * density
        }
        val top = if (thin) 2f * density else (base + IslandPrefs.topOffsetDp * density).coerceAtLeast(0f)
        var x = cutoutOffsetX + (IslandPrefs.f("offX") * density).toInt()
        val c = ctx
        if (c != null && isLandscape(c) && IslandPrefs.s("landscape") == "corner") {
            x += (c.resources.displayMetrics.widthPixels / 2f - 150f * d).toInt().coerceAtLeast(0)
        }
        lp.x = x
        lp.y = (top - glow).toInt()
    }

    /** Читает DisplayCutout. Возвращает true, если данные изменились. */
    private fun readCutout(v: View?): Boolean {
        val c = ctx ?: return false
        val screenW = c.resources.displayMetrics.widthPixels
        var rects: List<Rect> = emptyList()
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                rects = wm?.currentWindowMetrics?.windowInsets?.displayCutout?.boundingRects.orEmpty()
            }
            if (rects.isEmpty() && Build.VERSION.SDK_INT >= 28) {
                rects = v?.rootWindowInsets?.displayCutout?.boundingRects.orEmpty()
            }
        } catch (_: Exception) {
        }
        val top = rects.filter { it.top <= 8 && it.width() > 0 }
            .minByOrNull { abs(it.centerX() - screenW / 2) }
        val oldHas = hasCutout
        val oldX = cutoutOffsetX
        val oldW = cutoutW
        if (top == null) {
            hasCutout = false
            cutoutW = 0f
            cutoutOffsetX = 0
            cutoutCenterY = 0f
            cutoutBottom = 0f
        } else {
            hasCutout = true
            cutoutW = top.width().toFloat()
            cutoutOffsetX = top.centerX() - screenW / 2
            cutoutCenterY = (top.top + top.bottom) / 2f
            cutoutBottom = top.bottom.toFloat()
        }
        return oldHas != hasCutout || oldX != cutoutOffsetX || oldW != cutoutW
    }

    // ---- тема birfort ----

    /** Акцентный цвет текущей темы приложения (с учётом ручного акцента). */
    fun accent(): Int {
        val c = ctx ?: return 0xFF3EE0FF.toInt()
        val app = c.applicationContext as? JarvisApp ?: return 0xFF3EE0FF.toInt()
        return try {
            val id = app.prefs.themeId()
            val argb = app.prefs.accentArgb()
            if (id == "you" && argb == 0 && Build.VERSION.SDK_INT >= 31) {
                c.getColor(android.R.color.system_accent1_300)
            } else {
                withAccent(paletteById(id), if (argb == 0) null else Color(argb)).accent.toArgb()
            }
        } catch (_: Exception) {
            0xFF3EE0FF.toInt()
        }
    }
}
