package com.jarvis.app.island

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.View
import android.view.WindowManager

/** «Супер-диммер»: затемняющая плёнка поверх всего экрана без перехвата касаний. */
object Dimmer {
    private var view: View? = null

    fun toggle(ctx: Context) {
        if (view != null) off(ctx) else on(ctx)
    }

    fun isOn(): Boolean = view != null

    /** v8.0: для пресетов. alpha 0x00..0xFF: мягкое затемнение ночью — около 0x66. */
    fun set(ctx: Context, enabled: Boolean, alpha: Int = 0xA0) {
        if (enabled) {
            if (view != null) off(ctx)
            on(ctx, alpha)
        } else {
            off(ctx)
        }
    }

    private fun on(ctx: Context, alpha: Int = 0xA0) {
        if (!Settings.canDrawOverlays(ctx)) return
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val v = View(ctx).apply { setBackgroundColor((alpha.coerceIn(0, 255) shl 24)) }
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
        try {
            wm.addView(v, lp)
            view = v
            IslandApi.note("Диммер", "Экран затемнён. Долгое нажатие по острову снимет затемнение.", 3000L)
        } catch (_: Exception) {
        }
    }

    private fun off(ctx: Context) {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try {
            view?.let { wm.removeViewImmediate(it) }
        } catch (_: Exception) {
        }
        view = null
    }
}
