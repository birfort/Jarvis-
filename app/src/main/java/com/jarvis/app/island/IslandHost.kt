package com.jarvis.app.island

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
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
    fun setThin(on: Boolean) {
        if (thin == on) return
        thin = on
        val lp = params ?: return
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
    }

    fun wake() {
        view?.resumeFrames()
    }

    fun recomputeFullscreen() {
        val c = ctx ?: return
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

    fun ensure(context: Context) {
        val app = context.applicationContext
        ctx = app
        if (wm == null) wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        IslandPrefs.load(app)
        IslandBus.listener = this
        active = true
        CallWatcher.start(app)
        syncIdle()
        onIslandChanged()
    }

    /** v7.0: пересчитать режим неоновой рамки (смена состояния звонка, тест, настройки). */
    fun syncGlow() {
        val c = ctx ?: return
        if (!active) return
        try {
            ScreenGlow.sync(c, EdgeLight.mode(c))
        } catch (_: Exception) {
        }
    }

    /** Применить изменённые настройки: окно пересоздаётся с новыми размерами. */
    fun refresh() {
        syncIdle()
        recomputeFullscreen()
        BuildTracker.sync()
        ctx?.let { RoadMode.sync(it) }
        if (!active) return
        detach()
        onIslandChanged()
    }

    fun shutdown() {
        active = false
        CallWatcher.stop()
        ScreenGlow.hide()
        IslandBus.listener = null
        detach()
    }

    private var retries = 0

    override fun onIslandChanged() {
        try {
            update()
            retries = 0
        } catch (_: Exception) {
            // защита от сбоев: убираем view и пересоздаём через полторы секунды
            detach()
            if (retries++ < 3) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ onIslandChanged() }, 1500L)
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
